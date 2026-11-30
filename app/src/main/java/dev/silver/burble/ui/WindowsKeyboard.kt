package dev.silver.burble.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardBackspace
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.automirrored.filled.KeyboardTab
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.silver.burble.R
import dev.silver.burble.WindowsSync.DeliveryError
import dev.silver.burble.WindowsSync.KeyStroke
import kotlinx.coroutines.delay

private val keycapShape = RoundedCornerShape(8.dp)
private val keyboardKeyGap = 8.dp
private val keyboardIcon = Modifier.size(36.dp)
private const val BACKSPACE_REPEAT_INTERVAL_MS = 100L

private val enterCombinations = listOf(
    KeyStroke.SHIFT_ENTER to R.string.sync_shift_enter,
    KeyStroke.CTRL_ENTER to R.string.sync_ctrl_enter,
    KeyStroke.SHIFT_CTRL_ENTER to R.string.sync_shift_ctrl_enter,
)

private val tabCombinations = listOf(
    KeyStroke.CTRL_TAB to R.string.sync_key_ctrl_tab,
    KeyStroke.SHIFT_TAB to R.string.sync_key_shift_tab,
    KeyStroke.ALT_TAB to R.string.sync_key_alt_tab,
    KeyStroke.WIN_TAB to R.string.sync_key_win_tab,
)

