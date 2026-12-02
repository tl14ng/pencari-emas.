package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.i18n.LocalStrings
import com.example.data.model.BacktestRun
import com.example.data.model.formatSignedUsdWhole
import com.example.ui.components.EquityCurveChart
import com.example.ui.viewmodel.TradingViewModel
import com.example.ui.viewmodel.UiState
import java.util.Locale
import kotlin.math.roundToInt

private val BACKTEST_PERIOD_OPTIONS = listOf(30, 90, 180, 365)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BacktestScreen(viewModel: TradingViewModel) {
    val strings = LocalStrings.current
    val configState by viewModel.botConfigState.collectAsStateWithLifecycle()
    val report by viewModel.backtestReport.collectAsStateWithLifecycle()
    val running by viewModel.isRunningBacktest.collectAsStateWithLifecycle()
    val historyState by viewModel.backtestsState.collectAsStateWithLifecycle()
    val currentConfig = (configState as? UiState.Success)?.data ?: com.example.data.model.BotConfig()

    var periodDays by remember { mutableIntStateOf(90) }
    var spreadPips by remember { mutableDoubleStateOf(1.8) }

    val history = (historyState as? UiState.Success)?.data.orEmpty()
    val sampleTrades = remember(report) { report?.sampleTrades?.take(8).orEmpty() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (historyState is UiState.Error) {
            item { ErrorBanner((historyState as UiState.Error).message, onRetry = { viewModel.retryCloudSync() }) }
        }
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Science, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(strings.backtestLabTitle, style = MaterialTheme.typography.titleLarge)
                    }
                    val dirBadge = when (currentConfig.tradeDirection) {
                        "LONG_ONLY" -> strings.directionLongOnlyLabel
                        "SHORT_ONLY" -> strings.directionShortOnlyLabel
                        else -> strings.directionBothLabel
                    }
                    Text(
                        text = "${currentConfig.strategyName} • ${currentConfig.strategyMode} • $dirBadge",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Text(strings.backtestPeriodDays, style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        BACKTEST_PERIOD_OPTIONS.forEach { days ->
                            FilterChip(
                                selected = periodDays == days,
                                onClick = { periodDays = days },
                                label = { Text("${days}D") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(strings.backtestSpreadPips, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${String.format(Locale.US, "%.1f", spreadPips)} pips",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = spreadPips.toFloat(),
                        onValueChange = { spreadPips = (it * 10.0).roundToInt() / 10.0 },
                        valueRange = 0.8f..4.5f
                    )

                    Button(
                        onClick = { viewModel.runBacktest(periodDays, spreadPips, saveToCloud = true) },
                        enabled = !running,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("run_backtest_button")
                    ) {
                        if (running) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Rounded.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(strings.runBacktestBtn, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        report?.let { rep ->
            item {
                val r = rep.run
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${r.strategyName} (${r.timeframe} • ${r.periodDays}D)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BtStatCell(strings.winRateLabel, "${String.format(Locale.US, "%.1f", r.winRatePercent)}%", MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                            BtStatCell(strings.netProfitLabel, formatSignedUsdWhole(r.netProfitUsd), if (kotlin.math.round(r.netProfitUsd).toLong() >= 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, Modifier.weight(1f))
                            BtStatCell(strings.profitFactorLabel, String.format(Locale.US, "%.2f", r.profitFactor), MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BtStatCell(strings.maxDrawdownLabel, "${String.format(Locale.US, "%.2f", r.maxDrawdownPercent)}%", MaterialTheme.colorScheme.error, Modifier.weight(1f))
                            BtStatCell(strings.sharpeLabel, String.format(Locale.US, "%.2f", r.sharpeRatio), MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                            BtStatCell(strings.totalTradesLabel, "${r.totalTrades}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        }
                        EquityCurveChart(
                            points = rep.equityCurve,
                            lineColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(175.dp)
                        )
                    }
                }
            }

            itemsIndexed(sampleTrades, key = { idx, _ -> "sample_$idx" }) { _, trade ->
                CompactTradeRow(trade)
            }
        }

        if (history.isNotEmpty()) {
            item {
                Text(
                    text = strings.backtestHistoryTitle,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            itemsIndexed(history, key = { idx, run -> run.id.ifBlank { "bt_$idx" } }) { _, run ->
                BacktestHistoryCard(run)
            }
        }
    }
}

@Composable
private fun BtStatCell(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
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
private fun BacktestHistoryCard(run: BacktestRun) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = "${run.strategyName} • ${run.timeframe} (${run.periodDays}D)",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "WR ${String.format(Locale.US, "%.1f", run.winRatePercent)}% • PF ${String.format(Locale.US, "%.2f", run.profitFactor)} • DD ${String.format(Locale.US, "%.2f", run.maxDrawdownPercent)}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = formatSignedUsdWhole(run.netProfitUsd),
                style = MaterialTheme.typography.titleMedium,
                color = if (kotlin.math.round(run.netProfitUsd).toLong() >= 0L) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
