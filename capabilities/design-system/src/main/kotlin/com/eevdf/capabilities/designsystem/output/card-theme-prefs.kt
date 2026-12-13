package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.SharedPreferences
import com.eevdf.capabilities.designsystem.entities.CardTheme

/**
 * Which [CardTheme] the person picked (Settings > Platform > Display > Theme). Lives here, in the design system, because every
 * card view reads it when it is built and the design system sits below every screen that could save it.
 */
public object CardThemePrefs {

    private const val PREFS_NAME = "card_theme_prefs"
    private const val KEY_THEME = "card_theme"

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The saved theme; [CardTheme.DEFAULT] until one is picked. */
    public fun get(ctx: Context): CardTheme = CardTheme.fromId(prefs(ctx).getString(KEY_THEME, null))

    public fun set(ctx: Context, theme: CardTheme) {
        prefs(ctx).edit().putString(KEY_THEME, theme.id).apply()
    }
}
