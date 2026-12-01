package io.github.a_r_m_i_n.yariu.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.a_r_m_i_n.yariu.BuildConfig
import io.github.a_r_m_i_n.yariu.Dictation
import io.github.a_r_m_i_n.yariu.Haptic
import io.github.a_r_m_i_n.yariu.Haptics
import io.github.a_r_m_i_n.yariu.KeyboardLanguages
import io.github.a_r_m_i_n.yariu.Prefs
import io.github.a_r_m_i_n.yariu.Report
import io.github.a_r_m_i_n.yariu.TransferActivity
import io.github.a_r_m_i_n.yariu.WindowsSync

/** Onboarding until the user finishes it, then home. */
@Composable
fun YariuApp() {
    val context = LocalContext.current
    val settings by Prefs.settings.collectAsStateWithLifecycle()
    val test by TestAudio.state.collectAsStateWithLifecycle()
    val dictation by Dictation.state.collectAsStateWithLifecycle()
    val transcript by Dictation.transcript.collectAsStateWithLifecycle()
    val transcriptHistory by Prefs.transcriptHistory.collectAsStateWithLifecycle()
    val targets by WindowsSync.targets.collectAsStateWithLifecycle()
    val syncError by Dictation.syncError.collectAsStateWithLifecycle()
    val manualWindowsInputSending by Dictation.manualWindowsInputSending.collectAsStateWithLifecycle()
    fun microphoneGranted() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    var hasMicrophone by remember { mutableStateOf(microphoneGranted()) }
    // The keyboard's languages may have changed while the app was away.
    var keyboard by remember { mutableStateOf(KeyboardLanguages.read(context)) }
    LifecycleResumeEffect(Unit) {
        hasMicrophone = microphoneGranted()
        keyboard = KeyboardLanguages.read(context)
        onPauseOrDispose {}
    }
    val open = { intent: Intent -> context.startActivity(intent) }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isNotEmpty()) open(TransferActivity.forPickedFiles(context, files))
    }
    var micBlocked by rememberSaveable { mutableStateOf(false) }
    // Survives rotation and the trip to the browser.
    var report by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf<Report.Draft?>(null) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMicrophone = granted
        micBlocked = !granted &&
            (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == false
    }
    fun requestMicrophone() {
        if (micBlocked) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun canUseDictation(): Boolean {
        val state = Dictation.state.value
        if (state == Dictation.State.Finishing) return false
        if (state == Dictation.State.Listening || (state as? Dictation.State.Error)?.canRetry == true) return true
        if (microphoneGranted()) return true
        requestMicrophone()
        return false
    }

    // A report restored after the process was stopped asks Google again: the test's result
    // doesn't outlive the process the way the draft does.
    if (report != null) LaunchedEffect(Unit) { if (TestAudio.state.value == TestAudio.State.Idle) TestAudio.send(context) }
    if (!settings.onboarded && !hasMicrophone) {
        Onboarding(::requestMicrophone)
    } else {
        if (!settings.onboarded) LaunchedEffect(Unit) { Prefs.update { it.copy(onboarded = true) } }
        val view = LocalView.current
        if (settings.keepScreenOn || dictation == Dictation.State.Listening) {
            DisposableEffect(view) {
                view.keepScreenOn = true
                onDispose { view.keepScreenOn = false }
            }
        }
        LaunchedEffect(view) {
            var wasListening = Dictation.state.value == Dictation.State.Listening
            Dictation.state.collect { state ->
                val listening = state == Dictation.State.Listening
                if (listening != wasListening) {
                    Haptics.play(view, if (listening) Haptic.START else Haptic.STOP)
                }
                wasListening = listening
            }
        }
        Home(
            settings = settings,
            actions = HomeActions(
                update = Prefs::update,
                openUrl = { open(Intent(Intent.ACTION_VIEW, Uri.parse(it))) },
                reportProblem = {
                    TestAudio.send(context)
                    val languages = if (settings.languagesFromKeyboard) KeyboardLanguages.read(context) else settings.languages
                    // Reading logcat spawns a process: keep it off the main thread.
                    Thread {
                        val draft = Report.collect(BuildConfig.VERSION_NAME, languages)
                        context.mainExecutor.execute { report = draft }
                    }.start()
                },
                copy = { body ->
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("report", body))
                },
                closeReport = { report = null },
                toggleDictation = { if (canUseDictation()) Dictation.toggle(context) },
                holdDictation = { if (canUseDictation()) Dictation.holdInApp(context) else null },
                discardDictation = {
                    Dictation.cancel()
                },
                copyTranscript = { Dictation.copy(context, it) },
                toggleSync = { on ->
                    Prefs.update { it.copy(syncTranscript = on) }
                    if (!on) Dictation.stopWindowsDelivery()
                },
                pressWindowsKey = Dictation::pressWindowsKey,
                pickWindowsFiles = { pickFiles.launch(arrayOf("*/*")) },
                resendTranscript = { Dictation.resendTranscript(context, it) },
                sendClipboard = { Dictation.sendClipboard(context, it) },
                finishDictationWithEnter = { Dictation.stop(sendEnter = true) },
                saveEditedTranscript = Dictation::saveEditedTranscript,
                selectTranscript = Dictation::selectTranscript,
            ),
            version = BuildConfig.VERSION_NAME,
            keyboard = keyboard,
            report = report,
            test = test,
            dictation = dictation,
            transcript = transcript,
            transcriptHistory = transcriptHistory,
            pairedPc = targets.active?.name,
            syncError = syncError,
            manualWindowsInputSending = manualWindowsInputSending,
        )
    }
}

private val DraftSaver = listSaver<Report.Draft?, String>(
    save = { d -> if (d == null) emptyList() else listOf(d.phone, d.log) },
    restore = { if (it.size < 2) null else Report.Draft(it[0], it[1]) },
)
