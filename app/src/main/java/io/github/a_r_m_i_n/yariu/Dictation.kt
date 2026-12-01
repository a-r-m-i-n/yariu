package io.github.a_r_m_i_n.yariu

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.Properties

/**
 * The one dictation in progress. Home renders [state] and the microphone service keeps
 * recording alive when the activity goes into the background.
 */
object Dictation {

    sealed interface State {
        data object Idle : State
        data object Listening : State
        /** Audio ended; waiting for the final text. */
        data object Finishing : State
        /** [output] says where the text went. */
        data class Done(val text: String, val output: Output) : State
        data class Error(
            val kind: ErrorKind,
            val detail: String? = null,
            /**
             * The audio is kept until the user retries or discards the dictation.
             */
            val canRetry: Boolean = false,
            val deliveryError: WindowsSync.DeliveryError? = null,
        ) : State
    }

    /** [UNSENT]: audio a stopped process left behind ([recover]). */
    enum class ErrorKind {
        NO_MIC, NOTHING_HEARD, QUOTA, REJECTED, NETWORK, OTHER, UNSENT,
        OFFLINE_UNAVAILABLE, OFFLINE_MODEL_MISSING, OFFLINE_LANGUAGE_UNSUPPORTED, OFFLINE_AUDIO_UNSUPPORTED, OFFLINE_FAILED,
        OFFLINE_RAMBLER_RETRY,
        WINDOWS_UNPAIRED, WINDOWS_TARGET_CHANGED, WINDOWS_OFFLINE, WINDOWS_NO_CONFIRMATION, WINDOWS_IDENTITY_CHANGED,
        WINDOWS_BLUETOOTH_PERMISSION, WINDOWS_BLUETOOTH_OFF, WINDOWS_BLUETOOTH_OFFLINE,
        WINDOWS_NO_TARGET, WINDOWS_TOO_LONG, WINDOWS_UNSUPPORTED_TEXT, WINDOWS_INPUT_FAILED, WINDOWS_FAILED,
        WINDOWS_FILE_READ_FAILED,
        WINDOWS_INVALID_QR, WINDOWS_UPDATE_REQUIRED, WINDOWS_CLIPBOARD_BUSY, WINDOWS_FOLLOWUP_ENTER_FAILED,
        WINDOWS_UNDO_UNAVAILABLE, WINDOWS_UNDO_FAILED,
    }

    enum class ReleaseAction { FINISH, DISCARD, FINISH_WITH_ENTER }

    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** The transcript currently shown on Home; selecting history doesn't reorder it. */
    private val _transcript = MutableStateFlow<String?>(null)
    val transcript: StateFlow<String?> = _transcript.asStateFlow()
    private val _syncError = MutableStateFlow<WindowsSync.DeliveryError?>(null)
    val syncError = _syncError.asStateFlow()
    private val _manualWindowsInputSending = MutableStateFlow(false)
    val manualWindowsInputSending = _manualWindowsInputSending.asStateFlow()
    private val _windowsUndo = MutableStateFlow<WindowsSync.UndoOffer?>(null)
    internal val windowsUndo = _windowsUndo.asStateFlow()
    private val expireWindowsUndo = Runnable { _windowsUndo.value = null }
    private val syncScope = CoroutineScope(Dispatchers.Main)
    private var sendingToWindows: Job? = null
    private val pendingWindowsKeys = ArrayDeque<WindowsSync.KeyStroke>()

    fun restoreTranscript() {
        _transcript.value = Prefs.transcriptHistory.value.firstOrNull()?.text
    }

    internal fun selectTranscript(id: String): Boolean {
        if (!canSendWindowsInput()) return false
        val entry = Prefs.transcriptHistory.value.firstOrNull { it.id == id } ?: return false
        _transcript.value = entry.text
        _syncError.value = null
        return true
    }

    internal fun saveEditedTranscript(text: String): Boolean {
        if (!canSendWindowsInput() || text.isBlank()) return false
        Prefs.addTranscript(text)
        _transcript.value = text
        _syncError.value = null
        return true
    }

