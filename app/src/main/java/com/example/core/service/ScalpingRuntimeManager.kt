package com.example.core.service

import android.content.Context
import android.util.Log
import com.example.core.notifications.TradeNotificationHelper
import com.example.core.time.LocationTimeHelper
import com.example.data.model.ActiveTradePosition
import com.example.data.model.BotConfig
import com.example.data.model.Candle
import com.example.data.model.MarketQuote
import com.example.data.model.TradeLog
import com.example.data.model.formatSignedUsd
import com.example.data.network.TelegramAndMt5Client
import com.example.data.quant.XauusdScalpingEngine
import com.example.data.repository.TradingRepository
import com.example.data.repository.UserPreferencesRepository
import com.example.data.repository.UserPrefs
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

data class MarketFeedSnapshot(
    val candles: List<Candle>,
    val quote: MarketQuote
)

/**
 * Process-scoped 24/7 execution & telemetry coordinator.
 * Keeps a single deterministic market & risk-guard loop alive across Activity rotations and
 * when [ScalpingBotForegroundService] runs in the background, while enforcing strict UID isolation.
 */
object ScalpingRuntimeManager {

    private const val TAG = "ScalpingRuntimeManager"

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            Log.e(TAG, "Recovered uncaught coroutine exception in 24/7 runtime", throwable)
        }
    }

    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)

    private val sessionLock = Any()
    private val configSyncMutex = Mutex()
    private val tradePersistMutex = Mutex()
    private val tickEvalMutex = Mutex()

    private var activeUserId: String? = null
    private var appContextRef: Context? = null
    private var repositoryRef: TradingRepository? = null
    private var prefsRepoRef: UserPreferencesRepository? = null
    private var networkClientRef: TelegramAndMt5Client? = null

    private var loopJob: Job? = null
    private var configObserverJob: Job? = null
    private var logsObserverJob: Job? = null
    private var prefsObserverJob: Job? = null

    private val initialCandles = XauusdScalpingEngine.generateInitialCandles()
    private val initialQuote = MarketQuote()

    private val _marketFeed = MutableStateFlow(MarketFeedSnapshot(initialCandles, initialQuote))
    val marketFeed: StateFlow<MarketFeedSnapshot> = _marketFeed.asStateFlow()

    private val _activePositions = MutableStateFlow<List<ActiveTradePosition>>(emptyList())
    val activePositions: StateFlow<List<ActiveTradePosition>> = _activePositions.asStateFlow()

    private val _isForegroundServiceActive = MutableStateFlow(false)
    val isForegroundServiceActive: StateFlow<Boolean> = _isForegroundServiceActive.asStateFlow()

    private val _latestConfig = MutableStateFlow<BotConfig?>(null)
    val latestConfig: StateFlow<BotConfig?> = _latestConfig.asStateFlow()

    private val _latestLogs = MutableStateFlow<List<TradeLog>>(emptyList())
    private val _latestPrefs = MutableStateFlow(UserPrefs())

    private val _runtimeErrorMessage = MutableStateFlow<String?>(null)
    val runtimeErrorMessage: StateFlow<String?> = _runtimeErrorMessage.asStateFlow()

    private val nextNotificationId = AtomicInteger(1000)

    @Volatile
    private var riskGuardPauseInFlight = false

    @Volatile
    private var lastSpreadAlertMs = 0L

    @Volatile
    private var lastRiskBlockAlertMs = 0L

    @Volatile
    private var lastAutoAdaptSyncMs = 0L

    @Volatile
    private var tickCounter = 0

    val currentLanguage: com.example.data.model.AppLanguage
        get() = _latestPrefs.value.language

    fun setForegroundServiceActive(active: Boolean) {
        _isForegroundServiceActive.value = active
    }

    fun clearRuntimeError() {
        _runtimeErrorMessage.value = null
    }

    fun getOrCreateNetworkClient(): TelegramAndMt5Client {
        synchronized(sessionLock) {
            return networkClientRef ?: TelegramAndMt5Client().also { networkClientRef = it }
        }
    }

    fun ensureSession(
        context: Context,
        userId: String,
        repository: TradingRepository? = null,
        prefsRepo: UserPreferencesRepository? = null,
        networkClient: TelegramAndMt5Client? = null
    ) {
        if (userId.isBlank()) return
        val appCtx = context.applicationContext
        synchronized(sessionLock) {
            if (activeUserId != null && activeUserId != userId) {
                stopSessionLocked()
            }
            appContextRef = appCtx
            val repo = repository ?: repositoryRef ?: TradingRepository(appCtx)
            val prefs = prefsRepo ?: prefsRepoRef ?: UserPreferencesRepository(appCtx)
            val client = networkClient ?: networkClientRef ?: TelegramAndMt5Client()

            repositoryRef = repo
            prefsRepoRef = prefs
            networkClientRef = client

            if (activeUserId == userId && loopJob?.isActive == true) {
                return
            }

            activeUserId = userId
            startObserversLocked(userId, repo, prefs)
            startMarketLoopLocked(appCtx, userId, repo, client)
        }
    }

    fun updateObservedState(
        config: BotConfig?,
        logs: List<TradeLog>?,
        prefs: UserPrefs?
    ) {
        if (config != null) _latestConfig.value = config
        if (logs != null) _latestLogs.value = logs
        if (prefs != null) _latestPrefs.value = prefs
    }

    fun stopSession() {
        synchronized(sessionLock) {
            stopSessionLocked()
        }
    }

    private fun stopSessionLocked() {
        activeUserId = null
        loopJob?.cancel()
        loopJob = null
        configObserverJob?.cancel()
        configObserverJob = null
        logsObserverJob?.cancel()
        logsObserverJob = null
        prefsObserverJob?.cancel()
        prefsObserverJob = null
        _activePositions.value = emptyList()
        _latestConfig.value = null
        _latestLogs.value = emptyList()
        _isForegroundServiceActive.value = false
        riskGuardPauseInFlight = false
        tickCounter = 0
        networkClientRef?.shutdown()
        networkClientRef = null
        repositoryRef = null
        prefsRepoRef = null
    }

    private fun startObserversLocked(
        userId: String,
        repo: TradingRepository,
        prefsRepo: UserPreferencesRepository
    ) {
        configObserverJob?.cancel()
        configObserverJob = runtimeScope.launch {
            while (isActive && activeUserId == userId) {
                try {
                    repo.observeBotConfig(userId).collectLatest { cfg ->
                        _latestConfig.value = cfg
                        appContextRef?.let { ctx ->
                            if (cfg.botRunning && Firebase.auth.currentUser?.uid == userId) {
                                ScalpingBotForegroundService.syncServiceState(ctx, shouldRun = true)
                            } else {
                                ScalpingBotForegroundService.syncServiceState(ctx, shouldRun = false)
                            }
                        }
                    }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Runtime config observer interrupted; backing off before retry", e)
                    delay(5_000L)
                }
            }
        }

        logsObserverJob?.cancel()
        logsObserverJob = runtimeScope.launch {
            while (isActive && activeUserId == userId) {
                try {
                    repo.observeTradeLogs(userId).collectLatest { logs ->
                        _latestLogs.value = logs
                    }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Runtime logs observer interrupted; backing off before retry", e)
                    delay(5_000L)
                }
            }
        }

        prefsObserverJob?.cancel()
        prefsObserverJob = runtimeScope.launch {
            prefsRepo.prefsFlow.collectLatest { prefs ->
                _latestPrefs.value = prefs
            }
        }
    }

    private fun startMarketLoopLocked(
        appContext: Context,
        userId: String,
        repo: TradingRepository,
        networkClient: TelegramAndMt5Client
    ) {
        loopJob?.cancel()
        loopJob = runtimeScope.launch {
            while (isActive && activeUserId == userId) {
                delay(2600L)
                try {
                    processSingleMarketTick(appContext, userId, repo, networkClient)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    // Protect 24/7 loop from any unexpected transient runtime exception
                    Log.e(TAG, "24/7 market tick recovered from unexpected error", t)
                }
            }
        }
    }

    suspend fun runBackgroundSyncPulse(appContext: Context, userId: String): Result<Boolean> {
        if (userId.isBlank() || Firebase.auth.currentUser?.uid != userId) {
            return Result.success(false)
        }
        val appCtx = appContext.applicationContext
        ensureSession(appCtx, userId)
        val repo = synchronized(sessionLock) { repositoryRef } ?: TradingRepository(appCtx)
        val networkClient = getOrCreateNetworkClient()

        val cfg = repo.fetchBotConfigOnce(userId).getOrElse { err ->
            return Result.failure(err)
        }
        val logs = repo.fetchTradeLogsOnce(userId).getOrElse { err ->
            return Result.failure(err)
        }
        updateObservedState(config = cfg, logs = logs, prefs = null)

        if (!cfg.botRunning) {
            ScalpingBotForegroundService.syncServiceState(appCtx, shouldRun = false)
            return Result.success(false)
        }

        // Opportunistically resume ForegroundService if quota/OS allows; safe if background-restricted
        ScalpingBotForegroundService.syncServiceState(appCtx, shouldRun = true)
        processSingleMarketTick(appCtx, userId, repo, networkClient, forceEvaluation = true)
        return Result.success(true)
    }

    private suspend fun processSingleMarketTick(
        appContext: Context,
        userId: String,
        repo: TradingRepository,
        networkClient: TelegramAndMt5Client,
        forceEvaluation: Boolean = false
    ) = tickEvalMutex.withLock {
        val cfg = _latestConfig.value ?: BotConfig(userId = userId)
        val currentCandles = _marketFeed.value.candles
        val tick = ++tickCounter

        val (updatedCandles, updatedQuote, bestForMarket) = withContext(Dispatchers.Default) {
            val (nextCandles, nextQuote) = XauusdScalpingEngine.stepNextCandle(
                currentCandles,
                cfg,
                tick
            )
            val rec = XauusdScalpingEngine.recommendBestStrategyForMarket(
                candles = nextCandles,
                quote = nextQuote,
                currentConfig = cfg
            )
            Triple(nextCandles, nextQuote, rec)
        }
        _marketFeed.value = MarketFeedSnapshot(updatedCandles, updatedQuote)

        val effectiveConfig = if (cfg.autoSelectBestStrategy) bestForMarket.applyTo(cfg) else cfg
        val isSignedInUser = Firebase.auth.currentUser?.uid == userId
        val hasLoadedCloudConfig = _latestConfig.value != null

        if (cfg.autoSelectBestStrategy &&
            isSignedInUser &&
            hasLoadedCloudConfig &&
            (effectiveConfig.strategyMode != cfg.strategyMode || effectiveConfig.tradeDirection != cfg.tradeDirection)
        ) {
            val now = System.currentTimeMillis()
            if (now - lastAutoAdaptSyncMs >= 15_000L) {
                lastAutoAdaptSyncMs = now
                runtimeScope.launch {
                    configSyncMutex.withLock {
                        if (Firebase.auth.currentUser?.uid == userId) {
                            repo.saveBotConfig(effectiveConfig)
                                .onFailure { Log.w(TAG, "Auto-adapt cloud sync failed", it) }
                        }
                    }
                }
            }
        }

        // Mark open active positions, update trailing stops, and close any that hit SL/TP
        if (_activePositions.value.isNotEmpty()) {
            var closedTrades = emptyList<TradeLog>()
            _activePositions.update { current ->
                if (current.isEmpty()) {
                    closedTrades = emptyList()
                    current
                } else {
                    val (remaining, closed) = XauusdScalpingEngine.markAndEvaluatePositions(
                        positions = current,
                        quote = updatedQuote,
                        config = effectiveConfig,
                        userId = userId
                    )
                    closedTrades = closed
                    remaining
                }
            }
            if (closedTrades.isNotEmpty() && isSignedInUser) {
                closedTrades.forEach { closed ->
                    runtimeScope.launch {
                        persistAndDispatchTrade(
                            appContext = appContext,
                            userId = userId,
                            repo = repo,
                            networkClient = networkClient,
                            trade = closed,
                            cfg = effectiveConfig
                        )
                    }
                }
            }
        }

        if (!cfg.botRunning) {
            riskGuardPauseInFlight = false
            return
        }

        // Autonomous 24/7 cloud scalping pulse when authenticated & bot is active (every 3rd tick or Worker pulse)
        if (isSignedInUser && hasLoadedCloudConfig && (forceEvaluation || tick % 3 == 0)) {
            val logs = _latestLogs.value
            val dailyDd = computeDailyDrawdownPct(logs, activeTimeZone(cfg))
            if (dailyDd >= effectiveConfig.maxDailyDrawdownPercent) {
                if (!riskGuardPauseInFlight) {
                    riskGuardPauseInFlight = true
                    runtimeScope.launch {
                        pauseBotDueToRiskGuard(appContext, userId, repo, networkClient, effectiveConfig, dailyDd)
                    }
                }
            } else {
                riskGuardPauseInFlight = false
                if (updatedQuote.spreadPips > effectiveConfig.maxSpreadPips) {
                    maybeDispatchSpreadRiskAlert(networkClient, effectiveConfig, updatedQuote.spreadPips, dailyDd)
                } else if (_activePositions.value.size < 3) {
                    val balance = currentBalanceUsd(logs)
                    val newPos = withContext(Dispatchers.Default) {
                        XauusdScalpingEngine.tryOpenActivePosition(
                            candles = updatedCandles,
                            quote = updatedQuote,
                            config = effectiveConfig,
                            currentDailyDrawdownPercent = dailyDd,
                            forced = false,
                            accountBalanceUsd = balance
                        )
                    }
                    if (newPos != null) {
                        var added = false
                        _activePositions.update { current ->
                            if (current.size < 3) {
                                added = true
                                listOf(newPos) + current
                            } else {
                                added = false
                                current
                            }
                        }
                        if (added) {
                            dispatchTradeOpenedAlerts(appContext, networkClient, newPos, effectiveConfig)
                        }
                    }
                }
            }
        }
    }

    fun tryInsertOpenedPosition(pos: ActiveTradePosition): Boolean {
        var added = false
        _activePositions.update { current ->
            if (current.size < 3) {
                added = true
                listOf(pos) + current
            } else {
                added = false
                current
            }
        }
        return added
    }

    fun removeActivePosition(positionId: String): ActiveTradePosition? {
        var removed: ActiveTradePosition? = null
        _activePositions.update { list ->
            removed = list.firstOrNull { it.id == positionId }
            list.filterNot { it.id == positionId }
        }
        return removed
    }

    fun activeTimeZone(cfg: BotConfig? = _latestConfig.value): TimeZone {
        val prefs = _latestPrefs.value
        val region = cfg?.cloudServerRegion ?: "SG-LOW-LATENCY"
        return LocationTimeHelper.resolveLocationTimeInfo(
            mode = prefs.locationTimeMode,
            customZoneId = prefs.customTimeZoneId,
            detectedZoneId = prefs.detectedLocationZoneId,
            detectedLocationName = prefs.detectedLocationName,
            cloudServerRegion = region,
            systemTimeZone = TimeZone.getDefault(),
            language = prefs.language
        ).toTimeZone()
    }

    fun currentBalanceUsd(logs: List<TradeLog>): Double {
        val total = logs.sumOf { if (it.profitUsd.isFinite()) it.profitUsd else 0.0 }
        return (10000.0 + total).coerceAtLeast(100.0)
    }

    fun computeTodayLogs(logs: List<TradeLog>, timeZone: TimeZone = activeTimeZone()): List<TradeLog> {
        val startSec = Calendar.getInstance(timeZone).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis / 1000L
        return logs.filter { log ->
            val ts = log.createdAt
            ts == null || ts.seconds >= startSec
        }
    }

    fun computeStartOfDayBalanceUsd(logs: List<TradeLog>, timeZone: TimeZone = activeTimeZone()): Double {
        val totalNet = logs.sumOf { if (it.profitUsd.isFinite()) it.profitUsd else 0.0 }
        val todayNet = computeTodayLogs(logs, timeZone).sumOf { if (it.profitUsd.isFinite()) it.profitUsd else 0.0 }
        return (10000.0 + totalNet - todayNet).coerceAtLeast(100.0)
    }

    fun computeDailyDrawdownPct(logs: List<TradeLog>, timeZone: TimeZone = activeTimeZone()): Double {
        val todayLogs = computeTodayLogs(logs, timeZone)
        val todayLosses = todayLogs
            .filter { !it.win }
            .sumOf { if (it.profitUsd.isFinite()) abs(it.profitUsd) else 0.0 }
        val startBalance = computeStartOfDayBalanceUsd(logs, timeZone)
        return ((todayLosses / startBalance) * 100.0).coerceIn(0.0, 100.0)
    }

    suspend fun persistAndDispatchTrade(
        appContext: Context,
        userId: String,
        repo: TradingRepository,
        networkClient: TelegramAndMt5Client,
        trade: TradeLog,
        cfg: BotConfig
    ) {
        tradePersistMutex.withLock {
            var finalTrade = trade
            val prefs = _latestPrefs.value
            if (cfg.mt5BridgeUrl.isNotBlank()) {
                val mt5Res = networkClient.dispatchMt5Order(
                    bridgeUrl = cfg.mt5BridgeUrl,
                    apiSecret = prefs.mt5ApiSecret,
                    accountLogin = cfg.mt5AccountLogin,
                    side = trade.side,
                    lotSize = trade.lotSize,
                    stopLoss = trade.stopLoss,
                    takeProfit = trade.takeProfit
                )
                mt5Res.onSuccess { (fill, latency) ->
                    if (fill.isFinite() && fill > 0.0) {
                        val cleanFill = fill.coerceIn(1.0, 999999.0)
                        val delta = cleanFill - trade.entryPrice
                        val round2 = { v: Double -> kotlin.math.round(v * 100.0) / 100.0 }
                        finalTrade = finalTrade.copy(
                            entryPrice = round2(cleanFill),
                            exitPrice = round2((trade.exitPrice + delta).coerceIn(1.0, 999999.0)),
                            stopLoss = if (trade.stopLoss > 0.0) round2((trade.stopLoss + delta).coerceIn(0.0, 999999.0)) else 0.0,
                            takeProfit = if (trade.takeProfit > 0.0) round2((trade.takeProfit + delta).coerceIn(0.0, 999999.0)) else 0.0,
                            executionLatencyMs = latency,
                            executionSource = "MT5_BRIDGE"
                        )
                    } else {
                        finalTrade = finalTrade.copy(
                            executionLatencyMs = latency,
                            executionSource = "MT5_BRIDGE"
                        )
                    }
                }.onFailure { err ->
                    Log.w(TAG, "MT5 bridge order dispatch failed; recorded via QUANT_ENGINE", err)
                    _runtimeErrorMessage.value = "MT5 Bridge error (${err.localizedMessage ?: "unreachable"}); logged via Quant Engine."
                }
            }

            if (Firebase.auth.currentUser?.uid != userId) return

            val addRes = repo.addTradeLog(finalTrade)
            addRes.onSuccess { docId ->
                val formattedPnl = formatSignedUsd(finalTrade.profitUsd)
                if (cfg.telegramAlertsEnabled && prefs.telegramBotToken.isNotBlank() && prefs.telegramChatId.isNotBlank()) {
                    val tgRes = networkClient.telegram.sendTradeClosedAlert(
                        botToken = prefs.telegramBotToken,
                        chatId = prefs.telegramChatId,
                        trade = finalTrade,
                        timeZone = activeTimeZone(cfg)
                    )
                    if (tgRes.isSuccess) {
                        repo.markTradeTelegramNotified(docId)
                    } else {
                        Log.w(TAG, "Telegram close alert failed", tgRes.exceptionOrNull())
                    }
                }

                if (cfg.pushAlertsEnabled) {
                    TradeNotificationHelper.sendNotification(
                        context = appContext,
                        channelId = TradeNotificationHelper.CHANNEL_TRADES,
                        notificationId = nextNotificationId.incrementAndGet(),
                        title = "XAUUSD ${finalTrade.side} • $formattedPnl",
                        body = "Entry ${String.format(Locale.US, "%.2f", finalTrade.entryPrice)} → Exit ${String.format(Locale.US, "%.2f", finalTrade.exitPrice)} (${String.format(Locale.US, "%+.1f", finalTrade.pips)} pips)"
                    )
                }
            }.onFailure { err ->
                _runtimeErrorMessage.value = err.localizedMessage ?: "Failed to log trade"
            }
        }
    }

    fun dispatchTradeOpenedAlerts(
        appContext: Context,
        networkClient: TelegramAndMt5Client,
        pos: ActiveTradePosition,
        cfg: BotConfig
    ) {
        val prefs = _latestPrefs.value
        if (cfg.telegramAlertsEnabled && prefs.telegramBotToken.isNotBlank() && prefs.telegramChatId.isNotBlank()) {
            val activeTz = activeTimeZone(cfg)
            runtimeScope.launch {
                networkClient.telegram.sendTradeOpenedAlert(
                    botToken = prefs.telegramBotToken,
                    chatId = prefs.telegramChatId,
                    position = pos,
                    region = cfg.cloudServerRegion,
                    timeZone = activeTz
                ).onFailure { Log.w(TAG, "Telegram open alert failed", it) }
            }
        }
        if (cfg.pushAlertsEnabled) {
            TradeNotificationHelper.sendNotification(
                context = appContext,
                channelId = TradeNotificationHelper.CHANNEL_TRADES,
                notificationId = nextNotificationId.incrementAndGet(),
                title = "Order Opened • XAUUSD ${pos.side}",
                body = "Entry ${String.format(Locale.US, "%.2f", pos.entryPrice)} • ${String.format(Locale.US, "%.2f", pos.lotSize)}L • SL ${String.format(Locale.US, "%.2f", pos.stopLoss)}"
            )
        }
    }

    private suspend fun pauseBotDueToRiskGuard(
        appContext: Context,
        userId: String,
        repo: TradingRepository,
        networkClient: TelegramAndMt5Client,
        cfg: BotConfig,
        dailyDd: Double
    ) {
        val saveRes = configSyncMutex.withLock {
            if (Firebase.auth.currentUser?.uid != userId) return
            repo.saveBotConfig(cfg.copy(botRunning = false))
        }
        if (saveRes.isFailure) {
            riskGuardPauseInFlight = false
            return
        }
        ScalpingBotForegroundService.syncServiceState(appContext, shouldRun = false)
        val detailText = "24/7 Bot auto-paused (kill-switch) at ${String.format(Locale.US, "%.2f", dailyDd)}% daily drawdown."
        if (cfg.pushAlertsEnabled) {
            TradeNotificationHelper.sendNotification(
                context = appContext,
                channelId = TradeNotificationHelper.CHANNEL_RISK,
                notificationId = 99001,
                title = "AurumScalp Risk Guard Triggered",
                body = detailText
            )
        }
        val prefs = _latestPrefs.value
        if (cfg.telegramAlertsEnabled && prefs.telegramBotToken.isNotBlank() && prefs.telegramChatId.isNotBlank()) {
            runtimeScope.launch {
                networkClient.telegram.sendRiskAlert(
                    botToken = prefs.telegramBotToken,
                    chatId = prefs.telegramChatId,
                    alertTitle = "DAILY LOSS KILL-SWITCH TRIGGERED",
                    detail = detailText,
                    dailyDrawdownPct = dailyDd,
                    maxDrawdownPct = cfg.maxDailyDrawdownPercent
                ).onFailure { Log.w(TAG, "Telegram risk alert failed", it) }
            }
        }
        _runtimeErrorMessage.value = "Risk Guard paused bot at ${String.format(Locale.US, "%.2f", dailyDd)}% daily drawdown."
    }

    private fun maybeDispatchSpreadRiskAlert(
        networkClient: TelegramAndMt5Client,
        cfg: BotConfig,
        spreadPips: Double,
        dailyDd: Double
    ) {
        val now = System.currentTimeMillis()
        if (now - lastSpreadAlertMs < 300_000L) return
        val prefs = _latestPrefs.value
        if (!cfg.telegramAlertsEnabled || prefs.telegramBotToken.isBlank() || prefs.telegramChatId.isBlank()) return
        lastSpreadAlertMs = now
        runtimeScope.launch {
            networkClient.telegram.sendRiskAlert(
                botToken = prefs.telegramBotToken,
                chatId = prefs.telegramChatId,
                alertTitle = "SPREAD GUARD ACTIVE",
                detail = "Entry skipped: XAUUSD spread ${String.format(Locale.US, "%.1f", spreadPips)} pips exceeds max ${String.format(Locale.US, "%.1f", cfg.maxSpreadPips)} pips.",
                dailyDrawdownPct = dailyDd,
                maxDrawdownPct = cfg.maxDailyDrawdownPercent
            ).onFailure { Log.w(TAG, "Telegram spread alert failed", it) }
        }
    }

    fun maybeDispatchRiskBlockTelegramAlert(
        networkClient: TelegramAndMt5Client,
        cfg: BotConfig,
        title: String,
        detail: String,
        dailyDd: Double
    ) {
        val now = System.currentTimeMillis()
        if (now - lastRiskBlockAlertMs < 60_000L) return
        val prefs = _latestPrefs.value
        if (!cfg.telegramAlertsEnabled || prefs.telegramBotToken.isBlank() || prefs.telegramChatId.isBlank()) return
        lastRiskBlockAlertMs = now
        runtimeScope.launch {
            networkClient.telegram.sendRiskAlert(
                botToken = prefs.telegramBotToken,
                chatId = prefs.telegramChatId,
                alertTitle = title,
                detail = detail,
                dailyDrawdownPct = dailyDd,
                maxDrawdownPct = cfg.maxDailyDrawdownPercent
            ).onFailure { Log.w(TAG, "Telegram risk block alert failed", it) }
        }
    }
}
