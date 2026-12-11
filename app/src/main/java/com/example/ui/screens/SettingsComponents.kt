package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ApiProtocol
import com.example.model.ConnectionState
import com.example.model.DiscoveredModel
import com.example.model.KeyVerificationResult
import com.example.model.LlmProviderPreset
import com.example.model.ModelCapabilities
import com.example.model.ReasoningEffort
import com.example.model.ServiceStatus
import com.example.ui.components.CalmErrorCard
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.AccentIndigoBorder
import com.example.ui.theme.AccentIndigoMuted
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceSidebar
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        ),
        color = TextMuted,
        modifier = Modifier.padding(horizontal = 8.dp)
    )
}

@Composable
internal fun GroupedSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = SurfaceCard,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content
        )
    }
}

@Composable
internal fun SettingsCircularIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = TextPrimary,
    containerColor: Color = SurfaceElevated
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.minimumInteractiveComponentSize()
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
internal fun SimpleStatusLine(
    label: String,
    status: ServiceStatus,
    icon: ImageVector? = null
) {
    if (status.state == ConnectionState.ERROR) {
        CalmErrorCard(
            title = "$label · ${status.summary}",
            message = status.detail ?: status.summary
        )
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary
                )
            }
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
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) AccentIndigoMuted else SurfaceElevated,
        border = if (selected) BorderStroke(0.75.dp, AccentIndigoBorder) else null,
        modifier = modifier.minimumInteractiveComponentSize()
    ) {
        Box(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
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
}

private fun protocolLabel(protocol: ApiProtocol, strings: AppStrings): String = when (protocol) {
    ApiProtocol.OPENAI_COMPATIBLE -> strings.protocolOpenAiLabel
    ApiProtocol.ANTHROPIC_MESSAGES -> strings.protocolAnthropicLabel
    ApiProtocol.GEMINI_HIGH_THINKING -> strings.protocolFirebaseLabel
}

@Composable
internal fun SelectedProviderRow(
    selectedPreset: LlmProviderPreset,
    activeModelName: String,
    onClick: () -> Unit
) {
    val strings = LocalAppStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(vertical = 6.dp)
            .testTag("provider_selector_card"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Dns,
            contentDescription = null,
            tint = TextPrimary,
            modifier = Modifier.size(21.dp)
        )

        Text(
            text = selectedPreset.displayName,
            style = MaterialTheme.typography.bodyLarge,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.weight(1f))

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val modelPart = activeModelName.ifBlank { selectedPreset.defaultModel }
            Text(
                text = modelPart,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = strings.selectProviderLabel,
            tint = TextMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProviderPickerModalSheet(
    selectedPreset: LlmProviderPreset,
    onSelectPreset: (LlmProviderPreset) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }

    val filteredPresets = remember(searchQuery) {
        if (searchQuery.isBlank()) {
            LlmProviderPreset.entries
        } else {
            val q = searchQuery.trim().lowercase()
            LlmProviderPreset.entries.filter {
                it.displayName.lowercase().contains(q) ||
                    it.defaultModel.lowercase().contains(q) ||
                    it.id.lowercase().contains(q)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceSidebar,
        contentColor = TextPrimary,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.providerPickerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = strings.navigateBackDesc,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = strings.searchProvidersPlaceholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                shape = RoundedCornerShape(999.dp),
                colors = cleanFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_providers_input")
            )

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(filteredPresets, key = { it.id }) { preset ->
                        val isSelected = preset == selectedPreset
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectPreset(preset)
                                    onDismiss()
                                }
                                .background(if (isSelected) AccentIndigoMuted else Color.Transparent)
                                .padding(horizontal = 16.dp, vertical = 13.dp)
                                .testTag("provider_option_${preset.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isSelected) TextPrimary else TextSecondary
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = "${protocolLabel(preset.protocol, strings)} · ${preset.defaultModel}",
                                        style = MonoCodeStyle.copy(color = TextMuted),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = AccentIndigo,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReasoningEffortSelector(
    selectedEffort: ReasoningEffort,
    capabilities: ModelCapabilities,
    onSelectEffort: (ReasoningEffort) -> Unit
) {
    val strings = LocalAppStrings.current
    val allowedOptions = buildList {
        add(ReasoningEffort.AUTO)
        if (capabilities.supportsDisableThinking) {
            add(ReasoningEffort.NONE)
        }
        add(ReasoningEffort.LOW)
        add(ReasoningEffort.MEDIUM)
        add(ReasoningEffort.HIGH)
    }

    val effectiveSelected = if (selectedEffort in allowedOptions) selectedEffort else ReasoningEffort.AUTO

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = strings.reasoningEffortLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            allowedOptions.forEach { option ->
                val label = when (option) {
                    ReasoningEffort.AUTO -> strings.effortAuto
                    ReasoningEffort.NONE -> strings.effortNone
                    ReasoningEffort.LOW -> strings.effortLow
                    ReasoningEffort.MEDIUM -> strings.effortMedium
                    ReasoningEffort.HIGH -> strings.effortHigh
                }
                SegmentedTab(
                    label = label,
                    selected = effectiveSelected == option,
                    onClick = { onSelectEffort(option) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reasoning_effort_${option.id}")
                )
            }
        }
        Text(
            text = strings.reasoningSupportedHint,
            style = MaterialTheme.typography.labelSmall,
            color = AccentIndigo
        )
    }
}

@Composable
internal fun KeyVerificationBanner(result: KeyVerificationResult) {
    val icon = if (result.isSuccess) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline
    val tint = if (result.isSuccess) StatusOnline else StatusError
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceElevated,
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
                    shape = RoundedCornerShape(14.dp),
                    colors = cleanFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("filter_models_input")
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SurfaceElevated,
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
                            .background(if (isSelected) AccentIndigoMuted else Color.Transparent)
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
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                shape = RoundedCornerShape(14.dp),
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
    focusedContainerColor = SurfaceElevated,
    unfocusedContainerColor = SurfaceElevated,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    cursorColor = AccentIndigo
)