    /** Turning sync off or changing the active connection cancels current and queued input. */
    fun stopWindowsDelivery() {
        clearWindowsUndo()
        enterAfterTranscript = null
        _syncError.value = null
        val sending = sendingToWindows ?: return
        sendingToWindows = null
        sending.cancel()
        pendingWindowsKeys.clear()
        _manualWindowsInputSending.value = false
        if (_state.value == State.Finishing) {
            _transcript.value?.let { _state.value = State.Done(it, Output.IN_APP) }
        }
    }

    private fun canSendWindowsInput(): Boolean =
        sendingToWindows == null && !_state.value.recording

    fun pressWindowsKey(key: WindowsSync.KeyStroke) {
        if (!Prefs.settings.value.syncTranscript) return
        clearWindowsUndo()
        if (pendingWindowsKeys.isNotEmpty()) {
            // A held Backspace can repeat faster than the PC responds.
            if (pendingWindowsKeys.size < MAX_PENDING_WINDOWS_KEYS) pendingWindowsKeys.addLast(key)
            return
        }
        if (!canSendWindowsInput()) return
        pendingWindowsKeys.addLast(key)
        sendManualWindowsInput {
            while (pendingWindowsKeys.isNotEmpty()) {
                val error = WindowsSync.pressKey(pendingWindowsKeys.first())
                // A failed stroke may have reached the PC; stop the sequence here.
                if (error != null) return@sendManualWindowsInput error
                pendingWindowsKeys.removeFirst()
            }
            null
        }
    }

    fun resendTranscript(context: Context, text: String) {
        if (text != _transcript.value) return
        sendManualWindowsText(context, text, R.string.transcript_resent)
    }

    fun sendClipboard(context: Context, text: String) {
        if (text.isEmpty()) return
        sendManualWindowsText(context, text, R.string.clipboard_sent, clipboard = true)
    }

    private fun sendManualWindowsText(context: Context, text: String, @StringRes successMessage: Int, clipboard: Boolean = false) {
        if (!Prefs.settings.value.syncTranscript || !canSendWindowsInput() ||
            WindowsSync.targets.value.active == null
        ) return
        clearWindowsUndo()
        val app = context.applicationContext
        sendManualWindowsInput {
            val delivery = WindowsSync.send(text, clipboard = clipboard)
            if (delivery.error == null) {
                offerWindowsUndo(delivery.undo)
                Toast.makeText(app, successMessage, Toast.LENGTH_SHORT).show()
            }
            delivery.error
        }
    }

    internal fun undoWindowsTranscript(offer: WindowsSync.UndoOffer) {
        if (_windowsUndo.value !== offer || !Prefs.settings.value.syncTranscript || !canSendWindowsInput()) return
        clearWindowsUndo()
        if (SystemClock.elapsedRealtime() >= offer.expiresAt) return
        sendManualWindowsInput { WindowsSync.undo(offer) }
    }

    private fun offerWindowsUndo(offer: WindowsSync.UndoOffer?) {
        if (offer == null || !Prefs.settings.value.syncTranscript) return
        val remaining = offer.expiresAt - SystemClock.elapsedRealtime()
        if (remaining <= 0L) return
        _windowsUndo.value = offer
        main.postDelayed(expireWindowsUndo, remaining)
    }

    internal fun clearWindowsUndo() {
        main.removeCallbacks(expireWindowsUndo)
        _windowsUndo.value = null
    }

    private fun sendManualWindowsInput(send: suspend () -> WindowsSync.DeliveryError?) {
        _manualWindowsInputSending.value = true
        sendingToWindows = syncScope.launch {
            try {
                _syncError.value = send()
            } finally {
                if (sendingToWindows === coroutineContext[Job]) {
                    sendingToWindows = null
                    pendingWindowsKeys.clear()
                    _manualWindowsInputSending.value = false
                }
            }
        }
    }

