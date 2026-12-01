package com.eevdf.capabilities.callautoswitch

/**
 * Whether a call is in progress, as far as the hover bubble is concerned.
 *
 * Kept in the process rather than inside the accessibility service because the service is connected by the system
 * on its own schedule: when a call starts and the app process has just been created for it, the call-started event
 * can be published BEFORE the service connects, and bus events are delivered once, never held. [OverlayCommandHandler]
 * is built when the process starts (before any receiver or service can publish), so it records the state here, and the
 * service reads it the moment it connects and then follows [setListener].
 */
internal object BubbleCallState {

    @Volatile var active: Boolean = false
        private set

    @Volatile private var listener: ((Boolean) -> Unit)? = null

    /** Records the new state; the listener hears of a real change only (the event can arrive twice per call). */
    fun setActive(value: Boolean) {
        if (active == value) return
        active = value
        listener?.invoke(value)
    }

    /** At most one listener: the connected accessibility service. Pass null to remove it. */
    fun setListener(l: ((Boolean) -> Unit)?) {
        listener = l
    }
}
