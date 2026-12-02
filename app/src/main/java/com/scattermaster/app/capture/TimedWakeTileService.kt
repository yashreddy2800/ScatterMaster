package com.scattermaster.app.capture

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.scattermaster.app.ScatterMasterApp

/**
 * Lock-screen-compatible Quick Settings tile to start or stop a battery-safe Timed
 * "Hey Notepad" voice wake session (30/45/60m) for showering, dishes, or music sessions.
 */
class TimedWakeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? ScatterMasterApp
        val mins = app?.settingsStore?.settings?.value?.timedWakeDurationMinutes ?: 45
        if (VoiceWakeService.isRunning.value) {
            VoiceWakeService.stop(this)
            Toast.makeText(this, "\"Hey Notepad\" paused", Toast.LENGTH_SHORT).show()
        } else {
            VoiceWakeService.startTimedSession(this, mins)
            Toast.makeText(this, "\"Hey Notepad\" armed for $mins min (works on lock screen)", Toast.LENGTH_SHORT).show()
        }
        refreshTile()
    }

    private fun refreshTile() {
        val active = VoiceWakeService.isRunning.value
        val app = application as? ScatterMasterApp
        val mins = app?.settingsStore?.settings?.value?.timedWakeDurationMinutes ?: 45
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (active) "Notepad Armed" else "Hey Notepad · ${mins}m"
            updateTile()
        }
    }
}
