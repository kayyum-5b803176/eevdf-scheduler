package com.eevdf.capabilities.designsystem.entities

/**
 * The themes a person can pick in Settings > Platform > Display > Theme. A theme is not only colors and corners: it decides
 * how each component is ARRANGED (a label beside the field or above it, a stepper or a wheel for a number, a switch or an
 * ON/OFF pill). [CardThemes.spec] says which arrangement each theme uses; the views in `output` draw it. A screen file never
 * names a theme, so every screen follows the one the person chose.
 *
 * Pure Kotlin, no Android types, so the table below is covered by a unit test.
 */
enum class CardTheme(val id: String, val label: String) {
    /** Material Design: the app's own look — outlined cards, floating-label fields. The only theme that draws nothing differently from before. */
    MATERIAL("material", "Material"),
    BOOTSTRAP("bootstrap", "Bootstrap"),
    ARGON("argon", "Argon"),
    IOS("ios", "iOS grouped"),
    CARBON("carbon", "Carbon");

    companion object {
        /** The theme saved under [id]; anything unknown is [MATERIAL]. */
        fun fromId(id: String?): CardTheme =
            // "default" is what 7.1.0 saved for the app's own look, which is now called Material.
            if (id == "default") MATERIAL else values().firstOrNull { it.id == id } ?: MATERIAL

        /** The theme with this [label] (what the picker shows); anything unknown is [MATERIAL]. */
        fun fromLabel(label: String?): CardTheme = values().firstOrNull { it.label == label } ?: MATERIAL

        /** The picker's options, in order. */
        val labels: List<String> get() = values().map { it.label }
    }
}

/** How the card itself is built. */
enum class Chrome {
    /** The card exactly as the app draws it today. */
    PLAIN,
    /** A tinted strip holds the title; the body sits below it. */
    HEADER_STRIP,
    /** A hairline under the title, on a card with a soft shadow. */
    DIVIDED_HEADER,
    /** A square, flat tile. */
    FLAT_TILE,
    /** No card feel: one group of rows with hairlines between them. */
    ROWS,
}

/** How a one-line text field is arranged. */
enum class TextFieldLayout { FLOATING_OUTLINE, LABEL_LEFT, LABEL_ABOVE_FILLED, LABEL_ABOVE_ICON, LABEL_LEFT_VALUE_RIGHT }

/** How a single number is arranged. */
enum class NumberLayout { FLOATING_OUTLINE, SUFFIX_GROUP, STEPPER, ICON_PREFIX, VALUE_STEPPER }

/** How a time (hours, minutes, seconds) is arranged. */
enum class DurationLayout { THREE_FIELDS, SUFFIX_GROUP, STEPPERS, LABELED_FIELDS, WHEELS }

/** How an on/off control is drawn. */
enum class ToggleLayout { MATERIAL, FORM_SWITCH, STATE_TEXT, PILL_TEXT, IOS_SWITCH }

/** How the one-line readout under the title is drawn. */
enum class MetricLayout { PLAIN, MUTED, DOT_BADGE }

/**
 * Everything a theme decides about arrangement. [cornerDp] null keeps the app's own corner token. [toggleInHeader] puts an
 * on/off control at the end of the title row; the Material theme keeps it in the card's last row, as before.
 */
data class CardThemeSpec(
    val theme: CardTheme,
    val chrome: Chrome,
    val text: TextFieldLayout,
    val number: NumberLayout,
    val duration: DurationLayout,
    val toggle: ToggleLayout,
    val metric: MetricLayout,
    val toggleInHeader: Boolean,
    val cornerDp: Int?,
    val strokeDp: Int,
    val elevationDp: Int,
    val rowPadDp: Int,
)

