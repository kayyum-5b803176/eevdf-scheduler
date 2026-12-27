package com.eevdf.capabilities.navigationroutes

import android.content.Context
import android.content.Intent

/**
 * How a screen asks the in-app file manager for a file or a folder, and what comes back. No screen uses the
 * system file dialogs: each action (export, import, the sync folder, safety copies, free browsing) opens the file
 * manager for ITS OWN folder, which remembers where that action was last.
 *
 * A caller builds the Intent with [intent], launches it with `StartActivityForResult`, and reads
 * [EXTRA_RESULT_PATH] from the result's data — the absolute path of the file or folder the user chose.
 *
 * The extras are plain strings so no caller needs a class from the file-manager capability.
 */
public object FileManagerRoute {

    // Which action is asking — each has its own tab-less screen, title, remembered folder and start folder.
    public const val ACTION_EXPORT: String = "export"
    public const val ACTION_IMPORT: String = "import"
    public const val ACTION_SYNC: String   = "sync"
    public const val ACTION_SAFETY: String = "safety"
    public const val ACTION_FILES: String  = "files"
    public const val ACTION_APP: String    = "app"       // the app itself as an APK file (7.82.0)

    // What the caller wants back.
    public const val MODE_SAVE_FILE: String   = "save-file"     // a path to write a new file to (the screen has a name field)
    public const val MODE_PICK_FILE: String   = "pick-file"     // an existing file
    public const val MODE_PICK_FOLDER: String = "pick-folder"   // a folder
    public const val MODE_BROWSE: String      = "browse"        // nothing: just a file manager

    public const val EXTRA_ACTION: String         = "eevdf.filemanager.action"
    public const val EXTRA_MODE: String           = "eevdf.filemanager.mode"
    public const val EXTRA_TITLE: String          = "eevdf.filemanager.title"
    public const val EXTRA_START_PATH: String     = "eevdf.filemanager.start-path"
    public const val EXTRA_SUGGESTED_NAME: String = "eevdf.filemanager.suggested-name"
    public const val EXTRA_EXTENSIONS: String     = "eevdf.filemanager.extensions"   // comma-separated, without dots: "zip,db"

    /** In the result's data: the absolute path the user chose. */
    public const val EXTRA_RESULT_PATH: String = "eevdf.filemanager.result-path"

    /**
     * An explicit Intent for the file manager.
     *
     * [startPath] — where to open when it is given and exists (the sync folder, for instance); otherwise the folder this
     * action was last in, otherwise the action's own default. [extensions] limits the files shown to those ending in
     * one of them (the screen has a switch to show everything).
     */
    public fun intent(
        context: Context,
        action: String,
        mode: String,
        title: String,
        startPath: String? = null,
        suggestedName: String? = null,
        extensions: List<String> = emptyList(),
    ): Intent = AppRoutes.fileManager(context)
        .putExtra(EXTRA_ACTION, action)
        .putExtra(EXTRA_MODE, mode)
        .putExtra(EXTRA_TITLE, title)
        .putExtra(EXTRA_START_PATH, startPath)
        .putExtra(EXTRA_SUGGESTED_NAME, suggestedName)
        .putExtra(EXTRA_EXTENSIONS, extensions.joinToString(","))
}
