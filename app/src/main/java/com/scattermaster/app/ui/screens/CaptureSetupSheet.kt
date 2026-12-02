package com.scattermaster.app.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.scattermaster.app.ai.CloudProviderCatalog
import com.scattermaster.app.ai.LocalLlmEngine
import com.scattermaster.app.ai.LocalLlmInstallState
import com.scattermaster.app.ai.LocalLlmModelSpec
import com.scattermaster.app.capture.BatteryStrainLevel
import com.scattermaster.app.capture.HapticFeedbackHelper
import com.scattermaster.app.capture.PermissionNavigator
import com.scattermaster.app.capture.QuickCaptureActivity
import com.scattermaster.app.capture.ScatterAccessibilityService
import com.scattermaster.app.capture.VoiceWakeService
import com.scattermaster.app.capture.VoiceWakeUiState
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.DesignPreset
import com.scattermaster.app.data.model.FloatingBubbleStyle
import com.scattermaster.app.data.model.HapticIntensity
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.model.WakeListenMode
import com.scattermaster.app.data.model.WakeTonePreset
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.stt.KwsInstallState
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.ModelInstallState
import com.scattermaster.app.sync.LanSyncDiscovery
import com.scattermaster.app.ui.components.BubbleStylePickerSection
import com.scattermaster.app.ui.components.DecisionPromptEditorCard
import com.scattermaster.app.ui.components.FreeProviderTipsBlock
import com.scattermaster.app.ui.components.MultiKeyManagerCard
import com.scattermaster.app.ui.theme.MdSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class SettingsSectionTab(
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    APPEARANCE("Appearance", "Theme, Expressive presets & Floating bubble", Icons.Rounded.Palette),
    WAKE_HAPTICS("Wake & Haptics", "Lock-screen \"Hey Notebook\", vibration & earbuds", Icons.Rounded.Vibration),
    ENGINES("Engines", "Speech STT, AI judgment prompt & Vision OCR", Icons.Rounded.Memory),
    SYNC("Synchronization", "Google Drive & zero-setup LAN peer sync", Icons.Rounded.Sync),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CaptureSetupSheet(
    settings: AppSettings,
    voiceWakeState: VoiceWakeUiState,
    isSyncing: Boolean,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasBluetoothPermission: Boolean,
    hasOverlayPermission: Boolean,
    localSttModels: List<LocalModelSpec>,
    localSttInstallStates: Map<String, ModelInstallState>,
    isRefreshingSttCatalog: Boolean,
    sttCatalogStatus: String,
    isVerifyingSttKey: Boolean,
    isVerifyingAiKey: Boolean,
    localLlmInstallStates: Map<String, LocalLlmInstallState>,
    isVerifyingLocalLlm: Boolean,
    kwsInstallState: KwsInstallState,
    onRequestCapturePermissions: () -> Unit,
    onToggleVoiceWake: (Boolean) -> Unit,
    onSetTheme: (ThemePreference) -> Unit,
    onSetDesignPreset: (DesignPreset) -> Unit,
    onSetBubbleSize: (Float) -> Unit,
    onSetBubbleStyle: (FloatingBubbleStyle) -> Unit,
    onSetShakeToWake: (Boolean) -> Unit,
    onWakeSnoozedBubbleNow: () -> Unit,
    onSetHapticPrefs: (Boolean, HapticIntensity) -> Unit,
    onSetAutoSaveHandsFree: (Boolean) -> Unit,
    onSetWakeListenMode: (WakeListenMode, Int) -> Unit,
    onStartTimedWakeSession: (Int) -> Unit,
    onInstallKwsWakeModel: () -> Unit,
    onUninstallKwsWakeModel: () -> Unit,
    onSetTranscriptionMode: (TranscriptionMode) -> Unit,
    onVerifyAndSaveSttKey: (String) -> Unit,
    onAddBackupSttKey: (String) -> Unit,
    onRemoveSttKey: (String) -> Unit,
    onPromoteSttKey: (String) -> Unit,
    onRefreshSttCatalog: () -> Unit,
    onDownloadLocalSttModel: (LocalModelSpec) -> Unit,
    onCancelLocalSttDownload: (String) -> Unit,
    onSelectLocalSttModel: (String) -> Unit,
    onUninstallLocalSttModel: (LocalModelSpec) -> Unit,
    onSetAiEngineMode: (AiEngineMode) -> Unit,
    onVerifyAndFetchAiModels: (String, String) -> Unit,
    onAddBackupAiKey: (String) -> Unit,
    onRemoveAiKey: (String) -> Unit,
    onPromoteAiKey: (String) -> Unit,
    onSelectAiModel: (String) -> Unit,
    onAddVisionKey: (String) -> Unit,
    onRemoveVisionKey: (String) -> Unit,
    onSelectLocalLlm: (LocalLlmRuntimePreference, String) -> Unit,
    onDownloadLocalLlmModel: (LocalLlmModelSpec) -> Unit,
    onCancelLocalLlmDownload: (String) -> Unit,
    onUninstallLocalLlmModel: (LocalLlmModelSpec) -> Unit,
    onVerifyLocalLlm: () -> Unit,
    onRewordingChange: (Boolean, String) -> Unit,
    onReclassifyPending: () -> Unit,
    onResetDecisionPrompt: () -> Unit = {},
    onOpenOnboardingWizard: () -> Unit,
    onStartGoogleOAuth: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onSetAutoSyncPrefs: (Boolean, Boolean, Boolean, String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    var activeSection by remember { mutableStateOf<SettingsSectionTab?>(null) }
    val sectionListState = rememberLazyListState()
    LaunchedEffect(activeSection) {
        sectionListState.scrollToItem(0)
    }

    BackHandler {
        if (activeSection != null) {
            activeSection = null
        } else {
            onDismiss()
        }
    }

    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    val wakeServiceRunning by VoiceWakeService.isRunning.collectAsState()

    var sttKeyInput by remember { mutableStateOf("") }
    var aiKeyInput by remember { mutableStateOf("") }
    var visionKeyInput by remember { mutableStateOf("") }
    var rewordPromptInput by remember(settings.rewordingCustomPrompt) { mutableStateOf(settings.rewordingCustomPrompt) }
    var clientIdInput by remember(settings.googleClientId) { mutableStateOf(settings.googleClientId) }
    var lanEndpointInput by remember(settings.lanPeerEndpoint) { mutableStateOf(settings.lanPeerEndpoint) }
    var wakePhraseInput by remember(settings.wakePhrase) { mutableStateOf(settings.wakePhrase) }
    var stopPhraseInput by remember(settings.stopPhrase) { mutableStateOf(settings.stopPhrase) }
    var showLocalCatalogModal by remember { mutableStateOf(false) }
    var showGoogleGuide by remember { mutableStateOf(false) }

    val accessibilityEnabled = remember(resumeTick) { ScatterAccessibilityService.isEnabled(context) }
    val isGoogleConnected = settings.googleRefreshToken.isNotBlank() || settings.googleAccessToken.isNotBlank()
    val syncFormatter = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }
    val activeLocalModel = remember(localSttModels, settings.selectedLocalSttModelId) {
        localSttModels.firstOrNull { it.id == settings.selectedLocalSttModelId }
    }

    val sttKeyPool = remember(settings.transcriptionApiKey, settings.transcriptionApiKeys) {
        (listOf(settings.transcriptionApiKey) + settings.transcriptionApiKeys)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
    val aiKeyPool = remember(settings.aiApiKey, settings.aiApiKeys, settings.geminiApiKey) {
        (listOf(settings.aiApiKey) + settings.aiApiKeys + listOf(settings.geminiApiKey))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Pinned Settings Header (Back when inside a sub-section, Close at root)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (activeSection != null) {
                        IconButton(onClick = { activeSection = null }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to Settings",
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = activeSection?.label ?: "Settings",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close settings")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                state = sectionListState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (activeSection) {
                    null -> {
                        SettingsSectionTab.entries.forEach { section ->
                            item(key = "menu_${section.name}") {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { activeSection = section },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        ) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.size(40.dp),
                                            ) {
                                                Icon(
                                                    imageVector = section.icon,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(9.dp),
                                                )
                                            }
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = section.label,
                                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = section.subtitle,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "menu_wizard") {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onOpenOnboardingWizard),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Tune,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        Column {
                                            Text(
                                                text = "Setup Wizard",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                            Text(
                                                text = "Re-run step-by-step permissions, API keys & KWS setup",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }

                    SettingsSectionTab.APPEARANCE -> {
                        item(key = "sec_appearance") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Theme & Expressive Presets",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                            ) {
                                ThemePreference.entries.forEach { pref ->
                                    FilterChip(
                                        selected = settings.themePreference == pref,
                                        onClick = { onSetTheme(pref) },
                                        label = { Text(pref.label, maxLines = 1, softWrap = false) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            Text(
                                text = "Design preset",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                            ) {
                                DesignPreset.entries.forEach { preset ->
                                    val selected = settings.designPreset == preset
                                    Surface(
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .width(172.dp)
                                            .heightIn(min = 106.dp)
                                            .clickable { onSetDesignPreset(preset) },
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            Text(
                                                text = preset.label,
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = preset.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    BubbleStylePickerSection(
                        sizeDp = settings.floatingBubbleSizeDp,
                        selectedStyle = settings.floatingBubbleStyle,
                        shakeWakeEnabled = settings.shakePhoneToWakeBubble,
                        onSizeChange = onSetBubbleSize,
                        onStyleSelect = onSetBubbleStyle,
                        onShakeWakeChange = onSetShakeToWake,
                        onWakeSnoozedNow = onWakeSnoozedBubbleNow,
                    )
                            }
                        }
                    }

                    SettingsSectionTab.WAKE_HAPTICS -> {
                        item(key = "sec_wake_haptics") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Vibration, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "Dictation Haptics & Hands-Free Review",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            ToggleSettingRow(
                                title = "Haptic feedback on start & stop",
                                subtitle = "Distinct pulse when Hey Notebook / bubble wakes mic, plus crisp double-pulse on stop",
                                checked = settings.hapticOnDictationStartStop,
                                onCheckedChange = { onSetHapticPrefs(it, settings.hapticIntensity) },
                            )
                            if (settings.hapticOnDictationStartStop) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    HapticIntensity.entries.forEach { level ->
                                        FilterChip(
                                            selected = settings.hapticIntensity == level,
                                            onClick = {
                                                onSetHapticPrefs(true, level)
                                                HapticFeedbackHelper.testPulse(context, level)
                                            },
                                            label = { Text(level.label, maxLines = 1, softWrap = false) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text(
                                text = "Assistant Start & Stop Sound Cue",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = "Temporarily pauses wake microphone so haptic + chime always ring clearly without getting ducked.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            var toneDropdownExpanded by remember { mutableStateOf(false) }
                            ExposedDropdownMenuBox(
                                expanded = toneDropdownExpanded,
                                onExpandedChange = { toneDropdownExpanded = !toneDropdownExpanded },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                OutlinedTextField(
                                    value = settings.wakeTonePreset.label,
                                    onValueChange = {},
                                    readOnly = true,
                                    singleLine = true,
                                    label = { Text("Selected chime preset (${WakeTonePreset.entries.size} options)") },
                                    supportingText = { Text(settings.wakeTonePreset.subtitle) },
                                    trailingIcon = {
                                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = toneDropdownExpanded)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                        .fillMaxWidth(),
                                )
                                ExposedDropdownMenu(
                                    expanded = toneDropdownExpanded,
                                    onDismissRequest = { toneDropdownExpanded = false },
                                ) {
                                    WakeTonePreset.entries.forEach { tone ->
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(
                                                        text = tone.label,
                                                        style = MaterialTheme.typography.bodyMedium.copy(
                                                            fontWeight = if (tone == settings.wakeTonePreset) FontWeight.Bold else FontWeight.Medium,
                                                        ),
                                                    )
                                                    Text(
                                                        text = tone.subtitle,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            },
                                            onClick = {
                                                toneDropdownExpanded = false
                                                onUpdateSettings { s -> s.copy(wakeTonePreset = tone) }
                                                VoiceWakeService.testCuePauseAware(
                                                    context = context,
                                                    settings = settings.copy(wakeTonePreset = tone),
                                                    isStop = false,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        VoiceWakeService.testCuePauseAware(context, settings, isStop = false)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("Test Start Cue", maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = {
                                        VoiceWakeService.testCuePauseAware(context, settings, isStop = true)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("Test Stop Cue", maxLines = 1, softWrap = false)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            ToggleSettingRow(
                                title = "Hands-free 5s auto-save countdown",
                                subtitle = "Runs ONLY for Hey Notebook / Earbud / Bubble overlay (tap Cancel Auto-Save anytime to edit)",
                                checked = settings.autoSaveHandsFreeEnabled,
                                onCheckedChange = onSetAutoSaveHandsFree,
                            )
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.LockOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text("Lock-Screen \"Hey Notepad\"", style = MaterialTheme.typography.titleMedium)
                                }
                                Surface(
                                    color = if (wakeServiceRunning) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = if (wakeServiceRunning) "Armed" else "Idle",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (wakeServiceRunning) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                WakeListenMode.entries.forEach { mode ->
                                    val selected = settings.wakeListenMode == mode
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSetWakeListenMode(mode, settings.timedWakeDurationMinutes) },
                                        leadingIcon = if (selected) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        } else {
                                            null
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ),
                                        label = { Text(mode.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    )
                                }
                            }

                            Text(
                                text = "Selected mode: ${settings.wakeListenMode.label} — ${settings.wakeListenMode.subtitle}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )

                            OutlinedTextField(
                                value = wakePhraseInput,
                                onValueChange = {
                                    wakePhraseInput = it
                                    onUpdateSettings { s -> s.copy(wakePhrase = it) }
                                },
                                label = { Text("Wake phrases (comma-separated)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingText = { Text("e.g. hey assistant, hey notebook, hey notepad") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            OutlinedTextField(
                                value = stopPhraseInput,
                                onValueChange = {
                                    stopPhraseInput = it
                                    onUpdateSettings { s -> s.copy(stopPhrase = it) }
                                },
                                label = { Text("Stop phrases (comma-separated)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingText = { Text("e.g. stop notebook, stop notepad, finish note") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            if (settings.wakeListenMode == WakeListenMode.TIMED_SESSION) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    listOf(30, 45, 60).forEach { mins ->
                                        FilterChip(
                                            selected = settings.timedWakeDurationMinutes == mins,
                                            onClick = { onSetWakeListenMode(settings.wakeListenMode, mins) },
                                            label = { Text("$mins min", maxLines = 1, softWrap = false) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }

                            val armButtonLabel = when {
                                wakeServiceRunning -> "Stop Wake Service"
                                settings.wakeListenMode == WakeListenMode.TIMED_SESSION ->
                                    "Start ${settings.timedWakeDurationMinutes}m Session"
                                settings.wakeListenMode == WakeListenMode.BLUETOOTH_CONNECTED -> "Arm Earbuds Auto-Wake"
                                settings.wakeListenMode == WakeListenMode.ALWAYS_ARMED -> "Arm 24/7 Lock-Screen Wake"
                                else -> "Arm Screen-On Wake"
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        if (wakeServiceRunning) {
                                            onToggleVoiceWake(false)
                                        } else if (settings.wakeListenMode == WakeListenMode.TIMED_SESSION) {
                                            onStartTimedWakeSession(settings.timedWakeDurationMinutes)
                                        } else {
                                            onToggleVoiceWake(true)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text(
                                        armButtonLabel,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        context.startActivity(
                                            QuickCaptureActivity.createIntent(
                                                context = context,
                                                source = CaptureSource.VOICE_WAKE,
                                                startVoiceImmediately = true,
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("Test Overlay", maxLines = 1, softWrap = false)
                                }
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "VAD + Local Streaming ASR Monitor",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                    Text(
                                        text = "Engine: ${voiceWakeState.activeWakeEngineName} · Mic: ${voiceWakeState.activeAudioRoute}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    LinearProgressIndicator(
                                        progress = { voiceWakeState.micLevel.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                    )
                                    Text(
                                        text = voiceWakeState.lastHeardSnippet.ifBlank { voiceWakeState.statusMessage },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    val strainColor = when (voiceWakeState.batteryStrainLevel) {
                                        BatteryStrainLevel.REST -> MaterialTheme.colorScheme.surfaceVariant
                                        BatteryStrainLevel.LOW -> MaterialTheme.colorScheme.secondaryContainer
                                        BatteryStrainLevel.MODERATE -> MaterialTheme.colorScheme.tertiaryContainer
                                        BatteryStrainLevel.HIGH -> MaterialTheme.colorScheme.errorContainer
                                    }
                                    val strainTextColor = when (voiceWakeState.batteryStrainLevel) {
                                        BatteryStrainLevel.REST -> MaterialTheme.colorScheme.onSurfaceVariant
                                        BatteryStrainLevel.LOW -> MaterialTheme.colorScheme.onSecondaryContainer
                                        BatteryStrainLevel.MODERATE -> MaterialTheme.colorScheme.onTertiaryContainer
                                        BatteryStrainLevel.HIGH -> MaterialTheme.colorScheme.onErrorContainer
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = "Live Mic Battery Strain",
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            )
                                            Text(
                                                text = voiceWakeState.batteryStrainDetail,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Surface(
                                            color = strainColor,
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(
                                                text = voiceWakeState.batteryStrainLevel.label,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = strainTextColor,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Text(
                                        text = "VAD Gate Sensitivity (${(settings.vadSensitivityLevel * 100).toInt()}%)",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    Slider(
                                        value = settings.vadSensitivityLevel.coerceIn(0.2f, 0.95f),
                                        onValueChange = { level ->
                                            onUpdateSettings { s -> s.copy(vadSensitivityLevel = level) }
                                        },
                                        onValueChangeFinished = {
                                            VoiceWakeService.reapplySettings(context)
                                        },
                                        valueRange = 0.2f..0.95f,
                                    )
                                }
                            }
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("System Permissions & Earbud Routing", style = MaterialTheme.typography.titleMedium)
                            val missingCore = !hasMicPermission || !hasNotificationPermission || !hasBluetoothPermission || !hasOverlayPermission
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (missingCore) {
                                    Button(onClick = onRequestCapturePermissions, modifier = Modifier.weight(1f)) {
                                        Text("Grant Core", maxLines = 1, softWrap = false)
                                    }
                                }
                                OutlinedButton(
                                    onClick = { PermissionNavigator.openAccessibilitySettings(context) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(if (accessibilityEnabled) "Bubble Active" else "Enable Bubble", maxLines = 1, softWrap = false)
                                }
                            }
                            ToggleSettingRow(
                                title = "Prefer Bluetooth / USB Earbuds mic",
                                subtitle = "Routes dictation & preferred wake audio to earbuds (${voiceWakeState.activeAudioRoute})",
                                checked = settings.preferEarbudsMic,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { s -> s.copy(preferEarbudsMic = enabled) }
                                    VoiceWakeService.reapplySettings(context)
                                },
                            )
                            ToggleSettingRow(
                                title = "Auto-wake \"Hey Notepad\" on earbuds connect",
                                subtitle = "Automatically arms voice wake whenever Bluetooth earbuds connect",
                                checked = settings.autoWakeOnBluetoothConnect,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { s -> s.copy(autoWakeOnBluetoothConnect = enabled) }
                                },
                            )
                            ToggleSettingRow(
                                title = "Auto-disconnect wake when Bluetooth turns off",
                                subtitle = "Immediately releases the mic & enters sleep mode if earbuds disconnect or BT disables",
                                checked = settings.autoDisconnectOnBluetoothOff,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { s -> s.copy(autoDisconnectOnBluetoothOff = enabled) }
                                    VoiceWakeService.reapplySettings(context)
                                },
                            )
                            ToggleSettingRow(
                                title = "Route wake listening via Earbud SCO mic",
                                subtitle = "Turn ON to force wake-word detection through earbud mic (switches BT to call mode while idle)",
                                checked = settings.useBluetoothScoForWakeMic,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { s -> s.copy(useBluetoothScoForWakeMic = enabled) }
                                    VoiceWakeService.reapplySettings(context)
                                },
                            )
                            ToggleSettingRow(
                                title = "Pause music during dictation",
                                subtitle = "Resumes playback cleanly after capture ends",
                                checked = settings.pauseMusicOnCapture,
                                onCheckedChange = { onUpdateSettings { s -> s.copy(pauseMusicOnCapture = it) } },
                            )
                        }
                    }
                            }
                        }
                    }

                    SettingsSectionTab.ENGINES -> {
                        item(key = "sec_engines") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // ENGINE 1
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Engine 1 · Speech Transcription", style = MaterialTheme.typography.titleMedium)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = settings.transcriptionMode == TranscriptionMode.CLOUD_API,
                                    onClick = { onSetTranscriptionMode(TranscriptionMode.CLOUD_API) },
                                    label = { Text("Cloud API", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.weight(1f),
                                )
                                FilterChip(
                                    selected = settings.transcriptionMode == TranscriptionMode.LOCAL_SHERPA,
                                    onClick = { onSetTranscriptionMode(TranscriptionMode.LOCAL_SHERPA) },
                                    label = { Text("Local Offline", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            if (settings.transcriptionMode == TranscriptionMode.CLOUD_API) {
                                MultiKeyManagerCard(
                                    title = "Speech API Keys (automatic rotation if a key hits quota)",
                                    keys = sttKeyPool,
                                    newKeyInput = sttKeyInput,
                                    onNewKeyChange = { sttKeyInput = it },
                                    keyPlaceholder = "Paste Groq gsk_... or Gemini AIza...",
                                    primaryActionLabel = if (isVerifyingSttKey) "Testing real WAV audio..." else "Verify & Test Active Key",
                                    isBusy = isVerifyingSttKey,
                                    statusText = if (settings.transcriptionVerified && settings.transcriptionDetectedModel.isNotBlank()) {
                                        "Verified: ${settings.transcriptionDetectedProvider.displayName} · ${settings.transcriptionDetectedModel}"
                                    } else {
                                        settings.transcriptionVerifyStatus
                                    },
                                    statusPositive = settings.transcriptionVerified,
                                    onPrimaryAction = {
                                        val toVerify = sttKeyInput.trim().ifBlank { sttKeyPool.firstOrNull().orEmpty() }
                                        if (toVerify.isNotBlank()) {
                                            onVerifyAndSaveSttKey(toVerify)
                                            sttKeyInput = ""
                                        }
                                    },
                                    onAddBackupKey = onAddBackupSttKey,
                                    onRemoveKey = onRemoveSttKey,
                                    onPromoteKey = onPromoteSttKey,
                                )
                                FreeProviderTipsBlock(tips = CloudProviderCatalog.forEngine1())
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = "Active Engine",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                            )
                                            Text(
                                                text = activeLocalModel?.name ?: "Android Built-In SpeechRecognizer",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = activeLocalModel?.let { "${it.languagesLabel} · ${it.displaySizeLabel}" } ?: "0 MB built-in",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondary,
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(
                                                text = "Offline",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }

                                Button(
                                    onClick = { showLocalCatalogModal = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("Open Offline STT Catalog (${localSttModels.size} models)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                localSttModels.firstOrNull { it.id == "android-native-speech-continuous" }?.let { nativeSpec ->
                                    FilledTonalButton(
                                        onClick = { onSelectLocalSttModel(nativeSpec.id) },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text(
                                            if (settings.selectedLocalSttModelId == nativeSpec.id) {
                                                "Using Android SpeechRecognizer (0 MB)"
                                            } else {
                                                "Switch to Android SpeechRecognizer (0 MB)"
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ENGINE 2
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Engine 2 · AI Rewording, 5-Bucket & Prompt", style = MaterialTheme.typography.titleMedium)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = settings.aiEngineMode == AiEngineMode.CLOUD_API,
                                    onClick = { onSetAiEngineMode(AiEngineMode.CLOUD_API) },
                                    label = { Text("Cloud AI", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.weight(1f),
                                )
                                FilterChip(
                                    selected = settings.aiEngineMode == AiEngineMode.LOCAL_LLM,
                                    onClick = { onSetAiEngineMode(AiEngineMode.LOCAL_LLM) },
                                    label = { Text("Local LLM", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            ToggleSettingRow(
                                title = "AI Auto-Reword Transcripts",
                                subtitle = "Cleans punctuation & context (can cancel & save raw anytime)",
                                checked = settings.rewordingEnabled,
                                onCheckedChange = { onRewordingChange(it, rewordPromptInput) },
                            )
                            AnimatedVisibility(visible = settings.rewordingEnabled) {
                                OutlinedTextField(
                                    value = rewordPromptInput,
                                    onValueChange = {
                                        rewordPromptInput = it
                                        onRewordingChange(true, it)
                                    },
                                    label = { Text("Custom reword instruction (optional)", maxLines = 1) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            if (settings.aiEngineMode == AiEngineMode.CLOUD_API) {
                                MultiKeyManagerCard(
                                    title = "AI Judgment & Reword API Keys (+ backup keys)",
                                    keys = aiKeyPool,
                                    newKeyInput = aiKeyInput,
                                    onNewKeyChange = { aiKeyInput = it },
                                    keyPlaceholder = "Paste Groq gsk_... or Gemini AIza...",
                                    primaryActionLabel = if (isVerifyingAiKey) "Verifying AI key..." else "Verify Key & Fetch Models",
                                    isBusy = isVerifyingAiKey,
                                    statusText = if (settings.aiVerified && settings.aiSelectedModel.isNotBlank()) {
                                        "Verified: ${settings.aiDetectedProvider.displayName} · ${settings.aiSelectedModel}"
                                    } else {
                                        settings.aiVerifyStatus
                                    },
                                    statusPositive = settings.aiVerified,
                                    onPrimaryAction = {
                                        val toVerify = aiKeyInput.trim().ifBlank { aiKeyPool.firstOrNull().orEmpty() }
                                        if (toVerify.isNotBlank()) {
                                            onVerifyAndFetchAiModels(toVerify, settings.aiSelectedModel)
                                            aiKeyInput = ""
                                        }
                                    },
                                    onAddBackupKey = onAddBackupAiKey,
                                    onRemoveKey = onRemoveAiKey,
                                    onPromoteKey = onPromoteAiKey,
                                )

                                if (settings.aiAvailableModels.isNotEmpty()) {
                                    Text(
                                        text = "Active AI model",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        settings.aiAvailableModels.forEach { model ->
                                            FilterChip(
                                                selected = settings.aiSelectedModel == model,
                                                onClick = { onSelectAiModel(model) },
                                                label = { Text(model, maxLines = 1, softWrap = false) },
                                            )
                                        }
                                    }
                                }

                                FreeProviderTipsBlock(tips = CloudProviderCatalog.forEngine2())
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LocalLlmRuntimePreference.entries.forEach { pref ->
                                        FilterChip(
                                            selected = settings.localLlmPreference == pref,
                                            onClick = { onSelectLocalLlm(pref, settings.selectedLocalLlmModelId) },
                                            label = {
                                                Text(
                                                    if (pref == LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO) "Gemini Nano" else "LiteRT-LM",
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                if (settings.localLlmPreference == LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND) {
                                    LocalLlmEngine.CURATED_LLM_CATALOG.forEach { spec ->
                                        val st = localLlmInstallStates[spec.id] ?: LocalLlmInstallState.NotInstalled
                                        val isActive = settings.selectedLocalLlmModelId == spec.id
                                        Surface(
                                            color = MaterialTheme.colorScheme.surface,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(spec.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                                    Text("${spec.displaySizeLabel} · ${spec.ramEstimateMb} MB RAM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                when (st) {
                                                    LocalLlmInstallState.Installed -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        IconButton(onClick = { onUninstallLocalLlmModel(spec) }) {
                                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                                                        }
                                                        FilledTonalButton(onClick = { onSelectLocalLlm(LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND, spec.id) }) {
                                                            Text(if (isActive) "Active" else "Use", maxLines = 1)
                                                        }
                                                    }
                                                    is LocalLlmInstallState.Downloading -> OutlinedButton(onClick = { onCancelLocalLlmDownload(spec.id) }) {
                                                        Text("${(st.progress * 100).toInt()}%", maxLines = 1)
                                                    }
                                                    else -> Button(onClick = { onDownloadLocalLlmModel(spec) }) {
                                                        Text("Download", maxLines = 1, softWrap = false)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                OutlinedButton(
                                    onClick = onVerifyLocalLlm,
                                    enabled = !isVerifyingLocalLlm,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(if (isVerifyingLocalLlm) "Testing Local LLM..." else "Verify Local LLM (${settings.localLlmVerifyStatus})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            DecisionPromptEditorCard(
                                settings = settings,
                                onUpdateSettings = onUpdateSettings,
                                onResetDefaults = onResetDecisionPrompt,
                                onReclassifyPending = onReclassifyPending,
                            )

                            OutlinedButton(
                                onClick = onReclassifyPending,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("  Re-evaluate Offline Notes with AI", maxLines = 1)
                            }
                        }
                    }

                    // ENGINE 3: PHOTO & VIDEO NOTEBOOK INGESTION
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("Engine 3 · Photo & Video Notebook Ingestion", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "Extracts handwritten physical notebook photos (via Camera or Gallery) & short video memos into your Notebook buckets.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            MultiKeyManagerCard(
                                title = "Vision API Keys (auto-inherits Engine 2 Gemini/Groq keys if empty)",
                                keys = settings.visionApiKeys,
                                newKeyInput = visionKeyInput,
                                onNewKeyChange = { visionKeyInput = it },
                                keyPlaceholder = "Optional dedicated AIza... / gsk_... key",
                                primaryActionLabel = "Save Vision Keys (${settings.effectiveVisionKeys().size} effective)",
                                isBusy = false,
                                statusText = if (settings.effectiveVisionKeys().isNotEmpty()) {
                                    "Ready · ${settings.effectiveVisionKeys().size} key(s) available for OCR & Video"
                                } else {
                                    "Add a Gemini AIza... or Groq gsk_... key above (or in Engine 2)"
                                },
                                statusPositive = settings.effectiveVisionKeys().isNotEmpty(),
                                onPrimaryAction = {
                                    if (visionKeyInput.isNotBlank()) {
                                        onAddVisionKey(visionKeyInput)
                                        visionKeyInput = ""
                                    }
                                },
                                onAddBackupKey = onAddVisionKey,
                                onRemoveKey = onRemoveVisionKey,
                                onPromoteKey = null,
                            )
                            FreeProviderTipsBlock(tips = CloudProviderCatalog.forEngine3())
                        }
                    }
                            }
                        }
                    }

                    SettingsSectionTab.SYNC -> {
                        item(key = "sec_sync") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (isGoogleConnected) Icons.Rounded.CloudDone else Icons.Rounded.Sync,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text("Google Drive Sync", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = if (isGoogleConnected) {
                                            "Connected: ${settings.googleAccountEmail.ifBlank { "Google Account" }}"
                                        } else {
                                            settings.lastSyncStatus
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (settings.lastCloudSyncEpochMs > 0L) {
                                val whenSynced = syncFormatter.format(
                                    Instant.ofEpochMilli(settings.lastCloudSyncEpochMs).atZone(ZoneId.systemDefault()),
                                )
                                Text("Last sync: $whenSynced", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showGoogleGuide = !showGoogleGuide },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (clientIdInput.isNotBlank()) "Custom OAuth Client ID (preconfigured)" else "Google Cloud OAuth Client ID setup",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Icon(
                                    if (showGoogleGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            AnimatedVisibility(visible = showGoogleGuide || clientIdInput.isBlank()) {
                                OutlinedTextField(
                                    value = clientIdInput,
                                    onValueChange = {
                                        clientIdInput = it
                                        onUpdateSettings { s -> s.copy(googleClientId = it.trim()) }
                                    },
                                    label = { Text("Google OAuth Client ID") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (isGoogleConnected) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(onClick = onSyncNow, enabled = !isSyncing, modifier = Modifier.weight(1f)) {
                                        Text(if (isSyncing) "Syncing..." else "Sync Drive Now", maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(onClick = onSignOutGoogle) {
                                        Text("Sign Out", maxLines = 1, softWrap = false)
                                    }
                                }
                            } else {
                                Button(
                                    onClick = {
                                        if (clientIdInput.isBlank()) showGoogleGuide = true else onStartGoogleOAuth(clientIdInput)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Continue with Google", maxLines = 1)
                                }
                            }
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Automatic & LAN Peer Sync", style = MaterialTheme.typography.titleMedium)
                            ToggleSettingRow(
                                title = "Auto-sync after every capture",
                                subtitle = "Queues WorkManager upload right after saving",
                                checked = settings.autoSyncOnCapture,
                                onCheckedChange = {
                                    onSetAutoSyncPrefs(it, settings.periodicSyncEnabled, settings.lanSyncEnabled, lanEndpointInput)
                                },
                            )
                            ToggleSettingRow(
                                title = "Periodic 15-minute background sync",
                                subtitle = "Keeps notes & rewards synced automatically",
                                checked = settings.periodicSyncEnabled,
                                onCheckedChange = {
                                    onSetAutoSyncPrefs(settings.autoSyncOnCapture, it, settings.lanSyncEnabled, lanEndpointInput)
                                },
                            )
                            ToggleSettingRow(
                                title = "Zero-Setup Wi-Fi / LAN Peer Sync",
                                subtitle = "Auto-discovers ScatterMaster on your Mac over Wi-Fi",
                                checked = settings.lanSyncEnabled,
                                onCheckedChange = {
                                    onSetAutoSyncPrefs(settings.autoSyncOnCapture, settings.periodicSyncEnabled, it, lanEndpointInput)
                                },
                            )
                            val lanDiscovery = remember(context) { LanSyncDiscovery(context) }
                            val discoveredPeers by lanDiscovery.peers.collectAsState()
                            DisposableEffect(activeSection) {
                                if (activeSection == SettingsSectionTab.SYNC) {
                                    lanDiscovery.start()
                                }
                                onDispose {
                                    lanDiscovery.stop()
                                }
                            }
                            if (discoveredPeers.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Discovered MacBook Peers on Wi-Fi:",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    discoveredPeers.forEach { peer ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(
                                                        text = peer.serviceName,
                                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    )
                                                    Text(
                                                        text = peer.endpointUrl,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    )
                                                }
                                                Button(
                                                    onClick = {
                                                        lanEndpointInput = peer.endpointUrl
                                                        onSetAutoSyncPrefs(settings.autoSyncOnCapture, settings.periodicSyncEnabled, true, peer.endpointUrl)
                                                        onSyncNow()
                                                    },
                                                    enabled = !isSyncing,
                                                    shape = RoundedCornerShape(10.dp),
                                                ) {
                                                    Text(if (isSyncing) "Syncing..." else "Connect & Sync", maxLines = 1, softWrap = false)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            AnimatedVisibility(visible = settings.lanSyncEnabled) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = lanEndpointInput,
                                        onValueChange = {
                                            lanEndpointInput = it
                                            onSetAutoSyncPrefs(settings.autoSyncOnCapture, settings.periodicSyncEnabled, true, it)
                                        },
                                        label = { Text("Mac Peer LAN URL") },
                                        placeholder = { Text("http://192.168.1.42:8765") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    if (lanEndpointInput.isNotBlank()) {
                                        FilledTonalButton(
                                            onClick = onSyncNow,
                                            enabled = !isSyncing,
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text(if (isSyncing) "Syncing with Mac..." else "Sync with Mac Now", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLocalCatalogModal) {
        Dialog(
            onDismissRequest = { showLocalCatalogModal = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding(),
                color = MaterialTheme.colorScheme.surface,
            ) {
                LocalModelCatalogSheet(
                    models = localSttModels,
                    installStates = localSttInstallStates,
                    selectedModelId = settings.selectedLocalSttModelId,
                    isRefreshingCatalog = isRefreshingSttCatalog,
                    catalogStatusMessage = sttCatalogStatus,
                    onRefreshCatalog = onRefreshSttCatalog,
                    onDownload = onDownloadLocalSttModel,
                    onCancelDownload = onCancelLocalSttDownload,
                    onSelectActive = onSelectLocalSttModel,
                    onUninstall = onUninstallLocalSttModel,
                    onDismiss = { showLocalCatalogModal = false },
                )
            }
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
