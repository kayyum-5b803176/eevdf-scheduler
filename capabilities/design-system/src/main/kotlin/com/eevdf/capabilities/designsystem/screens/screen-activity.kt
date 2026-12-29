package com.eevdf.capabilities.designsystem.screens

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import com.eevdf.capabilities.designsystem.output.Look
import com.eevdf.capabilities.designsystem.output.ThemedChrome

/**
 * The base of every screen that is defined by a screen file. A subclass names its file and, if it has behaviour, binds
 * it; it does not build any view:
 *
 * ```
 * class RulesSettingsActivity : ScreenActivity() {
 *     override val screenName = "rules"                       // assets/screens/rules.screen.yaml
 *     override fun onScreen(screen: ScreenHandle) {
 *         screen.toggle("dl-wake").bind({ prefs.dlWake }, { prefs.dlWake = it })
 *     }
 * }
 * ```
 *
 * A screen file that breaks the catalog stops the screen with every problem listed, and the unit test over all screen
 * files fails first, so this is seen at build time, not by a user.
 */
abstract class ScreenActivity : AppCompatActivity() {

    /** The file name without `.screen.yaml`; the file is in `src/main/assets/screens/` of the activity's module. */
    protected abstract val screenName: String

    /** Route names usable as `to:` in nav rows, mapped to activity class names. A class name needs no entry. */
    protected open val routes: Map<String, String> = emptyMap()

    /** The screen of the file with what other capabilities plugged in ([ScreenDef.plus]). Called before anything is built. */
    protected open fun plugged(def: ScreenDef): ScreenDef = def

    /** Bind data and actions to the items that have an `id`. Called once, after the screen is built. */
    protected open fun onScreen(screen: ScreenHandle) {}

    private var built: BuiltScreen? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = assets.open("screens/$screenName.screen.yaml").bufferedReader().use { it.readText() }
        val def = try {
            plugged(Screens.parse(text))
        } catch (e: ScreenException) {
            throw IllegalStateException("screen file '$screenName.screen.yaml' is not valid:\n${e.message}", e)
        }
        val built = ScreenBuilder(this, def, routes, javaClass.name.substringBeforeLast('.')).build()
        this.built = built
        setContentView(built.root)
        setSupportActionBar(built.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ThemedChrome.tintNavigation(built.toolbar, Look(this))
        onScreen(built.handle)
        built.handle.refreshVisibility()
    }

    /** The screen file's `toolbar`, when it has one, is the action bar's menu. */
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val screen = built ?: return super.onCreateOptionsMenu(menu)
        val toolbarMenu = screen.handle.toolbarMenu ?: return super.onCreateOptionsMenu(menu)
        toolbarMenu.fill(menu, screen.toolbar)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        if (built?.handle?.toolbarMenu?.select(item.itemId) == true) return true
        return super.onOptionsItemSelected(item)
    }
}
