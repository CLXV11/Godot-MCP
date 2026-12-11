package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.AttachmentProcessor
import com.example.model.AgentStep
import com.example.model.ChatAttachment
import com.example.model.StepStatus
import com.example.model.StepType
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.BorderHairline
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorBg
import com.example.ui.theme.StatusErrorBorder
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusOnlineBg
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningBg
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCodeBlock
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnConsole
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun StepCard(
    step: AgentStep,
    isAgentRunning: Boolean = false,
    onEditPrompt: (AgentStep) -> Unit = {},
    modifier: Modifier = Modifier
) {
    when (step.type) {
        StepType.USER_PROMPT -> UserMessageBubble(
            step = step,
            editEnabled = !isAgentRunning,
            onEdit = { onEditPrompt(step) },
            modifier = modifier
        )
        StepType.THINKING_PLAN -> ReasoningStepCard(step = step, isPlan = true, modifier = modifier)
        StepType.REASONING -> ReasoningStepCard(step = step, isPlan = false, modifier = modifier)
        StepType.TOOL_CALL -> ToolExecutionCard(step = step, modifier = modifier)
        StepType.ASSISTANT_FINAL -> AssistantReplyCard(step = step, modifier = modifier)
        StepType.ERROR -> CalmErrorCard(
            title = step.title,
            message = step.errorDetail ?: step.body,
            modifier = modifier
        )
    }
}

