package com.eevdf.capabilities.filemanager

import com.eevdf.kernel.network.CoreRouter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.DimenRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eevdf.capabilities.designsystem.R as DesignSystemR
import com.eevdf.capabilities.navigationroutes.FileManagerRoute
import com.eevdf.kernel.eventbus.EventBus
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CountDownLatch
import javax.inject.Inject

/**
 * The in-app file manager, one screen for every action (design A: no tabs). The action that opened it decides the
 * title, which folder it starts in (each action remembers its own), and what the bottom bar offers:
 *
 *  - save a file    — a name field and "Save here" (export)
 *  - pick a file    — tap a file to choose it (import)
 *  - pick a folder  — "Use this folder" (the sync folder)
 *  - browse         — nothing: a plain file manager (safety copies, free browsing)
 *
 * Whatever the action, every ordinary file operation is available: open, copy, move, rename (one or many), delete
 * (to an in-app trash), new folder or file, zip and unzip, properties and checksum, share, search, sort, bookmarks.
 * The system file dialogs are never used. What the user chose goes back as the activity result.
 */
@AndroidEntryPoint
class FileManagerActivity : AppCompatActivity(), FileJobs.Listener {

    @Inject lateinit var bus: EventBus
    @Inject lateinit var net: CoreRouter

    // ── The request ───────────────────────────────────────────────────────────
    private var action = FileManagerRoute.ACTION_FILES
    private var mode = FileManagerRoute.MODE_BROWSE
    private var baseTitle = "Files"
    private var extensions: Set<String> = emptySet()
    private var showAllFiles = false

    private lateinit var prefs: FileManagerPrefs
    private lateinit var roots: List<StorageRoot>
    private lateinit var current: File

    // ── State ─────────────────────────────────────────────────────────────────
    private var items: List<File> = emptyList()
    private var unreadable = false
    private var searchResults: List<File>? = null
    private val selected = LinkedHashSet<String>()
    private var clipboard: List<File> = emptyList()
    private var clipboardMove = false
    private var listToken = 0
    private var undo: (() -> Unit)? = null
    private var jobKind = ""
    private var gateShown = false
    @Volatile private var lastProgressUi = 0L

    // ── Views ─────────────────────────────────────────────────────────────────
    private lateinit var rootView: LinearLayout
    private lateinit var toolbar: Toolbar
    private lateinit var crumbScroll: HorizontalScrollView
    private lateinit var crumbRow: LinearLayout
    private lateinit var listView: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var gateView: LinearLayout
    private lateinit var jobBar: LinearLayout
    private lateinit var jobText: TextView
    private lateinit var jobProgress: ProgressBar
    private lateinit var pasteBar: LinearLayout
    private lateinit var pasteText: TextView
    private lateinit var selectionBar: LinearLayout
    private var modeBar: LinearLayout? = null
    private var nameEdit: EditText? = null
    private var folderText: TextView? = null
    private var searchItem: MenuItem? = null
    private lateinit var adapter: FileAdapter

    // ═════════════════════════════════════════════════════════════════════════
    // Lifecycle
    // ═════════════════════════════════════════════════════════════════════════

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        action = intent.getStringExtra(FileManagerRoute.EXTRA_ACTION) ?: FileManagerRoute.ACTION_FILES
        mode = intent.getStringExtra(FileManagerRoute.EXTRA_MODE) ?: FileManagerRoute.MODE_BROWSE
        baseTitle = intent.getStringExtra(FileManagerRoute.EXTRA_TITLE) ?: Actions.title(action)
        extensions = (intent.getStringExtra(FileManagerRoute.EXTRA_EXTENSIONS) ?: "")
            .split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

        prefs = FileManagerPrefs(this)
        roots = StorageRoots.list(this)
        current = Actions.startDir(this, action, intent.getStringExtra(FileManagerRoute.EXTRA_START_PATH), prefs)

