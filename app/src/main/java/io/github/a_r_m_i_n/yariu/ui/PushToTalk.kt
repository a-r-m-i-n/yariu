package io.github.a_r_m_i_n.yariu.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.a_r_m_i_n.yariu.Dictation
import io.github.a_r_m_i_n.yariu.Dictation.ReleaseAction
import io.github.a_r_m_i_n.yariu.R
import io.github.a_r_m_i_n.yariu.WindowsKeyFavorite
import io.github.a_r_m_i_n.yariu.WindowsSync.DeliveryError
import io.github.a_r_m_i_n.yariu.WindowsSync.KeyStroke
import io.github.a_r_m_i_n.yariu.message
import kotlin.math.hypot

private val pushToTalkGradient = Brush.verticalGradient(listOf(Color(0xFFAE0000), Color(0xFFAF0101)))
private val textPanelActionPadding = 6.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TranscriptPanel(
    transcript: String?,
    onCopy: (String) -> Unit,
    onResend: (String) -> Unit,
    onSendClipboard: (String) -> Unit,
    onSaveEdit: (String) -> Boolean,
    onOpenHistory: () -> Unit,
    editEnabled: Boolean,
    syncEnabled: Boolean,
    resendEnabled: Boolean,
    modifier: Modifier = Modifier,
    syncError: DeliveryError? = null,
) {
    var clipboardSelected by rememberSaveable(syncEnabled) { mutableStateOf(false) }
    val showClipboard = syncEnabled && clipboardSelected
    Card(modifier.fillMaxWidth()) {
        if (syncEnabled) {
            PrimaryTabRow(
                selectedTabIndex = if (showClipboard) 1 else 0,
                containerColor = Color.Transparent,
            ) {
                Tab(
                    selected = !showClipboard,
                    onClick = { clipboardSelected = false },
                    text = { Text(stringResource(R.string.transcript_title)) },
                )
                Tab(
                    selected = showClipboard,
                    onClick = { clipboardSelected = true },
                    text = { Text(stringResource(R.string.clipboard_title)) },
                )
            }
        }
        val contentSpace = Modifier.weight(1f)
        if (showClipboard) {
            ClipboardPreview(
                enabled = resendEnabled,
                onSend = onSendClipboard,
                syncError = syncError,
                modifier = contentSpace,
            )
        } else {
            TranscriptContent(
                transcript = transcript,
                onCopy = onCopy,
                onResend = onResend,
                onSaveEdit = onSaveEdit,
                onOpenHistory = onOpenHistory,
                editEnabled = editEnabled,
                syncEnabled = syncEnabled,
                resendEnabled = resendEnabled,
                syncError = syncError,
                modifier = contentSpace,
            )
        }
    }
}

@Composable
private fun TranscriptContent(
    transcript: String?,
    onCopy: (String) -> Unit,
    onResend: (String) -> Unit,
    onSaveEdit: (String) -> Boolean,
    onOpenHistory: () -> Unit,
    editEnabled: Boolean,
    syncEnabled: Boolean,
    resendEnabled: Boolean,
    syncError: DeliveryError?,
    modifier: Modifier,
) {
    var confirmResend by remember(transcript, syncEnabled, resendEnabled) { mutableStateOf(false) }
    var editingText by rememberSaveable { mutableStateOf<String?>(null) }
    val actionIconColors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary)
    Column(modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
        if (!syncEnabled) {
            Text(
                stringResource(R.string.transcript_title),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        key(transcript) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(top = 8.dp),
            ) {
                if (syncError != null) TextDeliveryError(syncError)
                Text(
                    transcript ?: stringResource(R.string.transcript_empty),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = textPanelActionPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onOpenHistory, colors = actionIconColors) {
                Icon(Icons.Outlined.History, contentDescription = stringResource(R.string.transcript_history))
            }
            if (transcript != null) {
                IconButton(onClick = { onCopy(transcript) }, colors = actionIconColors) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.transcript_copy))
                }
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { editingText = transcript }, enabled = editEnabled) {
                        Text(stringResource(R.string.transcript_edit))
                    }
                    if (syncEnabled) {
                        TextButton(onClick = { confirmResend = true }, enabled = resendEnabled) {
                            Text(stringResource(R.string.transcript_resend))
                        }
                    }
                }
            }
        }
    }
    editingText?.let { original ->
        EditTranscriptDialog(
            original = original,
            enabled = editEnabled,
            onSave = { if (onSaveEdit(it)) editingText = null },
            onDismiss = { editingText = null },
        )
    }
    if (syncEnabled && confirmResend && transcript != null) {
        AlertDialog(
            onDismissRequest = { confirmResend = false },
            title = { Text(stringResource(R.string.transcript_resend_title)) },
            text = { Text(stringResource(R.string.transcript_resend_confirm)) },
            dismissButton = {
                TextButton(onClick = { confirmResend = false }) {
                    Text(stringResource(R.string.mic_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmResend = false
                    onResend(transcript)
                }) {
                    Text(stringResource(R.string.transcript_resend))
                }
            },
        )
    }
}

