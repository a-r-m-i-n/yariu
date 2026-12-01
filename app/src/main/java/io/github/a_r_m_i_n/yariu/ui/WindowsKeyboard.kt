package io.github.a_r_m_i_n.yariu.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.a_r_m_i_n.yariu.R as Res
import io.github.a_r_m_i_n.yariu.WindowsKey
import io.github.a_r_m_i_n.yariu.WindowsKey.*
import io.github.a_r_m_i_n.yariu.WindowsKeyFavorite
import io.github.a_r_m_i_n.yariu.WindowsModifier
import io.github.a_r_m_i_n.yariu.WindowsSync.DeliveryError
import io.github.a_r_m_i_n.yariu.WindowsSync.KeyStroke
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val keycapShape = RoundedCornerShape(8.dp)
private const val BACKSPACE_REPEAT_INTERVAL_MS = 100L

private val enterCombinations = listOf(
    KeyStroke.SHIFT_ENTER to Res.string.sync_shift_enter,
    KeyStroke.CTRL_ENTER to Res.string.sync_ctrl_enter,
    KeyStroke.SHIFT_CTRL_ENTER to Res.string.sync_shift_ctrl_enter,
)

private enum class KeyboardPage(val label: Int, val rows: List<List<WindowsKey>>, val largeLabels: Boolean = false) {
    LETTERS(
        Res.string.sync_key_page_letters,
        listOf(
            listOf(Q, W, E, R, T, Y, U, I, O, P),
            listOf(A, S, D, F, G, H, J, K, L),
            listOf(Z, X, C, V, B, N, M),
            listOf(ESCAPE, TAB, SPACE, BACKSPACE, ENTER),
        ),
    ),
    NUMBERS(
        Res.string.sync_key_page_numbers,
        listOf(
            listOf(DIGIT7, DIGIT8, DIGIT9, NUMPAD_DIVIDE),
            listOf(DIGIT4, DIGIT5, DIGIT6, NUMPAD_MULTIPLY),
            listOf(DIGIT1, DIGIT2, DIGIT3, NUMPAD_SUBTRACT),
            listOf(DIGIT0, NUMPAD_DECIMAL, NUMPAD_ADD),
        ),
        largeLabels = true,
    ),
    SYMBOLS(
        Res.string.sync_key_page_symbols,
        listOf(
            listOf(GRAVE, MINUS, EQUALS, BACKSLASH),
            listOf(LEFT_BRACKET, RIGHT_BRACKET, SEMICOLON, APOSTROPHE),
            listOf(COMMA, PERIOD, SLASH, ISO),
        ),
        largeLabels = true,
    ),
    MORE(
        Res.string.sync_key_page_more,
        listOf(
            listOf(F1, F2, F3, F4, F5, F6),
            listOf(F7, F8, F9, F10, F11, F12),
            listOf(PRINT_SCREEN, SCROLL_LOCK, PAUSE, MENU, INSERT, DELETE),
            listOf(CAPS_LOCK, HOME, END, PAGE_UP, PAGE_DOWN),
            listOf(LEFT, UP, DOWN, RIGHT),
        ),
    ),
}

