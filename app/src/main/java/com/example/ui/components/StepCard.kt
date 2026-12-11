package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.AgentStep
import com.example.model.StepStatus
import com.example.model.StepType
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.AccentThinking
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCodeBlock
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun StepCard(
    step: AgentStep,
    modifier: Modifier = Modifier
) {
    when (step.type) {
        StepType.USER_PROMPT -> MinimalUserEntry(step = step, modifier = modifier)
        StepType.THINKING_PLAN -> MinimalThinkingRow(step = step, isPlan = true, modifier = modifier)
        StepType.REASONING -> MinimalThinkingRow(step = step, isPlan = false, modifier = modifier)
        StepType.TOOL_CALL -> MinimalToolRow(step = step, modifier = modifier)
        StepType.ASSISTANT_FINAL -> MinimalAssistantReply(step = step, modifier = modifier)
        StepType.ERROR -> CalmErrorCard(
            title = step.title,
            message = step.errorDetail ?: step.body,
            modifier = modifier
        )
    }
}

@Composable
private fun MinimalUserEntry(
    step: AgentStep,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(AccentIndigo)
        )
        Text(
            text = step.body,
            style = MaterialTheme.typography.titleMedium.copy(
                textDirection = TextDirection.Content
            ),
            color = TextPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 2.dp)
        )
    }
}

@Composable
private fun MinimalThinkingRow(
    step: AgentStep,
    isPlan: Boolean,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    var expanded by rememberSaveable(step.id) { mutableStateOf(isPlan) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 7.dp, horizontal = 4.dp),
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
                        color = AccentThinking
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = if (isPlan) AccentThinking else TextMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Text(
                    text = step.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isPlan) AccentThinking else TextSecondary,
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
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            val content = step.errorDetail ?: step.body
            Text(
                text = content,
                style = MaterialTheme.typography.bodyMedium.copy(
                    textDirection = TextDirection.Content
                ),
                color = if (step.errorDetail != null) StatusError else TextSecondary,
                modifier = Modifier.padding(start = 24.dp, end = 8.dp, top = 2.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun MinimalToolRow(
    step: AgentStep,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    var expanded by rememberSaveable(step.id) { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                when (step.status) {
                    StepStatus.RUNNING -> CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.8.dp,
                        color = StatusWarning
                    )
                    StepStatus.SUCCESS -> Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = StatusOnline,
                        modifier = Modifier.size(15.dp)
                    )
                    StepStatus.ERROR -> Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = StatusError,
                        modifier = Modifier.size(15.dp)
                    )
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = step.toolName ?: step.title,
                        style = MonoCodeStyle.copy(color = TextPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 4.dp, top = 2.dp, bottom = 10.dp),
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
        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)
    }
}

@Composable
private fun MinimalAssistantReply(
    step: AgentStep,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 10.dp)
    ) {
        Text(
            text = step.body,
            style = MaterialTheme.typography.bodyLarge.copy(
                textDirection = TextDirection.Content
            ),
            color = TextPrimary
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            step.durationMs?.let { DurationText(it) }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { clipboard.setText(AnnotatedString(step.body)) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = strings.copiedDesc,
                    tint = TextMuted,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = strings.copyLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
fun CalmErrorCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceCard)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = title,
            tint = StatusError,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(17.dp)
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

@Composable
fun CodePayloadSection(
    label: String,
    payload: String,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current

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
                onClick = { clipboard.setText(AnnotatedString(payload)) },
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = strings.copiedDesc,
                    tint = TextMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceCodeBlock)
                    .padding(10.dp)
                    .horizontalScroll(rememberScrollState())
            ) {
                Text(
                    text = payload,
                    style = MonoCodeStyle.copy(
                        color = TextPrimary,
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
