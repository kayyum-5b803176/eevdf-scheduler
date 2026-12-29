package com.eevdf.capabilities.shutdown

/**
 * The way out when the app cannot be started from its own page (7.89.0): commands for a computer that look at or remove the file of
 * [ShutdownSwitch]. They go in as the app itself (`run-as`), which Android allows for a debug build only. [user] is the Android user.
 */
class ShutdownCommands(packageName: String, user: Int) {
    private val asApp = "adb shell run-as $packageName" + if (user == 0) "" else " --user $user"

    val start: String = "$asApp rm ${ShutdownSwitch.FOLDER}/${ShutdownSwitch.NAME}"
    val check: String = "$asApp ls ${ShutdownSwitch.FOLDER}"
}
