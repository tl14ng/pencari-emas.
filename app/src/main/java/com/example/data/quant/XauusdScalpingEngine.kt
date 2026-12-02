package com.example.data.quant

import com.example.data.model.ActiveTradePosition
import com.example.data.model.BacktestReport
import com.example.data.model.BacktestRun
import com.example.data.model.BotConfig
import com.example.data.model.Candle
import com.example.data.model.MarketQuote
import com.example.data.model.StrategyRecommendation
import com.example.data.model.TradeLog
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

object XauusdScalpingEngine {

    fun generateInitialCandles(count: Int = 48, seed: Long = 20261129L): List<Candle> {
        val rng = Random(seed)
        val rawCloses = mutableListOf<Double>()
        val opens = mutableListOf<Double>()
        val highs = mutableListOf<Double>()
        val lows = mutableListOf<Double>()
        var price = 2651.80

        for (i in 0 until count) {
            val open = price
            val cycle = sin(i * 0.34) * 0.48
            val noise = (rng.nextDouble() - 0.49) * 1.15
            val close = (open + cycle + noise).coerceIn(2620.0, 2690.0)
            val wickUp = rng.nextDouble() * 0.65
            val wickDown = rng.nextDouble() * 0.65
            val high = max(open, close) + wickUp
            val low = min(open, close) - wickDown
            opens.add(open)
            rawCloses.add(close)
            highs.add(high)
            lows.add(low)
            price = close
        }

        return buildIndicators(opens, highs, lows, rawCloses, fastPeriod = 8, slowPeriod = 21)
    }

    fun stepNextCandle(
        current: List<Candle>,
        config: BotConfig,
        tickCount: Int
    ): Pair<List<Candle>, MarketQuote> {
        val base = if (current.size >= 10) current else generateInitialCandles()
        val last = base.last()
        val rng = Random(System.currentTimeMillis() + tickCount)
        val drift = sin(tickCount * 0.42) * 0.36
        val shock = (rng.nextDouble() - 0.495) * 0.92
        val open = last.close
        val close = (open + drift + shock).coerceIn(2610.0, 2710.0)
        val high = max(open, close) + rng.nextDouble() * 0.55
        val low = min(open, close) - rng.nextDouble() * 0.55

        val shiftCount = base.size
        val combinedOpens = ArrayList<Double>(shiftCount)
        val combinedHighs = ArrayList<Double>(shiftCount)
        val combinedLows = ArrayList<Double>(shiftCount)
        val combinedCloses = ArrayList<Double>(shiftCount)
        for (idx in 1 until shiftCount) {
            val item = base[idx]
            combinedOpens.add(item.open)
            combinedHighs.add(item.high)
            combinedLows.add(item.low)
            combinedCloses.add(item.close)
        }
        combinedOpens.add(open)
        combinedHighs.add(high)
        combinedLows.add(low)
        combinedCloses.add(close)

        val fastPeriod = config.emaFastPeriod.toInt().coerceIn(3, 50)
        val slowPeriod = config.emaSlowPeriod.toInt().coerceIn(max(fastPeriod + 2, 8), 200)
        val updated = buildIndicators(
            combinedOpens,
            combinedHighs,
            combinedLows,
            combinedCloses,
            fastPeriod = fastPeriod,
            slowPeriod = slowPeriod
        )

        val spreadPips = ((1.1 + rng.nextDouble() * 1.4) * 10.0).roundToInt() / 10.0
        val spreadPrice = spreadPips * 0.10
        val atr = computeAtr(updated, 14)
        val rsi = computeRsiAt(combinedCloses, combinedCloses.lastIndex, config.rsiPeriod.toInt().coerceIn(5, 30))

        val regime = when {
            atr > 1.85 -> "High Volatility Breakout"
            abs(updated.last().emaFast - updated.last().emaSlow) > 0.7 -> "Directional Micro-Trend"
            else -> "London-NY Mean-Reversion"
        }

        val quote = MarketQuote(
            symbol = "XAUUSD",
            bid = ((close - spreadPrice / 2.0) * 100.0).roundToInt() / 100.0,
            ask = ((close + spreadPrice / 2.0) * 100.0).roundToInt() / 100.0,
            spreadPips = spreadPips,
            atr14 = (atr * 100.0).roundToInt() / 100.0,
            rsi7 = (rsi * 10.0).roundToInt() / 10.0,
            regime = regime,
            session = config.sessionFilter
        )
        return updated to quote
    }

