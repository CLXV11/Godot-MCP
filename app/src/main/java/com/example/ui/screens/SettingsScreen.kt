package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AgentConsoleUiState
import com.example.model.AgentSettings
import com.example.model.ApiKeyDetector
import com.example.model.ApiProtocol
import com.example.model.AppLanguage
import com.example.model.ModelCapabilityInspector
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.localizedMcpSummary
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.AccentIndigoBorder
import com.example.ui.theme.AccentIndigoMuted
import com.example.ui.theme.AccentThinking
import com.example.ui.theme.BgCanvas
import com.example.ui.theme.BorderHairline
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: AgentConsoleUiState,
    onSaveSettings: (AgentSettings) -> Unit,
    onResetDefaults: () -> Unit,
    onTestConnection: () -> Unit,
    onVerifyKey: (AgentSettings, (AgentSettings) -> Unit) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val strings = LocalAppStrings.current
    var mcpUrl by remember(state.settings.mcpUrl) { mutableStateOf(state.settings.mcpUrl) }
    var providerPreset by remember(state.settings.providerPreset) { mutableStateOf(state.settings.providerPreset) }
    var llmBaseUrl by remember(state.settings.llmBaseUrl) { mutableStateOf(state.settings.llmBaseUrl) }
    var apiKey by remember(state.settings.apiKey) { mutableStateOf(state.settings.apiKey) }
    var modelName by remember(state.settings.modelName) { mutableStateOf(state.settings.modelName) }
    var userAgent by remember(state.settings.userAgent) { mutableStateOf(state.settings.userAgent) }
    var maxSteps by remember(state.settings.maxSteps) { mutableIntStateOf(state.settings.maxSteps) }
    var contextWindowTurns by remember(state.settings.contextWindowTurns) {
        mutableIntStateOf(state.settings.contextWindowTurns)
    }
    var maxToolOutputChars by remember(state.settings.maxToolOutputChars) {
        mutableIntStateOf(state.settings.maxToolOutputChars)
    }
    var reasoningEffort by remember(state.settings.reasoningEffort) {
        mutableStateOf(state.settings.reasoningEffort)
    }
    var modelFilter by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var showProviderPicker by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf(false) }
    var lastAutoProbedKey by remember(state.settings.apiKey) {
        mutableStateOf(ApiKeyDetector.firstKeyFromInput(state.settings.apiKey))
    }

    fun currentEditedSettings(): AgentSettings = AgentSettings(
        mcpUrl = mcpUrl,
        providerPreset = providerPreset,
        llmBaseUrl = llmBaseUrl,
        apiKey = apiKey,
        modelName = modelName,
        userAgent = userAgent,
        maxSteps = maxSteps,
        contextWindowTurns = contextWindowTurns,
        maxToolOutputChars = maxToolOutputChars,
        reasoningEffort = reasoningEffort,
        language = state.settings.language
    )

    fun applyResolvedSettings(resolved: AgentSettings) {
        providerPreset = resolved.providerPreset
        llmBaseUrl = resolved.llmBaseUrl
        modelName = resolved.modelName
        savedBanner = false
    }

    val detectedPrefixPreset = remember(apiKey) { ApiKeyDetector.detectExactPreset(apiKey) }
    val parsedKeyCount = remember(apiKey) {
        apiKey.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().count()
    }
    val modelCapabilities = remember(providerPreset, modelName) {
        ModelCapabilityInspector.inspect(
            preset = providerPreset,
            modelId = modelName.ifBlank { providerPreset.defaultModel }
        )
    }

    LaunchedEffect(apiKey) {
        val firstKey = ApiKeyDetector.firstKeyFromInput(apiKey)
        if (firstKey.length >= 20 && firstKey != lastAutoProbedKey) {
            if (detectedPrefixPreset != null && providerPreset != detectedPrefixPreset) {
                providerPreset = detectedPrefixPreset
                llmBaseUrl = detectedPrefixPreset.defaultBaseUrl
                modelName = detectedPrefixPreset.defaultModel
            }
            delay(750)
            lastAutoProbedKey = firstKey
            onVerifyKey(currentEditedSettings()) { resolved ->
                applyResolvedSettings(resolved)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BgCanvas)
    ) {
        // Flush obsidian header with centered title and 38dp circular dark pills
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgCanvas)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            SettingsCircularIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = strings.navigateBackDesc,
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .testTag("settings_back_button")
            )

            Text(
                text = strings.settingsTitle,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = TextPrimary,
                modifier = Modifier.align(Alignment.Center)
            )

            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingsCircularIconButton(
                    icon = Icons.Outlined.RestartAlt,
                    contentDescription = strings.resetDefaults,
                    tint = TextSecondary,
                    onClick = {
                        onResetDefaults()
                        savedBanner = false
                    },
                    modifier = Modifier.testTag("reset_defaults_button")
                )
                SettingsCircularIconButton(
                    icon = Icons.Outlined.Check,
                    contentDescription = strings.saveSettings,
                    tint = AccentIndigo,
                    containerColor = AccentIndigoMuted,
                    onClick = {
                        onSaveSettings(currentEditedSettings())
                        savedBanner = true
                    },
                    modifier = Modifier.testTag("save_settings_button")
                )
            }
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
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Language Card
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(strings.sectionLanguage)
                    GroupedSettingsCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Language,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = strings.sectionLanguage,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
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

                // Connection & Provider Card
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(strings.sectionConnection)
                    GroupedSettingsCard {
                        SelectedProviderRow(
                            selectedPreset = providerPreset,
                            activeModelName = modelName,
                            onClick = { showProviderPicker = true }
                        )
                        if (providerPreset.protocol == ApiProtocol.GEMINI_HIGH_THINKING) {
                            Text(
                                text = strings.firebaseModeActiveHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = AccentThinking
                            )
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)

                        val mcpSummary = strings.localizedMcpSummary(
                            state = state.mcpStatus.state,
                            toolsCount = state.availableTools.size,
                            rawSummary = state.mcpStatus.summary
                        )
                        SimpleStatusLine(
                            label = strings.godotMcpLabel,
                            status = state.mcpStatus.copy(summary = mcpSummary),
                            icon = Icons.Outlined.Terminal
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)
                        SimpleStatusLine(
                            label = strings.llmApiLabel,
                            status = state.llmStatus,
                            icon = Icons.Outlined.Hub
                        )
                        state.latestRateLimit?.remainingRequests?.let { rem ->
                            Text(
                                text = strings.rateLimitRemaining(rem),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }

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
                            border = BorderStroke(0.75.dp, BorderHairline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("test_connection_button")
                        ) {
                            if (state.isTestingConnection) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = AccentIndigo
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.WifiTethering,
                                    contentDescription = null,
                                    tint = AccentIndigo,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (state.isTestingConnection) strings.testingLabel else strings.testConnection,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                // Credentials & Endpoints Card
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(strings.sectionEndpoints)
                    GroupedSettingsCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.apiKeyLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextMuted
                                )
                                if (parsedKeyCount > 1) {
                                    Text(
                                        text = strings.keysCountBadge(parsedKeyCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AccentIndigo
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    lastAutoProbedKey = ApiKeyDetector.firstKeyFromInput(apiKey)
                                    onVerifyKey(currentEditedSettings()) { resolved ->
                                        applyResolvedSettings(resolved)
                                    }
                                },
                                enabled = !state.isVerifyingKey,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentIndigoMuted,
                                    contentColor = TextPrimary
                                ),
                                border = BorderStroke(0.75.dp, AccentIndigoBorder),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("verify_key_button")
                            ) {
                                if (state.isVerifyingKey) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 2.dp,
                                        color = AccentIndigo
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.VerifiedUser,
                                        contentDescription = null,
                                        tint = AccentIndigo,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (state.isVerifyingKey) {
                                        strings.verifyingKeyLabel
                                    } else {
                                        strings.verifyKeyAndModels
                                    },
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }

                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            TextField(
                                value = apiKey,
                                onValueChange = {
                                    apiKey = it
                                    savedBanner = false
                                    val detected = ApiKeyDetector.detectExactPreset(it)
                                    if (detected != null && providerPreset != detected) {
                                        providerPreset = detected
                                        llmBaseUrl = detected.defaultBaseUrl
                                        modelName = detected.defaultModel
                                    }
                                },
                                placeholder = {
                                    Text(
                                        strings.apiKeyPlaceholder,
                                        style = MonoCodeStyle,
                                        color = TextMuted
                                    )
                                },
                                singleLine = false,
                                minLines = 1,
                                maxLines = 4,
                                textStyle = MonoCodeStyle.copy(color = TextPrimary),
                                visualTransformation = if (showApiKey) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(
                                        onClick = { showApiKey = !showApiKey },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = if (showApiKey) {
                                                Icons.Outlined.VisibilityOff
                                            } else {
                                                Icons.Outlined.Visibility
                                            },
                                            contentDescription = strings.toggleApiKeyVisibilityDesc,
                                            tint = TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = cleanFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("api_key_input")
                            )
                        }

                        Text(
                            text = strings.apiKeysHelper,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )

                        if (detectedPrefixPreset != null) {
                            Text(
                                text = strings.detectedKeyFormat(detectedPrefixPreset.displayName),
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusOnline
                            )
                        }

                        state.keyVerificationStatus?.let { result ->
                            KeyVerificationBanner(result = result)
                        }

                        if (state.discoveredModels.isNotEmpty()) {
                            DiscoveredModelsPicker(
                                models = state.discoveredModels,
                                selectedModelId = modelName,
                                filterText = modelFilter,
                                onFilterChange = { modelFilter = it },
                                onSelectModel = { picked ->
                                    modelName = picked
                                    savedBanner = false
                                    onSaveSettings(currentEditedSettings().copy(modelName = picked))
                                }
                            )
                        } else if (providerPreset.requiresApiKey) {
                            Text(
                                text = strings.noModelsDiscoveredHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }

                        CleanMonoInput(
                            label = strings.modelLabel,
                            value = modelName,
                            onValueChange = { modelName = it; savedBanner = false },
                            placeholder = providerPreset.defaultModel,
                            testTagName = "model_input"
                        )

                        if (providerPreset.protocol != ApiProtocol.GEMINI_HIGH_THINKING) {
                            CleanMonoInput(
                                label = strings.llmBaseUrlLabel,
                                value = llmBaseUrl,
                                onValueChange = { llmBaseUrl = it; savedBanner = false },
                                placeholder = providerPreset.defaultBaseUrl.ifBlank { AgentSettings.DEFAULT_LLM_BASE_URL },
                                testTagName = "llm_base_url_input"
                            )
                        }

                        CleanMonoInput(
                            label = strings.mcpUrlLabel,
                            value = mcpUrl,
                            onValueChange = { mcpUrl = it; savedBanner = false },
                            placeholder = AgentSettings.DEFAULT_MCP_URL,
                            testTagName = "mcp_url_input"
                        )

                        CleanMonoInput(
                            label = strings.userAgentLabel,
                            value = userAgent,
                            onValueChange = { userAgent = it; savedBanner = false },
                            placeholder = AgentSettings.DEFAULT_USER_AGENT,
                            testTagName = "user_agent_input"
                        )
                    }
                }

                // Context Budget & Reasoning Effort Card
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(strings.sectionContextBudget)
                    GroupedSettingsCard {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = strings.contextTurnsLabel(contextWindowTurns),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = strings.contextTurnsDesc,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Slider(
                                value = contextWindowTurns.toFloat(),
                                onValueChange = {
                                    contextWindowTurns = it.roundToInt().coerceIn(
                                        AgentSettings.MIN_CONTEXT_TURNS,
                                        AgentSettings.MAX_CONTEXT_TURNS
                                    )
                                    savedBanner = false
                                },
                                valueRange = AgentSettings.MIN_CONTEXT_TURNS.toFloat()..AgentSettings.MAX_CONTEXT_TURNS.toFloat(),
                                steps = AgentSettings.MAX_CONTEXT_TURNS - AgentSettings.MIN_CONTEXT_TURNS - 1,
                                colors = SliderDefaults.colors(
                                    thumbColor = AccentIndigo,
                                    activeTrackColor = AccentIndigo,
                                    inactiveTrackColor = SurfaceElevated
                                ),
                                modifier = Modifier.testTag("context_window_turns_slider")
                            )
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = strings.toolOutputLimitLabel(maxToolOutputChars),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = strings.toolOutputLimitDesc,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Slider(
                                value = maxToolOutputChars.toFloat(),
                                onValueChange = { raw ->
                                    val stepped = ((raw / 500f).roundToInt() * 500)
                                    maxToolOutputChars = stepped.coerceIn(
                                        AgentSettings.MIN_TOOL_OUTPUT_CHARS,
                                        AgentSettings.MAX_TOOL_OUTPUT_CHARS_LIMIT
                                    )
                                    savedBanner = false
                                },
                                valueRange = AgentSettings.MIN_TOOL_OUTPUT_CHARS.toFloat()..AgentSettings.MAX_TOOL_OUTPUT_CHARS_LIMIT.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = AccentIndigo,
                                    activeTrackColor = AccentIndigo,
                                    inactiveTrackColor = SurfaceElevated
                                ),
                                modifier = Modifier.testTag("tool_output_limit_slider")
                            )
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)

                        if (modelCapabilities.hasAdjustableThinkingOrEffort) {
                            ReasoningEffortSelector(
                                selectedEffort = reasoningEffort,
                                capabilities = modelCapabilities,
                                onSelectEffort = { chosen ->
                                    reasoningEffort = chosen
                                    savedBanner = false
                                }
                            )
                        } else {
                            Text(
                                text = strings.reasoningNotConfigurableHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }

                // Max Steps Card
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(strings.sectionMaxSteps)
                    GroupedSettingsCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = strings.sectionMaxSteps,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                SettingsCircularIconButton(
                                    icon = Icons.Outlined.Remove,
                                    contentDescription = strings.decreaseMaxStepsDesc,
                                    tint = TextSecondary,
                                    onClick = {
                                        if (maxSteps > AgentSettings.MIN_STEPS) {
                                            maxSteps--
                                            savedBanner = false
                                        }
                                    }
                                )
                                Text(
                                    text = maxSteps.toString(),
                                    style = MonoCodeStyle.copy(color = TextPrimary),
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )
                                SettingsCircularIconButton(
                                    icon = Icons.Outlined.Add,
                                    contentDescription = strings.increaseMaxStepsDesc,
                                    tint = TextSecondary,
                                    onClick = {
                                        if (maxSteps < AgentSettings.MAX_STEPS_LIMIT) {
                                            maxSteps++
                                            savedBanner = false
                                        }
                                    }
                                )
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
                }

                if (savedBanner) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 6.dp)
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

    if (showProviderPicker) {
        ProviderPickerModalSheet(
            selectedPreset = providerPreset,
            onSelectPreset = { preset ->
                providerPreset = preset
                llmBaseUrl = preset.defaultBaseUrl
                modelName = preset.defaultModel
                savedBanner = false
            },
            onDismiss = { showProviderPicker = false }
        )
    }
}
