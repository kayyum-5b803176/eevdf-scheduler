# Screens are defined, not built (v7.0.0)

A screen is a file. It says **what is on the page**. It never says how anything looks. How a toggle, a heading or a page
looks is decided once, in the design system, so changing the design means editing the design system and nothing else.

```
capabilities/<module>/src/main/assets/screens/<name>.screen.yaml     what is on the screen
capabilities/<module>/.../<Name>Activity.kt                          extends ScreenActivity; binds data and actions only
capabilities/design-system/.../screens/                              the catalog, the reader, the renderers (the looks)
```

## A screen file

```yaml
screen: rules            # the name; must equal the file name (rules.screen.yaml)
title: rules             # the toolbar title
body:                    # a plain page ...   (or `tabs:` below, never both)
  - toggle:
      id: dl-wake
      label: DL wake
      help: >-
        text behind the info icon
  - dropdown: { id: level, label: Level, options: [off, class, task] }
  - divider
  - note: A short paragraph.
```

Every screen has the tab bar under the toolbar. Without `tabs` it is blank, but it keeps its height and look.

```yaml
tabs:                    # ... or a page with tabs
  - label: platform
    items:
      - nav: { label: display, subtitle: "appearance", to: DisplaySettingsActivity }
```

A screen may also have a fixed bar of buttons under the scrolling page (Cancel / Save): `bar:` is a list of `button` items,
the last one being the main action. Code binds them with `screen.button(id).onClick { }` and `.enabled`. The tab bar can be hidden
from code (`screen.tabs.visible = false`) reports the picked tab (`screen.tabs.onSelect { position -> }`) and can pick one (`screen.tabs.select(position)`).

```yaml
bar:
  - button: { id: cancel, label: Cancel }
  - button: { id: save, label: Save Task }
```

YAML subset: `key: value`, `- list`, `{ inline: maps }`, `[inline, lists]`, quotes, `#` comments, and `|` / `>` block text.
Quote text that contains `: ` or starts with a symbol. Tabs are not allowed.

## An activity

```kotlin
class RulesSettingsActivity : ScreenActivity() {
    override val screenName = "rules"                       // assets/screens/rules.screen.yaml
    override fun onScreen(screen: ScreenHandle) {           // optional; only for items that have an id
        screen.toggle("dl-wake").bind({ prefs.dlWake }) { prefs.dlWake = it }
    }
}
```

An activity never builds or inflates a view (`scripts/check_architecture.sh` rule 10). Handles read and write an item's
data (state, text, what a tap does); they cannot change its look.

`routes` (optional) maps a nav row's `to:` name to an activity class. A `to:` that contains a `.` is a class name; any
other name is looked up in `routes`, then taken as a class in the activity's own package.

## The catalog

Every component: what it is and its fields. `showIf` is on every one: `showIf: some-toggle-id` (or `"!some-toggle-id"`)
shows the item only while that toggle is on (off).

### section
A heading with items below it. Fields: `title` (required, the shorthand), `items` (required, a list of components; sections do not nest).

### divider
A separator between groups. No fields.

### nav
A row that opens another screen. Fields: `label` (required, the shorthand), `subtitle`, `to`, `id`.
With neither `to` nor `id` it is a plain row that does nothing. With an `id`, code can set its subtitle or its click action
(`screen.nav(id).onClick { … }`) for a target that needs more than a screen name.

### toggle
An on/off setting with its state line and an optional explanation behind an info icon. Fields: `id` (required), `label` (required), `help`.
Code: `screen.toggle(id).bind(get, set)`, `.checked`, `.onChange { }`, `.detail` (text after the state: "enabled · 411 × 842"),
`.onIcon(icon) { }` (an icon button beside the switch that stays visible and is dimmed while the switch is off; call it once per icon, each icon opening its own sheet, e.g. `SkeletonIcon.ACCESSIBILITY`, `MOVE`, `APPS`), `.onAction(icon) { }` (an icon button beside the switch, e.g. `SkeletonIcon.SYNC`, shown only while the switch is on), `.onMenu { }` (a hamburger beside the switch, dimmed while the switch is off, for settings that belong to this one; the usual
action is `OptionSheet.showActions`, a sheet of read-only info lines, a hairline and named rows that each carry a record and a
clear button).

