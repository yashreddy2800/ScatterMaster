package com.scattermaster.app.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.core.content.edit
import com.scattermaster.app.R
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.FloatingBubbleStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Accessibility overlay providing a customizable, resizable (36-72dp), multi-style
 * floating capture bubble across apps and lock screen (`TYPE_ACCESSIBILITY_OVERLAY`).
 *
 * Features:
 * - 5 visual skins (`ORB_HALO`, `MINIMAL_RING`, `EDITORIAL_PILL`, `LIQUID_SQUIRCLE`, `STEALTH_DOT`).
 * - Drag onto the bottom circular X target to snooze for 5 minutes.
 * - Optional accelerometer shake-to-wake (active ONLY while snoozed).
 * - Long-press to start/stop a battery-safe Timed "Hey Notepad" Session.
 */
class ScatterAccessibilityService : AccessibilityService(), SensorEventListener {

    private var windowManager: WindowManager? = null
    private var bubbleContainer: FrameLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var dismissTargetView: FrameLayout? = null
    private var dismissTargetParams: WindowManager.LayoutParams? = null
    private var isOverDismissTarget = false

    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var currentSizeDp: Float = 52f
    private var currentStyle: FloatingBubbleStyle = FloatingBubbleStyle.ORB_HALO
    private var shakeWakeEnabled: Boolean = true
    private var bubbleEnabled: Boolean = true
    private var lastWakeVisualMode: VoiceWakeMode = VoiceWakeMode.STOPPED

    @Volatile
    private var snoozedUntilMs: Long = 0L

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private val shakeDetector = BubbleSnooze.ShakeDetector {
        handler.post { unsnoozeBubble(fromShake = true) }
    }

    private val wakeRunnable = Runnable {
        unsnoozeBubble(fromShake = false)
    }

