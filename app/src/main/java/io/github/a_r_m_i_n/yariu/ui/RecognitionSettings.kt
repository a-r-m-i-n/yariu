package io.github.a_r_m_i_n.yariu.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.a_r_m_i_n.yariu.OfflineModelStatus
import io.github.a_r_m_i_n.yariu.OfflineModels
import io.github.a_r_m_i_n.yariu.R
import io.github.a_r_m_i_n.yariu.RecognitionMode
import io.github.a_r_m_i_n.yariu.Settings
import io.github.a_r_m_i_n.yariu.checkOfflineModels
import io.github.a_r_m_i_n.yariu.downloadOfflineModel
import java.text.Collator
import java.util.Locale

@Composable
internal fun RecognitionSettings(
    settings: Settings,
    keyboard: List<String>,
    actions: HomeActions,
    onLanguages: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val languages = if (settings.languagesFromKeyboard) keyboard else settings.languages
    val language = languages.firstOrNull()?.let { Locale.forLanguageTag(it) }?.toLanguageTag()
        ?: LocalLocale.current.platformLocale.toLanguageTag()
    var models by remember(language) { mutableStateOf<OfflineModels?>(null) }
    var request by remember(language) { mutableStateOf<Pair<Int, String?>>(0 to null) }
    var downloading by remember(language) { mutableStateOf<String?>(null) }
    var downloadResult by remember(language) { mutableStateOf<Pair<String, OfflineModelStatus>?>(null) }
    var showDownloads by remember(language) { mutableStateOf(false) }
    var refreshAfterSettings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(language, request) {
        val target = request.second
        downloadResult = null
        if (target != null) {
            downloading = target
            try {
                downloadResult = target to downloadOfflineModel(context, target)
            } finally {
                downloading = null
            }
        }
        models = checkOfflineModels(context, language)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (refreshAfterSettings) {
            refreshAfterSettings = false
            request = request.first + 1 to null
        }
    }
    val installed = models?.installedLanguages
    val status = models?.primaryStatus
    val downloadable = models?.let { available ->
        if (available.primaryStatus == OfflineModelStatus.NO_SERVICE) return@let emptyList()
        val choices = available.downloadableLanguages.ifEmpty { Languages }.toMutableSet()
        when (available.primaryStatus) {
            OfflineModelStatus.DOWNLOADABLE, OfflineModelStatus.UNKNOWN -> choices.add(language)
            OfflineModelStatus.UNSUPPORTED, OfflineModelStatus.PENDING -> choices.remove(language)
            else -> Unit
        }
        choices - installed.orEmpty().toSet() - available.pendingLanguages.toSet()
    }.orEmpty().sortedWith(compareBy(Collator.getInstance()) { languageName(it) })

    SubScreen(stringResource(R.string.recognition_settings), onBack) {
        item {
            Group(RecognitionMode.entries.map { mode ->
                radioRow(stringResource(mode.label()), stringResource(mode.description()), settings.recognitionMode == mode) {
                    actions.update { it.copy(recognitionMode = mode) }
                }
            })
        }
        item { SectionHeader(stringResource(R.string.recognition_rambler_languages)) }
        item {
            Group(listOf(
                radioRow(
                    stringResource(R.string.languages_keyboard),
                    keyboard.joinToString(", ") { languageName(it) },
                    settings.languagesFromKeyboard,
                ) { actions.update { it.copy(languagesFromKeyboard = true) } },
                radioRow(
                    stringResource(R.string.languages_custom),
                    settings.languages.joinToString(", ") { languageName(it) },
                    !settings.languagesFromKeyboard,
                    onLanguages,
                ),
            ))
        }
        item { SectionHeader(stringResource(R.string.offline_model_heading)) }
        item {
            Group(listOf(contentRow(null, stringResource(R.string.offline_models_installed)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when {
                        status == null -> Text(stringResource(R.string.offline_model_checking))
                        status == OfflineModelStatus.NO_SERVICE -> Text(stringResource(status.label()))
                        installed == null -> Text(stringResource(R.string.offline_models_list_unavailable))
                        installed.isEmpty() -> Text(stringResource(R.string.offline_models_none_installed))
                        else -> installed.sortedWith(compareBy(Collator.getInstance()) { languageName(it) }).forEach { tag ->
                            val name = languageName(tag)
                            Text(if (tag == language) stringResource(R.string.offline_model_primary, name) else name)
                        }
                    }
                    if (status != null && status != OfflineModelStatus.NO_SERVICE &&
                        language !in installed.orEmpty() && downloadResult?.first != language
                    ) {
                        val primary = stringResource(R.string.offline_model_primary, languageName(language))
                        Text(stringResource(R.string.offline_model_download_result, primary, stringResource(status.label())))
                    }
                    downloading?.let {
                        Text(stringResource(R.string.offline_model_downloading, languageName(it)))
                    }
                    downloadResult?.let { (tag, result) ->
                        if (result != OfflineModelStatus.INSTALLED || tag !in installed.orEmpty()) {
                            Text(stringResource(R.string.offline_model_download_result, languageName(tag), stringResource(result.label())))
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            enabled = downloading == null,
                            onClick = {
                                val intent = Intent(AndroidSettings.ACTION_LOCALE_SETTINGS).apply {
                                    // Android Settings' preference highlight is optional on other devices.
                                    putExtra(":settings:show_fragment_args", Bundle().apply {
                                        putString(":settings:fragment_args_key", "speech_preference")
                                    })
                                }
                                refreshAfterSettings = try {
                                    context.startActivity(intent)
                                    true
                                } catch (_: ActivityNotFoundException) {
                                    false
                                } catch (_: SecurityException) {
                                    false
                                }
                                if (!refreshAfterSettings) {
                                    Toast.makeText(context, R.string.offline_models_region_settings_failed, Toast.LENGTH_SHORT).show()
                                }
                            },
                        ) {
                            Text(stringResource(R.string.offline_models_region_settings))
                        }
                        if (downloadable.isNotEmpty()) {
                            TextButton(onClick = { showDownloads = true }, enabled = downloading == null) {
                                Text(stringResource(R.string.offline_models_download_more))
                            }
                        }
                        TextButton(onClick = { request = request.first + 1 to null }, enabled = models != null && downloading == null) {
                            Text(stringResource(R.string.offline_model_refresh))
                        }
                    }
                }
            }))
        }
    }
    if (showDownloads) {
        AlertDialog(
            onDismissRequest = { showDownloads = false },
            title = { Text(stringResource(R.string.offline_models_download_more)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(downloadable, key = { it }) { tag ->
                        TextButton(
                            onClick = {
                                showDownloads = false
                                request = request.first + 1 to tag
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(languageName(tag)) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloads = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

internal fun RecognitionMode.label() = when (this) {
    RecognitionMode.AUTOMATIC -> R.string.recognition_automatic
    RecognitionMode.RAMBLER -> R.string.recognition_rambler
    RecognitionMode.OFFLINE -> R.string.recognition_offline
}

private fun RecognitionMode.description() = when (this) {
    RecognitionMode.AUTOMATIC -> R.string.recognition_automatic_hint
    RecognitionMode.RAMBLER -> R.string.recognition_rambler_hint
    RecognitionMode.OFFLINE -> R.string.recognition_offline_hint
}

private fun OfflineModelStatus.label() = when (this) {
    OfflineModelStatus.INSTALLED -> R.string.offline_model_installed
    OfflineModelStatus.DOWNLOADABLE -> R.string.offline_model_downloadable
    OfflineModelStatus.PENDING -> R.string.offline_model_pending
    OfflineModelStatus.REQUESTED -> R.string.offline_model_requested
    OfflineModelStatus.UNSUPPORTED -> R.string.offline_language_unsupported
    OfflineModelStatus.NO_SERVICE -> R.string.offline_service_unavailable
    OfflineModelStatus.UNKNOWN -> R.string.offline_model_unknown
    OfflineModelStatus.DOWNLOAD_FAILED -> R.string.offline_model_download_failed
}
