package com.scattermaster.app.capture

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.ui.components.QuickCaptureSheet
import com.scattermaster.app.ui.theme.ScatterMasterTheme
import kotlinx.coroutines.launch

/**
 * Translucent pop-up notepad activity that can appear over unlocked apps,
 * over the Android lock screen (API 27+ setShowWhenLocked/setTurnScreenOn),
 * from the Quick Settings Tile, or from system Assist corner-swipe gestures.
 */
class QuickCaptureActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        enableEdgeToEdge()

        val app = application as ScatterMasterApp
        val initialSource = intent.getStringExtra(EXTRA_SOURCE)
            ?.let { runCatching { CaptureSource.valueOf(it) }.getOrNull() }
            ?: CaptureSource.MANUAL
        val startVoice = intent.getBooleanExtra(EXTRA_START_VOICE, false)

        setContent {
            ScatterMasterTheme {
                val settings by app.settingsStore.settings.collectAsState()
                val scope = rememberCoroutineScope()
                var hasMic by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                val micLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    hasMic = granted
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() },
                        ),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    ) {
                        QuickCaptureSheet(
                            initialSource = initialSource,
                            appSettings = settings,
                            startVoiceImmediately = startVoice,
                            hasMicPermission = hasMic,
                            onRequestMicPermission = {
                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            previewClassify = { text -> app.repository.previewClassification(text) },
                            onSave = { text, source, device, bucketOverride, wavPath, sttEngine ->
                                scope.launch {
                                    val saved = app.repository.captureThought(
                                        rawText = text,
                                        source = source,
                                        audioDeviceName = device,
                                        bucketOverride = bucketOverride,
                                        audioFilePath = wavPath,
                                        transcriptionEngine = sttEngine,
                                    )
                                    Toast.makeText(
                                        this@QuickCaptureActivity,
                                        "Saved to ${saved.entry.bucket.displayName}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    finish()
                                }
                            },
                            onDismiss = { finish() },
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_SOURCE = "extra_source"
        private const val EXTRA_START_VOICE = "extra_start_voice"

        fun createIntent(
            context: Context,
            source: CaptureSource,
            startVoiceImmediately: Boolean,
        ): Intent = Intent(context, QuickCaptureActivity::class.java).apply {
            putExtra(EXTRA_SOURCE, source.name)
            putExtra(EXTRA_START_VOICE, startVoiceImmediately)
        }
    }
}
