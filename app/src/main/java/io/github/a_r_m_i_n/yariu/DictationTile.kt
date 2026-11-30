package io.github.a_r_m_i_n.yariu

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Quick Settings tile for "Use Yariu", the same switch as the one in the app's Settings. The bubble lives in
 * [InsertionService], so without it the tile opens the app to set it up. While a dictation
 * records, the tile says so; switching off there ends the recording and delivers its words.
 */
class DictationTile : TileService() {

    private val scope = MainScope()
    private var watch: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        watch?.cancel()
        watch = scope.launch {
            combine(Prefs.settings, InsertionService.connected, Dictation.state) { s, on, st -> tileLook(s.bubbleOn, on, st) }
                .collect(::render)
        }
    }

    override fun onStopListening() {
        watch?.cancel()
        watch = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        if (!InsertionService.connected.value) {
            openApp()
            return
        }
        Prefs.update { it.copy(bubbleOn = !it.bubbleOn) }
    }

    private fun render(look: TileLook) {
        val tile = qsTile ?: return
        tile.state = look.state
        tile.label = getString(R.string.tile_label)
        tile.subtitle = look.subtitle?.let(::getString)
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

internal data class TileLook(val state: Int, val subtitle: Int?)

internal fun tileLook(bubbleOn: Boolean, serviceOn: Boolean, state: Dictation.State = Dictation.State.Idle): TileLook = when {
    !serviceOn -> TileLook(Tile.STATE_INACTIVE, R.string.tile_needs_service)
    state == Dictation.State.Listening -> TileLook(Tile.STATE_ACTIVE, R.string.mic_listening)
    state == Dictation.State.Finishing -> TileLook(Tile.STATE_ACTIVE, R.string.mic_finishing)
    bubbleOn -> TileLook(Tile.STATE_ACTIVE, null)
    else -> TileLook(Tile.STATE_INACTIVE, null)
}