### dropdown
Pick one of a list. Fields: `id` (required), `label` (required), `options` (required, a list).
Code: `screen.dropdown(id).bind(get, set)`, `.selected`, `.options`.

### choice
Pick one of a few options. A card in three rows: the title with an info icon (the `help` text), the current value, and a
hamburger icon. The hamburger (or a tap anywhere on the card) opens the options, one full-width row each with a radio mark
and the option's name only. Tapping a row picks it and closes. The options come in one of two forms, the same for every
screen: a full-screen page with a close button (`OptionDialog`) or a bottom sheet (`OptionSheet`): a drag handle, the rows
with no title and no lines between them, and a Close button at the bottom. The close button, swiping the sheet down,
tapping outside it and Back close it unchanged.
Fields: `id` (required), `label` (required), `options` (required, a list), `help`.
Code: `screen.choice(id).bind(get, set)`, `.selected`, `.options` (replace the list from the file), `.onPreview { }` (adds a preview icon beside the hamburger), `.disabled` (asked each time the
sheet opens: option → reason; those options show greyed as "name (reason)" and cannot be picked).
*Test mode:* `ChoiceHandle.STYLE` is `OptionStyle.PAGE`, `SHEET` or `CLASSIC` (the 7.0.2 look: value under the title, radio dialog).

### slider
Pick a number in a range. A card with the title and an info icon (the `help` text), a line under it with the current value, and a
slider. What the line says ("80%", "1 min", "Off") is up to code; the value is saved as the slider moves. Fields: `id` (required),
`label` (required), `min`, `max`, `step` (required numbers; `max` above `min`, `step` above 0), `help`.
Code: `screen.slider(id).bind(get, set) { value -> text }`, `.move(value)`.

### number
A whole number typed in a field. A card with the title and the field; the theme decides whether the field has a suffix (`%`), a stepper
or an icon. With `of: <toggle or menu id>` the field sits inside that earlier card instead of having a card of its own, and a toggle's card
closes it while the switch is off (the explanation then goes on the card that holds it, so `help` is refused). Fields: `id` (required), `label`
(required), `unit` (a suffix), `min` and `max` (what a stepper stays between; whole numbers, default 0 and 9999), `of`, `help`.
Code: `screen.number(id).value` (null while empty), `.bind({ get }, { set })`, `.onChange { v -> }`, `.error = "…"`.

### duration
A length of time as hours, minutes and seconds; the theme decides whether they are three fields, a field group with `h m s` suffixes,
steppers, labelled fields or a wheel. Fields: `id` (required), `label` (required), `of` (as for `number`), `help`.
Code: `screen.duration(id).seconds` (whole seconds), `.bind({ get }, { set })`, `.onChange { total -> }`, `.error = "…"`.

### text
A line of text typed in a field. It always lives inside a card (`of`, required): the field of a toggle's or a menu's card, under the
card's own field if it has one. `keys: number` opens the number keyboard (digits and a decimal point; use it for a value that is not a
whole number, such as a percentage with decimals). Fields: `id`, `label`, `keys` (`text` or `number`), `of`, `showIf`.
Code: `screen.text(id).bind({ get }, { set })`, `.text`, `.onChange { }`, `.error = "…"`, `.visible = false`, `.focus()`.

### pick
A read-only field that shows a value and does something when it is tapped (opens a picker or a dialog). Inside a card (`of`, required).
Fields: `id`, `label`, `of`, `showIf`. Code: `screen.pick(id).text = "…"`, `.onTap { }`, `.visible = false`.

### select
Pick one of a short list in a drop-down box, inside a card (`of`, required). Fields: `id`, `label`, `options` (required), `of`, `showIf`.
Code: `screen.select(id).bind({ get }, { set })`, `.selected`, `.options` (as written in the file), `.onChange { }`, `.visible`.

### scale
A slider with its label and its number on the line above it, inside a card (`of`, required). Fields: `id`, `label`, `min`, `max`,
`step` (as for `slider`), `of`, `showIf`. Code: `screen.scale(id).bind({ get }, { set })`, `.value`, `.format { "$it%" }`, `.enabled`, `.visible`.

### chips
A row of tick chips, any number on, inside a card (`of`, required). Fields: `id`, `options` (required), `of`, `showIf`.
Code: `screen.chips(id).selected` (a set of option names), `.onChange { set -> }`, `.visible`.

