package ai.finvo.dot.mobile.system

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ai.finvo.dot.mobile.MainActivity
import ai.finvo.dot.mobile.core.DotLocalStorage

class DotQuickCaptureTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        runCatching {
            val storage = DotLocalStorage(applicationContext)
            val standalone = storage.loadStandaloneEndpoint()
            val hasMac = storage.loadConnection() != null
            tile.state = if (standalone.isConfigured || hasMac) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = when {
                    standalone.isConfigured && !hasMac -> "本机参谋就绪"
                    standalone.isConfigured -> "电脑/本机双通道"
                    hasMac -> "电脑已配对"
                    else -> "随手速记"
                }
            }
            tile.updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("dotmobile://quick-capture")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                77,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
