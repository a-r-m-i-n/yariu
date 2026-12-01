package io.github.a_r_m_i_n.yariu

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        WindowsSync.init(this)
        Dictation.restoreTranscript()
        S3.watchNetwork(this)
        // An unfinished dictation from the previous process can be retried from Home.
        Dictation.recover(this)
    }
}