@Composable
private fun ClipboardPreview(
    enabled: Boolean,
    onSend: (String) -> Unit,
    syncError: DeliveryError?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var hasClip by remember(clipboard, windowFocused) { mutableStateOf(false) }
    var preview by remember(clipboard, windowFocused) { mutableStateOf<String?>(null) }
    DisposableEffect(clipboard, windowFocused) {
        if (clipboard == null || !windowFocused) return@DisposableEffect onDispose {}
        val listener = ClipboardManager.OnPrimaryClipChangedListener {
            val description = clipboard.primaryClipDescription
            hasClip = description != null
            val hasText = description?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true ||
                description?.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) == true
            val clip = if (hasText) clipboard.primaryClip else null
            preview = clip?.let {
                (0 until it.itemCount).mapNotNull { index -> it.getItemAt(index).text }
                    .joinToString("\n").takeIf(String::isNotEmpty)
            }
        }
        clipboard.addPrimaryClipChangedListener(listener)
        listener.onPrimaryClipChanged()
        onDispose { clipboard.removePrimaryClipChangedListener(listener) }
    }

    val text = preview
    val emptyMessage = if (hasClip) R.string.clipboard_no_text else R.string.clipboard_empty
    Column(modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
        key(text) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp),
            ) {
                if (syncError != null) TextDeliveryError(syncError)
                Text(
                    text ?: stringResource(emptyMessage),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = textPanelActionPadding),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                enabled = windowFocused && hasClip,
                onClick = { clipboard?.clearPrimaryClip() },
            ) {
                Text(stringResource(R.string.clipboard_clear))
            }
            TextButton(
                enabled = enabled && windowFocused && text != null,
                onClick = { if (text != null) onSend(text) },
            ) {
                Text(stringResource(R.string.clipboard_send))
            }
        }
    }
}

