package com.example.online.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.online.data.OnlineCallConnectionState
import com.example.online.data.OnlineCallState
import com.example.online.data.OnlineCallStatus
import com.example.ui.components.ContactAvatar
import com.example.ui.theme.PopMotion
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import kotlinx.coroutines.delay

@Composable
fun OnlineCallOverlay(
    callState: OnlineCallState?,
    onAnswer: () -> Unit,
    onDeclineOrEnd: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleRecord: () -> Unit,
    onRetryCall: () -> Unit = {},
    onError: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val popColors = PopThemeTokens.colors
    val reduceMotion = PopThemeTokens.reduceMotion
    val micRequiredMsg = stringResource(R.string.call_mic_required)
    var inlinePermissionError by remember(callState?.callId) { mutableStateOf<String?>(null) }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            inlinePermissionError = null
            onAnswer()
        } else {
            inlinePermissionError = micRequiredMsg
            onError(micRequiredMsg)
        }
    }

    val animDuration = if (reduceMotion) 0 else PopMotion.SHORT_MS
    AnimatedVisibility(
        visible = callState != null,
        enter = fadeIn(tween(animDuration)),
        exit = fadeOut(tween(animDuration)),
        modifier = modifier
    ) {
        val state = callState ?: return@AnimatedVisibility
        var nowMs by remember(state.callId) { mutableLongStateOf(System.currentTimeMillis()) }

        LaunchedEffect(
            state.callId,
            state.status,
            state.connectedAtMs,
            state.isRecording,
            state.recordingStartedAtMs,
            state.isPeerRecording,
            state.peerRecordingStartedAtMs
        ) {
            if ((state.status == OnlineCallStatus.ACTIVE && state.connectedAtMs != null) ||
                state.isRecording || state.isPeerRecording
            ) {
                while (true) {
                    nowMs = System.currentTimeMillis()
                    delay(1000L)
                }
            }
        }

        val callingText = stringResource(R.string.call_status_calling)
        val incomingText = stringResource(R.string.call_status_incoming)
        val connectingText = stringResource(R.string.call_status_connecting)
        val failedText = stringResource(R.string.call_status_failed)
        val endedText = stringResource(R.string.call_status_ended)

        val durationLabel = remember(state.status, state.connectedAtMs, state.statusNote, state.errorMessage, nowMs) {
            val connectedAt = state.connectedAtMs
            if (state.status == OnlineCallStatus.ACTIVE && connectedAt != null) {
                val totalSec = ((nowMs - connectedAt) / 1000L).coerceAtLeast(0L)
                "%02d:%02d".format(totalSec / 60L, totalSec % 60L)
            } else {
                when (state.status) {
                    OnlineCallStatus.OUTGOING_RINGING -> callingText
                    OnlineCallStatus.INCOMING_RINGING -> incomingText
                    OnlineCallStatus.CONNECTING -> connectingText
                    OnlineCallStatus.ACTIVE -> "00:00"
                    OnlineCallStatus.FAILED -> state.errorMessage ?: failedText
                    OnlineCallStatus.ENDED -> state.statusNote.ifBlank { endedText }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .testTag("online_call_overlay")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xl)
            ) {
                // Top label: Online call
                Surface(
                    shape = RoundedCornerShape(PopRadius.sheet),
                    color = popColors.surfaceHigh,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .testTag("online_call_badge")
                ) {
                    Text(
                        text = stringResource(R.string.call_label_online),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
                    )
                }

                // Caller identity and status
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
                ) {
                    ContactAvatar(
                        displayName = state.peerDisplayName,
                        photoUri = null,
                        size = 96.dp
                    )

                    Text(
                        text = state.peerDisplayName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("online_call_peer_name")
                    )

                    val displayedNumber = state.peerPhoneNumber.ifBlank { stringResource(R.string.call_online_user) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs),
                        modifier = Modifier.testTag("online_call_real_phone")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Phone,
                            contentDescription = stringResource(R.string.call_phone),
                            tint = popColors.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = displayedNumber,
                            style = MaterialTheme.typography.bodyLarge,
                            color = popColors.textMuted
                        )
                    }

                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = when (state.status) {
                            OnlineCallStatus.ACTIVE -> popColors.success
                            OnlineCallStatus.FAILED, OnlineCallStatus.ENDED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("online_call_status_text")
                    )

                    if (state.status != OnlineCallStatus.ENDED) {
                        val (connLabel, connDotColor) = when {
                            state.status == OnlineCallStatus.FAILED ||
                                state.connectionState == OnlineCallConnectionState.FAILED ->
                                stringResource(R.string.call_status_failed) to MaterialTheme.colorScheme.error
                            state.status == OnlineCallStatus.ACTIVE &&
                                state.connectionState == OnlineCallConnectionState.CONNECTED ->
                                stringResource(R.string.call_status_connected) to popColors.success
                            else ->
                                stringResource(R.string.call_status_connecting) to popColors.textMuted
                        }
                        Surface(
                            shape = RoundedCornerShape(PopRadius.card),
                            color = popColors.surfaceHigh,
                            modifier = Modifier
                                .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
                                .testTag("online_call_connection_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(PopSpacing.sm)
                                        .clip(CircleShape)
                                        .background(connDotColor)
                                )
                                Text(
                                    text = connLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Mutual call recording alert banner
                    if (state.isRecording || state.isPeerRecording) {
                        val recStarted = when {
                            state.isRecording -> state.recordingStartedAtMs ?: nowMs
                            else -> state.peerRecordingStartedAtMs ?: nowMs
                        }
                        val recSecs = ((nowMs - recStarted) / 1000L).coerceAtLeast(0L)
                        val timeText = "%02d:%02d".format(recSecs / 60L, recSecs % 60L)
                        val recLabel = when {
                            state.isRecording && state.isPeerRecording ->
                                stringResource(R.string.call_recording_both, timeText)
                            state.isRecording ->
                                stringResource(R.string.call_recording_you, timeText)
                            else ->
                                stringResource(R.string.call_recording_peer, state.peerDisplayName, timeText)
                        }
                        Surface(
                            shape = RoundedCornerShape(PopRadius.card),
                            color = popColors.recordingContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("online_call_recording_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FiberManualRecord,
                                    contentDescription = stringResource(R.string.call_action_record),
                                    tint = popColors.onRecordingContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.size(PopSpacing.sm))
                                Text(
                                    text = recLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = popColors.onRecordingContainer,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    if (!inlinePermissionError.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(PopRadius.card),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("online_call_inline_error")
                        ) {
                            Text(
                                text = inlinePermissionError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
                            )
                        }
                    }
                }

                // Bottom action controls
                when {
                    state.status == OnlineCallStatus.INCOMING_RINGING && !state.isOutgoing -> {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = PopSpacing.md, vertical = PopSpacing.md),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallActionButton(
                                icon = Icons.Rounded.CallEnd,
                                label = stringResource(R.string.call_action_decline),
                                containerColor = popColors.callDecline,
                                contentColor = popColors.onCallDecline,
                                buttonSize = 72.dp,
                                onClick = onDeclineOrEnd,
                                testTag = "online_call_decline_button"
                            )
                            CallActionButton(
                                icon = Icons.Rounded.Call,
                                label = stringResource(R.string.call_action_answer),
                                containerColor = popColors.callAnswer,
                                contentColor = popColors.onCallAnswer,
                                buttonSize = 72.dp,
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        onAnswer()
                                    } else {
                                        audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                testTag = "online_call_answer_button"
                            )
                        }
                    }
                    state.status == OnlineCallStatus.FAILED ||
                        state.connectionState == OnlineCallConnectionState.FAILED -> {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.md),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallActionButton(
                                icon = Icons.Rounded.Refresh,
                                label = stringResource(R.string.action_retry),
                                containerColor = popColors.callAnswer,
                                contentColor = popColors.onCallAnswer,
                                buttonSize = 64.dp,
                                onClick = onRetryCall,
                                testTag = "online_call_retry_button"
                            )
                            CallActionButton(
                                icon = Icons.Rounded.CallEnd,
                                label = stringResource(R.string.call_action_end),
                                containerColor = popColors.callDecline,
                                contentColor = popColors.onCallDecline,
                                buttonSize = 64.dp,
                                onClick = onDeclineOrEnd,
                                testTag = "online_call_end_button"
                            )
                        }
                    }
                    state.status == OnlineCallStatus.ENDED -> {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(vertical = PopSpacing.md),
                            contentAlignment = Alignment.Center
                        ) {
                            CallActionButton(
                                icon = Icons.Rounded.CallEnd,
                                label = stringResource(R.string.action_close),
                                containerColor = popColors.callDecline,
                                contentColor = popColors.onCallDecline,
                                buttonSize = 64.dp,
                                onClick = onDeclineOrEnd,
                                testTag = "online_call_close_button"
                            )
                        }
                    }
                    else -> {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(vertical = PopSpacing.md),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallActionButton(
                                icon = if (state.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                label = stringResource(
                                    if (state.isMuted) R.string.call_action_muted else R.string.call_action_mute
                                ),
                                containerColor = if (state.isMuted) MaterialTheme.colorScheme.primary else popColors.surfaceHigh,
                                contentColor = if (state.isMuted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                buttonSize = 56.dp,
                                onClick = onToggleMute,
                                testTag = "online_call_mute_button"
                            )
                            if (state.status == OnlineCallStatus.ACTIVE || state.status == OnlineCallStatus.CONNECTING) {
                                CallActionButton(
                                    icon = if (state.isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                                    label = stringResource(
                                        if (state.isRecording) R.string.call_action_stop_record else R.string.call_action_record
                                    ),
                                    containerColor = if (state.isRecording) popColors.callDecline else popColors.surfaceHigh,
                                    contentColor = if (state.isRecording) popColors.onCallDecline else MaterialTheme.colorScheme.error,
                                    buttonSize = 56.dp,
                                    onClick = onToggleRecord,
                                    testTag = "online_call_record_button"
                                )
                            }
                            CallActionButton(
                                icon = if (state.isSpeakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeDown,
                                label = stringResource(
                                    if (state.isSpeakerOn) R.string.call_action_speaker_on else R.string.call_action_speaker
                                ),
                                containerColor = if (state.isSpeakerOn) MaterialTheme.colorScheme.primary else popColors.surfaceHigh,
                                contentColor = if (state.isSpeakerOn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                buttonSize = 56.dp,
                                onClick = onToggleSpeaker,
                                testTag = "online_call_speaker_button"
                            )
                            CallActionButton(
                                icon = Icons.Rounded.CallEnd,
                                label = stringResource(R.string.call_action_end),
                                containerColor = popColors.callDecline,
                                contentColor = popColors.onCallDecline,
                                buttonSize = 64.dp,
                                onClick = onDeclineOrEnd,
                                testTag = "online_call_end_button"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallActionButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    buttonSize: Dp,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(buttonSize)
                .clip(CircleShape)
                .background(containerColor)
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(if (buttonSize >= 68.dp) 32.dp else 24.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}
