package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.ConnectionState
import com.example.model.DiscoveredModel
import com.example.model.KeyVerificationResult
import com.example.model.LlmProviderPreset
import com.example.model.ServiceStatus
import com.example.ui.components.CalmErrorCard
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = TextMuted
    )
}

@Composable
internal fun SimpleStatusLine(label: String, status: ServiceStatus) {
    if (status.state == ConnectionState.ERROR) {
        CalmErrorCard(
            title = "$label · ${status.summary}",
            message = status.detail ?: status.summary
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.width(12.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = status.detail ?: status.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.state == ConnectionState.CONNECTED) StatusOnline else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun SegmentedTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) SurfaceElevated else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) TextPrimary else TextMuted,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProviderPresetGrid(
    selectedPreset: LlmProviderPreset,
    onSelectPreset: (LlmProviderPreset) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LlmProviderPreset.entries.forEach { preset ->
            val selected = preset == selectedPreset
            Surface(
                onClick = { onSelectPreset(preset) },
                shape = RoundedCornerShape(9.dp),
                color = if (selected) SurfaceElevated else SurfaceCard,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) AccentIndigo else BorderSubtle
                ),
                modifier = Modifier.testTag("provider_chip_${preset.id}")
            ) {
                Text(
                    text = preset.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) TextPrimary else TextSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
internal fun KeyVerificationBanner(result: KeyVerificationResult) {
    val icon = if (result.isSuccess) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline
    val tint = if (result.isSuccess) StatusOnline else StatusError
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SurfaceCard,
        border = BorderStroke(0.5.dp, tint.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = result.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (result.isSuccess) TextPrimary else StatusError
                )
            }
        }
    }
}

@Composable
internal fun DiscoveredModelsPicker(
    models: List<DiscoveredModel>,
    selectedModelId: String,
    filterText: String,
    onFilterChange: (String) -> Unit,
    onSelectModel: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val filtered = if (filterText.isBlank()) {
        models
    } else {
        val q = filterText.trim().lowercase()
        models.filter { it.id.lowercase().contains(q) || it.displayName.lowercase().contains(q) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = strings.availableModelsLabel(models.size),
            style = MaterialTheme.typography.labelMedium,
            color = TextMuted
        )

        if (models.size > 6) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                TextField(
                    value = filterText,
                    onValueChange = onFilterChange,
                    placeholder = {
                        Text(
                            text = strings.filterModelsPlaceholder,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    },
                    singleLine = true,
                    textStyle = MonoCodeStyle.copy(color = TextPrimary),
                    shape = RoundedCornerShape(10.dp),
                    colors = cleanFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("filter_models_input")
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = SurfaceCard,
            border = BorderStroke(0.5.dp, BorderSubtle),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
        ) {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(filtered, key = { it.id }) { model ->
                    val isSelected = model.id == selectedModelId.trim()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectModel(model.id) }
                            .background(if (isSelected) SurfaceElevated else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("discovered_model_${model.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = model.id,
                                    style = MonoCodeStyle.copy(
                                        color = if (isSelected) TextPrimary else TextSecondary
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val ctx = model.contextWindowTokens
                                if (ctx != null && ctx > 0) {
                                    Text(
                                        text = strings.contextWindowLabel(ctx),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                            }
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = AccentIndigo,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)
                }
            }
        }
    }
}

@Composable
internal fun CleanMonoInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    testTagName: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = TextMuted
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            TextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = { Text(placeholder, style = MonoCodeStyle, color = TextMuted) },
                singleLine = true,
                textStyle = MonoCodeStyle.copy(color = TextPrimary),
                shape = RoundedCornerShape(10.dp),
                colors = cleanFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTagName)
            )
        }
    }
}

@Composable
internal fun cleanFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = SurfaceCard,
    unfocusedContainerColor = SurfaceCard,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    cursorColor = AccentIndigo
)
