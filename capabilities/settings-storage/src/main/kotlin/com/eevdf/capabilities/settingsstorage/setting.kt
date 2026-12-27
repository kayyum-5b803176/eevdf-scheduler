package com.eevdf.capabilities.settingsstorage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * One setting (7.81.0), one row each: a new setting needs no change of the database, and two settings changed on two devices are two rows,
 * so both changes stay. A table like any other for the sync, which knows nothing about settings.
 *
 * [name] is `file/key` as [com.eevdf.capabilities.settingsstorage.contract.SettingsCatalog] lists it; [reach] says for which devices it is
 * meant (`all`, `type=phone`, `model=…`), so every device keeps all rows and uses the ones that fit it. [value] is a [SettingText], "" when
 * it is not set. [changedAt] is when a person changed it, 0 when that is not known: such a row never beats a real change.
 */
@Entity(tableName = "setting", primaryKeys = ["name", "reach"])
data class Setting(val name: String, val reach: String, val value: String, val changedAt: Long)

@Dao
interface SettingDao {
    @Query("SELECT * FROM setting")
    suspend fun all(): List<Setting>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(rows: List<Setting>)
}
