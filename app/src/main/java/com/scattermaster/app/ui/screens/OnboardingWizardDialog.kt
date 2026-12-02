package com.scattermaster.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scattermaster.app.capture.ScatterAccessibilityService
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.ui.theme.ScatterColors

@Composable
fun OnboardingWizardDialog(
    settings: AppSettings,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasBluetoothPermission: Boolean,
    hasOverlayPermission: Boolean,
    onRequestRuntimePermissions: () -> Unit,
    onEnableVoiceWake: () -> Unit,
    onOpenEngineSetup: () -> Unit,
    onFinishOnboarding: () -> Unit,
) {
    val palette = ScatterColors.palette
    val context = LocalContext.current

    val accessibilityEnabled = ScatterAccessibilityService.isEnabled(context)
    val pm = context.getSystemService(PowerManager::class.java)
    val batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

    Dialog(
        onDismissRequest = onFinishOnboarding,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 24.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.sheet,
            border = BorderStroke(1.dp, palette.hairline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Welcome to ScatterMaster",
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.ink,
                )
                Text(
                    text = "Enable these permissions upfront so your floating lock-screen bubble, Digital Assistant corner swipe, and \"Hey Notepad\" voice trigger work seamlessly across Android.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.graphite,
                )

                HorizontalDivider(color = palette.hairline)

                OnboardingPermissionCard(
                    stepTitle = "1. Mic, Notifications & Earbuds",
                    subtitle = "Needed for \"Hey Notepad\" / \"Stop Notepad\" capture, lock-screen confirmations, and Bluetooth mic routing.",
                    isDone = hasMicPermission && hasNotificationPermission && hasBluetoothPermission,
                    actionLabel = "Grant Permissions",
                    onAction = onRequestRuntimePermissions,
                )

                OnboardingPermissionCard(
                    stepTitle = "2. Floating Capture Bubble (Lock Screen & Home)",
                    subtitle = "Enable ScatterMaster in Accessibility Services so the movable quick-capture bubble stays active anywhere on your phone, including over the lock screen when lit.",
                    isDone = accessibilityEnabled,
                    actionLabel = "Enable Floating Bubble",
                    onAction = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                )

                OnboardingPermissionCard(
                    stepTitle = "3. Draw Over Apps & Unrestricted Battery",
                    subtitle = "Allows system pop-up notepad cards over apps and prevents OEM battery savers from killing listeners.",
                    isDone = hasOverlayPermission && batteryUnrestricted,
                    actionLabel = if (!hasOverlayPermission) "Allow Display Over Apps" else "Allow Unrestricted Battery",
                    onAction = {
                        if (!hasOverlayPermission) {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                            )
                        } else {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
                                )
                            }.onFailure {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        }
                    },
                )

                OnboardingPermissionCard(
                    stepTitle = "4. Default Assistant & Screen-On \"Hey Notepad\"",
                    subtitle = "Set ScatterMaster as your Default Digital Assistant so dragging up from either bottom corner opens it anywhere, and arm screen-on \"Hey Notepad\".",
                    isDone = settings.voiceWakeEnabled,
                    actionLabel = "Configure Assistant & Wake",
                    secondaryLabel = if (!settings.voiceWakeEnabled) "Enable \"Hey Notepad\"" else null,
                    onAction = {
                        context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                    },
                    onSecondary = onEnableVoiceWake,
                )

                OnboardingPermissionCard(
                    stepTitle = "5. Speech & AI Engines (Separate Keys)",
                    subtitle = "Paste your Cloud STT key (Groq recommended) or download a Local Sherpa-ONNX model, and verify your separate AI Judgment key.",
                    isDone = settings.transcriptionVerified && settings.hasAnyVerifiedAi,
                    actionLabel = "Open Engine Setup",
                    onAction = {
                        onFinishOnboarding()
                        onOpenEngineSetup()
                    },
                )

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onFinishOnboarding) {
                        Text("Later in Setup", color = palette.graphite)
                    }
                    Button(
                        onClick = onFinishOnboarding,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.indigo, contentColor = palette.sheet),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Start Capturing")
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingPermissionCard(
    stepTitle: String,
    subtitle: String,
    isDone: Boolean,
    actionLabel: String,
    secondaryLabel: String? = null,
    onAction: () -> Unit,
    onSecondary: (() -> Unit)? = null,
) {
    val palette = ScatterColors.palette
    Surface(
        color = palette.canvas,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (isDone) palette.ritualTeal else palette.hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (isDone) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isDone) palette.ritualTeal else palette.graphite,
                )
                Text(
                    text = stepTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.ink,
                )
            }
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = palette.graphite)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onAction, shape = RoundedCornerShape(8.dp)) {
                    Text(actionLabel)
                }
                if (secondaryLabel != null && onSecondary != null) {
                    Button(
                        onClick = onSecondary,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.ritualTeal),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(secondaryLabel, color = palette.sheet)
                    }
                }
            }
        }
    }
}