@Composable
private fun UserMessageBubble(
    step: AgentStep,
    editEnabled: Boolean,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = SurfaceElevated,
            border = BorderStroke(0.75.dp, BorderSubtle),
            modifier = Modifier.widthIn(max = 560.dp)
        ) {
            Column(
                modifier = Modifier.padding(start = 15.dp, end = 12.dp, top = 11.dp, bottom = 5.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (step.attachments.isNotEmpty()) {
                    BubbleAttachmentsStrip(attachments = step.attachments)
                }

                Text(
                    text = step.body,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        textDirection = TextDirection.Content
                    ),
                    color = TextPrimary,
                    modifier = Modifier.padding(end = 3.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                clipboard.setText(AnnotatedString(step.body))
                                copied = true
                            }
                            .minimumInteractiveComponentSize()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("copy_user_bubble_${step.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = strings.copiedDesc,
                            tint = if (copied) StatusOnline else TextMuted,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (copied) strings.copiedLabel else strings.copyLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copied) StatusOnline else TextSecondary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = editEnabled, onClick = onEdit)
                            .minimumInteractiveComponentSize()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("edit_user_bubble_${step.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = strings.editMessageDesc,
                            tint = if (editEnabled) AccentIndigo else TextMuted,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = strings.editLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (editEnabled) AccentIndigo else TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BubbleAttachmentsStrip(attachments: List<ChatAttachment>) {
    val images = attachments.filter { it.isImage }
    val files = attachments.filter { !it.isImage }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (images.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                images.forEach { img ->
                    val bitmap by produceState<Bitmap?>(initialValue = null, img.localPath) {
                        value = withContext(Dispatchers.IO) {
                            AttachmentProcessor.decodeSampledBitmap(img.localPath, 240)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceCard,
                        modifier = Modifier.size(72.dp)
                    ) {
                        val bmp = bitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = img.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(72.dp)
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = img.name.take(8),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
        if (files.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                files.forEach { file ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceCard
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.InsertDriveFile,
                                contentDescription = null,
                                tint = AccentIndigo,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${file.name} · ${file.formattedSize()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReasoningStepCard(
    step: AgentStep,
    isPlan: Boolean,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    var expanded by rememberSaveable(step.id) { mutableStateOf(isPlan) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceCard,
        border = BorderStroke(0.75.dp, BorderSubtle),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (step.status == StepStatus.RUNNING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.6.dp,
                            color = AccentIndigo
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Notes,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    step.durationMs?.let { DurationText(it) }
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expanded) strings.hideDetailsDesc else strings.showDetailsDesc,
                        tint = TextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                val content = step.errorDetail ?: step.body
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodySmall.copy(
                        textDirection = TextDirection.Content
                    ),
                    color = if (step.errorDetail != null) StatusError else TextSecondary,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun ToolExecutionCard(
    step: AgentStep,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    var expanded by rememberSaveable(step.id) { mutableStateOf(step.status == StepStatus.ERROR) }

    val (badgeText, badgeFg, badgeBg) = when (step.status) {
        StepStatus.RUNNING -> Triple(strings.statusBadgeRunning, StatusWarning, StatusWarningBg)
        StepStatus.SUCCESS -> Triple(strings.statusBadgeDone, StatusOnline, StatusOnlineBg)
        StepStatus.ERROR -> Triple(strings.statusBadgeError, StatusError, StatusErrorBg)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceCard,
        border = BorderStroke(
            0.75.dp,
            if (step.status == StepStatus.ERROR) StatusErrorBorder else BorderSubtle
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (step.status == StepStatus.RUNNING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.6.dp,
                            color = StatusWarning
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(badgeFg)
                        )
                    }

                    Icon(
                        imageVector = Icons.Outlined.Terminal,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(14.dp)
                    )

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = step.toolName ?: step.title,
                            style = MonoCodeStyle.copy(color = TextPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    step.durationMs?.let { DurationText(it) }
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expanded) strings.hideDetailsDesc else strings.showDetailsDesc,
                        tint = TextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!step.argumentsJson.isNullOrBlank()) {
                        CodePayloadSection(
                            label = strings.argsLabel,
                            payload = step.argumentsJson
                        )
                    }
                    when {
                        !step.errorDetail.isNullOrBlank() -> {
                            CalmErrorCard(
                                title = strings.toolErrorTitle,
                                message = step.errorDetail
                            )
                        }
                        !step.resultJson.isNullOrBlank() -> {
                            CodePayloadSection(
                                label = strings.resultLabel,
                                payload = step.resultJson
                            )
                        }
                        step.body.isNotBlank() -> {
                            CodePayloadSection(
                                label = strings.outputLabel,
                                payload = step.body
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantReplyCard(
    step: AgentStep,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    val isErrorAbort = step.status == StepStatus.ERROR
    if (isErrorAbort) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = StatusErrorBg,
            border = BorderStroke(0.75.dp, StatusErrorBorder),
            modifier = modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = StatusError,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = step.title.ifBlank { strings.agentErrorTitle },
                        style = MaterialTheme.typography.titleSmall,
                        color = StatusError
                    )
                }

                Text(
                    text = step.body,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        textDirection = TextDirection.Content
                    ),
                    color = TextPrimary
                )

                AssistantReplyFooter(
                    durationMs = step.durationMs,
                    copied = copied,
                    onCopy = {
                        clipboard.setText(AnnotatedString(step.body))
                        copied = true
                    }
                )
            }
        }
    } else {
        // Editorial unboxed DeepSeek-style assistant reply directly on obsidian canvas
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = step.body,
                style = MaterialTheme.typography.bodyLarge.copy(
                    textDirection = TextDirection.Content
                ),
                color = TextPrimary
            )

            AssistantReplyFooter(
                durationMs = step.durationMs,
                copied = copied,
                onCopy = {
                    clipboard.setText(AnnotatedString(step.body))
                    copied = true
                }
            )
        }
    }
}

@Composable
private fun AssistantReplyFooter(
    durationMs: Long?,
    copied: Boolean,
    onCopy: () -> Unit
) {
    val strings = LocalAppStrings.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onCopy)
                .minimumInteractiveComponentSize()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                contentDescription = strings.copiedDesc,
                tint = if (copied) StatusOnline else TextMuted,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (copied) strings.copiedLabel else strings.copyLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (copied) StatusOnline else TextMuted
            )
        }

        durationMs?.let { DurationText(it) }
    }
}

@Composable
fun CalmErrorCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StatusErrorBg,
        border = BorderStroke(0.75.dp, StatusErrorBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = title,
                tint = StatusError,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = StatusError
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall.copy(
                        textDirection = TextDirection.Content
                    ),
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
fun CodePayloadSection(
    label: String,
    payload: String,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted
            )
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(payload))
                    copied = true
                },
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = strings.copiedDesc,
                    tint = if (copied) StatusOnline else TextMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceCodeBlock)
                    .padding(10.dp)
                    .horizontalScroll(rememberScrollState())
            ) {
                Text(
                    text = payload,
                    style = MonoCodeStyle.copy(
                        color = TextOnConsole,
                        textDirection = TextDirection.Ltr
                    )
                )
            }
        }
    }
}

@Composable
private fun DurationText(durationMs: Long) {
    val formatted = if (durationMs < 1000) {
        "${durationMs}ms"
    } else {
        String.format(java.util.Locale.US, "%.1fs", durationMs / 1000.0)
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text = formatted,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}
