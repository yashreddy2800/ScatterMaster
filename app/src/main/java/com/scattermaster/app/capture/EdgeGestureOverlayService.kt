package com.scattermaster.app.capture

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.scattermaster.app.MainActivity
import com.scattermaster.app.R
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.data.model.CaptureSource
import kotlin.math.abs

class EdgeGestureOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var leftHandle: View? = null
    private var rightHandle: View? = null

    private val app: ScatterMasterApp
        get() = application as ScatterMasterApp

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !Settings.canDrawOverlays(this)) {
            app.settingsStore.update { it.copy(cornerOverlayEnabled = false) }
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        attachCornerHandles()
        return START_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachCornerHandles() {
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm
        removeHandles()

        val density = resources.displayMetrics.density
        val stripWidthPx = (20 * density).toInt()
        val stripHeightPx = (84 * density).toInt()
        val thresholdPx = app.settingsStore.settings.value.cornerPullThresholdDp * density
        val settings = app.settingsStore.settings.value

        if (settings.leftCornerTriggerEnabled) {
            leftHandle = createCornerView(isLeft = true, thresholdPx = thresholdPx).also {
                wm.addView(it, createLayoutParams(Gravity.BOTTOM or Gravity.START, stripWidthPx, stripHeightPx))
            }
        }
        if (settings.rightCornerTriggerEnabled) {
            rightHandle = createCornerView(isLeft = false, thresholdPx = thresholdPx).also {
                wm.addView(it, createLayoutParams(Gravity.BOTTOM or Gravity.END, stripWidthPx, stripHeightPx))
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createCornerView(isLeft: Boolean, thresholdPx: Float): View {
        val view = View(this)
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 24f
            setColor(Color.argb(38, 43, 76, 126))
        }
        var downX = 0f
        var downY = 0f
        var triggered = false

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    triggered = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!triggered) {
                        val dx = event.rawX - downX
                        val dy = downY - event.rawY // upward is positive
                        val inwardX = if (isLeft) dx else -dx
                        if (inwardX > thresholdPx * 0.7f && dy > thresholdPx * 0.7f &&
                            abs(inwardX) + dy > thresholdPx * 1.6f
                        ) {
                            triggered = true
                            val source = if (isLeft) CaptureSource.GESTURE_LEFT else CaptureSource.GESTURE_RIGHT
                            val launchIntent = QuickCaptureActivity.createIntent(
                                this,
                                source = source,
                                startVoiceImmediately = true,
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(launchIntent)
                        }
                    }
                    true
                }
                else -> false
            }
        }
        return view
    }

    private fun createLayoutParams(gravity: Int, widthPx: Int, heightPx: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            x = 0
            y = 12
        }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            30,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, ScatterMasterApp.CHANNEL_VOICE_WAKE)
            .setSmallIcon(R.drawable.ic_quick_capture_tile)
            .setContentTitle("Corner-pull notepad active")
            .setContentText("Pull inward from bottom-left or bottom-right to jot a thought")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun removeHandles() {
        val wm = windowManager ?: return
        leftHandle?.let { runCatching { wm.removeView(it) } }
        rightHandle?.let { runCatching { wm.removeView(it) } }
        leftHandle = null
        rightHandle = null
    }

    override fun onDestroy() {
        removeHandles()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.scattermaster.app.action.START_EDGE_OVERLAY"
        const val ACTION_STOP = "com.scattermaster.app.action.STOP_EDGE_OVERLAY"
        private const val NOTIFICATION_ID = 4103

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            context.startForegroundService(
                Intent(context, EdgeGestureOverlayService::class.java).apply { action = ACTION_START },
            )
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, EdgeGestureOverlayService::class.java).apply { action = ACTION_STOP },
            )
        }
    }
}
