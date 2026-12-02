package com.scattermaster.app.ui.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.scattermaster.app.data.model.DesignPreset
import com.scattermaster.app.data.model.FloatingBubbleStyle
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.ui.components.BubbleMiniPreview
import com.scattermaster.app.ui.theme.ScatterMasterTheme

/**
 * Instant Android Studio Compose Previews for iterating rapidly on the 5 Design Presets
 * and 5 Floating Bubble designs without recompiling or reinstalling APKs on RMX5107.
 */
@Preview(showBackground = true, name = "5 Floating Bubble Styles")
@Composable
private fun PreviewAllFloatingBubbleStyles() {
    ScatterMasterTheme {
        Surface(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FloatingBubbleStyle.entries.forEach { style ->
                    Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        BubbleMiniPreview(style)
                        Text(style.label)
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Design Preset - Editorial Ivory")
@Composable
private fun PreviewEditorialIvoryPreset() {
    ScatterMasterTheme(themePreference = ThemePreference.LIGHT, designPreset = DesignPreset.EDITORIAL_IVORY) {
        Surface(modifier = Modifier.padding(16.dp)) {
            Text("Editorial Ink & Ivory Preview")
        }
    }
}

@Preview(showBackground = true, name = "Design Preset - Botanical Sage")
@Composable
private fun PreviewBotanicalSagePreset() {
    ScatterMasterTheme(themePreference = ThemePreference.LIGHT, designPreset = DesignPreset.BOTANICAL_SAGE) {
        Surface(modifier = Modifier.padding(16.dp)) {
            Text("Botanical Sage & Teal Preview")
        }
    }
}

@Preview(showBackground = true, name = "Design Preset - Midnight Slate")
@Composable
private fun PreviewMidnightSlatePreset() {
    ScatterMasterTheme(themePreference = ThemePreference.DARK, designPreset = DesignPreset.MIDNIGHT_SLATE) {
        Surface(modifier = Modifier.padding(16.dp)) {
            Text("Midnight Slate Expressive Preview")
        }
    }
}
