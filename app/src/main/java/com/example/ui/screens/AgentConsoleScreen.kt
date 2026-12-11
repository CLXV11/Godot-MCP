package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.model.AgentConsoleUiState
import com.example.model.AgentRunStatus
import com.example.model.AgentStep
import com.example.model.ApiProtocol
import com.example.model.AttachmentLimits
import com.example.ui.components.AgentInputDock
import com.example.ui.components.AgentTopBar
import com.example.ui.components.ChatHistoryDrawerSheet
import com.example.ui.components.EditPromptDialog
import com.example.ui.components.StepCard
import com.example.ui.components.ToolsPanelContent
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.runStatusLabel
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.AccentIndigoMuted
import com.example.ui.theme.BgCanvas
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.SurfaceSidebar
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentConsoleScreen(
    state: AgentConsoleUiState,
    onRunPrompt: (String) -> Unit,
    onStopAgent: () -> Unit,
    onClearConsole: () -> Unit,
    onRefreshTools: () -> Unit,
    onOpenSettings: () -> Unit,
    onNewChat: () -> Unit,
    onSelectSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onAddImages: (List<Uri>) -> Unit,
    onAddFiles: (List<Uri>) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onDismissAttachmentNotice: () -> Unit,
    onEditAndResend: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    var promptText by rememberSaveable { mutableStateOf("") }
    var showToolsSheet by rememberSaveable { mutableStateOf(false) }
    var pendingPromptForPermission by rememberSaveable { mutableStateOf<String?>(null) }
    var hasRequestedNotifications by rememberSaveable { mutableStateOf(false) }
    var editingStep by remember { mutableStateOf<AgentStep?>(null) }

    val activeModelSummary = remember(state.settings) {
        when (state.settings.providerPreset.protocol) {
            ApiProtocol.GEMINI_HIGH_THINKING -> strings.providerGeminiHigh
            ApiProtocol.OPENAI_COMPATIBLE,
            ApiProtocol.ANTHROPIC_MESSAGES ->
                "${state.settings.providerPreset.displayName} · ${state.settings.modelName}"
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingPromptForPermission?.let { queued ->
            pendingPromptForPermission = null
            onRunPrompt(queued)
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(AttachmentLimits.MAX_IMAGES_PER_MESSAGE)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAddImages(uris)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAddFiles(uris)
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

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ChatHistoryDrawerSheet(
                sessions = state.sessions,
                activeSessionId = state.activeSessionId,
                activeModelSummary = activeModelSummary,
                onNewChat = {
                    scope.launch { drawerState.close() }
                    onNewChat()
                },
                onSelectSession = { sessionId ->
                    scope.launch { drawerState.close() }
                    onSelectSession(sessionId)
                },
                onDeleteSession = onDeleteSession,
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                }
            )
        },
        modifier = modifier
    ) {
        BoxWithConstraints(
            modifier = Modifier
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
                    showNewChatAction = state.steps.isNotEmpty(),
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onNewChat = onNewChat,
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
                        VerticalDivider(thickness = 0.5.dp, color = BorderSubtle)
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
                                RunStatusLine(
                                    state = state,
                                    onClear = onClearConsole
                                )
                            }

                            if (state.steps.isEmpty()) {
                                ConsoleEmptyState(
                                    providerLabel = activeModelSummary,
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
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                ) {
                                    items(state.steps, key = { it.id }) { step ->
                                        StepCard(
                                            step = step,
                                            isAgentRunning = state.runStatus == AgentRunStatus.RUNNING,
                                            onEditPrompt = { editingStep = it }
                                        )
                                    }
                                }
                            }
                        }

                        AgentInputDock(
                            promptText = promptText,
                            onPromptChange = { promptText = it },
                            isRunning = state.runStatus == AgentRunStatus.RUNNING,
                            draftAttachments = state.draftAttachments,
                            isProcessingAttachments = state.isProcessingAttachments,
                            attachmentNotice = state.attachmentNotice,
                            mcpConnectionState = state.mcpStatus.state,
                            mcpSummary = state.mcpStatus.summary,
                            toolsCount = state.availableTools.size,
                            onOpenTools = {
                                if (!isWideLayout) showToolsSheet = true
                                onRefreshTools()
                            },
                            onPickImages = {
                                imagePickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onPickFiles = {
                                filePickerLauncher.launch(arrayOf("*/*"))
                            },
                            onRemoveAttachment = onRemoveAttachment,
                            onDismissNotice = onDismissAttachmentNotice,
                            onSend = {
                                val text = promptText.trim()
                                if (text.isNotEmpty() || state.draftAttachments.isNotEmpty()) {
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
                    contentColor = TextPrimary,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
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

    editingStep?.let { targetStep ->
        EditPromptDialog(
            initialText = targetStep.body,
            onDismiss = { editingStep = null },
            onConfirm = { updatedText ->
                editingStep = null
                onEditAndResend(targetStep.id, updatedText)
            }
        )
    }
}

@Composable
private fun RunStatusLine(
    state: AgentConsoleUiState,
    onClear: () -> Unit
) {
    val strings = LocalAppStrings.current
    val label = strings.runStatusLabel(state.runStatus, state.currentStepIndex, state.settings.maxSteps)
    val dotColor = when (state.runStatus) {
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
            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = dotColor,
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
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ConsoleEmptyState(
    providerLabel: String,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AccentIndigoMuted),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Terminal,
                contentDescription = null,
                tint = AccentIndigo,
                modifier = Modifier.size(26.dp)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = strings.agentHeading,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = TextPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = providerLabel,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
