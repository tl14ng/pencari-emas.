package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.i18n.LocalStrings
import com.example.data.model.BotConfig
import com.example.data.quant.XauusdScalpingEngine
import com.example.ui.viewmodel.TradingViewModel
import com.example.ui.viewmodel.UiState
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val DAILY_LOSS_PRESETS = listOf(1.5, 3.0, 5.0, 10.0)
private val STOP_LOSS_PRESETS = listOf(0.5, 1.0, 2.0, 3.0)
private val TRADE_SIZE_PRESETS = listOf(0.05, 0.15, 0.50, 1.00, 2.00)

@Composable
fun RiskManagementScreen(
    viewModel: TradingViewModel,
    onBack: () -> Unit
) {
    val configState by viewModel.botConfigState.collectAsStateWithLifecycle()
    val logsState by viewModel.tradeLogsState.collectAsStateWithLifecycle()
    val quote by viewModel.quote.collectAsStateWithLifecycle()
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

    val logs = (logsState as? UiState.Success)?.data.orEmpty()
    val currentBalanceUsd = remember(logs) {
        (10000.0 + logs.sumOf { if (it.profitUsd.isFinite()) it.profitUsd else 0.0 }).coerceAtLeast(100.0)
    }
    val dailyDrawdownPct = remember(logs, locationTimeInfo.zoneId, dayTick) {
        viewModel.computeDailyDrawdownPct(logs)
    }

    RiskManagementContent(
        configState = configState,
        currentBalanceUsd = currentBalanceUsd,
        dailyDrawdownPct = dailyDrawdownPct,
        atr14 = quote.atr14,
        onBack = onBack,
        onSaveRiskSettings = { updated -> viewModel.saveBotConfig(updated) },
        onRetryCloudSync = { viewModel.retryCloudSync() }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RiskManagementContent(
    configState: UiState<BotConfig>,
    currentBalanceUsd: Double,
    dailyDrawdownPct: Double,
    atr14: Double,
    onBack: () -> Unit,
    onSaveRiskSettings: (BotConfig) -> Unit,
    onRetryCloudSync: (() -> Unit)? = null
) {
    val strings = LocalStrings.current
    val configLoaded = configState is UiState.Success
    val cloudConfig = (configState as? UiState.Success)?.data ?: BotConfig()

    var lastSyncedConfig by remember { mutableStateOf<BotConfig?>(null) }
    var hasUserEdited by remember { mutableStateOf(false) }
    var dailyLossLimitDraft by remember { mutableDoubleStateOf(cloudConfig.maxDailyDrawdownPercent) }
    var dailyLossText by remember { mutableStateOf(formatDecimal(cloudConfig.maxDailyDrawdownPercent, 1)) }

    var stopLossPctDraft by remember { mutableDoubleStateOf(cloudConfig.maxRiskPercent) }
    var stopLossPctText by remember { mutableStateOf(formatDecimal(cloudConfig.maxRiskPercent, 1)) }

    var tradeSizeCapDraft by remember { mutableDoubleStateOf(cloudConfig.lotSize) }
    var tradeSizeCapText by remember { mutableStateOf(formatDecimal(cloudConfig.lotSize, 2)) }

    var slAtrMultDraft by remember { mutableDoubleStateOf(cloudConfig.stopLossAtrMult) }
    var trailingStopDraft by remember { mutableDoubleStateOf(cloudConfig.trailingStopPips) }
    var maxSpreadDraft by remember { mutableDoubleStateOf(cloudConfig.maxSpreadPips) }

    fun applyDraftFromConfig(cfg: BotConfig) {
        dailyLossLimitDraft = cfg.maxDailyDrawdownPercent.coerceIn(0.5, 30.0)
        dailyLossText = formatDecimal(dailyLossLimitDraft, 1)
        stopLossPctDraft = cfg.maxRiskPercent.coerceIn(0.1, 10.0)
        stopLossPctText = formatDecimal(stopLossPctDraft, 1)
        tradeSizeCapDraft = cfg.lotSize.coerceIn(0.01, 100.0)
        tradeSizeCapText = formatDecimal(tradeSizeCapDraft, 2)
        slAtrMultDraft = cfg.stopLossAtrMult.coerceIn(0.5, 5.0)
        trailingStopDraft = cfg.trailingStopPips.coerceIn(0.0, 50.0)
        maxSpreadDraft = cfg.maxSpreadPips.coerceIn(0.5, 15.0)
    }

    LaunchedEffect(configState) {
        if (configState is UiState.Success && configState.data != lastSyncedConfig && (!hasUserEdited || lastSyncedConfig == null)) {
            applyDraftFromConfig(configState.data)
            lastSyncedConfig = configState.data
            hasUserEdited = false
        }
    }

    val parsedDailyLoss = dailyLossText.trim().replace(',', '.').toDoubleOrNull()
    val dailyLossValid = parsedDailyLoss != null && parsedDailyLoss in 0.5..30.0
    val parsedStopLossPct = stopLossPctText.trim().replace(',', '.').toDoubleOrNull()
    val stopLossValid = parsedStopLossPct != null && parsedStopLossPct in 0.1..10.0
    val parsedTradeSizeCap = tradeSizeCapText.trim().replace(',', '.').toDoubleOrNull()
    val tradeSizeValid = parsedTradeSizeCap != null && parsedTradeSizeCap in 0.01..100.0
    val allInputsValid = dailyLossValid && stopLossValid && tradeSizeValid

    val activeDailyLoss = (parsedDailyLoss ?: dailyLossLimitDraft).coerceIn(0.5, 30.0)
    val activeStopLossPct = (parsedStopLossPct ?: stopLossPctDraft).coerceIn(0.1, 10.0)
    val activeTradeSizeCap = (parsedTradeSizeCap ?: tradeSizeCapDraft).coerceIn(0.01, 100.0)

    val dailyLossUsd = currentBalanceUsd * (activeDailyLoss / 100.0)
    val maxLossPerOrderUsd = currentBalanceUsd * (activeStopLossPct / 100.0)
    val previewConfig = cloudConfig.copy(
        maxDailyDrawdownPercent = activeDailyLoss,
        maxRiskPercent = activeStopLossPct,
        lotSize = activeTradeSizeCap,
        stopLossAtrMult = slAtrMultDraft,
        trailingStopPips = trailingStopDraft,
        maxSpreadPips = maxSpreadDraft
    )
    val effectiveLot = XauusdScalpingEngine.computeEffectiveLotSize(
        config = previewConfig,
        stopLossDistancePrice = atr14.coerceAtLeast(0.65) * slAtrMultDraft,
        accountBalanceUsd = currentBalanceUsd
    )
    val ddRatio = (dailyDrawdownPct / activeDailyLoss).toFloat().coerceIn(0f, 1f)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("risk_management_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header with Back Navigation
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("risk_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = strings.navDashboard,
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.riskManagementTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = strings.riskManagementSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (configState is UiState.Error) {
            item {
                ErrorBanner(configState.message, onRetry = onRetryCloudSync)
            }
        } else if (configState is UiState.Loading) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Hero Risk Overview Banner
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                tonalElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                    .testTag("risk_overview_card")
            ) {
                Box(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.surface,
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                )
                            )
                        )
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = strings.equityShieldArmed,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "${formatDecimal(dailyDrawdownPct, 2)}% / ${formatDecimal(activeDailyLoss, 1)}%",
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RiskPreviewPill(
                                label = strings.riskBudgetPrefix,
                                value = "$${String.format(Locale.US, "%,.0f", dailyLossUsd)}",
                                accent = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            RiskPreviewPill(
                                label = strings.maxLossPerOrderPrefix,
                                value = "$${String.format(Locale.US, "%,.0f", maxLossPerOrderUsd)}",
                                accent = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            RiskPreviewPill(
                                label = strings.effectiveLotPreviewPrefix,
                                value = "${formatDecimal(effectiveLot, 2)}L",
                                accent = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // 1. Maximum Daily Loss Limit
        item {
            RiskControlCard(
                title = strings.maxDailyLossLimitTitle,
                description = strings.maxDailyLossLimitDesc,
                icon = Icons.Rounded.WarningAmber,
                iconTint = MaterialTheme.colorScheme.error,
                badgeText = "${formatDecimal(activeDailyLoss, 1)}% ($${String.format(Locale.US, "%,.0f", dailyLossUsd)})"
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DAILY_LOSS_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = abs(activeDailyLoss - preset) < 0.05,
                            onClick = {
                                hasUserEdited = true
                                dailyLossLimitDraft = preset
                                dailyLossText = formatDecimal(preset, 1)
                            },
                            label = { Text("${formatDecimal(preset, 1)}%") },
                            modifier = Modifier.testTag("daily_loss_preset_${formatDecimal(preset, 1)}")
                        )
                    }
                }

                Slider(
                    value = activeDailyLoss.toFloat().coerceIn(0.5f, 30.0f),
                    onValueChange = { value ->
                        hasUserEdited = true
                        val rounded = (value * 2.0).roundToInt() / 2.0
                        dailyLossLimitDraft = rounded.coerceIn(0.5, 30.0)
                        dailyLossText = formatDecimal(dailyLossLimitDraft, 1)
                    },
                    valueRange = 0.5f..30.0f,
                    modifier = Modifier.testTag("daily_loss_limit_slider")
                )

                OutlinedTextField(
                    value = dailyLossText,
                    onValueChange = { raw ->
                        hasUserEdited = true
                        dailyLossText = raw.take(6)
                        raw.trim().replace(',', '.').toDoubleOrNull()?.let {
                            if (it in 0.5..30.0) dailyLossLimitDraft = it
                        }
                    },
                    label = { Text("${strings.maxDailyDdLabel} (0.5 - 30.0)") },
                    suffix = { Text("%") },
                    isError = !dailyLossValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("daily_loss_limit_input")
                )
            }
        }

        // 2. Stop-Loss Percentage
        item {
            RiskControlCard(
                title = strings.stopLossPercentTitle,
                description = strings.stopLossPercentDesc,
                icon = Icons.Rounded.Shield,
                iconTint = MaterialTheme.colorScheme.primary,
                badgeText = "${formatDecimal(activeStopLossPct, 1)}% ($${String.format(Locale.US, "%,.0f", maxLossPerOrderUsd)})"
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    STOP_LOSS_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = abs(activeStopLossPct - preset) < 0.05,
                            onClick = {
                                hasUserEdited = true
                                stopLossPctDraft = preset
                                stopLossPctText = formatDecimal(preset, 1)
                            },
                            label = { Text("${formatDecimal(preset, 1)}%") },
                            modifier = Modifier.testTag("stop_loss_preset_${formatDecimal(preset, 1)}")
                        )
                    }
                }

                Slider(
                    value = activeStopLossPct.toFloat().coerceIn(0.1f, 10.0f),
                    onValueChange = { value ->
                        hasUserEdited = true
                        val rounded = (value * 10.0).roundToInt() / 10.0
                        stopLossPctDraft = rounded.coerceIn(0.1, 10.0)
                        stopLossPctText = formatDecimal(stopLossPctDraft, 1)
                    },
                    valueRange = 0.1f..10.0f,
                    modifier = Modifier.testTag("stop_loss_percent_slider")
                )

                OutlinedTextField(
                    value = stopLossPctText,
                    onValueChange = { raw ->
                        hasUserEdited = true
                        stopLossPctText = raw.take(6)
                        raw.trim().replace(',', '.').toDoubleOrNull()?.let {
                            if (it in 0.1..10.0) stopLossPctDraft = it
                        }
                    },
                    label = { Text("${strings.riskPerTradeLabel} (0.1 - 10.0)") },
                    suffix = { Text("%") },
                    isError = !stopLossValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stop_loss_percent_input")
                )

                RiskSubSlider(
                    label = strings.slAtrLabel,
                    valueText = "${formatDecimal(slAtrMultDraft, 2)}x",
                    value = slAtrMultDraft.toFloat(),
                    range = 0.5f..5.0f,
                    onValueChange = {
                        hasUserEdited = true
                        slAtrMultDraft = (it * 100.0).roundToInt() / 100.0
                    }
                )

                RiskSubSlider(
                    label = strings.trailingStopLabel,
                    valueText = "${formatDecimal(trailingStopDraft, 1)}p",
                    value = trailingStopDraft.toFloat(),
                    range = 0.0f..50.0f,
                    onValueChange = {
                        hasUserEdited = true
                        trailingStopDraft = (it * 10.0).roundToInt() / 10.0
                    }
                )
            }
        }

        // 3. Trade Size Cap
        item {
            RiskControlCard(
                title = strings.tradeSizeCapTitle,
                description = strings.tradeSizeCapDesc,
                icon = Icons.Rounded.Layers,
                iconTint = MaterialTheme.colorScheme.tertiary,
                badgeText = "${formatDecimal(activeTradeSizeCap, 2)} lot"
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TRADE_SIZE_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = abs(activeTradeSizeCap - preset) < 0.005,
                            onClick = {
                                hasUserEdited = true
                                tradeSizeCapDraft = preset
                                tradeSizeCapText = formatDecimal(preset, 2)
                            },
                            label = { Text("${formatDecimal(preset, 2)}L") },
                            modifier = Modifier.testTag("trade_size_preset_${formatDecimal(preset, 2)}")
                        )
                    }
                }

                Slider(
                    value = activeTradeSizeCap.toFloat().coerceIn(0.01f, 5.0f),
                    onValueChange = { value ->
                        hasUserEdited = true
                        val rounded = (value * 100.0).roundToInt() / 100.0
                        tradeSizeCapDraft = rounded.coerceIn(0.01, 5.0)
                        tradeSizeCapText = formatDecimal(tradeSizeCapDraft, 2)
                    },
                    valueRange = 0.01f..5.0f,
                    modifier = Modifier.testTag("trade_size_cap_slider")
                )

                OutlinedTextField(
                    value = tradeSizeCapText,
                    onValueChange = { raw ->
                        hasUserEdited = true
                        tradeSizeCapText = raw.take(7)
                        raw.trim().replace(',', '.').toDoubleOrNull()?.let {
                            if (it in 0.01..100.0) tradeSizeCapDraft = it
                        }
                    },
                    label = { Text("${strings.lotSizeLabel} (0.01 - 100.0)") },
                    suffix = { Text("lot") },
                    isError = !tradeSizeValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("trade_size_cap_input")
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${strings.maxSpreadLabel}: ${formatDecimal(maxSpreadDraft, 1)}p",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Slider(
                    value = maxSpreadDraft.toFloat().coerceIn(0.5f, 15.0f),
                    onValueChange = {
                        hasUserEdited = true
                        maxSpreadDraft = (it * 10.0).roundToInt() / 10.0
                    },
                    valueRange = 0.5f..15.0f
                )
            }
        }

        if (!allInputsValid) {
            item {
                ErrorBanner(strings.invalidRiskInputError)
            }
        }

        // Save & Reset Actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        hasUserEdited = false
                        onSaveRiskSettings(
                            cloudConfig.copy(
                                maxDailyDrawdownPercent = activeDailyLoss,
                                maxRiskPercent = activeStopLossPct,
                                lotSize = activeTradeSizeCap,
                                stopLossAtrMult = slAtrMultDraft,
                                trailingStopPips = trailingStopDraft,
                                maxSpreadPips = maxSpreadDraft
                            )
                        )
                    },
                    enabled = configLoaded && allInputsValid,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("save_risk_settings_button")
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.saveRiskSettingsBtn,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center
                    )
                }

                OutlinedButton(
                    onClick = {
                        hasUserEdited = true
                        dailyLossLimitDraft = 3.0
                        dailyLossText = "3.0"
                        stopLossPctDraft = 1.0
                        stopLossPctText = "1.0"
                        tradeSizeCapDraft = 0.15
                        tradeSizeCapText = "0.15"
                        slAtrMultDraft = 1.6
                        trailingStopDraft = 8.0
                        maxSpreadDraft = 3.0
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reset_risk_defaults_button")
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.resetSafeDefaultsBtn,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun RiskControlCard(
    title: String,
    description: String,
    icon: ImageVector,
    iconTint: Color,
    badgeText: String,
    content: @Composable () -> Unit
) {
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(imageVector = icon, contentDescription = null, tint = iconTint)
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Surface(
                    color = iconTint.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = iconTint,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            content()
        }
    }
}

@Composable
private fun RiskPreviewPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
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
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RiskSubSlider(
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

private fun formatDecimal(value: Double, decimals: Int): String =
    String.format(Locale.US, "%.${decimals}f", value)
