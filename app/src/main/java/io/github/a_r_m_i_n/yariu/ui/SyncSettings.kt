package io.github.a_r_m_i_n.yariu.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import io.github.a_r_m_i_n.yariu.R
import io.github.a_r_m_i_n.yariu.WindowsSync
import io.github.a_r_m_i_n.yariu.WindowsSync.Mode
import io.github.a_r_m_i_n.yariu.WindowsSync.Transport
import io.github.a_r_m_i_n.yariu.message
import kotlinx.coroutines.launch

@Composable
internal fun SyncSettings(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val targets by WindowsSync.targets.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var pendingBluetoothQr by remember { mutableStateOf<String?>(null) }
    var pendingBluetoothMode by remember { mutableStateOf<Pair<String, Mode>?>(null) }
    val prompt = stringResource(R.string.sync_scanner_prompt)
    val pair: (String) -> Unit = { qr ->
        busy = true
        error = null
        scope.launch {
            try {
                val failure = WindowsSync.pair(qr)
                if (failure == null) {
                    Toast.makeText(context, R.string.sync_pair_success, Toast.LENGTH_SHORT).show()
                    onBack()
                } else {
                    error = failure.message()
                }
            } finally {
                busy = false
            }
        }
    }
    val bluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val qr = pendingBluetoothQr
        val selection = pendingBluetoothMode
        pendingBluetoothQr = null
        pendingBluetoothMode = null
        when {
            !granted -> error = R.string.sync_bluetooth_permission
            qr != null -> pair(qr)
            selection != null -> WindowsSync.selectMode(selection.first, selection.second)
        }
    }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val qr = result.contents ?: return@rememberLauncherForActivityResult
        if (WindowsSync.isBluetoothOffer(qr) &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingBluetoothQr = qr
            bluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            pair(qr)
        }
    }
    val scan = {
        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setCaptureActivity(PairingScannerActivity::class.java)
            .setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false))
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scan() else error = R.string.sync_camera_permission
    }

    SubScreen(stringResource(R.string.sync_settings), onBack) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val active = targets.active
                Text(
                    if (active == null) stringResource(R.string.sync_no_selected_pc)
                    else stringResource(R.string.sync_active_target, active.name),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (targets.saved.isNotEmpty()) {
                    Text(stringResource(R.string.sync_targets))
                }
            }
        }
        items(targets.saved, key = { it.id }) { target ->
            val selected = target.id == targets.activeId
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).selectable(selected, enabled = !busy, role = Role.RadioButton) {
                            WindowsSync.selectTarget(target.id)
                            error = null
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected, onClick = null, enabled = !busy)
                        Column {
                            Text(target.name)
                            Text(target.address, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = { WindowsSync.forget(target.id); error = null },
                    ) { Text(stringResource(R.string.sync_forget)) }
                }
                if (selected) {
                    val available = target.connections
                    val options = listOfNotNull(
                        (Mode.AUTO to R.string.sync_transport_auto).takeIf { available.network && available.bluetooth },
                        (Mode.NETWORK to Transport.NETWORK.label).takeIf { available.network },
                        (Mode.BLUETOOTH to Transport.BLUETOOTH.label).takeIf { available.bluetooth },
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        options.forEach { (mode, label) ->
                            FilterChip(
                                selected = available.selected == mode,
                                enabled = !busy,
                                onClick = {
                                    error = null
                                    if (mode != Mode.NETWORK && context.checkSelfPermission(
                                            Manifest.permission.BLUETOOTH_CONNECT,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        pendingBluetoothMode = target.id to mode
                                        bluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                    } else {
                                        WindowsSync.selectMode(target.id, mode)
                                    }
                                },
                                label = { Text(stringResource(label)) },
                            )
                        }
                    }
                    if (available.selected == Mode.AUTO) {
                        Text(stringResource(R.string.sync_transport_auto_hint), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
