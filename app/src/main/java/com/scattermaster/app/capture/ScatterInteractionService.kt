package com.scattermaster.app.capture

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.scattermaster.app.data.model.CaptureSource

/**
 * Registers ScatterMaster with Android's Digital Assistant (`ROLE_ASSISTANT`) slot so
 * bottom-corner diagonal swipes anywhere on the device launch Quick Notepad directly.
 */
class ScatterInteractionService : VoiceInteractionService()

class ScatterInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        ScatterInteractionSession(this)
}

private class ScatterInteractionSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val launch = QuickCaptureActivity.createIntent(
            context,
            source = CaptureSource.ASSISTANT_SWIPE,
            startVoiceImmediately = true,
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { context.startActivity(launch) }
        finish()
    }
}
