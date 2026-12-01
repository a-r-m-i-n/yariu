package io.github.a_r_m_i_n.yariu

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

/** Recognizes saved PCM with Android's on-device service. No network recognizer is created here. */
class LocalSpeech internal constructor(private val context: Context, private val language: String) {
    private val main = Handler(Looper.getMainLooper())

    internal fun transcribe(file: File, onDone: (Result<String>) -> Unit): Transcription =
        Transcription(file, onDone).also { main.post(it::start) }

    internal inner class Transcription(
        private val file: File,
        private val onDone: (Result<String>) -> Unit,
    ) : RecognitionListener {
        private var recognizer: SpeechRecognizer? = null
        private var source: ParcelFileDescriptor? = null
        private val size = file.length()
        private val parts = mutableListOf<String>()
        private var finished = false
        private val timeout = Runnable { complete(Result.failure(LocalSpeechException("Timed out"))) }

        fun start() {
            if (finished) return
            if (size == 0L) {
                complete(Result.success(""))
                return
            }
            try {
                val service = createOnDeviceRecognizer(context) ?: throw LocalSpeechException(
                    "No on-device service",
                    kind = Dictation.ErrorKind.OFFLINE_UNAVAILABLE,
                )
                recognizer = service
                val audio = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                source = audio
                val request = recognitionIntent(language).apply {
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16_000)
                    putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                }
                service.setRecognitionListener(this)
                service.startListening(request)
                // Allow the recording's duration plus setup and processing time.
                main.postDelayed(timeout, size / 32 + 60_000)
            } catch (e: Exception) {
                complete(Result.failure(if (e is LocalSpeechException) e else LocalSpeechException("Could not start", cause = e)))
            }
        }

        fun cancel() {
            main.post { complete(null) }
        }

        private fun complete(result: Result<String>?) {
            if (finished) return
            finished = true
            main.removeCallbacks(timeout)
            recognizer?.let { runCatching { it.destroy() } }
            source?.let { runCatching { it.close() } }
            if (result != null) onDone(result)
        }

        private fun completeText(text: String) {
            // Some services ignore EXTRA_AUDIO_SOURCE and open their own microphone instead.
            // Binder duplicates the FD but shares its read position; only accept results for our audio.
            val consumed = source?.let { audio ->
                runCatching { Os.lseek(audio.fileDescriptor, 0, OsConstants.SEEK_CUR) >= size }.getOrDefault(false)
            } ?: false
            complete(if (consumed) Result.success(text) else Result.failure(
                LocalSpeechException("The on-device service did not read the recording",
                    kind = Dictation.ErrorKind.OFFLINE_AUDIO_UNSUPPORTED),
            ))
        }

        override fun onSegmentResults(results: Bundle) {
            if (!finished) parts.add(results.bestText())
        }

        override fun onEndOfSegmentedSession() = completeText(joinTexts(parts))

        override fun onResults(results: Bundle) {
            val text = joinTexts(parts).ifBlank { results.bestText() }
            completeText(text)
        }

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> completeText(joinTexts(parts))
                else -> complete(Result.failure(LocalSpeechException("Android speech error $error", kind = when (error) {
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Dictation.ErrorKind.OFFLINE_MODEL_MISSING
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> Dictation.ErrorKind.OFFLINE_LANGUAGE_UNSUPPORTED
                    else -> Dictation.ErrorKind.OFFLINE_FAILED
                })))
            }
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

internal class LocalSpeechException(
    message: String,
    val kind: Dictation.ErrorKind = Dictation.ErrorKind.OFFLINE_FAILED,
    cause: Throwable? = null,
) : Exception(message, cause)

internal enum class OfflineModelStatus {
    INSTALLED, DOWNLOADABLE, PENDING, REQUESTED, UNSUPPORTED, NO_SERVICE, UNKNOWN, DOWNLOAD_FAILED,
}

internal data class OfflineModels(
    val primaryStatus: OfflineModelStatus,
    /** Null when the service did not supply a list. */
    val installedLanguages: List<String>? = null,
    val downloadableLanguages: List<String> = emptyList(),
    val pendingLanguages: List<String> = emptyList(),
)

