package io.github.a_r_m_i_n.yariu.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.a_r_m_i_n.yariu.R
import io.github.a_r_m_i_n.yariu.TRANSCRIPT_HISTORY_LIMIT
import io.github.a_r_m_i_n.yariu.TranscriptEntry
import java.util.Date

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TranscriptHistory(
    entries: List<TranscriptEntry>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onBack: () -> Unit,
) {
    SubScreen(stringResource(R.string.transcript_history), onBack) {
        if (entries.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.transcript_history_empty),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
            val context = LocalContext.current
            GroupRow(
                index = index,
                count = entries.size,
                row = { shapes ->
                    SegmentedListItem(
                        onClick = { onSelect(entry.id) },
                        enabled = enabled,
                        shapes = shapes,
                        colors = listColors(),
                        supportingContent = entry.createdAt?.let { time ->
                            {
                                val date = Date(time)
                                Text(
                                    stringResource(
                                        R.string.transcript_history_date,
                                        DateFormat.getDateFormat(context).format(date),
                                        DateFormat.getTimeFormat(context).format(date),
                                    ),
                                )
                            }
                        },
                    ) {
                        Text(entry.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                },
            )
        }
    }
}

@Composable
internal fun EditTranscriptDialog(
    original: String,
    enabled: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by rememberSaveable(original) { mutableStateOf(original) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(R.string.transcript_edit_title)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.transcript_title)) },
                minLines = 3,
                maxLines = 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.mic_cancel)) } },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }, enabled = enabled && draft.isNotBlank() && draft != original) {
                Text(stringResource(R.string.transcript_save))
            }
        },
    )
}

@Composable
internal fun TranscriptHistoryLimitDialog(
    currentLimit: Int,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var limit by rememberSaveable(currentLimit) { mutableIntStateOf(currentLimit) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.transcript_history_limit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Stepped(
                    value = limit,
                    range = TRANSCRIPT_HISTORY_LIMIT,
                    step = 1,
                    label = limit.toString(),
                    onChange = { limit = it },
                )
                Text(stringResource(R.string.transcript_history_limit_hint))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.mic_cancel)) } },
        confirmButton = {
            TextButton(onClick = { onSave(limit) }) {
                Text(stringResource(R.string.transcript_save))
            }
        },
    )
}