### multichoice
Pick any number of options from a list that code supplies at the moment it opens (for example the installed apps). A card in
three rows like `choice`: the title with an info icon (the `help` text), a summary line that code sets, and a hamburger icon.
The hamburger (or a tap on the card) calls the action code gave with `onOpen`; that action decides whether to open the sheet
or show something else first (a permission dialog, say). The sheet is `OptionSheet`: a drag handle, one row per option with a
radio-style mark and the name only, no title, no lines, a Close button. Every tap changes the set at once and the sheet stays
open until Close, a swipe down, a tap outside or Back. Fields: `id` (required), `label` (required), `help`.
Code: `screen.multichoice(id).summary`, `.onOpen { }`, `.choose(options, selected) { chosenNow -> }`.

### status
A state with a way to open it. A card with the title, an info icon (the `help` text), a line under the title that code sets
("enabled", "disabled", …) and an arrow button whose action code sets. Use it for a row that reports something and leads to
where it is changed. Fields: `id` (required), `label` (required), `help`.
Code: `screen.status(id).state`, `.onClick { }` or `.onClick(icon) { }` (another icon, e.g. `SkeletonIcon.EXPORT`), `.enabled` (false dims
the button while the card's work is running).
Code: `screen.status(id).state = "enabled"`, `screen.status(id).onClick { … }` (the arrow shows once this is set).

### color
A colour setting. A card with the title, an info icon (the `help` text), a line under the title that code writes (the name of the
colour now chosen, "Azure · 800", or "Look's own") and a button that shows that colour and opens the palette. Use it where a
person picks one of the app's palette colours for a part of the app (Display > Render > Color). Fields: `id` (required), `label`
(required), `help`.
Code: `screen.color(id).state`, `.show(argb)` (the colour on the button), `.onClick { }` (the button shows once this is set).
The palette sheet is `ColorSheet.show(context, role, current) { mode, token -> }`: the 13 x 7 swatches of `PaletteColors`, Light / Dark /
Both chips and "Use look's color"; no free colour. The choices live in `ThemeColors` (a swatch token per `ThemeRole` and mode), and the
toolbar, accent, page, timer card and Quick Action read them through `ThemeColors` when they are drawn.

### menu
A card whose line code writes and whose icon buttons code adds, each opening its own sheet. With `entry` the card also holds a
one-line text field (the text of `entry` says what to type). Use it for one feature with several settings: the card says
the state, each icon opens one group of settings. Fields: `id` (required), `label` (required), `entry`, `help`.
Code: `screen.menu(id).metric = "…"`, `.icon(SkeletonIcon.CLOCK) { open the sheet }` (returns a `MenuIcon` with `.enabled` and `.good`, green),
`.entry.text`, `.entry.set(text)`, `.entry.onChange { text -> }`, `.entry.error = "…"`, `.entry.focus()`. Sheets are built with `FormSheet`
(`design-system/output/form-sheet.kt`): notes, switches, radio rows, text fields that check as you type, sliders, chips and buttons.

### Hiding things from code
`screen.visible(id, on)` shows or hides a whole item (a card) by its id; a field inside a card has its own `.visible`. Use it for what only
sometimes applies (a card for groups only). `screen.reveal(id)` scrolls an item into view.

### button
A button. In `bar` it sits in the fixed bar at the bottom and the last one is the main action; in a body or tab it is a full-width
row. Fields: `id` (required), `label` (required). Code: `screen.button(id).onClick { }`, `.enabled`.

### value
A label with a value beside it. Fields: `label` (required), `value` (required, what it shows at first; never blank, so a card that is hidden at first starts with a dash), `note`, `id`.
Code: `screen.value(id).value = "…"`.

### note
A short explanatory paragraph. Fields: `text` (required, the shorthand).

### panel
A card with a title and an area that code fills with its own content: rows of figures, a chart, a calendar. Fields: `id`, `label` (both
required), `help` (what the card shows, behind the info icon; a chart's subtitle goes here, not on the card). Code:
`screen.panel(id).container` (add views to it; `StatRows` draws themed rows), `.addChart(chart)` (puts a chart in at the height
`chart:` chose), `.showEmpty("No data")` (a centered note) and `.visible`. Field `chart`: `standard` (default) or `tall`, the height of a
chart in the card; the design system owns the two heights (`app_chart_height_*`), so code never sets one.
The card, its title, its strip or hairline and its corners follow the theme; what code draws inside should take its colors from
`StatRows.colors(context)` (series, tones, heat levels, text) so it follows the theme too.

### list
A scrolling list of rows that fills its tab (or the whole screen), in the old event-log style: full-width rows with a title in bold monospace, a time or state at the end, a smaller line, a body text (two lines until the row is opened) and a hairline between rows, on the look's page color. It is not a card and has no info icon. Fields: `id` (required), `empty` (the centered note while there are no rows), `help` (what the list shows; code can offer it from the toolbar's overflow menu, `screen.list(id).help`). A list must be the only item of its tab (or of the body) and cannot be inside a section. Code: `screen.list(id).rows(listOf(ListRow(key, title, trailing, subtitle, body, expanded, actionLabel, onClick, onAction)), emptyText)`; `key` says which row is which, so a redraw changes only what changed; an `expanded` row shows all of its body and, with an `actionLabel`, that action (Copy). The page is the `list`'s: a tab holding one hides the scroll area and shows the list in its place.

### calendar
A card holding a month grid: a weekday header and day cells with up to three task dots. Fields: `id`, `label` (both required), `help`.
Code: `screen.calendar(id).grid.show(firstWeekday, days, onTap, onHold)` with a `CalendarDay` for each day (its number, today, ahead,
dot colors, "more"); `.visible`. Cell, dot and text sizes come from dimens.xml and colors from the theme, so code draws nothing itself.

### stat
One figure with its caption. Fields: `id`, `label` (both required). Consecutive `stat` items form one group that the theme arranges:
cards two a row, or square tiles (Carbon). Code: `screen.stat(id).value = "12h 40m"`.

### custom
An empty place the activity fills with its own view. Field: `id` (required, the shorthand). Use only when no component fits;
code: `screen.slot(id).container`. A custom item is a sign that the catalog is missing a component.

## The toolbar

A screen file may have a `toolbar`, the action bar's menu. Each entry is one thing, written `- action: { id, kind, label, icon? }` (a button in the bar; `kind` is `filter`, run by a tap and with a count badge, or `hold`, run by holding it for three seconds while a ring fills, a shorter press only shows its label; `icon` is `filter`, the default, `layers`, `sort` or `power`) or `- item: { id, label }` (an entry under the overflow icon). Ids are unique in the screen. Code: `screen.action(id).onClick { }` and `.count = n` (the badge; zero hides it) and `.alert = true` (a red icon), `screen.menuItem(id).onClick { }`. Icons and the badge take the bar's text color from the look (or the picked bar color), so a screen cannot set one.

## Cards

A list row that is not a settings screen is a card file: `assets/cards/<name>.card.yaml`. The first is the task card on the main list
(`task.card.yaml`). A card file says WHICH parts the card has and in what order, as a screen file does; the size, colour and spacing of
every kind of part is `TaskCardBuilder`'s (`designsystem/output/task-card-builder.kt`), from `dimens.xml` and `colors.xml`. Like a screen
file, a card never says how something looks (a `size`, `margin`, `color` or `padding` is refused). `CardSpecTest` checks the file, and
that its names agree with the view holder and `ids.xml`.

The file: `card` (name), `id` (the card's own view name) and `parts`. A part is `{ type, id, role, start, fill, ... }`:
- `id`: the name the code finds the view by. Each is declared in the module's `ids.xml` and mapped in `task-card-host.kt`.
- `start`: `shown` (default), `gone` or `invisible`; the adapter shows a hidden part when the task needs it.
- `fill: true`: the part takes the room left in its row.

The kinds of part:
- `running`: the bar on the card's left edge that marks the running task.
- `content`: the column that holds the rows.
- `row`: parts side by side. Its `role` says which row it is: `head`, `status`, `stats`, `actions` or `buttons`.
- `stack`: parts one above the other (`role`: `names` or `figures`).
- `text`: a line of text. `role`: `rank`, `title`, `category`, `priority`, `pill-dl`, `pill-rt`, `pill-link`, `quota`, `slice`, `remaining`, `metric`, `clock`, `alert` (the red face's one-line second line), `notes` (the wake's, up to two lines), and for the full-screen alerts `kicker`, `headline`, `counter`, `caption`, `lead`. A text may carry a `label` for fixed words.
- `bar`: a progress bar (`role`: `task` or `quota`).
- `notice`: the segmented bar for a notification; the adapter fills it.
- `action`: an icon button. Needs `icon` (sleep, wake, revert, reset, toggle, run, complete, delete), `tone` (blue, violet, orange, green,
  primary, error) and `label` (what a screen reader says), and sits in the `actions` row.
- `spacer`: the flexible gap in a row.
- `button`: a text button (the timer card's Next, Start/Pause and INT). Needs `label` (its first text) and `role` (`outlined`, `filled`, `tonal` or
  `light`, the alarm's white Stop button, and `big-light` / `big-outlined`, the full-screen alerts' big buttons, which stand alone in the column), and sits in the `buttons` row. The card writes its text and tint afterwards.
- `strip`: the 7-segment status strip of the timer card; the card fills it (`phase-strip.kt`).

To add a part to the card: a line in the file, its name in `ids.xml` and `task-card-host.kt`, a field in `TaskViewHolder`, and the
adapter binding. A new kind of text needs a role in the builder's table; a new icon needs a drawable in the host.
The card density settings (padding, gaps, corner) still apply on top of it, per bind, in `card-scale.kt`.
The look decides how the card is drawn and, for one look, how it is arranged (`TaskCardBuilder.restyle`): Bootstrap puts the head row in
a tinted strip and the action row in a footer, both edge to edge, their sides kept in line with the body by `TaskCardStyler.alignEdges`.
Every other look keeps the rows where the card file puts them. The state colors of a row (running, deadline, quota, group) are painted
per bind by `TaskCardStyler.paint`.

The second card file is the running-timer face of the card above the task list (`capabilities/timer-card/src/main/assets/cards/timer.card.yaml`),
drawn by `TimerFaceBuilder` and mapped in `timer-card-host.kt`. Material 2 keeps the dark card with white text; every other look draws the face on
its own surface in its own text colors, with the strip as thick as the look's task bars (round looks round the strip's two outer ends only),
and Bootstrap puts the head in a tinted strip and the buttons in a footer, both edge to edge (`TimerFaceStyler.alignEdges`, called when the
density code sets the face's padding). The expired-timer face is the third card file (`alarm.card.yaml`), drawn by the same builder on the card's red: its text and Stop
button keep the app's colors in every look and only its corner, strip thickness and arrangement come from the look (Bootstrap: a darker
red head strip and a footer). Its invisible strip keeps the card's height equal to the timer face's. The wake (preempt) face is the fourth card file (`wake.card.yaml`: name and up to two lines of what it asks, Dismiss and Preempt/Yield),
drawn the same way on the red. `view_timer_card.xml` is now only the home the three faces are put in. `TimerCardView.refreshLook` builds all three
faces again when the person picks another look.

The two full-screen alerts over the lock screen are card files too, built by `AlertScreenBuilder` (`designsystem/output/alert-screen-builder.kt`) in a centred
red column: the expired-timer alarm (`alarm-ringer`: `alarm-screen.card.yaml`, `alarm-screen-host.kt`) and the wake alert (`task-wake`:
`wake-screen.card.yaml`, `wake-screen-host.kt`). They share their sizes and colours (`dimens.xml`, `colors.xml`); the screen is red in every
look and the look gives the big buttons their corner. The activities write the text and bind the buttons by id.

The main screen itself follows the look's page and bar (`MainChrome`, `designsystem/output/main-chrome.kt`): the page behind the cards, the toolbar, the tab strip,
the stats bar and the toolbar icons take the look's `page`, `bar` and `onBar` colors (every look but Material 2, which has none and gets the app's own colors back),
set every time the screen comes to the front and again after the menu is inflated.

