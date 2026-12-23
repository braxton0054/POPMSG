package com.example.online.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.online.data.OnlineMessageEntity
import com.example.online.util.VoiceNotePlayer
import com.example.online.util.VoiceNoteRecorder
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import kotlinx.coroutines.delay
import java.io.File

private val DISAPPEAR_PRESETS = listOf(0, 3600, 86_400, 604_800)

@Composable
fun disappearTimerLabel(seconds: Int): String = when (seconds) {
    3600 -> stringResource(R.string.disappear_1h)
    86_400 -> stringResource(R.string.disappear_24h)
    604_800 -> stringResource(R.string.disappear_7d)
    else -> stringResource(R.string.disappear_off)
}

@Composable
fun DisappearTimerBanner(
    seconds: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val popColors = PopThemeTokens.colors
    val label = disappearTimerLabel(seconds)
    Surface(
        color = popColors.accentContainer,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = stringResource(R.string.disappear_title),
                tint = popColors.onAccentContainer,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.disappear_banner, label),
                style = MaterialTheme.typography.bodySmall,
                color = popColors.onAccentContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun DisappearTimerDialog(
    currentSeconds: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val popColors = PopThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.disappear_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PopSpacing.xs)) {
                Text(
                    text = stringResource(R.string.disappear_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = popColors.textMuted
                )
                Spacer(Modifier.height(PopSpacing.xs))
                DISAPPEAR_PRESETS.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(PopRadius.field))
                            .clickable {
                                onSelect(preset)
                                onDismiss()
                            }
                            .padding(horizontal = PopSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currentSeconds == preset,
                            onClick = {
                                onSelect(preset)
                                onDismiss()
                            }
                        )
                        Spacer(Modifier.width(PopSpacing.sm))
                        Text(
                            text = disappearTimerLabel(preset),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun ReplyPreviewStrip(
    previewText: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val popColors = PopThemeTokens.colors
    Surface(
        color = popColors.surfaceHigh,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PopSpacing.md, end = PopSpacing.xs, top = PopSpacing.xs, bottom = PopSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(PopRadius.field))
                    .background(MaterialTheme.colorScheme.primary)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.replying_to),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = previewText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = popColors.textMuted
                )
            }
        }
    }
}

@Composable
fun OnlineVoiceNoteRow(
    localFilePath: String?,
    durationSec: Int,
    foregroundColor: Color,
    onError: (String) -> Unit
) {
    var isPlaying by remember(localFilePath) { mutableStateOf(false) }
    val unavailableMsg = stringResource(R.string.voice_unavailable)

    DisposableEffect(localFilePath) {
        onDispose {
            if (isPlaying) {
                VoiceNotePlayer.stop()
                isPlaying = false
            }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
    ) {
        IconButton(
            onClick = {
                if (localFilePath.isNullOrBlank()) {
                    onError(unavailableMsg)
                } else {
                    isPlaying = VoiceNotePlayer.playOrStop(
                        filePath = localFilePath,
                        onCompleted = { isPlaying = false },
                        onError = { err ->
                            isPlaying = false
                            onError(err)
                        }
                    )
                }
            },
            modifier = Modifier
                .clip(CircleShape)
                .background(foregroundColor.copy(alpha = 0.16f))
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(
                    if (isPlaying) R.string.voice_stop else R.string.voice_play
                ),
                tint = foregroundColor
            )
        }
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = foregroundColor.copy(alpha = 0.85f),
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = if (durationSec > 0) {
                stringResource(R.string.voice_note_duration, durationSec)
            } else {
                stringResource(R.string.voice_note_label)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = foregroundColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun VoiceNoteRecordButton(
    onVoiceRecorded: (File, Int) -> Unit,
    onRecordingStateChanged: (Boolean, Int) -> Unit,
    onError: (String) -> Unit,
    cancelSignal: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val popColors = PopThemeTokens.colors
    val recorder = remember { VoiceNoteRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    val micRequiredMsg = stringResource(R.string.voice_mic_required)

    fun startRecording() {
        recorder.start()
            .onSuccess {
                isRecording = true
                elapsedSec = 0
                onRecordingStateChanged(true, 0)
            }
            .onFailure { err ->
                isRecording = false
                onRecordingStateChanged(false, 0)
                onError(err.message ?: micRequiredMsg)
            }
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startRecording() else onError(micRequiredMsg)
    }

    LaunchedEffect(cancelSignal) {
        if (cancelSignal > 0 && isRecording) {
            recorder.cancel()
            isRecording = false
            elapsedSec = 0
            onRecordingStateChanged(false, 0)
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            while (isRecording) {
                delay(1000L)
                elapsedSec += 1
                onRecordingStateChanged(true, elapsedSec)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            recorder.cancel()
        }
    }

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(
                if (isRecording) MaterialTheme.colorScheme.error
                else popColors.surfaceHigh
            )
            .clickable {
                if (isRecording) {
                    isRecording = false
                    onRecordingStateChanged(false, 0)
                    recorder.stop()
                        .onSuccess { (file, dur) -> onVoiceRecorded(file, dur) }
                        .onFailure { err -> onError(err.message ?: micRequiredMsg) }
                } else {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) startRecording() else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            .testTag("online_voice_record_button"),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isRecording) Icons.AutoMirrored.Rounded.Send else Icons.Rounded.Mic,
            contentDescription = stringResource(
                if (isRecording) R.string.voice_stop_and_send else R.string.voice_record
            ),
            tint = if (isRecording) MaterialTheme.colorScheme.onError else popColors.textMuted,
            modifier = Modifier.size(22.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineMessageActionsSheet(
    message: OnlineMessageEntity,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(bottom = PopSpacing.lg)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.action_reply)) },
                leadingContent = {
                    Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null)
                },
                modifier = Modifier.clickable {
                    onReply()
                    onDismiss()
                }
            )
            if (message.textBody.isNotBlank()) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.action_copy)) },
                    leadingContent = {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                    },
                    modifier = Modifier.clickable {
                        onCopy()
                        onDismiss()
                    }
                )
            }
            ListItem(
                headlineContent = {
                    Text(
                        stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                },
                leadingContent = {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                modifier = Modifier.clickable {
                    onDelete()
                    onDismiss()
                }
            )
        }
    }
}

fun formatRecordingTimer(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return "%d:%02d".format(m, s)
}
