package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.i18n.LocalStrings
import com.example.data.model.ActiveTradePosition
import com.example.data.model.formatSignedUsd
import java.util.Locale

@Composable
fun BotPerformanceSummarySection(
    currentBalanceUsd: Double,
    equityUsd: Double,
    roiPercent: Double,
    activePositions: List<ActiveTradePosition>,
    dailyPnlUsd: Double,
    todayTradeCount: Int,
    botRunning: Boolean,
    isWideLayout: Boolean,
    startOfDayBalanceUsd: Double = 10000.0,
    modifier: Modifier = Modifier
) {
    val floatingPnlUsd = activePositions.sumOf { it.floatingPnlUsd }
    val activeLotTotal = activePositions.sumOf { it.lotSize }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val useThreeColumns = isWideLayout && maxWidth >= 680.dp
        if (useThreeColumns) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CurrentBalanceCard(
                    currentBalanceUsd = currentBalanceUsd,
                    equityUsd = equityUsd,
                    roiPercent = roiPercent,
                    modifier = Modifier.weight(1.25f)
                )
                ActiveTradesSummaryCard(
                    activeCount = activePositions.size,
                    totalLots = activeLotTotal,
                    floatingPnlUsd = floatingPnlUsd,
                    botRunning = botRunning,
                    modifier = Modifier.weight(1f)
                )
                DailyProfitLossSummaryCard(
                    dailyPnlUsd = dailyPnlUsd,
                    todayTradeCount = todayTradeCount,
                    baseBalanceUsd = startOfDayBalanceUsd,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CurrentBalanceCard(
                    currentBalanceUsd = currentBalanceUsd,
                    equityUsd = equityUsd,
                    roiPercent = roiPercent,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ActiveTradesSummaryCard(
                        activeCount = activePositions.size,
                        totalLots = activeLotTotal,
                        floatingPnlUsd = floatingPnlUsd,
                        botRunning = botRunning,
                        modifier = Modifier.weight(1f)
                    )
                    DailyProfitLossSummaryCard(
                        dailyPnlUsd = dailyPnlUsd,
                        todayTradeCount = todayTradeCount,
                        baseBalanceUsd = startOfDayBalanceUsd,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun CurrentBalanceCard(
    currentBalanceUsd: Double,
    equityUsd: Double,
    roiPercent: Double,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val roiPositive = roiPercent >= -0.005
    val roiColor by animateColorAsState(
        targetValue = if (roiPositive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
        animationSpec = spring(),
        label = "roi_color"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 4.dp,
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
            .testTag("summary_card_current_balance")
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountBalanceWallet,
                                    contentDescription = strings.currentBalanceLabel,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = strings.currentBalanceLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        color = roiColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "${if (roiPercent >= 0) "+" else ""}${String.format(Locale.US, "%.2f", roiPercent)}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = roiColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = "$${String.format(Locale.US, "%,.2f", currentBalanceUsd)}",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${strings.equityLabel}: $${String.format(Locale.US, "%,.2f", equityUsd)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "USD • MT5",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun ActiveTradesSummaryCard(
    activeCount: Int,
    totalLots: Double,
    floatingPnlUsd: Double,
    botRunning: Boolean,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val hasActive = activeCount > 0
    val floatingColor = if (floatingPnlUsd >= -0.005) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 2.dp,
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            .testTag("summary_card_active_trades")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SwapVert,
                            contentDescription = strings.activeTradesLabel,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                hasActive -> MaterialTheme.colorScheme.secondary
                                botRunning -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                )
            }

            Text(
                text = strings.activeTradesLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = if (hasActive) "$activeCount (${String.format(Locale.US, "%.2f", totalLots)}L)" else strings.zeroOpenLabel,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = if (hasActive) {
                    "${strings.floatingLabel}: ${formatSignedUsd(floatingPnlUsd)}"
                } else {
                    strings.noActiveTradesHint
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (hasActive) floatingColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun DailyProfitLossSummaryCard(
    dailyPnlUsd: Double,
    todayTradeCount: Int,
    baseBalanceUsd: Double,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val isProfit = dailyPnlUsd >= -0.005
    val accent by animateColorAsState(
        targetValue = if (isProfit) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
        animationSpec = spring(),
        label = "daily_pnl_accent"
    )
    val dailyPct = if (baseBalanceUsd > 0.0) (dailyPnlUsd / baseBalanceUsd) * 100.0 else 0.0

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 2.dp,
        modifier = modifier
            .border(1.dp, accent.copy(alpha = 0.38f), RoundedCornerShape(20.dp))
            .testTag("summary_card_daily_pnl")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = accent.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isProfit) Icons.AutoMirrored.Rounded.TrendingUp else Icons.AutoMirrored.Rounded.TrendingDown,
                            contentDescription = strings.dailyProfitLossLabel,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = "${if (dailyPct >= -0.005) "+" else ""}${String.format(Locale.US, "%.2f", dailyPct)}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = strings.dailyProfitLossLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = formatSignedUsd(dailyPnlUsd),
                style = MaterialTheme.typography.headlineSmall,
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "$todayTradeCount ${strings.todayTradesSummary}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ActivePositionRow(
    position: ActiveTradePosition,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val isBuy = position.side == "BUY"
    val sideColor = if (isBuy) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
    val pnlColor = if (position.floatingPnlUsd >= -0.005) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = sideColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                            contentDescription = position.side,
                            tint = sideColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${position.symbol} ${position.side} • ${String.format(Locale.US, "%.2f", position.lotSize)} lot",
                        style = MaterialTheme.typography.labelLarge,
                        color = sideColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Entry ${String.format(Locale.US, "%.2f", position.entryPrice)} • SL ${String.format(Locale.US, "%.2f", position.stopLoss)} / TP ${String.format(Locale.US, "%.2f", position.takeProfit)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatSignedUsd(position.floatingPnlUsd),
                        style = MaterialTheme.typography.titleMedium,
                        color = pnlColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${String.format(Locale.US, "%+.1f", position.floatingPips)}p",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = onCloseClick,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.closeTradeBtn,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(strings.closeTradeBtn, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
