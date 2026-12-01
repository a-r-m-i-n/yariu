package io.github.a_r_m_i_n.yariu.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.a_r_m_i_n.yariu.R
import io.github.a_r_m_i_n.yariu.WindowsSync
import io.github.a_r_m_i_n.yariu.WindowsSync.TrackpadEvent
import io.github.a_r_m_i_n.yariu.WindowsSync.TrackpadState
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WindowsTrackpad(active: Boolean, onBack: () -> Unit) {
    val targets by WindowsSync.targets.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(active, targets.revision, attempt) { mutableStateOf<TrackpadState>(TrackpadState.Connecting) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, targets.revision, attempt, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            state = TrackpadState.Connecting
            try {
                WindowsSync.trackpad().collect { state = it }
            } finally {
                // Keep an error visible until retry, but stop taking input as soon as the session ends.
                if (state is TrackpadState.Connected) state = TrackpadState.Connecting
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.trackpad_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                }
            },
        )
    }) { padding ->
        val current = state
        if (current is TrackpadState.Connected) {
            TrackpadControls(current, Modifier.fillMaxSize().padding(padding).padding(16.dp))
        } else {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource((current as? TrackpadState.Failed)?.message ?: R.string.trackpad_connecting),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    textAlign = TextAlign.Center,
                )
                if (current is TrackpadState.Failed && targets.active != null) {
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.trackpad_retry)) }
                }
            }
        }
    }
}

@Composable
private fun TrackpadControls(connection: TrackpadState.Connected, modifier: Modifier) {
    var leftHeld by remember(connection) { mutableStateOf(false) }
    var rightHeld by remember(connection) { mutableStateOf(false) }
    var tapDragging by remember(connection) { mutableStateOf(false) }
    var showPinchError by remember(connection) { mutableStateOf(false) }
    fun updateLeftButton(held: Boolean, dragging: Boolean) {
        val wasDown = leftHeld || tapDragging
        leftHeld = held
        tapDragging = dragging
        val isDown = held || dragging
        if (wasDown != isDown) {
            connection.send(if (isDown) TrackpadEvent.LEFT_DOWN else TrackpadEvent.LEFT_UP)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val pinchError = connection.pinchError
        if (showPinchError && pinchError != null) {
            Text(stringResource(pinchError), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f).pointerInput(connection) {
                trackpadGestures(
                    connection,
                    mouseButtonHeld = { leftHeld || rightHeld },
                    onDragChange = { updateLeftButton(leftHeld, it) },
                    onPinchUnavailable = { showPinchError = true },
                )
            },
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = MaterialTheme.shapes.large,
        ) {}
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MouseButton(
                stringResource(R.string.trackpad_left_button), connection, TrackpadEvent.LEFT_CLICK, Modifier.weight(1f),
                onHoldChange = { updateLeftButton(it, tapDragging) },
            )
            MouseButton(
                stringResource(R.string.trackpad_right_button), connection, TrackpadEvent.RIGHT_CLICK, Modifier.weight(1f),
                onHoldChange = {
                    rightHeld = it
                    connection.send(if (it) TrackpadEvent.RIGHT_DOWN else TrackpadEvent.RIGHT_UP)
                },
            )
        }
    }
}

@Composable
private fun MouseButton(
    label: String,
    connection: TrackpadState.Connected,
    click: TrackpadEvent,
    modifier: Modifier,
    onHoldChange: (Boolean) -> Unit,
) {
    var pressed by remember(connection) { mutableStateOf(false) }
    Surface(
        modifier = modifier.heightIn(min = 56.dp)
            .semantics {
                role = Role.Button
                onClick { connection.send(click); true }
            }
            .onKeyEvent {
                val activate = it.key == Key.Enter || it.key == Key.Spacebar || it.key == Key.DirectionCenter
                if (activate && it.type == KeyEventType.KeyUp) connection.send(click)
                activate
            }
            .focusable()
            .pointerInput(connection, click) {
                awaitEachGesture {
                    val finger = awaitFirstDown()
                    finger.consume()
                    pressed = true
                    onHoldChange(true)
                    try {
                        do {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == finger.id } ?: break
                            if (change.isConsumed) break
                            change.consume()
                        } while (change.pressed)
                    } finally {
                        pressed = false
                        onHoldChange(false)
                    }
                }
            },
        shape = MaterialTheme.shapes.medium,
        color = if (pressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
            Text(label, textAlign = TextAlign.Center)
        }
    }
}