A small form dialog is built in code too: `NumberGridBuilder` (`designsystem/output/number-grid-builder.kt`) draws a title with an info icon, a two-way switch and rows of number boxes, the way the look draws number fields, buttons and surfaces. The host gives it ids and labels and keeps all behaviour (the wake prompt, `WakePromptDialog`, is the first user); `NumberGridBuilder.paint(dialog)` gives a themed look its dialog surface and corner.

A plain list screen (the bus log) takes the look through `ScreenChrome` (`designsystem/output/screen-chrome.kt`): `ScreenChrome.apply(root, toolbar)` colors the page, toolbar and its icons, and `ScreenChrome.colors(context)` gives the rows their surface, text and divider colors. A toolbar filter is a `BadgeActionView` (a menu item's action view, `setCount(n)`), and its topic list is `OptionSheet.showManySearchable`: a multi-select bottom sheet with a search field under the handle (the same size as the Close button), drawn in the look, not draggable and closed only by Close.

A long single-choice list is a `ListSheet` (`designsystem/output/list-sheet.kt`): a bottom sheet with a title row (and a back arrow while the host says so), a search the same size as Close, rows (`SheetItem.Header`, `Row`, `Divider`) and Close, drawn in the look. The host decides which rows a query leaves and what a tap does; the sheet cannot be dragged and a tap outside does nothing. The group picker (`PickerDialog`) is its first user.

A panel's list is `screen.panel(id).rows(items, emptyText)`: `PanelRow(title, subtitle, onDelete, onClick, onLongClick)` rows drawn in the look (a close button at the end when `onDelete` is given; the whole row takes a tap or a hold when `onClick` or `onLongClick` is given; the line under the title may run to several lines), with the empty text shown while there are none. A button's text can change with `screen.button(id).label = "…"` (for a count). A `pick` has an error line like a `text` (`screen.pick(id).error = "…"`). The links and fork pages are screen files with the same frame as the task edit page: tabs (Create and a list tab), cards, and a bar with Cancel and the main action.

The main screen's own pieces are design-system builders too: `SpeedDial.fill(stack, items, onTap)` (the add button's rows, with `SpeedDial.styleMain(fab)` for the button), `StatusActionView(context, icon, description)` (a toolbar button with a status dot: its `icon` and `dot`), and `TabMenu.adapter(context, labels, dots)` (the rows of a tab's pop-up). The icons are the app's own drawables, passed in; only the colors, corners and shadows follow the look.

## Themes

Settings > Platform > Display > Theme picks one of four themes: Material, Bootstrap, Argon, Carbon (Material also has three versions, below). A theme is not only
colors and corners. It decides how each component is ARRANGED: where a label sits (inside the outline, beside the field or above it), whether a number has a suffix, a stepper or an icon, whether time is three fields, a suffix group,
steppers or labelled fields, how a switch is drawn (Material, form switch, switch with On/Off text, ON/OFF pill),
and whether the card has a header strip, a hairline under the title or a flat tile.

A screen file never names a theme; every screen follows the saved one. The table of arrangements and the palettes are in
`designsystem/entities/card-theme-entity.kt` (`CardThemes.spec`, `CardPalettes.of`, covered by `CardThemeTest`); the views that draw
them are `output/themed-inputs.kt` (fields and switches) and `output/themed-chrome.kt` (the card). Rules:
- Material draws exactly what the app drew before; its on/off control stays in the card's last row. The other four put it at the end of the title row.
- A card whose on/off control is off is closed: its `number` or `duration` (written with `of`) is hidden, the title and the line stay.
- Every card view calls `ThemedChrome.shape` for its corner, border, shadow and surface. Screens that are not drawn from a screen file
  keep the Material look until they are converted.
- **Material has three versions** (`MaterialVersion`): Material 1 (2014: shadowed 2 dp cards, accent-labelled underlined fields, a raised
  switch, flat and raised buttons, a thin slider, a grey page and a colored bar), Material 2 (the default, exactly what the app drew
  before 7.3.0) and Material 3 (tonal cards, filled fields, a 52 dp switch with a check mark, pill buttons, a thick slider, a tinted
  page). A layers icon in row 3 of the Theme card, beside the hamburger, opens the "Material version" sheet; it shows only while
  Material is selected, and row 2 reads "Material · version 2". The version is saved as `material_version` next to `card_theme`.
  `CardThemes.spec(theme, version)` and `CardPalettes.of(theme, night, version)` take it; other themes ignore it.
  Not restyled in any version: the drop-down boxes, the day chips and the tab strip colors.
- **The statistics screen is a screen file** (`stats.screen.yaml`, three tabs). Cards are `panel`s and the four figures are `stat`s, so the
  theme draws them like any settings screen: Material 3, Bootstrap and Argon give each its own card,
  Carbon joined square tiles. The tab classes (`StatsOverviewTab`, `StatsChartsTab`, `StatsCalendarTab`) only load numbers and fill the panels;
  rows come from `StatRows` and chart, bar and calendar colors from `StatRows.colors(context)` (`ChartPalettes`), never fixed hex values.
  The page, bar and bar text colors of every look except Material 2 come from `CardPalettes`, on all screen files.
- To add a theme: one `CardTheme` value, one `CardThemes` spec, one palette (light and dark). Add a new arrangement only when no
  existing one fits, as one enum value and one branch in `ThemedInputs`.

## Sizes: no numbers in code

Every size, margin, padding and text size is a name in `dimens.xml`. The scale is `app_spacing_*` (0/2/4/8/12/16/24dp) and
`app_card_gap` (10dp, the gap between cards); a size that is a thing of its own (a hairline, a calendar cell, a chart height, a text
size) has its own `app_*` dimen. Code reads them with `Look.px(R.dimen.x)` and `Look.size(textView, R.dimen.x)`, and a chart library's
text size with `StatRows.chartText(context, ChartText.AXIS)`. A screen file never holds a size: it says what (`chart: tall`) and the
design system maps the word to a dimen. Architecture rule 11 fails on `dp(12)`, `12 * dp`, `12f * density` and `textSize = 12f` in
any Kotlin file (and `setTextSize(COMPLEX_UNIT_SP, 12f)`); the files that had them before the rule are listed with their count in
`scripts/literal-size-baseline.txt`, and a file may not go above its count. Clean a file, then lower its number. The design system and
the statistics screen have none. The per-look numbers in the theme table (`CardThemeSpec`) are the theme's definition and stay as data.

## Sheets from code: FormSheet

`FormSheet.show(context, onDismiss) { … }` (design-system/output/form-sheet.kt) opens a bottom sheet in the same look as `OptionSheet`
(drag handle, a scrolling body, a Close button that stays put) whose rows are described in code: `title`, `note`, `label`, `line(label, value)`,
`hairline`, `switch(label, checked, enabled) { }`, `radios(options, selected, disabled) { }`, `chips(options, selected) { option, on -> }`,
`slider(label, min, max, value, enabled) { }`, `field(label, value, hint, numeric, multiline, check, preview) { text -> }` and `button(label) { }`.
`switch`, `radios` and `chips` redraw the sheet after reporting the change, so the block runs again and must read current values.
A `field` never redraws while typing: it runs `check` (a problem, shown red) or `preview` (a quiet line) as you type and reports every edit,
good or not, so the caller keeps what was typed and decides at Save. The handle returned by `show` has `refresh()` and `dismiss()`.

## Rules the build enforces

- `ScreensTest` reads every `*.screen.yaml` in the repository: unknown components or fields, missing required fields,
  duplicate ids, a `showIf` that names no toggle, `tabs` together with `body`, a file name that differs from `screen:`.
  A field that describes looks (`color`, `width`, `padding`, `style`, …) is refused with a reason.
- `check_architecture.sh` rule 10: no ScreenActivity subclass touches views; the number of hand-written layout files
  outside the design system can only go down (`scripts/layout-ceiling.txt`).
- `CatalogDocsTest` fails if a catalog component is missing from this page.

## Changing the design, or adding to it

- **Change how something looks everywhere**: edit its function in `screens/screen-builder.kt` (or the card view or tokens
  it uses). No screen file or activity changes.
- **Add a component**: one entry in `screens/screen-catalog.kt`, one function in `screen-builder.kt`, a handle in
  `screen-handles.kt` if code binds to it, a section above. Screens can use it at once.
- **Convert an existing screen**: write its `.screen.yaml`, make its activity extend `ScreenActivity`, delete its layout
  and lower `scripts/layout-ceiling.txt`.

## Variants of a screen

Some screens come in more than one layout, each its own screen file, chosen in code. The task editor has two (Settings > Platform >
Display > Theme > Variant): **Isolated** (`task-edit-isolated.screen.yaml`, the default) shows every setting inline in its own card, as
before 7.0; **Merged** (`task-edit.screen.yaml`) shows a few summary cards whose icons open sheets. Both are plain screen files, so every
theme applies to both, and both fill the same draft and run the same checks and Save. A new variant is one more screen file and one more
binder; the theme code is not touched. `EditVariant` and `CardThemePrefs.variant()` are in the design system.