@Composable
internal fun WindowsKeyboardButton(
    available: Boolean,
    sending: Boolean,
    syncError: DeliveryError?,
    onKey: (KeyStroke) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember(available) { mutableStateOf(false) }
    val label = stringResource(R.string.sync_keyboard)
    WindowsKeyButton(
        icon = Icons.Filled.Keyboard,
        label = label,
        enabled = available && !sending,
        onClick = { open = true },
        modifier = modifier,
        iconModifier = Modifier.size(32.dp),
    )
    if (open) {
        Dialog(
            onDismissRequest = { open = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().safeDrawingPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.matchParentSize().pointerInput(Unit) {
                    detectTapGestures { open = false }
                })
                Surface(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth(0.92f)
                        .heightIn(max = maxHeight * 0.82f)
                        .semantics { paneTitle = label },
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    BoxWithConstraints(Modifier.padding(16.dp)) {
                        // Six key heights, four gaps and extra spacing above the arrows.
                        val keyHeight = minOf(maxWidth / 4, (maxHeight - keyboardKeyGap * 6) / 6)
                            .coerceIn(56.dp, 76.dp)
                        Column(
                            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (syncError != null && !sending) {
                                Text(
                                    syncError.message(LocalContext.current),
                                    modifier = Modifier.padding(bottom = 12.dp)
                                        .semantics { liveRegion = LiveRegionMode.Polite },
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            WindowsKeyboardKeys(keyHeight, onKey)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowsKeyboardKeys(keyHeight: Dp, onKey: (KeyStroke) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(keyboardKeyGap),
        ) {
            val row = Modifier.fillMaxWidth()
            val gap = Arrangement.spacedBy(keyboardKeyGap)
            Row(row, horizontalArrangement = gap) {
                WindowsKeyButton(
                    null,
                    stringResource(R.string.sync_key_escape),
                    enabled = true,
                    onClick = { onKey(KeyStroke.ESCAPE) },
                    modifier = Modifier.weight(1f).height(keyHeight),
                    shape = keycapShape,
                )
                Spacer(Modifier.weight(2f))
                WindowsBackspaceKey(Modifier.weight(2f).height(keyHeight)) { onKey(KeyStroke.BACKSPACE) }
            }
            Row(row, horizontalArrangement = gap) {
                WindowsKeyWithMenu(
                    icon = Icons.AutoMirrored.Filled.KeyboardTab,
                    label = stringResource(R.string.sync_key_tab),
                    menuLabel = stringResource(R.string.sync_keyboard_tab_combinations),
                    key = KeyStroke.TAB,
                    combinations = tabCombinations,
                    enabled = true,
                    onKey = onKey,
                    modifier = Modifier.weight(1.25f).height(keyHeight),
                    shape = keycapShape,
                    iconModifier = keyboardIcon,
                )
                Spacer(Modifier.weight(1.25f))
                WindowsKeyWithMenu(
                    icon = Icons.AutoMirrored.Filled.KeyboardReturn,
                    label = stringResource(R.string.sync_enter),
                    menuLabel = stringResource(R.string.sync_enter_combinations),
                    key = KeyStroke.ENTER,
                    combinations = enterCombinations,
                    enabled = true,
                    onKey = onKey,
                    modifier = Modifier.weight(2.5f).height(keyHeight * 2),
                    shape = keycapShape,
                    iconModifier = keyboardIcon,
                )
            }
            Row(row, horizontalArrangement = gap) {
                WindowsKeyButton(
                    Icons.Filled.Window,
                    stringResource(R.string.sync_key_windows),
                    enabled = true,
                    onClick = { onKey(KeyStroke.WINDOWS) },
                    modifier = Modifier.weight(1f).height(keyHeight),
                    shape = keycapShape,
                    iconModifier = keyboardIcon,
                )
                WindowsKeyButton(
                    Icons.Filled.SpaceBar,
                    stringResource(R.string.sync_key_space),
                    enabled = true,
                    onClick = { onKey(KeyStroke.SPACE) },
                    modifier = Modifier.weight(4f).height(keyHeight),
                    shape = keycapShape,
                    iconModifier = keyboardIcon,
                )
            }
            Column(
                modifier = Modifier.padding(top = keyboardKeyGap * 2),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = gap,
            ) {
                val arrowSize = Modifier.size(keyHeight)
                WindowsKeyButton(
                    Icons.Filled.KeyboardArrowUp,
                    stringResource(R.string.sync_key_up),
                    enabled = true,
                    onClick = { onKey(KeyStroke.UP) },
                    modifier = arrowSize,
                    shape = keycapShape,
                    iconModifier = keyboardIcon,
                )
                Row(horizontalArrangement = gap) {
                    WindowsKeyButton(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        stringResource(R.string.sync_key_left),
                        enabled = true,
                        onClick = { onKey(KeyStroke.LEFT) },
                        modifier = arrowSize,
                        shape = keycapShape,
                        iconModifier = keyboardIcon,
                    )
                    WindowsKeyButton(
                        Icons.Filled.KeyboardArrowDown,
                        stringResource(R.string.sync_key_down),
                        enabled = true,
                        onClick = { onKey(KeyStroke.DOWN) },
                        modifier = arrowSize,
                        shape = keycapShape,
                        iconModifier = keyboardIcon,
                    )
                    WindowsKeyButton(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        stringResource(R.string.sync_key_right),
                        enabled = true,
                        onClick = { onKey(KeyStroke.RIGHT) },
                        modifier = arrowSize,
                        shape = keycapShape,
                        iconModifier = keyboardIcon,
                    )
                }
            }
        }
    }
}

@Composable
private fun WindowsBackspaceKey(modifier: Modifier, onBackspace: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val send by rememberUpdatedState(onBackspace)
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    LaunchedEffect(pressed, longPressTimeout) {
        if (pressed) {
            // The long-click callback sends the first stroke. Only a held press repeats.
            delay(longPressTimeout)
            while (true) {
                delay(BACKSPACE_REPEAT_INTERVAL_MS)
                send()
            }
        }
    }
    WindowsKeyButton(
        icon = Icons.AutoMirrored.Filled.KeyboardBackspace,
        label = stringResource(R.string.sync_key_backspace),
        enabled = true,
        onClick = onBackspace,
        modifier = modifier,
        shape = keycapShape,
        onLongClick = onBackspace,
        interactionSource = interactions,
        iconModifier = keyboardIcon,
    )
}

@Composable
internal fun WindowsEnterButton(
    enabled: Boolean,
    onKey: (KeyStroke) -> Unit,
    modifier: Modifier = Modifier,
    onFinishRecording: (() -> Unit)? = null,
) {
    val icon = Icons.AutoMirrored.Filled.KeyboardReturn
    val iconModifier = Modifier.size(32.dp)
    if (onFinishRecording != null) {
        WindowsKeyButton(
            icon = icon,
            label = stringResource(R.string.sync_finish_with_enter),
            enabled = enabled,
            onClick = onFinishRecording,
            modifier = modifier,
            iconModifier = iconModifier,
        )
        return
    }
    WindowsKeyWithMenu(
        icon = icon,
        label = stringResource(R.string.sync_enter),
        menuLabel = stringResource(R.string.sync_enter_combinations),
        key = KeyStroke.ENTER,
        combinations = enterCombinations,
        enabled = enabled,
        onKey = onKey,
        modifier = modifier,
        iconModifier = iconModifier,
    )
}

@Composable
private fun WindowsKeyWithMenu(
    icon: ImageVector,
    label: String,
    menuLabel: String,
    key: KeyStroke,
    combinations: List<Pair<KeyStroke, Int>>,
    enabled: Boolean,
    onKey: (KeyStroke) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    iconModifier: Modifier = Modifier,
) {
    var menuOpen by remember(enabled) { mutableStateOf(false) }
    Box(modifier, propagateMinConstraints = true) {
        WindowsKeyButton(
            icon = icon,
            label = label,
            enabled = enabled,
            onClick = { onKey(key) },
            onLongClick = { menuOpen = true },
            onLongClickLabel = menuLabel,
            shape = shape,
            iconModifier = iconModifier,
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            combinations.forEach { (combination, labelRes) ->
                DropdownMenuItem(
                    text = { Text(stringResource(labelRes)) },
                    onClick = {
                        menuOpen = false
                        onKey(combination)
                    },
                )
            }
        }
    }
}

@Composable
internal fun WindowsKeyButton(
    icon: ImageVector?,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    interactionSource: MutableInteractionSource? = null,
    iconModifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.size(56.dp),
        shape = shape,
        color = colors.surface,
        contentColor = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
        border = BorderStroke(1.dp, if (enabled) colors.outline else colors.onSurface.copy(alpha = 0.12f)),
    ) {
        Box(
            Modifier.combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel,
                interactionSource = interactionSource,
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (icon == null) {
                Text(label, style = MaterialTheme.typography.titleMedium)
            } else {
                Icon(icon, contentDescription = label, modifier = iconModifier)
            }
        }
    }
}