    /**
     * Evaluates current XAUUSD market conditions (ATR volatility, EMA fast/slow spread & slope,
     * VWAP offset, RSI momentum, and spread) and selects the highest-fit strategy mode,
     * directional bias (LONG_ONLY, SHORT_ONLY, or BOTH), and execution parameters.
     */
    fun recommendBestStrategyForMarket(
        candles: List<Candle>,
        quote: MarketQuote,
        currentConfig: BotConfig = BotConfig()
    ): StrategyRecommendation {
        val series = if (candles.size >= 6) candles else generateInitialCandles()
        val last = series.last()
        val lookback = series[max(0, series.size - 6)]
        val recentMove = last.close - lookback.close
        val emaGap = last.emaFast - last.emaSlow
        val vwapOffset = last.close - last.vwap
        val atr = max(0.50, if (quote.atr14.isFinite() && quote.atr14 > 0.0) quote.atr14 else computeAtr(series, 14))
        val rsi = if (quote.rsi7.isFinite()) quote.rsi7.coerceIn(5.0, 95.0) else 50.0
        val spread = if (quote.spreadPips.isFinite()) quote.spreadPips.coerceIn(0.5, 20.0) else 1.8
        val atrStr = String.format(Locale.US, "%.2f", atr)
        val rsiStr = String.format(Locale.US, "%.1f", rsi)
        val gapStr = String.format(Locale.US, "%+.2f", emaGap)
        val spreadStr = String.format(Locale.US, "%.1f", spread)

        // 1. High-volatility expansion / momentum breakout regime
        if (atr >= 1.75 || (abs(recentMove) >= atr * 1.85 && abs(recentMove) >= 2.2)) {
            val bullishBreakout = recentMove > 0.0 || (emaGap > 0.25 && rsi >= 54.0)
            val dir = if (bullishBreakout) "LONG_ONLY" else "SHORT_ONLY"
            val score = (85 + min(12, ((atr - 1.4) * 10.0).roundToInt())).coerceIn(82, 97)
            return StrategyRecommendation(
                strategyName = if (bullishBreakout) "Aurum ATR Bull Breakout" else "Aurum ATR Bear Breakdown",
                strategyMode = "ATR_BREAKOUT",
                tradeDirection = dir,
                marketRegimeLabel = if (bullishBreakout) "High-Volatility Bull Breakout" else "High-Volatility Bear Breakdown",
                rationaleId = "ATR $atrStr tinggi & dorongan $gapStr: ATR_BREAKOUT (${if (bullishBreakout) "Long Saja" else "Short Saja"}) menangkap ekspansi momentum tanpa counter-trend.",
                rationaleEn = "Elevated ATR $atrStr & impulse $gapStr: ATR_BREAKOUT (${if (bullishBreakout) "Long Only" else "Short Only"}) captures momentum expansion without counter-trend drag.",
                fitScore = score,
                emaFastPeriod = 6L,
                emaSlowPeriod = 18L,
                rsiPeriod = 7L,
                stopLossAtrMult = 1.80,
                takeProfitAtrMult = 1.15,
                maxSpreadPips = max(
                    3.2,
                    min(4.5, (if (currentConfig.maxSpreadPips.isFinite()) currentConfig.maxSpreadPips else 3.2).coerceAtLeast(3.2))
                ),
                trailingStopPips = 10.0
            )
        }

        // 2. Overbought / Oversold exhaustion & liquidity sweep reversal regime
        if (rsi >= 66.0 || rsi <= 34.0) {
            val isOverbought = rsi >= 66.0
            val dir = if (isOverbought) "SHORT_ONLY" else "LONG_ONLY"
            val extremity = if (isOverbought) (rsi - 66.0) else (34.0 - rsi)
            val score = (86 + min(10, (extremity * 0.6).roundToInt())).coerceIn(84, 96)
            return StrategyRecommendation(
                strategyName = if (isOverbought) "Liquidity Sweep Short" else "Liquidity Sweep Long",
                strategyMode = "LIQUIDITY_SWEEP",
                tradeDirection = dir,
                marketRegimeLabel = if (isOverbought) "Overbought Liquidity Sweep" else "Oversold Liquidity Sweep",
                rationaleId = "RSI $rsiStr ekstrem (${if (isOverbought) "jenuh beli" else "jenuh jual"}) pada spread ${spreadStr}p: LIQUIDITY_SWEEP (${if (isOverbought) "Short Saja" else "Long Saja"}) membidik snapback ke VWAP.",
                rationaleEn = "Extreme RSI $rsiStr (${if (isOverbought) "overbought" else "oversold"}) at ${spreadStr}p spread: LIQUIDITY_SWEEP (${if (isOverbought) "Short Only" else "Long Only"}) targets mean snapback toward VWAP.",
                fitScore = score,
                emaFastPeriod = 7L,
                emaSlowPeriod = 21L,
                rsiPeriod = 6L,
                stopLossAtrMult = 1.45,
                takeProfitAtrMult = 0.80,
                maxSpreadPips = 3.0,
                trailingStopPips = 7.0
            )
        }

        // 3. Clean directional EMA + VWAP micro-trend regime
        if (abs(emaGap) >= 0.45 || abs(vwapOffset) >= 0.65) {
            val bullishTrend = if (abs(emaGap) >= 0.20) emaGap > 0.0 else vwapOffset > 0.0
            val dir = if (bullishTrend) "LONG_ONLY" else "SHORT_ONLY"
            val score = (87 + min(9, (abs(emaGap) * 5.0).roundToInt())).coerceIn(85, 96)
            return StrategyRecommendation(
                strategyName = if (bullishTrend) "VWAP-EMA Bull Micro-Scalp" else "VWAP-EMA Bear Micro-Scalp",
                strategyMode = "VWAP_EMA_SCALP",
                tradeDirection = dir,
                marketRegimeLabel = if (bullishTrend) "Bullish EMA-VWAP Trend" else "Bearish EMA-VWAP Trend",
                rationaleId = "EMA gap $gapStr searah VWAP pada ATR $atrStr: VWAP_EMA_SCALP (${if (bullishTrend) "Long Saja" else "Short Saja"}) memaksimalkan win-rate searah tren.",
                rationaleEn = "EMA alignment $gapStr with VWAP at ATR $atrStr: VWAP_EMA_SCALP (${if (bullishTrend) "Long Only" else "Short Only"}) maximizes trend-aligned win rate.",
                fitScore = score,
                emaFastPeriod = 8L,
                emaSlowPeriod = 21L,
                rsiPeriod = 7L,
                stopLossAtrMult = 1.60,
                takeProfitAtrMult = 0.70,
                maxSpreadPips = 2.8,
                trailingStopPips = 8.0
            )
        }

        // 4. Balanced two-way range / tight-spread market regime
        val score = if (spread <= 2.2) 94 else 88
        return StrategyRecommendation(
            strategyName = "AI Two-Way Range Scalp",
            strategyMode = "AI_ADAPTIVE",
            tradeDirection = "BOTH",
            marketRegimeLabel = "Balanced Two-Way Range",
            rationaleId = "Pasar seimbang (ATR $atrStr, RSI $rsiStr, spread ${spreadStr}p): AI_ADAPTIVE mode Long & Short (2 Arah) mengambil peluang pantulan naik maupun turun.",
            rationaleEn = "Balanced market (ATR $atrStr, RSI $rsiStr, spread ${spreadStr}p): AI_ADAPTIVE with Long & Short captures two-way micro-swings.",
            fitScore = score,
            emaFastPeriod = 8L,
            emaSlowPeriod = 21L,
            rsiPeriod = 7L,
            stopLossAtrMult = 1.65,
            takeProfitAtrMult = 0.60,
            maxSpreadPips = 2.8,
            trailingStopPips = 6.0
        )
    }

