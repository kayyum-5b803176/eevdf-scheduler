package com.eevdf.capabilities.settingsscreens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.text.format.Formatter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.screens.MenuHandle
import com.eevdf.capabilities.designsystem.screens.MenuIcon
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.navigationroutes.FileManagerRoute
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → data → about (`assets/screens/about.screen.yaml`): the installed app as an APK file, to share or to export (7.82.0). Android
 * keeps the file it installed the app from ([ApplicationInfo.sourceDir]); this hands out an exact copy, so it is signed as before.
 */
class AboutActivity : ScreenActivity() {

    override val screenName = "about"

    private lateinit var card: MenuHandle
    private lateinit var icons: List<MenuIcon>

    private val installed: File get() = File(applicationInfo.sourceDir)
    private val version: String get() = packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    private val line: String get() = "$version · ${Formatter.formatShortFileSize(this, installed.length())}"
    /** With the full package name, so a debug app (`….debug`) and a release app are told apart. */
    private val fileName: String get() = "$packageName-v$version.apk"

    // The app's own file manager, as for a backup; it remembers the folder used for the app apart from the backup's.
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val path = result.takeIf { it.resultCode == RESULT_OK }?.data?.getStringExtra(FileManagerRoute.EXTRA_RESULT_PATH)
        if (path != null) export(File(path))
    }

    override fun onScreen(screen: ScreenHandle) {
        card = screen.menu("application")
        card.metric = line
        icons = listOf(
            card.icon(SkeletonIcon.SHARE) { ifItInstalls { share() } },
            card.icon(SkeletonIcon.EXPORT) { ifItInstalls { chooseFolder() } },
        )
    }

    private fun chooseFolder() = exportLauncher.launch(
        FileManagerRoute.intent(
            this, FileManagerRoute.ACTION_APP, FileManagerRoute.MODE_SAVE_FILE, title = "Export application",
            suggestedName = fileName, extensions = listOf("apk"),
        )
    )

    private fun export(target: File) = work("exporting…", "exported", "Export failed") { copy(target) }

    private fun share() = work("preparing…", null, "Share failed") {
        val folder = File(cacheDir, "app-copy")
        val apk = File(folder, fileName)
        withContext(Dispatchers.IO) { folder.deleteRecursively() }   // the copy shared last time
        copy(apk)
        val send = Intent(Intent.ACTION_SEND).setType(APK)
            .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(this, "$packageName.about.files", apk))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Share"))
    }

    /** Written under another name first, so a copy that was cut off never looks like a good APK. */
    private suspend fun copy(target: File) = withContext(Dispatchers.IO) {
        val source = installed
        val part = File(target.path + ".part")
        try {
            target.parentFile?.mkdirs()
            source.copyTo(part, overwrite = true)
            if (part.length() != source.length()) throw IOException("Only a part of the file was written")
            if (!part.renameTo(target)) throw IOException("${target.name} could not be saved")
        } finally {
            part.delete()
        }
    }

    /** Runs [task] with both icons dimmed. Afterwards the card's line says [done], or the version again. */
    private fun work(running: String, done: String?, failed: String, task: suspend () -> Unit) {
        icons.forEach { it.enabled = false }
        card.metric = running
        lifecycleScope.launch {
            try {
                task()
                card.metric = if (done == null) line else "$line · $done"
            } catch (e: IOException) {
                card.metric = line
                show(failed, e.message ?: "")
            } catch (e: ActivityNotFoundException) {
                card.metric = line
                show(failed, "No app can receive this")
            } finally {
                icons.forEach { it.enabled = true }
            }
        }
    }

    /**
     * An app that the Run button of Android Studio marked "test only" is refused by every installer except adb, and one installed in
     * several parts is not whole in one file. `gradle.properties` switches the mark off, so only an old installation still has it.
     */
    private fun ifItInstalls(run: () -> Unit) {
        val why = when {
            applicationInfo.flags and ApplicationInfo.FLAG_TEST_ONLY != 0 ->
                "This app was installed as \"test only\" by Android Studio. A copy of it cannot be installed. Build and install the app again, then share it."
            !applicationInfo.splitSourceDirs.isNullOrEmpty() ->
                "This app was installed in several parts. A copy of one part cannot be installed. Use Build > Build APK in Android Studio."
            else -> return run()
        }
        show("Cannot be shared", why)
    }

    private fun show(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }

    private companion object {
        const val APK = "application/vnd.android.package-archive"
    }
}

/** Hands the copy of the app to the app the person picks. Declared in this capability's manifest fragment. */
class AboutFileProvider : FileProvider()
