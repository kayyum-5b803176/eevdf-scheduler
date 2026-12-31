package com.eevdf.capabilities.designsystem.screens

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The converted screens keep what the old layouts and activities had. */
class PilotScreensTest {

    private fun load(name: String): ScreenDef? {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
        // A screen file may live in any capability's assets.
        val file = dir?.let { File(it, "capabilities").walkTopDown().firstOrNull { f -> f.isFile && f.name == "$name.screen.yaml" && "/build/" !in f.path } }
        return if (file != null) Screens.parse(file.readText()) else null
    }

    @Test fun `task edit has seven cards, an acl tab and a Cancel and Save bar`() {
        val s = load("task-edit") ?: return
        assertEquals(listOf("config", "acl"), s.tabs.map { it.label })
        assertEquals(listOf("task", "timing", "priority", "load", "limits", "scheduler", "wake"), s.tabs[0].items.map { it.id })
        assertEquals(listOf("menu", "menu", "slider", "menu", "menu", "toggle", "choice"), s.tabs[0].items.map { it.type })
        assertEquals("Task Name *", s.tabs[0].items[0].text("entry"))
        assertEquals(listOf("acl"), s.tabs[1].items.map { it.id })
        assertEquals(listOf("cancel", "save"), s.bar.map { it.id })
        assertEquals(listOf("Default", "Notice", "Alert", "Custom"), s.tabs[0].items[6].list("options"))
        // Every card explains itself behind the info icon, and nothing else sits under a title.
        assertEquals(true, s.tabs[0].items.all { !it.text("help").isNullOrBlank() })
    }

