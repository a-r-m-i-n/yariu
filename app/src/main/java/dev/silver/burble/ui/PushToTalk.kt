package dev.silver.burble.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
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
import dev.silver.burble.Dictation
import dev.silver.burble.R
import dev.silver.burble.message

@Composable
internal fun Transcript(
    transcript: String?,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(stringResource(R.string.transcript_title), style = MaterialTheme.typography.titleMedium)
            key(transcript) {
                Box(
                    Modifier
                        .fillMaxWidth()
                            .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .padding(top = 8.dp),
                ) {
                    Text(
                        transcript ?: stringResource(R.string.transcript_empty),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            if (transcript != null) {
                TextButton(onClick = { onCopy(transcript) }, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.transcript_copy))
                }
            }
        }
    }
}

@Composable
internal fun PushToTalk(
    dictation: Dictation.State,
    onToggle: () -> Unit,
    onHold: () -> (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val listening = dictation == Dictation.State.Listening
    val finishing = dictation == Dictation.State.Finishing
    val action = when {
        listening -> R.string.mic_stop
        dictation is Dictation.State.Error && dictation.canRetry -> R.string.overlay_retry
        else -> R.string.push_to_talk
    }
    val status = when (dictation) {
        Dictation.State.Listening -> R.string.mic_listening
        Dictation.State.Finishing -> R.string.mic_finishing
        is Dictation.State.Error -> dictation.kind.message()
        else -> null
    }
    val actionText = stringResource(action)
    val toggle by rememberUpdatedState(onToggle)
    val hold by rememberUpdatedState(onHold)
    val level by Dictation.level.collectAsStateWithLifecycle()
    val ringLevel by animateFloatAsState(
        targetValue = if (listening) ((level - 0.5f) * 2f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(80),
        label = "microphone level",
    )
    val colors = MaterialTheme.colorScheme

    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (status != null) {
            Text(
                stringResource(status),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        Box(
            Modifier.size(148.dp).drawBehind {
                if (listening) {
                    drawCircle(
                        color = colors.error.copy(alpha = 0.45f + 0.55f * ringLevel),
                        radius = (63f + 5f * ringLevel).dp.toPx(),
                        style = Stroke((2f + 8f * ringLevel).dp.toPx()),
                    )
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .size(120.dp)
                    .semantics {
                        role = Role.Button
                        contentDescription = actionText
                        if (finishing) disabled() else onClick { toggle(); true }
                    }
                    .onKeyEvent {
                        val activate = it.key == Key.Enter || it.key == Key.Spacebar || it.key == Key.DirectionCenter
                        if (activate && it.type == KeyEventType.KeyUp) toggle()
                        activate
                    }
                    .focusable(enabled = !finishing)
                    .pointerInput(finishing) {
                        if (finishing) return@pointerInput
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
                                val stop = hold()
                                try {
                                    while (currentEvent.changes.any { it.id == press.id && it.pressed }) {
                                        awaitPointerEvent().changes.forEach { it.consume() }
                                    }
                                } finally {
                                    stop?.invoke()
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
        Text(actionText, style = MaterialTheme.typography.titleMedium)
    }
}
