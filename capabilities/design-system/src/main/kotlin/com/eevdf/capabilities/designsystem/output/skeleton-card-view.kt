package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.text.InputType
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.AutoCompleteTextView
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.DurationControl
import com.eevdf.capabilities.designsystem.entities.EntryControl
import com.eevdf.capabilities.designsystem.entities.FieldControl
import com.eevdf.capabilities.designsystem.entities.NumberControl
import com.eevdf.capabilities.designsystem.entities.ScaleControl
import com.eevdf.capabilities.designsystem.entities.SkeletonFullInput
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.entities.SkeletonSmallInput
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial

/**
 * EXPERIMENTAL — one shared skeleton (4 fixed, ordered slots: title,
 * subtitle, metric, input) instead of a different internal layout per card
 * type. NOT one of the 9 catalog templates; does not affect the real task
 * card. Reached ONLY from the Layout demo page's "template" tab right now.
 *
 * Slot 1 (title) may carry an [info] icon at the end of its row; it opens an [InfoSheet] from the bottom,
 * for this card only.
 *
 * Slot 4 (input) is two independent row kinds:
 *   - [fullInput] — at most one full-width control (slider or the native
 *     dropdown box), inflated into its own container.
 *   - [smallInputs] — compact tappable controls (a real switch, or an
 *     icon-only button), right-aligned in their own row. Icon buttons get
 *     an opaque square background (see [buildSmallInputView]) so they
 *     read as tappable at a glance; the switch keeps its own native look.
 *
 * Icon-button size is deliberately NOT a hardcoded dimen — it's read from
 * a throwaway [SwitchMaterial] instance's own MEASURED size (see
 * [referenceSwitchSize]), so "the icon button is exactly as big as the
 * real switch" stays true automatically at whatever live token scale is
 * currently active, rather than a dimen that could silently drift out of
 * sync with the switch's own actual rendered size over time.
 *
 * The slider row and the dropdown box are a different case: previously
 * both were forced to a fixed guessed dp value (48dp), which fought each
 * widget's own internal geometry — clipped dropdown text, a stray
 * label-cutout line, and a displaced popup anchor, since padding a field
 * to hit an external number pushes its content into space the widget
 * itself reserves for other things. Fixed by flipping which side is the
 * source of truth: the dropdown's outlined box (`App.TextInput.Dropdown.Dense`
 * in themes.xml) is left completely untouched — no padding hacks, no
 * forced height — and its own real, natural, artifact-free measured
 * height (see [referenceDropdownBoxHeight]) becomes the one reference
 * every OTHER full-width control's outer slot is built to match. The
 * slider's own track+thumb stays exactly as thin as it naturally is; it
 * just sits centered inside an invisible frame sized to that same
 * reference, the same "real widget's own measured size, never a
 * dp guess" technique [referenceSwitchSize] already uses for icon
 * buttons. Only the CONTAINER/slot is matched across tools — the tools
 * themselves (slider track vs. text field) are never resized to look
 * alike.
 */
class SkeletonCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    /** The chosen theme's arrangement and colors, read once when the card is built. */
    private val look = Look(context)

    private val cardRoot: MaterialCardView
    private val bodyView: LinearLayout
    private val titleRow: LinearLayout
    private val titleView: TextView
    private val infoView: InfoIconView
    private val subtitleView: TextView
    private val metricView: TextView
    private val fullInputContainer: FrameLayout
    private val smallInputRow: LinearLayout

    /** The end of the title row, where the themes that keep the on/off control in the header put it. */
    private val toggleHolder = FrameLayout(context)

    /** State of the card's on/off control, or null when it has none. While it is off, the card's input row is closed. */
    private var toggleOn: Boolean? = null

    var title: String = ""
        set(value) { field = value; titleView.text = value }

    /** The explanation behind the title row's info icon — see [SkeletonCardEntity.info]. Null hides the icon. */
    var info: String? = null
        set(value) {
            field = value
            infoView.visibility = if (value.isNullOrBlank()) View.GONE else View.VISIBLE
        }

    var subtitle: String? = null
        set(value) {
            field = value
            subtitleView.text = value ?: ""
            subtitleView.visibility = if (value != null) View.VISIBLE else View.GONE
        }

    var metric: String? = null
        set(value) {
            field = value
            metricView.text = value ?: ""
            metricView.visibility = if (value != null) View.VISIBLE else View.GONE
        }

    /** What the input slot holds now; [fullInput] draws it anew, [addField] only adds to it. */
    private var shownInput: SkeletonFullInput? = null

    var fullInput: SkeletonFullInput?
        get() = shownInput
        set(value) {
            shownInput = value
            waiting.clear()
            fullInputContainer.removeAllViews()
            if (value != null) fullInputContainer.addView(partFor(value))
            refreshRows()
        }

    private var hosted: View? = null

    /** Puts a view of the screen's own in the card's input slot (a list of rows, a chart). The card keeps its title and its theme. */
    fun host(view: View) {
        hosted = view
        waiting.clear()
        fullInputContainer.removeAllViews()
        fullInputContainer.addView(view)
        refreshRows()
    }

    /**
     * Adds one more field under the ones the card already has (a card that holds several fields). Only the new field is built (7.78.2):
     * drawing the whole stack again for each one made 152 input boxes on the edit page where 44 are shown.
     */
    fun addField(input: SkeletonFullInput) {
        val now = shownInput
        if (now == null) { fullInput = input; return }
        val column = if (now is SkeletonFullInput.Stack) fullInputContainer.getChildAt(0) as LinearLayout else {
            val first = fullInputContainer.getChildAt(0)
            fullInputContainer.removeAllViews()
            stackColumn().also { addPart(it, first); fullInputContainer.addView(it) }
        }
        addPart(column, partFor(input))
        shownInput = SkeletonFullInput.Stack(if (now is SkeletonFullInput.Stack) now.parts + input else listOf(now, input))
        refreshRows()
    }

    /** A field that is not built yet, and the empty view that keeps its place. */
    private class Waiting(val input: SkeletonFullInput, val control: FieldControl, val place: View)

    private val waiting = ArrayList<Waiting>()

    /**
     * The view for [input]. In a card that is closed by its switch the field waits (7.78.5): the edit page built 28 of its 45 boxes
     * for closed cards. Its control holds the value, so code reads and sets it as if the box were there.
     */
    private fun partFor(input: SkeletonFullInput): View {
        val control = controlOf(input)
        if (toggleOn != false || control == null) return buildFullInputView(input)
        val place = View(context).apply { visibility = View.GONE }
        waiting += Waiting(input, control, place)
        control.applyVisible = { buildWaiting() }
        return place
    }

    /** Builds the waiting fields that are to be seen now: the card is open and the field is not hidden. */
    private fun buildWaiting() {
        if (toggleOn == false || waiting.isEmpty()) return
        for (w in waiting.filter { it.control.visible }) {
            waiting -= w
            val parent = w.place.parent as? ViewGroup ?: continue
            val at = parent.indexOfChild(w.place)
            parent.removeViewAt(at)
            val view = buildFullInputView(w.input)
            // In the column a field takes the size and gap of its place; alone in the card it keeps its own, as when built at once.
            if (parent === fullInputContainer) parent.addView(view, at) else parent.addView(view, at, w.place.layoutParams)
            showState(w.control)
        }
    }

    /** What was set on a control before its view existed and the view does not read when it is built. */
    private fun showState(control: FieldControl) {
        when (control) {
            is EntryControl -> control.error?.let(control.showError)
            is NumberControl -> control.error?.let(control.showError)
            is DurationControl -> control.error?.let(control.showError)
            is ScaleControl -> if (!control.enabled) control.writeEnabled(false)
            else -> Unit
        }
    }

    /** The column that holds a [SkeletonFullInput.Stack], and one field added under the others in it. */
    private fun stackColumn() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun addPart(column: LinearLayout, part: View) {
        column.addView(part, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { if (column.childCount > 0) topMargin = resources.getDimensionPixelSize(R.dimen.app_spacing_sm) })
    }

    var smallInputs: List<SkeletonSmallInput> = emptyList()
        set(value) {
            field = value
            smallInputRow.removeAllViews()
            toggleHolder.removeAllViews()
            toggleOn = null
            // Right-aligned, in sequence: smallInputRow's own gravity is
            // "end", and children are added in list order — the first
            // entry ends up leftmost WITHIN the right-packed cluster, the
            // cluster itself sits at the row's right edge. A theme that keeps
            // the on/off control in the header puts it there instead.
            value.forEach { input ->
                if (input is SkeletonSmallInput.Toggle) {
                    toggleOn = input.checked
                    if (look.spec.toggleInHeader) toggleHolder.addView(buildSmallInputView(input))
                    else smallInputRow.addView(buildSmallInputView(input))
                } else {
                    smallInputRow.addView(buildSmallInputView(input))
                }
            }
            refreshRows()
        }

    private var titleIconRow: LinearLayout? = null

    /** Icon buttons at the end of the title row (7.79.0), for example ‹ and ›. Most cards have none, so the row is made on first use. */
    var titleIcons: List<SkeletonSmallInput.IconButton> = emptyList()
        set(value) {
            field = value
            if (value.isEmpty() && titleIconRow == null) return
            val row = titleIconRow ?: LinearLayout(context).also {
                titleIconRow = it
                titleRow.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            row.removeAllViews()
            value.forEach { input ->
                val button = buildSmallInputView(input)
                val width = referenceSwitchSize.first
                row.addView(button, LinearLayout.LayoutParams(width, resources.getDimensionPixelSize(R.dimen.app_btn_icon)).apply {
                    marginStart = resources.getDimensionPixelSize(R.dimen.app_spacing_sm)
                })
            }
        }

    /** Shows each row only when it has something; the input row is closed while the card's own switch is off. */
    private fun refreshRows() {
        buildWaiting()
        smallInputRow.visibility = if (smallInputRow.childCount > 0) View.VISIBLE else View.GONE
        toggleHolder.visibility = if (toggleHolder.childCount > 0) View.VISIBLE else View.GONE
        fullInputContainer.visibility = if ((fullInput != null || hosted != null) && toggleOn != false) View.VISIBLE else View.GONE
    }

    init {
        LayoutInflater.from(context).inflate(R.layout.view_skeleton_card_internal, this, true)
        cardRoot           = findViewById(R.id.skeletonCardRoot)
        bodyView           = findViewById(R.id.skeletonBody)
        titleRow           = findViewById(R.id.skeletonTitleRow)
        titleView          = findViewById(R.id.skeletonTitle)
        infoView           = findViewById(R.id.skeletonInfo)
        subtitleView       = findViewById(R.id.skeletonSubtitle)
        metricView         = findViewById(R.id.skeletonMetric)
        fullInputContainer = findViewById(R.id.skeletonFullInputContainer)
        smallInputRow      = findViewById(R.id.skeletonSmallInputRow)
        // Replaces the icon's default bubble: this card's info is a bottom sheet, titled with the card's own title.
        infoView.setOnClickListener { info?.takeIf { it.isNotBlank() }?.let { InfoSheet.show(context, title, it) } }
        CardDensity.applyOuterGap(cardRoot, context, isCompact = false)
        CardDensity.applyBodyPadding(bodyView, context, isCompact = false)
        CardDensity.applyCornerRadius(cardRoot, context, isCompact = false)
        if (look.spec.toggleInHeader) {
            titleRow.addView(toggleHolder, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = resources.getDimensionPixelSize(R.dimen.app_spacing_md)
            })
        }
        ThemedChrome.apply(CardParts(cardRoot, bodyView, titleRow, titleView, subtitleView, metricView, fullInputContainer, smallInputRow), look)
    }

    /**
     * A real [SwitchMaterial], never attached to any layout, measured with
     * both dimensions UNSPECIFIED — this is what its natural width/height
     * actually resolve to at the current theme/token scale, the same size
     * it would render at if it WERE the visible toggle on this card.
     * `by lazy`: computed once per card instance, on first use, not once
     * per icon button.
     */
    private val referenceSwitchSize: Pair<Int, Int> by lazy {
        val switch = SwitchMaterial(context)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        switch.measure(unspecified, unspecified)
        switch.measuredWidth to switch.measuredHeight
    }

    /** The one real reference every full-width input's outer slot is built
     *  to match — the dropdown box's own natural, untouched, artifact-free
     *  measured height (Dense outlined style, no padding hacks). Not a
     *  guessed dp value: inflates the exact same fragment the real
     *  dropdown control uses (see [buildFullInputView]'s Dropdown branch),
     *  with a placeholder option so its measured height reflects real
     *  text content, and reads back its natural size. `by lazy`: computed
     *  once per card instance. */
    private val referenceDropdownBoxHeight: Int by lazy {
        val probe = LayoutInflater.from(context)
            .inflate(R.layout.view_skeleton_dropdown_internal, fullInputContainer, false)
        val actv = probe.findViewById<AutoCompleteTextView>(R.id.skeletonDropdownField)
        actv.setAdapter(ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, listOf("Sample")))
        actv.setText("Sample", false)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(
            (fullInputContainer.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels),
            View.MeasureSpec.AT_MOST
        )
        val unspecifiedHeight = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        probe.measure(widthSpec, unspecifiedHeight)
        probe.measuredHeight
    }

    /** One full-width control, or a column of them; a field's own `visible` is applied to the view that is built for it. */
    private fun buildFullInputView(input: SkeletonFullInput): View {
        val view = buildOne(input)
        controlOf(input)?.let { c ->
            view.visibility = if (c.visible) View.VISIBLE else View.GONE
            c.applyVisible = { on -> view.visibility = if (on) View.VISIBLE else View.GONE }
        }
        return view
    }

    private fun controlOf(input: SkeletonFullInput): FieldControl? = when (input) {
        is SkeletonFullInput.Entry -> input.control
        is SkeletonFullInput.Number -> input.control
        is SkeletonFullInput.Duration -> input.control
        is SkeletonFullInput.Pick -> input.control
        is SkeletonFullInput.Select -> input.control
        is SkeletonFullInput.Scale -> input.control
        is SkeletonFullInput.Chips -> input.control
        else -> null
    }

    private fun buildOne(input: SkeletonFullInput): View {
        return when (input) {
            is SkeletonFullInput.Stack -> stackColumn().also { column -> input.parts.forEach { addPart(column, buildFullInputView(it)) } }
            is SkeletonFullInput.Pick -> ThemedInputs.entry(look, input.hint, input.control.entry).also { field ->
                field.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                input.control.write = { input.control.entry.set(it) }
                input.control.entry.set(input.control.text)
                forEachEditText(field) { edit ->
                    edit.isFocusable = false
                    edit.isFocusableInTouchMode = false
                    edit.isCursorVisible = false
                    edit.keyListener = null
                    edit.setOnClickListener { input.control.tapped() }
                }
                field.setOnClickListener { input.control.tapped() }
            }
            is SkeletonFullInput.Select -> {
                val c = input.control
                val fragment = LayoutInflater.from(context).inflate(R.layout.view_skeleton_dropdown_internal, fullInputContainer, false)
                val actv = fragment.findViewById<AutoCompleteTextView>(R.id.skeletonDropdownField)
                actv.setAdapter(ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, c.options))
                actv.setText(c.selected ?: "", false)
                actv.setOnItemClickListener { _, _, pos, _ -> c.picked(c.options[pos]) }
                c.write = { actv.setText(it ?: "", false) }
                findLayout(fragment)?.hint = input.hint
                fragment.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                fragment
            }
            is SkeletonFullInput.Scale -> {
                val c = input.control
                val label = TextView(context, null, 0, R.style.App_Text_Label)
                val slider = Slider(context).apply {
                    valueFrom = c.min; valueTo = c.max; stepSize = c.step
                    value = c.value.toFloat().coerceIn(c.min, c.max)
                }
                ThemedChrome.slider(slider, look)
                fun show() { label.text = input.label + " · " + c.format(c.value) }
                slider.addOnChangeListener { _, v, fromUser -> if (fromUser) { c.edited(v.toInt()); show() } }
                c.write = { v -> slider.value = v.toFloat().coerceIn(c.min, c.max); show() }
                c.writeEnabled = { on -> slider.isEnabled = on; slider.alpha = if (on) 1f else 0.38f }
                show()
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label)
                    addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
            }
            is SkeletonFullInput.Chips -> {
                val c = input.control
                val group = ChipGroup(context)
                var quiet = false
                val chips = c.options.map { name ->
                    Chip(context).apply {
                        text = name
                        isCheckable = true
                        isChecked = name in c.selected
                        setOnCheckedChangeListener { _, _ ->
                            if (!quiet) c.edited(c.options.filterIndexed { i, _ -> (group.getChildAt(i) as Chip).isChecked }.toSet())
                        }
                    }.also { group.addView(it) }
                }
                c.write = { on ->
                    quiet = true
                    chips.forEach { it.isChecked = it.text.toString() in on }
                    quiet = false
                }
                group
            }
            is SkeletonFullInput.Slider -> {
                // The Slider widget itself is completely untouched — its
                // own track/thumb/touch-target geometry stays exactly as
                // thin as it naturally is. It's centered inside an
                // invisible frame sized to [referenceDropdownBoxHeight] —
                // matching the dropdown's real SLOT, not its own tool
                // size, to the dropdown's real box.
                val band = FrameLayout(context).apply {
                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, referenceDropdownBoxHeight)
                }
                val slider = Slider(context).apply {
                    valueFrom = input.valueFrom
                    valueTo   = input.valueTo
                    stepSize  = input.stepSize
                    value     = input.value.coerceIn(input.valueFrom, input.valueTo)
                    isEnabled = input.enabled
                    alpha     = if (input.enabled) 1f else 0.38f
                    addOnChangeListener { _, v, _ -> input.onValueChange?.invoke(v) }
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.CENTER_VERTICAL
                    )
                }
                ThemedChrome.slider(slider, look)
                band.addView(slider)
                band
            }
            // Text, number and time are drawn by the theme (see ThemedInputs): the Default theme keeps the outlined,
            // floating-label fields; the others arrange them their own way.
            is SkeletonFullInput.Entry -> ThemedInputs.entry(look, input.hint, input.control).also {
                it.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                if (input.numeric) forEachEditText(it) { edit ->
                    edit.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                }
            }
            is SkeletonFullInput.Number -> ThemedInputs.number(look, input.hint, input.unit, input.control).also {
                it.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            }
            is SkeletonFullInput.Duration -> ThemedInputs.duration(look, input.hint, input.control).also {
                it.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            }
            is SkeletonFullInput.Dropdown -> {
                // RESOLVED: building this purely in Kotlin (constructor
                // defStyleAttr) did not actually apply the outlined-box
                // style — rendered as a plain underlined field. Inflating
                // the same XML shape works (see profile-settings-activity.kt's
                // own real Vibration Pattern row) is the proven-working path.
                //
                // RESOLVED: this used to be force-padded to hit an external
                // 48dp target — that pushed the field's content into the
                // label-cutout region the outlined border reserves (the
                // stray line above the box) and threw off the dropdown
                // popup's own anchor-offset math (the ~48dp-displaced
                // popup). This box is now left completely untouched: no
                // padding, no forced height. Its own natural size IS the
                // reference every other control's slot matches (see
                // [referenceDropdownBoxHeight]) — nothing here needs to
                // calibrate to anything else.
                val fragment = LayoutInflater.from(context)
                    .inflate(R.layout.view_skeleton_dropdown_internal, fullInputContainer, false)
                val actv = fragment.findViewById<AutoCompleteTextView>(R.id.skeletonDropdownField)
                actv.setAdapter(ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, input.options))
                actv.setText(input.selected ?: input.options.firstOrNull() ?: "", false)
                actv.setOnItemClickListener { _, _, pos, _ -> input.onSelect?.invoke(input.options[pos]) }
                fragment.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                fragment
            }
        }
    }

    /**
     * [SkeletonSmallInput.Toggle] is the real native [SwitchMaterial] —
     * NOT an icon. [SkeletonSmallInput.IconButton] is icon-only, with an
     * opaque square background (see [R.drawable.bg_skeleton_icon_button])
     * so a bare floating glyph doesn't have to be guessed as tappable —
     * sized to exactly match [referenceSwitchSize], so an icon button and
     * the real switch occupy the same footprint if they ever sit in the
     * same row.
     */
    private fun buildSmallInputView(input: SkeletonSmallInput): View = when (input) {
        is SkeletonSmallInput.Toggle -> ThemedInputs.toggle(look, input.checked, input.onChange)
        is SkeletonSmallInput.IconButton -> {
            val (refWidth, refHeight) = referenceSwitchSize
            val lp = LinearLayout.LayoutParams(refWidth, refHeight)
            if (smallInputRow.childCount > 0) lp.marginStart = resources.getDimensionPixelSize(R.dimen.app_spacing_sm)
            ImageButton(context).apply {
                layoutParams = lp
                background = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.bg_skeleton_icon_button)
                setPadding(
                    resources.getDimensionPixelSize(R.dimen.app_spacing_sm),
                    resources.getDimensionPixelSize(R.dimen.app_spacing_sm),
                    resources.getDimensionPixelSize(R.dimen.app_spacing_sm),
                    resources.getDimensionPixelSize(R.dimen.app_spacing_sm),
                )
                setImageResource(when (input.icon) {
                    SkeletonIcon.NAV_ARROW -> R.drawable.outline_arrow_forward_24
                    SkeletonIcon.HAMBURGER -> R.drawable.outline_menu_24
                    SkeletonIcon.PREVIEW   -> R.drawable.outline_play_arrow_24
                    SkeletonIcon.EXPORT    -> R.drawable.outline_download_24
                    SkeletonIcon.SHARE     -> R.drawable.outline_share_24
                    SkeletonIcon.SYNC      -> R.drawable.outline_sync_24
                    SkeletonIcon.ACCESSIBILITY -> R.drawable.outline_accessibility_24
                    SkeletonIcon.MOVE      -> R.drawable.outline_open_with_24
                    SkeletonIcon.APPS      -> R.drawable.outline_apps_24
                    SkeletonIcon.DESCRIPTION -> R.drawable.outline_notes_24
                    SkeletonIcon.FOLDER -> R.drawable.outline_folder_24
                    SkeletonIcon.PERSON -> R.drawable.outline_person_24
                    SkeletonIcon.TUNE -> R.drawable.outline_tune_24
                    SkeletonIcon.CLOCK -> R.drawable.outline_schedule_24
                    SkeletonIcon.MOON -> R.drawable.outline_bedtime_24
                    SkeletonIcon.REPEAT -> R.drawable.outline_repeat_24
                    SkeletonIcon.HOURGLASS -> R.drawable.outline_hourglass_24
                    SkeletonIcon.PERCENT -> R.drawable.outline_percent_24
                    SkeletonIcon.LAYERS -> R.drawable.outline_layers_24
                    SkeletonIcon.SETTINGS -> R.drawable.outline_settings_24
                    SkeletonIcon.PALETTE -> R.drawable.outline_palette_24
                    SkeletonIcon.CHEVRON_LEFT -> R.drawable.outline_chevron_left_24
                    SkeletonIcon.CHEVRON_RIGHT -> R.drawable.outline_chevron_right_24
                    SkeletonIcon.CHECK -> R.drawable.outline_check_24
                    SkeletonIcon.SD_CARD -> R.drawable.outline_sd_card_24
                    SkeletonIcon.COPY -> R.drawable.outline_copy_24
                })
                if (input.positive) {
                    imageTintList = android.content.res.ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(context, android.R.color.holo_green_dark)
                    )
                }
                isEnabled = input.enabled
                alpha = if (input.enabled) 1f else 0.35f
                setOnClickListener { input.onClick() }
            }
        }
        is SkeletonSmallInput.ColorButton -> {
            val (refWidth, refHeight) = referenceSwitchSize
            val lp = LinearLayout.LayoutParams(refWidth, refHeight)
            if (smallInputRow.childCount > 0) lp.marginStart = resources.getDimensionPixelSize(R.dimen.app_spacing_sm)
            View(context).apply {
                layoutParams = lp
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(input.color)
                    cornerRadius = resources.getDimension(R.dimen.app_spacing_sm)
                    setStroke(resources.getDimensionPixelSize(R.dimen.app_hairline), look.p.divider.takeIf { it != 0 } ?: androidx.core.content.ContextCompat.getColor(context, R.color.divider))
                }
                contentDescription = "Colour"
                isClickable = true
                setOnClickListener { input.onClick() }
            }
        }
    }

    private fun forEachEditText(v: View, action: (EditText) -> Unit) {
        if (v is EditText) action(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) forEachEditText(v.getChildAt(i), action)
    }

    private fun findLayout(v: View): TextInputLayout? {
        if (v is TextInputLayout) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findLayout(v.getChildAt(i))?.let { return it }
        return null
    }

    companion object {
        fun create(
            context: Context,
            title: String,
            subtitle: String? = null,
            metric: String? = null,
            fullInput: SkeletonFullInput? = null,
            smallInputs: List<SkeletonSmallInput> = emptyList(),
            info: String? = null,
        ): SkeletonCardView = SkeletonCardView(context).apply {
            this.title = title
            this.subtitle = subtitle
            this.metric = metric
            this.fullInput = fullInput
            this.smallInputs = smallInputs
            this.info = info
        }
    }
}