object CardThemes {
    private val specs: Map<CardTheme, CardThemeSpec> = listOf(
        CardThemeSpec(
            CardTheme.MATERIAL, Chrome.PLAIN, TextFieldLayout.FLOATING_OUTLINE, NumberLayout.FLOATING_OUTLINE, DurationLayout.THREE_FIELDS,
            ToggleLayout.MATERIAL, MetricLayout.PLAIN, toggleInHeader = false, cornerDp = null, strokeDp = 1, elevationDp = 0, rowPadDp = 0,
        ),
        CardThemeSpec(
            CardTheme.BOOTSTRAP, Chrome.HEADER_STRIP, TextFieldLayout.LABEL_LEFT, NumberLayout.SUFFIX_GROUP, DurationLayout.SUFFIX_GROUP,
            ToggleLayout.FORM_SWITCH, MetricLayout.MUTED, toggleInHeader = true, cornerDp = 6, strokeDp = 1, elevationDp = 0, rowPadDp = 0,
        ),
        CardThemeSpec(
            CardTheme.ARGON, Chrome.DIVIDED_HEADER, TextFieldLayout.LABEL_ABOVE_ICON, NumberLayout.ICON_PREFIX, DurationLayout.LABELED_FIELDS,
            ToggleLayout.PILL_TEXT, MetricLayout.DOT_BADGE, toggleInHeader = true, cornerDp = 6, strokeDp = 0, elevationDp = 6, rowPadDp = 0,
        ),
        CardThemeSpec(
            CardTheme.IOS, Chrome.ROWS, TextFieldLayout.LABEL_LEFT_VALUE_RIGHT, NumberLayout.VALUE_STEPPER, DurationLayout.WHEELS,
            ToggleLayout.IOS_SWITCH, MetricLayout.MUTED, toggleInHeader = true, cornerDp = 10, strokeDp = 0, elevationDp = 0, rowPadDp = 9,
        ),
        CardThemeSpec(
            CardTheme.CARBON, Chrome.FLAT_TILE, TextFieldLayout.LABEL_ABOVE_FILLED, NumberLayout.STEPPER, DurationLayout.STEPPERS,
            ToggleLayout.STATE_TEXT, MetricLayout.MUTED, toggleInHeader = true, cornerDp = 0, strokeDp = 0, elevationDp = 0, rowPadDp = 0,
        ),
    ).associateBy { it.theme }

    fun spec(theme: CardTheme): CardThemeSpec = specs.getValue(theme)
}

/**
 * The colors a theme draws with, as ARGB ints. [accent] marks the on state and the dot badge; [fieldFill] and [fieldLine]
 * are a field's background and its border or underline; [addon] is the tint behind a suffix such as "h" or "%".
 */
data class CardPalette(
    val surface: Int,
    val header: Int,
    val divider: Int,
    val text: Int,
    val muted: Int,
    val accent: Int,
    val fieldFill: Int,
    val fieldLine: Int,
    val addon: Int,
    val switchOn: Int,
    val switchOff: Int,
    val onAccent: Int,
)

object CardPalettes {
    private fun c(argb: Long): Int = argb.toInt()

