package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sms.MpesaTransaction
import com.example.sms.MpesaTxType
import com.example.sms.SmartMessageAnalyzer
import com.example.ui.components.ListEmptyState
import com.example.ui.components.ListLoadingState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MpesaScreen(
    transactions: List<MpesaTransaction>,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val popColors = PopThemeTokens.colors
    var searchQuery by remember { mutableStateOf("") }
    var selectedMonthKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { onRefresh() }

    val summaries = remember(transactions) {
        SmartMessageAnalyzer.summarizeMpesaByMonth(transactions)
    }

    LaunchedEffect(summaries) {
        if (selectedMonthKey != null && summaries.none { it.monthKey == selectedMonthKey }) {
            selectedMonthKey = null
        }
    }

    val filteredTransactions = remember(transactions, selectedMonthKey, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val monthFormat = SimpleDateFormat("yyyy-MM", Locale.US)
        transactions.filter { tx ->
            val matchesMonth = selectedMonthKey == null ||
                monthFormat.format(Date(tx.timestamp)) == selectedMonthKey
            val matchesQuery = q.isEmpty() ||
                tx.counterparty.lowercase().contains(q) ||
                tx.code.lowercase().contains(q) ||
                tx.rawBody.lowercase().contains(q)
            matchesMonth && matchesQuery
        }
    }

    val totalIn = remember(filteredTransactions) {
        filteredTransactions.filter { it.isIncoming }.sumOf { it.amount }
    }
    val totalOut = remember(filteredTransactions) {
        filteredTransactions.filter { !it.isIncoming }.sumOf { it.amount }
    }
    val net = totalIn - totalOut

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PopSpacing.xs, vertical = PopSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("mpesa_back_button")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.mpesa_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.mpesa_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = popColors.textMuted
                    )
                }
            }
        }
        HorizontalDivider(color = popColors.divider)

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text(stringResource(R.string.mpesa_search_placeholder)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_search))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(PopRadius.field),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = popColors.controlBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
                .testTag("mpesa_search_input")
        )

        if (summaries.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PopSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                FilterChip(
                    selected = selectedMonthKey == null,
                    onClick = { selectedMonthKey = null },
                    label = { Text(stringResource(R.string.filter_all)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = popColors.accentContainer,
                        selectedLabelColor = popColors.onAccentContainer
                    ),
                    modifier = Modifier.height(48.dp)
                )
                summaries.forEach { month ->
                    FilterChip(
                        selected = selectedMonthKey == month.monthKey,
                        onClick = { selectedMonthKey = month.monthKey },
                        label = { Text(month.monthLabel) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = popColors.accentContainer,
                            selectedLabelColor = popColors.onAccentContainer
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        // Monthly totals card
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(PopRadius.card),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
                .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
        ) {
            Column(
                modifier = Modifier.padding(PopSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.mpesa_money_in),
                            style = MaterialTheme.typography.labelMedium,
                            color = popColors.textMuted
                        )
                        Text(
                            text = SmartMessageAnalyzer.formatKsh(totalIn),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = popColors.success
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(
                            text = stringResource(R.string.mpesa_money_out),
                            style = MaterialTheme.typography.labelMedium,
                            color = popColors.textMuted
                        )
                        Text(
                            text = SmartMessageAnalyzer.formatKsh(totalOut),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                HorizontalDivider(color = popColors.divider)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.mpesa_tx_count, filteredTransactions.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = popColors.textMuted
                    )
                    Text(
                        text = "${stringResource(R.string.mpesa_net)}: ${SmartMessageAnalyzer.formatKsh(net)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (net >= 0.0) popColors.success else MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.mpesa_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = popColors.textMuted,
            modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs)
        )

        when {
            isLoading && transactions.isEmpty() -> {
                ListLoadingState(message = stringResource(R.string.state_loading))
            }
            filteredTransactions.isEmpty() -> {
                ListEmptyState(
                    icon = Icons.Rounded.AccountBalanceWallet,
                    title = stringResource(
                        if (transactions.isEmpty()) R.string.mpesa_empty_title
                        else R.string.mpesa_no_matches_title
                    ),
                    subtitle = stringResource(
                        if (transactions.isEmpty()) R.string.mpesa_empty_subtitle
                        else R.string.mpesa_no_matches_subtitle
                    )
                )
            }
            else -> {
                val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .testTag("mpesa_transactions_list"),
                    contentPadding = PaddingValues(bottom = PopSpacing.xl)
                ) {
                    items(filteredTransactions, key = { "${it.code}_${it.timestamp}" }) { tx ->
                        MpesaTransactionRow(tx = tx, formattedDate = dateFmt.format(Date(tx.timestamp)))
                        HorizontalDivider(color = popColors.divider)
                    }
                }
            }
        }
    }
}

@Composable
private fun MpesaTransactionRow(
    tx: MpesaTransaction,
    formattedDate: String
) {
    val popColors = PopThemeTokens.colors
    val typeLabel = stringResource(
        when (tx.type) {
            MpesaTxType.RECEIVED -> R.string.mpesa_type_received
            MpesaTxType.SENT -> R.string.mpesa_type_sent
            MpesaTxType.PAYBILL_TILL -> R.string.mpesa_type_paybill
            MpesaTxType.WITHDRAW -> R.string.mpesa_type_withdraw
            MpesaTxType.AIRTIME -> R.string.mpesa_type_airtime
            MpesaTxType.DEPOSIT -> R.string.mpesa_type_deposit
            MpesaTxType.OTHER -> R.string.mpesa_type_other
        }
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = PopSpacing.md, vertical = PopSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = tx.counterparty.ifBlank { typeLabel },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$typeLabel · ${tx.code} · $formattedDate",
                style = MaterialTheme.typography.bodySmall,
                color = popColors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            tx.balanceAfter?.let { bal ->
                Text(
                    text = stringResource(R.string.mpesa_balance, SmartMessageAnalyzer.formatKsh(bal)),
                    style = MaterialTheme.typography.labelSmall,
                    color = popColors.textMuted
                )
            }
        }
        Text(
            text = (if (tx.isIncoming) "+" else "-") + SmartMessageAnalyzer.formatKsh(tx.amount),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (tx.isIncoming) popColors.success else MaterialTheme.colorScheme.error
        )
    }
}
