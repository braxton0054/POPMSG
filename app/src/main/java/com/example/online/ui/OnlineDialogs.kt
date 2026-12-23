package com.example.online.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.online.data.ManualPairingState
import com.example.online.data.OnlineConversationEntity
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import kotlinx.coroutines.delay

internal fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
fun ManualPairingDialog(
    state: ManualPairingState,
    onGenerateOffer: () -> Unit,
    onAcceptOffer: (String) -> Unit,
    onApplyAnswer: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val popColors = PopThemeTokens.colors
    var incomingCode by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
        ) {
            Column(
                modifier = Modifier
                    .padding(PopSpacing.lg)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = stringResource(R.string.pairing_title),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.pairing_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close)
                        )
                    }
                }

                Text(
                    text = state.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = popColors.textMuted
                )

                if (state.isBusy) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(PopSpacing.sm))
                        Text(
                            text = stringResource(R.string.pairing_establishing),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                Button(
                    onClick = onGenerateOffer,
                    enabled = !state.isBusy,
                    shape = RoundedCornerShape(PopRadius.field),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("manual_create_offer_button")
                ) {
                    Text(stringResource(R.string.pairing_create_offer))
                }

                if (state.generatedOfferCode.isNotBlank()) {
                    CodeCopyBox(
                        title = stringResource(R.string.pairing_offer_label, state.peerDisplayName),
                        code = state.generatedOfferCode,
                        copyLabel = stringResource(R.string.pairing_copy_code),
                        onCopy = { copyToClipboard(context, "Offer code", state.generatedOfferCode) }
                    )
                }

                if (state.generatedAnswerCode.isNotBlank()) {
                    CodeCopyBox(
                        title = stringResource(R.string.pairing_answer_label, state.peerDisplayName),
                        code = state.generatedAnswerCode,
                        copyLabel = stringResource(R.string.pairing_copy_code),
                        onCopy = { copyToClipboard(context, "Answer code", state.generatedAnswerCode) }
                    )
                }

                OutlinedTextField(
                    value = incomingCode,
                    onValueChange = { incomingCode = it },
                    label = { Text(stringResource(R.string.pairing_code_label)) },
                    maxLines = 4,
                    shape = RoundedCornerShape(PopRadius.field),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = popColors.controlBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_pairing_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                ) {
                    OutlinedButton(
                        onClick = { onAcceptOffer(incomingCode.trim()) },
                        enabled = !state.isBusy && incomingCode.trim().startsWith("POP1:"),
                        shape = RoundedCornerShape(PopRadius.field),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("manual_accept_offer_button")
                    ) {
                        Text(stringResource(R.string.pairing_accept_offer), maxLines = 1)
                    }
                    Button(
                        onClick = { onApplyAnswer(incomingCode.trim()) },
                        enabled = !state.isBusy && incomingCode.trim().startsWith("POP1:"),
                        shape = RoundedCornerShape(PopRadius.field),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("manual_apply_answer_button")
                    ) {
                        Text(stringResource(R.string.pairing_apply_answer), maxLines = 1)
                    }
                }

                Text(
                    text = stringResource(R.string.pairing_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = popColors.textMuted
                )
            }
        }
    }
}

@Composable
private fun CodeCopyBox(
    title: String,
    code: String,
    copyLabel: String,
    onCopy: () -> Unit
) {
    val popColors = PopThemeTokens.colors
    var copied by remember(code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(popColors.surfaceHigh, RoundedCornerShape(PopRadius.card))
            .padding(PopSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = code.take(96) + if (code.length > 96) "…" else "",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = popColors.textMuted,
            maxLines = 2
        )
        OutlinedButton(
            onClick = {
                onCopy()
                copied = true
            },
            shape = RoundedCornerShape(PopRadius.field),
            modifier = Modifier.height(48.dp)
        ) {
            Icon(
                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = copyLabel,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.size(PopSpacing.xs))
            Text(if (copied) stringResource(R.string.action_copied) else copyLabel)
        }
    }
}

@Composable
fun KeyVerificationDialog(
    conversation: OnlineConversationEntity,
    safetyNumber: String,
    isVerified: Boolean,
    onSetVerified: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val popColors = PopThemeTokens.colors
    var copied by remember(safetyNumber) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = if (isVerified) popColors.success else popColors.divider,
                    shape = RoundedCornerShape(PopRadius.card)
                )
        ) {
            Column(
                modifier = Modifier.padding(PopSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = if (isVerified) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                    contentDescription = stringResource(R.string.verify_title),
                    tint = if (isVerified) popColors.success else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    text = stringResource(R.string.verify_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.verify_body, conversation.peerDisplayName, conversation.peerUsername),
                    style = MaterialTheme.typography.bodySmall,
                    color = popColors.textMuted,
                    textAlign = TextAlign.Center
                )
                Surface(
                    shape = RoundedCornerShape(PopRadius.field),
                    color = popColors.surfaceHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = safetyNumber,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(PopSpacing.md)
                    )
                }
                Text(
                    text = stringResource(
                        R.string.verify_fingerprint,
                        conversation.peerFingerprint.ifBlank { stringResource(R.string.verify_unavailable) }
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = popColors.textMuted,
                    textAlign = TextAlign.Center
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                ) {
                    OutlinedButton(
                        onClick = {
                            copyToClipboard(context, "Safety number", safetyNumber)
                            copied = true
                        },
                        shape = RoundedCornerShape(PopRadius.field),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(if (copied) stringResource(R.string.action_copied) else stringResource(R.string.action_copy))
                    }
                    Button(
                        onClick = { onSetVerified(!isVerified) },
                        shape = RoundedCornerShape(PopRadius.field),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isVerified) popColors.surfaceHigh else popColors.success,
                            contentColor = if (isVerified) MaterialTheme.colorScheme.onSurface else popColors.onSuccess
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("toggle_verify_key_button")
                    ) {
                        Text(
                            if (isVerified) stringResource(R.string.verify_unmark)
                            else stringResource(R.string.verify_mark)
                        )
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                    Text(stringResource(R.string.action_close))
                }
            }
        }
    }
}