    fun of(theme: CardTheme, night: Boolean): CardPalette = when (theme) {
        CardTheme.MATERIAL -> if (!night) CardPalette(
            c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFFD5DAE1), c(0xFF1B1F24), c(0xFF5F6B7A), c(0xFF2F6FEB),
            c(0xFFFFFFFF), c(0xFF8A94A0), c(0xFFEEF1F5), c(0xFF2F6FEB), c(0xFFB8BEC7), c(0xFFFFFFFF),
        ) else CardPalette(
            c(0xFF1E2227), c(0xFF1E2227), c(0xFF3A4048), c(0xFFE6E9ED), c(0xFF9AA4B2), c(0xFF7AA2F7),
            c(0xFF1E2227), c(0xFF7A838F), c(0xFF2A3037), c(0xFF7AA2F7), c(0xFF4A515A), c(0xFF10131A),
        )
        CardTheme.BOOTSTRAP -> if (!night) CardPalette(
            c(0xFFFFFFFF), c(0xFFF4F5F6), c(0xFFDEE2E6), c(0xFF212529), c(0xFF6C757D), c(0xFF0D6EFD),
            c(0xFFFFFFFF), c(0xFFCED4DA), c(0xFFE9ECEF), c(0xFF0D6EFD), c(0xFFADB5BD), c(0xFFFFFFFF),
        ) else CardPalette(
            c(0xFF212529), c(0xFF2B3035), c(0xFF495057), c(0xFFDEE2E6), c(0xFFADB5BD), c(0xFF6EA8FE),
            c(0xFF212529), c(0xFF495057), c(0xFF343A40), c(0xFF0D6EFD), c(0xFF6C757D), c(0xFFFFFFFF),
        )
        CardTheme.ARGON -> if (!night) CardPalette(
            c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFFE9ECEF), c(0xFF32325D), c(0xFF6E7F95), c(0xFF5E72E4),
            c(0xFFFFFFFF), c(0xFFCAD1D7), c(0xFFE9ECEF), c(0xFF5E72E4), c(0xFFE9ECEF), c(0xFFFFFFFF),
        ) else CardPalette(
            c(0xFF1E2A47), c(0xFF1E2A47), c(0xFF32415F), c(0xFFE9ECEF), c(0xFF8898AA), c(0xFF7E8DF0),
            c(0xFF16213A), c(0xFF3A4A6B), c(0xFF2A3856), c(0xFF5E72E4), c(0xFF3A4A6B), c(0xFFFFFFFF),
        )
        CardTheme.IOS -> if (!night) CardPalette(
            c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFFC6C6C8), c(0xFF000000), c(0xFF8E8E93), c(0xFF007AFF),
            c(0xFFEEEEF0), c(0xFFC6C6C8), c(0xFFEEEEF0), c(0xFF34C759), c(0xFFE9E9EA), c(0xFFFFFFFF),
        ) else CardPalette(
            c(0xFF1C1C1E), c(0xFF1C1C1E), c(0xFF38383A), c(0xFFFFFFFF), c(0xFF8E8E93), c(0xFF0A84FF),
            c(0xFF2C2C2E), c(0xFF38383A), c(0xFF2C2C2E), c(0xFF30D158), c(0xFF39393D), c(0xFFFFFFFF),
        )
        CardTheme.CARBON -> if (!night) CardPalette(
            c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFFE0E0E0), c(0xFF161616), c(0xFF525252), c(0xFF0F62FE),
            c(0xFFF4F4F4), c(0xFF8D8D8D), c(0xFFE0E0E0), c(0xFF198038), c(0xFF8D8D8D), c(0xFFFFFFFF),
        ) else CardPalette(
            c(0xFF262626), c(0xFF262626), c(0xFF393939), c(0xFFF4F4F4), c(0xFFC6C6C6), c(0xFF78A9FF),
            c(0xFF393939), c(0xFF8D8D8D), c(0xFF525252), c(0xFF42BE65), c(0xFF8D8D8D), c(0xFF161616),
        )
    }
}

/** Hours, minutes and seconds of a length of time, for the fields and wheels that show it apart. */
data class Hms(val hours: Int, val minutes: Int, val seconds: Int) {
    val total: Int get() = hours * 3600 + minutes * 60 + seconds

    companion object {
        fun of(totalSeconds: Int): Hms {
            val t = totalSeconds.coerceAtLeast(0)
            return Hms(t / 3600, (t % 3600) / 60, t % 60)
        }
    }
}

/**
 * Which page the task editor opens: [ISOLATED] shows every setting inline, one card per setting group, as 6.x did;
 * [MERGED] shows a few summary cards whose icons open sheets (7.0.19). Both are built from screen files, so every theme applies.
 */
enum class EditVariant(val id: String, val label: String) {
    ISOLATED("isolated", "Isolated"),
    MERGED("merged", "Merged");

    companion object {
        /** The variant saved under [id]; anything unknown is [ISOLATED]. */
        fun fromId(id: String?): EditVariant = values().firstOrNull { it.id == id } ?: ISOLATED

        /** The variant with this [label] (what the picker shows); anything unknown is [ISOLATED]. */
        fun fromLabel(label: String?): EditVariant = values().firstOrNull { it.label == label } ?: ISOLATED

        val labels: List<String> get() = values().map { it.label }
    }
}