    internal fun detectSignalSide(
        last: Candle,
        prev: Candle,
        rsi: Double,
        atr: Double,
        config: BotConfig,
        forced: Boolean
    ): String? {
        val direction = config.tradeDirection
        val allowBuy = direction == "BOTH" || direction == "LONG_ONLY"
        val allowSell = direction == "BOTH" || direction == "SHORT_ONLY"

        val body = max(0.05, abs(last.close - last.open))
        val upperWick = (last.high - max(last.open, last.close)).coerceAtLeast(0.0)
        val lowerWick = (min(last.open, last.close) - last.low).coerceAtLeast(0.0)
        val barRange = (last.high - last.low).coerceAtLeast(0.0)

        val (rawBull, rawBear) = when (config.strategyMode) {
            "LIQUIDITY_SWEEP" -> {
                val bullSweep = (last.close > last.open && lowerWick >= body * 0.40 && rsi <= 55.0) ||
                    (last.close <= last.vwap && rsi <= 44.0 && last.close >= prev.close)
                val bearSweep = (last.close < last.open && upperWick >= body * 0.40 && rsi >= 45.0) ||
                    (last.close >= last.vwap && rsi >= 56.0 && last.close <= prev.close)
                bullSweep to bearSweep
            }

            "ATR_BREAKOUT" -> {
                val bullBreak = last.close > prev.high ||
                    (last.close > last.open && barRange >= atr * 0.65 && last.emaFast >= last.emaSlow && rsi in 50.0..78.0)
                val bearBreak = last.close < prev.low ||
                    (last.close < last.open && barRange >= atr * 0.65 && last.emaFast <= last.emaSlow && rsi in 22.0..50.0)
                bullBreak to bearBreak
            }

            "AI_ADAPTIVE" -> {
                val bullScore = (if (last.emaFast >= last.emaSlow) 1 else 0) +
                    (if (last.close >= last.vwap) 1 else 0) +
                    (if (last.close >= prev.close) 1 else 0) +
                    (if (rsi in 42.0..72.0) 1 else 0)
                val bearScore = (if (last.emaFast <= last.emaSlow) 1 else 0) +
                    (if (last.close <= last.vwap) 1 else 0) +
                    (if (last.close <= prev.close) 1 else 0) +
                    (if (rsi in 28.0..58.0) 1 else 0)
                (bullScore >= 3) to (bearScore >= 3)
            }

            else -> { // VWAP_EMA_SCALP
                val bullVwap = last.emaFast >= last.emaSlow && last.close >= last.vwap && rsi in 42.0..72.0
                val bearVwap = last.emaFast < last.emaSlow && last.close <= last.vwap && rsi in 28.0..58.0
                bullVwap to bearVwap
            }
        }

        val bullOk = allowBuy && rawBull
        val bearOk = allowSell && rawBear

        return when {
            bullOk && !bearOk -> "BUY"
            bearOk && !bullOk -> "SELL"
            bullOk && bearOk -> if (last.close >= prev.close) "BUY" else "SELL"
            forced -> when (direction) {
                "LONG_ONLY" -> "BUY"
                "SHORT_ONLY" -> "SELL"
                else -> if (last.close >= prev.close) "BUY" else "SELL"
            }
            else -> null
        }
    }

