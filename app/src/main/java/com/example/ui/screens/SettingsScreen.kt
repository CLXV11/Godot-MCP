package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.AgentConsoleUiState
import com.example.model.AgentSettings
import com.example.model.AppLanguage
import com.example.model.ConnectionState
import com.example.model.LlmProviderType
import com.example.model.ServiceStatus
import com.example.ui.components.CalmErrorCard
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.localizedMcpSummary
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.BgCanvas
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: AgentConsoleUiState,
    onSaveSettings: (AgentSettings) -> Unit,
    onResetDefaults: () -> Unit,
    onTestConnection: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val strings = LocalAppStrings.current
    var mcpUrl by remember(state.settings.mcpUrl) { mutableStateOf(state.settings.mcpUrl) }
    var providerType by remember(state.settings.providerType) { mutableStateOf(state.settings.providerType) }
    var llmBaseUrl by remember(state.settings.llmBaseUrl) { mutableStateOf(state.settings.llmBaseUrl) }
    var apiKey by remember(state.settings.apiKey) { mutableStateOf(state.settings.apiKey) }
    var modelName by remember(state.settings.modelName) { mutableStateOf(state.settings.modelName) }
    var userAgent by remember(state.settings.userAgent) { mutableStateOf(state.settings.userAgent) }
    var maxSteps by remember(state.settings.maxSteps) { mutableIntStateOf(state.settings.maxSteps) }
    var showApiKey by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf(false) }

    fun currentEditedSettings(): AgentSettings = AgentSettings(
        mcpUrl = mcpUrl,
        providerType = providerType,
        llmBaseUrl = llmBaseUrl,
        apiKey = apiKey,
        modelName = modelName,
        userAgent = userAgent,
        maxSteps = maxSteps,
        language = state.settings.language
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BgCanvas)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = strings.navigateBackDesc,
                            tint = TextPrimary
                        )
                    }
                    Text(
                        text = strings.settingsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            onResetDefaults()
                            savedBanner = false
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reset_defaults_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = strings.resetDefaults,
                            tint = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = {
                            onSaveSettings(currentEditedSettings())
                            savedBanner = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("save_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = strings.saveSettings,
                            tint = AccentIndigo
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                // Language Switcher
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel(strings.sectionLanguage)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceCard,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SegmentedTab(
                                label = AppLanguage.ENGLISH.nativeLabel,
                                selected = state.settings.language == AppLanguage.ENGLISH,
                                onClick = { onSelectLanguage(AppLanguage.ENGLISH) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lang_english_tab")
                            )
                            SegmentedTab(
                                label = AppLanguage.ARABIC.nativeLabel,
                                selected = state.settings.language == AppLanguage.ARABIC,
                                onClick = { onSelectLanguage(AppLanguage.ARABIC) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lang_arabic_tab")
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)

                // Diagnostics Section
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SectionLabel(strings.sectionConnection)
                        Button(
                            onClick = {
                                onSaveSettings(currentEditedSettings())
                                onTestConnection()
                            },
                            enabled = !state.isTestingConnection,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SurfaceElevated,
                                contentColor = TextPrimary
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("test_connection_button")
                        ) {
                            if (state.isTestingConnection) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = AccentIndigo
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = strings.testConnection,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    val mcpSummary = strings.localizedMcpSummary(
                        state = state.mcpStatus.state,
                        toolsCount = state.availableTools.size,
                        rawSummary = state.mcpStatus.summary
                    )
                    SimpleStatusLine(
                        label = strings.godotMcpLabel,
                        status = state.mcpStatus.copy(summary = mcpSummary)
                    )
                    SimpleStatusLine(
                        label = strings.llmApiLabel,
                        status = state.llmStatus
                    )
                }

                HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)

                // Provider Segmented Switch
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel(strings.sectionProvider)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceCard,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SegmentedTab(
                                label = strings.providerOpenAi,
                                selected = providerType == LlmProviderType.OPENAI_COMPATIBLE,
                                onClick = { providerType = LlmProviderType.OPENAI_COMPATIBLE },
                                modifier = Modifier.weight(1f)
                            )
                            SegmentedTab(
                                label = strings.providerGeminiHigh,
                                selected = providerType == LlmProviderType.GEMINI_HIGH_THINKING,
                                onClick = { providerType = LlmProviderType.GEMINI_HIGH_THINKING },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)

                // Endpoints & Credentials
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SectionLabel(strings.sectionEndpoints)

                    CleanMonoInput(
                        label = strings.mcpUrlLabel,
                        value = mcpUrl,
                        onValueChange = { mcpUrl = it; savedBanner = false },
                        placeholder = AgentSettings.DEFAULT_MCP_URL,
                        testTagName = "mcp_url_input"
                    )

                    CleanMonoInput(
                        label = strings.llmBaseUrlLabel,
                        value = llmBaseUrl,
                        onValueChange = { llmBaseUrl = it; savedBanner = false },
                        placeholder = AgentSettings.DEFAULT_LLM_BASE_URL,
                        testTagName = "llm_base_url_input"
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = strings.apiKeyLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            TextField(
                                value = apiKey,
                                onValueChange = { apiKey = it; savedBanner = false },
                                placeholder = {
                                    Text(
                                        strings.apiKeyPlaceholder,
                                        style = MonoCodeStyle,
                                        color = TextMuted
                                    )
                                },
                                singleLine = true,
                                textStyle = MonoCodeStyle.copy(color = TextPrimary),
                                visualTransformation = if (showApiKey) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(onClick = { showApiKey = !showApiKey }) {
                                        Icon(
                                            imageVector = if (showApiKey) {
                                                Icons.Outlined.VisibilityOff
                                            } else {
                                                Icons.Outlined.Visibility
                                            },
                                            contentDescription = null,
                                            tint = TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = cleanFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("api_key_input")
                            )
                        }
                    }

                    CleanMonoInput(
                        label = strings.modelLabel,
                        value = modelName,
                        onValueChange = { modelName = it; savedBanner = false },
                        placeholder = AgentSettings.DEFAULT_MODEL_NAME,
                        testTagName = "model_input"
                    )

                    CleanMonoInput(
                        label = strings.userAgentLabel,
                        value = userAgent,
                        onValueChange = { userAgent = it; savedBanner = false },
                        placeholder = AgentSettings.DEFAULT_USER_AGENT,
                        testTagName = "user_agent_input"
                    )
                }

                HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)

                // Max Steps
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SectionLabel(strings.sectionMaxSteps)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    if (maxSteps > AgentSettings.MIN_STEPS) {
                                        maxSteps--
                                        savedBanner = false
                                    }
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = maxSteps.toString(),
                                style = MonoCodeStyle.copy(color = TextPrimary)
                            )
                            IconButton(
                                onClick = {
                                    if (maxSteps < AgentSettings.MAX_STEPS_LIMIT) {
                                        maxSteps++
                                        savedBanner = false
                                    }
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Slider(
                        value = maxSteps.toFloat(),
                        onValueChange = {
                            maxSteps = it.roundToInt().coerceIn(
                                AgentSettings.MIN_STEPS,
                                AgentSettings.MAX_STEPS_LIMIT
                            )
                            savedBanner = false
                        },
                        valueRange = AgentSettings.MIN_STEPS.toFloat()..AgentSettings.MAX_STEPS_LIMIT.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = AccentIndigo,
                            activeTrackColor = AccentIndigo,
                            inactiveTrackColor = SurfaceElevated
                        )
                    )
                }

                if (savedBanner) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = StatusOnline,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = strings.savedLocally,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusOnline
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = TextMuted
    )
}

@Composable
private fun SimpleStatusLine(label: String, status: ServiceStatus) {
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
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = status.detail ?: status.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.state == ConnectionState.CONNECTED) StatusOnline else TextMuted
                )
            }
        }
    }
}

@Composable
private fun SegmentedTab(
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

@Composable
private fun CleanMonoInput(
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
private fun cleanFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = SurfaceCard,
    unfocusedContainerColor = SurfaceCard,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    cursorColor = AccentIndigo
)
