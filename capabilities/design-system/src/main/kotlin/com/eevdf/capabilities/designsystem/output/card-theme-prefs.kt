package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.SharedPreferences
import com.eevdf.capabilities.designsystem.entities.CardTheme
import com.eevdf.capabilities.designsystem.entities.EditVariant
import com.eevdf.capabilities.designsystem.entities.MaterialVersion

/**
 * Which [CardTheme] the person picked (Settings > Platform > Display > Theme). Lives here, in the design system, because every
 * card view reads it when it is built and the design system sits below every screen that could save it.
 */
public object CardThemePrefs {

    private const val PREFS_NAME = "card_theme_prefs"
    private const val KEY_THEME = "card_theme"
    private const val KEY_VARIANT = "edit_variant"
    private const val KEY_MATERIAL = "material_version"

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The saved theme; [CardTheme.MATERIAL] until one is picked. */
    public fun get(ctx: Context): CardTheme = CardTheme.fromId(prefs(ctx).getString(KEY_THEME, null))

    public fun set(ctx: Context, theme: CardTheme) {
        prefs(ctx).edit().putString(KEY_THEME, theme.id).apply()
    }

    /** The saved task editor page; [EditVariant.ISOLATED] until Merged is picked. */
    public fun variant(ctx: Context): EditVariant = EditVariant.fromId(prefs(ctx).getString(KEY_VARIANT, null))

    public fun setVariant(ctx: Context, variant: EditVariant) {
        prefs(ctx).edit().putString(KEY_VARIANT, variant.id).apply()
    }

    /** Which generation of Material the Material theme draws; [MaterialVersion.M2] until another is picked. */
    public fun materialVersion(ctx: Context): MaterialVersion = MaterialVersion.fromId(prefs(ctx).getString(KEY_MATERIAL, null))

    public fun setMaterialVersion(ctx: Context, version: MaterialVersion) {
        prefs(ctx).edit().putString(KEY_MATERIAL, version.id).apply()
    }
}