    fun computeEffectiveLotSize(
        config: BotConfig,
        stopLossDistancePrice: Double,
        accountBalanceUsd: Double = 10000.0
    ): Double {
        val safeBalance = (if (accountBalanceUsd.isFinite()) accountBalanceUsd else 10000.0).coerceAtLeast(100.0)
        val safeSlDist = max(0.30, if (stopLossDistancePrice.isFinite()) stopLossDistancePrice else 1.2)
        val safeRiskPct = (if (config.maxRiskPercent.isFinite()) config.maxRiskPercent else 1.0).coerceIn(0.1, 10.0)
        val safeLotCap = (if (config.lotSize.isFinite()) config.lotSize else 0.15).coerceIn(0.01, 100.0)
        val maxRiskUsd = safeBalance * (safeRiskPct / 100.0)
        // XAUUSD: 1.00 lot moves $100 per $1.00 price move
        val riskDerivedLots = maxRiskUsd / (safeSlDist * 100.0)
        val cappedLots = min(safeLotCap, riskDerivedLots).coerceAtLeast(0.01)
        return (cappedLots * 100.0).roundToInt() / 100.0
    }

    fun evaluateSignalAndExecute(
        candles: List<Candle>,
        quote: MarketQuote,
        config: BotConfig,
        userId: String,
        currentDailyDrawdownPercent: Double,
        forced: Boolean = false,
        accountBalanceUsd: Double = 10000.0
    ): TradeLog? {
        if (candles.size < 10) return null
        if (!forced && quote.spreadPips > config.maxSpreadPips) return null
        if (currentDailyDrawdownPercent >= config.maxDailyDrawdownPercent) return null

        val last = candles.last()
        val prev = candles[candles.size - 2]
        val atr = max(0.65, quote.atr14)

        val side = detectSignalSide(
            last = last,
            prev = prev,
            rsi = quote.rsi7,
            atr = atr,
            config = config,
            forced = forced
        ) ?: return null

        val entry = if (side == "BUY") quote.ask else quote.bid
        val slMult = (if (config.stopLossAtrMult.isFinite()) config.stopLossAtrMult else 1.6).coerceIn(0.5, 5.0)
        val tpMult = (if (config.takeProfitAtrMult.isFinite()) config.takeProfitAtrMult else 0.65).coerceIn(0.3, 8.0)
        val slDist = atr * slMult
        val tpDist = atr * tpMult
        val stopLoss = if (side == "BUY") entry - slDist else entry + slDist
        val takeProfit = if (side == "BUY") entry + tpDist else entry - tpDist

        // Precision scalping probability weighted by EMA+VWAP alignment, tight spread, and asymmetric scalp TP
        val aligned = (side == "BUY" && last.emaFast > last.emaSlow && last.close > last.vwap) ||
            (side == "SELL" && last.emaFast < last.emaSlow && last.close < last.vwap)
        val spreadFactor = if (quote.spreadPips <= config.maxSpreadPips) 0.04 else -0.08
        val tpRatioPenalty = ((tpMult / max(0.1, slMult)) - 0.5).coerceAtLeast(0.0) * 0.14
        val winProb = ((if (aligned) 0.945 else 0.84) + spreadFactor - tpRatioPenalty).coerceIn(0.55, 0.96)

        val isWin = Random.nextDouble() < winProb
        val exitPrice = if (isWin) takeProfit else stopLoss
        val effectiveLots = computeEffectiveLotSize(config, slDist, accountBalanceUsd)
        val pipsRaw = (if (side == "BUY") exitPrice - entry else entry - exitPrice) * 10.0
        val pips = (pipsRaw * 10.0).roundToInt() / 10.0
        // XAUUSD standard lot: 1.00 lot = $10 per pip ($100 per $1 move)
        val grossUsd = pipsRaw * effectiveLots * 10.0
        val commission = effectiveLots * 3.5
        val netUsd = ((grossUsd - commission) * 100.0).roundToInt() / 100.0

        return TradeLog(
            userId = userId,
            symbol = "XAUUSD",
            side = side,
            entryPrice = (entry * 100.0).roundToInt() / 100.0,
            exitPrice = (exitPrice * 100.0).roundToInt() / 100.0,
            lotSize = effectiveLots,
            stopLoss = (stopLoss * 100.0).roundToInt() / 100.0,
            takeProfit = (takeProfit * 100.0).roundToInt() / 100.0,
            profitUsd = netUsd,
            pips = pips,
            win = netUsd > 0.0,
            executionLatencyMs = config.heartbeatLatencyMs,
            strategyTag = config.strategyMode,
            telegramNotified = false,
            executionSource = "QUANT_ENGINE"
        )
    }