    /**
     * The voice against the room ([VoiceLevel]), 0..1, every 32 ms while listening.
     * Drives the microphone ring, which treats anything under 0.5 as silence.
     */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private var session: DictationSession? = null
    private var enterAfterTranscript: DictationSession? = null
    private var windowsRevision = 0L
    private class Hold(val session: DictationSession) {
        var result: Result<String>? = null
    }
    private var activeHold: Hold? = null

    private var debug = false
    private var app: Context? = null
    @Volatile private var levelOverride: Float? = null

    fun toggle(context: Context) {
        if (_manualWindowsInputSending.value) return
        when (_state.value) {
            State.Listening -> stop()
            // The session is no longer active while finishing; starting here would run two.
            State.Finishing -> Unit
            else -> if (!retry()) start(context)
        }
    }

    /** The release can only finish or discard the session this press started or found listening. */
    fun holdInApp(context: Context): ((ReleaseAction) -> Unit)? {
        if (_state.value != State.Listening) toggle(context)
        val held = session ?: return null
        if (_state.value != State.Listening) return null
        val hold = Hold(held)
        activeHold = hold
        return { action ->
            if (session === held && activeHold === hold) {
                when (action) {
                    ReleaseAction.FINISH -> stop()
                    ReleaseAction.DISCARD -> cancel()
                    ReleaseAction.FINISH_WITH_ENTER -> stop(sendEnter = true)
                }
            }
        }
    }

    /** [mic] replaces the microphone; for the debug build's test hooks, as [DebugAudio] does. */
    fun start(context: Context, mic: (() -> PcmSource)? = null) {
        val app = context.applicationContext
        if (sendingToWindows != null || session?.isActive == true) return
        clearWindowsUndo()
        Latency.start("tap")
        if (app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            _state.value = State.Error(ErrorKind.NO_MIC)
            return
        }
        this.app = app
        // A failed dictation never gets here: a tap retries it.
        session?.cancel()
        activeHold = null
        enterAfterTranscript = null
        levelOverride = null
        debug = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val settings = Prefs.settings.value
        val windows = WindowsSync.targets.value
        windowsRevision = windows.revision
        val languages = if (settings.languagesFromKeyboard) KeyboardLanguages.read(app) else settings.languages
        val request = S3Request(
            language = languages.firstOrNull() ?: Locale.getDefault().toLanguageTag(),
            extraLanguages = languages.drop(1),
        )
        val offline = when (settings.recognitionMode) {
            RecognitionMode.AUTOMATIC -> !hasInternet(app)
            RecognitionMode.RAMBLER -> false
            RecognitionMode.OFFLINE -> true
        }
        val dir = File(pendingDir(app), System.currentTimeMillis().toString())
        saveRequest(dir, request, windows.activeId)
        lateinit var s: DictationSession
        s = DictationSession(
            dir = dir,
            newRecognizer = { onDone -> DebugAudio.recognizer(app, onDone) ?: S3Stream(request, onDone) },
            onLevel = { heard ->
                val l = levelOverride ?: heard
                _level.value = l
                if (debug) Log.d(TAG, "level %.2f".format(l))
            },
            onResult = { r -> main.post { finish(s, r) } },
            onAudioEnd = {
                main.post {
                    if (session === s && _state.value == State.Listening) {
                        _level.value = 0f
                        if (activeHold?.session !== s) _state.value = State.Finishing
                    }
                }
            },
            newMic = mic ?: DebugAudio.mic(app) ?: { Microphone() },
            localSpeech = if (offline) LocalSpeech(app, request.language) else null,
        )
        session = s
        _state.value = State.Listening
        MicService.start(app)
        s.start()
    }

    /** Ends the audio and waits for the final text. */
    fun stop(sendEnter: Boolean = false) {
        if (sendEnter && _state.value != State.Listening) return
        val s = session ?: return
        val hold = activeHold?.takeIf { it.session === s }
        if (!s.isActive && hold == null) return
        activeHold = null
        enterAfterTranscript = s.takeIf { sendEnter && Prefs.settings.value.syncTranscript }
        Latency.mark("stop tap")
        s.stop()
        _level.value = 0f
        _state.value = State.Finishing
        hold?.result?.let { finish(s, it) }
    }

