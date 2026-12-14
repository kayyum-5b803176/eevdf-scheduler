package com.eevdf.capabilities.designsystem.output

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.CardPalette
import com.eevdf.capabilities.designsystem.entities.Chrome

/** The parts of the app whose colour a person can pick (Settings > Platform > Display > Render > Color). */
enum class ThemeRole(val id: String, val label: String) {
    TOOLBAR("toolbar", "Toolbar and tabs"),
    ACCENT("accent", "Accent"),
    PAGE("page", "Page background"),
    TIMER("timer", "Timer card"),
}

/** Which of the two colour sets a pick goes to. */
enum class ThemeMode { LIGHT, DARK, BOTH }

/**
 * The colours a person has picked for the [ThemeRole]s, one swatch token per role for light mode and one for dark. A role with no
 * token keeps the look's own colour. Lives in the design system, like [CardThemePrefs], because every screen's chrome reads it.
 *
 * Only palette tokens are stored (see [PaletteColors]), never an ARGB value, so a saved choice always matches a colour resource.
 */
object ThemeColors {

    private const val PREFS_NAME = "theme_color_prefs"

    /** Lowest contrast a text colour may have on a role's colour: the WCAG minimum for normal text. */
    const val MIN_CONTRAST = 4.5

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(role: ThemeRole, night: Boolean) = role.id + if (night) ".dark" else ".light"

    /** The saved swatch token of [role] for light or dark mode; null for the look's own colour. */
    fun token(ctx: Context, role: ThemeRole, night: Boolean): String? =
        prefs(ctx).getString(key(role, night), null)?.takeIf { PaletteColors.swatch(it) != null }

    /** Saves [token] for [role] (null clears it) for the modes [mode] names. */
    fun save(ctx: Context, role: ThemeRole, mode: ThemeMode, token: String?) {
        prefs(ctx).edit().apply {
            if (mode != ThemeMode.DARK) put(this, key(role, false), token)
            if (mode != ThemeMode.LIGHT) put(this, key(role, true), token)
        }.apply()
    }

    private fun put(e: android.content.SharedPreferences.Editor, k: String, token: String?) {
        if (token == null) e.remove(k) else e.putString(k, token)
    }

    /** Back to the look's own colours, every role in both modes. */
    fun clearAll(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }

    /** The colour picked for [role] in the mode on show now, or null when the look's own applies. */
    fun color(ctx: Context, role: ThemeRole): Int? = PaletteColors.color(ctx, token(ctx, role, ThemedInputs.isNight(ctx)))

    /** White or dark, whichever reads better on [background]. */
    fun on(ctx: Context, background: Int): Int {
        val white = ContextCompat.getColor(ctx, R.color.app_white)
        val dark = ContextCompat.getColor(ctx, R.color.app_black)
        return if (ColorUtils.calculateContrast(white, background) >= ColorUtils.calculateContrast(dark, background)) white else dark
    }

    /** How readable [foreground] is on [background], 1 to 21. */
    fun contrast(foreground: Int, background: Int): Double = ColorUtils.calculateContrast(foreground, background)

    // ── What each screen asks. Each takes the colour the look would use, and returns the picked colour when there is one. ──

    /** The toolbar's colour. */
    fun bar(ctx: Context, own: Int): Int = color(ctx, ThemeRole.TOOLBAR) ?: own

    /** The text and icon colour on [bar]: the look's own, unless the bar's colour was picked. */
    fun onBar(ctx: Context, own: Int, bar: Int): Int = if (color(ctx, ThemeRole.TOOLBAR) != null) on(ctx, bar) else own

    /** True when the toolbar's colour was picked, so a screen whose toolbar the look leaves plain must paint it. */
    fun hasBar(ctx: Context): Boolean = color(ctx, ThemeRole.TOOLBAR) != null

    /** The page's colour. */
    fun page(ctx: Context, own: Int): Int = color(ctx, ThemeRole.PAGE) ?: own

    /** True when the page's colour was picked. */
    fun hasPage(ctx: Context): Boolean = color(ctx, ThemeRole.PAGE) != null

    /** The Quick Action button has no role of its own: it follows the toolbar's colour, else [own]. */
    fun quick(ctx: Context, own: Int): Int = color(ctx, ThemeRole.TOOLBAR) ?: own

    /** The icon colour on the Quick Action button. */
    fun onQuick(ctx: Context, own: Int, quick: Int): Int = if (hasBar(ctx)) on(ctx, quick) else own

    /** The accent colour, or [own]. */
    fun accent(ctx: Context, own: Int): Int = color(ctx, ThemeRole.ACCENT) ?: own

    /** The text colour on the accent. */
    fun onAccent(ctx: Context, own: Int, accent: Int): Int = if (color(ctx, ThemeRole.ACCENT) != null) on(ctx, accent) else own

    /** The timer card's colour for every face, or null for the look's own. */
    fun timer(ctx: Context): Int? = color(ctx, ThemeRole.TIMER)

    /** The colour the look itself gives [role], for the swatch of a role that has none picked. */
    fun own(ctx: Context, role: ThemeRole): Int {
        val look = Look(ctx)
        val p = look.p
        fun app(res: Int) = ContextCompat.getColor(ctx, res)
        return when (role) {
            ThemeRole.TOOLBAR -> if (p.page != 0) p.bar else app(R.color.headerBackground)
            ThemeRole.ACCENT -> if (look.spec.chrome != Chrome.PLAIN || p.page != 0) p.accent else app(R.color.colorAccent)
            ThemeRole.PAGE -> if (p.page != 0) p.page else app(R.color.screenBackground)
            ThemeRole.TIMER -> if (look.spec.chrome != Chrome.PLAIN) p.surface else app(R.color.timerCardBackground)
        }
    }

    /** A look's palette with the accent picked for it: accent, the text on it and the switch. */
    fun tint(ctx: Context, p: CardPalette): CardPalette {
        val accent = color(ctx, ThemeRole.ACCENT) ?: return p
        return p.copy(accent = accent, onAccent = on(ctx, accent), switchOn = accent)
    }
}
