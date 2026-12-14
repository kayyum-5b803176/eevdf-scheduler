package com.eevdf.capabilities.settingsscreens

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.eevdf.capabilities.designsystem.output.PaletteColors

/**
 * The Palette tab of the Color screen: the colour matrix, moved here from the old Color matrix screen with its layout
 * (`section_color_palette.xml`), swatch tap and detail line unchanged. It is the one hand-built piece of the Color screen, kept
 * apart from [ColorActivity] on purpose: a deliberate, temporary exception until the matrix is converted to a screen component.
 */
internal object ColorPaletteTab {

    /** Puts the matrix into the tab's [container] and wires its swatches. */
    fun show(context: Context, container: ViewGroup) {
        LayoutInflater.from(context).inflate(R.layout.section_color_palette, container, true)
        wireSwatches(context, container, container.findViewById(R.id.tvColorDetail))
    }

    /**
     * Every swatch View carries android:tag="<family>|<lumenCode>|<tokenName>",
     * set once in the layout next to that same swatch's android:background.
     * Finding swatches by walking tagged views (rather than maintaining a
     * 91-entry id list here) means the layout stays the single source of
     * truth for which swatches exist — this class only reacts to whatever
     * it finds tagged, so adding or removing a swatch in the layout alone
     * is enough; no parallel list to keep in sync here.
     */
    private fun wireSwatches(context: Context, root: View, detail: TextView) {
        forEachTaggedSwatch(root) { swatch ->
            swatch.setOnClickListener {
                val parts = (swatch.tag as? String)?.split("|") ?: return@setOnClickListener
                if (parts.size != 3) return@setOnClickListener
                val (family, lumen, token) = parts

                val argb = PaletteColors.color(context, token) ?: return@setOnClickListener
                val hex = String.format("#%08X", argb)

                detail.text = "$family · $lumen · $hex · $token"
            }
        }
    }

    private fun forEachTaggedSwatch(view: View, action: (View) -> Unit) {
        if (view.tag is String) action(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                forEachTaggedSwatch(view.getChildAt(i), action)
            }
        }
    }
}
