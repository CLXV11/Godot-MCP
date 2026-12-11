package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.AgentConsoleUiState
import com.example.model.AgentRunStatus
import com.example.model.ApiProtocol
import com.example.model.LlmProviderPreset
import com.example.ui.components.AgentTopBar
import com.example.ui.components.StepCard
import com.example.ui.components.ToolsPanelContent
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.runStatusLabel
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.AccentThinking
import com.example.ui.theme.BgCanvas
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceSidebar
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentConsoleScreen(
    state: AgentConsoleUiState,
    onRunPrompt: (String) -> Unit,
    onStopAgent: () -> Unit,
    onClearConsole: () -> Unit,
    onRefreshTools: () -> Unit,
    onToggleDeepPlan: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    var promptText by rememberSaveable { mutableStateOf("") }
    var showToolsSheet by rememberSaveable { mutableStateOf(false) }
    var pendingPromptForPermission by rememberSaveable { mutableStateOf<String?>(null) }
    var hasRequestedNotifications by rememberSaveable { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingPromptForPermission?.let { queued ->
            pendingPromptForPermission = null
            onRunPrompt(queued)
        }
    }

    val dispatchPrompt: (String) -> Unit = { prompt ->
        val shouldRequestNotification = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasRequestedNotifications &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        if (shouldRequestNotification) {
            hasRequestedNotifications = true
            pendingPromptForPermission = prompt
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onRunPrompt(prompt)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(BgCanvas)
    ) {
        val isWideLayout = maxWidth >= 720.dp

        Column(modifier = Modifier.fillMaxSize()) {
            AgentTopBar(
                mcpStatus = state.mcpStatus,
                llmStatus = state.llmStatus,
                toolsCount = state.availableTools.size,
                showToolsAction = !isWideLayout,
                onMcpPillClick = {
                    if (!isWideLayout) showToolsSheet = true
                    onRefreshTools()
                },
                onLlmPillClick = onOpenSettings,
                onOpenTools = { showToolsSheet = true },
                onOpenSettings = onOpenSettings
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (isWideLayout) {
                    Surface(
                        color = SurfaceSidebar,
                        modifier = Modifier
                            .width(290.dp)
                            .fillMaxHeight()
                    ) {
                        ToolsPanelContent(
                            mcpUrl = state.settings.mcpUrl,
                            tools = state.availableTools,
                            isFetching = state.isFetchingTools,
                            errorMessage = state.toolsError,
                            onRefreshTools = onRefreshTools
                        )
                    }
                    VerticalDivider(thickness = 1.dp, color = BorderSubtle)
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 780.dp)
                            .fillMaxWidth()
                    ) {
                        if (state.steps.isNotEmpty()) {
                            MinimalRunStatusLine(
                                state = state,
                                onClear = onClearConsole
                            )
                        }

                        if (state.steps.isEmpty()) {
                            MinimalEmptyState(
                                state = state,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            val listState = rememberLazyListState()
                            LaunchedEffect(state.steps.size) {
                                if (state.steps.isNotEmpty()) {
                                    listState.animateScrollToItem(state.steps.lastIndex)
                                }
                            }
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                items(state.steps, key = { it.id }) { step ->
                                    StepCard(step = step)
                                }
                            }
                        }
                    }

                    MinimalInputDock(
                        promptText = promptText,
                        onPromptChange = { promptText = it },
                        isRunning = state.runStatus == AgentRunStatus.RUNNING,
                        useDeepPlan = state.useDeepThinkingBeforeRun,
                        providerPreset = state.settings.providerPreset,
                        onToggleDeepPlan = { onToggleDeepPlan(!state.useDeepThinkingBeforeRun) },
                        onSend = {
                            val text = promptText.trim()
                            if (text.isNotEmpty()) {
                                promptText = ""
                                dispatchPrompt(text)
                            }
                        },
                        onStop = onStopAgent
                    )
                }
            }
        }

        if (showToolsSheet && !isWideLayout) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showToolsSheet = false },
                sheetState = sheetState,
                containerColor = SurfaceSidebar,
                contentColor = TextPrimary
            ) {
                ToolsPanelContent(
                    mcpUrl = state.settings.mcpUrl,
                    tools = state.availableTools,
                    isFetching = state.isFetchingTools,
                    errorMessage = state.toolsError,
                    onRefreshTools = onRefreshTools,
                    modifier = Modifier.height(500.dp)
                )
            }
        }
    }
}

