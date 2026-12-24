package com.dragony.odakzamanlayici

import android.app.Application
import com.dragony.odakzamanlayici.data.OdakPrefs
import com.dragony.odakzamanlayici.timer.OdakNotifier
import com.dragony.odakzamanlayici.timer.OdakTimer

/** Startup: light/dark mode, notification channels, then catch the timer up and put its alarm back. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        OdakPrefs.applyNightMode(this)
        OdakNotifier.createChannels(this)
        OdakTimer.restore(this)
    }
}