    @Test fun `the isolated task edit page keeps the original cards, the shared ids and the same bar`() {
        val iso = load("task-edit-isolated") ?: return
        val merged = load("task-edit") ?: return
        assertEquals(listOf("config", "acl"), iso.tabs.map { it.label })
        // The cards, in the order of the original page; a field with `of` lives in the card before it.
        val cards = iso.tabs[0].items.filter { it.text("of") == null }.map { it.id }
        assertEquals(listOf("task", "slice", "priority", "load-manual", "group", "interrupt", "config", "share-on", "quota-on",
            "sleep-on", "semaphore-on", "wake", "scheduler", "identity"), cards)
        // What both pages bind in the same way: the bar, the ACL slot, the priority slider and the wake choice.
        assertEquals(merged.bar.map { it.id }, iso.bar.map { it.id })
        assertEquals(listOf("acl"), iso.tabs[1].items.map { it.id })
        for (id in listOf("priority", "wake")) {
            assertEquals(merged.tabs[0].items.first { it.id == id }.type, iso.tabs[0].items.first { it.id == id }.type)
        }
        // Options that code maps by name: these must match the app's own labels.
        val by = iso.allNodes().associateBy { it.id }
        assertEquals(listOf("Undefined", "User", "Group", "Process", "Thread", "Process Group", "Session"), by["kind"]!!.list("options"))
        assertEquals(listOf("Default", "Notice", "Alert", "Custom"), by["profile"]!!.list("options"))
        assertEquals(listOf("Middle", "Initial"), by["resume"]!!.list("options"))
        assertEquals(listOf("INT-A", "INT-B"), by["interrupt-slot"]!!.list("options"))
        assertEquals(5, by["sched-class"]!!.list("options").size)
        assertEquals(2, by["rt-policy"]!!.list("options").size)
        assertEquals(listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"), by["rt-days"]!!.list("options"))
        // Every card explains itself behind the info icon.
        assertEquals(true, iso.tabs[0].items.filter { it.text("of") == null }.all { !it.text("help").isNullOrBlank() })
    }

    @Test fun `settings has four tabs with the rows it always had`() {
        val s = load("settings") ?: return
        assertEquals(listOf("platform", "app", "core", "data"), s.tabs.map { it.label })
        assertEquals(listOf(5, 3, 3, 5), s.tabs.map { it.items.size })
        assertEquals("files", s.tabs[3].items[2].id)
        // every row that has a target names one
        val targets = s.allNodes().mapNotNull { it.text("to") }
        assertEquals(13, targets.size)
    }

    @Test fun `event handle service has the test card for the other users`() {
        val s = load("event-service") ?: return
        assertEquals(listOf("other-users"), s.body.map { it.id })
        assertEquals(false, s.body[0].text("help").isNullOrBlank())
    }

    @Test fun `about has one card, explained behind its info icon`() {
        val s = load("about") ?: return
        assertEquals(listOf("application"), s.body.map { it.id })
        assertEquals("Application", s.body[0].text("label"))
        assertEquals(false, s.body[0].text("help").isNullOrBlank())
    }

    @Test fun `rules has its five toggles in order, each with an explanation`() {
        val s = load("rules") ?: return
        assertEquals(listOf("dl-wake", "rt-wake", "dl-end-alert", "rt-end-alert", "linux-rule"), s.body.map { it.id })
        assertEquals(true, s.body.all { !it.text("help").isNullOrBlank() })
        assertEquals("when on, an RT wake needs a strictly higher priority (equal does not preempt) and a DL wake needs an earlier deadline, as in linux.", s.body[4].text("help")!!.split("\n\n")[1])
        assertEquals("a deadline task that wakes by itself (sleep ends, a new period starts, a slot frees) asks to preempt the current task, even with the app closed.", s.body[0].text("help")!!.trim())
    }

    @Test fun `system config has the hoist level and the over quota choice with the options the preferences know`() {
        val s = load("system-config") ?: return
        assertEquals(listOf("choice", "choice"), s.body.map { it.type })
        assertEquals(listOf("hoist-level", "over-quota"), s.body.map { it.id })
        val (hoist, quota) = s.body
        assertEquals(listOf("down", "up"), hoist.list("options"))   // HoistDirection labels
        assertEquals(true, hoist.text("help")!!.contains("down:") && hoist.text("help")!!.contains("up:"))
        assertEquals(listOf("a", "b"), quota.list("options"))   // OverQuota labels
        assertEquals(true, quota.text("help")!!.contains("a:") && quota.text("help")!!.contains("b:"))
    }

    @Test fun `alarm has two toggles and a status row, every explanation behind the info icon`() {
        val s = load("alarm") ?: return
        assertEquals(listOf("toggle", "toggle", "status"), s.body.map { it.type })
        assertEquals(listOf("rearm-on-boot", "foreground-user", "scheduler-service"), s.body.map { it.id })
        assertEquals(true, s.body.all { !it.text("help").isNullOrBlank() })
        assertEquals(true, s.body.all { it.text("subtitle") == null && it.text("description") == null })   // no description lines on a card
        assertEquals(4, s.body[1].text("help")!!.split("\n\n").size)
    }

    @Test fun `notification has a toggle and a multichoice, every explanation behind the info icon`() {
        val s = load("notification") ?: return
        assertEquals(listOf("toggle", "multichoice"), s.body.map { it.type })
        assertEquals(listOf("lock-screen-overlay", "exclude-app"), s.body.map { it.id })
        assertEquals(true, s.body.all { !it.text("help").isNullOrBlank() })
        assertEquals(true, s.body.all { it.text("subtitle") == null && it.text("description") == null })
        assertEquals(2, s.body[1].text("help")!!.split("\n\n").size)
    }

    @Test fun `control has a quick action toggle and a hardware keys row with no description line`() {
        val s = load("control") ?: return
        assertEquals(listOf("toggle", "nav"), s.body.map { it.type })
        assertEquals("quick-action", s.body[0].id)
        assertEquals(false, s.body[0].text("help").isNullOrBlank())
        assertEquals("HardwareKeyActionActivity", s.body[1].text("to"))
        assertEquals(true, s.body.all { it.text("subtitle") == null && it.text("description") == null })
    }

    @Test fun `sound and vibration has a profile settings row and a haptic toggle, no description line`() {
        val s = load("sound-vibration") ?: return
        assertEquals(listOf("nav", "toggle"), s.body.map { it.type })
        assertEquals("ProfileSettingsActivity", s.body[0].text("to"))
        assertEquals("haptic", s.body[1].id)
        assertEquals(false, s.body[1].text("help").isNullOrBlank())
        assertEquals(true, s.body.all { it.text("subtitle") == null && it.text("description") == null })
    }

    @Test fun `hardware keys has one choice per key, every explanation behind the info icon`() {
        val s = load("hardware-keys") ?: return
        assertEquals(listOf("choice", "choice", "choice"), s.body.map { it.type })
        assertEquals(listOf("volume-up", "volume-down", "power"), s.body.map { it.id })
        assertEquals(listOf("None", "Stop"), s.body[2].list("options"))
        assertEquals(3, s.body[0].list("options").size)
        assertEquals(true, s.body.all { !it.text("help").isNullOrBlank() })
        assertEquals(true, s.body.all { it.text("subtitle") == null && it.text("description") == null })
    }

    @Test fun `permission has six status cards, every explanation behind the info icon`() {
        val s = load("permission") ?: return
        assertEquals(6, s.body.size)
        assertEquals(true, s.body.all { it.type == "status" })
        assertEquals(6, s.body.map { it.id }.toSet().size)
        assertEquals(true, s.body.all { !it.text("help").isNullOrBlank() })
        assertEquals(true, s.body.all { it.text("subtitle") == null && it.text("description") == null })
    }

    @Test fun `profile settings has the same six cards on four tabs and three more on notice`() {
        val s = load("profile-settings") ?: return
        assertEquals(listOf("Default", "Notice", "Alert", "Custom"), s.tabs.map { it.label })
        val six = listOf("timer-sound", "sound-timeout", "volume", "fade-in", "vib-pattern", "vib-timeout")
        val tabNames = listOf("default", "notice", "alert", "custom")
        s.tabs.forEachIndexed { i, tab ->
            val extra = if (tabNames[i] == "notice") listOf("execute-sound", "wait-sound", "action-volume") else emptyList()
            assertEquals((six + extra).map { "${tabNames[i]}-$it" }, tab.items.map { it.id })
        }
        assertEquals(true, s.tabs.flatMap { it.items }.all { it.text("subtitle") == null && it.text("description") == null })
        assertEquals(7, s.tabs[0].items[4].list("options").size)
    }

    @Test fun `display has a ui tab of four cards, a theme tab with a picker and a preview, and a render tab of two rows`() {
        val s = load("display") ?: return
        assertEquals(listOf("ui", "theme", "render"), s.tabs.map { it.label })
        assertEquals(listOf("dark-mode", "simple-mode", "unit-format", "window-calibrate"), s.tabs[0].items.map { it.id })
        assertEquals(listOf("choice", "toggle", "toggle", "toggle"), s.tabs[0].items.map { it.type })
        assertEquals(listOf("Light", "Dark", "System"), s.tabs[0].items[0].list("options"))
        assertEquals(true, s.tabs[0].items.all { !it.text("help").isNullOrBlank() })
        // The theme tab: the picker lists every theme, then a preview section with each kind of field, two of them inside a toggle's card.
        assertEquals(listOf("choice", "status", "choice", "section"), s.tabs[1].items.map { it.type })
        assertEquals(com.eevdf.capabilities.designsystem.entities.CardTheme.labels, s.tabs[1].items[0].list("options"))
        // Then the colour presets (a status card whose palette icon opens the sheet), then the variant of the task editor, Isolated first (the default).
        assertEquals("color-preset", s.tabs[1].items[1].id)
        assertEquals("variant", s.tabs[1].items[2].id)
        assertEquals(com.eevdf.capabilities.designsystem.entities.EditVariant.labels, s.tabs[1].items[2].list("options"))
        val preview = s.tabs[1].items[3].items
        assertEquals(listOf("menu", "duration", "toggle", "duration", "toggle", "number"), preview.map { it.type })
        assertEquals(listOf("preview-quota", "preview-realtime"), preview.filter { it.text("of") != null }.map { it.text("of") })
        assertEquals(listOf("LayoutDemoActivity", "ColorActivity"), s.tabs[2].items.map { it.text("to") })
        assertEquals(true, s.tabs.flatMap { it.items }.all { it.text("subtitle") == null && it.text("description") == null })
    }

    @Test fun `backup opens on the manual tab (export and import), then the auto tab (safety copies)`() {
        val s = load("backup") ?: return
        assertEquals(listOf("manual", "auto"), s.tabs.map { it.label })
        assertEquals(listOf("export", "import"), s.tabs[0].items.map { it.id })
        assertEquals(listOf("safety"), s.tabs[1].items.map { it.id })
        val all = s.tabs.flatMap { it.items }
        assertEquals(true, all.all { it.type == "status" && !it.text("help").isNullOrBlank() })
        assertEquals(true, all.all { it.text("subtitle") == null && it.text("description") == null })
        assertEquals(3, s.tabs[0].items[1].text("help")!!.split("\n\n").size)
    }

    @Test fun `multiuser sync has a config tab and a bluetooth tab, every explanation behind the info icon`() {
        val s = load("multiuser-sync") ?: return
        assertEquals(listOf("config", "bluetooth"), s.tabs.map { it.label })
        assertEquals(listOf("sync-enable", "folder", "ring-mode", "details"), s.tabs[0].items.map { it.id })
        assertEquals(listOf("bluetooth", "peer", "keep-alive", "bt-status"), s.tabs[1].items.map { it.id })
        assertEquals(listOf("Swarm", "Handover"), s.tabs[0].items[2].list("options"))
        assertEquals("Sync", s.tabs[0].items[0].text("label"))
        val all = s.tabs.flatMap { it.items }
        assertEquals(true, all.all { !it.text("help").isNullOrBlank() })
        assertEquals(true, all.all { it.text("subtitle") == null && it.text("description") == null })
    }

    @Test fun `auto switch has three toggle cards, the bubble shown only while quick switch is on, every explanation behind the info icon`() {
        val s = load("auto-switch") ?: return
        assertEquals(listOf("call-detection", "quick-switch", "bubble"), s.body.map { it.id })
        assertEquals(true, s.body.all { it.type == "toggle" && !it.text("help").isNullOrBlank() })
        assertEquals("quick-switch", s.body[2].text("showIf"))
        assertEquals(true, s.body.all { it.text("subtitle") == null && it.text("description") == null })
    }

    @Test fun `the shutdown page has the power icon to hold and the commands in the overflow menu`() {
        val s = load("shutdown") ?: return
        assertEquals(listOf("action:power", "item:commands"), s.toolbar.map { "${it.type}:${it.id}" })
        assertEquals("hold", s.toolbar[0].kind)
        val commands = load("shutdown-commands") ?: return
        assertEquals(listOf("start", "check", "release"), commands.body.map { it.id })
        assertEquals(true, commands.body.all { it.type == "status" && !it.text("help").isNullOrBlank() })
    }

    @Test fun `what others plug in comes after a screen's own entries, and the rows only in the named tab`() {
        val s = load("settings") ?: return
        val row = Node("nav", mapOf("id" to "p", "label" to "wifi"), emptyMap(), emptyList())
        val more = s.plus(listOf(ToolbarEntry("item", "m", "Commands")), "app", listOf(row))
        assertEquals(s.toolbar.size + 1, more.toolbar.size)
        assertEquals("p", more.tabs.first { it.label == "app" }.items.last().id)
        assertEquals(s.tabs.filter { it.label != "app" }.map { it.items.size }, more.tabs.filter { it.label != "app" }.map { it.items.size })
        assertEquals(s.allNodes().size + 1, more.allNodes().size)
    }
}
