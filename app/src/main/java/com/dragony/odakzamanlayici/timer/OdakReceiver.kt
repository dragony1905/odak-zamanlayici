package com.dragony.odakzamanlayici.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The phase-end alarm and the buttons on Odak's notifications. Everything here is quick
 * SharedPreferences work, so it runs directly in onReceive.
 */
class OdakReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        when (intent.action) {
            ACTION_END -> OdakTimer.reconcile(ctx, notify = true).let { changed ->
                // Alarm came before the end (clock change): reconcile left it running, put it back
                if (!changed) OdakTimer.restore(ctx)
            }
            ACTION_START -> OdakTimer.start(ctx)
            ACTION_PAUSE -> OdakTimer.pause(ctx)
            ACTION_SKIP -> OdakTimer.skip(ctx)
            ACTION_RESET -> OdakTimer.reset(ctx)
        }
    }

    companion object {
        const val ACTION_END = "com.dragony.odakzamanlayici.action.END"
        const val ACTION_START = "com.dragony.odakzamanlayici.action.START"
        const val ACTION_PAUSE = "com.dragony.odakzamanlayici.action.PAUSE"
        const val ACTION_SKIP = "com.dragony.odakzamanlayici.action.SKIP"
        const val ACTION_RESET = "com.dragony.odakzamanlayici.action.RESET"
    }
}
