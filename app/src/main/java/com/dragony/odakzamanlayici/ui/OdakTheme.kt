package com.dragony.odakzamanlayici.ui

import android.app.Activity
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.dragony.odakzamanlayici.data.OdakPrefs
import com.dragony.odakzamanlayici.R

/** Maps the shared [OdakPrefs] choices (look and accent) to Odak's theme overlays. */
internal object OdakTheme {

    private fun accentOverlay(id: String): Int = when (id) {
        "teal" -> R.style.ThemeOverlay_Odak_Teal
        "lavender" -> R.style.ThemeOverlay_Odak_Lavender
        "rose" -> R.style.ThemeOverlay_Odak_Rose
        "sunset" -> R.style.ThemeOverlay_Odak_Sunset
        else -> R.style.ThemeOverlay_Odak_Ocean
    }

    /** Call before super.onCreate so the views are inflated with the right colors. */
    fun apply(activity: Activity) {
        val theme = activity.theme
        theme.applyStyle(accentOverlay(OdakPrefs.accent(activity)), true)
        when (OdakPrefs.themeMode(activity)) {
            "black" -> theme.applyStyle(R.style.ThemeOverlay_Odak_Black, true)
            "white" -> theme.applyStyle(R.style.ThemeOverlay_Odak_White, true)
        }
    }
}

/**
 * Base for Odak's screens: applies the accent / plain overlays, draws edge-to-edge, and
 * recreates itself when the look was changed in Settings.
 */
abstract class OdakBaseActivity : AppCompatActivity() {

    private var themeStamp: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        OdakTheme.apply(this)
        themeStamp = OdakPrefs.stamp(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            val light = !odakIsNight()
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    override fun onResume() {
        super.onResume()
        val now = OdakPrefs.stamp(this)
        if (themeStamp != null && themeStamp != now) {
            themeStamp = now
            recreate()
        }
    }
}
