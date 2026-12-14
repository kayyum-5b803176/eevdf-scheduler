package com.eevdf.capabilities.timercard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.eevdf.capabilities.designsystem.R as DesignSystemR
import com.eevdf.capabilities.designsystem.output.TimerFaceStyler
import com.eevdf.kernel.eventbus.CardButton
import com.eevdf.kernel.eventbus.CardKind
import com.eevdf.kernel.eventbus.CardSpec
import com.eevdf.kernel.eventbus.CardTint
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.launch

/**
 * THE card above the task list. One view, three faces — the running timer, an expired alarm, a
 * wake asking to preempt — each looking exactly as it always has (the layout was moved here
 * unchanged, see view_timer_card.xml).
 *
 * It is a pure renderer. [bind] hooks it to the [TimerCardController]; from then on it draws
 * whatever card the controller says is visible, ticks the countdown / count-up by itself once a
 * second (so nothing is published per second), and reports button presses back to the controller.
 * It never decides anything: what a button does is the publisher's business.
 *
 * Like before, it only toggles which face shows, sets the card colour and writes TEXT (and the
 * button tint / enabled state); sizes, fonts and colours of the faces are fixed in XML.
 */
class TimerCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialCardViewStyle,
) : MaterialCardView(context, attrs, defStyleAttr) {

    /** The three faces, exposed so the host's display scaling can pad them, as it always has. */
    lateinit var timerContent: LinearLayout
        private set
    lateinit var alarmContent: LinearLayout
        private set
    lateinit var wakeContent: LinearLayout
        private set

    private lateinit var tvTimerName:     TextView
    private lateinit var tvTimerPriority: TextView
    private lateinit var tvTimerDisplay:  TextView
    private lateinit var viewPhaseStatus: LinearLayout
    private lateinit var btnNext:         MaterialButton
    private lateinit var btnStartPause:   MaterialButton
    private lateinit var btnInt:          MaterialButton
    private val facesRoot: FrameLayout
    private var faceLook: String

    private lateinit var tvAlarmName:     TextView
    private lateinit var tvAlarmSubtitle: TextView
    private lateinit var tvAlarmElapsed:  TextView
    private lateinit var btnStop:         MaterialButton

    private lateinit var tvWakeName:      TextView
    private lateinit var tvWakeSubtitle:  TextView
    private lateinit var btnWakeDismiss:  MaterialButton
    private lateinit var btnWakePrimary:  MaterialButton

    private var controller: TimerCardController? = null
    private var shown: CardSpec? = null

    /**
     * Whether the tab on screen may show a card. The timer, expired-alarm and preempt cards are only drawn on the
     * Queue and Schedule tabs; the screen sets this to false on any other tab (Completed). A hidden card is not
     * dismissed — it is still described by the controller and is there again the moment this turns true.
     */
    var allowedOnThisTab: Boolean = true
        set(value) {
            field = value
            visibility = if (shown != null && value) View.VISIBLE else View.GONE
        }
    private var ticking = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!ticking) return
            updateClock()
            postDelayed(this, nextTickDelayMs())
        }
    }

    init {
        LayoutInflater.from(context).inflate(R.layout.view_timer_card, this, true)
        facesRoot       = findViewById(R.id.timerFaces)

        // The running-timer face is built from assets/cards/timer.card.yaml, dressed for the look on show.
        faceLook = TimerFaceStyler.signature(context)
        attachTimerFace(TimerCardHost.builder(context).build(context))
        attachAlarmFace(TimerCardHost.alarm(context).build(context).also { it.visibility = View.GONE })
        attachWakeFace(TimerCardHost.wake(context).build(context).also { it.visibility = View.GONE })
        visibility = View.GONE
    }

    /** Puts [face] after the timer face and finds the views the card writes to. */
    private fun attachAlarmFace(face: LinearLayout) {
        alarmContent = face
        facesRoot.addView(face, 1, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        tvAlarmName     = face.findViewById(R.id.tvAlarmTaskName)
        tvAlarmSubtitle = face.findViewById(R.id.tvAlarmSubtitle)
        tvAlarmElapsed  = face.findViewById(R.id.tvAlarmElapsed)
        btnStop         = face.findViewById(R.id.btnStopAlarm)
    }

    /** Puts [face] in front of the alarm and wake faces and finds the views the card writes to. */
    private fun attachTimerFace(face: LinearLayout) {
        timerContent = face
        facesRoot.addView(face, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        tvTimerName     = face.findViewById(R.id.tvCurrentTaskName)
        tvTimerPriority = face.findViewById(R.id.tvTimerPriority)
        tvTimerDisplay  = face.findViewById(R.id.tvTimerDisplay)
        viewPhaseStatus = face.findViewById(R.id.viewPhaseStatus)
        btnNext         = face.findViewById(R.id.btnScheduleNext)
        btnStartPause   = face.findViewById(R.id.btnStartPause)
        btnInt          = face.findViewById(R.id.btnInt)
        // Remove the Start/Pause button's state-list animator so changing its tint never triggers a
        // state-driven elevation / colour animation (with jumpDrawablesToCurrentState() below, the
        // Start↔Pause colour change is instant — no light→dark cross-fade).
        btnStartPause.stateListAnimator = null
    }

    /** Puts [face] last and finds the views the card writes to. */
    private fun attachWakeFace(face: LinearLayout) {
        wakeContent = face
        facesRoot.addView(face, 2, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        tvWakeName      = face.findViewById(R.id.tvWakeTaskName)
        tvWakeSubtitle  = face.findViewById(R.id.tvWakeSubtitle)
        btnWakeDismiss  = face.findViewById(R.id.btnWakeDismiss)
        btnWakePrimary  = face.findViewById(R.id.btnWakePrimary)
    }

    /** A new face of the same kind for [old]: it keeps the old one's padding (the density settings) and visibility. */
    private fun renewed(old: LinearLayout, face: LinearLayout): LinearLayout {
        face.setPadding(old.paddingLeft, old.paddingTop, old.paddingRight, old.paddingBottom)
        TimerFaceStyler.alignEdges(face, face.paddingLeft)
        face.visibility = old.visibility
        facesRoot.removeView(old)
        return face
    }

    /**
     * Builds the running-timer, alarm and wake faces again when the person has picked another look since it was built, and draws the card that is
     * on show. The screen calls this when it comes back to the front. The new face keeps the old one's padding (the density settings).
     */
    fun refreshLook() {
        val look = TimerFaceStyler.signature(context)
        if (look == faceLook) return
        faceLook = look
        stopStripBlinks(viewPhaseStatus)
        attachTimerFace(renewed(timerContent, TimerCardHost.builder(context).build(context)))
        attachAlarmFace(renewed(alarmContent, TimerCardHost.alarm(context).build(context)))
        attachWakeFace(renewed(wakeContent, TimerCardHost.wake(context).build(context)))
        shown?.let { render(it) }
    }

    /** Hooks the card up: from now on it shows [controller]'s visible card while [owner] is started. */
    fun bind(controller: TimerCardController, owner: LifecycleOwner) {
        this.controller = controller
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                controller.visible.collect { render(it) }
            }
        }
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    private fun render(spec: CardSpec?) {
        shown = spec
        stopTicking()
        if (spec == null) {
            stopStripBlinks(viewPhaseStatus)
            visibility = View.GONE
            return
        }
        visibility = if (allowedOnThisTab) View.VISIBLE else View.GONE
        when (spec.kind) {
            CardKind.TIMER -> renderTimer(spec)
            CardKind.ALARM -> renderAlarm(spec)
            CardKind.WAKE  -> renderWake(spec)
        }
        if (spec.kind != CardKind.TIMER) stopStripBlinks(viewPhaseStatus)
        updateClock()
        if (needsTicking(spec)) startTicking()
    }

    private fun renderTimer(spec: CardSpec) {
        TimerFaceStyler.paintCard(this, DesignSystemR.color.timerCardBackground, timerFace = true)
        alarmContent.visibility = View.GONE
        wakeContent.visibility  = View.GONE
        timerContent.visibility = View.VISIBLE

        tvTimerName.text     = spec.title
        tvTimerPriority.text = spec.subtitle
        renderStrip(viewPhaseStatus, spec.strip)

        bindButton(btnNext, spec, spec.buttons.getOrNull(0))
        val center = spec.buttons.getOrNull(1)
        bindButton(btnStartPause, spec, center)
        center?.tint?.let { btnStartPause.backgroundTintList = ColorStateList.valueOf(color(tintRes(it))) }
        // Snap the new tint instantly: MaterialButton's background otherwise cross-fades between the
        // old and new tint, a visible flash on Start↔Pause.
        btnStartPause.jumpDrawablesToCurrentState()

        val int = spec.buttons.getOrNull(2)
        bindButton(btnInt, spec, int)
        btnInt.setTextColor(
            int?.textColorHex?.takeIf { it.isNotEmpty() }?.let { runCatching { Color.parseColor(it) }.getOrNull() }
                ?: color(DesignSystemR.color.colorPrimary)
        )
        btnInt.jumpDrawablesToCurrentState()
    }

    private fun renderAlarm(spec: CardSpec) {
        TimerFaceStyler.paintCard(this, DesignSystemR.color.expiredCardBackground, timerFace = false)
        timerContent.visibility = View.GONE
        wakeContent.visibility  = View.GONE
        alarmContent.visibility = View.VISIBLE
        tvAlarmName.text = spec.title
        if (spec.subtitle.isNotEmpty()) tvAlarmSubtitle.text = spec.subtitle
        bindButton(btnStop, spec, spec.buttons.getOrNull(0))
    }

    private fun renderWake(spec: CardSpec) {
        TimerFaceStyler.paintCard(this, DesignSystemR.color.expiredCardBackground, timerFace = false)
        timerContent.visibility = View.GONE
        alarmContent.visibility = View.GONE
        wakeContent.visibility  = View.VISIBLE
        tvWakeName.text     = spec.title
        tvWakeSubtitle.text = spec.subtitle
        bindButton(btnWakeDismiss, spec, spec.buttons.getOrNull(0))
        val primary = spec.buttons.getOrNull(1)
        bindButton(btnWakePrimary, spec, primary)
        // The layout's tint is green; a card that names another (the end card's Yield is orange, like Pause) gets it, and the next
        // card without one gets green back — the view is reused.
        btnWakePrimary.backgroundTintList = ColorStateList.valueOf(color(tintRes(primary?.tint ?: CardTint.GREEN)))
        btnWakePrimary.jumpDrawablesToCurrentState()
    }

    /** Label, enabled state and press / hold wiring of one button; a button the card does not have is hidden. */
    private fun bindButton(view: MaterialButton, spec: CardSpec, button: CardButton?) {
        if (button == null) {
            view.visibility = View.GONE
            view.setOnClickListener(null)
            view.setOnLongClickListener(null)
            return
        }
        view.visibility = View.VISIBLE
        view.text       = button.label
        view.isEnabled  = button.enabled
        view.setOnClickListener { controller?.press(spec.id, button.id) }
        if (button.longPressId != null) {
            view.setOnLongClickListener { controller?.press(spec.id, button.id, long = true); true }
        } else {
            view.setOnLongClickListener(null)
        }
    }

    // ── The card's own clock ──────────────────────────────────────────────────

    private fun needsTicking(spec: CardSpec): Boolean = when (spec.kind) {
        CardKind.TIMER -> spec.clockEpochMs > 0L
        CardKind.ALARM -> spec.clockEpochMs > 0L
        CardKind.WAKE  -> false
    }

    private fun updateClock() {
        val spec = shown ?: return
        val now = System.currentTimeMillis()
        when (spec.kind) {
            CardKind.TIMER -> tvTimerDisplay.text =
                if (spec.clockEpochMs > 0L) CardClock.format(CardClock.remainingSeconds(spec.clockEpochMs, now)) else spec.clockText
            CardKind.ALARM -> tvAlarmElapsed.text =
                CardClock.formatElapsed(if (spec.clockEpochMs > 0L) CardClock.elapsedSeconds(spec.clockEpochMs, now) else 0L)
            CardKind.WAKE -> Unit
        }
    }

    /** Milliseconds until the displayed second next changes, so the text flips on the second, not up to a second late. */
    private fun nextTickDelayMs(): Long {
        val spec = shown ?: return 1000L
        val now = System.currentTimeMillis()
        val into = when (spec.kind) {
            CardKind.TIMER -> (spec.clockEpochMs - now).let { if (it <= 0L) return 1000L else it % 1000L }
            else           -> 1000L - ((now - spec.clockEpochMs) % 1000L).coerceAtLeast(0L)
        }
        return (if (into <= 0L) 1000L else into) + 5L
    }

    private fun startTicking() {
        if (ticking) return
        ticking = true
        postDelayed(ticker, nextTickDelayMs())
    }

    private fun stopTicking() {
        ticking = false
        removeCallbacks(ticker)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val spec = shown
        if (spec != null && needsTicking(spec)) { updateClock(); startTicking() }
    }

    override fun onDetachedFromWindow() {
        stopTicking()                       // an endless callback must not outlive the view's time on screen
        stopStripBlinks(viewPhaseStatus)
        super.onDetachedFromWindow()
    }

    private fun color(res: Int): Int = ContextCompat.getColor(context, res)

    private fun tintRes(tint: CardTint): Int = when (tint) {
        CardTint.GREEN  -> DesignSystemR.color.timerGreen
        CardTint.YELLOW -> DesignSystemR.color.timerYellow
        CardTint.RED    -> DesignSystemR.color.timerRed
    }
}
