package com.example.aibutlerbrian.tiles

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.example.aibutlerbrian.macros.MacroRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings tile that triggers Brian's Cinema Mode full-room macro
 * (lighting scene/dimming + IR spotlights + TV wake/streaming app/volume).
 */
class CinemaModeTileService : TileService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = "Cinema Mode"
            subtitle = "Lights & TV"
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            subtitle = "Starting…"
            updateTile()
        }
        serviceScope.launch {
            val result = try {
                MacroRunner.runCinemaMode(applicationContext)
            } catch (e: Exception) {
                Log.w(TAG, "CinemaModeTile failed: ${e.message}", e)
                null
            }
            qsTile?.apply {
                state = if (result?.success == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                subtitle = if (result?.success == true) "Active" else "Check TV/Lights"
                updateTile()
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BrianQsTile"
    }
}
