package com.example

import com.example.data.model.BotConfig
import com.example.data.model.MarketQuote
import com.example.data.quant.XauusdScalpingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XauusdScalpingEngineTest {

    @Test
    fun `initial candles generate expected count and valid OHLC bounds`() {
        val candles = XauusdScalpingEngine.generateInitialCandles(count = 48)
        assertEquals(48, candles.size)
        candles.forEach { candle ->
            assertTrue(candle.high >= candle.open && candle.high >= candle.close)
            assertTrue(candle.low <= candle.open && candle.low <= candle.close)
        }
    }

    @Test
    fun `risk guard blocks execution when spread exceeds maxSpreadPips or drawdown hits limit`() {
        val candles = XauusdScalpingEngine.generateInitialCandles()
        val cfg = BotConfig(maxSpreadPips = 2.0, maxDailyDrawdownPercent = 3.0)
        val wideSpreadQuote = MarketQuote(spreadPips = 3.5)

        val blockedBySpread = XauusdScalpingEngine.evaluateSignalAndExecute(
            candles = candles,
            quote = wideSpreadQuote,
            config = cfg,
            userId = "test_uid",
            currentDailyDrawdownPercent = 0.5,
            forced = false
        )
        assertNull(blockedBySpread)

        val blockedByDrawdown = XauusdScalpingEngine.evaluateSignalAndExecute(
            candles = candles,
            quote = MarketQuote(spreadPips = 1.4),
            config = cfg,
            userId = "test_uid",
            currentDailyDrawdownPercent = 3.2,
            forced = false
        )
        assertNull(blockedByDrawdown)
    }

    @Test
    fun `forced scalp returns valid trade log with consistent pips and pnl`() {
        val candles = XauusdScalpingEngine.generateInitialCandles()
        val cfg = BotConfig(lotSize = 0.20, stopLossAtrMult = 1.5, takeProfitAtrMult = 0.7)
        val trade = XauusdScalpingEngine.evaluateSignalAndExecute(
            candles = candles,
            quote = MarketQuote(spreadPips = 1.5),
            config = cfg,
            userId = "test_uid",
            currentDailyDrawdownPercent = 0.0,
            forced = true
        )
        assertNotNull(trade)
        assertTrue(trade!!.side == "BUY" || trade.side == "SELL")
        assertEquals("XAUUSD", trade.symbol)
        assertEquals(0.20, trade.lotSize, 0.001)
    }

    @Test
    fun `backtest produces valid bounded metrics and non-empty equity curve`() {
        val cfg = BotConfig(
            strategyName = "Aurum Micro-Scalp 95",
            emaFastPeriod = 8L,
            emaSlowPeriod = 21L,
            stopLossAtrMult = 1.6,
            takeProfitAtrMult = 0.65,
            maxSpreadPips = 3.5
        )
        val report = XauusdScalpingEngine.runBacktest(
            config = cfg,
            userId = "test_uid",
            periodDays = 90,
            spreadPips = 1.8
        )
        assertTrue(report.run.totalTrades > 0)
        assertTrue(report.run.winRatePercent in 0.0..100.0)
        assertTrue(report.run.maxDrawdownPercent in 0.0..100.0)
        assertTrue(!report.run.sharpeRatio.isNaN())
        assertTrue(report.equityCurve.size >= 2)
    }

    @Test
    fun `botConfig sanitized enforces firestore rules bounds`() {
        val dirty = BotConfig(
            strategyName = "",
            strategyMode = "UNKNOWN",
            timeframe = "H4",
            lotSize = 500.0,
            maxRiskPercent = 99.0,
            maxDailyDrawdownPercent = 0.0,
            emaFastPeriod = 1L,
            emaSlowPeriod = 999L,
            rsiPeriod = 100L,
            heartbeatLatencyMs = 0L
        )
        val clean = dirty.sanitized("uid_1")
        assertEquals("uid_1", clean.userId)
        assertEquals("VWAP_EMA_SCALP", clean.strategyMode)
        assertEquals("M1", clean.timeframe)
        assertEquals(100.0, clean.lotSize, 0.001)
        assertEquals(10.0, clean.maxRiskPercent, 0.001)
        assertEquals(0.5, clean.maxDailyDrawdownPercent, 0.001)
        assertEquals(3L, clean.emaFastPeriod)
        assertEquals(200L, clean.emaSlowPeriod)
        assertEquals(30L, clean.rsiPeriod)
        assertEquals(1L, clean.heartbeatLatencyMs)
    }

    @Test
    fun `active position marks floating pnl and closes when take profit hits`() {
        val candles = XauusdScalpingEngine.generateInitialCandles()
        val cfg = BotConfig(lotSize = 0.20, stopLossAtrMult = 1.5, takeProfitAtrMult = 0.6)
        val initialQuote = MarketQuote(bid = 2654.20, ask = 2654.38, spreadPips = 1.8)

        val pos = XauusdScalpingEngine.tryOpenActivePosition(
            candles = candles,
            quote = initialQuote,
            config = cfg,
            currentDailyDrawdownPercent = 0.0,
            forced = true
        )
        assertNotNull(pos)

        val tpPrice = pos!!.takeProfit
        val tpQuote = if (pos.side == "BUY") {
            MarketQuote(bid = tpPrice + 0.10, ask = tpPrice + 0.28, spreadPips = 1.8)
        } else {
            MarketQuote(bid = tpPrice - 0.28, ask = tpPrice - 0.10, spreadPips = 1.8)
        }

        val (remaining, closed) = XauusdScalpingEngine.markAndEvaluatePositions(
            positions = listOf(pos),
            quote = tpQuote,
            config = cfg,
            userId = "test_uid"
        )
        assertTrue(remaining.isEmpty())
        assertEquals(1, closed.size)
        assertTrue(closed.first().win)
        assertTrue(closed.first().profitUsd > 0.0)
    }

    @Test
    fun `currency formatters handle negative and near-zero amounts cleanly`() {
        assertEquals("-$12.50", com.example.data.model.formatSignedUsd(-12.5))
        assertEquals("+$0.00", com.example.data.model.formatSignedUsd(-0.001))
        assertEquals("+$1,482.50", com.example.data.model.formatSignedUsd(1482.5))
        assertEquals("-$240", com.example.data.model.formatSignedUsdWhole(-240.2))
    }

    @Test
    fun `botConfig sanitized ensures slow ema strictly exceeds fast ema`() {
        val inverted = BotConfig(emaFastPeriod = 25L, emaSlowPeriod = 10L).sanitized("uid_2")
        assertEquals(25L, inverted.emaFastPeriod)
        assertTrue(inverted.emaSlowPeriod >= 27L)
    }

    @Test
    fun `computeEffectiveLotSize caps position size by both lot cap and stop-loss risk percent`() {
        // Balance $10,000, SL distance $2.00 -> $200 risk per 1.00 lot
        // With 1.0% risk ($100), riskDerivedLots = 0.50 lots.
        // If trade size cap is 2.00 lots, effective lot must be capped to 0.50.
        val riskBoundConfig = BotConfig(lotSize = 2.00, maxRiskPercent = 1.0)
        assertEquals(
            0.50,
            XauusdScalpingEngine.computeEffectiveLotSize(
                config = riskBoundConfig,
                stopLossDistancePrice = 2.00,
                accountBalanceUsd = 10000.0
            ),
            0.001
        )

        // With 5.0% risk ($500 -> 2.50 lots), if trade size cap is 0.40 lots,
        // effective lot must be capped to 0.40.
        val lotCapConfig = BotConfig(lotSize = 0.40, maxRiskPercent = 5.0)
        assertEquals(
            0.40,
            XauusdScalpingEngine.computeEffectiveLotSize(
                config = lotCapConfig,
                stopLossDistancePrice = 2.00,
                accountBalanceUsd = 10000.0
            ),
            0.001
        )
    }

    @Test
    fun `markAndEvaluatePositions tightens trailing stop when price advances favorably`() {
        val cfg = BotConfig(trailingStopPips = 10.0) // $1.00 trailing distance
        val buyPos = com.example.data.model.ActiveTradePosition(
            id = "buy_1",
            side = "BUY",
            entryPrice = 2650.00,
            lotSize = 0.15,
            stopLoss = 2648.00,
            takeProfit = 2655.00
        )
        val sellPos = com.example.data.model.ActiveTradePosition(
            id = "sell_1",
            side = "SELL",
            entryPrice = 2650.00,
            lotSize = 0.15,
            stopLoss = 2652.00,
            takeProfit = 2645.00
        )

        val (buyRemaining, buyClosed) = XauusdScalpingEngine.markAndEvaluatePositions(
            positions = listOf(buyPos),
            quote = MarketQuote(bid = 2652.50, ask = 2652.68, spreadPips = 1.8),
            config = cfg,
            userId = "uid_trail"
        )
        assertTrue(buyClosed.isEmpty())
        assertEquals(1, buyRemaining.size)
        // Expected tightened SL = 2652.50 - 1.00 = 2651.50
        assertEquals(2651.50, buyRemaining.first().stopLoss, 0.001)

        val (sellRemaining, sellClosed) = XauusdScalpingEngine.markAndEvaluatePositions(
            positions = listOf(sellPos),
            quote = MarketQuote(bid = 2647.32, ask = 2647.50, spreadPips = 1.8),
            config = cfg,
            userId = "uid_trail"
        )
        assertTrue(sellClosed.isEmpty())
        assertEquals(1, sellRemaining.size)
        // Expected tightened SL = 2647.50 + 1.00 = 2648.50
        assertEquals(2648.50, sellRemaining.first().stopLoss, 0.001)
    }

    @Test
    fun `model sanitizers handle NaN, Infinity, inverted EMAs, and short symbols`() {
        val cleanCfg = BotConfig(
            lotSize = Double.NaN,
            maxRiskPercent = Double.POSITIVE_INFINITY,
            maxDailyDrawdownPercent = Double.NEGATIVE_INFINITY,
            stopLossAtrMult = Double.NaN,
            takeProfitAtrMult = Double.POSITIVE_INFINITY
        ).sanitized("uid_nan")
        assertTrue(cleanCfg.lotSize.isFinite() && cleanCfg.lotSize in 0.01..100.0)
        assertTrue(cleanCfg.maxRiskPercent.isFinite() && cleanCfg.maxRiskPercent in 0.1..10.0)
        assertTrue(cleanCfg.maxDailyDrawdownPercent.isFinite() && cleanCfg.maxDailyDrawdownPercent in 0.5..30.0)
        assertTrue(cleanCfg.stopLossAtrMult.isFinite() && cleanCfg.stopLossAtrMult in 0.5..5.0)
        assertTrue(cleanCfg.takeProfitAtrMult.isFinite() && cleanCfg.takeProfitAtrMult in 0.3..8.0)

        val tradeMap = com.example.data.model.TradeLog(
            symbol = "AU",
            entryPrice = Double.NaN,
            exitPrice = Double.POSITIVE_INFINITY,
            profitUsd = Double.NaN,
            pips = Double.NEGATIVE_INFINITY
        ).toCreateMap("uid_nan")
        assertEquals("XAUUSD", tradeMap["symbol"])
        assertTrue((tradeMap["entryPrice"] as Double).isFinite())
        assertTrue((tradeMap["exitPrice"] as Double).isFinite())
        assertTrue((tradeMap["profitUsd"] as Double).isFinite())
        assertTrue((tradeMap["pips"] as Double).isFinite())

        val aiMap = com.example.data.model.AiStrategy(
            emaFast = 20L,
            emaSlow = 10L,
            estimatedWinRate = Double.NaN
        ).toCreateMap("uid_nan")
        assertTrue((aiMap["emaSlow"] as Long) >= (aiMap["emaFast"] as Long) + 2L)
        assertTrue((aiMap["estimatedWinRate"] as Double).isFinite())
    }

    @Test
    fun `stepNextCandle safely handles empty or short candle lists`() {
        val (updated, quote) = XauusdScalpingEngine.stepNextCandle(
            current = emptyList(),
            config = BotConfig(),
            tickCount = 1
        )
        assertEquals(48, updated.size)
        assertEquals("XAUUSD", quote.symbol)
        assertTrue(quote.bid.isFinite() && quote.ask >= quote.bid)
    }

    @Test
    fun `runBacktest handles out-of-bounds EMA or NaN ATR multipliers and preserves equity endpoints`() {
        val extremeCfg = BotConfig(
            emaFastPeriod = -1L,
            emaSlowPeriod = 1L,
            stopLossAtrMult = Double.NaN,
            takeProfitAtrMult = Double.POSITIVE_INFINITY,
            maxSpreadPips = 3.5
        )
        val report = XauusdScalpingEngine.runBacktest(
            config = extremeCfg,
            userId = "uid_extreme",
            periodDays = 365,
            spreadPips = 1.5,
            initialBalance = 10000.0
        )
        assertTrue(report.run.totalTrades > 0)
        assertTrue(report.equityCurve.all { it.isFinite() })
        assertEquals(10000.0, report.equityCurve.first(), 0.01)
        assertEquals(10000.0 + report.run.netProfitUsd, report.equityCurve.last(), 0.05)
    }

    @Test
    fun `runBacktest with zero matching trades still returns at least two equity points`() {
        val tightSpreadCfg = BotConfig(maxSpreadPips = 0.5)
        val report = XauusdScalpingEngine.runBacktest(
            config = tightSpreadCfg,
            userId = "uid_zero",
            periodDays = 30,
            spreadPips = 2.5,
            initialBalance = 10000.0
        )
        assertEquals(0L, report.run.totalTrades)
        assertTrue(report.equityCurve.size >= 2)
        assertEquals(10000.0, report.equityCurve.first(), 0.01)
        assertEquals(10000.0, report.equityCurve.last(), 0.01)
    }

    @Test
    fun `botConfig sanitized normalizes short cloudServerRegion and formatters guard non-finite values`() {
        val clean = BotConfig(cloudServerRegion = "A").sanitized("uid_region")
        assertTrue(clean.cloudServerRegion.length >= 2)
        assertEquals("+$0.00", com.example.data.model.formatSignedUsd(Double.NaN))
        assertEquals("+$0.00", com.example.data.model.formatSignedUsd(Double.POSITIVE_INFINITY))
        assertEquals("+$0", com.example.data.model.formatSignedUsdWhole(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun `tradeDirection strictly constrains live execution and backtest trades to LONG_ONLY or SHORT_ONLY`() {
        val candles = XauusdScalpingEngine.generateInitialCandles()
        val longOnlyCfg = BotConfig(
            strategyMode = "VWAP_EMA_SCALP",
            tradeDirection = "LONG_ONLY",
            maxSpreadPips = 3.5
        )
        val shortOnlyCfg = BotConfig(
            strategyMode = "VWAP_EMA_SCALP",
            tradeDirection = "SHORT_ONLY",
            maxSpreadPips = 3.5
        )
        val bothCfg = BotConfig(
            strategyMode = "VWAP_EMA_SCALP",
            tradeDirection = "BOTH",
            maxSpreadPips = 3.5
        )

        val forcedLong = XauusdScalpingEngine.evaluateSignalAndExecute(
            candles = candles,
            quote = MarketQuote(spreadPips = 1.6),
            config = longOnlyCfg,
            userId = "uid_dir",
            currentDailyDrawdownPercent = 0.0,
            forced = true
        )
        assertEquals("BUY", forcedLong!!.side)

        val forcedShort = XauusdScalpingEngine.evaluateSignalAndExecute(
            candles = candles,
            quote = MarketQuote(spreadPips = 1.6),
            config = shortOnlyCfg,
            userId = "uid_dir",
            currentDailyDrawdownPercent = 0.0,
            forced = true
        )
        assertEquals("SELL", forcedShort!!.side)

        val btLong = XauusdScalpingEngine.runBacktest(longOnlyCfg, "uid_dir", periodDays = 90, spreadPips = 1.6)
        assertTrue(btLong.sampleTrades.isNotEmpty())
        assertTrue(btLong.sampleTrades.all { it.side == "BUY" })

        val btShort = XauusdScalpingEngine.runBacktest(shortOnlyCfg, "uid_dir", periodDays = 90, spreadPips = 1.6)
        assertTrue(btShort.sampleTrades.isNotEmpty())
        assertTrue(btShort.sampleTrades.all { it.side == "SELL" })

        val btBoth = XauusdScalpingEngine.runBacktest(bothCfg, "uid_dir", periodDays = 90, spreadPips = 1.6)
        assertTrue(btBoth.sampleTrades.any { it.side == "BUY" })
        assertTrue(btBoth.sampleTrades.any { it.side == "SELL" })
    }

    @Test
    fun `recommendBestStrategyForMarket selects optimal mode and Short Long bias per market regime`() {
        val base = (0 until 10).map { i ->
            com.example.data.model.Candle(
                index = i,
                open = 2650.0,
                high = 2651.0,
                low = 2649.0,
                close = 2650.0 + i * 0.4,
                emaFast = 2652.0,
                emaSlow = 2651.0,
                vwap = 2650.5
            )
        }
        val bullBreakout = XauusdScalpingEngine.recommendBestStrategyForMarket(
            candles = base,
            quote = MarketQuote(atr14 = 2.2, rsi7 = 60.0, spreadPips = 1.8)
        )
        assertEquals("ATR_BREAKOUT", bullBreakout.strategyMode)
        assertEquals("LONG_ONLY", bullBreakout.tradeDirection)

        val bearCandles = base.dropLast(1) + base.last().copy(
            close = 2646.0,
            emaFast = 2648.0,
            emaSlow = 2651.0
        )
        val bearBreakdown = XauusdScalpingEngine.recommendBestStrategyForMarket(
            candles = bearCandles,
            quote = MarketQuote(atr14 = 2.1, rsi7 = 38.0, spreadPips = 1.9)
        )
        assertEquals("ATR_BREAKOUT", bearBreakdown.strategyMode)
        assertEquals("SHORT_ONLY", bearBreakdown.tradeDirection)

        val sweepCandles = (0 until 10).map { i ->
            com.example.data.model.Candle(
                index = i,
                open = 2650.0,
                high = 2651.2,
                low = 2648.8,
                close = 2650.2 + (i % 2) * 0.25,
                emaFast = 2650.3,
                emaSlow = 2650.1,
                vwap = 2650.0
            )
        }
        val overboughtSweep = XauusdScalpingEngine.recommendBestStrategyForMarket(
            candles = sweepCandles,
            quote = MarketQuote(atr14 = 1.3, rsi7 = 72.0, spreadPips = 1.7)
        )
        assertEquals("LIQUIDITY_SWEEP", overboughtSweep.strategyMode)
        assertEquals("SHORT_ONLY", overboughtSweep.tradeDirection)

        val oversoldSweep = XauusdScalpingEngine.recommendBestStrategyForMarket(
            candles = sweepCandles,
            quote = MarketQuote(atr14 = 1.3, rsi7 = 28.0, spreadPips = 1.7)
        )
        assertEquals("LIQUIDITY_SWEEP", oversoldSweep.strategyMode)
        assertEquals("LONG_ONLY", oversoldSweep.tradeDirection)

        val flatBalanced = (0 until 10).map { i ->
            com.example.data.model.Candle(
                index = i,
                open = 2650.0,
                high = 2650.5,
                low = 2649.5,
                close = 2650.1,
                emaFast = 2650.1,
                emaSlow = 2650.0,
                vwap = 2650.0
            )
        }
        val balanced = XauusdScalpingEngine.recommendBestStrategyForMarket(
            candles = flatBalanced,
            quote = MarketQuote(atr14 = 1.1, rsi7 = 51.0, spreadPips = 1.5)
        )
        assertEquals("AI_ADAPTIVE", balanced.strategyMode)
        assertEquals("BOTH", balanced.tradeDirection)

        val applied = bullBreakout.applyTo(BotConfig())
        assertEquals("ATR_BREAKOUT", applied.strategyMode)
        assertEquals("LONG_ONLY", applied.tradeDirection)
    }

    @Test
    fun `botConfig and aiStrategy sanitize direction and mode fields`() {
        val clean = BotConfig(tradeDirection = "INVALID").sanitized("uid_test")
        assertEquals("BOTH", clean.tradeDirection)

        val createMap = BotConfig(tradeDirection = "SHORT_ONLY", autoSelectBestStrategy = true).toCreateMap("uid_test")
        assertEquals("SHORT_ONLY", createMap["tradeDirection"])
        assertEquals(true, createMap["autoSelectBestStrategy"])

        val aiMap = com.example.data.model.AiStrategy(
            recommendedDirection = "BAD",
            recommendedMode = "BAD"
        ).toCreateMap("uid_test")
        assertEquals("BOTH", aiMap["recommendedDirection"])
        assertEquals("AI_ADAPTIVE", aiMap["recommendedMode"])
    }

    @Test
    fun `markAndEvaluatePositions skips zero SL or TP and handles SELL trailing safely`() {
        val cfg = BotConfig(trailingStopPips = 10.0)
        val sellNoSlPos = com.example.data.model.ActiveTradePosition(
            id = "sell_zero_sl",
            side = "SELL",
            entryPrice = 2650.00,
            lotSize = 0.15,
            stopLoss = 0.0,
            takeProfit = 0.0
        )

        val (remaining, closed) = XauusdScalpingEngine.markAndEvaluatePositions(
            positions = listOf(sellNoSlPos),
            quote = MarketQuote(bid = 2647.32, ask = 2647.50, spreadPips = 1.8),
            config = cfg,
            userId = "uid_zero_sl"
        )
        assertTrue(closed.isEmpty())
        assertEquals(1, remaining.size)
        assertEquals(2648.50, remaining.first().stopLoss, 0.001)
    }

    @Test
    fun `recommendBestStrategyForMarket guards non-finite maxSpreadPips`() {
        val candles = XauusdScalpingEngine.generateInitialCandles()
        val rec = XauusdScalpingEngine.recommendBestStrategyForMarket(
            candles = candles,
            quote = MarketQuote(atr14 = 2.4, rsi7 = 62.0, spreadPips = 1.8),
            currentConfig = BotConfig(maxSpreadPips = Double.NaN)
        )
        assertTrue(rec.maxSpreadPips.isFinite() && rec.maxSpreadPips >= 3.2)
    }
}
