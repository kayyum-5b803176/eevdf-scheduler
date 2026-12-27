package com.eevdf.capabilities.alarmringer

/**
 * Is the app on the screen? What `app-foreground` last reported (`screen/changed`), remembered here, so a timer that ends decides at once
 * and asks nobody (7.80.5). Before the first report the answer is no, which is right: no page has opened yet, for example when an alarm
 * started the process.
 */
internal object AppOnScreen {
    @Volatile var now = false
        private set
    private var lastReport = 0L

    /** Reports are numbered in the order things happened; one that arrives after a later one is dropped. */
    @Synchronized fun heard(number: Long, on: Boolean) {
        if (number <= lastReport) return
        lastReport = number
        now = on
    }
}
