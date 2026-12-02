package com.scattermaster.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.scattermaster.app.ai.ClassificationOutcome
import com.scattermaster.app.ai.DatePlacementResult
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.ingest.IngestedMediaResult
import com.scattermaster.app.ingest.MediaIngestionHelper
import com.scattermaster.app.ui.theme.MdSpacing
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IngestSheet(
    onExtractImage: suspend (Uri) -> IngestedMediaResult,
    onExtractVideo: suspend (Uri) -> IngestedMediaResult,
    previewClassify: (String) -> ClassificationOutcome,
    previewPlacement: suspend (String) -> DatePlacementResult,
    onImportThought: (
        text: String,
        source: CaptureSource,
        mediaSummary: String?,
        bucketOverride: BucketType?,
        splitMultiple: Boolean,
        notebookPageRef: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var textInput by remember { mutableStateOf("") }
    var activeSource by remember { mutableStateOf(CaptureSource.EXTERNAL_IMPORT) }
    var mediaSummary by remember { mutableStateOf<String?>(null) }
    var extractionLabel by remember { mutableStateOf<String?>(null) }
    var isExtracting by remember { mutableStateOf(false) }
    var bucketOverride by remember { mutableStateOf<BucketType?>(null) }
    var placementPreview by remember { mutableStateOf<DatePlacementResult?>(null) }
    var splitMultiItems by remember { mutableStateOf(true) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var mediaErrorBanner by remember { mutableStateOf<String?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            mediaErrorBanner = null
            scope.launch {
                isExtracting = true
                runCatching { onExtractImage(uri) }.onSuccess { res ->
                    textInput = res.extractedText
                    activeSource = res.source
                    mediaSummary = res.mediaSummary
                    extractionLabel = res.engineLabel
                }.onFailure { err ->
                    mediaErrorBanner = err.message ?: "Camera page scan failed"
                }
                isExtracting = false
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            mediaErrorBanner = null
            scope.launch {
                isExtracting = true
                runCatching { onExtractImage(uri) }.onSuccess { res ->
                    textInput = res.extractedText
                    activeSource = res.source
                    mediaSummary = res.mediaSummary
                    extractionLabel = res.engineLabel
                }.onFailure { err ->
                    mediaErrorBanner = err.message ?: "Photo OCR failed"
                }
                isExtracting = false
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            mediaErrorBanner = null
            scope.launch {
                isExtracting = true
                runCatching { onExtractVideo(uri) }.onSuccess { res ->
                    textInput = res.extractedText
                    activeSource = res.source
                    mediaSummary = res.mediaSummary
                    extractionLabel = res.engineLabel
                }.onFailure { err ->
                    mediaErrorBanner = err.message ?: "Video note analysis failed"
                }
                isExtracting = false
            }
        }
    }

    LaunchedEffect(textInput) {
        placementPreview = if (textInput.trim().length >= 3) previewPlacement(textInput) else null
    }

    val classification = remember(textInput) {
        if (textInput.trim().length >= 3) previewClassify(textInput) else null
    }
    val detectedLineCount = remember(textInput) {
        MediaIngestionHelper.splitNotebookItems(textInput).size
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Notebook Photo & Video Import",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Scan physical notebook pages or analyze videos & route directly into your main notes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close import")
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm)) {
            OutlinedButton(
                onClick = {
                    runCatching {
                        val photoFile = File(context.cacheDir, "notebook_cam_${System.currentTimeMillis()}.jpg")
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                        pendingCameraUri = uri
                        cameraLauncher.launch(uri)
                    }.onFailure { err ->
                        mediaErrorBanner = err.message ?: "Unable to launch camera"
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Camera Page", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Photo OCR", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm)) {
            OutlinedButton(
                onClick = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Video Note", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = {
                    mediaErrorBanner = null
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clipText = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (clipText.isNotBlank()) {
                        textInput = clipText
                        activeSource = CaptureSource.EXTERNAL_IMPORT
                        mediaSummary = "Clipboard paste (${clipText.length} chars)"
                        extractionLabel = "Paste Text"
                    } else {
                        mediaErrorBanner = "Clipboard is empty — copy text first or type directly below."
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Paste Text", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }

        if (mediaErrorBanner != null) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp)) {
                Text(
                    text = mediaErrorBanner.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        if (isExtracting) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("Running Engine 3 Vision / Video analysis...", style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (extractionLabel != null) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp)) {
                Text(
                    text = "$extractionLabel · ${mediaSummary.orEmpty()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .padding(14.dp),
        ) {
            if (textInput.isEmpty()) {
                Text(
                    text = "Extracted notebook notes or video takeaways appear here...",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            BasicTextField(
                value = textInput,
                onValueChange = { textInput = it },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            )
        }

        if (detectedLineCount >= 2) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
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
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Split into $detectedLineCount separate notes",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = "Each line is auto-classified into Ritual, Reward, Ideas, or Others",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = splitMultiItems, onCheckedChange = { splitMultiItems = it })
                }
            }
        }

        if (classification != null && placementPreview != null && !(splitMultiItems && detectedLineCount >= 2)) {
            val placement = placementPreview!!
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Text(
                            text = "AI 4-Bucket Placement Preview",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(text = placement.dateResolutionSummary, style = MaterialTheme.typography.bodySmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val effectiveBucket = bucketOverride ?: classification.bucket
                        BucketType.entries.forEach { bucket ->
                            FilterChip(
                                selected = effectiveBucket == bucket,
                                onClick = { bucketOverride = bucket },
                                label = { Text(bucket.displayName, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
            Spacer(modifier = Modifier.weight(1f))
            Button(
                onClick = {
                    val clean = textInput.trim()
                    if (clean.isNotEmpty()) {
                        onImportThought(
                            clean,
                            activeSource,
                            mediaSummary,
                            if (splitMultiItems && detectedLineCount >= 2) null else bucketOverride,
                            splitMultiItems && detectedLineCount >= 2,
                            null,
                        )
                    }
                },
                enabled = textInput.trim().isNotEmpty() && !isExtracting,
                shape = RoundedCornerShape(12.dp),
            ) {
                val countLabel = if (splitMultiItems && detectedLineCount >= 2) "Import $detectedLineCount Notes" else "Import Note"
                Text(countLabel, maxLines = 1, softWrap = false)
            }
        }
    }
}