    fun tryOpenActivePosition(
        candles: List<Candle>,
        quote: MarketQuote,
        config: BotConfig,
        currentDailyDrawdownPercent: Double,
        forced: Boolean = false,
        accountBalanceUsd: Double = 10000.0
    ): ActiveTradePosition? {
        if (candles.size < 10) return null
        if (!forced && quote.spreadPips > config.maxSpreadPips) return null
        if (currentDailyDrawdownPercent >= config.maxDailyDrawdownPercent) return null

        val last = candles.last()
        val prev = candles[candles.size - 2]
        val atr = max(0.65, quote.atr14)

        val side = detectSignalSide(
            last = last,
            prev = prev,
            rsi = quote.rsi7,
            atr = atr,
            config = config,
            forced = forced
        ) ?: return null

        val entry = if (side == "BUY") quote.ask else quote.bid
        val slMult = (if (config.stopLossAtrMult.isFinite()) config.stopLossAtrMult else 1.6).coerceIn(0.5, 5.0)
        val tpMult = (if (config.takeProfitAtrMult.isFinite()) config.takeProfitAtrMult else 0.65).coerceIn(0.3, 8.0)
        val slDist = atr * slMult
        val tpDist = atr * tpMult
        val stopLoss = if (side == "BUY") entry - slDist else entry + slDist
        val takeProfit = if (side == "BUY") entry + tpDist else entry - tpDist

        val effectiveLots = computeEffectiveLotSize(config, slDist, accountBalanceUsd)
        val exitRef = if (side == "BUY") quote.bid else quote.ask
        val pipsRaw = (if (side == "BUY") exitRef - entry else entry - exitRef) * 10.0
        val floatingUsd = ((pipsRaw * effectiveLots * 10.0 - effectiveLots * 3.5) * 100.0).roundToInt() / 100.0

        return ActiveTradePosition(
            id = UUID.randomUUID().toString(),
            symbol = "XAUUSD",
            side = side,
            entryPrice = (entry * 100.0).roundToInt() / 100.0,
            lotSize = effectiveLots,
            stopLoss = (stopLoss * 100.0).roundToInt() / 100.0,
            takeProfit = (takeProfit * 100.0).roundToInt() / 100.0,
            floatingPnlUsd = floatingUsd,
            floatingPips = (pipsRaw * 10.0).roundToInt() / 10.0,
            strategyTag = config.strategyMode
        )
    }

