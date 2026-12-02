package com.example.ui.viewmodel

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.notifications.TradeNotificationHelper
import com.example.core.service.ScalpingBotForegroundService
import com.example.core.service.ScalpingKeepAliveWorker
import com.example.core.service.ScalpingRuntimeManager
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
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

    private val syncAttempt = MutableStateFlow(0)

    fun retryCloudSync() {
        syncAttempt.update { it + 1 }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val botConfigState: StateFlow<UiState<BotConfig>> = syncAttempt
        .flatMapLatest {
            flow {
                emit(UiState.Loading)
                emitAll(
                    repository.observeBotConfig(currentUserId)
                        .map<BotConfig, UiState<BotConfig>> { UiState.Success(it) }
                )
            }.catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing bot config", root)
                emit(UiState.Error(root.message ?: "Failed to sync bot config"))
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val tradeLogsState: StateFlow<UiState<List<TradeLog>>> = syncAttempt
        .flatMapLatest {
            flow {
                emit(UiState.Loading)
                emitAll(
                    repository.observeTradeLogs(currentUserId)
                        .map<List<TradeLog>, UiState<List<TradeLog>>> { UiState.Success(it) }
                )
            }.catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing trade logs", root)
                emit(UiState.Error(root.message ?: "Failed to load trade logs"))
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val backtestsState: StateFlow<UiState<List<BacktestRun>>> = syncAttempt
        .flatMapLatest {
            flow {
                emit(UiState.Loading)
                emitAll(
                    repository.observeBacktests(currentUserId)
                        .map<List<BacktestRun>, UiState<List<BacktestRun>>> { UiState.Success(it) }
                )
            }.catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing backtests", root)
                emit(UiState.Error(root.message ?: "Failed to load backtests"))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val aiStrategiesState: StateFlow<UiState<List<AiStrategy>>> = syncAttempt
        .flatMapLatest {
            flow {
                emit(UiState.Loading)
                emitAll(
                    repository.observeAiStrategies(currentUserId)
                        .map<List<AiStrategy>, UiState<List<AiStrategy>>> { UiState.Success(it) }
                )
            }.catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing AI strategies", root)
                emit(UiState.Error(root.message ?: "Failed to load AI strategies"))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val userPrefs: StateFlow<UserPrefs> = prefsRepo.prefsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPrefs())

    private val initialFeedSnapshot = ScalpingRuntimeManager.marketFeed.value

    val candles: StateFlow<List<Candle>> = ScalpingRuntimeManager.marketFeed
        .map { it.candles }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialFeedSnapshot.candles)

    val quote: StateFlow<MarketQuote> = ScalpingRuntimeManager.marketFeed
        .map { it.quote }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialFeedSnapshot.quote)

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

    val activePositions: StateFlow<List<ActiveTradePosition>> = ScalpingRuntimeManager.activePositions
    val isServiceRunning: StateFlow<Boolean> = ScalpingRuntimeManager.isForegroundServiceActive
    val isWatchdogScheduled: StateFlow<Boolean> = ScalpingKeepAliveWorker.isWatchdogScheduled

    private val _telegramConnectionState = MutableStateFlow<TelegramConnectionState>(TelegramConnectionState.Idle)
    val telegramConnectionState: StateFlow<TelegramConnectionState> = _telegramConnectionState.asStateFlow()

    val recommendedStrategy: StateFlow<StrategyRecommendation> = combine(
        ScalpingRuntimeManager.marketFeed,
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
            XauusdScalpingEngine.recommendBestStrategyForMarket(
                initialFeedSnapshot.candles,
                initialFeedSnapshot.quote,
                BotConfig()
            )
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
    private var networkCallbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (botConfigState.value is UiState.Error ||
                tradeLogsState.value is UiState.Error ||
                backtestsState.value is UiState.Error ||
                aiStrategiesState.value is UiState.Error
            ) {
                retryCloudSync()
            }
        }
    }

    @Volatile
    private var isTogglingBot = false

    init {
        ScalpingRuntimeManager.ensureSession(
            context = appContext,
            userId = currentUserId,
            repository = repository,
            prefsRepo = prefsRepo,
            networkClient = networkClient
        )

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

        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_NETWORK_STATE) == PackageManager.PERMISSION_GRANTED) {
            runCatching {
                val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.registerDefaultNetworkCallback(networkCallback)
                networkCallbackRegistered = cm != null
            }.onFailure { Log.w(TAG, "Unable to register network callback", it) }
        }

        if (LocationTimeHelper.hasLocationPermission(appContext)) {
            viewModelScope.launch(Dispatchers.IO) {
                LocationTimeHelper.resolveFromDeviceLocation(appContext)?.let { (zoneId, placeName) ->
                    prefsRepo.updateDetectedLocationOnly(zoneId, placeName)
                }
            }
        }

        viewModelScope.launch {
            botConfigState.collect { state ->
                val cfg = (state as? UiState.Success)?.data
                if (cfg != null) {
                    ScalpingRuntimeManager.updateObservedState(config = cfg, logs = null, prefs = null)
                    if (Firebase.auth.currentUser?.uid == currentUserId) {
                        ScalpingBotForegroundService.syncServiceState(appContext, shouldRun = cfg.botRunning)
                    }
                }
            }
        }
        viewModelScope.launch {
            tradeLogsState.collect { state ->
                val logs = (state as? UiState.Success)?.data
                if (logs != null) {
                    ScalpingRuntimeManager.updateObservedState(config = null, logs = logs, prefs = null)
                }
            }
        }
        viewModelScope.launch {
            userPrefs.collect { prefs ->
                ScalpingRuntimeManager.updateObservedState(config = null, logs = null, prefs = prefs)
            }
        }
        viewModelScope.launch {
            ScalpingRuntimeManager.runtimeErrorMessage.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    _statusMessage.value = msg
                    ScalpingRuntimeManager.clearRuntimeError()
                }
            }
        }

        // Run an initial deterministic backtest so Backtest Lab opens with rich visual data
        runBacktest(periodDays = 90, spreadPips = 1.8, saveToCloud = false)
    }

    override fun onCleared() {
        super.onCleared()
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(timeZoneReceiver) }
            receiverRegistered = false
        }
        if (networkCallbackRegistered) {
            runCatching {
                val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(networkCallback)
            }
            networkCallbackRegistered = false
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
            ScalpingRuntimeManager.maybeDispatchRiskBlockTelegramAlert(
                networkClient = networkClient,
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
                    ScalpingRuntimeManager.updateObservedState(config = updated, logs = null, prefs = null)
                    ScalpingBotForegroundService.syncServiceState(appContext, shouldRun = nextRunning)
                    _statusMessage.value = if (userPrefs.value.language == AppLanguage.INDONESIAN) {
                        if (nextRunning) "Bot 24/7 aktif & tersinkron ke cloud." else "Bot dijeda & tersinkron ke cloud."
                    } else {
                        if (nextRunning) "24/7 bot started & synced to cloud." else "Bot paused & synced to cloud."
                    }
                    if (nextRunning && activePositions.value.isEmpty()) {
                        val feed = ScalpingRuntimeManager.marketFeed.value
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
                        if (pos != null && ScalpingRuntimeManager.tryInsertOpenedPosition(pos)) {
                            ScalpingRuntimeManager.dispatchTradeOpenedAlerts(
                                appContext = appContext,
                                networkClient = networkClient,
                                pos = pos,
                                cfg = effectiveConfig
                            )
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
        val removed = ScalpingRuntimeManager.removeActivePosition(positionId) ?: return
        viewModelScope.launch {
            val cfg = currentConfigOrDefault()
            val closed = XauusdScalpingEngine.closePositionToTradeLog(
                pos = removed,
                quote = ScalpingRuntimeManager.marketFeed.value.quote,
                config = cfg,
                userId = currentUserId
            )
            ScalpingRuntimeManager.persistAndDispatchTrade(
                appContext = appContext,
                userId = currentUserId,
                repo = repository,
                networkClient = networkClient,
                trade = closed,
                cfg = cfg
            )
        }
    }

    fun saveBotConfig(config: BotConfig) {
        viewModelScope.launch {
            val result = repository.saveBotConfig(config)
            result.onSuccess {
                ScalpingRuntimeManager.updateObservedState(config = config, logs = null, prefs = null)
                ScalpingBotForegroundService.syncServiceState(appContext, shouldRun = config.botRunning)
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
            val feed = ScalpingRuntimeManager.marketFeed.value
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
                ScalpingRuntimeManager.maybeDispatchRiskBlockTelegramAlert(
                    networkClient = networkClient,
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
            ScalpingRuntimeManager.persistAndDispatchTrade(
                appContext = appContext,
                userId = currentUserId,
                repo = repository,
                networkClient = networkClient,
                trade = trade,
                cfg = effectiveConfig
            )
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
                    quote = ScalpingRuntimeManager.marketFeed.value.quote,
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
        val feed = ScalpingRuntimeManager.marketFeed.value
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
        val feed = ScalpingRuntimeManager.marketFeed.value
        val updated = if (enabled) {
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
