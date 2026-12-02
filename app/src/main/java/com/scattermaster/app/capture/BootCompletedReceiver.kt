package com.scattermaster.app.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.data.model.WakeListenMode

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as? ScatterMasterApp ?: return
        val settings = app.settingsStore.settings.value
        if (settings.voiceWakeEnabled && settings.wakeListenMode == WakeListenMode.ALWAYS_ARMED) {
            runCatching { VoiceWakeService.start(context) }
        }
    }
}