/** Called on the main thread. The speech service owns the model and its download. */
internal suspend fun checkOfflineModels(context: Context, primary: String): OfflineModels {
    val service = runCatching { createOnDeviceRecognizer(context) }
        .getOrElse { return OfflineModels(OfflineModelStatus.UNKNOWN) }
        ?: return OfflineModels(OfflineModelStatus.NO_SERVICE)
    try {
        val inventory = service.checkSupport(context, recognitionIntent()).support
        val status = inventory?.statusFor(primary)
        // A service may require an explicit language or return models for that request only.
        val specific = if (status == null || status == OfflineModelStatus.UNSUPPORTED) {
            service.checkSupport(context, recognitionIntent(primary))
        } else null
        val reports = listOfNotNull(inventory, specific?.support)
        val installed = reports.flatMap { it.installedOnDeviceLanguages }.canonicalLanguageTags()
        val pending = reports.flatMap { it.pendingOnDeviceLanguages }.canonicalLanguageTags()
        val downloadable = reports.flatMap { it.supportedOnDeviceLanguages }.canonicalLanguageTags()
        return OfflineModels(
            specific?.statusFor(primary) ?: status ?: OfflineModelStatus.UNKNOWN,
            installed.takeIf { reports.isNotEmpty() },
            downloadable - (installed + pending).toSet(),
            pending,
        )
    } finally {
        runCatching { service.destroy() }
    }
}

internal suspend fun downloadOfflineModel(context: Context, language: String): OfflineModelStatus {
    val service = runCatching { createOnDeviceRecognizer(context) }
        .getOrElse { return OfflineModelStatus.DOWNLOAD_FAILED }
        ?: return OfflineModelStatus.NO_SERVICE
    try {
        val request = recognitionIntent(language)
        if (Build.VERSION.SDK_INT >= 34) {
            return withTimeoutOrNull(60_000) {
                suspendCancellableCoroutine { result ->
                    service.triggerModelDownload(request, context.mainExecutor, object : ModelDownloadListener {
                        override fun onProgress(completedPercent: Int) = Unit
                        override fun onSuccess() {
                            if (result.isActive) result.resume(OfflineModelStatus.INSTALLED)
                        }
                        override fun onScheduled() {
                            if (result.isActive) result.resume(OfflineModelStatus.PENDING)
                        }
                        override fun onError(error: Int) {
                            if (result.isActive) result.resume(
                                if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) OfflineModelStatus.UNSUPPORTED
                                else OfflineModelStatus.DOWNLOAD_FAILED,
                            )
                        }
                    })
                }
            } ?: OfflineModelStatus.REQUESTED
        }
        service.triggerModelDownload(request)
        return when (val status = service.checkSupport(context, request).statusFor(language)) {
            OfflineModelStatus.DOWNLOADABLE, OfflineModelStatus.UNKNOWN -> OfflineModelStatus.REQUESTED
            else -> status
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) {
        return OfflineModelStatus.DOWNLOAD_FAILED
    } finally {
        runCatching { service.destroy() }
    }
}

private data class SupportResult(val support: RecognitionSupport? = null, val error: Int? = null) {
    fun statusFor(language: String) = support?.statusFor(language) ?: when (error) {
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> OfflineModelStatus.DOWNLOADABLE
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> OfflineModelStatus.UNSUPPORTED
        else -> OfflineModelStatus.UNKNOWN
    }
}

private suspend fun SpeechRecognizer.checkSupport(context: Context, request: Intent): SupportResult {
    try {
        return withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine { result ->
                checkRecognitionSupport(request, context.mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(support: RecognitionSupport) {
                        if (result.isActive) result.resume(SupportResult(support))
                    }
                    override fun onError(error: Int) {
                        if (result.isActive) result.resume(SupportResult(error = error))
                    }
                })
            }
        } ?: SupportResult()
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) {
        return SupportResult()
    }
}

private fun RecognitionSupport.statusFor(language: String): OfflineModelStatus {
    val locale = Locale.forLanguageTag(language)
    fun List<String>.includesLanguage() = any { Locale.forLanguageTag(it) == locale }
    return when {
        installedOnDeviceLanguages.includesLanguage() -> OfflineModelStatus.INSTALLED
        pendingOnDeviceLanguages.includesLanguage() -> OfflineModelStatus.PENDING
        supportedOnDeviceLanguages.includesLanguage() -> OfflineModelStatus.DOWNLOADABLE
        else -> OfflineModelStatus.UNSUPPORTED
    }
}

private fun List<String>.canonicalLanguageTags(): List<String> =
    map { Locale.forLanguageTag(it).toLanguageTag() }.filter { it != "und" }.distinct()

private fun createOnDeviceRecognizer(context: Context): SpeechRecognizer? =
    if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    else null

private fun recognitionIntent(language: String? = null) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    if (language != null) putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
}

private fun Bundle.bestText(): String =
    getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