    /**
     * Handles a retry for kept audio. False when there is nothing to retry.
     */
    fun retry(): Boolean {
        val st = _state.value as? State.Error ?: return false
        val s = session ?: return false
        if (!st.canRetry) return false
        if (s.usesRambler && Prefs.settings.value.recognitionMode == RecognitionMode.OFFLINE) {
            _state.value = State.Error(ErrorKind.OFFLINE_RAMBLER_RETRY, canRetry = true)
            return true
        }
        if (!s.retry()) return false
        _state.value = State.Finishing
        return true
    }

    /** Drops the dictation without delivering anything. */
    fun cancel() {
        clearWindowsUndo()
        activeHold = null
        enterAfterTranscript = null
        sendingToWindows?.cancel()
        sendingToWindows = null
        pendingWindowsKeys.clear()
        _manualWindowsInputSending.value = false
        session?.cancel()
        session = null
        _level.value = 0f
        _state.value = State.Idle
        app?.let(::recover)
    }

    /**
     * Brings back a dictation whose process stopped before its text was delivered: its audio
     * waits on Home as an [ErrorKind.UNSENT] error. The app calls this at start; discarding
     * one brings back the next.
     */
    fun recover(context: Context) {
        val app = context.applicationContext
        this.app = app
        if (session != null || _state.value != State.Idle) return
        val dirs = pendingDir(app).listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }
        for (dir in dirs) {
            val (request, savedWindowsTarget) = loadRequest(dir)
            lateinit var s: DictationSession
            val found = DictationSession.recover(dir,
                newRecognizer = { onDone -> DebugAudio.recognizer(app, onDone) ?: S3Stream(request, onDone) },
                onResult = { r -> main.post { finish(s, r) } },
                localSpeech = LocalSpeech(app, request.language))
            if (found == null) {
                dir.deleteRecursively() // stopped before any audio
                continue
            }
            s = found
            session = s
            val windows = WindowsSync.targets.value
            windowsRevision = if (savedWindowsTarget == null || savedWindowsTarget == windows.activeId.orEmpty()) {
                windows.revision
            } else -1
            Log.i(TAG, "recovered an unsent dictation")
            _state.value = State.Error(ErrorKind.UNSENT, canRetry = true)
            return
        }
    }

    private fun dropSession() {
        session?.discard()
        session = null
    }


    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("dictation", text))
    }

    /** Replaces the mic level until the dictation ends; for the debug build's test hook. */
    internal fun fakeLevel(level: Float) {
        levelOverride = level
        // No session to report it: show it straight away.
        if (session == null) _level.value = level
    }

    /**
     * Keeps listening without a real session, so a silent microphone can't end it; for the debug
     * build's test hook, before [fakeResult] or [fakeError].
     */
    internal fun fakeListening() {
        session?.cancel()
        session = null
        _state.value = State.Listening
    }

    /** Ends the dictation with [kind], as if it had failed; for the debug build's test hook. */
    internal fun fakeError(kind: ErrorKind, afterMs: Long = 0) {
        session?.cancel()
        session = null
        _level.value = 0f
        if (afterMs > 0) _state.value = State.Finishing
        main.postDelayed({ _state.value = State.Error(kind) }, afterMs)
    }

    /** Delivers [text] as if the server had sent it; for the debug build's test hook. */
    internal fun fakeResult(text: String, afterMs: Long = 0) {
        session?.cancel()
        session = null
        windowsRevision = WindowsSync.targets.value.revision
        _level.value = 0f
        _state.value = State.Finishing
        main.postDelayed({ finish(null, Result.success(text)) }, afterMs)
    }

    private fun finish(from: DictationSession?, r: Result<String>) {
        if (_state.value == State.Idle || from !== session) return // cancelled or replaced
        val hold = activeHold
        if (hold != null && hold.session === from) {
            // If audio ends on its own, wait for the gesture before publishing any result.
            hold.result = r
            return
        }
        val sendEnter = from != null && enterAfterTranscript === from
        enterAfterTranscript = null
        Latency.mark("result on the main thread")
        _level.value = 0f
        // A failed dictation keeps its audio for retry.
        val retryable = r.isFailure && kindOf(r.exceptionOrNull()!!) != ErrorKind.NO_MIC
        val text = r.getOrNull()
        if (text != null && text.isNotBlank()) {
            _transcript.value = text
            Prefs.addTranscript(text)
            _syncError.value = null
            dropSession()
            when {
                Prefs.settings.value.syncTranscript && windowsRevision != WindowsSync.targets.value.revision -> {
                    val error = ErrorKind.WINDOWS_TARGET_CHANGED
                    _syncError.value = WindowsSync.DeliveryError(error)
                    _state.value = State.Error(error)
                }
                Prefs.settings.value.syncTranscript -> sendToWindows(text, sendEnter)
                else -> _state.value = State.Done(text, Output.IN_APP)
            }
            return
        }
        val next = r.fold(
            onSuccess = { State.Error(ErrorKind.NOTHING_HEARD) },
            onFailure = { e ->
                android.util.Log.e(TAG, "dictation failed", e)
                State.Error(kindOf(e), e.message?.take(120), canRetry = retryable)
            },
        )
        // A failure keeps the audio.
        if (!retryable) dropSession()
        _state.value = next
    }

    private fun sendToWindows(text: String, sendEnter: Boolean) {
        clearWindowsUndo()
        _state.value = State.Finishing
        sendingToWindows = syncScope.launch {
            val delivery = WindowsSync.send(text, thenEnter = sendEnter)
            val error = delivery.error
            sendingToWindows = null
            _syncError.value = error
            if (error == null || error.kind == ErrorKind.WINDOWS_FOLLOWUP_ENTER_FAILED) {
                _state.value = State.Done(text, Output.WINDOWS)
                offerWindowsUndo(delivery.undo)
            } else {
                _state.value = State.Error(error.kind, deliveryError = error)
            }
        }
    }

    internal fun kindOf(e: Throwable): ErrorKind = when (e) {
        is Unsent -> ErrorKind.UNSENT
        is MicException, is SecurityException -> ErrorKind.NO_MIC
        is LocalSpeechException -> e.kind
        is S3Exception -> when (e.grpcStatus) {
            8 -> ErrorKind.QUOTA // RESOURCE_EXHAUSTED
            // PERMISSION_DENIED, UNAUTHENTICATED: the key or client is refused. UNIMPLEMENTED:
            // the method is gone. Each needs a new app version, not a retry.
            7, 16, 12 -> ErrorKind.REJECTED
            4, 14 -> ErrorKind.NETWORK // DEADLINE_EXCEEDED, UNAVAILABLE
            else -> ErrorKind.OTHER
        }
        is java.io.IOException -> ErrorKind.NETWORK
        else -> ErrorKind.OTHER
    }

    /** Each dictation's audio and request, in a folder named for its start time. */
    private fun pendingDir(context: Context) = File(context.noBackupFilesDir, "pending")

    /** What [recover] needs to send the audio again as it was first sent. */
    private fun saveRequest(dir: File, r: S3Request, windowsTarget: String?) {
        dir.mkdirs()
        val p = Properties()
        p["language"] = r.language
        p["extraLanguages"] = r.extraLanguages.joinToString(",")
        p["windowsTarget"] = windowsTarget.orEmpty()
        runCatching { File(dir, REQUEST).outputStream().use { p.store(it, null) } }
            .onFailure { Log.w(TAG, "couldn't save the request", it) }
    }

    private fun loadRequest(dir: File): Pair<S3Request, String?> {
        val p = Properties()
        runCatching { File(dir, REQUEST).inputStream().use(p::load) }
        val language = p.getProperty("language") ?: Locale.getDefault().toLanguageTag()
        val request = S3Request(
            language = language,
            extraLanguages = p.getProperty("extraLanguages").orEmpty().split(',').filter { it.isNotBlank() },
        )
        return request to p.getProperty("windowsTarget")
    }

    private const val REQUEST = "request.properties"
    private const val MAX_PENDING_WINDOWS_KEYS = 32
    private const val TAG = "Dictation"
}

