package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens

@Composable
fun OfflineBanner(
    modifier: Modifier = Modifier,
    text: String = stringResource(R.string.state_offline_banner)
) {
    Surface(
        color = PopThemeTokens.colors.warningContainer,
        shape = RoundedCornerShape(PopRadius.card),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xs)
            .testTag("offline_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = PopThemeTokens.colors.onWarningContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = PopThemeTokens.colors.onWarningContainer
            )
        }
    }
}

@Composable
fun ListLoadingState(
    message: String = stringResource(R.string.state_loading),
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(PopSpacing.xxl)
            .testTag("list_loading_state"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = PopThemeTokens.colors.textMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun ListEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionTestTag: String? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PopSpacing.xxl, vertical = PopSpacing.xxl)
            .testTag("list_empty_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PopThemeTokens.colors.textMuted,
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.height(PopSpacing.xs))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = PopThemeTokens.colors.textMuted,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(PopSpacing.sm))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(PopRadius.field),
                modifier = Modifier
                    .height(48.dp)
                    .then(if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier)
            ) {
                Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun ListErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PopSpacing.xxl, vertical = PopSpacing.xxl)
            .testTag("list_error_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(36.dp)
        )
        Text(
            text = stringResource(R.string.state_error_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = PopThemeTokens.colors.textMuted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(PopSpacing.sm))
        OutlinedButton(
            onClick = onRetry,
            shape = RoundedCornerShape(PopRadius.field),
            modifier = Modifier
                .height(48.dp)
                .testTag("list_error_retry_button")
        ) {
            Text(
                text = stringResource(R.string.action_retry),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}
