package com.eevdf.capabilities.designsystem.screens

/** What kind of value a field takes. */
enum class Kind {
    /** Text. A number or true/false written plainly is accepted and read as its text. */
    TEXT,
    /** An identifier other code can bind to: lower-case letters, digits and '-', unique in the screen. */
    ID,
    /** A list of text. */
    TEXT_LIST,
    /** Where a nav row goes: a route name the screen's activity provides, or an activity class name. */
    ROUTE,
    /** "id" or "!id" of a toggle in the same screen: the item shows only while that toggle is on (or off, with "!"). */
    SHOW_IF,
    /** "id" of a toggle or a menu written EARLIER in the same screen: the item lives inside that card. */
    HOST_REF,
    /** One word from a fixed list (the field's `options`). */
    CHOICE,
}

class Field(val name: String, val kind: Kind, val required: Boolean = false, val about: String = "", val options: List<String> = emptyList())

/**
 * One component of the catalog: the only things a screen file may name. What each one looks like is decided by its
 * renderer in the design system, never by the screen — so a field here says WHAT is shown, not how.
 *
 * [shorthand] is the field a bare value fills: `- note: some text` means `- note: { text: some text }`.
 * [container] components hold `items`.
 */
class ComponentSpec(
    val type: String,
    val about: String,
    val fields: List<Field>,
    val shorthand: String? = null,
    val container: Boolean = false,
) {
    fun field(name: String): Field? = fields.firstOrNull { it.name == name }
}

/**
 * The catalog. Adding a component = one entry here + one renderer in the design system (+ a handle if code binds to
 * it). Nothing in any screen file or activity changes. docs/manual/SCREENS.md is written from this list.
 */
object Catalog {
    private val SHOW_IF = Field("showIf", Kind.SHOW_IF, about = "show only while this toggle is on (\"!id\": off)")
    private val OF = Field("of", Kind.HOST_REF, about = "the toggle or menu whose card holds this field; give the explanation on that card")
    private val OF_REQUIRED = Field("of", Kind.HOST_REF, required = true, about = "the toggle or menu whose card holds this field (written earlier); give the explanation on that card")