        buildUi()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { onBack() }
        })
        navigateTo(current, remember = false)
        purgeTrash()
    }

    override fun onStart() {
        super.onStart()
        FileJobs.attach(this)
        updateBottom()
    }

    override fun onStop() {
        FileJobs.detach(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the system's "All files access" screen: the gate may have just opened.
        if (gateShown != needsAccessGate()) { reload(); render() }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Building the screen
    // ═════════════════════════════════════════════════════════════════════════

    private fun color(res: Int): Int = ContextCompat.getColor(this, res)
    private fun px(@DimenRes id: Int): Int = FileDialogs.px(this, id)

    private fun buildUi() {
        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(DesignSystemR.color.screenBackground))
        }

        toolbar = Toolbar(ContextThemeWrapper(this, androidx.appcompat.R.style.ThemeOverlay_AppCompat_Dark_ActionBar)).apply {
            setBackgroundColor(color(DesignSystemR.color.app_text_label))
            popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
            title = baseTitle
        }
        rootView.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(DesignSystemR.dimen.app_actionbar_height)))
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        crumbRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(DesignSystemR.dimen.app_spacing_lg), px(DesignSystemR.dimen.app_spacing_md), px(DesignSystemR.dimen.app_spacing_lg), px(DesignSystemR.dimen.app_spacing_md))
        }
        crumbScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(color(DesignSystemR.color.app_white))
            addView(crumbRow)
        }
        rootView.addView(crumbScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        rootView.addView(divider())

        adapter = FileAdapter(onClick = { onItemClick(it) }, onLongClick = { startSelecting(it) }, onUp = { goUp() })
        listView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@FileManagerActivity)
            adapter = this@FileManagerActivity.adapter
            clipToPadding = false
        }
        emptyView = TextView(this).apply {
            gravity = Gravity.CENTER
            FileDialogs.size(this, DesignSystemR.dimen.app_text_size_lg)
            setTextColor(color(DesignSystemR.color.app_text_hint))
            visibility = View.GONE
        }
        gateView = buildGate()
        val content = android.widget.FrameLayout(this)
        content.addView(listView, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(emptyView, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(gateView, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        rootView.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(DesignSystemR.color.app_white))
        }
        bottom.addView(divider())
        jobBar = buildJobBar()
        pasteBar = buildPasteBar()
        selectionBar = buildSelectionBar()
        modeBar = buildModeBar()
        bottom.addView(jobBar)
        bottom.addView(pasteBar)
        bottom.addView(selectionBar)
        modeBar?.let { bottom.addView(it) }
        rootView.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        setContentView(rootView)
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(color(DesignSystemR.color.divider))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(DesignSystemR.dimen.app_fm_divider))
    }

    private fun textButton(label: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    private fun filledButton(label: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    private fun weighted(v: View): LinearLayout.LayoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    private fun buildGate(): LinearLayout {
        val message = TextView(this).apply {
            text = "To browse and change files this app needs \"All files access\". It is a one-time switch in Android's settings."
            FileDialogs.size(this, DesignSystemR.dimen.app_fm_text_body)
            gravity = Gravity.CENTER
            setTextColor(color(DesignSystemR.color.app_text_body))
        }
        val button = filledButton("Allow access") { requestAllFilesAccess() }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(px(DesignSystemR.dimen.app_spacing_cl), px(DesignSystemR.dimen.app_spacing_cl), px(DesignSystemR.dimen.app_spacing_cl), px(DesignSystemR.dimen.app_spacing_cl))
            setBackgroundColor(color(DesignSystemR.color.screenBackground))
            visibility = View.GONE
            addView(message)
            addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(DesignSystemR.dimen.app_spacing_xl) })
        }
    }

    private fun buildJobBar(): LinearLayout {
        jobText = TextView(this).apply {
            FileDialogs.size(this, DesignSystemR.dimen.app_fm_text_job)
            setTextColor(color(DesignSystemR.color.app_text_body))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        jobProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; isIndeterminate = true }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(jobProgress, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(textButton("Cancel") { FileJobs.cancel() })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(DesignSystemR.dimen.app_spacing_xl), px(DesignSystemR.dimen.app_spacing_md), px(DesignSystemR.dimen.app_spacing_md), 0)
            visibility = View.GONE
            addView(jobText)
            addView(row)
        }
    }

    private fun buildPasteBar(): LinearLayout {
        pasteText = TextView(this).apply {
            FileDialogs.size(this, DesignSystemR.dimen.app_text_size_md)
            setTextColor(color(DesignSystemR.color.app_text_title))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(DesignSystemR.dimen.app_spacing_xl), px(DesignSystemR.dimen.app_spacing_sm), px(DesignSystemR.dimen.app_spacing_md), px(DesignSystemR.dimen.app_spacing_sm))
            visibility = View.GONE
            addView(pasteText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(textButton("Cancel") { clipboard = emptyList(); updateBottom() })
            addView(filledButton("Paste here") { paste() })
        }
    }

    private fun buildSelectionBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(DesignSystemR.dimen.app_spacing_sm), px(DesignSystemR.dimen.app_spacing_cs), px(DesignSystemR.dimen.app_spacing_sm), px(DesignSystemR.dimen.app_spacing_cs))
            visibility = View.GONE
        }
        fun add(label: String, onClick: (View) -> Unit) {
            val b = textButton(label) { }
            b.setOnClickListener { onClick(b) }
            FileDialogs.size(b, DesignSystemR.dimen.app_text_size_sm)
            bar.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        add("Copy") { setClipboard(selectedFiles(), move = false) }
        add("Move") { setClipboard(selectedFiles(), move = true) }
        add("Rename") { renameSelected() }
        add("Delete") { delete(selectedFiles()) }
        add("More ▾") { showMore(it) }
        return bar
    }

    /** The bar of the action: save / pick folder / pick file / nothing. */
    private fun buildModeBar(): LinearLayout? {
        val cancel = textButton("Cancel") { cancelAndFinish() }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(DesignSystemR.dimen.app_spacing_lg), px(DesignSystemR.dimen.app_fm_chip_pad), px(DesignSystemR.dimen.app_spacing_lg), px(DesignSystemR.dimen.app_fm_chip_pad))
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        when (mode) {
            FileManagerRoute.MODE_SAVE_FILE -> {
                nameEdit = EditText(this).apply {
                    setText(intent.getStringExtra(FileManagerRoute.EXTRA_SUGGESTED_NAME) ?: "")
                    hint = "File name"
                    setSingleLine()
                }
                bar.addView(nameEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                buttons.addView(cancel)
                buttons.addView(filledButton("Save here") { saveHere() })
            }
            FileManagerRoute.MODE_PICK_FOLDER -> {
                folderText = TextView(this).apply {
                    FileDialogs.size(this, DesignSystemR.dimen.app_text_size_sm)
                    setTextColor(color(DesignSystemR.color.app_text_hint))
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                }
                bar.addView(folderText)
                buttons.addView(cancel)
                buttons.addView(filledButton("Use this folder") { useThisFolder() })
            }
            FileManagerRoute.MODE_PICK_FILE -> {
                bar.addView(TextView(this).apply {
                    text = "Tap a file to choose it"
                    FileDialogs.size(this, DesignSystemR.dimen.app_text_size_sm)
                    setTextColor(color(DesignSystemR.color.app_text_hint))
                })
                buttons.addView(cancel)
            }
            else -> return null
        }
        bar.addView(buttons)
        return bar
    }

    // ═════════════════════════════════════════════════════════════════════════
    // The menu
    // ═════════════════════════════════════════════════════════════════════════

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        searchItem = menu.add(GROUP_BROWSE, ID_SEARCH, 0, "Search").apply {
            setIcon(android.R.drawable.ic_menu_search)
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW)
            val sv = SearchView(supportActionBar?.themedContext ?: this@FileManagerActivity)
            sv.queryHint = "Search in this folder"
            sv.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String): Boolean { runSearch(query); sv.clearFocus(); return true }
                override fun onQueryTextChange(newText: String): Boolean = false
            })
            actionView = sv
            setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
                override fun onMenuItemActionExpand(item: MenuItem): Boolean = true
                override fun onMenuItemActionCollapse(item: MenuItem): Boolean { clearSearch(); return true }
            })
        }
        menu.add(GROUP_BROWSE, ID_NEW_FOLDER, 10, "New folder")
        menu.add(GROUP_BROWSE, ID_NEW_FILE, 11, "New file")
        menu.add(GROUP_BROWSE, ID_SORT, 12, "Sort by…")
        menu.add(GROUP_BROWSE, ID_HIDDEN, 13, "Show hidden files").isCheckable = true
        menu.add(GROUP_BROWSE, ID_ALL_FILES, 14, "Show all file types").isCheckable = true
        menu.add(GROUP_BROWSE, ID_STORAGE, 15, "Storage…")
        menu.add(GROUP_BROWSE, ID_BOOKMARKS, 16, "Bookmarks…")
        menu.add(GROUP_BROWSE, ID_BOOKMARK_THIS, 17, "Bookmark this folder")
        menu.add(GROUP_BROWSE, ID_RECENTS, 18, "Recent folders…")
        menu.add(GROUP_BROWSE, ID_TRASH, 19, "Trash…")
        menu.add(GROUP_BROWSE, ID_PROPERTIES, 20, "Folder properties")
        menu.add(GROUP_BROWSE, ID_REFRESH, 21, "Refresh")
        menu.add(GROUP_SELECT, ID_SELECT_ALL, 30, "Select all")
        menu.add(GROUP_SELECT, ID_INVERT, 31, "Invert selection")
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val selecting = selected.isNotEmpty()
        menu.setGroupVisible(GROUP_BROWSE, !selecting)
        menu.setGroupVisible(GROUP_SELECT, selecting)
        menu.findItem(ID_HIDDEN)?.isChecked = prefs.showHidden
        menu.findItem(ID_ALL_FILES)?.apply { isVisible = !selecting && extensions.isNotEmpty(); isChecked = showAllFiles }
        menu.findItem(ID_BOOKMARK_THIS)?.title =
            if (prefs.isBookmarked(current.absolutePath)) "Remove bookmark" else "Bookmark this folder"
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> onBack()
            ID_NEW_FOLDER -> createNew(folder = true)
            ID_NEW_FILE -> createNew(folder = false)
            ID_SORT -> showSortDialog()
            ID_HIDDEN -> { prefs.showHidden = !prefs.showHidden; reload(); invalidateOptionsMenu() }
            ID_ALL_FILES -> { showAllFiles = !showAllFiles; reload(); invalidateOptionsMenu() }
            ID_STORAGE -> showStorageDialog()
            ID_BOOKMARKS -> showBookmarks()
            ID_BOOKMARK_THIS -> {
                val added = prefs.toggleBookmark(current.absolutePath)
                toast(if (added) "Folder bookmarked" else "Bookmark removed")
            }
            ID_RECENTS -> showRecents()
            ID_TRASH -> showTrash()
            ID_PROPERTIES -> showProperties(listOf(current))
            ID_REFRESH -> reload()
            ID_SELECT_ALL -> { items.forEach { selected += it.absolutePath }; render() }
            ID_INVERT -> {
                items.forEach { if (!selected.remove(it.absolutePath)) selected += it.absolutePath }
                render()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Navigation and listing
    // ═════════════════════════════════════════════════════════════════════════

    private fun needsAccessGate(): Boolean =
        !Environment.isExternalStorageManager() && !FileOps.isInside(current, StorageRoots.appDataDir(this))

    private fun requestAllFilesAccess() {
        val uri = Uri.parse("package:$packageName")
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, uri))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    private fun navigateTo(dir: File, remember: Boolean = true) {
        if (!dir.isDirectory) { toast("That folder is not available"); return }
        current = dir
        selected.clear()
        searchItem?.collapseActionView()
        searchResults = null
        if (remember) {
            prefs.setLastPath(action, dir.absolutePath)
            prefs.pushRecent(dir.absolutePath)
        }
        reload()
        invalidateOptionsMenu()
    }

    private fun canGoUp(): Boolean {
        val root = StorageRoots.rootOf(current, roots) ?: return current.parentFile != null
        return current.absolutePath != root.dir.absolutePath && current.parentFile != null
    }

    private fun goUp() { current.parentFile?.let { navigateTo(it) } }

    private fun reload() {
        val token = ++listToken
        val dir = current
        val sorting = prefs.sorting
        val hidden = prefs.showHidden
        val filter = if (showAllFiles || extensions.isEmpty()) null else extensions
        gateShown = needsAccessGate()
        if (gateShown) {
            items = emptyList()
            render()
            return
        }
        lifecycleScope.launch {
            val listed = withContext(Dispatchers.IO) { Listing.list(dir, hidden, sorting, filter) }
            if (token != listToken) return@launch
            unreadable = listed == null
            items = listed ?: emptyList()
            val present = items.map { it.absolutePath }.toSet()
            selected.retainAll(present)
            render()
        }
    }

    private fun render() {
        val shown = searchResults ?: items
        val selecting = selected.isNotEmpty()
        adapter.submit(
            shown, selected.toSet(), selecting,
            hasUpRow = searchResults == null && !gateShown && canGoUp(),
            relativeTo = if (searchResults != null) current else null,
        )
        gateView.visibility = if (gateShown) View.VISIBLE else View.GONE
        listView.visibility = if (gateShown) View.GONE else View.VISIBLE
        val empty = !gateShown && shown.isEmpty()
        emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        emptyView.text = when {
            unreadable -> "This folder can't be read"
            searchResults != null -> "Nothing found"
            else -> "This folder is empty"
        }
        toolbar.title = if (selecting) "${selected.size} selected" else baseTitle
        invalidateOptionsMenu()
        renderCrumbs()
        updateBottom()
    }

    private fun renderCrumbs() {
        crumbRow.removeAllViews()
        val root = StorageRoots.rootOf(current, roots)
        val base = root?.dir ?: File("/")
        addCrumb(root?.label ?: "/") { showStorageDialog() }
        var path = base
        for (segment in Fmt.below(base, current)) {
            crumbRow.addView(TextView(this).apply {
                text = "›"
                setTextColor(color(DesignSystemR.color.app_text_hint))
                setPadding(px(DesignSystemR.dimen.app_spacing_sm), 0, px(DesignSystemR.dimen.app_spacing_sm), 0)
            })
            path = File(path, segment)
            val target = path
            addCrumb(segment) { navigateTo(target) }
        }
        crumbScroll.post { crumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun addCrumb(label: String, onClick: () -> Unit) {
        crumbRow.addView(TextView(this).apply {
            text = label
            FileDialogs.size(this, DesignSystemR.dimen.app_text_size_md)
            setTextColor(color(DesignSystemR.color.app_text_label))
            setPadding(px(DesignSystemR.dimen.app_fm_chip_pad), px(DesignSystemR.dimen.app_fm_chip_pad), px(DesignSystemR.dimen.app_fm_chip_pad), px(DesignSystemR.dimen.app_fm_chip_pad))
            setOnClickListener { onClick() }
        })
    }

    private fun updateBottom() {
        val selecting = selected.isNotEmpty()
        jobBar.visibility = if (FileJobs.isRunning) View.VISIBLE else View.GONE
        if (FileJobs.isRunning && jobText.text.isNullOrEmpty()) {
            jobText.text = "${FileJobs.runningTitle ?: "Working"}…"
            jobProgress.isIndeterminate = true
        }
        pasteBar.visibility = if (clipboard.isNotEmpty() && !selecting) View.VISIBLE else View.GONE
        pasteText.text = "${clipboard.size} item${if (clipboard.size == 1) "" else "s"} to ${if (clipboardMove) "move" else "copy"}"
        selectionBar.visibility = if (selecting) View.VISIBLE else View.GONE
        modeBar?.visibility = if (selecting) View.GONE else View.VISIBLE
        folderText?.text = current.absolutePath
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Search
    // ═════════════════════════════════════════════════════════════════════════

    private fun runSearch(query: String) {
        val token = ++listToken
        val dir = current
        val hidden = prefs.showHidden
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) { Listing.search(dir, query, hidden, cancelled = { token != listToken }) }
            if (token != listToken) return@launch
            searchResults = found
            selected.clear()
            render()
        }
    }

    private fun clearSearch() {
        if (searchResults == null) return
        searchResults = null
        listToken++
        reload()
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Tapping, selecting, going back
    // ═════════════════════════════════════════════════════════════════════════

    private fun onItemClick(file: File) {
        if (selected.isNotEmpty()) { toggle(file); return }
        if (file.isDirectory) { navigateTo(file); return }
        when (mode) {
            FileManagerRoute.MODE_PICK_FILE -> deliver(file.absolutePath)
            FileManagerRoute.MODE_SAVE_FILE -> nameEdit?.let { it.setText(file.name); it.setSelection(file.name.length) }   // like a save dialog: reuse that name
            else -> showFileMenu(file)
        }
    }

    private fun startSelecting(file: File) {
        if (selected.add(file.absolutePath)) render()
    }

    private fun toggle(file: File) {
        if (!selected.remove(file.absolutePath)) selected += file.absolutePath
        render()
    }

    private fun selectedFiles(): List<File> =
        selected.map { File(it) }.filter { it.exists() || FileOps.isLink(it) }

    private fun onBack() {
        when {
            searchResults != null -> searchItem?.collapseActionView()
            selected.isNotEmpty() -> { selected.clear(); render() }
            else -> cancelAndFinish()
        }
    }

    private fun cancelAndFinish() {
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun deliver(path: String) {
        setResult(RESULT_OK, Intent().putExtra(FileManagerRoute.EXTRA_RESULT_PATH, path))
        finish()
    }

    // ═════════════════════════════════════════════════════════════════════════
    // What the action returns
    // ═════════════════════════════════════════════════════════════════════════

    private fun saveHere() {
        val name = nameEdit?.text?.toString()?.trim().orEmpty()
        if (name.isEmpty()) { toast("Enter a file name"); return }
        if (name.contains('/')) { toast("A name cannot contain /"); return }
        if (AppDataGuard.isProtected(this, current) || !current.canWrite()) { toast("This folder is read-only"); return }
        val target = File(current, name)
        when {
            target.isDirectory -> toast("A folder is already called \"$name\"")
            target.exists() -> AlertDialog.Builder(this)
                .setTitle("Replace \"$name\"?")
                .setMessage("A file with that name is already in this folder.")
                .setPositiveButton("Replace") { _, _ -> deliver(target.absolutePath) }
                .setNegativeButton("Cancel", null)
                .show()
            else -> deliver(target.absolutePath)
        }
    }

    private fun useThisFolder() {
        if (!current.canWrite()) { toast("This folder is read-only"); return }
        deliver(current.absolutePath)
    }

    // ═════════════════════════════════════════════════════════════════════════
    // The menu of one file
    // ═════════════════════════════════════════════════════════════════════════

    private fun showFileMenu(file: File) {
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        fun add(label: String, run: () -> Unit) { labels += label; actions += run }
        val ext = Fmt.extension(file)
        if (ext in Fmt.TEXT) add("View") { viewText(file) }
        if (ext in Fmt.IMAGE) add("View") { viewImage(file) }
        if (ext in Fmt.ARCHIVE) {
            add("Extract to a folder") { extract(file, intoFolder = true) }
            add("Extract here") { extract(file, intoFolder = false) }
            add("View contents") { viewZip(file) }
        }
        add("Open with…") { openWith(file) }
        add("Share") { share(listOf(file)) }
        add("Copy") { setClipboard(listOf(file), move = false) }
        add("Move") { setClipboard(listOf(file), move = true) }
        add("Rename") { rename(file) }
        add("Compress") { compress(listOf(file)) }
        add("Delete") { delete(listOf(file)) }
        add("Properties") { showProperties(listOf(file)) }
        FileDialogs.choose(this, file.name, labels) { actions[it]() }
    }

    private fun showMore(anchor: View) {
        val files = selectedFiles()
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, "Compress")
        popup.menu.add(0, 2, 1, "Share")
        popup.menu.add(0, 3, 2, "Properties")
        popup.menu.add(0, 4, 3, "Select all")
        popup.menu.add(0, 5, 4, "Invert selection")
        if (files.size == 1 && Fmt.extension(files[0]) in Fmt.ARCHIVE) {
            popup.menu.add(0, 6, 5, "Extract to a folder")
            popup.menu.add(0, 7, 6, "Extract here")
        }
        popup.setOnMenuItemClickListener { m ->
            when (m.itemId) {
                1 -> compress(files)
                2 -> share(files)
                3 -> showProperties(files)
                4 -> { items.forEach { selected += it.absolutePath }; render() }
                5 -> { items.forEach { if (!selected.remove(it.absolutePath)) selected += it.absolutePath }; render() }
                6 -> extract(files[0], intoFolder = true)
                7 -> extract(files[0], intoFolder = false)
            }
            true
        }
        popup.show()
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Operations
    // ═════════════════════════════════════════════════════════════════════════

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun snack(message: String, undoAction: (() -> Unit)? = null) {
        undo = undoAction
        val bar = Snackbar.make(rootView, message, Snackbar.LENGTH_LONG)
        if (undoAction != null) bar.setAction("Undo") { undo?.invoke(); undo = null }
        bar.show()
    }

    /** False (with a message) when any of [files] is in the app's protected data. */
    private fun mayChange(files: List<File>): Boolean {
        if (files.any { AppDataGuard.isProtected(this, it) }) {
            toast("The app's own data can't be changed here")
            return false
        }
        return true
    }

    private fun setClipboard(files: List<File>, move: Boolean) {
        if (files.isEmpty()) return
        if (move && !mayChange(files)) return
        clipboard = files
        clipboardMove = move
        selected.clear()
        render()
        toast(if (move) "Open the destination folder, then Paste here" else "Open the destination folder, then Paste here")
    }

    private fun paste() {
        val files = clipboard
        val move = clipboardMove
        val dest = current
        if (AppDataGuard.isProtected(this, dest)) { toast("The app's own data can't be changed here"); return }
        if (!startJob(if (move) "Moving" else "Copying", if (move) "paste-move" else "paste-copy") { ctl, sink, res ->
                if (move) FileOps.move(files, dest, res, ctl, sink) else FileOps.copy(files, dest, res, ctl, sink)
            }) return
    }

    private fun startJob(title: String, kind: String, work: (JobControl, ProgressSink, ConflictResolver) -> OpResult): Boolean {
        jobKind = kind
        val started = FileJobs.start(title, net, work)
        if (!started) { toast("Another file job is still running"); return false }
        jobText.text = "$title…"
        jobProgress.isIndeterminate = true
        updateBottom()
        return true
    }

    private fun renameSelected() {
        val files = selectedFiles()
        if (files.size == 1) rename(files[0]) else if (files.size > 1) batchRename(files)
    }

    private fun rename(file: File) {
        if (!mayChange(listOf(file))) return
        val dir = file.parentFile ?: return
        FileDialogs.prompt(
            this, "Rename", file.name, "Name", "Rename", selectStem = true,
            validate = { FileOps.checkName(it, dir, except = file) },
        ) { newName ->
            lifecycleScope.launch {
                val renamed = withContext(Dispatchers.IO) { FileOps.rename(file, newName) }
                if (renamed == null) {
                    toast("Could not rename")
                } else {
                    selected.clear()
                    reload()
                    snack("Renamed to ${renamed.name}") {
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { FileOps.rename(renamed, file.name) }
                            reload()
                        }
                    }
                }
            }
        }
    }

    private fun batchRename(files: List<File>) {
        if (!mayChange(files)) return
        FileDialogs.prompt(
            this, "Rename ${files.size} items", "", "Base name", "Rename", selectStem = false,
            validate = { if (it.isEmpty()) "Enter a name" else if (it.contains('/')) "A name cannot contain /" else null },
        ) { base ->
            lifecycleScope.launch {
                val done = withContext(Dispatchers.IO) {
                    val out = ArrayList<Pair<File, File>>()
                    files.forEachIndexed { index, f ->
                        val dir = f.parentFile ?: return@forEachIndexed
                        val dot = f.name.lastIndexOf('.')
                        val ext = if (f.isFile && dot > 0) f.name.substring(dot) else ""
                        val name = "$base ${index + 1}$ext"
                        if (FileOps.checkName(name, dir, except = f) == null) {
                            FileOps.rename(f, name)?.let { out += f to it }
                        }
                    }
                    out
                }
                selected.clear()
                reload()
                if (done.size < files.size) toast("${files.size - done.size} could not be renamed")
                if (done.isNotEmpty()) snack("Renamed ${done.size} items") {
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) { done.forEach { (old, renamed) -> FileOps.rename(renamed, old.name) } }
                        reload()
                    }
                }
            }
        }
    }

    private fun createNew(folder: Boolean) {
        if (AppDataGuard.isProtected(this, current)) { toast("The app's own data can't be changed here"); return }
        val dir = current
        FileDialogs.prompt(
            this, if (folder) "New folder" else "New file", "", "Name", "Create", selectStem = false,
            validate = { FileOps.checkName(it, dir) },
        ) { name ->
            lifecycleScope.launch {
                val created = withContext(Dispatchers.IO) { if (folder) FileOps.createFolder(dir, name) else FileOps.createFile(dir, name) }
                if (created == null) toast("Could not create it") else reload()
            }
        }
    }

    // ── Delete and trash ──────────────────────────────────────────────────────

    /** The trash folder [file] would go to, or null when it cannot be trashed (app data, or already in a trash). */
    private fun trashDirFor(file: File): File? {
        if (file.absolutePath.contains("/${Trash.DIR_NAME}/")) return null
        val root = StorageRoots.rootOf(file, roots) ?: return null
        return if (root.isAppData) null else Trash.dirFor(root.dir)
    }

    private fun delete(files: List<File>) {
        if (files.isEmpty() || !mayChange(files)) return
        val count = if (files.size == 1) "\"${files[0].name}\"" else "${files.size} items"
        if (files.all { trashDirFor(it) != null }) {
            AlertDialog.Builder(this)
                .setTitle("Delete $count?")
                .setMessage("It goes to the trash and stays there for ${Trash.KEEP_DAYS} days.")
                .setPositiveButton("Move to trash") { _, _ -> trashFiles(files) }
                .setNeutralButton("Delete permanently") { _, _ -> deleteForever(files) }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            AlertDialog.Builder(this)
                .setTitle("Delete $count permanently?")
                .setMessage("This cannot be undone.")
                .setPositiveButton("Delete") { _, _ -> deleteForever(files) }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun trashFiles(files: List<File>) {
        lifecycleScope.launch {
            val trashed = withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                files.mapNotNull { f -> trashDirFor(f)?.let { Trash.trash(f, it, now) } }
            }
            selected.clear()
            reload()
            if (trashed.size < files.size) toast("${files.size - trashed.size} could not be moved to the trash")
            if (trashed.isNotEmpty()) snack("${trashed.size} moved to the trash") {
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        trashed.mapNotNull { it.parentFile }.distinct().forEach { dir ->
                            Trash.list(dir).filter { item -> trashed.any { it.absolutePath == item.file.absolutePath } }
                                .forEach { Trash.restore(it) }
                        }
                    }
                    reload()
                }
            }
        }
    }

    private fun deleteForever(files: List<File>) {
        startJob("Deleting", "delete") { ctl, sink, _ -> FileOps.delete(files, ctl, sink) }
    }

    private fun purgeTrash() {
        if (needsAccessGate()) return
        lifecycleScope.launch(Dispatchers.IO) {
            val limit = Trash.KEEP_DAYS * 24L * 60L * 60L * 1000L
            roots.filter { !it.isAppData }.forEach { Trash.purge(Trash.dirFor(it.dir), limit, System.currentTimeMillis()) }
        }
    }

    private fun showTrash() {
        val root = StorageRoots.rootOf(current, roots)
        if (root == null || root.isAppData) { toast("There is no trash for this location"); return }
        val trashDir = Trash.dirFor(root.dir)
        lifecycleScope.launch {
            val listed = withContext(Dispatchers.IO) { Trash.list(trashDir) }
            if (listed.isEmpty()) { toast("The trash is empty"); return@launch }
            val labels = listed.map { "${it.name}\n${Fmt.dateTime(it.deletedAt)} · from ${it.origin.substringBeforeLast('/', "?")}" }.toTypedArray()
            val checked = BooleanArray(listed.size)
            AlertDialog.Builder(this@FileManagerActivity)
                .setTitle("Trash (${root.label})")
                .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
                .setPositiveButton("Restore") { _, _ -> trashAction(listed.filterIndexed { i, _ -> checked[i] }, restore = true) }
                .setNegativeButton("Delete") { _, _ -> trashAction(listed.filterIndexed { i, _ -> checked[i] }, restore = false) }
                .setNeutralButton("Empty trash") { _, _ ->
                    AlertDialog.Builder(this@FileManagerActivity)
                        .setTitle("Empty the trash?")
                        .setMessage("Everything in it is deleted for good.")
                        .setPositiveButton("Empty") { _, _ -> trashAction(listed, restore = false) }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
                .show()
        }
    }

    private fun trashAction(chosen: List<TrashItem>, restore: Boolean) {
        if (chosen.isEmpty()) { toast("Nothing was selected"); return }
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                chosen.count { if (restore) Trash.restore(it) != null else Trash.deleteForever(it) }
            }
            reload()
            toast(if (restore) "$ok restored" else "$ok deleted")
        }
    }

    // ── Zip ───────────────────────────────────────────────────────────────────

    private fun compress(files: List<File>) {
        if (files.isEmpty()) return
        if (AppDataGuard.isProtected(this, current)) { toast("The app's own data can't be changed here"); return }
        val dir = current
        val suggestion = FileOps.uniqueName(dir, if (files.size == 1) "${files[0].nameWithoutExtension}.zip" else "archive.zip").name
        FileDialogs.prompt(
            this, "Compress to zip", suggestion, "Zip name", "Compress", selectStem = true,
            validate = { FileOps.checkName(if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip", dir) },
        ) { entered ->
            val name = if (entered.endsWith(".zip", ignoreCase = true)) entered else "$entered.zip"
            selected.clear()
            startJob("Compressing", "zip") { ctl, sink, _ -> FileOps.zip(files, File(dir, name), ctl, sink) }
        }
    }

    private fun extract(zip: File, intoFolder: Boolean) {
        val parent = zip.parentFile ?: return
        val dest = if (intoFolder) FileOps.uniqueName(parent, zip.nameWithoutExtension) else parent
        if (AppDataGuard.isProtected(this, dest)) { toast("The app's own data can't be changed here"); return }
        selected.clear()
        startJob("Extracting", "unzip") { ctl, sink, res -> FileOps.unzip(zip, dest, res, ctl, sink) }
    }

    private fun viewZip(zip: File) {
        lifecycleScope.launch {
            val entries = withContext(Dispatchers.IO) { runCatching { FileOps.listZip(zip) }.getOrNull() }
            if (entries == null) { toast("This is not a readable zip"); return@launch }
            val body = entries.joinToString("\n") { (if (it.directory) "📁 " else "📄 ") + it.name + if (!it.directory && it.size >= 0) "   ${Fmt.size(it.size)}" else "" }
            FileDialogs.text(this@FileManagerActivity, "${zip.name} — ${entries.size} entries", body.ifEmpty { "(empty)" })
        }
    }

    // ── Viewing, opening, sharing ─────────────────────────────────────────────

    private fun viewText(file: File) {
        lifecycleScope.launch {
            val body = withContext(Dispatchers.IO) { FileDialogs.readText(file) }
            FileDialogs.text(this@FileManagerActivity, file.name, body.ifEmpty { "(empty)" })
        }
    }

    private fun viewImage(file: File) {
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { FileDialogs.readImage(file) }
            if (bitmap == null) toast("This is not a readable image") else FileDialogs.image(this@FileManagerActivity, file.name, bitmap)
        }
    }

    private fun uriFor(file: File): Uri = FileProvider.getUriForFile(this, "$packageName.filemanager.files", file)

    private fun mimeOf(file: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(Fmt.extension(file)) ?: "*/*"

    private fun openWith(file: File) {
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(file), mimeOf(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(view, "Open ${file.name}"))
        } catch (_: ActivityNotFoundException) {
            toast("No app can open this file")
        }
    }

    private fun share(files: List<File>) {
        val plain = files.filter { it.isFile }
        if (plain.isEmpty()) { toast("Folders can't be shared — compress them first"); return }
        val send = if (plain.size == 1) {
            Intent(Intent.ACTION_SEND).setType(mimeOf(plain[0])).putExtra(Intent.EXTRA_STREAM, uriFor(plain[0]))
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(plain.map { uriFor(it) }))
        }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(send, "Share"))
        } catch (_: ActivityNotFoundException) {
            toast("No app can receive this")
        }
    }

    // ── Properties ────────────────────────────────────────────────────────────

    private fun showProperties(files: List<File>) {
        if (files.isEmpty()) return
        val body = TextView(this).apply {
            FileDialogs.size(this, DesignSystemR.dimen.app_text_size_md)
            setTextIsSelectable(true)
            setTextColor(color(DesignSystemR.color.app_text_title))
            setPadding(px(DesignSystemR.dimen.app_fm_dialog_pad), px(DesignSystemR.dimen.app_spacing_lg), px(DesignSystemR.dimen.app_fm_dialog_pad), px(DesignSystemR.dimen.app_spacing_sm))
        }
        val single = files.singleOrNull()
        fun head(sizeText: String): String = if (single != null) {
            buildString {
                appendLine("Name: ${single.name}")
                appendLine("Location: ${single.parent}")
                appendLine("Type: ${if (single.isDirectory) "Folder" else Fmt.extension(single).ifEmpty { "File" }}")
                appendLine("Size: $sizeText")
                appendLine("Modified: ${Fmt.dateTime(single.lastModified())}")
                append("Access: ${if (single.canRead()) "read" else "no read"}, ${if (single.canWrite()) "write" else "no write"}")
            }
        } else {
            "${files.size} items\nSize: $sizeText"
        }
        body.text = head("calculating…")
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (single != null) single.name else "Properties")
            .setView(body)
            .setPositiveButton("Close", null)
            .apply { if (single != null && single.isFile) setNeutralButton("SHA-256", null) }
            .show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            body.append("\nSHA-256: calculating…")
            lifecycleScope.launch {
                val sum = withContext(Dispatchers.IO) { FileOps.sha256(single!!) }
                body.text = head(body.text.lines().firstOrNull { it.startsWith("Size:") }?.removePrefix("Size: ") ?: "") +
                    "\nSHA-256: ${sum ?: "could not be read"}"
            }
        }
        lifecycleScope.launch {
            val (bytes, count) = withContext(Dispatchers.IO) {
                files.sumOf { FileOps.sizeOf(it) } to files.sumOf { if (it.isDirectory) FileOps.countItems(it) else 0 }
            }
            val sizeText = Fmt.size(bytes) + if (count > 0) " · $count items inside" else ""
            body.text = head(sizeText)
        }
    }

    // ── Dialogs: sort, storage, bookmarks, recents ────────────────────────────

    private fun showSortDialog() {
        val now = prefs.sorting
        val labels = SortKey.values().map { it.label + if (it == now.key) (if (now.ascending) "  ▲" else "  ▼") else "" }
        FileDialogs.choose(this, "Sort by", labels) { which ->
            val key = SortKey.values()[which]
            prefs.sorting = if (key == now.key) Sorting(key, !now.ascending)
            else Sorting(key, ascending = key == SortKey.NAME || key == SortKey.TYPE)
            reload()
        }
    }

    private fun showStorageDialog() {
        val labels = roots.map { r ->
            if (r.isAppData) "${r.label}  (browse; only safety copies can be changed)"
            else "${r.label}  —  ${Fmt.size(r.dir.usableSpace)} free of ${Fmt.size(r.dir.totalSpace)}"
        }
        FileDialogs.choose(this, "Storage", labels) { navigateTo(roots[it].dir) }
    }

    private fun showBookmarks() {
        val marks = prefs.bookmarks().filter { File(it).isDirectory }
        if (marks.isEmpty()) { toast("No bookmarks yet — use Bookmark this folder"); return }
        AlertDialog.Builder(this)
            .setTitle("Bookmarks")
            .setItems(marks.map { it.removePrefix(Environment.getExternalStorageDirectory().absolutePath + "/") }.toTypedArray()) { _, which ->
                navigateTo(File(marks[which]))
            }
            .setNeutralButton("Remove…") { _, _ -> removeBookmarks(marks) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun removeBookmarks(marks: List<String>) {
        val checked = BooleanArray(marks.size)
        AlertDialog.Builder(this)
            .setTitle("Remove bookmarks")
            .setMultiChoiceItems(marks.toTypedArray(), checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Remove") { _, _ -> marks.filterIndexed { i, _ -> checked[i] }.forEach { prefs.removeBookmark(it) } }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showRecents() {
        val recents = prefs.recents().filter { File(it).isDirectory }
        if (recents.isEmpty()) { toast("No recent folders yet"); return }
        FileDialogs.choose(this, "Recent folders", recents) { navigateTo(File(recents[it])) }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // FileJobs.Listener — called on the worker thread
    // ═════════════════════════════════════════════════════════════════════════

    override fun onProgress(title: String, done: Long, total: Long, current: String) {
        val now = SystemClock.uptimeMillis()
        if (now - lastProgressUi < 120L && done < total) return
        lastProgressUi = now
        runOnUiThread {
            val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
            jobBar.visibility = View.VISIBLE
            jobProgress.isIndeterminate = total <= 0
            jobProgress.progress = percent
            jobText.text = if (total > 0) "$title… $percent% · $current" else "$title… $current"
        }
    }

    override fun onFinished(title: String, result: OpResult) {
        runOnUiThread {
            jobText.text = ""
            val kind = jobKind
            if (kind.startsWith("paste")) clipboard = emptyList()
            selected.clear()
            reload()
            when {
                result.cancelled -> snack("$title cancelled")
                result.failed.isNotEmpty() -> FileDialogs.message(
                    this, "$title: ${result.failed.size} problem${if (result.failed.size == 1) "" else "s"}",
                    result.failed.take(12).joinToString("\n") + if (result.failed.size > 12) "\n…" else "",
                )
                kind == "paste-move" && result.placed.isNotEmpty() -> snack("Moved ${result.placed.size} item${if (result.placed.size == 1) "" else "s"}") {
                    val placed = result.placed
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            for ((from, now) in placed) from.parentFile?.let { back -> FileOps.move(listOf(now), back) }
                        }
                        reload()
                    }
                }
                else -> snack(finishedMessage(kind, result))
            }
        }
    }

    private fun finishedMessage(kind: String, result: OpResult): String {
        val skipped = if (result.skipped > 0) " · ${result.skipped} skipped" else ""
        return when (kind) {
            "paste-copy" -> "Copied ${result.placed.size}$skipped"
            "paste-move" -> "Moved ${result.placed.size}$skipped"
            "delete" -> "Deleted"
            "zip" -> "Compressed"
            "unzip" -> "Extracted ${result.placed.size} file${if (result.placed.size == 1) "" else "s"}$skipped"
            else -> "Done"
        }
    }

    /** Called on the worker thread; blocks it until the user answers the dialog on the main thread. */
    override fun askConflict(target: File): Resolution {
        val latch = CountDownLatch(1)
        var answer = Resolution(Choice.KEEP_BOTH)
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                latch.countDown()
            } else {
                FileDialogs.conflict(this, target) { r -> answer = r; latch.countDown() }
            }
        }
        latch.await()
        return answer
    }

    private companion object {
        const val GROUP_BROWSE = 1
        const val GROUP_SELECT = 2
        const val ID_SEARCH = 100
        const val ID_NEW_FOLDER = 101
        const val ID_NEW_FILE = 102
        const val ID_SORT = 103
        const val ID_HIDDEN = 104
        const val ID_ALL_FILES = 105
        const val ID_STORAGE = 106
        const val ID_BOOKMARKS = 107
        const val ID_BOOKMARK_THIS = 108
        const val ID_RECENTS = 109
        const val ID_TRASH = 110
        const val ID_PROPERTIES = 111
        const val ID_REFRESH = 112
        const val ID_SELECT_ALL = 113
        const val ID_INVERT = 114
    }
}
