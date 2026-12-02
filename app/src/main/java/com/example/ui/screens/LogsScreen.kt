package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.Schedule
import com.example.core.i18n.LocalStrings
import com.example.core.time.LocationTimeHelper
import com.example.data.model.TradeLog
import com.example.data.model.formatSignedUsd
import com.example.ui.viewmodel.TradingViewModel
import com.example.ui.viewmodel.UiState
import java.util.Locale
import java.util.TimeZone

private enum class LogFilter { ALL, WINS, LOSSES }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogsScreen(viewModel: TradingViewModel) {
    val strings = LocalStrings.current
    val logsState by viewModel.tradeLogsState.collectAsStateWithLifecycle()
    val locationTimeInfo by viewModel.locationTimeInfo.collectAsStateWithLifecycle()
    val activeTimeZone = remember(locationTimeInfo.zoneId) { locationTimeInfo.toTimeZone() }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LogFilter.ALL) }

    val allLogs = (logsState as? UiState.Success)?.data.orEmpty()
    val filteredLogs = remember(allLogs, query, filter) {
        val q = query.trim()
        allLogs.filter { log ->
            val matchesFilter = when (filter) {
                LogFilter.ALL -> true
                LogFilter.WINS -> log.win
                LogFilter.LOSSES -> !log.win
            }
            val matchesQuery = q.isEmpty() ||
                log.symbol.contains(q, ignoreCase = true) ||
                log.side.contains(q, ignoreCase = true) ||
                log.strategyTag.contains(q, ignoreCase = true) ||
                log.executionSource.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val (avgLatency, totalPnl) = remember(allLogs) {
        if (allLogs.isEmpty()) {
            0 to 0.0
        } else {
            var latencySum = 0L
            var pnlSum = 0.0
            for (log in allLogs) {
                latencySum += log.executionLatencyMs
                if (log.profitUsd.isFinite()) pnlSum += log.profitUsd
            }
            (latencySum / allLogs.size).toInt() to pnlSum
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (logsState is UiState.Error) {
            item { ErrorBanner((logsState as UiState.Error).message, onRetry = { viewModel.retryCloudSync() }) }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.logsTitle, style = MaterialTheme.typography.headlineSmall)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "${locationTimeInfo.shortLabel} • ${locationTimeInfo.locationName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryChip(strings.totalTradesLabel, "${allLogs.size}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                SummaryChip(strings.netProfitLabel, formatSignedUsd(totalPnl), if (totalPnl >= -0.005) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error, Modifier.weight(1f))
                SummaryChip(strings.latencyLabel, "${avgLatency}ms", MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = strings.logsSearchHint)
                        }
                    }
                },
                placeholder = { Text(strings.logsSearchHint) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("logs_search_input")
            )
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = filter == LogFilter.ALL,
                    onClick = { filter = LogFilter.ALL },
                    label = { Text(strings.filterAll) }
                )
                FilterChip(
                    selected = filter == LogFilter.WINS,
                    onClick = { filter = LogFilter.WINS },
                    label = { Text(strings.filterWins) }
                )
                FilterChip(
                    selected = filter == LogFilter.LOSSES,
                    onClick = { filter = LogFilter.LOSSES },
                    label = { Text(strings.filterLosses) }
                )
            }
        }

        if (filteredLogs.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = strings.noLogsYet,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            itemsIndexed(
                items = filteredLogs,
                key = { idx, log -> log.id.ifBlank { "log_$idx" } }
            ) { _, log ->
                DetailedTradeLogCard(
                    trade = log,
                    timeZone = activeTimeZone,
                    shortZoneLabel = locationTimeInfo.shortLabel,
                    pendingTimeLabel = strings.orderTimePendingLabel
                )
            }
        }
    }
}

@Composable
private fun SummaryChip(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = color,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DetailedTradeLogCard(
    trade: TradeLog,
    timeZone: TimeZone,
    shortZoneLabel: String,
    pendingTimeLabel: String
) {
    val formattedTime = remember(trade.createdAt, timeZone.id, shortZoneLabel, pendingTimeLabel) {
        trade.createdAt?.toDate()?.let { date ->
            "${LocationTimeHelper.formatTimestamp(date, timeZone)} $shortZoneLabel"
        } ?: pendingTimeLabel
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val sideColor = if (trade.side == "BUY") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                    Surface(
                        color = sideColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${trade.symbol} ${trade.side}",
                            style = MaterialTheme.typography.labelMedium,
                            color = sideColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = trade.strategyTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = formatSignedUsd(trade.profitUsd),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (trade.win) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Entry ${String.format(Locale.US, "%.2f", trade.entryPrice)} → Exit ${String.format(Locale.US, "%.2f", trade.exitPrice)}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${String.format(Locale.US, "%.2f", trade.lotSize)} lot • ${String.format(Locale.US, "%+.1f", trade.pips)} pips",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SL ${String.format(Locale.US, "%.2f", trade.stopLoss)} | TP ${String.format(Locale.US, "%.2f", trade.takeProfit)} | ${trade.executionSource} (${trade.executionLatencyMs}ms)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (trade.telegramNotified) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Telegram delivered",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
