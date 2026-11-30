package io.github.a_r_m_i_n.yariu.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.a_r_m_i_n.yariu.Dictation
import io.github.a_r_m_i_n.yariu.Dictation.ReleaseAction
import io.github.a_r_m_i_n.yariu.R
import io.github.a_r_m_i_n.yariu.WindowsKeyFavorite
import io.github.a_r_m_i_n.yariu.WindowsSync.DeliveryError
import io.github.a_r_m_i_n.yariu.WindowsSync.KeyStroke
import io.github.a_r_m_i_n.yariu.message

@Composable
internal fun Transcript(
    transcript: String?,
    onCopy: (String) -> Unit,
    onResend: (String) -> Unit,
    onSaveEdit: (String) -> Boolean,
    onOpenHistory: () -> Unit,
    editEnabled: Boolean,
    syncEnabled: Boolean,
    resendEnabled: Boolean,
    modifier: Modifier = Modifier,
    syncError: DeliveryError? = null,
) {
    var confirmResend by remember(transcript, syncEnabled, resendEnabled) { mutableStateOf(false) }
    var editingText by rememberSaveable { mutableStateOf<String?>(null) }
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.transcript_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = onOpenHistory) {
                    Icon(Icons.Outlined.History, contentDescription = stringResource(R.string.transcript_history))
                }
            }
            key(transcript) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .padding(top = 8.dp),
                ) {
                    if (syncError != null) {
                        Text(
                            syncError.message(LocalContext.current),
                            Modifier.padding(bottom = 8.dp),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(
                        transcript ?: stringResource(R.string.transcript_empty),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            if (transcript != null) {
                Row(Modifier.fillMaxWidth()) {
                    TextButton(onClick = { onCopy(transcript) }) {
                        Text(stringResource(R.string.transcript_copy))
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
    windowsKeyFavorites: List<WindowsKeyFavorite> = emptyList(),
    showWindowsKeyFavorites: Boolean = true,
    onChangeWindowsKeyFavorites: ((List<WindowsKeyFavorite>) -> List<WindowsKeyFavorite>) -> Unit = {},
) {
    val listening = dictation == Dictation.State.Listening
    val finishing = dictation == Dictation.State.Finishing
    val action = when {
        listening -> R.string.mic_stop
        dictation is Dictation.State.Error && dictation.canRetry -> R.string.overlay_retry
        else -> R.string.push_to_talk
    }
    val status = when (dictation) {
        Dictation.State.Listening -> stringResource(R.string.mic_listening)
        Dictation.State.Finishing -> stringResource(R.string.mic_finishing)
        is Dictation.State.Error -> if (dictation.kind == syncError?.kind) null
            else dictation.deliveryError?.message(LocalContext.current) ?: stringResource(dictation.kind.message())
        else -> null
    }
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
    val openKeyboard = { keyboardOpen = true }
    val ringLevel by animateFloatAsState(
        targetValue = if (listening) ((level - 0.5f) * 2f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(80),
        label = "microphone level",
    )
    val colors = MaterialTheme.colorScheme
    val micSize = 132.dp
    val controlRowHeight = micSize + 28.dp
    val sideButtonMaxSize = 96.dp
    val sideButtonSize = Modifier.widthIn(max = sideButtonMaxSize).aspectRatio(1f)
    val undoSize = 48.dp
    val undoGap = 8.dp
    // Reserve room above the controls so the Enter and microphone buttons keep their alignment.
    val undoOverhang = if (syncEnabled) undoSize + undoGap - (controlRowHeight - sideButtonMaxSize) / 2 else 0.dp

    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (status != null) {
            Text(
                status,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        if (syncEnabled && showWindowsKeyFavorites) {
            WindowsFavoritesBar(
                favorites = windowsKeyFavorites,
                enabled = !listening && !finishing,
                sending = manualWindowsInputSending,
                onKey = onWindowsKey,
                onOpenKeyboard = openKeyboard,
                onRemove = { stroke -> onChangeWindowsKeyFavorites { favorites -> favorites.filterNot { it.stroke == stroke } } },
                onChangeDisplay = { stroke, showSymbols ->
                    onChangeWindowsKeyFavorites { favorites ->
                        favorites.map { if (it.stroke == stroke) it.copy(showSymbols = showSymbols) else it }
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
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(top = undoOverhang), contentAlignment = Alignment.Center) {
                if (listening) {
                    FilledTonalIconButton(
                        onClick = onDiscard,
                        modifier = sideButtonSize,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (releaseAction == ReleaseAction.DISCARD) colors.error else colors.errorContainer,
                            contentColor = if (releaseAction == ReleaseAction.DISCARD) colors.onError else colors.onErrorContainer,
                        ),
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.mic_cancel),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                } else if (syncEnabled) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!showWindowsKeyFavorites) {
                            WindowsKeyButton(
                                icon = Icons.Filled.Keyboard,
                                label = stringResource(R.string.sync_keyboard),
                                enabled = !finishing,
                                onClick = openKeyboard,
                                modifier = Modifier.size(64.dp),
                                iconModifier = Modifier.size(32.dp),
                            )
                        }
                        WindowsKeyButton(
                            icon = Icons.Filled.Mouse,
                            label = stringResource(R.string.trackpad_title),
                            enabled = !finishing && !manualWindowsInputSending,
                            onClick = {
                                Dictation.clearWindowsUndo()
                                onOpenTrackpad()
                            },
                            modifier = if (showWindowsKeyFavorites) sideButtonSize else Modifier.size(64.dp),
                            iconModifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
            Box(
                Modifier.padding(top = undoOverhang).size(controlRowHeight).onGloballyPositioned {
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
                        else -> colors.primary
                    },
                    contentColor = when {
                        listening -> colors.onError
                        finishing -> colors.primary
                        else -> colors.onPrimary
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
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
                    val enterSize = maxWidth.coerceAtMost(sideButtonMaxSize)
                    val enterTop = undoOverhang + (controlRowHeight - enterSize) / 2
                    Column(
                        modifier = Modifier.padding(top = enterTop - undoSize - undoGap),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(undoGap),
                    ) {
                        if (undo != null) {
                            FilledTonalIconButton(
                                onClick = { confirmUndo = true },
                                modifier = Modifier.size(undoSize),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = stringResource(R.string.sync_undo_title),
                                )
                            }
                        } else {
                            Spacer(Modifier.size(undoSize))
                        }
                        WindowsEnterButton(
                            !finishing && !manualWindowsInputSending, onWindowsKey,
                            modifier = sideButtonSize,
                            onFinishRecording = onFinishWithEnter.takeIf { listening },
                        )
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
        Text(actionText, style = MaterialTheme.typography.titleMedium)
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