    val components: List<ComponentSpec> = listOf(
        ComponentSpec(
            "section", "A heading with items below it.",
            listOf(Field("title", Kind.TEXT, required = true), SHOW_IF),
            shorthand = "title", container = true,
        ),
        ComponentSpec("divider", "A separator between groups of items.", listOf(SHOW_IF)),
        ComponentSpec(
            "nav", "A row that opens another screen. Without 'to' or an 'id' to bind, it is a plain, non-tappable row.",
            listOf(
                Field("id", Kind.ID, about = "lets code bind it (a click action, a changing subtitle)"),
                Field("label", Kind.TEXT, required = true),
                Field("subtitle", Kind.TEXT),
                Field("to", Kind.ROUTE),
                SHOW_IF,
            ),
            shorthand = "label",
        ),
        ComponentSpec(
            "toggle", "An on/off setting with its current state and an optional explanation behind an info icon.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("help", Kind.TEXT, about = "the explanation; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "dropdown", "Pick one of a list of options.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("options", Kind.TEXT_LIST, required = true),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "value", "A label with a value shown beside it (read-only; code may change the value).",
            listOf(
                Field("id", Kind.ID),
                Field("label", Kind.TEXT, required = true),
                Field("value", Kind.TEXT, required = true, about = "what it shows at first; never blank (the card refuses a blank value), so a hidden one starts as a dash"),
                Field("note", Kind.TEXT),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "choice", "Pick one of a few options. A card with the current value; its hamburger opens the options as radio rows in a page or a bottom sheet.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("options", Kind.TEXT_LIST, required = true, about = "shown in this order; the chosen one is the value"),
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "slider", "Pick a number in a range. A card with the title, the current value as a line (code decides how it reads: \"80%\", \"1 min\") and a slider.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("min", Kind.TEXT, required = true, about = "the lowest value, a number"),
                Field("max", Kind.TEXT, required = true, about = "the highest value, a number above min"),
                Field("step", Kind.TEXT, required = true, about = "how far one notch moves it, a number above 0"),
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "number", "A whole number typed in a field (the theme may add a stepper or a suffix). A card with the title and the field; with 'of' the field sits inside that toggle's card instead, and the card closes while the toggle is off.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("unit", Kind.TEXT, about = "a suffix such as %"),
                Field("min", Kind.TEXT, about = "the lowest a stepper goes, a whole number (default 0)"),
                Field("max", Kind.TEXT, about = "the highest a stepper goes, a whole number above min (default 9999)"),
                OF,
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "duration", "A length of time as hours, minutes and seconds (fields, steppers or a wheel, as the theme draws it). A card with the title and the time; with 'of' it sits inside that toggle's card instead.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                OF,
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "text", "A line of text typed in a field inside a toggle's or menu's card (the theme decides how the field is arranged).",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("keys", Kind.TEXT, about = "text (default) or number (digits and a decimal point)"),
                OF_REQUIRED,
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "pick", "A read-only field inside a card that shows a value; tapping it runs code (a picker, a dialog).",
            listOf(Field("id", Kind.ID, required = true), Field("label", Kind.TEXT, required = true), OF_REQUIRED, SHOW_IF),
        ),
        ComponentSpec(
            "select", "Pick one of a short list in a drop-down box inside a card.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("options", Kind.TEXT_LIST, required = true),
                OF_REQUIRED,
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "scale", "A slider with its label and value above it, inside a card.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("min", Kind.TEXT, required = true, about = "the lowest value, a number"),
                Field("max", Kind.TEXT, required = true, about = "the highest value, a number above min"),
                Field("step", Kind.TEXT, required = true, about = "how far one notch moves it, a number above 0"),
                OF_REQUIRED,
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "chips", "A row of tick chips, any number of them on, inside a card. Code supplies nothing: the options are listed here.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("options", Kind.TEXT_LIST, required = true),
                OF_REQUIRED,
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "multichoice", "Pick any number of options from a list that code supplies. A card with a summary line; its hamburger opens the options as radio-marked rows in a bottom sheet that stays open while you tick.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "status", "A state with a way to open it: a line under the title that code sets (enabled or disabled), an arrow button whose action code sets, and an explanation behind the info icon.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "color", "A colour setting: a card with the title, a line naming the colour now chosen (code writes it) and a button showing that colour, which code makes open the palette. An explanation sits behind the info icon.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "menu", "A card with a line that code writes and icon buttons that code adds, each opening its own sheet. With 'entry' it also has a one-line text field.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("entry", Kind.TEXT, about = "puts a text field in the card; the text says what to type there"),
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "button", "A button. In the screen's 'bar' it sits in the fixed bar at the bottom (the last one is the main action); in a body or tab it is a full-width row.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "panel", "A card with a title and an area that code fills with its own content: a list of rows, a chart, a calendar. The card, its title and its info icon follow the theme; what is drawn inside is the code's.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("help", Kind.TEXT, about = "the explanation behind the info icon (what the chart shows); \\n\\n separates paragraphs"),
                Field("chart", Kind.CHOICE, about = "when the card holds a chart: how tall it is. The design system owns the heights", options = listOf("standard", "tall")),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "calendar", "A card holding a month grid (weekday header, day cells with task dots). The grid's sizes and colors follow the theme; code gives it the days and what a tap or a long press does.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("label", Kind.TEXT, required = true),
                Field("help", Kind.TEXT, about = "the explanation behind the info icon; \\n\\n separates paragraphs"),
                SHOW_IF,
            ),
        ),
        ComponentSpec(
            "list", "A scrolling list of rows that fills its tab (or the whole screen): full-width rows with a title, a time or state at the end, a smaller line, a body text and a hairline between rows, in the look's colors. Not a card. It must be the only item of its tab. Code gives it the rows and what a tap does.",
            listOf(
                Field("id", Kind.ID, required = true),
                Field("empty", Kind.TEXT, about = "the centered note shown while the list has no rows"),
                Field("help", Kind.TEXT, about = "what the list shows; code can offer it from the toolbar's overflow menu (a list has no card, so no info icon); \\n\\n separates paragraphs"),
            ),
        ),
        ComponentSpec(
            "stat", "One figure with its caption. Consecutive stat items form one group, arranged by the theme (cards two a row, one list of rows, or square tiles); code sets each figure.",
            listOf(Field("id", Kind.ID, required = true), Field("label", Kind.TEXT, required = true)),
        ),
        ComponentSpec("note", "A short explanatory paragraph.", listOf(Field("text", Kind.TEXT, required = true), SHOW_IF), shorthand = "text"),
        ComponentSpec(
            "custom", "An empty place that the screen's code fills with its own view. Counted by the guard; keep these rare.",
            listOf(Field("id", Kind.ID, required = true), SHOW_IF),
            shorthand = "id",
        ),
    )

    private val byType: Map<String, ComponentSpec> = components.associateBy { it.type }

    fun spec(type: String): ComponentSpec? = byType[type]
}
