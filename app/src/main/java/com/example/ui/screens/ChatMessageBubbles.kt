package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BubbleStyle
import com.example.data.MessageDeliveryState
import com.example.data.SmsMessageItem
import com.example.ui.components.MmsAttachmentBubbleContent
import com.example.ui.theme.ChatThemePreset
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.TimeFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
internal fun DateSeparator(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = PopSpacing.sm),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = PopThemeTokens.colors.surfaceHigh,
            shape = RoundedCornerShape(PopRadius.card)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = PopThemeTokens.colors.textMuted,
                modifier = Modifier.padding(
                    horizontal = PopSpacing.md,
                    vertical = PopSpacing.xs
                )
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FlatSmsBubbleRow(
    message: SmsMessageItem,
    preset: ChatThemePreset,
    bubbleStyle: BubbleStyle,
    isDark: Boolean,
    onLongPress: () -> Unit,
    onRetry: () -> Unit,
    onError: (String) -> Unit
) {
    val isOut = message.isOutgoing
    val bubbleBg = if (isOut) preset.outgoingColor(isDark) else preset.incomingColor(isDark)
    val bubbleFg = if (isOut) preset.onOutgoingColor(isDark) else MaterialTheme.colorScheme.onSurface
    val corner = bubbleStyle.cornerDp.dp

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isOut) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(corner),
            color = bubbleBg,
            tonalElevation = 0.dp,
            modifier = Modifier
                .widthIn(max = 290.dp)
                .clip(RoundedCornerShape(corner))
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress
                )
                .testTag("sms_bubble_${message.id}")
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = PopSpacing.md,
                    vertical = PopSpacing.sm
                ),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                if (message.attachments.isNotEmpty()) {
                    MmsAttachmentBubbleContent(
                        attachments = message.attachments,
                        isOutgoing = isOut,
                        accentColor = preset.outgoingColor(isDark),
                        onError = onError
                    )
                }
                if (message.body.isNotBlank()) {
                    Text(
                        text = message.body,
                        style = MaterialTheme.typography.bodyLarge,
                        color = bubbleFg
                    )
                }
            }
        }

        Row(
            modifier = Modifier.padding(
                top = 2.dp,
                start = PopSpacing.xs,
                end = PopSpacing.xs
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
        ) {
            if (!message.reaction.isNullOrBlank()) {
                Surface(
                    shape = CircleShape,
                    color = PopThemeTokens.colors.surfaceHigh
                ) {
                    Text(
                        text = message.reaction,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Text(
                text = TimeFormat.formatMessageTime(message.timestamp),
                style = MaterialTheme.typography.bodySmall,
                color = PopThemeTokens.colors.textMuted
            )

            if (isOut) {
                when (message.deliveryState) {
                    MessageDeliveryState.SENDING -> {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = stringResource(R.string.status_sending),
                            tint = PopThemeTokens.colors.textMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    MessageDeliveryState.DELIVERED -> {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = stringResource(R.string.status_delivered),
                            tint = PopThemeTokens.colors.success,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    MessageDeliveryState.SENT -> {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.status_sent),
                            tint = PopThemeTokens.colors.textMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    MessageDeliveryState.FAILED -> {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = stringResource(R.string.status_failed),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.status_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        TextButton(
                            onClick = onRetry,
                            contentPadding = PaddingValues(horizontal = PopSpacing.xs),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("retry_sms_${message.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = stringResource(R.string.action_retry),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun isSameDay(ts1: Long, ts2: Long): Boolean {
    val c1 = Calendar.getInstance().apply { timeInMillis = ts1 }
    val c2 = Calendar.getInstance().apply { timeInMillis = ts2 }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

internal fun formatDateHeader(timestamp: Long, today: String, yesterday: String): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }
    return when {
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> today
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR) == 1 -> yesterday
        else -> SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(timestamp))
    }
}
