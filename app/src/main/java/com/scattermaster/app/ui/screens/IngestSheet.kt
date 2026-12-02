package com.scattermaster.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.scattermaster.app.ai.ClassificationOutcome
import com.scattermaster.app.ai.DatePlacementResult
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.ingest.IngestedMediaResult
import com.scattermaster.app.ui.theme.ScatterColors
import kotlinx.coroutines.launch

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
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = ScatterColors.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var textInput by remember { mutableStateOf("") }
    var activeSource by remember { mutableStateOf(CaptureSource.EXTERNAL_IMPORT) }
    var mediaSummary by remember { mutableStateOf<String?>(null) }
    var extractionLabel by remember { mutableStateOf<String?>(null) }
    var isExtracting by remember { mutableStateOf(false) }
    var bucketOverride by remember { mutableStateOf<BucketType?>(null) }
    var placementPreview by remember { mutableStateOf<DatePlacementResult?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isExtracting = true
                runCatching { onExtractImage(uri) }.onSuccess { res ->
                    textInput = res.extractedText
                    activeSource = res.source
                    mediaSummary = res.mediaSummary
                    extractionLabel = res.engineLabel
                }
                isExtracting = false
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isExtracting = true
                runCatching { onExtractVideo(uri) }.onSuccess { res ->
                    textInput = res.extractedText
                    activeSource = res.source
                    mediaSummary = res.mediaSummary
                    extractionLabel = res.engineLabel
                }
                isExtracting = false
            }
        }
    }

    LaunchedEffect(textInput) {
        if (textInput.trim().length >= 3) {
            placementPreview = previewPlacement(textInput)
        } else {
            placementPreview = null
        }
    }

    val classification = remember(textInput) {
        if (textInput.trim().length >= 3) previewClassify(textInput) else null
    }
    val effectiveBucket = bucketOverride ?: classification?.bucket ?: BucketType.DAILY_RITUAL

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Ingest media & notes",
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.ink,
                )
                Text(
                    text = "Upload notebook photos, videos, or paste external AI text. Dates mentioned are anchored automatically.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.graphite,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close ingest", tint = palette.graphite)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Photo OCR", style = MaterialTheme.typography.labelMedium)
            }

            OutlinedButton(
                onClick = {
                    videoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                    )
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Rounded.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Video", style = MaterialTheme.typography.labelMedium)
            }

            OutlinedButton(
                onClick = {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clipText = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (clipText.isNotBlank()) {
                        textInput = clipText
                        activeSource = CaptureSource.EXTERNAL_IMPORT
                        mediaSummary = "Clipboard paste (${clipText.length} chars)"
                        extractionLabel = "Pasted external text"
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Paste", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (isExtracting) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.indigo)
                Text("Extracting text and timestamps...", style = MaterialTheme.typography.bodyMedium, color = palette.graphite)
            }
        }

        if (extractionLabel != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                color = palette.inset,
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = "$extractionLabel  ${mediaSummary ?: ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.indigo,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.canvas, RoundedCornerShape(12.dp))
                .border(1.dp, palette.hairline, RoundedCornerShape(12.dp))
                .padding(14.dp),
        ) {
            if (textInput.isEmpty()) {
                Text(
                    text = "Paste AI-extracted text or notebook page transcript (e.g., \"Nov 28 morning: take a 10-minute walk before email\")...",
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.graphite.copy(alpha = 0.7f),
                )
            }
            BasicTextField(
                value = textInput,
                onValueChange = { textInput = it },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.ink),
                cursorBrush = SolidColor(palette.indigo),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            )
        }

        if (classification != null && placementPreview != null) {
            val placement = placementPreview!!
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                color = palette.canvas,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.indigo, modifier = Modifier.size(16.dp))
                        Text(
                            text = "AI date & thought-space placement",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.indigo,
                        )
                    }
                    Text(
                        text = placement.dateResolutionSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.ink,
                    )
                    Text(
                        text = placement.placementSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.graphite,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BucketType.entries.forEach { bucket ->
                            val selected = effectiveBucket == bucket
                            val accent = if (bucket == BucketType.DAILY_RITUAL) palette.ritualTeal else palette.rewardBrass
                            val tint = if (bucket == BucketType.DAILY_RITUAL) palette.ritualTint else palette.rewardTint
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { bucketOverride = bucket },
                                color = if (selected) tint else palette.sheet,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) accent else palette.hairline),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = bucket.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) accent else palette.graphite,
                                    )
                                }
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        classification.matchedSignals.forEach { signal ->
                            Surface(
                                color = palette.sheet,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, palette.hairline),
                            ) {
                                Text(
                                    text = signal,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.ink,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.graphite)
            }
            Spacer(modifier = Modifier.size(8.dp))
            Button(
                onClick = {
                    if (textInput.trim().isNotEmpty()) {
                        onImportThought(textInput.trim(), activeSource, mediaSummary, bucketOverride)
                    }
                },
                enabled = textInput.trim().isNotEmpty() && !isExtracting,
                colors = ButtonDefaults.buttonColors(containerColor = palette.indigo),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Import into thought space", color = palette.sheet)
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}