@Composable
internal fun WindowsFavoritesBar(
    favorites: List<WindowsKeyFavorite>,
    enabled: Boolean,
    sending: Boolean,
    onKey: (KeyStroke) -> Unit,
    onRemove: (KeyStroke) -> Unit,
    onChangeDisplay: (KeyStroke, Boolean) -> Unit,
    onChangePadding: (KeyStroke, Int) -> Unit,
    onMove: (KeyStroke, Int) -> Unit,
) {
    val label = stringResource(Res.string.sync_key_favorites)
    val scrollState = rememberScrollState()
    var scrollPositionInitialized by rememberSaveable { mutableStateOf(false) }
    var paddingDraft by remember { mutableStateOf<WindowsKeyFavorite?>(null) }
    val draft = paddingDraft

    LaunchedEffect(scrollState) {
        if (!scrollPositionInitialized) {
            val maxScroll = snapshotFlow { scrollState.maxValue }.first { it != Int.MAX_VALUE }
            scrollState.scrollTo(maxScroll / 2)
            scrollPositionInitialized = true
        }
    }

    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .heightIn(min = 48.dp)
            .drawWithContent {
                if (scrollPositionInitialized || scrollState.maxValue == 0) drawContent()
            }
            .horizontalScroll(scrollState)
            .semantics { paneTitle = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (favorites.isEmpty()) {
            Text(
                stringResource(Res.string.sync_key_favorites_empty),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        favorites.forEachIndexed { index, favorite ->
            key(favorite.stroke) {
                WindowsFavorite(
                    favorite = if (draft?.stroke == favorite.stroke) draft else favorite,
                    enabled = enabled && !sending,
                    onKey = onKey,
                    onRemove = onRemove,
                    onChangeDisplay = onChangeDisplay,
                    onEditPadding = { paddingDraft = favorite },
                    onMove = onMove,
                    canMoveEarlier = index > 0,
                    canMoveLater = index < favorites.lastIndex,
                )
            }
        }
    }
    if (draft != null) {
        WindowsFavoritePaddingDialog(
            paddingDp = draft.horizontalPaddingDp,
            onChange = { paddingDraft = draft.copy(horizontalPaddingDp = it) },
            onDismiss = { paddingDraft = null },
            onConfirm = {
                onChangePadding(draft.stroke, draft.horizontalPaddingDp)
                paddingDraft = null
            },
        )
    }
}

@Composable
private fun WindowsFavoritePaddingDialog(
    paddingDp: Int,
    onChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.sync_key_favorite_padding)) },
        text = {
            Stepped(
                value = paddingDp,
                range = WindowsKeyFavorite.HORIZONTAL_PADDING_RANGE,
                step = 4,
                label = stringResource(Res.string.sync_key_favorite_padding_value, paddingDp),
                onChange = onChange,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(Res.string.done)) }
        },
        dismissButton = {
            TextButton(onClick = { onChange(WindowsKeyFavorite.DEFAULT_HORIZONTAL_PADDING_DP) }) {
                Text(stringResource(Res.string.sync_key_favorite_padding_reset))
            }
        },
    )
}

@Composable
private fun WindowsFavorite(
    favorite: WindowsKeyFavorite,
    enabled: Boolean,
    onKey: (KeyStroke) -> Unit,
    onRemove: (KeyStroke) -> Unit,
    onChangeDisplay: (KeyStroke, Boolean) -> Unit,
    onEditPadding: () -> Unit,
    onMove: (KeyStroke, Int) -> Unit,
    canMoveEarlier: Boolean,
    canMoveLater: Boolean,
) {
    var menuOpen by remember(enabled) { mutableStateOf(false) }
    val stroke = favorite.stroke
    Box {
        WindowsFavoriteKeycap(
            favorite = favorite,
            enabled = enabled,
            modifier = Modifier.combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClick = { onKey(stroke) },
                onLongClick = { menuOpen = true },
                onLongClickLabel = stringResource(Res.string.sync_key_favorite_edit),
            ),
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = {
                    Text(stringResource(
                        if (favorite.showSymbols) Res.string.sync_key_favorite_show_names
                        else Res.string.sync_key_favorite_show_symbols,
                    ))
                },
                onClick = {
                    menuOpen = false
                    onChangeDisplay(stroke, !favorite.showSymbols)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.sync_key_favorite_padding)) },
                onClick = {
                    menuOpen = false
                    onEditPadding()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.sync_key_favorite_move_earlier)) },
                enabled = canMoveEarlier,
                onClick = { menuOpen = false; onMove(stroke, -1) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.sync_key_favorite_move_later)) },
                enabled = canMoveLater,
                onClick = { menuOpen = false; onMove(stroke, 1) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.sync_key_favorite_remove)) },
                onClick = { menuOpen = false; onRemove(stroke) },
            )
        }
    }
}

