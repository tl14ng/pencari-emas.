package com.example.ui.viewmodel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.notifications.TradeNotificationHelper
import com.example.core.time.LocationTimeHelper
import com.example.core.time.LocationTimeInfo
import com.example.data.ai.StrategyDiscoveryRepository
import com.example.data.model.ActiveTradePosition
import com.example.data.model.AiStrategy
import com.example.data.model.AppLanguage
import com.example.data.model.BacktestReport
import com.example.data.model.BacktestRun
import com.example.data.model.BotConfig
import com.example.data.model.Candle
import com.example.data.model.MarketQuote
import com.example.data.model.StrategyRecommendation
import com.example.data.model.ThemeMode
import com.example.data.model.TradeLog
import com.example.data.model.formatSignedUsd
import com.example.data.network.TelegramAndMt5Client
import com.example.data.network.TelegramConnectionState
import com.example.data.network.TelegramPayloadFormatter
import com.example.data.quant.XauusdScalpingEngine
import com.example.data.repository.TradingRepository
import com.example.data.repository.UserPreferencesRepository
import com.example.data.repository.UserPrefs
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import java.util.Calendar
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

class TradingViewModel(
    private val appContext: Context,
    private val repository: TradingRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val aiRepo: StrategyDiscoveryRepository,
    private val networkClient: TelegramAndMt5Client,
    private val currentUserId: String
) : ViewModel() {

    val botConfigState: StateFlow<UiState<BotConfig>> = repository.observeBotConfig(currentUserId)
        .map<BotConfig, UiState<BotConfig>> { UiState.Success(it) }
        .catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val root = fsError ?: error
            Log.w(TAG, "Error observing bot config", root)
            emit(UiState.Error(root.message ?: "Failed to sync bot config"))
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    val tradeLogsState: StateFlow<UiState<List<TradeLog>>> = repository.observeTradeLogs(currentUserId)
        .map<List<TradeLog>, UiState<List<TradeLog>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val root = fsError ?: error
            Log.w(TAG, "Error observing trade logs", root)
            emit(UiState.Error(root.message ?: "Failed to load trade logs"))
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    val backtestsState: StateFlow<UiState<List<BacktestRun>>> = repository.observeBacktests(currentUserId)
        .map<List<BacktestRun>, UiState<List<BacktestRun>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val root = fsError ?: error
            Log.w(TAG, "Error observing backtests", root)
            emit(UiState.Error(root.message ?: "Failed to load backtests"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val aiStrategiesState: StateFlow<UiState<List<AiStrategy>>> = repository.observeAiStrategies(currentUserId)
        .map<List<AiStrategy>, UiState<List<AiStrategy>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val root = fsError ?: error
            Log.w(TAG, "Error observing AI strategies", root)
            emit(UiState.Error(root.message ?: "Failed to load AI strategies"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val userPrefs: StateFlow<UserPrefs> = prefsRepo.prefsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPrefs())

    private data class MarketFeedSnapshot(
        val candles: List<Candle>,
        val quote: MarketQuote
    )

    private val initialCandles = XauusdScalpingEngine.generateInitialCandles()
    private val initialQuote = MarketQuote()

    private val _marketFeed = MutableStateFlow(MarketFeedSnapshot(initialCandles, initialQuote))

    val candles: StateFlow<List<Candle>> = _marketFeed
        .map { it.candles }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialCandles)

    val quote: StateFlow<MarketQuote> = _marketFeed
        .map { it.quote }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialQuote)

    private val _aiDiscoveryLoading = MutableStateFlow(false)
    val aiDiscoveryLoading: StateFlow<Boolean> = _aiDiscoveryLoading.asStateFlow()

    private val _backtestReport = MutableStateFlow<BacktestReport?>(null)
    val backtestReport: StateFlow<BacktestReport?> = _backtestReport.asStateFlow()

    private val _isRunningBacktest = MutableStateFlow(false)
    val isRunningBacktest: StateFlow<Boolean> = _isRunningBacktest.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _measuredMt5LatencyMs = MutableStateFlow<Long?>(null)
    val measuredMt5LatencyMs: StateFlow<Long?> = _measuredMt5LatencyMs.asStateFlow()

    private val _activePositions = MutableStateFlow<List<ActiveTradePosition>>(emptyList())
    val activePositions: StateFlow<List<ActiveTradePosition>> = _activePositions.asStateFlow()

    private val _telegramConnectionState = MutableStateFlow<TelegramConnectionState>(TelegramConnectionState.Idle)
    val telegramConnectionState: StateFlow<TelegramConnectionState> = _telegramConnectionState.asStateFlow()

    val recommendedStrategy: StateFlow<StrategyRecommendation> = combine(
        _marketFeed,
        botConfigState
    ) { feed, cfgState ->
        val cfg = (cfgState as? UiState.Success)?.data ?: BotConfig(userId = currentUserId)
        XauusdScalpingEngine.recommendBestStrategyForMarket(
            candles = feed.candles,
            quote = feed.quote,
            currentConfig = cfg
        )
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            XauusdScalpingEngine.recommendBestStrategyForMarket(initialCandles, initialQuote, BotConfig())
        )

    private val _systemTimeZoneId = MutableStateFlow(TimeZone.getDefault().id)

    val locationTimeInfo: StateFlow<LocationTimeInfo> = combine(
        userPrefs,
        botConfigState,
        _systemTimeZoneId
    ) { prefs, cfgState, sysZoneId ->
        val cfg = (cfgState as? UiState.Success)?.data ?: BotConfig(userId = currentUserId)
        LocationTimeHelper.resolveLocationTimeInfo(
            mode = prefs.locationTimeMode,
            customZoneId = prefs.customTimeZoneId,
            detectedZoneId = prefs.detectedLocationZoneId,
            detectedLocationName = prefs.detectedLocationName,
            cloudServerRegion = cfg.cloudServerRegion,
            systemTimeZone = TimeZone.getTimeZone(sysZoneId),
            language = prefs.language
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        LocationTimeHelper.resolveLocationTimeInfo(
            mode = LocationTimeHelper.MODE_AUTO_LOCATION,
            customZoneId = "",
            detectedZoneId = "",
            detectedLocationName = "",
            cloudServerRegion = "SG-LOW-LATENCY"
        )
    )

    private val timeZoneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            _systemTimeZoneId.value = TimeZone.getDefault().id
        }
    }
    private var receiverRegistered = false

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
    private var isTogglingBot = false

    init {
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_LOCALE_CHANGED)
            }
            ContextCompat.registerReceiver(
                appContext,
                timeZoneReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }.onFailure { Log.w(TAG, "Unable to register timezone receiver", it) }

        if (LocationTimeHelper.hasLocationPermission(appContext)) {
            viewModelScope.launch(Dispatchers.IO) {
                LocationTimeHelper.resolveFromDeviceLocation(appContext)?.let { (zoneId, placeName) ->
                    prefsRepo.updateDetectedLocationOnly(zoneId, placeName)
                }
            }
        }

        startMarketFeedLoop()
        // Run an initial deterministic backtest so Backtest Lab opens with rich visual data
        runBacktest(periodDays = 90, spreadPips = 1.8, saveToCloud = false)
    }

    override fun onCleared() {
        super.onCleared()
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(timeZoneReceiver) }
            receiverRegistered = false
        }
        networkClient.shutdown()
    }

    private fun startMarketFeedLoop() {
        viewModelScope.launch {
            var tick = 0
            while (isActive) {
                delay(2600L)
                tick++
                val cfg = currentConfigOrDefault()
                val currentCandles = _marketFeed.value.candles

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
                if (cfg.autoSelectBestStrategy &&
                    Firebase.auth.currentUser?.uid == currentUserId &&
                    botConfigState.value is UiState.Success &&
                    (effectiveConfig.strategyMode != cfg.strategyMode || effectiveConfig.tradeDirection != cfg.tradeDirection)
                ) {
                    val now = System.currentTimeMillis()
                    if (now - lastAutoAdaptSyncMs >= 15_000L) {
                        lastAutoAdaptSyncMs = now
                        viewModelScope.launch {
                            repository.saveBotConfig(effectiveConfig)
                                .onFailure { Log.w(TAG, "Auto-adapt cloud sync failed", it) }
                        }
                    }
                }

                // Mark open active positions off main thread, update trailing stop, and close any that hit SL/TP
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
                                userId = currentUserId
                            )
                            closedTrades = closed
                            remaining
                        }
                    }
                    if (closedTrades.isNotEmpty() && Firebase.auth.currentUser?.uid == currentUserId) {
                        closedTrades.forEach { closed ->
                            viewModelScope.launch { persistAndDispatchTrade(closed, effectiveConfig) }
                        }
                    }
                }

                if (!cfg.botRunning) {
                    riskGuardPauseInFlight = false
                }

                // Autonomous 24/7 cloud scalping pulse when authenticated & bot is active (every 3rd tick)
                if (Firebase.auth.currentUser?.uid == currentUserId &&
                    botConfigState.value is UiState.Success &&
                    tradeLogsState.value is UiState.Success &&
                    cfg.botRunning &&
                    tick % 3 == 0
                ) {
                    val logs = (tradeLogsState.value as? UiState.Success)?.data.orEmpty()
                    val dailyDd = computeDailyDrawdownPct(logs)
                    if (dailyDd >= effectiveConfig.maxDailyDrawdownPercent) {
                        if (!riskGuardPauseInFlight) {
                            riskGuardPauseInFlight = true
                            viewModelScope.launch { pauseBotDueToRiskGuard(effectiveConfig, dailyDd) }
                        }
                    } else {
                        riskGuardPauseInFlight = false
                        if (updatedQuote.spreadPips > effectiveConfig.maxSpreadPips) {
                            maybeDispatchSpreadRiskAlert(effectiveConfig, updatedQuote.spreadPips, dailyDd)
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
                                    dispatchTradeOpenedAlerts(newPos, effectiveConfig)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private fun currentConfigOrDefault(): BotConfig {
        return (botConfigState.value as? UiState.Success)?.data ?: BotConfig(userId = currentUserId)
    }

    private fun startOfDaySeconds(): Long = Calendar.getInstance(locationTimeInfo.value.toTimeZone()).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis / 1000L

    fun currentBalanceUsd(logs: List<TradeLog>): Double {
        val total = logs.sumOf { if (it.profitUsd.isFinite()) it.profitUsd else 0.0 }
        return (10000.0 + total).coerceAtLeast(100.0)
    }

    fun computeTodayLogs(logs: List<TradeLog>): List<TradeLog> {
        val startSec = startOfDaySeconds()
        return logs.filter { log ->
            val ts = log.createdAt
            ts == null || ts.seconds >= startSec
        }
    }

    fun computeStartOfDayBalanceUsd(logs: List<TradeLog>): Double {
        val totalNet = logs.sumOf { if (it.profitUsd.isFinite()) it.profitUsd else 0.0 }
        val todayNet = computeTodayLogs(logs).sumOf { if (it.profitUsd.isFinite()) it.profitUsd else 0.0 }
        return (10000.0 + totalNet - todayNet).coerceAtLeast(100.0)
    }

    fun computeDailyDrawdownPct(logs: List<TradeLog>): Double {
        val todayLogs = computeTodayLogs(logs)
        val todayLosses = todayLogs
            .filter { !it.win }
            .sumOf { if (it.profitUsd.isFinite()) abs(it.profitUsd) else 0.0 }
        val startBalance = computeStartOfDayBalanceUsd(logs)
        return ((todayLosses / startBalance) * 100.0).coerceIn(0.0, 100.0)
    }

    fun computeCurrentDailyDrawdownPct(): Double {
        val logs = (tradeLogsState.value as? UiState.Success)?.data.orEmpty()
        return computeDailyDrawdownPct(logs)
    }

    fun toggleBotRunning() {
        if (isTogglingBot) return
        val loaded = (botConfigState.value as? UiState.Success)?.data
        if (loaded == null) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Menunggu sinkronisasi konfigurasi cloud..."
            } else {
                "Waiting for cloud configuration sync..."
            }
            return
        }
        val nextRunning = !loaded.botRunning
        val logs = (tradeLogsState.value as? UiState.Success)?.data.orEmpty()
        val dailyDd = computeDailyDrawdownPct(logs)
        if (nextRunning && dailyDd >= loaded.maxDailyDrawdownPercent) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Risk Guard memblokir bot: batas drawdown harian tercapai."
            } else {
                "Risk Guard blocked bot start: daily drawdown limit reached."
            }
            maybeDispatchRiskBlockTelegramAlert(
                cfg = loaded,
                title = "BOT START BLOCKED",
                detail = "Daily loss limit reached before starting 24/7 bot.",
                dailyDd = dailyDd
            )
            return
        }
        isTogglingBot = true
        val updated = loaded.copy(botRunning = nextRunning)
        viewModelScope.launch {
            try {
                val saveRes = repository.saveBotConfig(updated)
                saveRes.onSuccess {
                    _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                        if (nextRunning) "Bot 24/7 aktif & tersinkron ke cloud." else "Bot dijeda & tersinkron ke cloud."
                    } else {
                        if (nextRunning) "24/7 bot started & synced to cloud." else "Bot paused & synced to cloud."
                    }
                    if (nextRunning && _activePositions.value.isEmpty()) {
                        val feed = _marketFeed.value
                        val effectiveConfig = if (updated.autoSelectBestStrategy) {
                            withContext(Dispatchers.Default) {
                                XauusdScalpingEngine.recommendBestStrategyForMarket(
                                    candles = feed.candles,
                                    quote = feed.quote,
                                    currentConfig = updated
                                ).applyTo(updated)
                            }
                        } else {
                            updated
                        }
                        val pos = withContext(Dispatchers.Default) {
                            XauusdScalpingEngine.tryOpenActivePosition(
                                candles = feed.candles,
                                quote = feed.quote,
                                config = effectiveConfig,
                                currentDailyDrawdownPercent = dailyDd,
                                forced = true,
                                accountBalanceUsd = currentBalanceUsd(logs)
                            )
                        }
                        if (pos != null) {
                            var added = false
                            _activePositions.update { current ->
                                if (current.isEmpty()) {
                                    added = true
                                    listOf(pos)
                                } else {
                                    added = false
                                    current
                                }
                            }
                            if (added) {
                                dispatchTradeOpenedAlerts(pos, effectiveConfig)
                            }
                        }
                    }
                }.onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Sync error"
                }
            } finally {
                isTogglingBot = false
            }
        }
    }

    fun closeActivePosition(positionId: String) {
        var target: ActiveTradePosition? = null
        _activePositions.update { list ->
            target = list.firstOrNull { it.id == positionId }
            list.filterNot { it.id == positionId }
        }
        val removed = target ?: return
        viewModelScope.launch {
            val cfg = currentConfigOrDefault()
            val closed = XauusdScalpingEngine.closePositionToTradeLog(
                pos = removed,
                quote = _marketFeed.value.quote,
                config = cfg,
                userId = currentUserId
            )
            persistAndDispatchTrade(closed, cfg)
        }
    }

    fun saveBotConfig(config: BotConfig) {
        viewModelScope.launch {
            val result = repository.saveBotConfig(config)
            result.onSuccess {
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Konfigurasi bot tersinkron ke cloud."
                } else {
                    "Bot configuration synced to cloud."
                }
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Sync error"
            }
        }
    }

    fun executeManualScalp() {
        val loaded = (botConfigState.value as? UiState.Success)?.data
        if (loaded == null) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Menunggu sinkronisasi konfigurasi cloud..."
            } else {
                "Waiting for cloud configuration sync..."
            }
            return
        }
        viewModelScope.launch {
            val logs = (tradeLogsState.value as? UiState.Success)?.data.orEmpty()
            val dailyDd = computeDailyDrawdownPct(logs)
            val feed = _marketFeed.value
            val effectiveConfig = if (loaded.autoSelectBestStrategy) {
                withContext(Dispatchers.Default) {
                    XauusdScalpingEngine.recommendBestStrategyForMarket(
                        candles = feed.candles,
                        quote = feed.quote,
                        currentConfig = loaded
                    ).applyTo(loaded)
                }
            } else {
                loaded
            }
            if (dailyDd >= effectiveConfig.maxDailyDrawdownPercent) {
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Risk Guard memblokir order: batas drawdown harian tercapai."
                } else {
                    "Risk Guard blocked order: Daily drawdown limit reached."
                }
                maybeDispatchRiskBlockTelegramAlert(
                    cfg = effectiveConfig,
                    title = "MANUAL ORDER BLOCKED",
                    detail = "Manual scalp rejected because daily loss limit was reached.",
                    dailyDd = dailyDd
                )
                return@launch
            }
            val trade = XauusdScalpingEngine.evaluateSignalAndExecute(
                candles = feed.candles,
                quote = feed.quote,
                config = effectiveConfig,
                userId = currentUserId,
                currentDailyDrawdownPercent = dailyDd,
                forced = true,
                accountBalanceUsd = currentBalanceUsd(logs)
            ) ?: return@launch
            persistAndDispatchTrade(trade, effectiveConfig)
        }
    }

    private suspend fun persistAndDispatchTrade(trade: TradeLog, cfg: BotConfig) {
        var finalTrade = trade
        if (cfg.mt5BridgeUrl.isNotBlank()) {
            val mt5Res = networkClient.dispatchMt5Order(
                bridgeUrl = cfg.mt5BridgeUrl,
                apiSecret = userPrefs.value.mt5ApiSecret,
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
                _statusMessage.value = "MT5 Bridge error (${err.localizedMessage ?: "unreachable"}); logged via Quant Engine."
            }
        }

        if (Firebase.auth.currentUser?.uid != currentUserId) return

        val addRes = repository.addTradeLog(finalTrade)
        addRes.onSuccess { docId ->
            val formattedPnl = formatSignedUsd(finalTrade.profitUsd)
            val prefs = userPrefs.value
            if (cfg.telegramAlertsEnabled && prefs.telegramBotToken.isNotBlank() && prefs.telegramChatId.isNotBlank()) {
                val tgRes = networkClient.telegram.sendTradeClosedAlert(
                    botToken = prefs.telegramBotToken,
                    chatId = prefs.telegramChatId,
                    trade = finalTrade,
                    timeZone = locationTimeInfo.value.toTimeZone()
                )
                if (tgRes.isSuccess) {
                    repository.markTradeTelegramNotified(docId)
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
            _statusMessage.value = err.localizedMessage ?: "Failed to log trade"
        }
    }

    private fun dispatchTradeOpenedAlerts(pos: ActiveTradePosition, cfg: BotConfig) {
        val prefs = userPrefs.value
        if (cfg.telegramAlertsEnabled && prefs.telegramBotToken.isNotBlank() && prefs.telegramChatId.isNotBlank()) {
            val activeTz = locationTimeInfo.value.toTimeZone()
            viewModelScope.launch {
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

    private suspend fun pauseBotDueToRiskGuard(cfg: BotConfig, dailyDd: Double) {
        val saveRes = try {
            repository.saveBotConfig(cfg.copy(botRunning = false))
        } catch (t: Throwable) {
            riskGuardPauseInFlight = false
            throw t
        }
        if (saveRes.isFailure) {
            riskGuardPauseInFlight = false
            return
        }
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
        val prefs = userPrefs.value
        if (cfg.telegramAlertsEnabled && prefs.telegramBotToken.isNotBlank() && prefs.telegramChatId.isNotBlank()) {
            viewModelScope.launch {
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
        _statusMessage.value = "Risk Guard paused bot at ${String.format(Locale.US, "%.2f", dailyDd)}% daily drawdown."
    }

    private fun maybeDispatchSpreadRiskAlert(cfg: BotConfig, spreadPips: Double, dailyDd: Double) {
        val now = System.currentTimeMillis()
        if (now - lastSpreadAlertMs < 300_000L) return
        val prefs = userPrefs.value
        if (!cfg.telegramAlertsEnabled || prefs.telegramBotToken.isBlank() || prefs.telegramChatId.isBlank()) return
        lastSpreadAlertMs = now
        viewModelScope.launch {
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

    private fun maybeDispatchRiskBlockTelegramAlert(
        cfg: BotConfig,
        title: String,
        detail: String,
        dailyDd: Double
    ) {
        val now = System.currentTimeMillis()
        if (now - lastRiskBlockAlertMs < 60_000L) return
        val prefs = userPrefs.value
        if (!cfg.telegramAlertsEnabled || prefs.telegramBotToken.isBlank() || prefs.telegramChatId.isBlank()) return
        lastRiskBlockAlertMs = now
        viewModelScope.launch {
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

    fun discoverAiStrategy() {
        if (_aiDiscoveryLoading.value) return
        viewModelScope.launch {
            _aiDiscoveryLoading.value = true
            try {
                val cfg = currentConfigOrDefault()
                val logs = (tradeLogsState.value as? UiState.Success)?.data.orEmpty()
                val winRate = if (logs.isEmpty()) 0.0 else (logs.count { it.win } * 100.0 / logs.size)
                val netPnl = logs.sumOf { if (it.profitUsd.isFinite()) it.profitUsd else 0.0 }

                val result = aiRepo.discoverAdaptiveStrategy(
                    quote = _marketFeed.value.quote,
                    currentConfig = cfg,
                    recentWinRate = winRate,
                    recentNetProfitUsd = netPnl,
                    language = userPrefs.value.language,
                    userId = currentUserId
                )

                result.onSuccess { strategy ->
                    val saveRes = repository.saveAiStrategy(strategy)
                    saveRes.onSuccess {
                        _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                            "Strategi AI baru ditemukan & disimpan."
                        } else {
                            "New AI strategy discovered & saved."
                        }
                    }.onFailure { err ->
                        _statusMessage.value = err.localizedMessage ?: "Failed to save AI strategy"
                    }
                }.onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "AI discovery failed"
                }
            } finally {
                _aiDiscoveryLoading.value = false
            }
        }
    }

    fun applyAiStrategy(strategy: AiStrategy) {
        val loaded = (botConfigState.value as? UiState.Success)?.data
        if (loaded == null) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Menunggu sinkronisasi konfigurasi cloud..."
            } else {
                "Waiting for cloud configuration sync..."
            }
            return
        }
        val cfg = loaded.copy(
            strategyName = strategy.title.take(80),
            strategyMode = strategy.recommendedMode,
            tradeDirection = strategy.recommendedDirection,
            autoSelectBestStrategy = false,
            emaFastPeriod = strategy.emaFast,
            emaSlowPeriod = strategy.emaSlow,
            rsiPeriod = strategy.rsiPeriod,
            stopLossAtrMult = strategy.stopLossAtrMult,
            takeProfitAtrMult = strategy.takeProfitAtrMult,
            maxSpreadPips = strategy.maxSpreadPips
        )
        saveBotConfig(cfg)
    }

    fun selectAndApplyBestStrategy() {
        val loaded = (botConfigState.value as? UiState.Success)?.data
        if (loaded == null) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Menunggu sinkronisasi konfigurasi cloud..."
            } else {
                "Waiting for cloud configuration sync..."
            }
            return
        }
        val feed = _marketFeed.value
        val best = XauusdScalpingEngine.recommendBestStrategyForMarket(
            candles = feed.candles,
            quote = feed.quote,
            currentConfig = loaded
        )
        val updated = best.applyTo(loaded)
        viewModelScope.launch {
            val result = repository.saveBotConfig(updated)
            result.onSuccess {
                val dirLabel = when (best.tradeDirection) {
                    "LONG_ONLY" -> "LONG"
                    "SHORT_ONLY" -> "SHORT"
                    else -> "LONG & SHORT"
                }
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Strategi terbaik diterapkan: ${best.strategyName} ($dirLabel)"
                } else {
                    "Applied best strategy: ${best.strategyName} ($dirLabel)"
                }
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Sync error"
            }
        }
    }

    fun setAutoSelectBestStrategy(enabled: Boolean) {
        val loaded = (botConfigState.value as? UiState.Success)?.data
        if (loaded == null) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Menunggu sinkronisasi konfigurasi cloud..."
            } else {
                "Waiting for cloud configuration sync..."
            }
            return
        }
        val feed = _marketFeed.value
        val updated = if (enabled) {
            lastAutoAdaptSyncMs = System.currentTimeMillis()
            XauusdScalpingEngine.recommendBestStrategyForMarket(
                candles = feed.candles,
                quote = feed.quote,
                currentConfig = loaded
            ).applyTo(loaded).copy(autoSelectBestStrategy = true)
        } else {
            loaded.copy(autoSelectBestStrategy = false)
        }
        saveBotConfig(updated)
    }

    fun runBacktest(periodDays: Int, spreadPips: Double, saveToCloud: Boolean = true) {
        if (_isRunningBacktest.value) return
        viewModelScope.launch {
            _isRunningBacktest.value = true
            try {
                val cfg = currentConfigOrDefault()
                val report = withContext(Dispatchers.Default) {
                    XauusdScalpingEngine.runBacktest(
                        config = cfg,
                        userId = currentUserId,
                        periodDays = periodDays,
                        spreadPips = spreadPips
                    )
                }
                _backtestReport.value = report
                if (saveToCloud) {
                    val saveRes = repository.saveBacktestRun(report.run)
                    saveRes.onSuccess {
                        _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                            "Backtest selesai & disimpan ke cloud."
                        } else {
                            "Backtest completed & synced to cloud."
                        }
                    }.onFailure { err ->
                        _statusMessage.value = err.localizedMessage ?: "Backtest cloud sync failed"
                    }
                }
            } finally {
                _isRunningBacktest.value = false
            }
        }
    }

    fun applyHighWinRateScalpPreset() {
        val loaded = (botConfigState.value as? UiState.Success)?.data
        if (loaded == null) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Menunggu sinkronisasi konfigurasi cloud..."
            } else {
                "Waiting for cloud configuration sync..."
            }
            return
        }
        val cfg = loaded.copy(
            strategyName = "Aurum Micro-Scalp 95",
            strategyMode = "VWAP_EMA_SCALP",
            tradeDirection = "BOTH",
            autoSelectBestStrategy = false,
            timeframe = "M1",
            emaFastPeriod = 8L,
            emaSlowPeriod = 21L,
            rsiPeriod = 7L,
            stopLossAtrMult = 1.8,
            takeProfitAtrMult = 0.55,
            maxSpreadPips = 2.8,
            trailingStopPips = 6.0
        )
        saveBotConfig(cfg)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { prefsRepo.setLanguage(language) }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setBiometricEnabled(enabled) }
    }

    fun setDailyReminder(enabled: Boolean, hour: Int) {
        viewModelScope.launch { prefsRepo.setDailyReminder(enabled, hour) }
    }

    fun setLocationTimePreference(mode: String, customZoneId: String = "") {
        _systemTimeZoneId.value = TimeZone.getDefault().id
        viewModelScope.launch {
            prefsRepo.setLocationTimeMode(mode, customZoneId)
            if (mode == LocationTimeHelper.MODE_AUTO_LOCATION) {
                if (LocationTimeHelper.hasLocationPermission(appContext)) {
                    val detected = withContext(Dispatchers.IO) {
                        LocationTimeHelper.resolveFromDeviceLocation(appContext)
                    }
                    if (detected != null) {
                        prefsRepo.setDetectedLocation(detected.first, detected.second)
                    }
                } else {
                    prefsRepo.clearDetectedLocation()
                }
            }
        }
    }

    fun syncTimeZoneFromDeviceLocation(permissionGranted: Boolean) {
        _systemTimeZoneId.value = TimeZone.getDefault().id
        viewModelScope.launch {
            if (!permissionGranted) {
                prefsRepo.clearDetectedLocation()
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Izin lokasi ditolak; jam mengikuti zona waktu sistem (${LocationTimeHelper.shortZoneLabel(TimeZone.getDefault())})."
                } else {
                    "Location permission denied; clock uses system timezone (${LocationTimeHelper.shortZoneLabel(TimeZone.getDefault())})."
                }
                return@launch
            }
            val detected = withContext(Dispatchers.IO) {
                LocationTimeHelper.resolveFromDeviceLocation(appContext)
            }
            if (detected != null) {
                val (zoneId, placeName) = detected
                prefsRepo.setDetectedLocation(zoneId, placeName)
                val shortTz = LocationTimeHelper.shortZoneLabel(TimeZone.getTimeZone(zoneId))
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Jam disesuaikan dengan lokasi: $placeName ($shortTz)"
                } else {
                    "Clock synced to location: $placeName ($shortTz)"
                }
            } else {
                prefsRepo.clearDetectedLocation()
                val sysTz = TimeZone.getDefault()
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Koordinat belum tersedia; jam mengikuti zona perangkat (${LocationTimeHelper.shortZoneLabel(sysTz)})."
                } else {
                    "Location fix unavailable; clock uses device timezone (${LocationTimeHelper.shortZoneLabel(sysTz)})."
                }
            }
        }
    }

    fun onTelegramCredentialsEdited() {
        if (_telegramConnectionState.value !is TelegramConnectionState.Verifying) {
            _telegramConnectionState.value = TelegramConnectionState.Idle
        }
    }

    fun saveEncryptedCredentials(
        bridgeUrl: String,
        accountLogin: String,
        mt5Secret: String,
        telegramToken: String,
        telegramChatId: String
    ) {
        val cleanUrl = bridgeUrl.trim()
        val cleanToken = telegramToken.trim()
        val cleanChatId = telegramChatId.trim()
        if (cleanUrl.isNotBlank() &&
            !cleanUrl.startsWith("https://", ignoreCase = true) &&
            !cleanUrl.startsWith("http://", ignoreCase = true)
        ) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "URL Bridge MT5 harus diawali http:// atau https://"
            } else {
                "MT5 Bridge URL must start with http:// or https://"
            }
            return
        }
        if ((cleanToken.isNotBlank() && !TelegramPayloadFormatter.isValidBotTokenFormat(cleanToken)) ||
            (cleanChatId.isNotBlank() && !TelegramPayloadFormatter.isValidChatIdFormat(cleanChatId))
        ) {
            val msg = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Format Bot Token atau Chat ID Telegram tidak valid."
            } else {
                "Invalid Telegram Bot Token or Chat ID format."
            }
            _telegramConnectionState.value = TelegramConnectionState.Error(msg)
            _statusMessage.value = msg
            return
        }
        viewModelScope.launch {
            val prevToken = userPrefs.value.telegramBotToken
            val prevChatId = userPrefs.value.telegramChatId
            val blob = prefsRepo.saveEncryptedCredentials(cleanToken, cleanChatId, mt5Secret.trim())
            if (cleanToken != prevToken || cleanChatId != prevChatId) {
                onTelegramCredentialsEdited()
            }
            val baseConfig = (botConfigState.value as? UiState.Success)?.data
            if (baseConfig != null) {
                val saveRes = repository.saveBotConfig(
                    baseConfig.copy(
                        mt5BridgeUrl = cleanUrl,
                        mt5AccountLogin = accountLogin.trim(),
                        encryptedSecretsBlob = blob
                    )
                )
                saveRes.onSuccess {
                    _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                        "Kredensial dienkripsi AES-256-GCM & disimpan aman."
                    } else {
                        "Credentials AES-256-GCM encrypted & saved securely."
                    }
                }.onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Cloud sync error"
                }
            } else {
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Kredensial lokal dienkripsi AES-256-GCM; menunggu sinkronisasi cloud."
                } else {
                    "Local credentials AES-256-GCM encrypted; awaiting cloud sync."
                }
            }
        }
    }

    fun saveTelegramSettings(
        telegramToken: String,
        telegramChatId: String,
        alertsEnabled: Boolean
    ) {
        val cleanToken = telegramToken.trim()
        val cleanChatId = telegramChatId.trim()
        if ((cleanToken.isNotBlank() && !TelegramPayloadFormatter.isValidBotTokenFormat(cleanToken)) ||
            (cleanChatId.isNotBlank() && !TelegramPayloadFormatter.isValidChatIdFormat(cleanChatId))
        ) {
            val msg = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Format Bot Token atau Chat ID Telegram tidak valid."
            } else {
                "Invalid Telegram Bot Token or Chat ID format."
            }
            _telegramConnectionState.value = TelegramConnectionState.Error(msg)
            _statusMessage.value = msg
            return
        }
        viewModelScope.launch {
            val prevToken = userPrefs.value.telegramBotToken
            val prevChatId = userPrefs.value.telegramChatId
            val blob = prefsRepo.saveTelegramCredentials(
                telegramToken = cleanToken,
                telegramChatId = cleanChatId
            )
            if (cleanToken != prevToken || cleanChatId != prevChatId || cleanToken.isBlank() || cleanChatId.isBlank()) {
                onTelegramCredentialsEdited()
            }
            val baseConfig = (botConfigState.value as? UiState.Success)?.data
            if (baseConfig != null) {
                val saveRes = repository.saveBotConfig(
                    baseConfig.copy(
                        telegramAlertsEnabled = alertsEnabled,
                        encryptedSecretsBlob = blob
                    )
                )
                saveRes.onSuccess {
                    _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                        "Pengaturan Telegram dienkripsi & disimpan."
                    } else {
                        "Telegram settings encrypted & saved."
                    }
                }.onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Cloud sync error"
                }
            } else {
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Kredensial Telegram disimpan lokal; menunggu sinkronisasi cloud."
                } else {
                    "Telegram credentials saved locally; awaiting cloud sync."
                }
            }
        }
    }

    fun testTelegramAlert(token: String, chatId: String) {
        val cleanToken = token.trim()
        val cleanChatId = chatId.trim()
        if (!TelegramPayloadFormatter.isValidBotTokenFormat(cleanToken) ||
            !TelegramPayloadFormatter.isValidChatIdFormat(cleanChatId)
        ) {
            val msg = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Format Bot Token atau Chat ID Telegram tidak valid."
            } else {
                "Invalid Telegram Bot Token or Chat ID format."
            }
            _telegramConnectionState.value = TelegramConnectionState.Error(msg)
            _statusMessage.value = msg
            return
        }
        if (_telegramConnectionState.value is TelegramConnectionState.Verifying) return
        viewModelScope.launch {
            _telegramConnectionState.value = TelegramConnectionState.Verifying
            val res = networkClient.telegram.sendTestAlert(
                botToken = cleanToken,
                chatId = cleanChatId
            )
            res.onSuccess { botInfo ->
                val blob = prefsRepo.saveTelegramCredentials(
                    telegramToken = cleanToken,
                    telegramChatId = cleanChatId
                )
                val baseConfig = (botConfigState.value as? UiState.Success)?.data
                if (baseConfig != null) {
                    repository.saveBotConfig(
                        baseConfig.copy(
                            telegramAlertsEnabled = true,
                            encryptedSecretsBlob = blob
                        )
                    ).onFailure { Log.w(TAG, "Failed to persist telegramAlertsEnabled", it) }
                }
                _telegramConnectionState.value = TelegramConnectionState.Verified(botInfo)
                _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                    "Telegram @${botInfo.username} terverifikasi & pesan tes terkirim!"
                } else {
                    "Telegram @${botInfo.username} verified & test alert sent!"
                }
            }.onFailure { err ->
                val errText = err.localizedMessage ?: "Telegram connection failed"
                _telegramConnectionState.value = TelegramConnectionState.Error(errText)
                _statusMessage.value = "Telegram error: $errText"
            }
        }
    }

    fun pingMt5Bridge(url: String, secret: String) {
        viewModelScope.launch {
            val res = networkClient.pingMt5Bridge(url, secret)
            res.onSuccess { latency ->
                _measuredMt5LatencyMs.value = latency
                val loaded = (botConfigState.value as? UiState.Success)?.data
                if (loaded != null) {
                    repository.saveBotConfig(loaded.copy(heartbeatLatencyMs = latency))
                        .onFailure { Log.w(TAG, "Failed to persist MT5 ping latency", it) }
                }
                _statusMessage.value = "MT5 Bridge reachable (${latency}ms)"
            }.onFailure { err ->
                _statusMessage.value = "MT5 Bridge unreachable: ${err.localizedMessage}"
            }
        }
    }

    fun sendTestPushNotification() {
        if (!TradeNotificationHelper.hasNotificationPermission(appContext)) {
            _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                "Izin notifikasi belum aktif. Aktifkan di Pengaturan untuk melihat notifikasi tes."
            } else {
                "Notification permission is not granted yet. Allow notifications to preview alerts."
            }
            return
        }
        TradeNotificationHelper.sendNotification(
            context = appContext,
            channelId = TradeNotificationHelper.CHANNEL_REMINDERS,
            notificationId = 88001,
            title = "AurumScalp Daily Review",
            body = "XAUUSD scalp telemetry & risk limits are active and synchronized."
        )
        _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
            "Notifikasi tes terkirim."
        } else {
            "Test push notification sent."
        }
    }

    private companion object {
        const val TAG = "TradingViewModel"
    }
}