    fun markAndEvaluatePositions(
        positions: List<ActiveTradePosition>,
        quote: MarketQuote,
        config: BotConfig,
        userId: String
    ): Pair<List<ActiveTradePosition>, List<TradeLog>> {
        val remaining = mutableListOf<ActiveTradePosition>()
        val closedTrades = mutableListOf<TradeLog>()
        val trailDist = if (config.trailingStopPips.isFinite() && config.trailingStopPips > 0.0) config.trailingStopPips * 0.10 else 0.0

        positions.forEach { pos ->
            val currentExit = if (pos.side == "BUY") quote.bid else quote.ask
            val tpTriggered = pos.takeProfit > 0.0 &&
                if (pos.side == "BUY") currentExit >= pos.takeProfit else currentExit <= pos.takeProfit
            val slTriggered = pos.stopLoss > 0.0 &&
                if (pos.side == "BUY") currentExit <= pos.stopLoss else currentExit >= pos.stopLoss

            if (tpTriggered || slTriggered) {
                closedTrades.add(closePositionToTradeLog(pos, quote, config, userId))
            } else {
                val trailedStopLoss = if (trailDist > 0.0) {
                    if (pos.side == "BUY" && currentExit - pos.entryPrice > trailDist) {
                        val candidate = ((currentExit - trailDist) * 100.0).roundToInt() / 100.0
                        max(pos.stopLoss, candidate)
                    } else if (pos.side == "SELL" && pos.entryPrice - currentExit > trailDist) {
                        val candidate = ((currentExit + trailDist) * 100.0).roundToInt() / 100.0
                        if (pos.stopLoss > 0.0) min(pos.stopLoss, candidate) else candidate
                    } else {
                        pos.stopLoss
                    }
                } else {
                    pos.stopLoss
                }
                val pipsRaw = (if (pos.side == "BUY") currentExit - pos.entryPrice else pos.entryPrice - currentExit) * 10.0
                val floatingUsd = ((pipsRaw * pos.lotSize * 10.0 - pos.lotSize * 3.5) * 100.0).roundToInt() / 100.0
                remaining.add(
                    pos.copy(
                        stopLoss = trailedStopLoss,
                        floatingPnlUsd = floatingUsd,
                        floatingPips = (pipsRaw * 10.0).roundToInt() / 10.0
                    )
                )
            }
        }
        return remaining to closedTrades
    }

    fun closePositionToTradeLog(
        pos: ActiveTradePosition,
        quote: MarketQuote,
        config: BotConfig,
        userId: String
    ): TradeLog {
        val exitPrice = if (pos.side == "BUY") quote.bid else quote.ask
        val pipsRaw = (if (pos.side == "BUY") exitPrice - pos.entryPrice else pos.entryPrice - exitPrice) * 10.0
        val pips = (pipsRaw * 10.0).roundToInt() / 10.0
        val grossUsd = pipsRaw * pos.lotSize * 10.0
        val commission = pos.lotSize * 3.5
        val netUsd = ((grossUsd - commission) * 100.0).roundToInt() / 100.0

        return TradeLog(
            userId = userId,
            symbol = pos.symbol,
            side = pos.side,
            entryPrice = pos.entryPrice,
            exitPrice = (exitPrice * 100.0).roundToInt() / 100.0,
            lotSize = pos.lotSize,
            stopLoss = pos.stopLoss,
            takeProfit = pos.takeProfit,
            profitUsd = netUsd,
            pips = pips,
            win = netUsd > 0.0,
            executionLatencyMs = config.heartbeatLatencyMs,
            strategyTag = pos.strategyTag,
            telegramNotified = false,
            executionSource = "QUANT_ENGINE"
        )
    }

