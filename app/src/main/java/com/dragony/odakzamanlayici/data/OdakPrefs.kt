package com.dragony.odakzamanlayici.data

import android.content.Context
import android.content.res.Configuration
import java.util.Locale
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Look and language of the app: theme mode, accent color and the in-app language.
 * Stored next to the timer data in "odak_prefs" (on the phone only).
 */
object OdakPrefs {

    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"
    const val MODE_BLACK = "black"
    const val MODE_WHITE = "white"
    val modes = listOf(MODE_SYSTEM, MODE_LIGHT, MODE_DARK, MODE_BLACK, MODE_WHITE)

    const val ACCENT_OCEAN = "ocean"
    const val ACCENT_TEAL = "teal"
    const val ACCENT_LAVENDER = "lavender"
    const val ACCENT_ROSE = "rose"
    const val ACCENT_SUNSET = "sunset"
    val accents = listOf(ACCENT_OCEAN, ACCENT_TEAL, ACCENT_LAVENDER, ACCENT_ROSE, ACCENT_SUNSET)

    /** "" = follow the phone, "tr", "en" */
    val languages = listOf("", "tr", "en")

    private const val K_MODE = "theme_mode"
    private const val K_ACCENT = "accent"
    private const val K_LANG = "language"
    private const val K_DND_TIP = "dnd_tip_hidden"

    private fun p(ctx: Context) = OdakStore.prefs(ctx)

    fun themeMode(ctx: Context): String =
        p(ctx).getString(K_MODE, MODE_SYSTEM)?.takeIf { it in modes } ?: MODE_SYSTEM

    fun setThemeMode(ctx: Context, v: String) {
        p(ctx).edit().putString(K_MODE, v).apply()
        applyNightMode(ctx)
    }

    fun accent(ctx: Context): String =
        p(ctx).getString(K_ACCENT, ACCENT_OCEAN)?.takeIf { it in accents } ?: ACCENT_OCEAN

    fun setAccent(ctx: Context, v: String) = p(ctx).edit().putString(K_ACCENT, v).apply()

    fun language(ctx: Context): String =
        p(ctx).getString(K_LANG, "")?.takeIf { it in languages } ?: ""

    /** Saves and switches the app's language (the open screens are recreated by AppCompat). */
    fun setLanguage(ctx: Context, v: String) {
        p(ctx).edit().putString(K_LANG, v).apply()
        AppCompatDelegate.setApplicationLocales(
            if (v.isBlank()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(v)
        )
    }

    fun dndTipHidden(ctx: Context): Boolean = p(ctx).getBoolean(K_DND_TIP, false)
    fun setDndTipHidden(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(K_DND_TIP, v).apply()

    /** Changes whenever the look changes, so open screens know to recreate themselves. */
    fun stamp(ctx: Context): String = themeMode(ctx) + "/" + accent(ctx)

    /** Light / dark follows the mode: black counts as dark, white as light. */
    fun applyNightMode(ctx: Context) {
        AppCompatDelegate.setDefaultNightMode(
            when (themeMode(ctx)) {
                MODE_LIGHT, MODE_WHITE -> AppCompatDelegate.MODE_NIGHT_NO
                MODE_DARK, MODE_BLACK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    /** Accent color as a plain int, for places without a theme (notifications, launcher). */
    fun accentColor(ctx: Context): Int = when (accent(ctx)) {
        ACCENT_TEAL -> 0xFF0D9488.toInt()
        ACCENT_LAVENDER -> 0xFF7C3AED.toInt()
        ACCENT_ROSE -> 0xFFE11D48.toInt()
        ACCENT_SUNSET -> 0xFFEA580C.toInt()
        else -> 0xFF2563EB.toInt()
    }

    /**
     * [ctx] with the app's chosen language, for text built outside a screen (notifications).
     * Below Android 13 the application context keeps the phone's language, so it is set here.
     */
    fun localized(ctx: Context): Context {
        val lang = language(ctx)
        if (lang.isBlank()) return ctx
        val config = Configuration(ctx.resources.configuration)
        config.setLocale(Locale.forLanguageTag(lang))
        return ctx.createConfigurationContext(config)
    }
}
