package com.eevdf.capabilities.designsystem.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The task card file keeps every view the old layout had, and a card file that breaks the vocabulary is refused. */
class CardSpecTest {

    private fun root(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
        return dir ?: error("no repository root")
    }

    private fun repoFile(path: String): File = File(root(), path).also { assertTrue("missing $path", it.isFile) }

    private val cardPath = "capabilities/task-list-screen/src/main/assets/cards/task.card.yaml"

    private fun task(): CardDef = Cards.parse(repoFile(cardPath).readText())

    /** What item_task.xml declared, in its order. */
    private val ids = listOf(
        "cardTask", "viewRunningIndicator", "layoutCardContent", "tvRank", "tvTaskName", "tvCategory", "tvLinkBadge", "tvPriority",
        "tvDlStatus", "tvRtStatus", "tvQuotaRemaining", "progressTask", "progressNotice", "progressQuota", "rowTimeInfo", "tvTimeSlice",
        "tvRemaining", "rowEevdfMetrics", "tvVruntime", "tvVdeadline", "tvCpuShare", "tvRunCount", "rowActionButtons", "btnSleep",
        "btnWake", "btnRevert", "btnResetSlice", "btnGroupToggle", "btnRun", "btnComplete", "btnDelete",
    )

    @Test fun `the task card has every view the old layout had, in its order`() {
        assertEquals(ids, task().ids())
    }

    @Test fun `the view holder finds exactly the views the card file names`() {
        val holder = repoFile("capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen/output/task-view-holder.kt").readText()
        val used = Regex("R\\.id\\.([A-Za-z0-9]+)").findAll(holder).map { it.groupValues[1] }.toSet()
        assertEquals(task().ids().toSet(), used)
    }

