package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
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
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AgentTopBar(
    mcpStatus: ServiceStatus,
    llmStatus: ServiceStatus,
    toolsCount: Int,
    showToolsAction: Boolean,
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(BgCanvas)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = strings.appTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    InlineStatusDot(
                        state = mcpStatus.state,
                        label = mcpLabel,
                        onClick = onMcpPillClick,
                        modifier = Modifier.testTag("mcp_status_pill")
                    )
                    InlineStatusDot(
                        state = llmStatus.state,
                        label = llmStatus.summary,
                        onClick = onLlmPillClick,
                        modifier = Modifier.testTag("llm_status_pill")
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showToolsAction) {
                    IconButton(
                        onClick = onOpenTools,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_tools_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Extension,
                            contentDescription = strings.openToolsDesc,
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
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
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = strings.openSettingsDesc,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
    }
}

@Composable
private fun InlineStatusDot(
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

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp, horizontal = 2.dp),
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
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
