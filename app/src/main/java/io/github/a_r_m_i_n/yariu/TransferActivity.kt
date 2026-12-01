package io.github.a_r_m_i_n.yariu

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.BadParcelableException
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.a_r_m_i_n.yariu.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

class TransferActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val uris = sharedUris(intent)
        setContent { AppTheme { TransferScreen(uris) } }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun TransferScreen(uris: List<Uri>) {
        val fallbackName = stringResource(R.string.transfer_unnamed_file)
        val files by produceState<List<TransferFile>?>(null, uris) {
            value = withContext(Dispatchers.IO) { uris.map { TransferFile.resolve(contentResolver, it, fallbackName) } }
        }
        val targets by WindowsSync.targets.collectAsStateWithLifecycle()
        var targetId by rememberSaveable { mutableStateOf(targets.activeId) }
        val target = targets.saved.firstOrNull { it.id == targetId }
        var chooseTarget by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var job by remember { mutableStateOf<Job?>(null) }
        var sendingFile by remember { mutableStateOf<TransferFile?>(null) }
        val progress = remember { MutableStateFlow(0L) }
        val bytes by progress.collectAsStateWithLifecycle()
        var saved by rememberSaveable { mutableStateOf(0) }
        var started by rememberSaveable { mutableStateOf(false) }
        var failure by rememberSaveable { mutableStateOf<String?>(null) }
        val sending = job != null
        val completed = started && files?.size == saved
        val view = LocalView.current
        if (sending) DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
        val cancel = {
            job?.cancel()
            failure = getString(R.string.transfer_canceled)
        }
        BackHandler(enabled = sending, onBack = cancel)

        Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.transfer_title)) }) }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val selectedFiles = files
                if (uris.isEmpty()) {
                    Text(stringResource(R.string.transfer_no_files))
                } else {
                    if (!started && targets.saved.isEmpty()) {
                        Text(stringResource(R.string.transfer_pair_first))
                    } else {
                        OutlinedButton(enabled = !started, onClick = { chooseTarget = true }) {
                            Text(target?.name ?: stringResource(R.string.transfer_choose_pc), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(expanded = chooseTarget, onDismissRequest = { chooseTarget = false }) {
                            for (pc in targets.saved) {
                                DropdownMenuItem(
                                    text = { Text(pc.name) },
                                    onClick = {
                                        targetId = pc.id
                                        chooseTarget = false
                                    },
                                )
                            }
                        }
                    }
                    if (selectedFiles == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(selectedFiles) { index, file ->
                                val status = when {
                                    index < saved -> stringResource(R.string.transfer_file_saved)
                                    file === sendingFile -> stringResource(R.string.transfer_file_sending)
                                    else -> null
                                }
                                Text(
                                    if (status == null) file.name else "$status · ${file.name}",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }

                if (sending) {
                    val size = sendingFile?.size
                    if (size != null && size > 0) {
                        LinearProgressIndicator(
                            progress = { (bytes.toDouble() / size).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                if (started && selectedFiles != null) {
                    Text(stringResource(R.string.transfer_saved_count, saved, selectedFiles.size))
                }
                val error = failure ?: if (started && !sending && !completed) stringResource(R.string.transfer_canceled) else null
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { if (sending) cancel() else finish() }) {
                        Text(stringResource(if (sending) android.R.string.cancel else R.string.transfer_close))
                    }
                    if (!started && target != null && !selectedFiles.isNullOrEmpty()) {
                        Button(onClick = {
                            started = true
                            val transfer = scope.launch(start = CoroutineStart.LAZY) {
                                val batch = if (selectedFiles.size > 1) UUID.randomUUID() else null
                                try {
                                    for ((index, file) in selectedFiles.withIndex()) {
                                        sendingFile = file
                                        progress.value = 0L
                                        val body = file.body(contentResolver) { progress.value = it }
                                        val result = WindowsSync.sendFile(
                                            target.id, file.name, body, batch, last = index == selectedFiles.lastIndex,
                                        )
                                        failure = result.error(this@TransferActivity)
                                        if (failure != null) break
                                        saved++
                                    }
                                } finally {
                                    sendingFile = null
                                    try {
                                        if (batch != null && saved < selectedFiles.size) {
                                            withContext(NonCancellable) {
                                                withTimeoutOrNull(8_000) { WindowsSync.finishFileBatch(target.id, batch) }
                                            }
                                        }
                                    } finally {
                                        job = null
                                    }
                                }
                            }
                            job = transfer
                            transfer.start()
                        }) { Text(stringResource(R.string.transfer_send)) }
                    }
                }
            }
        }
    }

    private fun sharedUris(intent: Intent): List<Uri> = try {
        val streams: List<*> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList<Uri>()
        }
        val clip = intent.clipData
        val items = if (streams.isEmpty() && clip != null && intent.action in setOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        } else streams
        items.filterIsInstance<Uri>().filter { it.scheme == ContentResolver.SCHEME_CONTENT }.distinct()
    } catch (_: BadParcelableException) {
        emptyList()
    }

    companion object {
        internal fun forPickedFiles(context: Context, uris: List<Uri>): Intent =
            Intent(context, TransferActivity::class.java).apply {
                action = Intent.ACTION_SEND_MULTIPLE
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                clipData = ClipData.newRawUri("Files", uris.first()).apply {
                    uris.drop(1).forEach { addItem(ClipData.Item(it)) }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
    }
}
