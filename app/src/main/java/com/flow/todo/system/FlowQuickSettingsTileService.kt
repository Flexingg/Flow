package com.flow.todo.system

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.flow.todo.MainActivity
import com.flow.todo.widget.FlowGlassWidgetProvider

/**
 * Android Quick Settings Tile displaying live Flow task status
 * with 1-tap Quick Capture launch.
 */
class FlowQuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = FlowGlassWidgetProvider.ACTION_QUICK_CAPTURE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        if (Build.VERSION.SDK_INT >= 34) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                101,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val prefs = getSharedPreferences(FlowGlassWidgetProvider.WIDGET_CACHE_PREFS, Context.MODE_PRIVATE)
        val completedToday = prefs.getInt(FlowGlassWidgetProvider.KEY_COMPLETED_TODAY, 0)
        val openToday = prefs.getInt(FlowGlassWidgetProvider.KEY_OPEN_TODAY, 0)
        val totalToday = prefs.getInt(FlowGlassWidgetProvider.KEY_TOTAL_TODAY, 0)

        tile.label = when {
            openToday > 0 -> "Flow · $openToday left"
            totalToday > 0 -> "Flow · Clear"
            else -> "Flow"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (totalToday > 0) {
                "$completedToday/$totalToday done · Tap to capture"
            } else {
                "Tap to capture task"
            }
        }
        tile.state = Tile.STATE_ACTIVE
        tile.updateTile()
    }

    companion object {
        fun requestTileUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, FlowQuickSettingsTileService::class.java)
                )
            }
        }
    }
}