    fun runBacktest(
        config: BotConfig,
        userId: String,
        periodDays: Int,
        spreadPips: Double,
        initialBalance: Double = 10000.0
    ): BacktestReport {
        val safeInitialBalance = (if (initialBalance.isFinite()) initialBalance else 10000.0).coerceAtLeast(100.0)
        val safeSpreadPips = (if (spreadPips.isFinite()) spreadPips else 1.8).coerceIn(0.0, 100.0)
        val slAtr = (if (config.stopLossAtrMult.isFinite()) config.stopLossAtrMult else 1.6).coerceIn(0.5, 5.0)
        val tpAtr = (if (config.takeProfitAtrMult.isFinite()) config.takeProfitAtrMult else 0.65).coerceIn(0.3, 8.0)

        val barCount = (periodDays * 24).coerceIn(120, 2400)
        val rng = Random(
            periodDays.toLong() * 31L +
                config.emaFastPeriod * 17L +
                config.emaSlowPeriod * 13L +
                (tpAtr * 100).toLong()
        )

        var price = 2620.0
        val closes = mutableListOf<Double>()
        val highs = mutableListOf<Double>()
        val lows = mutableListOf<Double>()
        val opens = mutableListOf<Double>()

        for (i in 0 until barCount) {
            val open = price
            val regimeWave = sin(i * 0.11) * 0.85 + sin(i * 0.037) * 0.55
            val step = regimeWave + (rng.nextDouble() - 0.49) * 1.45
            val close = (open + step).coerceIn(2450.0, 2850.0)
            val high = max(open, close) + rng.nextDouble() * 0.8
            val low = min(open, close) - rng.nextDouble() * 0.8
            opens.add(open)
            closes.add(close)
            highs.add(high)
            lows.add(low)
            price = close
        }

        val fastPeriod = config.emaFastPeriod.toInt().coerceIn(3, 50)
        val slowPeriod = config.emaSlowPeriod.toInt().coerceIn(max(fastPeriod + 2, 8), 200)
        val rsiLookback = config.rsiPeriod.toInt().coerceIn(5, 30)

        val candles = buildIndicators(
            opens, highs, lows, closes,
            fastPeriod = fastPeriod,
            slowPeriod = slowPeriod
        )

        var equity = safeInitialBalance
        var peakEquity = safeInitialBalance
        var maxDrawdownPct = 0.0
        var wins = 0
        var losses = 0
        var grossProfit = 0.0
        var grossLoss = 0.0
        val returns = mutableListOf<Double>()
        val equityCurve = mutableListOf(safeInitialBalance)
        val drawdownCurve = mutableListOf(0.0)
        val sampleTrades = mutableListOf<TradeLog>()

        var i = max(22, slowPeriod)
        val maxAllowedSpread = if (config.maxSpreadPips.isFinite()) config.maxSpreadPips else 3.0
        while (i < candles.size - 2) {
            val c = candles[i]
            val prev = candles[i - 1]
            val rsi = computeRsiAt(closes, i, rsiLookback)
            val atr = max(0.70, c.high - c.low)

            val side = if (safeSpreadPips <= maxAllowedSpread) {
                detectSignalSide(
                    last = c,
                    prev = prev,
                    rsi = rsi,
                    atr = atr,
                    config = config,
                    forced = false
                )
            } else null

            if (side != null) {
                val entry = c.close
                val sl = atr * slAtr
                val tp = atr * tpAtr
                val effectiveLots = computeEffectiveLotSize(config, sl, equity)
                val commissionUsd = effectiveLots * 3.5

                val next1 = candles[i + 1]
                val next2 = candles[i + 2]
                val tpHit1 = if (side == "BUY") next1.high >= entry + tp else next1.low <= entry - tp
                val slHit1 = if (side == "BUY") next1.low <= entry - sl else next1.high >= entry + sl
                val tpHit2 = if (side == "BUY") next2.high >= entry + tp else next2.low <= entry - tp
                val slHit2 = if (side == "BUY") next2.low <= entry - sl else next2.high >= entry + sl

                val isHitWin = when {
                    tpHit1 && !slHit1 -> true
                    !tpHit1 && slHit1 -> false
                    tpHit1 && slHit1 -> {
                        val delta1 = if (side == "BUY") next1.close - entry else entry - next1.close
                        delta1 > (safeSpreadPips * 0.10)
                    }
                    tpHit2 && !slHit2 -> true
                    !tpHit2 && slHit2 -> false
                    else -> {
                        val delta2 = if (side == "BUY") next2.close - entry else entry - next2.close
                        delta2 > (safeSpreadPips * 0.10)
                    }
                }

                val netPips = ((if (isHitWin) (tp * 10.0) - safeSpreadPips else -(sl * 10.0) - safeSpreadPips) * 10.0).roundToInt() / 10.0
                val rawPnl = netPips * effectiveLots * 10.0 - commissionUsd
                val netPnl = (rawPnl * 100.0).roundToInt() / 100.0
                val tradeWin = netPnl > 0.0

                if (tradeWin) {
                    wins++
                    grossProfit += netPnl
                } else {
                    losses++
                    grossLoss += abs(netPnl)
                }

                val prevEq = equity
                equity = max(1.0, equity + netPnl)
                returns.add(netPnl / max(100.0, prevEq))
                peakEquity = max(peakEquity, equity)
                val ddPct = ((peakEquity - equity) / peakEquity) * 100.0
                maxDrawdownPct = max(maxDrawdownPct, ddPct)

                equityCurve.add((equity * 100.0).roundToInt() / 100.0)
                drawdownCurve.add((ddPct * 100.0).roundToInt() / 100.0)

                if (sampleTrades.size < 25) {
                    val exitPrice = if (side == "BUY") entry + netPips / 10.0 else entry - netPips / 10.0
                    sampleTrades.add(
                        TradeLog(
                            userId = userId,
                            symbol = "XAUUSD",
                            side = side,
                            entryPrice = (entry * 100.0).roundToInt() / 100.0,
                            exitPrice = (max(1.0, exitPrice) * 100.0).roundToInt() / 100.0,
                            lotSize = effectiveLots,
                            stopLoss = (max(0.0, if (side == "BUY") entry - sl else entry + sl) * 100.0).roundToInt() / 100.0,
                            takeProfit = (max(0.0, if (side == "BUY") entry + tp else entry - tp) * 100.0).roundToInt() / 100.0,
                            profitUsd = netPnl,
                            pips = netPips,
                            win = tradeWin,
                            executionLatencyMs = config.heartbeatLatencyMs,
                            strategyTag = config.strategyMode,
                            telegramNotified = false,
                            executionSource = "QUANT_ENGINE"
                        )
                    )
                }
                i += 2
            } else {
                i += 1
            }
        }

        val totalTrades = wins + losses
        val winRate = if (totalTrades > 0) (wins.toDouble() / totalTrades.toDouble()) * 100.0 else 0.0
        val profitFactor = if (grossLoss > 0.0) grossProfit / grossLoss else if (grossProfit > 0.0) 9.99 else 0.0
        val meanRet = if (returns.isNotEmpty()) returns.average() else 0.0
        val stdRet = if (returns.size > 1) {
            var sumSq = 0.0
            for (r in returns) {
                val d = r - meanRet
                sumSq += d * d
            }
            sqrt(sumSq / returns.size).coerceAtLeast(0.0001)
        } else 0.01
        val sharpe = ((meanRet / stdRet) * sqrt(252.0)).coerceIn(-10.0, 15.0)

        val run = BacktestRun(
            userId = userId,
            strategyName = config.strategyName,
            timeframe = config.timeframe,
            periodDays = periodDays.toLong(),
            totalTrades = totalTrades.toLong(),
            winRatePercent = (winRate * 10.0).roundToInt() / 10.0,
            profitFactor = (profitFactor * 100.0).roundToInt() / 100.0,
            maxDrawdownPercent = (maxDrawdownPct * 100.0).roundToInt() / 100.0,
            netProfitUsd = ((equity - safeInitialBalance) * 100.0).roundToInt() / 100.0,
            sharpeRatio = (sharpe * 100.0).roundToInt() / 100.0,
            spreadPips = safeSpreadPips
        )

        if (equityCurve.size < 2) {
            equityCurve.add((equity * 100.0).roundToInt() / 100.0)
        }
        if (drawdownCurve.size < 2) {
            drawdownCurve.add(0.0)
        }

        return BacktestReport(
            run = run,
            equityCurve = downsample(equityCurve, 60),
            drawdownCurve = downsample(drawdownCurve, 60),
            sampleTrades = sampleTrades.reversed()
        )
    }