/** An error's message: what happened, then what to do. */
internal fun Dictation.ErrorKind.message() = when (this) {
    Dictation.ErrorKind.NO_MIC -> R.string.dictation_error_no_mic
    Dictation.ErrorKind.NOTHING_HEARD -> R.string.dictation_error_nothing_heard
    Dictation.ErrorKind.QUOTA -> R.string.dictation_error_quota
    Dictation.ErrorKind.REJECTED -> R.string.dictation_error_rejected
    Dictation.ErrorKind.NETWORK -> R.string.dictation_error_network
    Dictation.ErrorKind.OFFLINE_UNAVAILABLE -> R.string.offline_service_unavailable
    Dictation.ErrorKind.OFFLINE_MODEL_MISSING -> R.string.dictation_error_offline_model
    Dictation.ErrorKind.OFFLINE_LANGUAGE_UNSUPPORTED -> R.string.offline_language_unsupported
    Dictation.ErrorKind.OFFLINE_AUDIO_UNSUPPORTED -> R.string.dictation_error_offline_audio
    Dictation.ErrorKind.OFFLINE_FAILED -> R.string.dictation_error_offline_failed
    Dictation.ErrorKind.OFFLINE_RAMBLER_RETRY -> R.string.dictation_error_offline_rambler_retry
    Dictation.ErrorKind.OTHER -> R.string.dictation_error_other
    Dictation.ErrorKind.UNSENT -> R.string.dictation_error_unsent
    Dictation.ErrorKind.WINDOWS_UNPAIRED -> R.string.sync_unpaired
    Dictation.ErrorKind.WINDOWS_TARGET_CHANGED -> R.string.sync_target_changed
    Dictation.ErrorKind.WINDOWS_OFFLINE -> R.string.sync_offline
    Dictation.ErrorKind.WINDOWS_BLUETOOTH_PERMISSION -> R.string.sync_bluetooth_permission
    Dictation.ErrorKind.WINDOWS_BLUETOOTH_OFF -> R.string.sync_bluetooth_off
    Dictation.ErrorKind.WINDOWS_BLUETOOTH_OFFLINE -> R.string.sync_bluetooth_offline
    Dictation.ErrorKind.WINDOWS_NO_CONFIRMATION -> R.string.sync_no_confirmation
    Dictation.ErrorKind.WINDOWS_IDENTITY_CHANGED -> R.string.sync_identity_changed
    Dictation.ErrorKind.WINDOWS_NO_TARGET -> R.string.sync_no_target
    Dictation.ErrorKind.WINDOWS_UPDATE_REQUIRED -> R.string.sync_update_required
    Dictation.ErrorKind.WINDOWS_CLIPBOARD_BUSY -> R.string.sync_clipboard_busy
    Dictation.ErrorKind.WINDOWS_TOO_LONG -> R.string.sync_too_long
    Dictation.ErrorKind.WINDOWS_UNSUPPORTED_TEXT -> R.string.sync_unsupported_text
    Dictation.ErrorKind.WINDOWS_INPUT_FAILED -> R.string.sync_input_failed
    Dictation.ErrorKind.WINDOWS_FAILED -> R.string.sync_failed
    Dictation.ErrorKind.WINDOWS_FILE_READ_FAILED -> R.string.transfer_phone_read_failed
    Dictation.ErrorKind.WINDOWS_FOLLOWUP_ENTER_FAILED -> R.string.sync_followup_enter_failed
    Dictation.ErrorKind.WINDOWS_UNDO_UNAVAILABLE -> R.string.sync_undo_unavailable
    Dictation.ErrorKind.WINDOWS_UNDO_FAILED -> R.string.sync_undo_failed
    Dictation.ErrorKind.WINDOWS_INVALID_QR -> R.string.sync_invalid_qr
}

private fun hasInternet(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