@Composable
private fun MinimalRunStatusLine(
    state: AgentConsoleUiState,
    onClear: () -> Unit
) {
    val strings = LocalAppStrings.current
    val label = strings.runStatusLabel(state.runStatus, state.currentStepIndex, state.settings.maxSteps)
    val color = when (state.runStatus) {
        AgentRunStatus.IDLE -> TextMuted
        AgentRunStatus.RUNNING -> StatusWarning
        AgentRunStatus.COMPLETED -> StatusOnline
        AgentRunStatus.MAX_STEPS_REACHED -> StatusWarning
        AgentRunStatus.ERROR -> StatusError
        AgentRunStatus.STOPPED -> TextMuted
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val usage = state.sessionTokenUsage
            if (usage.totalTokens > 0) {
                Text(
                    text = strings.tokenUsageSummary(usage.inputTokens, usage.outputTokens),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1
                )
            }
            val totalKeys = state.settings.parsedApiKeys().size
            if (totalKeys > 1) {
                val safeIndex = (state.activeKeyIndex % totalKeys) + 1
                Text(
                    text = strings.activeKeyBadge(safeIndex, totalKeys),
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentIndigo,
                    maxLines = 1
                )
            }
        }

        if (state.runStatus != AgentRunStatus.RUNNING) {
            IconButton(
                onClick = onClear,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("clear_console_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = strings.clearConsoleDesc,
                    tint = TextMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun MinimalEmptyState(
    state: AgentConsoleUiState,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val providerEndpointLabel = when (state.settings.providerPreset.protocol) {
        ApiProtocol.GEMINI_HIGH_THINKING -> strings.providerGeminiHigh
        ApiProtocol.OPENAI_COMPATIBLE,
        ApiProtocol.ANTHROPIC_MESSAGES ->
            "${state.settings.providerPreset.displayName} · ${state.settings.modelName}"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = strings.agentHeading,
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = "${state.settings.mcpUrl}  →  $providerEndpointLabel",
                style = MonoCodeStyle.copy(color = TextMuted),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MinimalInputDock(
    promptText: String,
    onPromptChange: (String) -> Unit,
    isRunning: Boolean,
    useDeepPlan: Boolean,
    providerPreset: LlmProviderPreset,
    onToggleDeepPlan: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isBuiltInGemini = providerPreset.protocol == ApiProtocol.GEMINI_HIGH_THINKING
    val thinkingActive = useDeepPlan || isBuiltInGemini

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCanvas)
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            modifier = Modifier
                .widthIn(max = 780.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(
                    onClick = {
                        if (!isBuiltInGemini) {
                            onToggleDeepPlan()
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("high_thinking_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = if (thinkingActive) {
                            strings.highThinkingActiveDesc
                        } else {
                            strings.highThinkingEnableDesc
                        },
                        tint = if (thinkingActive) AccentThinking else TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }

                TextField(
                    value = promptText,
                    onValueChange = onPromptChange,
                    placeholder = {
                        Text(
                            text = strings.promptPlaceholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = TextPrimary,
                        textDirection = TextDirection.Content
                    ),
                    maxLines = 5,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = AccentIndigo
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (!isRunning && promptText.isNotBlank()) onSend()
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("prompt_input")
                )

                val canAct = isRunning || promptText.isNotBlank()
                IconButton(
                    onClick = { if (isRunning) onStop() else onSend() },
                    enabled = canAct,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("send_stop_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isRunning -> StatusError
                                    canAct -> AccentIndigo
                                    else -> SurfaceElevated
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isRunning) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.Send,
                            contentDescription = if (isRunning) {
                                strings.stopAgentDesc
                            } else {
                                strings.sendPromptDesc
                            },
                            tint = if (canAct) TextPrimary else TextMuted,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}