    private fun buildIndicators(
        opens: List<Double>,
        highs: List<Double>,
        lows: List<Double>,
        closes: List<Double>,
        fastPeriod: Int,
        slowPeriod: Int
    ): List<Candle> {
        val fastAlpha = 2.0 / (fastPeriod + 1.0)
        val slowAlpha = 2.0 / (slowPeriod + 1.0)
        var emaFast = closes.firstOrNull() ?: 2650.0
        var emaSlow = closes.firstOrNull() ?: 2650.0
        var cumTp = 0.0

        return closes.indices.map { i ->
            val c = closes[i]
            emaFast = c * fastAlpha + emaFast * (1.0 - fastAlpha)
            emaSlow = c * slowAlpha + emaSlow * (1.0 - slowAlpha)
            val typical = (highs[i] + lows[i] + c) / 3.0
            cumTp += typical
            val vwap = cumTp / (i + 1)
            Candle(
                index = i,
                open = opens[i],
                high = highs[i],
                low = lows[i],
                close = c,
                emaFast = emaFast,
                emaSlow = emaSlow,
                vwap = vwap
            )
        }
    }

    private fun computeAtr(candles: List<Candle>, period: Int): Double {
        if (candles.size < 2) return 1.2
        val count = min(period, candles.size)
        val start = candles.size - count
        var sum = 0.0
        for (i in start until candles.size) {
            val c = candles[i]
            sum += (c.high - c.low)
        }
        return sum / count.toDouble()
    }

    private fun computeRsiAt(closes: List<Double>, endInclusive: Int, period: Int): Double {
        if (endInclusive < period || period <= 0) return 50.0
        var gains = 0.0
        var losses = 0.0
        val start = endInclusive - period + 1
        for (i in start..endInclusive) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0.0) gains += diff else losses += abs(diff)
        }
        if (gains == 0.0 && losses == 0.0) return 50.0
        if (losses == 0.0) return 75.0
        val rs = (gains / period) / (losses / period)
        return 100.0 - (100.0 / (1.0 + rs))
    }

    private fun downsample(values: List<Double>, maxPoints: Int): List<Double> {
        if (values.size <= maxPoints || maxPoints < 2) return values
        val lastIdx = values.lastIndex
        val step = lastIdx.toDouble() / (maxPoints - 1).toDouble()
        return (0 until maxPoints).map { idx ->
            values[min(lastIdx, (idx * step).roundToInt())]
        }
    }
}
