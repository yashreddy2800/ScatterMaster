package com.scattermaster.app.capture

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

data class AudioInputRoute(
    val deviceName: String,
    val isExternalHeadset: Boolean,
    val isBluetoothRouted: Boolean = false,
    val deviceInfo: AudioDeviceInfo? = null,
)

/**
 * Cloud-first Bluetooth/earbud and local microphone audio router, modeled on DictateKeyboard's
 * BluetoothMicRouter (API 31+ setCommunicationDevice and API 28-30 SCO broadcast handshake).
 */
class AudioRoutingHelper(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private var scoActivated = false
    private var deviceCallback: AudioDeviceCallback? = null

    fun detectPreferredInput(preferEarbuds: Boolean): AudioInputRoute {
        val inputs = audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS).orEmpty()
        val earbudInput = inputs.firstOrNull { device ->
            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        val builtInMic = inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

        if (preferEarbuds && earbudInput != null) {
            val isBt = earbudInput.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                earbudInput.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            val friendlyName = earbudInput.productName?.toString()?.takeIf { it.isNotBlank() }
                ?: when (earbudInput.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET -> "Wired Headset"
                    else -> "Bluetooth Earbuds"
                }
            return AudioInputRoute(
                deviceName = friendlyName,
                isExternalHeadset = true,
                isBluetoothRouted = isBt,
                deviceInfo = earbudInput,
            )
        }

        return AudioInputRoute(
            deviceName = builtInMic?.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Phone Mic",
            isExternalHeadset = false,
            isBluetoothRouted = false,
            deviceInfo = builtInMic,
        )
    }

    @SuppressLint("NewApi")
    suspend fun activateVoiceRouteAsync(preferEarbuds: Boolean): AudioInputRoute {
        val route = detectPreferredInput(preferEarbuds)
        val manager = audioManager ?: return route
        if (!route.isExternalHeadset) return route

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val commTarget = manager.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            if (commTarget != null) {
                val ok = runCatching { manager.setCommunicationDevice(commTarget) }.getOrDefault(false)
                scoActivated = ok && route.isBluetoothRouted
                return route.copy(isBluetoothRouted = ok && route.isBluetoothRouted)
            }
        } else if (route.isBluetoothRouted) {
            val ok = activateLegacySco(manager)
            scoActivated = ok
            return route.copy(isBluetoothRouted = ok)
        }
        return route
    }

    @SuppressLint("NewApi")
    @Suppress("DEPRECATION")
    fun activateVoiceRoute(preferEarbuds: Boolean): AudioInputRoute {
        val route = detectPreferredInput(preferEarbuds)
        val manager = audioManager ?: return route
        if (!route.isExternalHeadset) return route

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val commTarget = manager.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            if (commTarget != null) {
                val ok = runCatching { manager.setCommunicationDevice(commTarget) }.getOrDefault(false)
                scoActivated = ok && route.isBluetoothRouted
            }
        } else if (route.isBluetoothRouted) {
            runCatching {
                manager.mode = AudioManager.MODE_IN_COMMUNICATION
                manager.startBluetoothSco()
                manager.isBluetoothScoOn = true
                scoActivated = true
            }
        }
        return route
    }

    fun registerDeviceDisconnectWatch(onRouteLost: () -> Unit) {
        unregisterDeviceDisconnectWatch()
        val am = audioManager ?: return
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                val btRemoved = removedDevices.any {
                    it.isSource && (
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        )
                }
                if (btRemoved && scoActivated) {
                    onRouteLost()
                }
            }
        }
        runCatching { am.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper())) }
            .onSuccess { deviceCallback = cb }
    }

    fun unregisterDeviceDisconnectWatch() {
        val am = audioManager ?: return
        deviceCallback?.let { runCatching { am.unregisterAudioDeviceCallback(it) } }
        deviceCallback = null
    }

    @Suppress("DEPRECATION")
    fun releaseVoiceRoute() {
        unregisterDeviceDisconnectWatch()
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { manager.clearCommunicationDevice() }
        } else if (scoActivated) {
            runCatching {
                manager.isBluetoothScoOn = false
                manager.stopBluetoothSco()
                manager.mode = AudioManager.MODE_NORMAL
            }
        }
        scoActivated = false
    }

    /**
     * Opens a 16kHz mono PCM16 AudioRecord pinned to the preferred mic (`setPreferredDevice`),
     * optionally activating Bluetooth SCO/communication routing for continuous wake-word engines.
     */
    @SuppressLint("MissingPermission")
    fun openRoutedWakeRecorder(
        preferEarbudsMic: Boolean,
        useBluetoothScoForWake: Boolean,
        sampleRate: Int = 16_000,
        chunkSamples: Int = 1600,
    ): Pair<AudioRecord, AudioInputRoute> {
        val route = if (preferEarbudsMic && useBluetoothScoForWake) {
            activateVoiceRoute(true)
        } else {
            detectPreferredInput(preferEarbudsMic)
        }

        val audioSource = if (preferEarbudsMic && useBluetoothScoForWake && route.isBluetoothRouted) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(chunkSamples * 2)

        var rec = AudioRecord(
            audioSource,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2,
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED && audioSource != MediaRecorder.AudioSource.MIC) {
            runCatching { rec.release() }
            rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            error("AudioRecord failed to initialize for wake detection")
        }
        if (route.deviceInfo != null) {
            runCatching { rec.setPreferredDevice(route.deviceInfo) }
        }
        return rec to route
    }

    @Suppress("DEPRECATION")
    private suspend fun activateLegacySco(am: AudioManager): Boolean {
        if (!am.isBluetoothScoAvailableOffCall) return false
        if (am.isBluetoothScoOn) return true
        return try {
            withTimeout(2500L) {
                suspendCancellableCoroutine { cont ->
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            val state = intent.getIntExtra(
                                AudioManager.EXTRA_SCO_AUDIO_STATE,
                                AudioManager.SCO_AUDIO_STATE_ERROR,
                            )
                            if (state == AudioManager.SCO_AUDIO_STATE_CONNECTED && cont.isActive) {
                                runCatching { appContext.unregisterReceiver(this) }
                                cont.resume(true)
                            }
                        }
                    }
                    val filter = IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                    } else {
                        appContext.registerReceiver(receiver, filter)
                    }
                    cont.invokeOnCancellation {
                        runCatching { appContext.unregisterReceiver(receiver) }
                    }
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    am.startBluetoothSco()
                }
            }
        } catch (_: TimeoutCancellationException) {
            runCatching {
                am.stopBluetoothSco()
                am.mode = AudioManager.MODE_NORMAL
            }
            false
        }
    }
}
