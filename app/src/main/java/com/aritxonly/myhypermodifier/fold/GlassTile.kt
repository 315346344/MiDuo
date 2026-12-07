package com.aritxonly.myhypermodifier.fold

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.aritxonly.myhypermodifier.ModifierSettingsStore

/** Quick-settings tile: module hooks master switch. */
class GlassTile : TileService() {
    override fun onStartListening() {
        refresh()
    }

    override fun onClick() {
        val enabled = !ModifierSettingsStore.readBoolean(
            this,
            "module_hooks_enabled",
            true,
        )
        ModifierSettingsStore.writeBoolean(this, "module_hooks_enabled", enabled)
        refresh()
    }

    private fun refresh() {
        val enabled = ModifierSettingsStore.readBoolean(this, "module_hooks_enabled", true)
        qsTile?.apply {
            state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}

/** Quick-settings tile: open the main Mi Duo settings activity. */
class GlassSettingsTile : TileService() {
    override fun onClick() {
        val intent = Intent(this, SettingsActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK,
        )
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        startActivityAndCollapse(pending)
    }
}
