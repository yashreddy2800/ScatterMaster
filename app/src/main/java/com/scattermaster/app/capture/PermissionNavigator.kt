package com.scattermaster.app.capture

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit

/**
 * Reliable OS Settings & Permission navigation helper preventing dead buttons and silent no-ops
 * across Android 9-16 and ColorOS/RealmeUI restricted sideloaded APK settings.
 */
object PermissionNavigator {
    private const val PREFS = "scatter_permission_nav"
    private const val KEY_RUNTIME_PROMPTED = "runtime_permissions_prompted_once"

    fun requestRuntimeOrOpenSettings(
        activity: Activity,
        missingPermissions: Array<String>,
        launchPermissionPrompt: (Array<String>) -> Unit,
    ) {
        if (missingPermissions.isEmpty()) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val promptedBefore = prefs.getBoolean(KEY_RUNTIME_PROMPTED, false)
        val canShowDialog = missingPermissions.any {
            ActivityCompat.shouldShowRequestPermissionRationale(activity, it)
        }

        if (!promptedBefore || canShowDialog) {
            prefs.edit { putBoolean(KEY_RUNTIME_PROMPTED, true) }
            launchPermissionPrompt(missingPermissions)
        } else {
            Toast.makeText(
                activity,
                "Enable Microphone, Notifications & Bluetooth inside App Info -> Permissions.",
                Toast.LENGTH_LONG,
            ).show()
            openAppDetails(activity)
        }
    }

    fun openAppDetails(context: Context) {
        launchFirstWorking(
            context,
            "Unable to open App Settings",
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    fun openAccessibilitySettings(context: Context) {
        Toast.makeText(
            context,
            "If greyed out on Android 13+, tap 'Open App Info' -> top-right 3 dots -> Allow restricted settings.",
            Toast.LENGTH_LONG,
        ).show()
        launchFirstWorking(
            context,
            "Unable to open Accessibility Settings",
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
        )
    }

    fun openOverlaySettings(context: Context) {
        launchFirstWorking(
            context,
            "Unable to open Display Over Other Apps",
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
        )
    }

    fun openBatteryOptimizationSettings(context: Context) {
        launchFirstWorking(
            context,
            "Unable to open Battery Optimization settings",
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
        )
    }

    fun openDigitalAssistantSetup(
        context: Context,
        launchRoleChooser: ((Intent) -> Unit)? = null,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && launchRoleChooser != null) {
            val roleManager = ContextCompat.getSystemService(context, RoleManager::class.java)
            if (roleManager != null &&
                roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)
            ) {
                val roleIntent = roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
                val started = runCatching {
                    launchRoleChooser(roleIntent)
                }.isSuccess
                if (started) return
            }
        }
        launchFirstWorking(
            context,
            "Open Default Apps -> Digital Assistant -> ScatterMaster",
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    fun isAssistantRoleHeld(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = ContextCompat.getSystemService(context, RoleManager::class.java)
            if (roleManager?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true) return true
        }
        val currentAssistant = runCatching {
            Settings.Secure.getString(context.contentResolver, "assistant")
        }.getOrNull()
        return currentAssistant?.contains(context.packageName) == true
    }

    private fun launchFirstWorking(
        context: Context,
        failureMessage: String,
        vararg candidates: Intent,
    ) {
        for (intent in candidates) {
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { context.startActivity(intent) }.isSuccess
            if (ok) return
        }
        Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
    }
}
