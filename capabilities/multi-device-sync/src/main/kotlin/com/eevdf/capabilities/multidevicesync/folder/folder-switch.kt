package com.eevdf.capabilities.multidevicesync

import android.content.Context
import android.net.Uri
import com.eevdf.kernel.network.CoreRouter
import java.io.File

/**
 * The switch of the `folder/` folder (7.79.3): the ONLY file of this folder that the rest of the sync may use. The work itself arrives as
 * local packets (see [FolderEndpoints]); a local packet never leaves the capability. What stays a plain function here is a quick look
 * that a packet every few seconds would only crowd the bus log with, and [exchange], whose Bluetooth streams do not fit in a packet.
 *
 * It holds the open folder, so it is made once per coordinator and is not an `object`.
 */
internal class FolderSwitch(
    private val context: Context,
    net: CoreRouter,
    private val uri: () -> Uri?,
    /** The sync folder is the one inside the app (7.86.0). */
    private val own: () -> Boolean,
    user: Int,
    me: () -> String,
    private val engine: () -> SyncEngine?,
    private val now: () -> Long,
    appVersion: () -> String,
    memberName: () -> String,
) {
    private val desk = FolderEndpoints(net, { path() }, { folderProblem(uri()) }, { card() }, { inside() }, user, me, engine, now, appVersion, memberName)

    init { desk.serve() }

    /** The sync folder's real path, or null when none is chosen or it is not reachable now. */
    fun path(): File? = if (own()) inside() else card()

    /** Not in Android's own backup: a copy on another phone would have the same device id. */
    private fun inside(): File = File(context.noBackupFilesDir, "sync").apply { mkdirs() }

    /** The chosen folder on the card, whether it is used or not. */
    fun card(): File? = uri()?.let { treeUriToFile(context, it) }?.takeIf { it.isDirectory }

    /** Why the folder cannot be used, for the user; null when it can. */
    fun problem(): String? = if (path() == null) folderProblem(uri()) else null

    /** [dir] in the form the choice is stored in; null when it is on no known volume. */
    fun toUri(dir: File): Uri? = pathToTreeUri(context, dir)

    /** The chosen folder as the settings screen shows it. */
    fun label(): String? = if (own()) "Inside the app (ADB)" else uri()?.let { displayPath(it) }

    /** Another folder was chosen: nothing remembered about the old one is used for it. */
    fun forget() = desk.forget()

    fun changed(): Boolean = desk.changed()

    /** Does the folder hold data of another member than [me]? */
    fun hasOthers(me: String): Boolean = desk.folder()?.let { f -> f.segments().keys.any { it != me } || f.snapshots().isNotEmpty() } ?: false

    /** Ask only while holding the sync lock. Throws when the folder cannot be used. */
    fun members(): List<SyncSession.Member> = desk.members()
    fun bytes(): Long = desk.bytes()

    /** Copies files with another device over a live link; null when the folder is not there. */
    fun exchange(name: String, steady: (() -> DeviceExchange.Steady)?, onProgress: (Long) -> Unit): DeviceExchange? =
        desk.folder()?.let { DeviceExchange(it, name, now, steady, onProgress) }

    /** After a round: notes it when the other device proved it has everything of this member. */
    fun confirm(round: DeviceExchange.Result) {
        val files = round.confirmed ?: return
        engine()?.let { Confirmation.note(it, files) }
    }

    companion object {
        /** The folder's name, which is also the switch's name in addresses and in the manifest. */
        const val FOLDER = "folder"
    }
}