private suspend fun PointerInputScope.trackpadGestures(
    connection: TrackpadState.Connected,
    mouseButtonHeld: () -> Boolean,
    onDragChange: (Boolean) -> Unit,
    onPinchUnavailable: () -> Unit,
) {
    val swipeDistance = 56.dp.toPx()
    val wheelDistance = 36.dp.toPx()
    // Windows takes touchpad coordinates in hundredths of a millimeter (160 dp per inch).
    val touchpadUnits = 2540f / (160f * density)
    val touchSlop = viewConfiguration.touchSlop
    val doubleTapDistance = 100.dp.toPx()
    val doubleTapTimeout = viewConfiguration.doubleTapTimeoutMillis
    val doubleTapWindow = viewConfiguration.doubleTapMinTimeMillis..doubleTapTimeout
    val moveScale = 1.8f / density
    var previousTap: PointerInputChange? = null
    awaitEachGesture {
        val prior = previousTap
        previousTap = null
        // Windows can act on a double-click as soon as the second down arrives. Wait to see
        // whether a second touch is a click or a drag before sending the first click.
        val nextDown = prior?.let { withTimeoutOrNull(doubleTapTimeout) { awaitFirstDown() } }
        if (prior != null && nextDown == null) connection.send(TrackpadEvent.LEFT_CLICK)
        val first = nextDown ?: awaitFirstDown()
        first.consume()
        var pendingFirstClick = nextDown != null &&
            first.uptimeMillis - prior.uptimeMillis in doubleTapWindow &&
            (first.position - prior.position).getDistance() <= doubleTapDistance && !mouseButtonHeld()
        if (nextDown != null && !pendingFirstClick) connection.send(TrackpadEvent.LEFT_CLICK)
        var fingerCount = 1
        var ending = false
        var tap = !mouseButtonHeld()
        var distance = Offset.Zero
        var moved = false
        var carry = Offset.Zero
        var spanChange = 0f
        var pinching = false
        var nativePanning = false
        var swipeSent = false
        var dragging = false

        try {
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.any { it.isConsumed }) break
                val fingers = event.changes.filter { it.pressed }
                event.changes.forEach { it.consume() }
                tap = tap && !mouseButtonHeld()
                if (fingers.isEmpty()) {
                    val last = event.changes.firstOrNull { it.id == first.id }
                    if (pendingFirstClick) connection.send(TrackpadEvent.LEFT_CLICK)
                    if (tap && last != null && !moved && last.uptimeMillis - first.uptimeMillis <= 250L &&
                        (last.position - first.position).getDistance() < touchSlop
                    ) {
                        if (pendingFirstClick) connection.send(TrackpadEvent.LEFT_CLICK) else previousTap = last
                    }
                    break
                }

                // After fingers lift, wait for the next gesture instead of changing scroll into movement.
                if (pinching && fingers.size != 2) break
                if (fingers.size < fingerCount) {
                    if (nativePanning) break
                    ending = true
                }
                if (ending) continue
                if (fingers.size != fingerCount || fingers.any { !it.previousPressed }) {
                    if (dragging || pinching) break
                    if (nativePanning) {
                        connection.send(TrackpadEvent.PAN_END)
                        nativePanning = false
                    }
                    if (pendingFirstClick) {
                        connection.send(TrackpadEvent.LEFT_CLICK)
                        pendingFirstClick = false
                    }
                    fingerCount = fingers.size
                    tap = false
                    distance = Offset.Zero
                    moved = false
                    carry = Offset.Zero
                    spanChange = 0f
                    continue
                }

                val delta = fingers.fold(Offset.Zero) { total, finger ->
                    total + (finger.position - finger.previousPosition)
                } / fingerCount.toFloat()
                val span = if (fingerCount == 2) (fingers[0].position - fingers[1].position).getDistance() else 0f
                val previousSpan = if (fingerCount == 2) {
                    (fingers[0].previousPosition - fingers[1].previousPosition).getDistance()
                } else 0f
                distance += delta
                spanChange += span - previousSpan
                val startDrag = !moved && pendingFirstClick && tap
                val starting = !moved
                if (!moved) {
                    if (fingerCount == 2) {
                        val pan = distance.getDistance()
                        val pinch = abs(spanChange)
                        // Keep the chosen gesture until the fingers lift, even if their spacing drifts.
                        pinching = pinch >= touchSlop * 1.5f && pinch > pan * 1.5f
                        if (!pinching && pan < touchSlop) continue
                    } else if (distance.getDistance() < touchSlop) continue
                    moved = true
                }
                when (fingerCount) {
                    1 -> {
                        // Commit the held click before moving the cursor. A second tap without motion stays a click.
                        if (startDrag) {
                            pendingFirstClick = false
                            dragging = true
                            onDragChange(true)
                        }
                        carry += (if (startDrag) distance else delta) * moveScale
                        val x = carry.x.toInt()
                        val y = carry.y.toInt()
                        if (x != 0 || y != 0) {
                            connection.send(TrackpadEvent.MOVE, x, y)
                            carry -= Offset(x.toFloat(), y.toFloat())
                        }
                    }
                    2 -> {
                        if (pinching) {
                            if (connection.pinchError != null) {
                                onPinchUnavailable()
                                break
                            }
                            if (starting) {
                                connection.send(TrackpadEvent.PINCH_START, x = ((span - spanChange) * touchpadUnits).toInt())
                            }
                            if (span != previousSpan) {
                                connection.send(TrackpadEvent.PINCH_UPDATE, x = (span * touchpadUnits).toInt())
                            }
                            continue
                        }
                        if (connection.nativePan) {
                            if (starting) {
                                connection.send(TrackpadEvent.PAN_START)
                                nativePanning = true
                            }
                            carry += (if (starting) distance else delta) * touchpadUnits
                            val x = carry.x.toInt()
                            val y = carry.y.toInt()
                            if (x != 0 || y != 0) {
                                connection.send(TrackpadEvent.PAN_UPDATE, x, y)
                                carry -= Offset(x.toFloat(), y.toFloat())
                            }
                            continue
                        }
                        carry += Offset(0f, delta.y / wheelDistance)
                        val steps = carry.y.toInt()
                        if (steps != 0) {
                            connection.send(TrackpadEvent.WHEEL, y = steps * 120)
                            carry -= Offset(0f, steps.toFloat())
                        }
                    }
                    3 -> if (!swipeSent && maxOf(abs(distance.x), abs(distance.y)) >= swipeDistance) {
                        val shortcut = when {
                            abs(distance.x) >= abs(distance.y) && distance.x < 0 -> TrackpadEvent.SWIPE_LEFT
                            abs(distance.x) >= abs(distance.y) -> TrackpadEvent.SWIPE_RIGHT
                            distance.y < 0 -> TrackpadEvent.SWIPE_UP
                            else -> TrackpadEvent.SWIPE_DOWN
                        }
                        connection.send(shortcut)
                        swipeSent = true
                    }
                }
            }
        } finally {
            if (dragging) onDragChange(false)
            if (pinching && connection.pinchError == null) connection.send(TrackpadEvent.PINCH_END)
            if (nativePanning) connection.send(TrackpadEvent.PAN_END)
        }
    }
}