    @Test fun `every view name is declared as an id for the app`() {
        val xml = repoFile("capabilities/task-list-screen/src/main/res/values/ids.xml").readText()
        val declared = Regex("<item name=\"([A-Za-z0-9]+)\" type=\"id\"").findAll(xml).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), task().ids().toSet() - declared)
    }

    @Test fun `the parts that start hidden are the ones the old layout hid`() {
        val by = task().all().filter { it.id != null }.associateBy { it.id }
        val gone = listOf("tvRank", "tvLinkBadge", "tvDlStatus", "tvRtStatus", "tvQuotaRemaining", "progressNotice", "progressQuota",
            "btnSleep", "btnWake", "btnRevert", "btnResetSlice", "btnGroupToggle")
        assertEquals(gone.toSet(), by.filterValues { it.start == "gone" }.keys)
        assertEquals(setOf("viewRunningIndicator"), by.filterValues { it.start == "invisible" }.keys)
    }

    @Test fun `the action row has the same eight buttons around one gap`() {
        val actions = task().all().first { it.id == "rowActionButtons" }
        assertEquals(listOf("btnSleep", "btnWake", null, "btnRevert", "btnResetSlice", "btnGroupToggle", "btnRun", "btnComplete", "btnDelete"), actions.items.map { it.id })
        assertEquals("spacer", actions.items[2].type)
        assertEquals(Cards.ICONS.toSet(), actions.items.mapNotNull { it.icon }.toSet())
    }

    @Test fun `the host knows every icon and every pill the card file can ask for`() {
        val host = repoFile("capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen/output/task-card-host.kt").readText()
        for (icon in Cards.ICONS) assertTrue("host has no icon '$icon'", "\"$icon\"" in host)
        for (role in listOf("pill-dl", "pill-rt", "pill-link")) assertTrue("host has no shape '$role'", "\"$role\"" in host)
        for (id in task().ids()) assertTrue("host has no id '$id'", "\"$id\"" in host)
    }


    private val timerPath = "capabilities/timer-card/src/main/assets/cards/timer.card.yaml"
    private fun timer(): CardDef = Cards.parse(repoFile(timerPath).readText())

    @Test fun `the timer face has every view the XML face had, in its order`() {
        assertEquals(
            listOf("layoutTimerContent", "tvCurrentTaskName", "tvTimerPriority", "tvTimerDisplay", "viewPhaseStatus", "btnScheduleNext", "btnStartPause", "btnInt"),
            timer().ids(),
        )
    }

    @Test fun `the timer face's views are declared as ids and known to the host`() {
        val xml = repoFile("capabilities/timer-card/src/main/res/values/ids.xml").readText()
        val declared = Regex("<item name=\"([A-Za-z0-9]+)\" type=\"id\"").findAll(xml).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), timer().ids().toSet() - declared)
        val host = repoFile("capabilities/timer-card/src/main/kotlin/com/eevdf/capabilities/timercard/timer-card-host.kt").readText()
        for (id in timer().ids()) assertTrue("host has no id '$id'", "\"$id\"" in host)
    }

    @Test fun `the card view finds exactly the timer face's views and the layout no longer holds them`() {
        val view = repoFile("capabilities/timer-card/src/main/kotlin/com/eevdf/capabilities/timercard/timer-card-view.kt").readText()
        val layout = repoFile("capabilities/timer-card/src/main/res/layout/view_timer_card.xml").readText()
        for (id in timer().ids().drop(1)) {
            assertTrue("timer-card-view.kt does not use R.id.$id", "R.id.$id" in view)
            assertTrue("view_timer_card.xml still declares $id", "@+id/$id\"" !in layout)
        }
    }


    private fun alarm(): CardDef = Cards.parse(repoFile("capabilities/timer-card/src/main/assets/cards/alarm.card.yaml").readText())

    @Test fun `the alarm face has every view the XML face had, plus the space that keeps the card's height`() {
        assertEquals(
            listOf("layoutAlarmContent", "tvAlarmTaskName", "tvAlarmSubtitle", "tvAlarmElapsed", "viewAlarmSpace", "btnStopAlarm"),
            alarm().ids(),
        )
        assertEquals("invisible", alarm().all().first { it.id == "viewAlarmSpace" }.start)
    }

    @Test fun `the alarm face's views are declared and known to the host, found by the card view, and gone from the layout`() {
        val xml = repoFile("capabilities/timer-card/src/main/res/values/ids.xml").readText()
        val declared = Regex("<item name=\"([A-Za-z0-9]+)\" type=\"id\"").findAll(xml).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), alarm().ids().toSet() - declared)
        val host = repoFile("capabilities/timer-card/src/main/kotlin/com/eevdf/capabilities/timercard/timer-card-host.kt").readText()
        val view = repoFile("capabilities/timer-card/src/main/kotlin/com/eevdf/capabilities/timercard/timer-card-view.kt").readText()
        val layout = repoFile("capabilities/timer-card/src/main/res/layout/view_timer_card.xml").readText()
        for (id in alarm().ids()) {
            assertTrue("host has no id '$id'", "\"$id\"" in host)
            assertTrue("view_timer_card.xml still declares $id", "@+id/$id\"" !in layout)
        }
        for (id in alarm().ids().drop(1) - "viewAlarmSpace") assertTrue("timer-card-view.kt does not use R.id.$id", "R.id.$id" in view)
    }


    private fun wake(): CardDef = Cards.parse(repoFile("capabilities/timer-card/src/main/assets/cards/wake.card.yaml").readText())

    @Test fun `the wake face has every view the XML face had, plus the space that keeps the card's height`() {
        assertEquals(
            listOf("layoutWakeContent", "tvWakeTaskName", "tvWakeSubtitle", "viewWakeSpace", "btnWakeDismiss", "btnWakePrimary"),
            wake().ids(),
        )
        assertEquals("invisible", wake().all().first { it.id == "viewWakeSpace" }.start)
    }

    @Test fun `the wake face's views are declared and known to the host, found by the card view, and gone from the layout`() {
        val xml = repoFile("capabilities/timer-card/src/main/res/values/ids.xml").readText()
        val declared = Regex("<item name=\"([A-Za-z0-9]+)\" type=\"id\"").findAll(xml).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), wake().ids().toSet() - declared)
        val host = repoFile("capabilities/timer-card/src/main/kotlin/com/eevdf/capabilities/timercard/timer-card-host.kt").readText()
        val view = repoFile("capabilities/timer-card/src/main/kotlin/com/eevdf/capabilities/timercard/timer-card-view.kt").readText()
        val layout = repoFile("capabilities/timer-card/src/main/res/layout/view_timer_card.xml").readText()
        for (id in wake().ids()) {
            assertTrue("host has no id '$id'", "\"$id\"" in host)
            assertTrue("view_timer_card.xml still declares $id", "@+id/$id\"" !in layout)
        }
        for (id in wake().ids().drop(1) - "viewWakeSpace") assertTrue("timer-card-view.kt does not use R.id.$id", "R.id.$id" in view)
    }


    private fun screen(path: String): CardDef = Cards.parse(repoFile(path).readText())

    @Test fun `the two full-screen alerts have every view the old screens had`() {
        val alarm = screen("capabilities/alarm-ringer/src/main/assets/cards/alarm-screen.card.yaml")
        assertEquals(
            listOf("alarmScreenRoot", "tvAlarmActivityKicker", "tvAlarmActivityTaskName", "tvAlarmActivityElapsed", "tvAlarmActivityCaption", "btnAlarmActivityStop"),
            alarm.ids(),
        )
        val wake = screen("capabilities/task-wake/src/main/assets/cards/wake-screen.card.yaml")
        assertEquals(listOf("wakeAlertRoot", "tvWakeAlertTitle", "tvWakeAlertSubtitle", "btnWakeAlertDismiss", "btnWakeAlertPause"), wake.ids())
        assertEquals("gone", wake.all().first { it.id == "btnWakeAlertPause" }.start)
    }

    @Test fun `each alert's views are declared, known to its host and used by its activity`() {
        val pairs = listOf(
            Triple("capabilities/alarm-ringer", "alarm-screen", "alarm-activity.kt"),
            Triple("capabilities/task-wake", "wake-screen", "wake-alert-activity.kt"),
        )
        for ((module, file, activity) in pairs) {
            val def = screen("$module/src/main/assets/cards/$file.card.yaml")
            val ids = repoFile("$module/src/main/res/values/ids.xml").readText()
            val declared = Regex("<item name=\"([A-Za-z0-9]+)\" type=\"id\"").findAll(ids).map { it.groupValues[1] }.toSet()
            assertEquals(emptySet<String>(), def.ids().toSet() - declared)
            val dir = File(root(), "$module/src/main/kotlin").walkTopDown().filter { it.isFile }.toList()
            val host = dir.first { it.name == "$file-host.kt" }.readText()
            for (id in def.ids()) assertTrue("$file host has no id '$id'", "\"$id\"" in host)
            val act = dir.first { it.name == activity }.readText()
            assertTrue("$activity does not build the screen from its host", "${if (file == "alarm-screen") "AlarmScreenHost" else "WakeScreenHost"}.build" in act)
        }
        assertTrue("the alarm layout is still there", !File(root(), "capabilities/alarm-ringer/src/main/res/layout/activity_alarm.xml").exists())
    }

    @Test fun `a big button stands alone and a fixed text may carry a label`() {
        val bad = Cards.problems(card("  - type: row\n    role: buttons\n    items:\n      - { type: button, id: btnA, role: big-light, label: Stop }"))
        assertTrue(bad.any { "stands alone" in it })
        assertEquals(emptyList<String>(), Cards.problems(card("  - { type: text, id: tvA, role: kicker, label: Timer expired }\n  - { type: button, id: btnB, role: big-light, label: Stop }")))
    }


    @Test fun `the main screen takes the look's page and bar colors, and every view it colors is in the layout`() {
        val activity = repoFile("capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen/main-activity.kt").readText()
        assertTrue("main-activity.kt does not apply the look's chrome", "MainChrome.apply(" in activity)
        assertTrue("main-activity.kt does not tint the toolbar menu", "MainChrome.tintMenu(" in activity)
        val layout = repoFile("capabilities/task-list-screen/src/main/res/layout/activity_main.xml").readText()
        for (id in listOf("toolbar", "tabLayout", "statsBar", "tvStats", "tvFairness", "tvScheduleRank")) assertTrue("activity_main.xml has no $id", "@+id/$id\"" in layout)
    }

    @Test fun `the timer card's outer margin follows the density gap`() {
        val delegate = repoFile("capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen/display-scale-delegate.kt").readText()
        assertTrue("the scale delegate does not set the timer card's gap", "TaskCardStyler.gapPx(" in delegate && "applyTimerCardGap()" in delegate)
        assertTrue("the delegate does not import ViewGroup", "import android.view.ViewGroup" in delegate)
    }

    @Test fun `no file types a size into code, so the baseline is empty`() {
        assertEquals("the literal-size baseline still lists files", "", repoFile("scripts/literal-size-baseline.txt").readText().trim())
        val dir = File(root(), "capabilities/file-manager/src/main/kotlin/com/eevdf/capabilities/filemanager")
        for (f in dir.listFiles { x -> x.name.endsWith(".kt") }!!) {
            val t = f.readText()
            assertTrue("${f.name} still has a dp helper", !Regex("""fun dp\(""").containsMatchIn(t))
            assertTrue("${f.name} still types a text size", !Regex("""textSize = \d""").containsMatchIn(t))
        }
    }

    @Test fun `the wake prompt is drawn by the number grid builder and its ids are declared`() {
        val dialog = repoFile("capabilities/task-wake/src/main/kotlin/com/eevdf/capabilities/taskwake/wake-prompt-dialog.kt").readText()
        assertTrue("the wake prompt does not use the builder", "NumberGridBuilder.build(" in dialog && "NumberGridBuilder.paint(" in dialog)
        assertTrue("the wake prompt still inflates a layout", "R.layout" !in dialog)
        val ids = repoFile("capabilities/task-wake/src/main/res/values/ids.xml").readText()
        for (id in listOf("tvWakeTitle", "wakeInfoIcon", "wakeModeGroup", "btnWakeModeAlarm", "btnWakeModeTimer", "etWakeDay", "etWakeMonth", "etWakeYear", "etWakeHour", "etWakeMinute", "etWakeSecond"))
            assertTrue("ids.xml does not declare $id", "name=\"$id\"" in ids)
        for (gone in listOf("dialog_wake_prompt.xml", "dialog_wake_title.xml"))
            assertTrue("$gone is still there", !File(root(), "capabilities/task-wake/src/main/res/layout/$gone").exists())
    }

    @Test fun `the bus log is a screen file with three list tabs, a toolbar filter with a count and an overflow menu`() {
        val act = repoFile("capabilities/bus-log/src/main/kotlin/com/eevdf/capabilities/buslog/bus-log-activity.kt").readText()
        assertTrue("the bus log is not a ScreenActivity", "class BusLogActivity : ScreenActivity()" in act)
        assertTrue("the version button is not on the toolbar", "screen.action(\"versions\").count" in act && "OptionSheet.showMany(" in act)
        assertTrue("the bus log does not open the searchable sheet", "OptionSheet.showManySearchable(" in act)
        assertTrue("the bus log still builds its own views", listOf("setContentView", "R.layout.", "LayoutInflater", "findViewById", "BadgeActionView(", "PanelRow").none { it in act })
        assertTrue("the bus log does not read the bus routes and health", "bus.routes()" in act && "bus.health()" in act)
        assertTrue("the filter count is not on the toolbar action", "screen.action(\"filter\").count" in act)
        assertTrue("Clear log is not in the overflow menu", "screen.menuItem(\"clear\")" in act)
        val screen = Screens.parse(repoFile("capabilities/bus-log/src/main/assets/screens/bus-log.screen.yaml").readText())
        assertEquals(listOf("Traffic", "Map", "Sockets", "Rules"), screen.tabs.map { it.label })
        assertEquals(listOf("traffic", "map", "sockets", "rules"), screen.tabs.map { it.items.single().id })
        assertTrue("a tab is not a list", screen.tabs.all { it.items.single().type == "list" })
        assertEquals(listOf("action:versions", "action:filter", "action:sort", "item:clear", "item:about"), screen.toolbar.map { "${it.type}:${it.id}" })
        assertTrue("the screen has a bottom bar", screen.bar.isEmpty())
        for (gone in listOf("res/layout/activity_event_log.xml", "res/layout/item_event_log_entry.xml", "res/menu/menu_event_log.xml"))
            assertTrue("$gone is still there", !File(root(), "capabilities/bus-log/src/main/$gone").exists())
    }

    @Test fun `a screen file's toolbar and list are checked by the parser`() {
        fun problems(body: String) = Screens.problems("screen: demo\ntitle: Demo\n$body")
        assertTrue(problems("toolbar:\n  - action: { id: filter, kind: filter, label: Filter }\n  - item: { id: clear, label: Clear }\nbody:\n  - list: { id: rows }").isEmpty())
        assertTrue("a layers icon on an action is accepted", problems("toolbar:\n  - action: { id: v, kind: filter, icon: layers, label: V }\nbody:\n  - list: { id: rows }").isEmpty())
        assertTrue("a power icon to hold is accepted", problems("toolbar:\n  - action: { id: p, kind: hold, icon: power, label: Hold }\nbody:\n  - note: x").isEmpty())
        assertTrue("an unknown icon passes", problems("toolbar:\n  - action: { id: v, kind: filter, icon: star, label: V }\nbody:\n  - note: x").any { "icon" in it })
        assertTrue("an item with an icon passes", problems("toolbar:\n  - item: { id: v, icon: layers, label: V }\nbody:\n  - note: x").isNotEmpty())
        assertTrue("an action with an unknown kind passes", problems("toolbar:\n  - action: { id: a, kind: star, label: A }\nbody:\n  - note: x").any { "kind" in it })
        assertTrue("a toolbar id may repeat another id", problems("toolbar:\n  - item: { id: rows, label: R }\nbody:\n  - list: { id: rows }").any { "used twice" in it })
        assertTrue("a list may share its tab", problems("body:\n  - list: { id: rows }\n  - note: x").any { "only item" in it })
        assertTrue("a list may sit in a section", problems("body:\n  - section: { title: S, items: [ { list: { id: rows } } ] }").any { "section" in it })
        assertTrue("a toolbar entry may be unknown", problems("toolbar:\n  - button: { id: b, label: B }\nbody:\n  - note: x").any { "unknown" in it })
    }

    @Test fun `the list and the toolbar menu are drawn by the design system and never by a screen`() {
        val d = "capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem"
        val rows = repoFile("$d/screens/list-rows.kt").readText()
        assertTrue("the list has no stable keys", "areItemsTheSame" in rows && "val key: String" in rows)
        assertTrue("the list does not take the look's colors", "ScreenChrome.colors(" in rows)
        val builder = repoFile("$d/screens/screen-builder.kt").readText()
        assertTrue("a list tab is not drawn beside the scroll area", "ListPane.build(" in builder && "scrollShown" in builder)
        val activity = repoFile("$d/screens/screen-activity.kt").readText()
        assertTrue("the toolbar is not put into the action bar menu", "onCreateOptionsMenu" in activity && "toolbarMenu.fill(" in activity)
        assertTrue("the badge cannot take the bar's own colors", "ink: Int? = null" in repoFile("$d/output/badge-action-view.kt").readText())
        assertTrue("the design system has no recycler dependency", "libs.androidx.recyclerview" in repoFile("capabilities/design-system/build.gradle.kts").readText())
    }

    @Test fun `the searchable sheet has its search on top, the same size as Close, cannot be dragged, and only Close dismisses it`() {
        val sheet = repoFile("capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem/output/option-sheet.kt").readText()
        val searchable = sheet.substring(sheet.indexOf("fun showManySearchable("), sheet.indexOf("/** One profile row of [showActions]. */"))
        assertTrue("the search is not the sheet's header", "header = {" in searchable && "addSearch(" in searchable)
        assertTrue("the sheet is not locked open", "lockedOpen = true" in searchable)
        assertTrue("a locked sheet can still be swiped away or dragged", "isHideable = false" in sheet && "isDraggable = false" in sheet && "setCanceledOnTouchOutside(false)" in sheet)
        for (fromClose in listOf("close.textSize", "close.strokeWidth", "close.cornerRadius", "visibleHeight(close)"))
            assertTrue("the search box does not take $fromClose from the Close button", fromClose in sheet)
    }

    @Test fun `the group picker is a locked list sheet with a title, back arrow and search`() {
        val picker = repoFile("capabilities/group-picker/src/main/kotlin/com/eevdf/capabilities/grouppicker/output/picker-dialog.kt").readText()
        assertTrue("the picker does not build a ListSheet", "ListSheet.build(" in picker && "sheet.prepare(" in picker)
        assertTrue("the picker is not a bottom sheet dialog", "BottomSheetDialog(requireContext())" in picker)
        assertTrue("the picker still inflates a layout", "R.layout" !in picker && "RecyclerView" !in picker)
        assertTrue("the back arrow is not shown only while drilling", "sheet.setBackVisible(step != null)" in picker)
        val sheet = repoFile("capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem/output/list-sheet.kt").readText()
        for (locked in listOf("isHideable = false", "isDraggable = false", "setCanceledOnTouchOutside(false)"))
            assertTrue("the list sheet does not set $locked", locked in sheet)
        for (gone in listOf("dialog_group_picker.xml", "item_group_picker_entry.xml", "item_group_picker_header.xml", "item_group_picker_divider.xml"))
            assertTrue("$gone is still there", !File(root(), "capabilities/group-picker/src/main/res/layout/$gone").exists())
    }

    @Test fun `links and fork are screen files with the task edit frame`() {
        for ((name, activity, bar) in listOf(
            Triple("links", "capabilities/links-screen/src/main/kotlin/com/eevdf/capabilities/linksscreen/links-activity.kt", "Create link"),
            Triple("fork", "capabilities/fork-screen/src/main/kotlin/com/eevdf/capabilities/forkscreen/fork-activity.kt", "Create fork"),
        )) {
            val yaml = repoFile("capabilities/$name-screen/src/main/assets/screens/$name.screen.yaml").readText()
            assertTrue("$name has no tabs", "tabs:" in yaml && "label: Create" in yaml)
            assertTrue("$name has no Cancel and main action bar", "bar:" in yaml && "label: Cancel" in yaml && "label: $bar" in yaml)
            val code = repoFile(activity).readText()
            assertTrue("$name is not a ScreenActivity", ": ScreenActivity()" in code && "screenName = \"$name\"" in code)
            assertTrue("$name still builds views", "R.layout" !in code && "R.id" !in code && "RecyclerView" !in code && "setContentView" !in code)
            assertTrue("$name does not pick through PickerDialog", "PickerDialog()" in code)
        }
        assertTrue("the tab shows a count", "Recent (" !in repoFile("capabilities/fork-screen/src/main/assets/screens/fork.screen.yaml").readText() &&
            "setLabel" !in repoFile("capabilities/fork-screen/src/main/kotlin/com/eevdf/capabilities/forkscreen/fork-activity.kt").readText())
        for (gone in listOf(
            "capabilities/links-screen/src/main/res/layout/activity_links.xml", "capabilities/links-screen/src/main/res/layout/item_link_entry.xml",
            "capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem/output/form-page.kt",
        )) assertTrue("$gone is still there", !File(root(), gone).exists())
    }

    @Test fun `a value item always has a starting value`() {
        val problems = try { Screens.parse(repoFile("capabilities/fork-screen/src/main/assets/screens/fork.screen.yaml").readText()); "" } catch (e: ScreenException) { e.message.orEmpty() }
        assertEquals("the fork screen file is not valid: $problems", "", problems)
        val bare = "screen: t\ntitle: t\nbody:\n  - value: { id: v, label: L }\n"
        val rejected = try { Screens.parse(bare); false } catch (e: ScreenException) { "value" in e.message.orEmpty() }
        assertTrue("a value item without a value was accepted", rejected)
    }

    @Test fun `the main screen's dial, status buttons and tab menu are built by the design system with the same icons`() {
        val dir = "capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen"
        val main = repoFile("$dir/main-activity.kt").readText()
        assertTrue("main-activity.kt does not build the speed dial", "SpeedDial.fill(" in main && "SpeedDial.styleMain(" in main && "TabMenu.adapter(" in main)
        for (icon in listOf("ic_speed_dial_link", "ic_speed_dial_fork", "ic_speed_dial_clone", "ic_speed_dial_task"))
            assertTrue("the speed dial lost its icon $icon", "R.drawable.$icon" in main)
        val sync = repoFile("$dir/menu-sync-delegate.kt").readText()
        assertTrue("the toolbar buttons lost their icons", "StatusActionView(activity, R.drawable.ic_sync," in sync && "R.drawable.outline_skip_next_24" in sync)
        assertTrue("main_menu.xml still points at a deleted layout", "actionLayout" !in repoFile("capabilities/task-list-screen/src/main/res/menu/main_menu.xml").readText())
        for (gone in listOf("section_main_speed_dial", "menu_action_sync", "menu_action_schedule_next", "item_tab_menu", "item_tab_menu_status"))
            assertTrue("$gone.xml is still there", !File(root(), "capabilities/task-list-screen/src/main/res/layout/$gone.xml").exists())
    }

    @Test fun `a speed dial row is one height and spaced like cards`() {
        val dial = repoFile("capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem/output/speed-dial.kt").readText()
        assertTrue("the button does not take the row height", "customSize = rowHeight" in dial)
        assertTrue("the label card does not take the row height", "WRAP_CONTENT, rowHeight)" in dial)
        assertTrue("the label card keeps the theme's default content padding", "setContentPadding(0, 0, 0, 0)" in dial)
        assertTrue("the rows are not spaced by the card gap", "topMargin = cardGap; bottomMargin = cardGap" in dial && "TaskCardStyler.gapPx(context)" in dial)
    }

    @Test fun `a button belongs in the buttons row and needs a label and a role`() {
        val bad = Cards.problems(card("  - { type: button, id: btnA, role: outlined, label: A }\n  - type: row\n    role: buttons\n    items:\n      - { type: button, id: btnB, role: wide }"))
        assertTrue(bad.any { "row whose role is 'buttons'" in it })
        assertTrue(bad.any { "label" in it })
        assertTrue(bad.any { "'wide' is not one of" in it })
    }

    @Test fun `the screens guide says what each part is`() {
        val guide = repoFile("docs/manual/SCREENS.md").readText()
        val from = guide.indexOf("## Cards")
        assertTrue("SCREENS.md has no '## Cards' section", from >= 0)
        val section = guide.substring(from)
        for (type in Cards.TYPES) assertTrue("SCREENS.md does not describe the '$type' part", "`$type`" in section)
    }

    private fun card(body: String) = "card: task\nid: cardTask\nparts:\n$body"

    @Test fun `a card file that breaks the vocabulary says everything wrong at once`() {
        val bad = card("""
            |  - { type: text, id: tvA, role: shout }
            |  - { type: text, id: tvA, role: title }
            |  - { type: banner, id: x }
            |  - { type: text, role: title }
            |  - { type: text, id: tvB, role: title, size: 12 }
            |  - { type: action, id: btnX, icon: fly, tone: blue, label: X }
            |  - type: row
            |    role: stats
            |    items:
            |      - { type: action, id: btnY, icon: run, tone: blue, label: Y }
        """.trimMargin())
        val p = Cards.problems(bad)
        assertTrue(p.toString(), p.any { "role: 'shout'" in it })
        assertTrue(p.toString(), p.any { "'tvA' is used twice" in it })
        assertTrue(p.toString(), p.any { "'banner' is not a part" in it })
        assertTrue(p.toString(), p.any { "a text needs an id" in it })
        assertTrue(p.toString(), p.any { "not how it looks" in it })
        assertTrue(p.toString(), p.any { "icon: required" in it })
        assertTrue(p.toString(), p.count { "belongs in the row whose role is 'actions'" in it } == 2)
    }

    @Test fun `a card file needs its name, its id and at least one part`() {
        assertTrue(Cards.problems("parts: []").isNotEmpty())
        assertTrue(Cards.problems("card: task\nid: cardTask\nparts: []").any { "at least one part" in it })
        assertTrue(Cards.problems("card: Task\nid: card task\nparts:\n  - { type: spacer }").size >= 2)
    }

    @Test fun `a small valid card reads back`() {
        val d = Cards.parse(card("  - { type: text, id: tvA, role: title, start: gone, fill: true }\n  - { type: spacer }"))
        assertEquals(listOf("cardTask", "tvA"), d.ids())
        assertNotNull(d.parts[0].role)
        assertTrue(d.parts[0].fill)
    }

    @Test fun quickActionSitsLeftOfTheAddButton() {
        val delegate = repoFile("capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen/display-scale-delegate.kt").readText()
        val layout = repoFile("capabilities/task-list-screen/src/main/res/layout/activity_main.xml").readText()
        val dimens = repoFile("capabilities/design-system/src/main/res/values/dimens.xml").readText()
        for (name in listOf("app_fab_size", "app_fab_gap", "app_fab_clearance")) {
            assertTrue("$name is not a named dimen", "name=\"$name\"" in dimens)
            assertTrue("$name is not used by the delegate", "dimen.$name" in delegate)
        }
        assertTrue("Quick Action is not moved beside the add button", "marginEnd = end" in delegate)
        assertTrue("Quick Action is not on the add button's row", "android:layout_marginBottom=\"@dimen/app_card_padding_md\"" in layout.substringAfter("@+id/fabQuickAction").substringBefore("/>"))
        assertTrue("the old 152dp stacked padding is back", "152" !in delegate)
    }

    @Test fun quickActionTakesTheLook() {
        val dial = repoFile("capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem/output/speed-dial.kt").readText()
        val main = repoFile("capabilities/task-list-screen/src/main/kotlin/com/eevdf/capabilities/tasklistscreen/main-activity.kt").readText()
        assertTrue("styleSecondary is missing", "fun styleSecondary(fab: FloatingActionButton)" in dial)
        assertTrue("the look's bar colour is not used", "look.p.bar" in dial.substringAfter("fun styleSecondary"))
        assertTrue("Quick Action is not styled with the look", "SpeedDial.styleSecondary(fabQuickAction)" in main.substringAfter("fun applyLookChrome"))
    }

    private val dsMain = "capabilities/design-system/src/main/kotlin/com/eevdf/capabilities/designsystem/output/"

    @Test fun paletteListsEverySwatchOfTheColourMatrixAndNothingElse() {
        val palette = repoFile(dsMain + "palette-colors.kt").readText()
        val colors = repoFile("capabilities/design-system/src/main/res/values/colors.xml").readText()
        val section = repoFile("capabilities/settings-screens/src/main/res/layout/section_color_palette.xml").readText()
        val tokens = Regex("Swatch\\(\"(app_[a-z]+_[a-z]+)\"").findAll(palette).map { it.groupValues[1] }.toList()
        assertEquals("the palette is 13 families by 7 codes", 91, tokens.size)
        for (token in tokens) {
            assertTrue("$token is not in colors.xml", "name=\"$token\"" in colors)
            assertTrue("$token is not a swatch of the colour matrix", "android:tag=\"" in section && "|$token\"" in section)
        }
    }

    @Test fun themeColorsStoreOnlyPaletteTokensAndNeverAFreeColour() {
        val theme = repoFile(dsMain + "theme-colors.kt").readText()
        val sheet = repoFile(dsMain + "color-sheet.kt").readText()
        assertTrue("a saved token is not checked against the palette", "PaletteColors.swatch(it) != null" in theme)
        assertTrue("an ARGB value is stored", "putInt" !in theme && "putLong" !in theme)
        assertTrue("the sheet has a hex field or a colour picker", "EditText" !in sheet && "Hue" !in sheet)
        assertTrue("Quick Action has a role of its own", "QUICK" !in theme)
    }

    @Test fun colorScreenHasUiAndPaletteTabsAndOneCardPerRole() {
        val yaml = repoFile("capabilities/settings-screens/src/main/assets/screens/color.screen.yaml").readText()
        val s = Screens.parse(yaml)
        assertEquals(listOf("UI", "Palette"), s.tabs.map { it.label })
        assertEquals(listOf("toolbar", "accent", "page", "timer"), s.tabs[0].items.map { it.id })
        assertTrue("every UI item is a colour card", s.tabs[0].items.all { it.type == "color" })
        assertEquals(listOf("palette"), s.tabs[1].items.map { it.id })
        assertEquals(listOf("reset", "apply"), s.bar.map { it.id })
        val theme = repoFile(dsMain + "theme-colors.kt").readText()
        for (role in listOf("toolbar", "accent", "page", "timer")) assertTrue("no ThemeRole for $role", "\"$role\"" in theme)
    }

    @Test fun everySurfaceReadsThePickedColours() {
        fun read(path: String) = repoFile(dsMain + path).readText()
        assertTrue("main chrome ignores the toolbar colour", "ThemeColors.bar(" in read("main-chrome.kt"))
        assertTrue("page chrome ignores the toolbar colour", "ThemeColors.bar(" in read("themed-chrome.kt"))
        assertTrue("screen chrome ignores the page colour", "ThemeColors.page(" in read("screen-chrome.kt"))
        assertTrue("the speed dial ignores the accent", "ThemeColors.accent(" in read("speed-dial.kt"))
        assertTrue("Quick Action ignores the toolbar colour", "ThemeColors.quick(" in read("speed-dial.kt"))
        assertTrue("the timer card ignores its colour", "ThemeColors.timer(" in read("timer-face-builder.kt"))
        assertTrue("the look's palette ignores the accent", "ThemeColors.tint(" in read("themed-inputs.kt"))
        assertTrue("task cards are not rebuilt when the accent changes", "ThemeRole.ACCENT" in read("task-card-styler.kt"))
    }

    @Test fun colorPresetsUsePaletteTokensOnlyAndStartWithTheThemeDefault() {
        val presets = repoFile(dsMain + "color-presets.kt").readText()
        val palette = repoFile(dsMain + "palette-colors.kt").readText()
        val tokens = Regex("\"(app_[a-z]+_[a-z]+)\"").findAll(presets).map { it.groupValues[1] }.toSet()
        assertTrue("a preset names no colour", tokens.isNotEmpty())
        for (token in tokens) assertTrue("$token is not a palette swatch", "Swatch(\"$token\"" in palette)
        val ids = Regex("ColorPreset\\(\"([a-z]+)\"").findAll(presets).map { it.groupValues[1] }.toList()
        assertEquals(listOf("default", "material", "forest", "ocean", "sunset", "graphite"), ids)
        assertTrue("Material native is not the app's own colours", "set(\"app_azure_xd\", \"app_orange_nd\", \"app_grey_xl\", \"app_azure_xd\")" in presets)
        assertTrue("the page is set for dark mode too", "ThemeRole.PAGE to RolePick(page, null)" in presets)
    }

    @Test fun colorPresetCardAndIconsAreWiredOnTheThemeTab() {
        val yaml = repoFile("capabilities/settings-screens/src/main/assets/screens/display.screen.yaml").readText()
        val s = Screens.parse(yaml)
        val theme = s.tabs.first { it.label == "theme" }
        assertEquals(listOf("theme", "color-preset", "variant"), theme.items.take(3).map { it.id })
        assertEquals("status", theme.items[1].type)
        val activity = repoFile("capabilities/settings-screens/src/main/kotlin/com/eevdf/capabilities/settingsscreens/display-settings-activity.kt").readText()
        assertTrue("the version icon is not the layers icon", "themeCard.onExtra(SkeletonIcon.LAYERS)" in activity)
        assertTrue("the colour presets do not use the palette icon", "presetCard.onClick(SkeletonIcon.PALETTE)" in activity)
        assertTrue("the screen is not rebuilt after a preset", "onClosed" in activity && "recreate()" in activity)
    }

    @Test fun settingsAreReadThroughTheContractAndEveryStateGroupHasAName() {
        val base = "capabilities/settings-storage/src/main/kotlin/com/eevdf/capabilities/settingsstorage"
        val contract = repoFile("$base/contract/settings-contract.kt").readText()
        val state = File(root(), "$base/state").listFiles { f -> f.name.endsWith(".kt") }!!
        val groups = state.flatMap { Regex("""^object (\w+)""", RegexOption.MULTILINE).findAll(it.readText()).map { m -> m.groupValues[1] } }
        assertTrue("state has no preference groups", groups.size >= 10)
        for (g in groups) assertTrue("contract has no name for $g", Regex("""typealias $g = """).containsMatchIn(contract))
        val outside = File(root(), "capabilities").walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") && !it.path.contains("/build/") && !it.path.contains("capabilities/settings-storage/src/main") }
            .filter { Regex("""settingsstorage\.state\.""").containsMatchIn(it.readText()) }
            .map { it.name }.toList()
        assertTrue("still import settingsstorage.state: $outside", outside.isEmpty())
        val logic = File(root(), "capabilities").walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") && !it.path.contains("/build/") && !it.path.contains("capabilities/task-storage/src/main") }
            .filter { Regex("""taskstorage\.logic\.""").containsMatchIn(it.readText()) }
            .map { it.name }.toList()
        assertTrue("still import taskstorage.logic: $logic", logic.isEmpty())
    }
}
