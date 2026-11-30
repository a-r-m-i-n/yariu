package io.github.a_r_m_i_n.yariu.ui

import android.content.Context
import io.github.a_r_m_i_n.yariu.S3Request
import io.github.a_r_m_i_n.yariu.S3Stream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Streams the bundled 12 s English clip through the app's own client, to check the server. */
object TestAudio {

    sealed interface State {
        data object Idle : State
        data object Sending : State
        data class Heard(val text: String) : State
        data class Failed(val detail: String?) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    fun send(context: Context) {
        if (_state.value == State.Sending) return
        _state.value = State.Sending
        val assets = context.applicationContext.assets
        Thread {
            val audio = assets.open("test12s.opus").use { it.readBytes() }
            val s = S3Stream(
                S3Request(),
                onDone = { r ->
                    _state.value = r.fold(
                        onSuccess = { State.Heard(it.trim()) },
                        // The details go to the log, for a report; the screen says try again.
                        onFailure = { android.util.Log.w("TestAudio", "test failed", it); State.Failed(it.message?.take(120)) },
                    )
                },
            )
            s.start()
            s.feed(audio)
            s.finish()
        }.start()
    }
}