    private val app: ScatterMasterApp
        get() = application as ScatterMasterApp

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WindowManager::class.java)
        sensorManager = getSystemService(SensorManager::class.java)
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        serviceScope.launch {
            app.settingsStore.settings.collectLatest { settings ->
                val prevEnabled = bubbleEnabled
                val sizeChanged = abs(currentSizeDp - settings.floatingBubbleSizeDp) > 0.25f
                val styleChanged = currentStyle != settings.floatingBubbleStyle

                bubbleEnabled = settings.floatingBubbleEnabled
                currentSizeDp = settings.floatingBubbleSizeDp.coerceIn(36f, 72f)
                currentStyle = settings.floatingBubbleStyle
                shakeWakeEnabled = settings.shakePhoneToWakeBubble

                if (!bubbleEnabled) {
                    clearSnoozeState()
                    removeBubble()
                } else {
                    if (!isSnoozed()) {
                        if (!prevEnabled || sizeChanged || styleChanged || bubbleContainer == null) {
                            removeBubble()
                            ensureBubbleAttached()
                        }
                    } else {
                        updateShakeRegistration()
                    }
                }
            }
        }

        serviceScope.launch {
            VoiceWakeStateBus.state.collectLatest { wakeState ->
                val modeChanged = lastWakeVisualMode != wakeState.mode
                lastWakeVisualMode = wakeState.mode
                if (modeChanged && bubbleEnabled && !isSnoozed() && bubbleContainer != null) {
                    removeBubble()
                    ensureBubbleAttached()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Deliberately unused: ScatterMaster never reads other apps' UI or text.
    }

    override fun onInterrupt() {
        clearSnoozeState()
        removeBubble()
    }

    override fun onDestroy() {
        instance = null
        clearSnoozeState()
        serviceScope.cancel()
        removeBubble()
        super.onDestroy()
    }

    private fun isSnoozed(): Boolean = System.currentTimeMillis() < snoozedUntilMs

    fun wakeFromSnoozeNow() {
        unsnoozeBubble(fromShake = false)
    }

    private fun snoozeForFiveMinutes() {
        snoozedUntilMs = System.currentTimeMillis() + BubbleSnooze.DURATION_MS
        removeDismissTarget()
        removeBubble()
        handler.removeCallbacks(wakeRunnable)
        handler.postDelayed(wakeRunnable, BubbleSnooze.DURATION_MS)
        shakeDetector.reset()
        updateShakeRegistration()

        val msg = if (shakeWakeEnabled && accelerometer != null) {
            "Bubble snoozed for 5 min — shake phone to wake"
        } else {
            "Bubble snoozed for 5 min"
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun unsnoozeBubble(fromShake: Boolean) {
        if (!isSnoozed() && bubbleContainer != null) return
        snoozedUntilMs = 0L
        clearSnoozeState()
        if (bubbleEnabled) {
            ensureBubbleAttached()
            bubbleContainer?.let { view ->
                if (fromShake) {
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    Toast.makeText(this, "ScatterMaster bubble woken", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun clearSnoozeState() {
        handler.removeCallbacks(wakeRunnable)
        sensorManager?.unregisterListener(this)
        shakeDetector.reset()
    }

    private fun updateShakeRegistration() {
        val sm = sensorManager ?: return
        val accel = accelerometer ?: return
        sm.unregisterListener(this)
        if (isSnoozed() && bubbleEnabled && shakeWakeEnabled) {
            sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event != null && isSnoozed() && shakeWakeEnabled) {
            shakeDetector.onSensorEvent(event)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureBubbleAttached() {
        val wm = windowManager ?: return
        if (bubbleContainer != null || !bubbleEnabled || isSnoozed()) return

        val prefs = getSharedPreferences(PREFS_BUBBLE, Context.MODE_PRIVATE)
        val density = resources.displayMetrics.density
        val sizePx = (currentSizeDp * density).toInt().coerceIn((36 * density).toInt(), (80 * density).toInt())
        val pillWidthPx = if (currentStyle == FloatingBubbleStyle.EDITORIAL_PILL) (sizePx * 1.48f).toInt() else sizePx
        val metrics = resources.displayMetrics
        val defaultX = metrics.widthPixels - pillWidthPx - (12 * density).toInt()
        val defaultY = (metrics.heightPixels * 0.42f).toInt()

        val savedX = prefs.getInt(KEY_X, defaultX)
        val savedY = prefs.getInt(KEY_Y, defaultY)

        val params = WindowManager.LayoutParams(
            pillWidthPx,
            sizePx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX.coerceIn(0, (metrics.widthPixels - pillWidthPx).coerceAtLeast(0))
            y = savedY.coerceIn((48 * density).toInt(), (metrics.heightPixels - sizePx - 64 * density).toInt().coerceAtLeast(100))
        }

        val container = buildStyledBubbleView(currentStyle, pillWidthPx, sizePx, density)
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong().coerceAtLeast(500L)
        var downRawX = 0f
        var downRawY = 0f
        var startParamX = 0
        var startParamY = 0
        var dragging = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!dragging) {
                longPressed = true
                container.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                toggleTimedWakeSessionFromBubble()
            }
        }

        container.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startParamX = params.x
                    startParamY = params.y
                    dragging = false
                    longPressed = false
                    isOverDismissTarget = false
                    v.alpha = 0.88f
                    handler.postDelayed(longPressRunnable, longPressTimeoutMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        handler.removeCallbacks(longPressRunnable)
                        showDismissTarget()
                    }
                    if (dragging) {
                        val w = resources.displayMetrics.widthPixels
                        val h = resources.displayMetrics.heightPixels
                        params.x = (startParamX + dx).coerceIn(0, (w - pillWidthPx).coerceAtLeast(0))
                        params.y = (startParamY + dy).coerceIn(
                            (28 * density).toInt(),
                            (h - sizePx - 20 * density).toInt().coerceAtLeast(60),
                        )
                        runCatching { wm.updateViewLayout(v, params) }
                        updateDismissHoverState(
                            bubbleCenterX = params.x + pillWidthPx / 2f,
                            bubbleCenterY = params.y + sizePx / 2f,
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressRunnable)
                    v.alpha = 1f
                    if (dragging) {
                        val shouldSnooze = isOverDismissTarget
                        removeDismissTarget()
                        if (shouldSnooze) {
                            v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            snoozeForFiveMinutes()
                        } else {
                            val w = resources.displayMetrics.widthPixels
                            val margin = (10 * density).toInt()
                            params.x = if (params.x + pillWidthPx / 2 < w / 2) margin else (w - pillWidthPx - margin)
                            runCatching { wm.updateViewLayout(v, params) }
                            prefs.edit {
                                putInt(KEY_X, params.x)
                                putInt(KEY_Y, params.y)
                            }
                        }
                    } else if (!longPressed) {
                        launchFloatingCapture()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    v.alpha = 1f
                    removeDismissTarget()
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(container, params)
            bubbleContainer = container
            bubbleParams = params
        }
    }

    private fun buildStyledBubbleView(
        style: FloatingBubbleStyle,
        widthPx: Int,
        heightPx: Int,
        density: Float,
    ): FrameLayout {
        val root = FrameLayout(this).apply {
            contentDescription = "ScatterMaster quick capture bubble (${style.label})"
            clipChildren = false
            clipToPadding = false
        }

        val wakeMode = lastWakeVisualMode
        val (coreBg, coreStroke, haloFill, haloStroke) = when (wakeMode) {
            VoiceWakeMode.LISTENING_FOR_WAKE -> Tuple4(
                Color.parseColor("#0F766E"),
                Color.parseColor("#34D399"),
                Color.argb(72, 16, 185, 129),
                Color.argb(200, 52, 211, 153),
            )
            VoiceWakeMode.CAPTURING_THOUGHT -> Tuple4(
                Color.parseColor("#B91C1C"),
                Color.parseColor("#FCA5A5"),
                Color.argb(84, 239, 68, 68),
                Color.argb(215, 248, 113, 113),
            )
            VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN -> Tuple4(
                Color.parseColor("#92400E"),
                Color.parseColor("#FBBF24"),
                Color.argb(48, 245, 158, 11),
                Color.argb(145, 251, 191, 36),
            )
            else -> Tuple4(
                Color.parseColor("#1E3A8A"),
                Color.parseColor("#BFDBFE"),
                Color.argb(56, 59, 130, 246),
                Color.argb(145, 147, 197, 253),
            )
        }

        when (style) {
            FloatingBubbleStyle.ORB_HALO -> {
                val haloView = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(haloFill)
                        setStroke((1.8f * density).toInt(), haloStroke)
                    }
                }
                val innerInset = (6 * density).toInt().coerceAtMost(heightPx / 5)
                val core = createCoreIconView(
                    bgColor = coreBg,
                    strokeColor = coreStroke,
                    iconTint = Color.parseColor("#F8FAFC"),
                    cornerRadiusPx = heightPx / 2f,
                    paddingPx = (10 * density).toInt(),
                )
                root.addView(haloView, FrameLayout.LayoutParams(widthPx, heightPx))
                root.addView(
                    core,
                    FrameLayout.LayoutParams(widthPx - innerInset * 2, heightPx - innerInset * 2).apply {
                        gravity = Gravity.CENTER
                    },
                )
            }

            FloatingBubbleStyle.MINIMAL_RING -> {
                val ring = createCoreIconView(
                    bgColor = when (wakeMode) {
                        VoiceWakeMode.LISTENING_FOR_WAKE -> Color.argb(230, 15, 118, 110)
                        VoiceWakeMode.CAPTURING_THOUGHT -> Color.argb(235, 185, 28, 28)
                        VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN -> Color.argb(225, 146, 64, 14)
                        else -> Color.argb(205, 15, 23, 42)
                    },
                    strokeColor = coreStroke,
                    strokeWidthPx = (2.4f * density).toInt().coerceAtLeast(2),
                    iconTint = Color.parseColor("#FFFFFF"),
                    cornerRadiusPx = heightPx / 2f,
                    paddingPx = (heightPx * 0.25f).toInt(),
                )
                root.addView(ring, FrameLayout.LayoutParams(widthPx, heightPx))
            }

            FloatingBubbleStyle.EDITORIAL_PILL -> {
                val pill = FrameLayout(this).apply {
                    elevation = 8 * density
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = heightPx / 2f
                        setColor(Color.parseColor("#FBF8F1"))
                        setStroke((1.8f * density).toInt(), coreBg)
                    }
                }
                val dotSize = (10 * density).toInt().coerceAtLeast(8)
                val dotColor = when (wakeMode) {
                    VoiceWakeMode.LISTENING_FOR_WAKE -> Color.parseColor("#10B981")
                    VoiceWakeMode.CAPTURING_THOUGHT -> Color.parseColor("#EF4444")
                    VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN -> Color.parseColor("#F59E0B")
                    else -> Color.parseColor("#C2410C")
                }
                val accentDot = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(dotColor)
                    }
                }
                val icon = ImageView(this).apply {
                    setImageResource(R.drawable.ic_quick_capture_tile)
                    setColorFilter(coreBg)
                }
                pill.addView(
                    accentDot,
                    FrameLayout.LayoutParams(dotSize, dotSize).apply {
                        gravity = Gravity.CENTER_VERTICAL or Gravity.START
                        marginStart = (11 * density).toInt()
                    },
                )
                val iconSize = (heightPx * 0.52f).toInt()
                pill.addView(
                    icon,
                    FrameLayout.LayoutParams(iconSize, iconSize).apply {
                        gravity = Gravity.CENTER_VERTICAL or Gravity.END
                        marginEnd = (10 * density).toInt()
                    },
                )
                root.addView(pill, FrameLayout.LayoutParams(widthPx, heightPx))
            }

            FloatingBubbleStyle.LIQUID_SQUIRCLE -> {
                val squircle = createCoreIconView(
                    bgColor = coreBg,
                    strokeColor = coreStroke,
                    strokeWidthPx = (2f * density).toInt().coerceAtLeast(2),
                    iconTint = Color.parseColor("#F0FDFA"),
                    cornerRadiusPx = heightPx * 0.34f,
                    paddingPx = (heightPx * 0.24f).toInt(),
                )
                root.addView(squircle, FrameLayout.LayoutParams(widthPx, heightPx))
            }

            FloatingBubbleStyle.STEALTH_DOT -> {
                val dotSize = (heightPx * 0.72f).toInt()
                val dotBg = when (wakeMode) {
                    VoiceWakeMode.LISTENING_FOR_WAKE -> Color.argb(225, 15, 118, 110)
                    VoiceWakeMode.CAPTURING_THOUGHT -> Color.argb(230, 185, 28, 28)
                    VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN -> Color.argb(215, 146, 64, 14)
                    else -> Color.argb(145, 24, 24, 27)
                }
                val dot = createCoreIconView(
                    bgColor = dotBg,
                    strokeColor = coreStroke,
                    strokeWidthPx = (1.5f * density).toInt().coerceAtLeast(1),
                    iconTint = Color.argb(235, 250, 250, 250),
                    cornerRadiusPx = dotSize / 2f,
                    paddingPx = (dotSize * 0.26f).toInt(),
                )
                root.addView(
                    dot,
                    FrameLayout.LayoutParams(dotSize, dotSize).apply {
                        gravity = Gravity.CENTER
                    },
                )
            }
        }
        return root
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun createCoreIconView(
        bgColor: Int,
        strokeColor: Int,
        iconTint: Int,
        cornerRadiusPx: Float,
        paddingPx: Int,
        strokeWidthPx: Int = (1.5f * resources.displayMetrics.density).toInt().coerceAtLeast(1),
    ): ImageView = ImageView(this).apply {
        setImageResource(R.drawable.ic_quick_capture_tile)
        setColorFilter(iconTint)
        setPadding(paddingPx, paddingPx, paddingPx, paddingPx)
        elevation = 8 * resources.displayMetrics.density
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusPx
            setColor(bgColor)
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    private fun showDismissTarget() {
        val wm = windowManager ?: return
        if (dismissTargetView != null) return

        val density = resources.displayMetrics.density
        val metrics = resources.displayMetrics
        val targetSize = (64 * density).toInt()
        val params = WindowManager.LayoutParams(
            targetSize,
            targetSize,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (metrics.widthPixels - targetSize) / 2
            y = metrics.heightPixels - targetSize - (56 * density).toInt()
        }

        val target = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(210, 30, 41, 59))
                setStroke((2f * density).toInt(), Color.argb(210, 226, 232, 240))
            }
            val icon = ImageView(context).apply {
                setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                setColorFilter(Color.WHITE)
                val pad = (16 * density).toInt()
                setPadding(pad, pad, pad, pad)
            }
            addView(icon, FrameLayout.LayoutParams(targetSize, targetSize))
        }

        runCatching {
            wm.addView(target, params)
            dismissTargetView = target
            dismissTargetParams = params
        }
    }

    private fun updateDismissHoverState(bubbleCenterX: Float, bubbleCenterY: Float) {
        val target = dismissTargetView ?: return
        val params = dismissTargetParams ?: return
        val density = resources.displayMetrics.density
        val targetCenterX = params.x + params.width / 2f
        val targetCenterY = params.y + params.height / 2f
        val dist = hypot(bubbleCenterX - targetCenterX, bubbleCenterY - targetCenterY)
        val hovering = dist <= 58f * density

        if (hovering != isOverDismissTarget) {
            isOverDismissTarget = hovering
            if (hovering) {
                target.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            target.animate()
                .scaleX(if (hovering) 1.22f else 1f)
                .scaleY(if (hovering) 1.22f else 1f)
                .setDuration(120L)
                .start()
            target.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (hovering) Color.argb(235, 217, 48, 37) else Color.argb(210, 30, 41, 59))
                setStroke((2f * density).toInt(), if (hovering) Color.WHITE else Color.argb(210, 226, 232, 240))
            }
        }
    }

    private fun removeDismissTarget() {
        val wm = windowManager ?: return
        dismissTargetView?.let { runCatching { wm.removeView(it) } }
        dismissTargetView = null
        dismissTargetParams = null
        isOverDismissTarget = false
    }

    private fun toggleTimedWakeSessionFromBubble() {
        val minutes = app.settingsStore.settings.value.timedWakeDurationMinutes.coerceIn(10, 180)
        if (VoiceWakeService.isRunning.value) {
            VoiceWakeService.stop(this)
            Toast.makeText(this, "\"Hey Notepad\" wake listener stopped", Toast.LENGTH_SHORT).show()
        } else {
            VoiceWakeService.startTimedSession(this, minutes)
            Toast.makeText(this, "\"Hey Notepad\" armed on lock screen for $minutes min", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchCaptureFromService(intent: Intent): Boolean {
        return runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun launchFloatingCapture() {
        HapticFeedbackHelper.vibrateStart(this, app.settingsStore.settings.value)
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
        bubbleContainer?.let { runCatching { wm.removeView(it) } }
        bubbleContainer = null
        bubbleParams = null
        removeDismissTarget()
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