@Composable
private fun TextDeliveryError(error: DeliveryError) {
    Text(
        error.message(LocalContext.current),
        Modifier.padding(bottom = 8.dp),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun WindowsInputButtons(
    modifier: Modifier,
    keyboardEnabled: Boolean,
    trackpadEnabled: Boolean,
    filesEnabled: Boolean,
    onOpenKeyboard: () -> Unit,
    onOpenTrackpad: () -> Unit,
    onOpenFiles: () -> Unit,
) {
    BoxWithConstraints(modifier.widthIn(max = 116.dp).fillMaxWidth()) {
        val width = maxWidth
        val height = maxHeight
        // On narrow layouts, give the mouse a little more room so the top buttons needn't shrink as much.
        val mouseSize = (height - width / 2).coerceIn(76.dp, 84.dp).coerceAtMost(width)
        // The small circles sit against the top corners and the mouse is centered below.
        // Find the diameter where the horizontal and diagonal edge-to-edge gaps match.
        var lower = minOf(24.dp, width / 4)
        var upper = minOf(width / 2, mouseSize)
        repeat(12) {
            val diameter = (lower + upper) / 2
            val radii = (mouseSize + diameter) / 2
            val horizontalGap = width - diameter * 2
            val diagonalGap = hypot(((width - diameter) / 2).value, (height - radii).value).dp - radii
            if (diagonalGap < horizontalGap) lower = diameter else upper = diameter
        }
        val smallSize = (lower + upper) / 2
        WindowsKeyButton(
            icon = Icons.Filled.AttachFile,
            label = stringResource(R.string.transfer_title),
            enabled = filesEnabled,
            onClick = onOpenFiles,
            modifier = Modifier.align(Alignment.TopStart).size(smallSize),
            iconModifier = Modifier.size(smallSize / 2),
        )
        WindowsKeyButton(
            icon = Icons.Filled.Keyboard,
            label = stringResource(R.string.sync_keyboard),
            enabled = keyboardEnabled,
            onClick = onOpenKeyboard,
            modifier = Modifier.align(Alignment.TopEnd).size(smallSize),
            iconModifier = Modifier.size(smallSize / 2),
        )
        WindowsKeyButton(
            icon = Icons.Filled.Mouse,
            label = stringResource(R.string.trackpad_title),
            enabled = trackpadEnabled,
            onClick = onOpenTrackpad,
            modifier = Modifier.align(Alignment.BottomCenter).size(mouseSize).zIndex(1f),
            iconModifier = Modifier.size(mouseSize * 0.57f),
        )
    }
}

@Composable
internal fun PushToTalk(
    dictation: Dictation.State,
    onToggle: () -> Unit,
    onHold: () -> ((ReleaseAction) -> Unit)?,
    onDiscard: () -> Unit,
    onFinishWithEnter: () -> Unit,
    modifier: Modifier = Modifier,
    syncError: DeliveryError? = null,
    syncEnabled: Boolean = false,
    manualWindowsInputSending: Boolean = false,
    onWindowsKey: (KeyStroke) -> Unit = {},
    onOpenTrackpad: () -> Unit = {},
    onOpenFiles: () -> Unit = {},
    windowsKeyFavorites: List<WindowsKeyFavorite> = emptyList(),
    showWindowsKeyFavorites: Boolean = true,
    onChangeWindowsKeyFavorites: ((List<WindowsKeyFavorite>) -> List<WindowsKeyFavorite>) -> Unit = {},
) {
    val listening = dictation == Dictation.State.Listening
    val finishing = dictation == Dictation.State.Finishing
    val canRetry = (dictation as? Dictation.State.Error)?.canRetry == true
    val action = when {
        listening -> R.string.mic_stop
        canRetry -> R.string.dictation_retry
        else -> R.string.push_to_talk
    }
    val status = when (dictation) {
        Dictation.State.Listening -> stringResource(R.string.mic_listening)
        Dictation.State.Finishing -> stringResource(R.string.mic_finishing)
        is Dictation.State.Error -> if (dictation.kind == syncError?.kind) null
            else dictation.deliveryError?.message(LocalContext.current) ?: stringResource(dictation.kind.message())
        else -> null
    }
    val actionLabels = listOf(R.string.push_to_talk, R.string.mic_stop, R.string.dictation_retry)
    val actionText = stringResource(action)
    val toggle by rememberUpdatedState(onToggle)
    val hold by rememberUpdatedState(onHold)
    val enterAvailable by rememberUpdatedState(syncEnabled)
    var micLeft by remember { mutableFloatStateOf(0f) }
    var discardBoundary by remember { mutableFloatStateOf(Float.NEGATIVE_INFINITY) }
    var enterBoundary by remember { mutableFloatStateOf(Float.POSITIVE_INFINITY) }
    var releaseAction by remember { mutableStateOf(ReleaseAction.FINISH) }
    val level by Dictation.level.collectAsStateWithLifecycle()
    val windowsUndo by Dictation.windowsUndo.collectAsStateWithLifecycle()
    val undo = windowsUndo.takeIf { syncEnabled && !listening && !finishing && !manualWindowsInputSending }
    var confirmUndo by remember(undo) { mutableStateOf(false) }
    var keyboardOpen by remember(syncEnabled, listening, finishing) { mutableStateOf(false) }
    val ringLevel by animateFloatAsState(
        targetValue = if (listening) ((level - 0.5f) * 2f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(80),
        label = "microphone level",
    )
    val colors = MaterialTheme.colorScheme
    val micSize = 132.dp
    val controlRowHeight = micSize + 20.dp
    val micTopInset = (controlRowHeight - micSize) / 2
    val sidePadding = 16.dp
    val sideButtonMaxSize = 96.dp
    val sideButtonSize = Modifier.widthIn(max = sideButtonMaxSize).aspectRatio(1f)
    val undoSize = 48.dp
    val showFavorites = syncEnabled && showWindowsKeyFavorites
    val bodyMedium = MaterialTheme.typography.bodyMedium
    val statusStyle = if (showFavorites) bodyMedium.copy(lineHeight = 16.sp) else bodyMedium
    val statusHeight = with(LocalDensity.current) { statusStyle.lineHeight.toDp() * 2 }
    // The status fits above the microphone without changing the controls' height during dictation.
    val controlsTop = if (showFavorites) (statusHeight + 3.dp - micTopInset).coerceAtLeast(0.dp) else 0.dp

    @Composable fun Controls() {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(top = controlsTop), contentAlignment = Alignment.Center) {
                if (listening || canRetry) {
                    FilledTonalIconButton(
                        onClick = onDiscard,
                        modifier = Modifier.padding(start = sidePadding).then(sideButtonSize),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (releaseAction == ReleaseAction.DISCARD) colors.error else colors.errorContainer,
                            contentColor = if (releaseAction == ReleaseAction.DISCARD) colors.onError else colors.onErrorContainer,
                        ),
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(if (canRetry) R.string.dictation_discard_audio else R.string.mic_cancel),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                } else if (syncEnabled) {
                    WindowsInputButtons(
                        modifier = Modifier.height(micSize),
                        keyboardEnabled = !finishing,
                        trackpadEnabled = !finishing && !manualWindowsInputSending,
                        filesEnabled = !finishing,
                        onOpenKeyboard = { keyboardOpen = true },
                        onOpenTrackpad = {
                            Dictation.clearWindowsUndo()
                            onOpenTrackpad()
                        },
                        onOpenFiles = onOpenFiles,
                    )
                }
            }
            Box(
                Modifier.padding(top = controlsTop).size(controlRowHeight).onGloballyPositioned {
                    discardBoundary = it.positionInRoot().x
                    enterBoundary = discardBoundary + it.size.width
                }.drawBehind {
                    if (listening) {
                        drawCircle(
                            color = colors.error.copy(alpha = 0.45f + 0.55f * ringLevel),
                            radius = (micSize / 2 + (3f + 5f * ringLevel).dp).toPx(),
                            style = Stroke((2f + 8f * ringLevel).dp.toPx()),
                        )
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                val micEnabled = !finishing && !manualWindowsInputSending
                Surface(
                    modifier = Modifier
                        .size(micSize)
                        .onGloballyPositioned { micLeft = it.positionInRoot().x }
                        .semantics {
                            role = Role.Button
                            contentDescription = actionText
                            if (micEnabled) onClick { toggle(); true } else disabled()
                        }
                        .onKeyEvent {
                            val activate = it.key == Key.Enter || it.key == Key.Spacebar || it.key == Key.DirectionCenter
                            if (activate && micEnabled && it.type == KeyEventType.KeyUp) toggle()
                            activate
                        }
                        .focusable(enabled = micEnabled)
                        .pointerInput(micEnabled) {
                            if (!micEnabled) return@pointerInput
                            awaitEachGesture {
                                val press = awaitFirstDown()
                                press.consume()
                                val handled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    waitForUpOrCancellation()?.let {
                                        it.consume()
                                        toggle()
                                    }
                                    true
                                }
                                if (handled == null) {
                                    val finish = hold() ?: return@awaitEachGesture
                                    var released = false
                                    try {
                                        while (!released) {
                                            val change = awaitPointerEvent().changes
                                                .firstOrNull { it.id == press.id } ?: break
                                            if (change.isConsumed) break
                                            val x = micLeft + change.position.x
                                            releaseAction = when {
                                                x <= discardBoundary -> ReleaseAction.DISCARD
                                                enterAvailable && x >= enterBoundary -> ReleaseAction.FINISH_WITH_ENTER
                                                else -> ReleaseAction.FINISH
                                            }
                                            released = !change.pressed
                                            change.consume()
                                        }
                                    } finally {
                                        val actionOnRelease = if (released) releaseAction else ReleaseAction.DISCARD
                                        releaseAction = ReleaseAction.FINISH
                                        finish(actionOnRelease)
                                    }
                                }
                            }
                        },
                    shape = CircleShape,
                    color = when {
                        listening -> colors.error
                        finishing -> colors.surfaceContainerHighest
                        else -> Color.Transparent
                    },
                    contentColor = when {
                        listening -> colors.onError
                        finishing -> colors.primary
                        else -> Color.White
                    },
                ) {
                    Box(
                        modifier = if (listening || finishing) Modifier else Modifier.background(pushToTalkGradient),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (finishing) {
                            CircularProgressIndicator(Modifier.size(36.dp))
                        } else {
                            Icon(
                                if (listening) Icons.Filled.Stop else Icons.Filled.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                            )
                        }
                    }
                }
            }
            if (syncEnabled) {
                BoxWithConstraints(
                    Modifier.weight(1f).align(Alignment.Top),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val enterSize = (maxWidth - sidePadding).coerceIn(0.dp, sideButtonMaxSize)
                    val enterTop = controlsTop + (controlRowHeight - enterSize) / 2
                    WindowsEnterButton(
                        !finishing && !manualWindowsInputSending, onWindowsKey,
                        modifier = Modifier.padding(top = enterTop, end = sidePadding).then(sideButtonSize),
                        onFinishRecording = onFinishWithEnter.takeIf { listening },
                    )
                    if (undo != null) {
                        // Center Undo over Enter's right edge where space allows.
                        val undoWidth = undoSize.coerceAtMost(maxWidth)
                        val enterCenter = if (LocalLayoutDirection.current == LayoutDirection.Ltr) {
                            -sidePadding / 2
                        } else sidePadding / 2
                        val roomToRight = ((maxWidth - undoWidth) / 2 - 4.dp).coerceAtLeast(0.dp)
                        FilledTonalIconButton(
                            onClick = { confirmUndo = true },
                            modifier = Modifier
                                .absoluteOffset(x = (enterCenter + enterSize / 2).coerceAtMost(roomToRight))
                                .padding(top = controlsTop + micTopInset)
                                .size(undoSize),
                        ) {
                            Icon(
                                Icons.Rounded.Replay,
                                contentDescription = stringResource(R.string.sync_undo_title),
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
    }

    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showFavorites) {
            WindowsFavoritesBar(
                favorites = windowsKeyFavorites,
                enabled = !listening && !finishing,
                sending = manualWindowsInputSending,
                onKey = onWindowsKey,
                onRemove = { stroke -> onChangeWindowsKeyFavorites { favorites -> favorites.filterNot { it.stroke == stroke } } },
                onChangeDisplay = { stroke, showSymbols ->
                    onChangeWindowsKeyFavorites { favorites ->
                        favorites.map { if (it.stroke == stroke) it.copy(showSymbols = showSymbols) else it }
                    }
                },
                onChangePadding = { stroke, paddingDp ->
                    onChangeWindowsKeyFavorites { favorites ->
                        favorites.map { if (it.stroke == stroke) it.copy(horizontalPaddingDp = paddingDp) else it }
                    }
                },
                onMove = { stroke, offset ->
                    onChangeWindowsKeyFavorites { favorites ->
                        val index = favorites.indexOfFirst { it.stroke == stroke }
                        val destination = index + offset
                        if (index >= 0 && destination in favorites.indices) {
                            favorites.toMutableList().apply {
                                val favorite = removeAt(index)
                                add(destination, favorite)
                            }
                        } else favorites
                    }
                },
            )
        } else if (status != null) {
            Text(
                status,
                modifier = Modifier.padding(horizontal = 16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = statusStyle,
                textAlign = TextAlign.Center,
            )
        }
        Box(contentAlignment = Alignment.TopCenter) {
            Controls()
            if (showFavorites && status != null) {
                Box(
                    Modifier.padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .height(statusHeight)
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Text(
                        status,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = statusStyle,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.TopCenter) {
            // Measure every label so a wrapped translation cannot move the favorites bar either.
            for (label in actionLabels) {
                Text(
                    stringResource(label),
                    modifier = if (label == action) Modifier
                    else Modifier.alpha(0f).semantics { hideFromAccessibility() },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
    if (keyboardOpen) {
        WindowsKeyboard(
            favorites = windowsKeyFavorites,
            sending = manualWindowsInputSending,
            syncError = syncError,
            onKey = onWindowsKey,
            onFavorite = { stroke ->
                onChangeWindowsKeyFavorites { favorites ->
                    if (favorites.any { it.stroke == stroke }) favorites else favorites + WindowsKeyFavorite(stroke)
                }
            },
            onDismiss = { keyboardOpen = false },
        )
    }
    if (confirmUndo && undo != null) {
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text(stringResource(R.string.sync_undo_title)) },
            text = { Text(stringResource(R.string.sync_undo_warning)) },
            dismissButton = {
                TextButton(onClick = { confirmUndo = false }) {
                    Text(stringResource(R.string.mic_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmUndo = false
                    Dictation.undoWindowsTranscript(undo)
                }) {
                    Text(stringResource(R.string.sync_undo_confirm))
                }
            },
        )
    }
}
