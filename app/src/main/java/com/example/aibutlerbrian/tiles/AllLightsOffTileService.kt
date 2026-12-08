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
 * Quick Settings tile that immediately turns off all smart bulbs (Tuya + Lepro+)
 * and triggers the Tuya IR Spotlight Off Tap-to-Run scene.
 */
class AllLightsOffTileService : TileService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = "All Lights Off"
            subtitle = "Bulbs & Spots"
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            subtitle = "Turning off…"
            updateTile()
        }
        serviceScope.launch {
            val (ok, summary) = try {
                MacroRunner.runAllLightsOff(applicationContext)
            } catch (e: Exception) {
                Log.w(TAG, "AllLightsOffTile failed: ${e.message}", e)
                false to "Failed"
            }
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                subtitle = if (ok) "All Off" else summary.take(28)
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
