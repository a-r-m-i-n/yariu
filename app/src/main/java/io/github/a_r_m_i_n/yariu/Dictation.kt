package io.github.a_r_m_i_n.yariu

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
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
 * The one dictation in progress, shared by every trigger. Triggers call [toggle] or [cancel];
 * the app and overlays render [state].
 */
object Dictation {

    sealed interface State {
        data object Idle : State
        data object Listening : State
        /** Audio ended; waiting for the server's final text. */
        data object Finishing : State
        /** [output] says where the text went. */
        data class Done(val text: String, val output: Output) : State
        data class Error(
            val kind: ErrorKind,
            val detail: String? = null,
            /**
             * The audio is kept and [retry] sends it again. The error then waits for the user,
             * who taps to retry or drags to ✕ to drop the audio, however long that takes: a quota
             * or a rejection may pass, and its words are kept. Its label still goes after 4 s.
             */
            val canRetry: Boolean = false,
            val deliveryError: WindowsSync.DeliveryError? = null,
        ) : State
    }

    /** [UNSENT]: audio a stopped process left behind ([recover]). */
    enum class ErrorKind {
        NO_MIC, NOTHING_HEARD, QUOTA, REJECTED, NETWORK, OTHER, UNSENT,
        WINDOWS_UNPAIRED, WINDOWS_TARGET_CHANGED, WINDOWS_OFFLINE, WINDOWS_NO_CONFIRMATION, WINDOWS_IDENTITY_CHANGED,
        WINDOWS_BLUETOOTH_PERMISSION, WINDOWS_BLUETOOTH_OFF, WINDOWS_BLUETOOTH_OFFLINE,
        WINDOWS_NO_TARGET, WINDOWS_TOO_LONG, WINDOWS_UNSUPPORTED_TEXT, WINDOWS_INPUT_FAILED, WINDOWS_FAILED,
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
        if (!Prefs.settings.value.syncTranscript || !canSendWindowsInput() ||
            WindowsSync.targets.value.active == null || text != _transcript.value
        ) return
        clearWindowsUndo()
        val app = context.applicationContext
        sendManualWindowsInput {
            val delivery = WindowsSync.send(text)
            if (delivery.error == null) {
                offerWindowsUndo(delivery.undo)
                Toast.makeText(app, R.string.transcript_resent, Toast.LENGTH_SHORT).show()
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

    private val _inApp = MutableStateFlow(false)
    val inApp: StateFlow<Boolean> = _inApp.asStateFlow()

    /**
     * The voice against the room ([VoiceLevel]), 0..1, every 32 ms while listening.
     * Drives the wave, which treats anything under 0.5 as silence.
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

    /** The field the dictation started in; the text goes back there even if it lost focus. */
    private var target: InsertionService.Target? = null
    private var debug = false
    private var app: Context? = null
    @Volatile private var levelOverride: Float? = null

    fun toggle(context: Context, inApp: Boolean = false) {
        if (_manualWindowsInputSending.value) return
        when (_state.value) {
            State.Listening -> stop()
            // The session is no longer active while finishing; starting here would run two.
            State.Finishing -> Unit
            else -> if (!retry(inApp)) start(context, inApp = inApp)
        }
    }

    /** The release can only finish or discard the session this press started or found listening. */
    fun holdInApp(context: Context): ((ReleaseAction) -> Unit)? {
        if (_state.value != State.Listening) toggle(context, inApp = true)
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
    fun start(context: Context, mic: (() -> PcmSource)? = null, inApp: Boolean = false) {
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
        InsertionService.instance?.forgetTapped()
        target = if (inApp) null else InsertionService.instance?.captureTarget()
        Log.d(TAG, "started; start field in ${target?.packageName ?: "none"}")
        levelOverride = null
        debug = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val settings = Prefs.settings.value
        val windows = WindowsSync.targets.value
        windowsRevision = windows.revision
        // Read now, before the keyboard hides: the one the user is typing with says the language.
        val languages = if (settings.languagesFromKeyboard) KeyboardLanguages.read(app) else settings.languages
        val request = S3Request(
            language = languages.firstOrNull() ?: Locale.getDefault().toLanguageTag(),
            extraLanguages = languages.drop(1),
            // The field's app, never Yariu's own: Gboard sends the app being typed into.
            triggerApp = target?.packageName?.takeIf { !settings.syncTranscript && it != app.packageName },
        )
        val dir = File(pendingDir(app), System.currentTimeMillis().toString())
        saveRequest(dir, request, windows.activeId)
        if (inApp) rememberInApp(dir)
        lateinit var s: DictationSession
        s = DictationSession(
            dir = dir,
            newRecognizer = { onDone -> DebugAudio.recognizer(app, onDone) ?: S3Stream(request, onDone) },
            onLevel = { heard ->
                val l = levelOverride ?: heard
                _level.value = l
                if (debug) Log.d(TAG, "level %.2f".format(l))
            },
            onResult = { r -> main.post { finish(app, s, r) } },
            onAudioEnd = {
                main.post {
                    if (session === s && _state.value == State.Listening) {
                        _level.value = 0f
                        if (activeHold?.session !== s) _state.value = State.Finishing
                    }
                }
            },
            newMic = mic ?: DebugAudio.mic(app) ?: { Microphone() },
        )
        session = s
        _inApp.value = inApp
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
        val context = app ?: return
        hold?.result?.let { finish(context, s, it) }
    }

    /**
     * Sends the kept audio of a failed dictation again; the bubble calls it when tapped in the
     * error state. False when there is nothing to send.
     */
    fun retry(inApp: Boolean = false): Boolean {
        val st = _state.value as? State.Error ?: return false
        val s = session ?: return false
        if (!st.canRetry || !s.retry()) return false
        if (inApp && !_inApp.value) {
            rememberInApp(s.dir)
            _inApp.value = true
            target = null
        }
        InsertionService.instance?.forgetTapped()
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
        target = null
        _level.value = 0f
        _state.value = State.Idle
        _inApp.value = false
        app?.let(::recover)
    }

    /**
     * Brings back a dictation whose process stopped before its text was delivered: its audio
     * waits as an [ErrorKind.UNSENT] error, which a tap sends and ✕ drops. The app calls it at
     * start; dropping one brings back the next.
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
                onResult = { r -> main.post { finish(app, s, r) } })
            if (found == null) {
                dir.deleteRecursively() // stopped before any audio
                continue
            }
            s = found
            session = s
            target = null
            val windows = WindowsSync.targets.value
            windowsRevision = if (savedWindowsTarget == null || savedWindowsTarget == windows.activeId.orEmpty()) {
                windows.revision
            } else -1
            _inApp.value = File(dir, IN_APP).isFile
            Log.i(TAG, "recovered an unsent dictation")
            _state.value = State.Error(ErrorKind.UNSENT, canRetry = true)
            return
        }
    }

    /**
     * Returns to [State.Idle] once an overlay has shown a [State.Done] or an [State.Error] that
     * doesn't wait; one that [State.Error.canRetry] keeps its audio for the user (P5).
     */
    fun acknowledge() {
        val st = _state.value
        if (st is State.Done || (st is State.Error && !st.canRetry)) {
            _state.value = State.Idle
            _inApp.value = false
        }
    }

    private fun dropSession() {
        session?.discard()
        session = null
        target = null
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
        _inApp.value = false
        _state.value = State.Listening
    }

    /** Ends the dictation with [kind], as if it had failed; for the debug build's test hook. */
    internal fun fakeError(kind: ErrorKind, afterMs: Long = 0) {
        session?.cancel()
        session = null
        target = null
        _level.value = 0f
        if (afterMs > 0) _state.value = State.Finishing
        main.postDelayed({ _state.value = State.Error(kind) }, afterMs)
    }

    /** Delivers [text] as if the server had sent it; for the debug build's test hook. */
    internal fun fakeResult(context: Context, text: String, afterMs: Long = 0) {
        if (_state.value != State.Listening) target = InsertionService.instance?.captureTarget()
        session?.cancel()
        session = null
        windowsRevision = WindowsSync.targets.value.revision
        _level.value = 0f
        _state.value = State.Finishing
        main.postDelayed({ finish(context.applicationContext, null, Result.success(text)) }, afterMs)
    }

    private fun finish(context: Context, from: DictationSession?, r: Result<String>) {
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
        // A failed dictation keeps its session, and with it the audio and the field, for retry.
        val retryable = r.isFailure && kindOf(r.exceptionOrNull()!!) != ErrorKind.NO_MIC
        val into = target
        val text = r.getOrNull()
        if (text != null && text.isNotBlank()) {
            _transcript.value = text
            Prefs.addTranscript(text)
            _syncError.value = null
            // The audio goes once the words are in a field or on the clipboard. Cancelled or
            // replaced while the field is read back, the dictation delivers nothing more.
            val current = { _state.value != State.Idle && from === session }
            val complete: (State.Done) -> Unit = { done ->
                dropSession()
                _state.value = done
            }
            when {
                Prefs.settings.value.syncTranscript && windowsRevision != WindowsSync.targets.value.revision -> {
                    dropSession()
                    val error = ErrorKind.WINDOWS_TARGET_CHANGED
                    _syncError.value = WindowsSync.DeliveryError(error)
                    _state.value = State.Error(error)
                }
                Prefs.settings.value.syncTranscript -> sendToWindows(context, text, sendEnter)
                _inApp.value -> complete(State.Done(text, Output.IN_APP))
                else -> deliver(context, text, into, current, complete)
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

    private fun sendToWindows(context: Context, text: String, sendEnter: Boolean) {
        clearWindowsUndo()
        // The finished text is already saved on the phone. A delivery failure must not
        // leave audio to be recovered and transcribed a second time.
        dropSession()
        _state.value = State.Finishing
        InsertionService.instance?.showKeyboard()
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
            if (error != null && !_inApp.value && (!Prefs.settings.value.bubbleOn || InsertionService.instance == null)) {
                Toast.makeText(context, error.message(context), Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * Into the last text field the user tapped while dictating, else the field the dictation
     * started in; when neither takes them, onto the clipboard, where Android's own preview
     * offers paste and edit. Every result goes the same way, whatever Rambler's intent: a
     * command brings the user's own words ([S3Stream]). [done] gets the result: at once, or
     * once the field read back shows the words, up to [CHECK_MS] later. A field that took the
     * action but not the words gets them on the clipboard, since the audio goes after (P5).
     * Once [current] is false, nothing more happens: no read, no copy, no [done].
     */
    private fun deliver(context: Context, text: String, into: InsertionService.Target?, current: () -> Boolean,
                         done: (State.Done) -> Unit) {
        val service = InsertionService.instance
        val tapped = service?.tappedTarget()
        if (service == null) {
            if (current()) done(toClipboard(context, text))
            return
        }
        var insertion: InsertionService.Insertion? = null
        val insert = { t: InsertionService.Target, took: (Boolean) -> Unit ->
            service.insert(t, text, current) { insertion = it; took(it != null) }
        }
        pickTarget(tapped, into, insert) { picked ->
            if (!current()) return@pickTarget
            if (picked == null) {
                if (tapped == null && into == null) Log.d(TAG, "insert fell back: no field tapped or focused at the start")
                val copied = toClipboard(context, text)
                service.showKeyboard()
                return@pickTarget done(copied)
            }
            val ins = insertion!!
            Latency.mark("inserted")
            service.showKeyboard(ins.field)
            confirm(service, ins, 0, current) { landed ->
                if (landed) {
                    Log.d(TAG, "delivered: inserted")
                    done(State.Done(text, Output.INSERT))
                } else {
                    Log.d(TAG, "insert fell back: ${ins.field.className} took the text but doesn't show it " +
                        "${CHECK_MS.sum()} ms later")
                    done(toClipboard(context, text))
                }
            }
        }
    }

    /** Reads [ins]'s field back now, then after each of [CHECK_MS], until its words show. */
    private fun confirm(service: InsertionService, ins: InsertionService.Insertion, step: Int, current: () -> Boolean,
                        then: (Boolean) -> Unit) {
        if (!current()) return
        if (service.landed(ins)) return then(true)
        if (step == CHECK_MS.size) return then(false)
        main.postDelayed({ confirm(service, ins, step + 1, current, then) }, CHECK_MS[step])
    }

    private fun toClipboard(context: Context, text: String): State.Done {
        copy(context, text)
        Latency.mark("copied")
        Log.d(TAG, "delivered: clipboard")
        return State.Done(text, Output.CLIPBOARD)
    }

    internal fun kindOf(e: Throwable): ErrorKind = when (e) {
        is Unsent -> ErrorKind.UNSENT
        is MicException, is SecurityException -> ErrorKind.NO_MIC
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

    /** Preserve the destination if this audio has to be recovered after a process stop. */
    private fun rememberInApp(dir: File) {
        runCatching { File(dir, IN_APP).createNewFile() }
            .onFailure { Log.w(TAG, "couldn't save the dictation destination", it) }
    }

    /** What [recover] needs to send the audio again as it was first sent. */
    private fun saveRequest(dir: File, r: S3Request, windowsTarget: String?) {
        dir.mkdirs()
        val p = Properties()
        p["language"] = r.language
        p["extraLanguages"] = r.extraLanguages.joinToString(",")
        p["windowsTarget"] = windowsTarget.orEmpty()
        r.triggerApp?.let { p["triggerApp"] = it }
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
            triggerApp = p.getProperty("triggerApp"),
        )
        return request to p.getProperty("windowsTarget")
    }

    private const val REQUEST = "request.properties"
    private const val IN_APP = "in-app"
    private const val MAX_PENDING_WINDOWS_KEYS = 32
    /**
     * The waits between reads of a field after an insertion: 0.7 s in all. An EditText shows
     * the words at the first read; a Compose field a frame or more later.
     */
    private val CHECK_MS = longArrayOf(100, 150, 200, 250)
    private const val TAG = "Dictation"
}

/** An error's message: what happened, then what to do. */
internal fun Dictation.ErrorKind.message() = when (this) {
    Dictation.ErrorKind.NO_MIC -> R.string.overlay_panel_no_mic
    Dictation.ErrorKind.NOTHING_HEARD -> R.string.overlay_panel_nothing_heard
    Dictation.ErrorKind.QUOTA -> R.string.overlay_panel_quota
    Dictation.ErrorKind.REJECTED -> R.string.overlay_panel_rejected
    Dictation.ErrorKind.NETWORK -> R.string.overlay_panel_network
    Dictation.ErrorKind.OTHER -> R.string.overlay_panel_other
    Dictation.ErrorKind.UNSENT -> R.string.overlay_panel_unsent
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
    Dictation.ErrorKind.WINDOWS_FOLLOWUP_ENTER_FAILED -> R.string.sync_followup_enter_failed
    Dictation.ErrorKind.WINDOWS_UNDO_UNAVAILABLE -> R.string.sync_undo_unavailable
    Dictation.ErrorKind.WINDOWS_UNDO_FAILED -> R.string.sync_undo_failed
    Dictation.ErrorKind.WINDOWS_INVALID_QR -> R.string.sync_invalid_qr
}
