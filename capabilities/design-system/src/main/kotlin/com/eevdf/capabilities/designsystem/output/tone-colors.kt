package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.screens.RowTone

/**
 * The colour of a [RowTone] and the one way a mark gets it. No shade reads well on both a light and a dark page, so every tone has a
 * darker shade (`app_tone_*_light`) and a lighter one (`app_tone_*_dark`); the page colour of the current look picks between them.
 * [NONE][RowTone.NONE] has no colour (the text colour is kept).
 */
object ToneColors {

    fun of(context: Context, tone: RowTone): Int? {
        val dark = isDark(context)
        val res = when (tone) {
            RowTone.NONE -> return null
            RowTone.OK -> if (dark) R.color.app_tone_ok_dark else R.color.app_tone_ok_light
            RowTone.ATTENTION -> if (dark) R.color.app_tone_attention_dark else R.color.app_tone_attention_light
            RowTone.PROBLEM -> if (dark) R.color.app_tone_problem_dark else R.color.app_tone_problem_light
            RowTone.EVENT -> if (dark) R.color.app_tone_event_dark else R.color.app_tone_event_light
        }
        return ContextCompat.getColor(context, res)
    }

    /** Is the page this screen draws on dark? A look with a page color says; without one the page is the app's light one. */
    private fun isDark(context: Context): Boolean {
        val page = Look(context).p.page
        return page != 0 && ColorUtils.calculateLuminance(page or Color.BLACK) < DARK_BELOW
    }

    /**
     * [text] with its mark (the first `●` or `○` found, or the first character when [anywhere] is false) in the tone's colour. With
     * [RowTone.NONE], or when there is no mark, the text is returned as it was.
     */
    fun mark(context: Context, text: String, tone: RowTone, anywhere: Boolean = false): CharSequence {
        val color = of(context, tone) ?: return text
        val at = if (anywhere) text.indexOfFirst { it == '●' || it == '○' } else if (text.isNotEmpty()) 0 else -1
        if (at < 0) return text
        return SpannableString(text).apply { setSpan(ForegroundColorSpan(color), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    private const val DARK_BELOW = 0.5
}
