package com.eevdf.capabilities.designsystem.output

import android.content.Context

/** The swatch tokens a preset gives one [ThemeRole] in light and in dark mode; null leaves that mode to the look's own colour. */
class RolePick(val light: String?, val dark: String? = light)

/**
 * A named set of theme colours. Applying it writes every role at once (a role the preset does not name goes back to the look's own),
 * so the Color screen shows the preset's swatches afterwards and each can still be changed by hand. Swatches are palette tokens only.
 */
class ColorPreset(val id: String, val label: String, val about: String?, val picks: Map<ThemeRole, RolePick>)

/**
 * The presets of Display > Theme > Color preset. "Theme default" comes first: it clears every colour, so the look's own apply.
 * "Material native" is the app's own colours (the ones the Material 2 look draws with), so any other look can use them.
 * Each of the others sets the toolbar, accent, page and timer card from the palette; the page is set for light mode only, so dark
 * mode keeps the look's own dark page and the text on the cards stays readable.
 */
object ColorPresets {

    private fun set(toolbar: String, accent: String, page: String, timer: String) = mapOf(
        ThemeRole.TOOLBAR to RolePick(toolbar),
        ThemeRole.ACCENT to RolePick(accent),
        ThemeRole.PAGE to RolePick(page, null),
        ThemeRole.TIMER to RolePick(timer),
    )

    val all: List<ColorPreset> = listOf(
        ColorPreset("default", "Theme default", "The look's own colours", emptyMap()),
        ColorPreset("material", "Material native", "The app's own colours, for any look", set("app_azure_xd", "app_orange_nd", "app_grey_xl", "app_azure_xd")),
        ColorPreset("forest", "Forest", null, set("app_green_xd", "app_yellow_nd", "app_grey_cl", "app_green_cd")),
        ColorPreset("ocean", "Ocean", null, set("app_blue_xd", "app_cyan_nd", "app_grey_cl", "app_blue_cd")),
        ColorPreset("sunset", "Sunset", null, set("app_rose_xd", "app_orange_lt", "app_grey_cl", "app_rose_cd")),
        ColorPreset("graphite", "Graphite", null, set("app_grey_xd", "app_mint_nd", "app_grey_xl", "app_grey_cd")),
    )

    /** Saves [preset]'s colours for every role, light and dark. */
    fun apply(context: Context, preset: ColorPreset) {
        for (role in ThemeRole.values()) {
            val pick = preset.picks[role]
            ThemeColors.save(context, role, ThemeMode.LIGHT, pick?.light)
            ThemeColors.save(context, role, ThemeMode.DARK, pick?.dark)
        }
    }

    /** The preset whose colours are exactly the saved ones, or null when they were changed by hand ("Custom"). */
    fun active(context: Context): ColorPreset? = all.firstOrNull { preset ->
        ThemeRole.values().all { role ->
            val pick = preset.picks[role]
            ThemeColors.token(context, role, false) == pick?.light && ThemeColors.token(context, role, true) == pick?.dark
        }
    }

    /** What the card's line says: the active preset's name, or "Custom". */
    fun activeLabel(context: Context): String = active(context)?.label ?: "Custom"
}
