package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.i18n.LocalStrings
import com.example.data.model.BotConfig
import com.example.data.model.TradeLog
import com.example.data.model.formatSignedUsd
import com.example.ui.components.ActivePositionRow
import com.example.ui.components.BotPerformanceSummarySection
import com.example.ui.components.EquityCurveChart
import com.example.ui.components.TradeHistorySection
import com.example.ui.components.XauusdCandlestickChart
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.core.time.LocationTimeHelper
import com.example.core.time.LocationTimeInfo
import kotlinx.coroutines.delay
import com.example.ui.viewmodel.TradingViewModel
import com.example.ui.viewmodel.UiState
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

private data class DashboardMetrics(
    val totalTrades: Int,
    val winRate: Double,
    val netProfit: Double,
    val currentBalanceUsd: Double,
    val roiPercent: Double,
    val todayTradeCount: Int,
    val todayClosedPnlUsd: Double,
    val profitFactor: Double,
    val dailyDrawdownPct: Double,
    val startOfDayBalanceUsd: Double,
    val equityPoints: List<Double>
)

@Composable
fun DashboardScreen(
    viewModel: TradingViewModel,
    isWideLayout: Boolean,
    onOpenRiskManagement: () -> Unit = {}
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val configState by viewModel.botConfigState.collectAsStateWithLifecycle()
    val logsState by viewModel.tradeLogsState.collectAsStateWithLifecycle()
    val candles by viewModel.candles.collectAsStateWithLifecycle()
    val quote by viewModel.quote.collectAsStateWithLifecycle()
    val activePositions by viewModel.activePositions.collectAsStateWithLifecycle()
    val isServiceRunning by viewModel.isServiceRunning.collectAsStateWithLifecycle()
    val locationTimeInfo by viewModel.locationTimeInfo.collectAsStateWithLifecycle()
    val activeTimeZone = remember(locationTimeInfo.zoneId) { locationTimeInfo.toTimeZone() }
    var dayTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(activeTimeZone.id) {
        while (true) {
            val nowMs = System.currentTimeMillis()
            val nextMidnightMs = Calendar.getInstance(activeTimeZone).apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis
            delay((nextMidnightMs - nowMs + 500L).coerceAtLeast(1000L))
            dayTick++
        }
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.syncTimeZoneFromDeviceLocation(granted)
    }

    val config = (configState as? UiState.Success)?.data ?: BotConfig()
    val logs = (logsState as? UiState.Success)?.data.orEmpty()

    val metrics = remember(logs, locationTimeInfo.zoneId, dayTick) {
        val initialCapital = 10000.0
        val startOfDaySec = Calendar.getInstance(activeTimeZone).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis / 1000L

        var wins = 0
        var netProfit = 0.0
        var grossWin = 0.0
        var grossLoss = 0.0
        var todayCount = 0
        var todayClosedPnl = 0.0
        var todayLosses = 0.0

        for (log in logs) {
            if (log.win) wins++
            val pnl = if (log.profitUsd.isFinite()) log.profitUsd else 0.0
            netProfit += pnl
            if (pnl > 0.0) grossWin += pnl else if (pnl < 0.0) grossLoss += abs(pnl)
            val ts = log.createdAt
            if (ts == null || ts.seconds >= startOfDaySec) {
                todayCount++
                todayClosedPnl += pnl
                if (!log.win) todayLosses += abs(pnl)
            }
        }

        val totalTrades = logs.size
        val winRate = if (totalTrades > 0) (wins * 100.0) / totalTrades else 0.0
        val currentBalance = (initialCapital + netProfit).coerceAtLeast(0.0)
        val roiPercent = (netProfit / initialCapital) * 100.0
        val profitFactor = if (grossLoss > 0.0) grossWin / grossLoss else if (grossWin > 0.0) 9.99 else 0.0
        val startOfDayBalance = (initialCapital + netProfit - todayClosedPnl).coerceAtLeast(100.0)
        val dailyDrawdown = ((todayLosses / startOfDayBalance) * 100.0).coerceIn(0.0, 100.0)

        val eqPoints = if (logs.isNotEmpty()) {
            val pts = ArrayList<Double>(logs.size + 1)
            var eq = initialCapital
            pts.add(eq)
            for (idx in logs.indices.reversed()) {
                val p = logs[idx].profitUsd
                eq = (eq + (if (p.isFinite()) p else 0.0)).coerceAtLeast(0.0)
                pts.add(eq)
            }
            pts
        } else {
            emptyList()
        }

        DashboardMetrics(
            totalTrades = totalTrades,
            winRate = winRate,
            netProfit = netProfit,
            currentBalanceUsd = currentBalance,
            roiPercent = roiPercent,
            todayTradeCount = todayCount,
            todayClosedPnlUsd = todayClosedPnl,
            profitFactor = profitFactor,
            dailyDrawdownPct = dailyDrawdown,
            startOfDayBalanceUsd = startOfDayBalance,
            equityPoints = eqPoints
        )
    }

    val floatingPnlUsd = remember(activePositions) {
        activePositions.sumOf { if (it.floatingPnlUsd.isFinite()) it.floatingPnlUsd else 0.0 }
    }
    val equityUsd = (metrics.currentBalanceUsd + floatingPnlUsd).coerceAtLeast(0.0)
    val dailyPnlUsd = metrics.todayClosedPnlUsd + floatingPnlUsd
    val equityPoints = remember(metrics.equityPoints, equityUsd) {
        if (metrics.equityPoints.isNotEmpty()) metrics.equityPoints else listOf(10000.0, equityUsd)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (configState is UiState.Error) {
            item {
                ErrorBanner(
                    message = (configState as UiState.Error).message,
                    onRetry = { viewModel.retryCloudSync() }
                )
            }
        }
        if (logsState is UiState.Error) {
            item {
                ErrorBanner(
                    message = (logsState as UiState.Error).message,
                    onRetry = { viewModel.retryCloudSync() }
                )
            }
        }

        // Live Quote & 24/7 Cloud Bot Status Header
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
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "XAUUSD",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    color = if (config.botRunning) MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(if (config.botRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        )
                                        Text(
                                            text = when {
                                                config.botRunning && isServiceRunning -> strings.bgServiceActiveBadge
                                                config.botRunning -> strings.botRunning247
                                                else -> strings.botPaused
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (config.botRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            val directionShortLabel = when (config.tradeDirection) {
                                "LONG_ONLY" -> "LONG"
                                "SHORT_ONLY" -> "SHORT"
                                else -> "LONG/SHORT"
                            }
                            val autoBadge = if (config.autoSelectBestStrategy) " • ${strings.autoAdaptActiveBadge}" else ""
                            Text(
                                text = "${config.strategyName} • $directionShortLabel • ${config.timeframe}$autoBadge • ${quote.regime}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = String.format(Locale.US, "%.2f", quote.bid),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${strings.spreadLabel}: ${String.format(Locale.US, "%.1f", quote.spreadPips)}p • ${config.heartbeatLatencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    // Live Location-Adjusted Clock Bar (isolated ticker prevents full-screen 1Hz recomposition)
                    DashboardLocationClockBar(
                        activeTimeZone = activeTimeZone,
                        locationTimeInfo = locationTimeInfo,
                        clockDesc = strings.localClockLabel,
                        syncDesc = strings.syncLocationTimeBtn,
                        onSyncClick = {
                            if (LocationTimeHelper.hasLocationPermission(context)) {
                                viewModel.syncTimeZoneFromDeviceLocation(true)
                            } else {
                                locationPermLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.toggleBotRunning() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (config.botRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("toggle_bot_button")
                        ) {
                            Icon(
                                imageVector = if (config.botRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = if (config.botRunning) strings.toggleBotStop else strings.toggleBotStart,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }

                        OutlinedButton(
                            onClick = { viewModel.executeManualScalp() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("execute_scalp_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = strings.executeScalpNow,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // Summary Cards: Current Balance, Active Trades, Daily Profit/Loss
        item {
            BotPerformanceSummarySection(
                currentBalanceUsd = metrics.currentBalanceUsd,
                equityUsd = equityUsd,
                roiPercent = metrics.roiPercent,
                activePositions = activePositions,
                dailyPnlUsd = dailyPnlUsd,
                todayTradeCount = metrics.todayTradeCount,
                botRunning = config.botRunning,
                isWideLayout = isWideLayout,
                startOfDayBalanceUsd = metrics.startOfDayBalanceUsd
            )
        }

        if (activePositions.isNotEmpty()) {
            item {
                Text(
                    text = "${strings.openPositionsTitle} (${activePositions.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            items(activePositions, key = { it.id }) { pos ->
                ActivePositionRow(
                    position = pos,
                    onCloseClick = { viewModel.closeActivePosition(pos.id) }
                )
            }
        }

        // KPI Performance Cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiMetricCard(
                    title = strings.winRateLabel,
                    value = "${String.format(Locale.US, "%.1f", metrics.winRate)}%",
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                KpiMetricCard(
                    title = strings.netProfitLabel,
                    value = formatSignedUsd(metrics.netProfit),
                    accent = if (metrics.netProfit >= -0.005) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                KpiMetricCard(
                    title = strings.profitFactorLabel,
                    value = String.format(Locale.US, "%.2f", metrics.profitFactor),
                    accent = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Live Candlestick + EMA + VWAP Chart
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.liveChartTitle,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "EMA ${config.emaFastPeriod}/${config.emaSlowPeriod} • RSI ${String.format(Locale.US, "%.1f", quote.rsi7)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    XauusdCandlestickChart(candles = candles)
                }
            }
        }

        // Risk Guard & Equity Curve (Responsive 2-column on wide screens)
        item {
            if (isWideLayout) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    RiskGuardCard(
                        config = config,
                        quoteSpread = quote.spreadPips,
                        dailyDrawdownPct = metrics.dailyDrawdownPct,
                        onOpenRiskManagement = onOpenRiskManagement,
                        modifier = Modifier.weight(1f)
                    )
                    EquityCurveCard(
                        title = strings.equityCurveTitle,
                        equityPoints = equityPoints,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    RiskGuardCard(
                        config = config,
                        quoteSpread = quote.spreadPips,
                        dailyDrawdownPct = metrics.dailyDrawdownPct,
                        onOpenRiskManagement = onOpenRiskManagement,
                        modifier = Modifier.fillMaxWidth()
                    )
                    EquityCurveCard(
                        title = strings.equityCurveTitle,
                        equityPoints = equityPoints,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Trade History Section (LazyColumn of past transactions)
        item(key = "trade_history_section") {
            TradeHistorySection(
                logs = logs,
                isLoading = logsState is UiState.Loading,
                timeZone = activeTimeZone,
                zoneShortLabel = locationTimeInfo.shortLabel
            )
        }
    }
}

@Composable
private fun KpiMetricCard(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RiskGuardCard(
    config: BotConfig,
    quoteSpread: Double,
    dailyDrawdownPct: Double,
    onOpenRiskManagement: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val ddRatio = (dailyDrawdownPct / config.maxDailyDrawdownPercent.coerceAtLeast(0.5)).toFloat().coerceIn(0f, 1f)
    val spreadOk = quoteSpread <= config.maxSpreadPips

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = strings.riskGuardTitle,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = strings.riskGuardTitle,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                TextButton(
                    onClick = onOpenRiskManagement,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("open_risk_management_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text = strings.riskSettingsBtn,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.dailyDrawdownUsed,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${String.format(Locale.US, "%.2f", dailyDrawdownPct)}% / ${String.format(Locale.US, "%.1f", config.maxDailyDrawdownPercent)}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (ddRatio > 0.75f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                    )
                }
                LinearProgressIndicator(
                    progress = { ddRatio },
                    color = if (ddRatio > 0.75f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusChip(
                    icon = Icons.Rounded.Speed,
                    text = "${strings.spreadGuardActive}: ${String.format(Locale.US, "%.1f", quoteSpread)}/${String.format(Locale.US, "%.1f", config.maxSpreadPips)}p",
                    healthy = spreadOk,
                    modifier = Modifier.weight(1f)
                )
                StatusChip(
                    icon = Icons.Rounded.CloudDone,
                    text = config.cloudServerRegion,
                    healthy = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun EquityCurveCard(
    title: String,
    equityPoints: List<Double>,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            EquityCurveChart(points = equityPoints)
        }
    }
}

@Composable
private fun StatusChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    healthy: Boolean,
    modifier: Modifier = Modifier
) {
    val contentColor = if (healthy) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
    Surface(
        color = contentColor.copy(alpha = 0.13f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CompactTradeRow(trade: TradeLog) {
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
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${trade.symbol} ${trade.side}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (trade.side == "BUY") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "${String.format(Locale.US, "%.2f", trade.lotSize)} lot • ${trade.executionLatencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${String.format(Locale.US, "%.2f", trade.entryPrice)} → ${String.format(Locale.US, "%.2f", trade.exitPrice)} (${String.format(Locale.US, "%+.1f", trade.pips)}p)",
                    style = MaterialTheme.typography.bodyMedium,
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
    }
}

@Composable
private fun DashboardLocationClockBar(
    activeTimeZone: TimeZone,
    locationTimeInfo: LocationTimeInfo,
    clockDesc: String,
    syncDesc: String,
    onSyncClick: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onSyncClick)
            .minimumInteractiveComponentSize()
            .testTag("dashboard_location_clock_chip")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = clockDesc,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${LocationTimeHelper.formatClock(activeTimeZone, nowMs)} ${locationTimeInfo.shortLabel}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "• ${locationTimeInfo.locationName} (${locationTimeInfo.offsetLabel})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.MyLocation,
                contentDescription = syncDesc,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun ErrorBanner(
    message: String,
    onRetry: (() -> Unit)? = null
) {
    val strings = LocalStrings.current
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            if (onRetry != null) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("retry_sync_button")
                ) {
                    Text(
                        text = strings.retrySyncBtn,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
