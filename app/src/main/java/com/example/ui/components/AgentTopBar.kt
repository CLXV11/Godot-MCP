package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ConnectionState
import com.example.model.ServiceStatus
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.localizedMcpSummary
import com.example.ui.theme.BgCanvas
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AgentTopBar(
    mcpStatus: ServiceStatus,
    llmStatus: ServiceStatus,
    toolsCount: Int,
    showToolsAction: Boolean,
    showNewChatAction: Boolean = false,
    onOpenDrawer: () -> Unit,
    onNewChat: () -> Unit = {},
    onMcpPillClick: () -> Unit,
    onLlmPillClick: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val mcpLabel = strings.localizedMcpSummary(
        state = mcpStatus.state,
        toolsCount = toolsCount,
        rawSummary = mcpStatus.summary
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(BgCanvas)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(
            onClick = onOpenDrawer,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .semantics { contentDescription = strings.openDrawerDesc }
                .testTag("open_drawer_button")
        ) {
            MinimalDrawerBarsIcon(
                tint = TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MinimalStatusPill(
                state = mcpStatus.state,
                label = mcpLabel,
                onClick = onMcpPillClick,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .testTag("mcp_status_pill")
            )
            MinimalStatusPill(
                state = llmStatus.state,
                label = llmStatus.summary,
                onClick = onLlmPillClick,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .testTag("llm_status_pill")
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (showNewChatAction) {
                IconButton(
                    onClick = onNewChat,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("new_chat_top_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddComment,
                        contentDescription = strings.newChatLabel,
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (showToolsAction) {
                IconButton(
                    onClick = onOpenTools,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("open_tools_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Build,
                        contentDescription = strings.openToolsDesc,
                        tint = TextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("open_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = strings.openSettingsDesc,
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun MinimalDrawerBarsIcon(
    tint: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 2.dp.toPx()
        val topY = size.height * 0.32f
        val bottomY = size.height * 0.68f
        drawLine(
            color = tint,
            start = Offset(0f, topY),
            end = Offset(size.width, topY),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(0f, bottomY),
            end = Offset(size.width * 0.62f, bottomY),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun MinimalStatusPill(
    state: ConnectionState,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor = when (state) {
        ConnectionState.CONNECTED -> StatusOnline
        ConnectionState.CHECKING -> StatusWarning
        ConnectionState.ERROR -> StatusError
        ConnectionState.UNKNOWN -> TextMuted
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = SurfaceCard,
        border = BorderStroke(0.75.dp, BorderSubtle),
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state == ConnectionState.CHECKING) {
                CircularProgressIndicator(
                    modifier = Modifier.size(8.dp),
                    strokeWidth = 1.5.dp,
                    color = dotColor
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
