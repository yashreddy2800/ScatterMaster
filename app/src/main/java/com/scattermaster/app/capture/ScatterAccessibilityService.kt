package com.scattermaster.app.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.ImageView
import androidx.core.content.edit
import com.scattermaster.app.R
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.data.model.CaptureSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Accessibility overlay providing a movable floating capture bubble across all apps,
 * the Android home screen, and the lock screen (via `TYPE_ACCESSIBILITY_OVERLAY`, matching
 * DictateKeyboard's lock-screen overlay pattern) without inspecting any screen content.
 */
class ScatterAccessibilityService : AccessibilityService() {

    private var windowManager: WindowManager? = null
    private var bubbleView: ImageView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val app: ScatterMasterApp
        get() = application as ScatterMasterApp

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WindowManager::class.java)
        serviceScope.launch {
            app.settingsStore.settings.collectLatest { settings ->
                if (settings.floatingBubbleEnabled) {
                    ensureBubbleAttached()
                } else {
                    removeBubble()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Deliberately unused: ScatterMaster never reads other apps' UI or text.
    }

    override fun onInterrupt() {
        removeBubble()
    }

    override fun onDestroy() {
        instance = null
        serviceScope.cancel()
        removeBubble()
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureBubbleAttached() {
        val wm = windowManager ?: return
        if (bubbleView != null) return

        val prefs = getSharedPreferences(PREFS_BUBBLE, Context.MODE_PRIVATE)
        val density = resources.displayMetrics.density
        val sizePx = (52 * density).toInt()
        val metrics = resources.displayMetrics
        val defaultX = metrics.widthPixels - sizePx - (12 * density).toInt()
        val defaultY = (metrics.heightPixels * 0.42f).toInt()

        val savedX = prefs.getInt(KEY_X, defaultX)
        val savedY = prefs.getInt(KEY_Y, defaultY)

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX.coerceIn(0, (metrics.widthPixels - sizePx).coerceAtLeast(0))
            y = savedY.coerceIn((48 * density).toInt(), (metrics.heightPixels - sizePx - 64 * density).toInt().coerceAtLeast(100))
        }

        val iconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_quick_capture_tile)
            setColorFilter(Color.parseColor("#F5F6FA"))
            val pad = (13 * density).toInt()
            setPadding(pad, pad, pad, pad)
            contentDescription = "ScatterMaster quick capture bubble"
            elevation = 8 * density
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#2B4C7E"))
                setStroke((1.5f * density).toInt(), Color.parseColor("#B8D0F0"))
            }
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startParamX = 0
        var startParamY = 0
        var dragging = false

        iconView.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startParamX = params.x
                    startParamY = params.y
                    dragging = false
                    v.alpha = 0.85f
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val w = resources.displayMetrics.widthPixels
                        val h = resources.displayMetrics.heightPixels
                        params.x = (startParamX + dx).coerceIn(0, (w - sizePx).coerceAtLeast(0))
                        params.y = (startParamY + dy).coerceIn((32 * density).toInt(), (h - sizePx - 48 * density).toInt().coerceAtLeast(60))
                        runCatching { wm.updateViewLayout(v, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.alpha = 1f
                    if (dragging) {
                        // Snap horizontally to nearest screen edge for unobtrusive placement
                        val w = resources.displayMetrics.widthPixels
                        val margin = (10 * density).toInt()
                        params.x = if (params.x + sizePx / 2 < w / 2) margin else (w - sizePx - margin)
                        runCatching { wm.updateViewLayout(v, params) }
                        prefs.edit {
                            putInt(KEY_X, params.x)
                            putInt(KEY_Y, params.y)
                        }
                    } else {
                        launchFloatingCapture()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.alpha = 1f
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(iconView, params)
            bubbleView = iconView
            layoutParams = params
        }
    }

    private fun launchFloatingCapture() {
        val intent = QuickCaptureActivity.createIntent(
            this,
            source = CaptureSource.FLOATING_BUBBLE,
            startVoiceImmediately = true,
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)
    }

    private fun removeBubble() {
        val wm = windowManager ?: return
        bubbleView?.let { runCatching { wm.removeView(it) } }
        bubbleView = null
        layoutParams = null
    }

    companion object {
        private const val PREFS_BUBBLE = "scatter_bubble_prefs"
        private const val KEY_X = "bubble_x"
        private const val KEY_Y = "bubble_y"

        @Volatile
        var instance: ScatterAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val am = context.getSystemService(AccessibilityManager::class.java) ?: return false
            val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            return enabledServices.any {
                it.resolveInfo?.serviceInfo?.packageName == context.packageName &&
                    it.resolveInfo?.serviceInfo?.name == ScatterAccessibilityService::class.java.name
            }
        }
    }
}
