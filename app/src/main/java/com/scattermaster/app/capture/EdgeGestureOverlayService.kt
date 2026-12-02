package com.scattermaster.app.capture

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.scattermaster.app.ScatterMasterApp

/**
 * Corner-pull gesture overlays were discontinued in v1.5.0 in favor of the resizable,
 * snoozable Floating Capture Bubble and Android system Digital Assistant integration.
 * Retained only as a safe no-op service stub so older triggers stop immediately.
 */
class EdgeGestureOverlayService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        (application as? ScatterMasterApp)?.settingsStore?.update {
            it.copy(
                cornerOverlayEnabled = false,
                leftCornerTriggerEnabled = false,
                rightCornerTriggerEnabled = false,
            )
        }
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.scattermaster.app.action.STOP_EDGE_OVERLAY"
        const val ACTION_STOP = "com.scattermaster.app.action.STOP_EDGE_OVERLAY"

        fun start(context: Context) {
            stop(context)
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, EdgeGestureOverlayService::class.java)) }
        }
    }
}
