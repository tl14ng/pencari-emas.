package com.example.data.ai

import android.util.Log
import com.example.data.model.AiStrategy
import com.example.data.model.AppLanguage
import com.example.data.model.BotConfig
import com.example.data.model.MarketQuote
import com.example.data.model.VALID_STRATEGY_MODES
import com.example.data.model.VALID_TRADE_DIRECTIONS
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class StrategyDiscoveryRepository {

    private val strategySchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Concise name for the discovered XAUUSD scalping strategy"),
            "marketRegime" to Schema.string(description = "Detected XAUUSD market regime summary"),
            "rationale" to Schema.string(description = "Actionable quantitative rationale for why these parameters and Short/Long direction fit current ATR, RSI, spread, and session liquidity"),
            "recommendedDirection" to Schema.enumeration(
                values = VALID_TRADE_DIRECTIONS,
                description = "Recommended trade direction bias: LONG_ONLY for bullish trend/oversold bounce, SHORT_ONLY for bearish trend/overbought rejection, BOTH for balanced two-way range"
            ),
            "recommendedMode" to Schema.enumeration(
                values = VALID_STRATEGY_MODES,
                description = "Best algorithm mode for current market conditions"
            ),
            "emaFast" to Schema.integer(description = "Fast EMA period between 3 and 20"),
            "emaSlow" to Schema.integer(description = "Slow EMA period between 12 and 60"),
            "rsiPeriod" to Schema.integer(description = "RSI lookback period between 5 and 21"),
            "stopLossAtrMult" to Schema.double(description = "ATR stop-loss multiplier between 0.8 and 3.0"),
            "takeProfitAtrMult" to Schema.double(description = "ATR take-profit multiplier between 0.4 and 2.5"),
            "maxSpreadPips" to Schema.double(description = "Maximum allowed spread in pips between 1.5 and 5.0"),
            "estimatedWinRate" to Schema.double(description = "Projected win rate percentage between 75.0 and 96.0"),
            "confidenceScore" to Schema.integer(description = "Model confidence score 0 to 100")
        )
    )

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = strategySchema
            }
        )
    }

    suspend fun discoverAdaptiveStrategy(
        quote: MarketQuote,
        currentConfig: BotConfig,
        recentWinRate: Double,
        recentNetProfitUsd: Double,
        language: AppLanguage,
        userId: String
    ): Result<AiStrategy> {
        val langDirective = if (language == AppLanguage.INDONESIAN) "Indonesian (Bahasa Indonesia)" else "English"
        val prompt = """
            You are a senior quantitative XAUUSD (Gold Spot) scalping strategist for MetaTrader 5.
            Analyze the live market state and select the single BEST strategy mode, directional bias (Long Only, Short Only, or Both), and parameters for current conditions.
            Write the title, marketRegime, and rationale in $langDirective.
            Keep parameters strictly within bounds:
            - recommendedDirection: one of LONG_ONLY, SHORT_ONLY, BOTH
            - recommendedMode: one of VWAP_EMA_SCALP, LIQUIDITY_SWEEP, ATR_BREAKOUT, AI_ADAPTIVE
            - emaFast: integer 3..20
            - emaSlow: integer 12..60 (must be > emaFast)
            - rsiPeriod: integer 5..21
            - stopLossAtrMult: double 0.8..3.0
            - takeProfitAtrMult: double 0.4..2.5
            - maxSpreadPips: double 1.5..5.0
            - estimatedWinRate: double 78.0..95.5
            - confidenceScore: integer 65..98

            Live XAUUSD Telemetry:
            - Bid/Ask: ${quote.bid} / ${quote.ask} (Spread: ${quote.spreadPips} pips)
            - ATR(14): ${quote.atr14}, RSI(${currentConfig.rsiPeriod}): ${quote.rsi7}
            - Regime: ${quote.regime}, Session: ${quote.session}
            - Current Strategy: ${currentConfig.strategyName} (${currentConfig.strategyMode}, Direction: ${currentConfig.tradeDirection}, ${currentConfig.timeframe})
            - Current EMA(${currentConfig.emaFastPeriod}/${currentConfig.emaSlowPeriod}), SL ${currentConfig.stopLossAtrMult}x ATR, TP ${currentConfig.takeProfitAtrMult}x ATR
            - Recent Win Rate: $recentWinRate%, Net PnL: $$recentNetProfitUsd
        """.trimIndent()

        return try {
            val response = withTimeout(60_000L) {
                model.generateContent(prompt)
            }
            val rawJson = response.text ?: throw IllegalStateException("AI model returned empty response.")
            val cleanedJson = rawJson.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val json = JSONObject(cleanedJson)

            val emaFast = json.optLong("emaFast", 8L).coerceIn(3L, 50L)
            val emaSlow = json.optLong("emaSlow", 21L).coerceIn(maxOf(emaFast + 3L, 8L), 200L)
            val rawDirection = json.optString("recommendedDirection", "BOTH").trim().uppercase()
            val rawMode = json.optString("recommendedMode", "AI_ADAPTIVE").trim().uppercase()

            val strategy = AiStrategy(
                userId = userId,
                title = json.optString("title").trim().ifBlank { "Adaptive Gold Micro-Scalp" }.take(100),
                marketRegime = json.optString("marketRegime").trim().ifBlank { quote.regime }.take(80),
                rationale = json.optString("rationale").trim().ifBlank { "Optimized for current ATR and spread conditions." }.take(1000),
                recommendedDirection = if (rawDirection in VALID_TRADE_DIRECTIONS) rawDirection else "BOTH",
                recommendedMode = if (rawMode in VALID_STRATEGY_MODES) rawMode else "AI_ADAPTIVE",
                emaFast = emaFast,
                emaSlow = emaSlow,
                rsiPeriod = json.optLong("rsiPeriod", 7L).coerceIn(5L, 30L),
                stopLossAtrMult = json.optFiniteDouble("stopLossAtrMult", 1.5).coerceIn(0.5, 5.0),
                takeProfitAtrMult = json.optFiniteDouble("takeProfitAtrMult", 0.65).coerceIn(0.3, 8.0),
                maxSpreadPips = json.optFiniteDouble("maxSpreadPips", 2.8).coerceIn(0.5, 50.0),
                estimatedWinRate = json.optFiniteDouble("estimatedWinRate", 93.4).coerceIn(0.0, 100.0),
                confidenceScore = json.optLong("confidenceScore", 89L).coerceIn(0L, 100L)
            )
            Result.success(strategy)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI strategy discovery timed out", e)
            Result.failure(IllegalStateException("AI strategy discovery timed out after 60s. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI strategy discovery failed", e)
            Result.failure(e)
        }
    }

    private fun JSONObject.optFiniteDouble(key: String, default: Double): Double {
        if (!has(key) || isNull(key)) return default
        val value = optDouble(key, default)
        return if (value.isFinite()) value else default
    }

    private companion object {
        const val TAG = "StrategyDiscoveryRepo"
    }
}
