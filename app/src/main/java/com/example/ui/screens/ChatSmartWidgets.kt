package com.example.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Quickreply
import androidx.compose.material.icons.rounded.ScheduleSend
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.QuickReplyEntity
import com.example.data.ScheduledSmsEntity
import com.example.sms.ScamAssessment
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
internal fun ScamWarningBanner(
    assessment: ScamAssessment,
    modifier: Modifier = Modifier
) {
    if (!assessment.isSuspicious) return
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("scam_warning_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = stringResource(R.string.scam_badge),
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(
                        if (assessment.isFakeMpesa) R.string.scam_fake_mpesa_title
                        else R.string.scam_warning_title
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                val detail = assessment.reasons.firstOrNull().orEmpty()
                Text(
                    text = if (detail.isNotBlank()) {
                        "$detail ${stringResource(R.string.scam_warning_hint)}"
                    } else {
                        stringResource(R.string.scam_warning_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

@Composable
internal fun ScheduledSmsPendingBanner(
    items: List<ScheduledSmsEntity>,
    onCancel: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val popColors = PopThemeTokens.colors
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    Surface(
        color = popColors.accentContainer,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs)) {
            items.take(2).forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ScheduleSend,
                        contentDescription = null,
                        tint = popColors.onAccentContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.schedule_pending_label,
                                dateFmt.format(Date(item.scheduledAtMs))
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = popColors.onAccentContainer
                        )
                        Text(
                            text = item.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = popColors.onAccentContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = { onCancel(item.id) },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(
                            stringResource(R.string.action_cancel),
                            color = popColors.onAccentContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScheduleSmsDialog(
    initialText: String,
    onSchedule: (text: String, scheduledAtMs: Long) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var body by remember { mutableStateOf(initialText) }
    var selectedTimeMs by remember {
        mutableStateOf(System.currentTimeMillis() + 60 * 60_000L)
    }
    var errorText by remember { mutableStateOf<String?>(null) }
    val dateFmt = remember { SimpleDateFormat("EEE, MMM d · HH:mm", Locale.getDefault()) }
    val emptyError = stringResource(R.string.schedule_error_empty)
    val pastError = stringResource(R.string.schedule_error_past)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.schedule_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)) {
                OutlinedTextField(
                    value = body,
                    onValueChange = {
                        body = it
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.schedule_message_label)) },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(PopRadius.field),
                    modifier = Modifier.fillMaxWidth().testTag("schedule_sms_input")
                )
                Text(
                    text = dateFmt.format(Date(selectedTimeMs)),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
                ) {
                    OutlinedButton(
                        onClick = {
                            selectedTimeMs = System.currentTimeMillis() + 15 * 60_000L
                            errorText = null
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("+15m", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            selectedTimeMs = System.currentTimeMillis() + 60 * 60_000L
                            errorText = null
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("+1h", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply {
                                add(Calendar.DAY_OF_YEAR, 1)
                                set(Calendar.HOUR_OF_DAY, 9)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                            }
                            selectedTimeMs = cal.timeInMillis
                            errorText = null
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("9 AM", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = selectedTimeMs }
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                cal.set(Calendar.YEAR, y)
                                cal.set(Calendar.MONTH, m)
                                cal.set(Calendar.DAY_OF_MONTH, d)
                                TimePickerDialog(
                                    context,
                                    { _, h, min ->
                                        cal.set(Calendar.HOUR_OF_DAY, h)
                                        cal.set(Calendar.MINUTE, min)
                                        cal.set(Calendar.SECOND, 0)
                                        selectedTimeMs = cal.timeInMillis
                                        errorText = null
                                    },
                                    cal.get(Calendar.HOUR_OF_DAY),
                                    cal.get(Calendar.MINUTE),
                                    true
                                ).show()
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(stringResource(R.string.schedule_pick_date_time))
                }
                errorText?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        body.isBlank() -> errorText = emptyError
                        selectedTimeMs <= System.currentTimeMillis() + 5_000L -> errorText = pastError
                        else -> {
                            onSchedule(body.trim(), selectedTimeMs)
                            onDismiss()
                        }
                    }
                },
                modifier = Modifier.height(48.dp).testTag("schedule_sms_confirm")
            ) {
                Text(stringResource(R.string.schedule_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickRepliesPickerSheet(
    quickReplies: List<QuickReplyEntity>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val popColors = PopThemeTokens.colors
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = PopSpacing.lg)
        ) {
            Text(
                text = stringResource(R.string.quick_replies_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = PopSpacing.lg, vertical = PopSpacing.sm)
            )
            HorizontalDivider(color = popColors.divider)
            if (quickReplies.isEmpty()) {
                Text(
                    text = stringResource(R.string.quick_replies_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = popColors.textMuted,
                    modifier = Modifier.padding(PopSpacing.lg)
                )
            } else {
                quickReplies.forEach { reply ->
                    ListItem(
                        headlineContent = { Text(reply.text) },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Quickreply,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        modifier = Modifier
                            .clickable {
                                onSelect(reply.text)
                                onDismiss()
                            }
                            .testTag("quick_reply_item_${reply.id}")
                    )
                    HorizontalDivider(color = popColors.divider)
                }
            }
        }
    }
}