@Composable
private fun WindowsFavoriteKeycap(
    favorite: WindowsKeyFavorite,
    modifier: Modifier,
    enabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val stroke = favorite.stroke
    val keys = WindowsModifier.entries.filter { it in stroke.modifiers }.map { it.key } + stroke.key
    val label = keys.map { keyDescription(it) }.joinToString(" ")
    Surface(
        shape = keycapShape,
        color = colors.surface,
        contentColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
        border = BorderStroke(1.dp, if (enabled) colors.outline else colors.outlineVariant),
    ) {
        Box(
            modifier.heightIn(min = 48.dp).padding(horizontal = favorite.horizontalPaddingDp.dp),
            contentAlignment = Alignment.Center,
        ) {
            val labelSemantics = Modifier.clearAndSetSemantics { contentDescription = label }
            if (favorite.showSymbols) {
                Row(
                    labelSemantics,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    keys.forEach { key ->
                        val icon = when (key) {
                            TAB -> Res.drawable.ic_windows_tab
                            SHIFT -> Res.drawable.ic_windows_shift
                            ENTER -> Res.drawable.ic_windows_enter
                            else -> null
                        }
                        if (icon != null) {
                            Icon(painterResource(icon), contentDescription = null)
                        } else {
                            val style = when (key) {
                                CONTROL, ALT -> MaterialTheme.typography.labelLarge
                                else -> MaterialTheme.typography.titleLarge
                            }
                            Text(keySymbol(key), style = style)
                        }
                    }
                }
            } else {
                Text(label, labelSemantics, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun WindowsKeyboard(
    favorites: List<WindowsKeyFavorite>,
    sending: Boolean,
    syncError: DeliveryError?,
    onKey: (KeyStroke) -> Unit,
    onFavorite: (KeyStroke) -> Unit,
    onDismiss: () -> Unit,
) {
    var modifiers by remember { mutableStateOf(emptySet<WindowsModifier>()) }
    var saving by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Int?>(null) }
    val activate: (WindowsKey, Set<WindowsModifier>) -> Unit = { key, selected ->
        val stroke = KeyStroke(key, selected)
        modifiers = emptySet()
        if (saving) {
            val alreadySaved = favorites.any { it.stroke == stroke }
            if (!alreadySaved) onFavorite(stroke)
            feedback = if (alreadySaved) Res.string.sync_key_favorite_exists else Res.string.sync_key_favorite_added
            saving = false
        } else {
            feedback = null
            onKey(stroke)
        }
    }

    val title = stringResource(Res.string.sync_keyboard)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(0.96f).semantics { paneTitle = title },
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    WindowsKeyButton(
                        icon = Icons.Filled.Star,
                        label = stringResource(Res.string.sync_key_favorite_add),
                        enabled = true,
                        selected = saving,
                        onClick = { saving = !saving; feedback = null },
                        modifier = Modifier.size(48.dp),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.sync_key_close_keyboard))
                    }
                }
                val deliveryError = syncError?.takeUnless { saving || sending || feedback != null }
                val status = when {
                    saving -> stringResource(Res.string.sync_key_favorite_capture)
                    deliveryError != null -> deliveryError.message(LocalContext.current)
                    else -> stringResource(feedback ?: Res.string.sync_key_modifier_hint)
                }
                Text(
                    status,
                    Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (deliveryError != null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    val pagerState = rememberPagerState { KeyboardPage.entries.size }
                    val scope = rememberCoroutineScope()
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        WindowsModifier.entries.forEach { modifier ->
                            WindowsKeyButton(
                                icon = null,
                                label = modifier.key.label,
                                enabled = true,
                                selected = modifier in modifiers,
                                onClick = {
                                    modifiers = if (modifier in modifiers) modifiers - modifier else modifiers + modifier
                                    feedback = null
                                },
                                onLongClick = { activate(modifier.key, emptySet()) },
                                onLongClickLabel = stringResource(
                                    if (saving) Res.string.sync_key_favorite_modifier_alone else Res.string.sync_key_send_modifier_alone,
                                ),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = keycapShape,
                                labelStyle = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    val pressKey: (WindowsKey) -> Unit = { activate(it, modifiers) }
                    PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                        KeyboardPage.entries.forEachIndexed { index, page ->
                            Tab(
                                selected = pagerState.currentPage == index,
                                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                            ) {
                                Text(
                                    stringResource(page.label),
                                    Modifier.heightIn(min = 48.dp).wrapContentHeight(),
                                    style = MaterialTheme.typography.labelLarge,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.Top,
                        // Measure every page so the overlay stays the same height when switching.
                        beyondViewportPageCount = KeyboardPage.entries.lastIndex,
                    ) { index ->
                        val page = KeyboardPage.entries[index]
                        val typography = MaterialTheme.typography
                        val labelStyle = if (page.largeLabels) typography.headlineSmall else typography.labelMedium
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            page.rows.forEach { keys ->
                                WindowsKeyboardRow(
                                    keys = keys,
                                    labelStyle = labelStyle,
                                    repeatBackspace = modifiers.isEmpty() && !saving,
                                    onKey = pressKey,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowsKeyboardRow(
    keys: List<WindowsKey>,
    labelStyle: TextStyle,
    repeatBackspace: Boolean,
    onKey: (WindowsKey) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        keys.forEach { key ->
            val modifier = Modifier.weight(if (key == SPACE || key == DIGIT0) 2f else 1f).heightIn(min = 44.dp)
            val press = { onKey(key) }
            if (key == BACKSPACE && repeatBackspace) {
                WindowsBackspaceKey(modifier, press)
            } else {
                KeyboardKeycap(key, modifier, onClick = press, labelStyle = labelStyle)
            }
        }
    }
}

@Composable
private fun keyDescription(key: WindowsKey): String = when (key) {
    ESCAPE -> stringResource(Res.string.sync_key_escape)
    PRINT_SCREEN -> stringResource(Res.string.sync_key_print_screen)
    SCROLL_LOCK -> stringResource(Res.string.sync_key_scroll_lock)
    BACKSPACE -> stringResource(Res.string.sync_key_backspace)
    CAPS_LOCK -> stringResource(Res.string.sync_key_caps_lock)
    INSERT -> stringResource(Res.string.sync_key_insert)
    DELETE -> stringResource(Res.string.sync_key_delete)
    PAGE_UP -> stringResource(Res.string.sync_key_page_up)
    PAGE_DOWN -> stringResource(Res.string.sync_key_page_down)
    CONTROL -> stringResource(Res.string.sync_key_control)
    LEFT -> stringResource(Res.string.sync_key_left)
    UP -> stringResource(Res.string.sync_key_up)
    DOWN -> stringResource(Res.string.sync_key_down)
    RIGHT -> stringResource(Res.string.sync_key_right)
    WINDOWS -> stringResource(Res.string.sync_key_windows)
    NUMPAD_ADD -> stringResource(Res.string.sync_key_numpad_add)
    NUMPAD_SUBTRACT -> stringResource(Res.string.sync_key_numpad_subtract)
    NUMPAD_MULTIPLY -> stringResource(Res.string.sync_key_numpad_multiply)
    NUMPAD_DIVIDE -> stringResource(Res.string.sync_key_numpad_divide)
    NUMPAD_DECIMAL -> stringResource(Res.string.sync_key_numpad_decimal)
    else -> key.label
}

private fun keySymbol(key: WindowsKey): String = when (key) {
    ESCAPE -> "⎋"
    CAPS_LOCK -> "⇪"
    SPACE -> "␣"
    DELETE -> "⌦"
    PAGE_UP -> "⇞"
    PAGE_DOWN -> "⇟"
    WINDOWS -> "⊞"
    MENU -> "☰"
    else -> key.label
}

@Composable
private fun KeyboardKeycap(
    key: WindowsKey,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    labelStyle: TextStyle = MaterialTheme.typography.labelMedium,
) {
    WindowsKeyButton(
        icon = null,
        label = key.label,
        description = keyDescription(key),
        enabled = true,
        onClick = onClick,
        modifier = modifier,
        shape = keycapShape,
        onLongClick = onLongClick,
        interactionSource = interactionSource,
        labelStyle = labelStyle,
    )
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
    KeyboardKeycap(BACKSPACE, modifier, onBackspace, onBackspace, interactions)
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
            label = stringResource(Res.string.sync_finish_with_enter),
            enabled = enabled,
            onClick = onFinishRecording,
            modifier = modifier,
            iconModifier = iconModifier,
        )
        return
    }
    var menuOpen by remember(enabled) { mutableStateOf(false) }
    Box(modifier, propagateMinConstraints = true) {
        WindowsKeyButton(
            icon = icon,
            label = stringResource(Res.string.sync_enter),
            enabled = enabled,
            onClick = { onKey(KeyStroke.ENTER) },
            onLongClick = { menuOpen = true },
            onLongClickLabel = stringResource(Res.string.sync_enter_combinations),
            iconModifier = iconModifier,
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            enterCombinations.forEach { (combination, labelRes) ->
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
    selected: Boolean? = null,
    labelStyle: TextStyle = MaterialTheme.typography.titleMedium,
    description: String = label,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.size(56.dp),
        shape = shape,
        color = if (selected == true) colors.primaryContainer else colors.surface,
        contentColor = when {
            !enabled -> colors.onSurface.copy(alpha = 0.38f)
            selected == true -> colors.onPrimaryContainer
            else -> colors.primary
        },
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
            ).semantics { if (selected != null) this.selected = selected },
            contentAlignment = Alignment.Center,
        ) {
            if (icon == null) {
                Text(
                    label,
                    Modifier.clearAndSetSemantics { contentDescription = description },
                    style = labelStyle,
                    textAlign = TextAlign.Center,
                )
            } else {
                Icon(icon, contentDescription = description, modifier = iconModifier)
            }
        }
    }
}
