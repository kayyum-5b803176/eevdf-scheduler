package com.eevdf.capabilities.filemanager

import androidx.core.content.FileProvider
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * The in-app file manager: browsing, every ordinary file operation, and the folder each action (export, import, the
 * sync folder, safety copies) works in. No screen in the app uses the system file dialogs; each opens this one, for its
 * own folder, by Intent (see `FileManagerRoute` in navigation-routes) and gets the chosen path back as the activity result.
 *
 * It uses the bus for one thing only: a copy, move, zip or extract that is large holds a claim on the foreground
 * service while it runs, so it survives the app being sent to the background.
 */
object FileManagerManifest : CapabilityManifest {
    override val capabilityId = "file-manager"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.FOREGROUND_SERVICE_START_REQUESTED,
        Topics.FOREGROUND_SERVICE_STOP_REQUESTED,
    )
    override val subscribes: Set<Topic<*>> = emptySet()

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // foreground-service not attached: a large job still runs, only while the app stays on screen.
    }
}

/** Hands a file to another app ("Open with", "Share"). Declared in this capability's manifest fragment. */
class FileManagerProvider : FileProvider()
