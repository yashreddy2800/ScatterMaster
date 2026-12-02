package com.scattermaster.app.capture

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.scattermaster.app.ScatterMasterApp

/**
 * Automatically arms or disconnects [VoiceWakeService] when Bluetooth earbuds/headsets connect
 * or disconnect, honoring `autoWakeOnBluetoothConnect` and `autoDisconnectOnBluetoothOff`.
 */
class BluetoothWakeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        val action = intent?.action ?: return
        val app = ctx as? ScatterMasterApp ?: return
        val settings = app.settingsStore.settings.value

        when (action) {
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                if (state == BluetoothProfile.STATE_CONNECTED && settings.autoWakeOnBluetoothConnect) {
                    VoiceWakeService.startFromBluetoothConnect(ctx)
                } else if (state == BluetoothProfile.STATE_DISCONNECTED && settings.autoDisconnectOnBluetoothOff) {
                    VoiceWakeService.pauseOnBluetoothDisconnect(ctx)
                }
            }
            BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_CONNECTION_STATE, -1)
                if (state == BluetoothAdapter.STATE_CONNECTED && settings.autoWakeOnBluetoothConnect) {
                    VoiceWakeService.startFromBluetoothConnect(ctx)
                } else if (state == BluetoothAdapter.STATE_DISCONNECTED && settings.autoDisconnectOnBluetoothOff) {
                    VoiceWakeService.pauseOnBluetoothDisconnect(ctx)
                }
            }
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                if (settings.autoWakeOnBluetoothConnect) VoiceWakeService.startFromBluetoothConnect(ctx)
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                if (settings.autoDisconnectOnBluetoothOff) VoiceWakeService.pauseOnBluetoothDisconnect(ctx)
            }
        }
    }
}
