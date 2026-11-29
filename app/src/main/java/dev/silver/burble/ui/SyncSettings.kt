package dev.silver.burble.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.silver.burble.Dictation
import dev.silver.burble.R
import dev.silver.burble.WindowsSync
import dev.silver.burble.message
import kotlinx.coroutines.launch

@Composable
internal fun SyncSettings(pairedPc: String?, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val prompt = stringResource(R.string.sync_scanner_prompt)
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val qr = result.contents ?: return@rememberLauncherForActivityResult
        busy = true
        error = null
        scope.launch {
            try {
                error = WindowsSync.pair(qr)?.message()
            } finally {
                busy = false
            }
        }
    }
    val scan = {
        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false))
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scan() else error = R.string.sync_camera_permission
    }

    SubScreen(stringResource(R.string.sync_settings), onBack) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (pairedPc != null) {
                    Text(stringResource(R.string.sync_paired, pairedPc), style = MaterialTheme.typography.titleMedium)
                }
                Text(stringResource(R.string.sync_pair_hint))
                Button(
                    enabled = !busy,
                    onClick = {
                        error = null
                        when {
                            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ->
                                error = R.string.sync_camera_missing
                            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED ->
                                scan()
                            else -> camera.launch(Manifest.permission.CAMERA)
                        }
                    },
                ) { Text(stringResource(R.string.sync_scan)) }
                if (pairedPc != null) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            Dictation.stopWindowsDelivery()
                            WindowsSync.forget()
                            error = null
                        },
                    ) { Text(stringResource(R.string.sync_forget)) }
                }
                if (busy || error != null) {
                    Text(
                        stringResource(if (busy) R.string.sync_pairing else error ?: R.string.sync_failed),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (busy) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
