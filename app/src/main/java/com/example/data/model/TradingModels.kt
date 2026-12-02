package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ThemeMode { DARK, LIGHT, SYSTEM }
enum class AppLanguage { INDONESIAN, ENGLISH }

val VALID_STRATEGY_MODES = listOf("VWAP_EMA_SCALP", "LIQUIDITY_SWEEP", "ATR_BREAKOUT", "AI_ADAPTIVE")
val VALID_TRADE_DIRECTIONS = listOf("BOTH", "LONG_ONLY", "SHORT_ONLY")

@Keep
@IgnoreExtraProperties
data class BotConfig(
    @DocumentId val id: String = "",
    val userId: String = "",
    val botRunning: Boolean = false,
    val strategyName: String = "Aurum Micro-Scalp 95",
    val strategyMode: String = "VWAP_EMA_SCALP",
    val tradeDirection: String = "BOTH",
    val autoSelectBestStrategy: Boolean = false,
    val timeframe: String = "M1",
    val lotSize: Double = 0.15,
    val maxRiskPercent: Double = 1.0,
    val maxDailyDrawdownPercent: Double = 3.0,
    val stopLossAtrMult: Double = 1.6,
    val takeProfitAtrMult: Double = 0.65,
    val trailingStopPips: Double = 8.0,
    val maxSpreadPips: Double = 3.0,
    val emaFastPeriod: Long = 8L,
    val emaSlowPeriod: Long = 21L,
    val rsiPeriod: Long = 7L,
    val sessionFilter: String = "LONDON_NY",
    val cloudServerRegion: String = "SG-LOW-LATENCY",
    val heartbeatLatencyMs: Long = 14L,
    val telegramAlertsEnabled: Boolean = true,
    val pushAlertsEnabled: Boolean = true,
    val mt5BridgeUrl: String = "",
    val mt5AccountLogin: String = "",
    val encryptedSecretsBlob: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun sanitized(uid: String): BotConfig {
        val cleanFast = emaFastPeriod.coerceIn(3L, 50L)
        val cleanSlow = emaSlowPeriod.coerceIn(maxOf(cleanFast + 2L, 8L), 200L)
        return copy(
            userId = uid,
            strategyName = strategyName.trim().ifBlank { "Aurum Micro-Scalp 95" }.take(80),
            strategyMode = if (strategyMode in VALID_STRATEGY_MODES) strategyMode else "VWAP_EMA_SCALP",
            tradeDirection = if (tradeDirection in VALID_TRADE_DIRECTIONS) tradeDirection else "BOTH",
            timeframe = if (timeframe in listOf("M1", "M5", "M15")) timeframe else "M1",
            lotSize = lotSize.finiteOr(0.15).coerceIn(0.01, 100.0),
            maxRiskPercent = maxRiskPercent.finiteOr(1.0).coerceIn(0.1, 10.0),
            maxDailyDrawdownPercent = maxDailyDrawdownPercent.finiteOr(3.0).coerceIn(0.5, 30.0),
            stopLossAtrMult = stopLossAtrMult.finiteOr(1.6).coerceIn(0.5, 5.0),
            takeProfitAtrMult = takeProfitAtrMult.finiteOr(0.65).coerceIn(0.3, 8.0),
            trailingStopPips = trailingStopPips.finiteOr(8.0).coerceIn(0.0, 500.0),
            maxSpreadPips = maxSpreadPips.finiteOr(3.0).coerceIn(0.5, 50.0),
            emaFastPeriod = cleanFast,
            emaSlowPeriod = cleanSlow,
            rsiPeriod = rsiPeriod.coerceIn(5L, 30L),
            sessionFilter = if (sessionFilter in listOf("LONDON_NY", "ALL_24H", "LONDON", "NEW_YORK")) sessionFilter else "LONDON_NY",
            cloudServerRegion = cloudServerRegion.trim().let { if (it.length >= 2) it.take(40) else "SG-LOW-LATENCY" },
            heartbeatLatencyMs = heartbeatLatencyMs.coerceIn(1L, 5000L),
            mt5BridgeUrl = mt5BridgeUrl.trim().take(300),
            mt5AccountLogin = mt5AccountLogin.trim().take(40),
            encryptedSecretsBlob = encryptedSecretsBlob.take(2048)
        )
    }

    fun toCreateMap(uid: String): Map<String, Any> {
        val clean = sanitized(uid)
        return mapOf(
            "userId" to uid,
            "botRunning" to clean.botRunning,
            "strategyName" to clean.strategyName,
            "strategyMode" to clean.strategyMode,
            "tradeDirection" to clean.tradeDirection,
            "autoSelectBestStrategy" to clean.autoSelectBestStrategy,
            "timeframe" to clean.timeframe,
            "lotSize" to clean.lotSize,
            "maxRiskPercent" to clean.maxRiskPercent,
            "maxDailyDrawdownPercent" to clean.maxDailyDrawdownPercent,
            "stopLossAtrMult" to clean.stopLossAtrMult,
            "takeProfitAtrMult" to clean.takeProfitAtrMult,
            "trailingStopPips" to clean.trailingStopPips,
            "maxSpreadPips" to clean.maxSpreadPips,
            "emaFastPeriod" to clean.emaFastPeriod,
            "emaSlowPeriod" to clean.emaSlowPeriod,
            "rsiPeriod" to clean.rsiPeriod,
            "sessionFilter" to clean.sessionFilter,
            "cloudServerRegion" to clean.cloudServerRegion,
            "heartbeatLatencyMs" to clean.heartbeatLatencyMs,
            "telegramAlertsEnabled" to clean.telegramAlertsEnabled,
            "pushAlertsEnabled" to clean.pushAlertsEnabled,
            "mt5BridgeUrl" to clean.mt5BridgeUrl,
            "mt5AccountLogin" to clean.mt5AccountLogin,
            "encryptedSecretsBlob" to clean.encryptedSecretsBlob,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun toUpdateMap(uid: String): Map<String, Any> {
        val clean = sanitized(uid)
        return mapOf(
            "botRunning" to clean.botRunning,
            "strategyName" to clean.strategyName,
            "strategyMode" to clean.strategyMode,
            "tradeDirection" to clean.tradeDirection,
            "autoSelectBestStrategy" to clean.autoSelectBestStrategy,
            "timeframe" to clean.timeframe,
            "lotSize" to clean.lotSize,
            "maxRiskPercent" to clean.maxRiskPercent,
            "maxDailyDrawdownPercent" to clean.maxDailyDrawdownPercent,
            "stopLossAtrMult" to clean.stopLossAtrMult,
            "takeProfitAtrMult" to clean.takeProfitAtrMult,
            "trailingStopPips" to clean.trailingStopPips,
            "maxSpreadPips" to clean.maxSpreadPips,
            "emaFastPeriod" to clean.emaFastPeriod,
            "emaSlowPeriod" to clean.emaSlowPeriod,
            "rsiPeriod" to clean.rsiPeriod,
            "sessionFilter" to clean.sessionFilter,
            "cloudServerRegion" to clean.cloudServerRegion,
            "heartbeatLatencyMs" to clean.heartbeatLatencyMs,
            "telegramAlertsEnabled" to clean.telegramAlertsEnabled,
            "pushAlertsEnabled" to clean.pushAlertsEnabled,
            "mt5BridgeUrl" to clean.mt5BridgeUrl,
            "mt5AccountLogin" to clean.mt5AccountLogin,
            "encryptedSecretsBlob" to clean.encryptedSecretsBlob,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class TradeLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val symbol: String = "XAUUSD",
    val side: String = "BUY",
    val entryPrice: Double = 0.0,
    val exitPrice: Double = 0.0,
    val lotSize: Double = 0.10,
    val stopLoss: Double = 0.0,
    val takeProfit: Double = 0.0,
    val profitUsd: Double = 0.0,
    val pips: Double = 0.0,
    val win: Boolean = true,
    val executionLatencyMs: Long = 12L,
    val strategyTag: String = "VWAP_EMA_SCALP",
    val telegramNotified: Boolean = false,
    val executionSource: String = "QUANT_ENGINE",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> {
        val cleanSymbol = symbol.trim().let { if (it.length >= 3) it.take(16) else "XAUUSD" }
        return mapOf(
            "userId" to uid,
            "symbol" to cleanSymbol,
            "side" to if (side == "SELL") "SELL" else "BUY",
            "entryPrice" to entryPrice.finiteOr(2650.0).coerceIn(1.0, 999999.0),
            "exitPrice" to exitPrice.finiteOr(2650.0).coerceIn(1.0, 999999.0),
            "lotSize" to lotSize.finiteOr(0.10).coerceIn(0.01, 100.0),
            "stopLoss" to stopLoss.finiteOr(0.0).coerceIn(0.0, 999999.0),
            "takeProfit" to takeProfit.finiteOr(0.0).coerceIn(0.0, 999999.0),
            "profitUsd" to profitUsd.finiteOr(0.0).coerceIn(-1000000.0, 1000000.0),
            "pips" to pips.finiteOr(0.0).coerceIn(-10000.0, 10000.0),
            "win" to win,
            "executionLatencyMs" to executionLatencyMs.coerceIn(0L, 60000L),
            "strategyTag" to strategyTag.trim().ifBlank { "VWAP_EMA_SCALP" }.take(80),
            "telegramNotified" to telegramNotified,
            "executionSource" to if (executionSource == "MT5_BRIDGE") "MT5_BRIDGE" else "QUANT_ENGINE",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class BacktestRun(
    @DocumentId val id: String = "",
    val userId: String = "",
    val strategyName: String = "",
    val timeframe: String = "M1",
    val periodDays: Long = 90L,
    val totalTrades: Long = 0L,
    val winRatePercent: Double = 0.0,
    val profitFactor: Double = 0.0,
    val maxDrawdownPercent: Double = 0.0,
    val netProfitUsd: Double = 0.0,
    val sharpeRatio: Double = 0.0,
    val spreadPips: Double = 1.8,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "strategyName" to strategyName.trim().ifBlank { "Aurum Scalp" }.take(80),
        "timeframe" to if (timeframe in listOf("M1", "M5", "M15")) timeframe else "M1",
        "periodDays" to periodDays.coerceIn(1L, 3650L),
        "totalTrades" to totalTrades.coerceIn(0L, 100000L),
        "winRatePercent" to winRatePercent.finiteOr(0.0).coerceIn(0.0, 100.0),
        "profitFactor" to profitFactor.finiteOr(0.0).coerceIn(0.0, 1000.0),
        "maxDrawdownPercent" to maxDrawdownPercent.finiteOr(0.0).coerceIn(0.0, 100.0),
        "netProfitUsd" to netProfitUsd.finiteOr(0.0).coerceIn(-10000000.0, 10000000.0),
        "sharpeRatio" to sharpeRatio.finiteOr(0.0).coerceIn(-20.0, 50.0),
        "spreadPips" to spreadPips.finiteOr(1.8).coerceIn(0.0, 100.0),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class AiStrategy(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val marketRegime: String = "",
    val rationale: String = "",
    val recommendedDirection: String = "BOTH",
    val recommendedMode: String = "AI_ADAPTIVE",
    val emaFast: Long = 8L,
    val emaSlow: Long = 21L,
    val rsiPeriod: Long = 7L,
    val stopLossAtrMult: Double = 1.5,
    val takeProfitAtrMult: Double = 0.65,
    val maxSpreadPips: Double = 2.8,
    val estimatedWinRate: Double = 92.5,
    val confidenceScore: Long = 88L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> {
        val cleanFast = emaFast.coerceIn(3L, 50L)
        val cleanSlow = emaSlow.coerceIn(maxOf(cleanFast + 2L, 8L), 200L)
        return mapOf(
            "userId" to uid,
            "title" to title.trim().ifBlank { "AI Adaptive Scalp" }.take(100),
            "marketRegime" to marketRegime.trim().ifBlank { "Balanced Intraday" }.take(80),
            "rationale" to rationale.trim().ifBlank { "Generated from current XAUUSD ATR/EMA regime." }.take(1000),
            "recommendedDirection" to if (recommendedDirection in VALID_TRADE_DIRECTIONS) recommendedDirection else "BOTH",
            "recommendedMode" to if (recommendedMode in VALID_STRATEGY_MODES) recommendedMode else "AI_ADAPTIVE",
            "emaFast" to cleanFast,
            "emaSlow" to cleanSlow,
            "rsiPeriod" to rsiPeriod.coerceIn(5L, 30L),
            "stopLossAtrMult" to stopLossAtrMult.finiteOr(1.5).coerceIn(0.5, 5.0),
            "takeProfitAtrMult" to takeProfitAtrMult.finiteOr(0.65).coerceIn(0.3, 8.0),
            "maxSpreadPips" to maxSpreadPips.finiteOr(2.8).coerceIn(0.5, 50.0),
            "estimatedWinRate" to estimatedWinRate.finiteOr(90.0).coerceIn(0.0, 100.0),
            "confidenceScore" to confidenceScore.coerceIn(0L, 100L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

data class StrategyRecommendation(
    val strategyName: String,
    val strategyMode: String,
    val tradeDirection: String,
    val marketRegimeLabel: String,
    val rationaleId: String,
    val rationaleEn: String,
    val fitScore: Int,
    val emaFastPeriod: Long,
    val emaSlowPeriod: Long,
    val rsiPeriod: Long,
    val stopLossAtrMult: Double,
    val takeProfitAtrMult: Double,
    val maxSpreadPips: Double,
    val trailingStopPips: Double
) {
    fun applyTo(base: BotConfig): BotConfig = base.copy(
        strategyName = strategyName.take(80),
        strategyMode = if (strategyMode in VALID_STRATEGY_MODES) strategyMode else base.strategyMode,
        tradeDirection = if (tradeDirection in VALID_TRADE_DIRECTIONS) tradeDirection else "BOTH",
        emaFastPeriod = emaFastPeriod,
        emaSlowPeriod = emaSlowPeriod,
        rsiPeriod = rsiPeriod,
        stopLossAtrMult = stopLossAtrMult,
        takeProfitAtrMult = takeProfitAtrMult,
        maxSpreadPips = maxSpreadPips,
        trailingStopPips = trailingStopPips
    )
}

data class Candle(
    val index: Int,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val emaFast: Double,
    val emaSlow: Double,
    val vwap: Double
)

data class MarketQuote(
    val symbol: String = "XAUUSD",
    val bid: Double = 2654.20,
    val ask: Double = 2654.38,
    val spreadPips: Double = 1.8,
    val atr14: Double = 1.45,
    val rsi7: Double = 54.2,
    val regime: String = "London-NY Liquidity Overlap",
    val session: String = "LONDON_NY"
)

data class BacktestReport(
    val run: BacktestRun,
    val equityCurve: List<Double>,
    val drawdownCurve: List<Double>,
    val sampleTrades: List<TradeLog>
)

data class ActiveTradePosition(
    val id: String,
    val symbol: String = "XAUUSD",
    val side: String,
    val entryPrice: Double,
    val lotSize: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val floatingPnlUsd: Double = 0.0,
    val floatingPips: Double = 0.0,
    val strategyTag: String = "VWAP_EMA_SCALP",
    val openedAtMs: Long = System.currentTimeMillis()
)

fun formatSignedUsd(amount: Double): String {
    val safeAmount = if (amount.isFinite()) amount else 0.0
    val cents = kotlin.math.round(safeAmount * 100.0).toLong()
    val sign = if (cents >= 0L) "+" else "-"
    val absDollars = kotlin.math.abs(cents) / 100.0
    return "$sign$${String.format(java.util.Locale.US, "%,.2f", absDollars)}"
}

fun formatSignedUsdWhole(amount: Double): String {
    val safeAmount = if (amount.isFinite()) amount else 0.0
    val rounded = kotlin.math.round(safeAmount).toLong()
    val sign = if (rounded >= 0L) "+" else "-"
    val absVal = kotlin.math.abs(rounded)
    return "$sign$${String.format(java.util.Locale.US, "%,d", absVal)}"
}

private fun Double.finiteOr(default: Double): Double = if (isFinite()) this else default
