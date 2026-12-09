package com.eevdf.capabilities.settingsscreens

import android.os.Bundle
import android.view.MenuItem
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.eevdf.capabilities.designsystem.entities.DropdownCardEntity
import com.eevdf.capabilities.designsystem.renderers.renderDropdownCard
import com.eevdf.capabilities.settingsstorage.state.HoistLevel
import com.eevdf.capabilities.settingsstorage.state.HoistPrefs

/**
 * Settings → core → system config.
 *
 *   • hoist level — how far a deadline / realtime hoist climbs on the Schedule tab.
 *       sibling: the task only moves to the top of its own group (a group keeps the place its OWN class earns).
 *       root   : every ancestor of an active DL/RT task is hoisted at its own level too, up to the top (default).
 *
 * One design-system DropdownCard (title + dropdown, no optional pieces). Only the preference lives here
 * ([HoistPrefs]); `task-list-screen` reads it and re-orders the Schedule tab when it changes.
 */
class SystemConfigActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_system_config)

        setSupportActionBar(findViewById<Toolbar>(R.id.systemConfigToolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "system config"

        findViewById<LinearLayout>(R.id.systemConfigContent).addView(
            renderDropdownCard(this, DropdownCardEntity(
                title = "hoist level",
                options = HoistLevel.values().map { it.label },
                selectedOption = HoistPrefs.getLevel(this).label,
                onOptionSelected = { label -> HoistPrefs.setLevel(this, HoistLevel.fromLabel(label)) },
            ))
        )
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
