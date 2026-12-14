package com.eevdf.capabilities.designsystem.output

import android.content.Context
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R

/** One swatch of the palette: its token (the colour resource's name), its family, its lumen code and the colour resource. */
class Swatch(val token: String, val family: String, val lumen: Int, @ColorRes val res: Int) {
    /** "Azure · 800": how a swatch is named wherever the app says which colour a role has. */
    val label: String get() = "$family · $lumen"
}

/**
 * The app's colour palette: 13 families by 7 lumen codes, the only colours a theme colour can take. A role stores a swatch's
 * token; this list turns the token back into the colour. The list is written out, not looked up by name at run time, so a token
 * that does not exist is a compile error here and not a silent blank colour on a device.
 */
object PaletteColors {

    /** The families in the order the colour matrix shows them. */
    val families: List<List<Swatch>> = listOf(
        listOf(
            Swatch("app_grey_cl", "Grey", 50, R.color.app_grey_cl),
            Swatch("app_grey_xl", "Grey", 100, R.color.app_grey_xl),
            Swatch("app_grey_lt", "Grey", 300, R.color.app_grey_lt),
            Swatch("app_grey_nd", "Grey", 500, R.color.app_grey_nd),
            Swatch("app_grey_dk", "Grey", 700, R.color.app_grey_dk),
            Swatch("app_grey_xd", "Grey", 800, R.color.app_grey_xd),
            Swatch("app_grey_cd", "Grey", 900, R.color.app_grey_cd),
        ),
        listOf(
            Swatch("app_red_cl", "Red", 50, R.color.app_red_cl),
            Swatch("app_red_xl", "Red", 100, R.color.app_red_xl),
            Swatch("app_red_lt", "Red", 300, R.color.app_red_lt),
            Swatch("app_red_nd", "Red", 500, R.color.app_red_nd),
            Swatch("app_red_dk", "Red", 700, R.color.app_red_dk),
            Swatch("app_red_xd", "Red", 800, R.color.app_red_xd),
            Swatch("app_red_cd", "Red", 900, R.color.app_red_cd),
        ),
        listOf(
            Swatch("app_orange_cl", "Orange", 50, R.color.app_orange_cl),
            Swatch("app_orange_xl", "Orange", 100, R.color.app_orange_xl),
            Swatch("app_orange_lt", "Orange", 300, R.color.app_orange_lt),
            Swatch("app_orange_nd", "Orange", 500, R.color.app_orange_nd),
            Swatch("app_orange_dk", "Orange", 700, R.color.app_orange_dk),
            Swatch("app_orange_xd", "Orange", 800, R.color.app_orange_xd),
            Swatch("app_orange_cd", "Orange", 900, R.color.app_orange_cd),
        ),
        listOf(
            Swatch("app_yellow_cl", "Yellow", 50, R.color.app_yellow_cl),
            Swatch("app_yellow_xl", "Yellow", 100, R.color.app_yellow_xl),
            Swatch("app_yellow_lt", "Yellow", 300, R.color.app_yellow_lt),
            Swatch("app_yellow_nd", "Yellow", 500, R.color.app_yellow_nd),
            Swatch("app_yellow_dk", "Yellow", 700, R.color.app_yellow_dk),
            Swatch("app_yellow_xd", "Yellow", 800, R.color.app_yellow_xd),
            Swatch("app_yellow_cd", "Yellow", 900, R.color.app_yellow_cd),
        ),
        listOf(
            Swatch("app_lime_cl", "Lime", 50, R.color.app_lime_cl),
            Swatch("app_lime_xl", "Lime", 100, R.color.app_lime_xl),
            Swatch("app_lime_lt", "Lime", 300, R.color.app_lime_lt),
            Swatch("app_lime_nd", "Lime", 500, R.color.app_lime_nd),
            Swatch("app_lime_dk", "Lime", 700, R.color.app_lime_dk),
            Swatch("app_lime_xd", "Lime", 800, R.color.app_lime_xd),
            Swatch("app_lime_cd", "Lime", 900, R.color.app_lime_cd),
        ),
        listOf(
            Swatch("app_green_cl", "Green", 50, R.color.app_green_cl),
            Swatch("app_green_xl", "Green", 100, R.color.app_green_xl),
            Swatch("app_green_lt", "Green", 300, R.color.app_green_lt),
            Swatch("app_green_nd", "Green", 500, R.color.app_green_nd),
            Swatch("app_green_dk", "Green", 700, R.color.app_green_dk),
            Swatch("app_green_xd", "Green", 800, R.color.app_green_xd),
            Swatch("app_green_cd", "Green", 900, R.color.app_green_cd),
        ),
        listOf(
            Swatch("app_mint_cl", "Mint", 50, R.color.app_mint_cl),
            Swatch("app_mint_xl", "Mint", 100, R.color.app_mint_xl),
            Swatch("app_mint_lt", "Mint", 300, R.color.app_mint_lt),
            Swatch("app_mint_nd", "Mint", 500, R.color.app_mint_nd),
            Swatch("app_mint_dk", "Mint", 700, R.color.app_mint_dk),
            Swatch("app_mint_xd", "Mint", 800, R.color.app_mint_xd),
            Swatch("app_mint_cd", "Mint", 900, R.color.app_mint_cd),
        ),
        listOf(
            Swatch("app_cyan_cl", "Cyan", 50, R.color.app_cyan_cl),
            Swatch("app_cyan_xl", "Cyan", 100, R.color.app_cyan_xl),
            Swatch("app_cyan_lt", "Cyan", 300, R.color.app_cyan_lt),
            Swatch("app_cyan_nd", "Cyan", 500, R.color.app_cyan_nd),
            Swatch("app_cyan_dk", "Cyan", 700, R.color.app_cyan_dk),
            Swatch("app_cyan_xd", "Cyan", 800, R.color.app_cyan_xd),
            Swatch("app_cyan_cd", "Cyan", 900, R.color.app_cyan_cd),
        ),
        listOf(
            Swatch("app_azure_cl", "Azure", 50, R.color.app_azure_cl),
            Swatch("app_azure_xl", "Azure", 100, R.color.app_azure_xl),
            Swatch("app_azure_lt", "Azure", 300, R.color.app_azure_lt),
            Swatch("app_azure_nd", "Azure", 500, R.color.app_azure_nd),
            Swatch("app_azure_dk", "Azure", 700, R.color.app_azure_dk),
            Swatch("app_azure_xd", "Azure", 800, R.color.app_azure_xd),
            Swatch("app_azure_cd", "Azure", 900, R.color.app_azure_cd),
        ),
        listOf(
            Swatch("app_blue_cl", "Blue", 50, R.color.app_blue_cl),
            Swatch("app_blue_xl", "Blue", 100, R.color.app_blue_xl),
            Swatch("app_blue_lt", "Blue", 300, R.color.app_blue_lt),
            Swatch("app_blue_nd", "Blue", 500, R.color.app_blue_nd),
            Swatch("app_blue_dk", "Blue", 700, R.color.app_blue_dk),
            Swatch("app_blue_xd", "Blue", 800, R.color.app_blue_xd),
            Swatch("app_blue_cd", "Blue", 900, R.color.app_blue_cd),
        ),
        listOf(
            Swatch("app_violet_cl", "Violet", 50, R.color.app_violet_cl),
            Swatch("app_violet_xl", "Violet", 100, R.color.app_violet_xl),
            Swatch("app_violet_lt", "Violet", 300, R.color.app_violet_lt),
            Swatch("app_violet_nd", "Violet", 500, R.color.app_violet_nd),
            Swatch("app_violet_dk", "Violet", 700, R.color.app_violet_dk),
            Swatch("app_violet_xd", "Violet", 800, R.color.app_violet_xd),
            Swatch("app_violet_cd", "Violet", 900, R.color.app_violet_cd),
        ),
        listOf(
            Swatch("app_magenta_cl", "Magenta", 50, R.color.app_magenta_cl),
            Swatch("app_magenta_xl", "Magenta", 100, R.color.app_magenta_xl),
            Swatch("app_magenta_lt", "Magenta", 300, R.color.app_magenta_lt),
            Swatch("app_magenta_nd", "Magenta", 500, R.color.app_magenta_nd),
            Swatch("app_magenta_dk", "Magenta", 700, R.color.app_magenta_dk),
            Swatch("app_magenta_xd", "Magenta", 800, R.color.app_magenta_xd),
            Swatch("app_magenta_cd", "Magenta", 900, R.color.app_magenta_cd),
        ),
        listOf(
            Swatch("app_rose_cl", "Rose", 50, R.color.app_rose_cl),
            Swatch("app_rose_xl", "Rose", 100, R.color.app_rose_xl),
            Swatch("app_rose_lt", "Rose", 300, R.color.app_rose_lt),
            Swatch("app_rose_nd", "Rose", 500, R.color.app_rose_nd),
            Swatch("app_rose_dk", "Rose", 700, R.color.app_rose_dk),
            Swatch("app_rose_xd", "Rose", 800, R.color.app_rose_xd),
            Swatch("app_rose_cd", "Rose", 900, R.color.app_rose_cd),
        ),
    )

    private val byToken: Map<String, Swatch> = families.flatten().associateBy { it.token }

    /** The swatch with this token, or null for a token that is not in the palette (a stale saved choice). */
    fun swatch(token: String?): Swatch? = token?.let { byToken[it] }

    /** The colour of a token, or null when it is not in the palette. */
    fun color(context: Context, token: String?): Int? = swatch(token)?.let { ContextCompat.getColor(context, it.res) }
}
