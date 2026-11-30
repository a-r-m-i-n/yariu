package io.github.a_r_m_i_n.yariu

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        WindowsSync.init(this)
        Dictation.restoreTranscript()
        S3.watchNetwork(this)
        // A dictation this process's predecessor didn't deliver waits on the bubble.
        Dictation.recover(this)
    }
}
