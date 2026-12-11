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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AttachmentProcessor
import com.example.model.AttachmentLimits
import com.example.model.ChatAttachment
import com.example.model.ConnectionState
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.localizedMcpSummary
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.AccentIndigoBorder
import com.example.ui.theme.AccentIndigoMuted
import com.example.ui.theme.BgCanvas
import com.example.ui.theme.BorderHairline
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningBg
import com.example.ui.theme.StatusWarningBorder
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceSidebar
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnBlue
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AgentInputDock(
    promptText: String,
    onPromptChange: (String) -> Unit,
    isRunning: Boolean,
    draftAttachments: List<ChatAttachment>,
    isProcessingAttachments: Boolean,
    attachmentNotice: String?,
    mcpConnectionState: ConnectionState = ConnectionState.UNKNOWN,
    mcpSummary: String = "",
    toolsCount: Int = 0,
    onOpenTools: () -> Unit = {},
    onPickImages: () -> Unit,
    onPickFiles: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onDismissNotice: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val imageCount = draftAttachments.count { it.isImage }
    val fileCount = draftAttachments.count { !it.isImage }
    var showAttachMenu by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(BgCanvas)
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 780.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimatedVisibility(visible = !attachmentNotice.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StatusWarningBg,
                    border = BorderStroke(0.75.dp, StatusWarningBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = StatusWarning,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = attachmentNotice.orEmpty(),
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissNotice,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = strings.dismissNoticeDesc,
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Two-row rounded-26dp matte composer card
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = SurfaceCard,
                border = BorderStroke(0.75.dp, BorderHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (draftAttachments.isNotEmpty() || isProcessingAttachments) {
                        DraftAttachmentsBar(
                            attachments = draftAttachments,
                            isProcessing = isProcessingAttachments,
                            imageCount = imageCount,
                            fileCount = fileCount,
                            onRemoveAttachment = onRemoveAttachment
                        )
                    }

                    // Top Row: Borderless prompt input
                    TextField(
                        value = promptText,
                        onValueChange = onPromptChange,
                        placeholder = {
                            Text(
                                text = strings.promptPlaceholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                                if (!isRunning && (promptText.isNotBlank() || draftAttachments.isNotEmpty())) {
                                    onSend()
                                }
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("prompt_input")
                    )

                    // Bottom Action Strip: + Attachment Menu, MCP Capsule, and Send/Stop
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box {
                                val hasAttachments = draftAttachments.isNotEmpty()
                                IconButton(
                                    onClick = { showAttachMenu = true },
                                    enabled = !isRunning,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("attach_menu_button")
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (hasAttachments) AccentIndigoMuted else Color.Transparent,
                                        border = BorderStroke(
                                            1.25.dp,
                                            when {
                                                isRunning -> BorderSubtle
                                                hasAttachments -> AccentIndigoBorder
                                                else -> BorderHairline
                                            }
                                        ),
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.Add,
                                                contentDescription = strings.addAttachmentDesc,
                                                tint = when {
                                                    isRunning -> TextMuted
                                                    hasAttachments -> AccentIndigo
                                                    else -> TextPrimary
                                                },
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                }

                                DropdownMenu(
                                    expanded = showAttachMenu,
                                    onDismissRequest = { showAttachMenu = false },
                                    containerColor = SurfaceElevated,
                                    border = BorderStroke(0.75.dp, BorderHairline),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    val canAddImages = !isRunning && imageCount < AttachmentLimits.MAX_IMAGES_PER_MESSAGE
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = strings.attachImagesDesc,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (canAddImages) TextPrimary else TextMuted
                                                )
                                                if (imageCount > 0) {
                                                    Text(
                                                        text = strings.imagesAttachedLabel(
                                                            imageCount,
                                                            AttachmentLimits.MAX_IMAGES_PER_MESSAGE
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = AccentIndigo
                                                    )
                                                }
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.Image,
                                                contentDescription = null,
                                                tint = if (canAddImages) AccentIndigo else TextMuted
                                            )
                                        },
                                        enabled = canAddImages,
                                        onClick = {
                                            showAttachMenu = false
                                            onPickImages()
                                        },
                                        modifier = Modifier.testTag("menu_attach_images")
                                    )

                                    HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)

                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = strings.attachFilesDesc,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (!isRunning) TextPrimary else TextMuted
                                                )
                                                if (fileCount > 0) {
                                                    Text(
                                                        text = strings.filesAttachedLabel(fileCount),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = TextSecondary
                                                    )
                                                }
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.AttachFile,
                                                contentDescription = null,
                                                tint = if (!isRunning) AccentIndigo else TextMuted
                                            )
                                        },
                                        enabled = !isRunning,
                                        onClick = {
                                            showAttachMenu = false
                                            onPickFiles()
                                        },
                                        modifier = Modifier.testTag("menu_attach_files")
                                    )
                                }
                            }

                            val isMcpConnected = mcpConnectionState == ConnectionState.CONNECTED
                            val capsuleLabel = strings.localizedMcpSummary(
                                state = mcpConnectionState,
                                toolsCount = toolsCount,
                                rawSummary = mcpSummary
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isMcpConnected) AccentIndigoMuted else SurfaceElevated,
                                border = BorderStroke(
                                    0.75.dp,
                                    if (isMcpConnected) AccentIndigoBorder else BorderHairline
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onOpenTools)
                                    .testTag("composer_tools_capsule")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Build,
                                        contentDescription = strings.openToolsDesc,
                                        tint = if (isMcpConnected) AccentIndigo else TextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = capsuleLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isMcpConnected) TextPrimary else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        val canAct = isRunning || promptText.isNotBlank() || draftAttachments.isNotEmpty()
                        IconButton(
                            onClick = { if (isRunning) onStop() else onSend() },
                            enabled = canAct,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("send_stop_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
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
                                    imageVector = if (isRunning) Icons.Outlined.Stop else Icons.Outlined.ArrowUpward,
                                    contentDescription = if (isRunning) strings.stopAgentDesc else strings.sendPromptDesc,
                                    tint = if (canAct) TextOnBlue else TextMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftAttachmentsBar(
    attachments: List<ChatAttachment>,
    isProcessing: Boolean,
    imageCount: Int,
    fileCount: Int,
    onRemoveAttachment: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (imageCount > 0) {
                Text(
                    text = strings.imagesAttachedLabel(imageCount, AttachmentLimits.MAX_IMAGES_PER_MESSAGE),
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentIndigo
                )
            }
            if (fileCount > 0) {
                Text(
                    text = strings.filesAttachedLabel(fileCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.6.dp,
                    color = AccentIndigo
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            attachments.forEach { att ->
                if (att.isImage) {
                    val bitmap by produceState<Bitmap?>(initialValue = null, att.localPath) {
                        value = withContext(Dispatchers.IO) {
                            AttachmentProcessor.decodeSampledBitmap(att.localPath, 160)
                        }
                    }
                    Box(modifier = Modifier.size(60.dp)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceElevated,
                            modifier = Modifier
                                .size(56.dp)
                                .align(Alignment.BottomStart)
                        ) {
                            val bmp = bitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = att.name,
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                        Surface(
                            onClick = { onRemoveAttachment(att.id) },
                            shape = CircleShape,
                            color = BgCanvas,
                            border = BorderStroke(0.75.dp, BorderHairline),
                            modifier = Modifier
                                .size(22.dp)
                                .align(Alignment.TopEnd)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = strings.removeAttachmentDesc,
                                    tint = TextPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceElevated
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.InsertDriveFile,
                                contentDescription = null,
                                tint = AccentIndigo,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "${att.name} (${att.formattedSize()})",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 170.dp)
                            )
                            IconButton(
                                onClick = { onRemoveAttachment(att.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = strings.removeAttachmentDesc,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EditPromptDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    var draftText by remember(initialText) { mutableStateOf(initialText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceSidebar,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = strings.editPromptTitle,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column {
                TextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = TextPrimary,
                        textDirection = TextDirection.Content
                    ),
                    minLines = 3,
                    maxLines = 8,
                    shape = RoundedCornerShape(14.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = SurfaceElevated,
                        unfocusedContainerColor = SurfaceElevated,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = AccentIndigo
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_prompt_dialog_input")
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = draftText.trim()
                    if (trimmed.isNotEmpty()) {
                        onConfirm(trimmed)
                    }
                },
                enabled = draftText.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentIndigo,
                    contentColor = TextOnBlue
                ),
                modifier = Modifier.testTag("confirm_edit_prompt_button")
            ) {
                Text(strings.saveAndResendLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancelLabel, color = TextSecondary)
            }
        }
    )
}
