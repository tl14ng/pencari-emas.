package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.i18n.AppStrings
import com.example.core.i18n.LocalStrings
import com.example.data.model.AiStrategy
import com.example.data.model.AppLanguage
import com.example.data.model.BotConfig
import com.example.data.model.MarketQuote
import com.example.data.model.StrategyRecommendation
import com.example.data.model.VALID_STRATEGY_MODES
import com.example.data.model.VALID_TRADE_DIRECTIONS
import com.example.ui.viewmodel.TradingViewModel
import com.example.ui.viewmodel.UiState
import java.util.Locale
import kotlin.math.roundToInt

private val TIMEFRAME_OPTIONS = listOf("M1", "M5", "M15")
private val SESSION_OPTIONS = listOf("LONDON_NY", "ALL_24H", "LONDON", "NEW_YORK")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StrategyAiScreen(viewModel: TradingViewModel) {
    val strings = LocalStrings.current
    val configState by viewModel.botConfigState.collectAsStateWithLifecycle()
    val aiListState by viewModel.aiStrategiesState.collectAsStateWithLifecycle()
    val aiLoading by viewModel.aiDiscoveryLoading.collectAsStateWithLifecycle()
    val recommendation by viewModel.recommendedStrategy.collectAsStateWithLifecycle()
    val quote by viewModel.quote.collectAsStateWithLifecycle()
    val prefs by viewModel.userPrefs.collectAsStateWithLifecycle()

    val cloudConfig = (configState as? UiState.Success)?.data ?: BotConfig()

    var lastSyncedConfig by remember { mutableStateOf<BotConfig?>(null) }
    var hasUserEdited by remember { mutableStateOf(false) }
    var strategyName by remember { mutableStateOf(cloudConfig.strategyName) }
    var strategyMode by remember { mutableStateOf(cloudConfig.strategyMode) }
    var tradeDirection by remember { mutableStateOf(cloudConfig.tradeDirection) }
    var timeframe by remember { mutableStateOf(cloudConfig.timeframe) }
    var sessionFilter by remember { mutableStateOf(cloudConfig.sessionFilter) }
    var lotSize by remember { mutableDoubleStateOf(cloudConfig.lotSize) }
    var maxRiskPct by remember { mutableDoubleStateOf(cloudConfig.maxRiskPercent) }
    var maxDailyDdPct by remember { mutableDoubleStateOf(cloudConfig.maxDailyDrawdownPercent) }
    var maxSpreadPips by remember { mutableDoubleStateOf(cloudConfig.maxSpreadPips) }
    var trailingStopPips by remember { mutableDoubleStateOf(cloudConfig.trailingStopPips) }
    var emaFast by remember { mutableLongStateOf(cloudConfig.emaFastPeriod) }
    var emaSlow by remember { mutableLongStateOf(cloudConfig.emaSlowPeriod) }
    var rsiPeriod by remember { mutableLongStateOf(cloudConfig.rsiPeriod) }
    var slAtr by remember { mutableDoubleStateOf(cloudConfig.stopLossAtrMult) }
    var tpAtr by remember { mutableDoubleStateOf(cloudConfig.takeProfitAtrMult) }

    fun syncFormFromConfig(cfg: BotConfig) {
        strategyName = cfg.strategyName
        strategyMode = cfg.strategyMode
        tradeDirection = cfg.tradeDirection
        timeframe = cfg.timeframe
        sessionFilter = cfg.sessionFilter
        lotSize = cfg.lotSize
        maxRiskPct = cfg.maxRiskPercent
        maxDailyDdPct = cfg.maxDailyDrawdownPercent
        maxSpreadPips = cfg.maxSpreadPips
        trailingStopPips = cfg.trailingStopPips
        emaFast = cfg.emaFastPeriod
        emaSlow = cfg.emaSlowPeriod
        rsiPeriod = cfg.rsiPeriod
        slAtr = cfg.stopLossAtrMult
        tpAtr = cfg.takeProfitAtrMult
    }

    LaunchedEffect(configState) {
        val loaded = (configState as? UiState.Success)?.data
        if (loaded != null && loaded != lastSyncedConfig && (!hasUserEdited || lastSyncedConfig == null)) {
            syncFormFromConfig(loaded)
            lastSyncedConfig = loaded
            hasUserEdited = false
        }
    }

    val aiStrategies = (aiListState as? UiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        (configState as? UiState.Error)?.let { err ->
            item { ErrorBanner(err.message, onRetry = { viewModel.retryCloudSync() }) }
        }
        (aiListState as? UiState.Error)?.let { err ->
            item { ErrorBanner(err.message, onRetry = { viewModel.retryCloudSync() }) }
        }

        // Best Strategy for Current Market Conditions Card
        item {
            BestMarketStrategyCard(
                recommendation = recommendation,
                quote = quote,
                language = prefs.language,
                autoSelectEnabled = cloudConfig.autoSelectBestStrategy,
                enabled = configState is UiState.Success,
                strings = strings,
                onPickBest = {
                    hasUserEdited = false
                    viewModel.selectAndApplyBestStrategy()
                    syncFormFromConfig(recommendation.applyTo(cloudConfig))
                },
                onToggleAutoSelect = { enabled ->
                    hasUserEdited = false
                    viewModel.setAutoSelectBestStrategy(enabled)
                }
            )
        }

        // AI Strategy Discovery Hero Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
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
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = strings.aiDiscoveryTitle,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = strings.aiDiscoveryTitle,
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Text(
                        text = strings.aiDiscoveryDesc,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.discoverAiStrategy() },
                            enabled = !aiLoading,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("discover_ai_strategy_button")
                        ) {
                            if (aiLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(strings.discoveringAi, style = MaterialTheme.typography.labelLarge)
                            } else {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(strings.discoverStrategyBtn, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        if (aiStrategies.isNotEmpty()) {
            itemsIndexed(aiStrategies, key = { idx, item -> item.id.ifBlank { "ai_$idx" } }) { _, aiStrategy ->
                AiStrategyCard(
                    strategy = aiStrategy,
                    strings = strings,
                    enabled = configState is UiState.Success,
                    onApply = {
                        hasUserEdited = false
                        viewModel.applyAiStrategy(aiStrategy)
                        strategyName = aiStrategy.title.take(80)
                        strategyMode = aiStrategy.recommendedMode
                        tradeDirection = aiStrategy.recommendedDirection
                        emaFast = aiStrategy.emaFast
                        emaSlow = aiStrategy.emaSlow
                        rsiPeriod = aiStrategy.rsiPeriod
                        slAtr = aiStrategy.stopLossAtrMult
                        tpAtr = aiStrategy.takeProfitAtrMult
                        maxSpreadPips = aiStrategy.maxSpreadPips
                    }
                )
            }
        }

        // Strategy Customizer Card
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
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text(strings.strategyCustomizerTitle, style = MaterialTheme.typography.titleLarge)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            hasUserEdited = false
                            viewModel.applyHighWinRateScalpPreset()
                            strategyName = "Aurum Micro-Scalp 95"
                            strategyMode = "VWAP_EMA_SCALP"
                            tradeDirection = "BOTH"
                            timeframe = "M1"
                            emaFast = 8L
                            emaSlow = 21L
                            rsiPeriod = 7L
                            slAtr = 1.8
                            tpAtr = 0.55
                            maxSpreadPips = 2.8
                            trailingStopPips = 6.0
                        },
                        enabled = configState is UiState.Success,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("preset_high_wr_button")
                    ) {
                        Text(strings.presetScalpLabel)
                    }

                    OutlinedTextField(
                        value = strategyName,
                        onValueChange = {
                            hasUserEdited = true
                            strategyName = it.take(80)
                        },
                        label = { Text(strings.strategyNameLabel) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("strategy_name_input")
                    )

                    Text(strings.tradeDirectionLabel, style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VALID_TRADE_DIRECTIONS.forEach { dir ->
                            FilterChip(
                                selected = tradeDirection == dir,
                                onClick = {
                                    hasUserEdited = true
                                    tradeDirection = dir
                                },
                                label = {
                                    Text(
                                        text = directionLabel(dir, strings),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.testTag("direction_chip_$dir")
                            )
                        }
                    }

                    Text(strings.strategyModeLabel, style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VALID_STRATEGY_MODES.forEach { mode ->
                            FilterChip(
                                selected = strategyMode == mode,
                                onClick = {
                                    hasUserEdited = true
                                    strategyMode = mode
                                },
                                label = { Text(mode, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text(strings.timeframeSessionLabel, style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TIMEFRAME_OPTIONS.forEach { tf ->
                            FilterChip(
                                selected = timeframe == tf,
                                onClick = {
                                    hasUserEdited = true
                                    timeframe = tf
                                },
                                label = { Text(tf) }
                            )
                        }
                        SESSION_OPTIONS.forEach { sess ->
                            FilterChip(
                                selected = sessionFilter == sess,
                                onClick = {
                                    hasUserEdited = true
                                    sessionFilter = sess
                                },
                                label = { Text(sess, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    ParameterSlider(
                        label = strings.lotSizeLabel,
                        valueText = String.format(Locale.US, "%.2f", lotSize),
                        value = lotSize.toFloat(),
                        range = 0.01f..5.0f,
                        onValueChange = {
                            hasUserEdited = true
                            lotSize = (it * 100.0).roundToInt() / 100.0
                        }
                    )
                    ParameterSlider(
                        label = strings.riskPerTradeLabel,
                        valueText = "${String.format(Locale.US, "%.1f", maxRiskPct)}%",
                        value = maxRiskPct.toFloat(),
                        range = 0.1f..10.0f,
                        onValueChange = {
                            hasUserEdited = true
                            maxRiskPct = (it * 10.0).roundToInt() / 10.0
                        }
                    )
                    ParameterSlider(
                        label = strings.maxDailyDdLabel,
                        valueText = "${String.format(Locale.US, "%.1f", maxDailyDdPct)}%",
                        value = maxDailyDdPct.toFloat(),
                        range = 0.5f..30.0f,
                        onValueChange = {
                            hasUserEdited = true
                            maxDailyDdPct = (it * 10.0).roundToInt() / 10.0
                        }
                    )
                    ParameterSlider(
                        label = strings.maxSpreadLabel,
                        valueText = "${String.format(Locale.US, "%.1f", maxSpreadPips)}p",
                        value = maxSpreadPips.toFloat(),
                        range = 1.0f..8.0f,
                        onValueChange = {
                            hasUserEdited = true
                            maxSpreadPips = (it * 10.0).roundToInt() / 10.0
                        }
                    )
                    ParameterSlider(
                        label = strings.trailingStopLabel,
                        valueText = "${String.format(Locale.US, "%.1f", trailingStopPips)}p",
                        value = trailingStopPips.toFloat(),
                        range = 0.0f..35.0f,
                        onValueChange = {
                            hasUserEdited = true
                            trailingStopPips = (it * 10.0).roundToInt() / 10.0
                        }
                    )
                    ParameterSlider(
                        label = strings.emaFastLabel,
                        valueText = emaFast.toString(),
                        value = emaFast.toFloat(),
                        range = 3f..30f,
                        onValueChange = {
                            hasUserEdited = true
                            emaFast = it.roundToInt().toLong()
                            if (emaSlow < emaFast + 2L) emaSlow = maxOf(12L, emaFast + 2L)
                        }
                    )
                    ParameterSlider(
                        label = strings.emaSlowLabel,
                        valueText = emaSlow.toString(),
                        value = emaSlow.toFloat(),
                        range = 12f..120f,
                        onValueChange = {
                            hasUserEdited = true
                            emaSlow = maxOf(emaFast + 2L, it.roundToInt().toLong())
                        }
                    )
                    ParameterSlider(
                        label = strings.rsiPeriodLabel,
                        valueText = rsiPeriod.toString(),
                        value = rsiPeriod.toFloat(),
                        range = 5f..21f,
                        onValueChange = {
                            hasUserEdited = true
                            rsiPeriod = it.roundToInt().toLong()
                        }
                    )
                    ParameterSlider(
                        label = strings.slAtrLabel,
                        valueText = "${String.format(Locale.US, "%.2f", slAtr)}x",
                        value = slAtr.toFloat(),
                        range = 0.6f..3.5f,
                        onValueChange = {
                            hasUserEdited = true
                            slAtr = (it * 100.0).roundToInt() / 100.0
                        }
                    )
                    ParameterSlider(
                        label = strings.tpAtrLabel,
                        valueText = "${String.format(Locale.US, "%.2f", tpAtr)}x",
                        value = tpAtr.toFloat(),
                        range = 0.35f..3.0f,
                        onValueChange = {
                            hasUserEdited = true
                            tpAtr = (it * 100.0).roundToInt() / 100.0
                        }
                    )

                    Button(
                        onClick = {
                            hasUserEdited = false
                            viewModel.saveBotConfig(
                                cloudConfig.copy(
                                    strategyName = strategyName,
                                    strategyMode = strategyMode,
                                    tradeDirection = tradeDirection,
                                    autoSelectBestStrategy = false,
                                    timeframe = timeframe,
                                    sessionFilter = sessionFilter,
                                    lotSize = lotSize,
                                    maxRiskPercent = maxRiskPct,
                                    maxDailyDrawdownPercent = maxDailyDdPct,
                                    maxSpreadPips = maxSpreadPips,
                                    trailingStopPips = trailingStopPips,
                                    emaFastPeriod = emaFast,
                                    emaSlowPeriod = emaSlow,
                                    rsiPeriod = rsiPeriod,
                                    stopLossAtrMult = slAtr,
                                    takeProfitAtrMult = tpAtr
                                )
                            )
                        },
                        enabled = configState is UiState.Success,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("save_strategy_config_button")
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(strings.saveConfigBtn, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BestMarketStrategyCard(
    recommendation: StrategyRecommendation,
    quote: MarketQuote,
    language: AppLanguage,
    autoSelectEnabled: Boolean,
    enabled: Boolean,
    strings: AppStrings,
    onPickBest: () -> Unit,
    onToggleAutoSelect: (Boolean) -> Unit
) {
    val directionColor = when (recommendation.tradeDirection) {
        "LONG_ONLY" -> MaterialTheme.colorScheme.secondary
        "SHORT_ONLY" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            .testTag("best_strategy_card")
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
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                        contentDescription = strings.bestStrategyCardTitle,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = strings.bestStrategyCardTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "${recommendation.fitScore}% ${strings.fitScoreLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = recommendation.strategyName,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = directionColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = directionLabel(recommendation.tradeDirection, strings),
                        style = MaterialTheme.typography.labelSmall,
                        color = directionColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = recommendation.strategyMode,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "ATR ${String.format(Locale.US, "%.2f", quote.atr14)} • RSI ${String.format(Locale.US, "%.1f", quote.rsi7)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = if (language == AppLanguage.INDONESIAN) recommendation.rationaleId else recommendation.rationaleEn,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = "EMA ${recommendation.emaFastPeriod}/${recommendation.emaSlowPeriod} • SL ${String.format(Locale.US, "%.2f", recommendation.stopLossAtrMult)}x • TP ${String.format(Locale.US, "%.2f", recommendation.takeProfitAtrMult)}x • Spread <= ${String.format(Locale.US, "%.1f", recommendation.maxSpreadPips)}p",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )

            Button(
                onClick = onPickBest,
                enabled = enabled,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("pick_best_strategy_button")
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(strings.pickBestStrategyBtn, style = MaterialTheme.typography.labelLarge)
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = strings.autoAdaptStrategyLabel,
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = strings.autoAdaptStrategyDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoSelectEnabled,
                        enabled = enabled,
                        onCheckedChange = onToggleAutoSelect,
                        modifier = Modifier.testTag("auto_adapt_strategy_switch")
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiStrategyCard(
    strategy: AiStrategy,
    strings: AppStrings,
    enabled: Boolean,
    onApply: () -> Unit
) {
    val directionColor = when (strategy.recommendedDirection) {
        "LONG_ONLY" -> MaterialTheme.colorScheme.secondary
        "SHORT_ONLY" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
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
                Text(
                    text = strategy.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "${String.format(Locale.US, "%.1f", strategy.estimatedWinRate)}% WR • ${strategy.confidenceScore}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    color = directionColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = directionLabel(strategy.recommendedDirection, strings),
                        style = MaterialTheme.typography.labelSmall,
                        color = directionColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = strategy.recommendedMode,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = strategy.marketRegime,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = strategy.rationale,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "EMA ${strategy.emaFast}/${strategy.emaSlow} • RSI ${strategy.rsiPeriod} • SL ${String.format(Locale.US, "%.2f", strategy.stopLossAtrMult)}x • TP ${String.format(Locale.US, "%.2f", strategy.takeProfitAtrMult)}x • MaxSpread ${String.format(Locale.US, "%.1f", strategy.maxSpreadPips)}p",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
            OutlinedButton(
                onClick = onApply,
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("apply_ai_strategy_button")
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text(strings.applyStrategyBtn)
            }
        }
    }
}

private fun directionLabel(direction: String, strings: AppStrings): String = when (direction) {
    "LONG_ONLY" -> strings.directionLongOnlyLabel
    "SHORT_ONLY" -> strings.directionShortOnlyLabel
    else -> strings.directionBothLabel
}

@Composable
private fun ParameterSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}
