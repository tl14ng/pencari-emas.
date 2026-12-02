package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import com.example.core.i18n.LocalStrings
import com.example.core.notifications.TradeNotificationHelper
import com.example.core.security.BiometricHelper
import com.example.core.time.LocationTimeHelper
import com.example.core.time.LocationTimeInfo
import com.example.data.model.AppLanguage
import com.example.data.model.BotConfig
import com.example.data.model.ThemeMode
import com.example.ui.auth.signOut
import com.example.ui.components.TelegramIntegrationCard
import com.example.ui.viewmodel.TradingViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import java.util.TimeZone
import kotlin.math.roundToInt

private val CLOUD_REGION_OPTIONS = listOf("SG-LOW-LATENCY", "LDN-LD4", "NYC-NY4")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: TradingViewModel,
    onOpenRiskManagement: () -> Unit = {}
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val prefs by viewModel.userPrefs.collectAsStateWithLifecycle()
    val configState by viewModel.botConfigState.collectAsStateWithLifecycle()
    val measuredLatency by viewModel.measuredMt5LatencyMs.collectAsStateWithLifecycle()
    val tgConnectionState by viewModel.telegramConnectionState.collectAsStateWithLifecycle()
    val locationTimeInfo by viewModel.locationTimeInfo.collectAsStateWithLifecycle()
    val isServiceRunning by viewModel.isServiceRunning.collectAsStateWithLifecycle()
    val isWatchdogScheduled by viewModel.isWatchdogScheduled.collectAsStateWithLifecycle()
    val activeTimeZone = remember(locationTimeInfo.zoneId) { locationTimeInfo.toTimeZone() }
    val configLoaded = configState is UiState.Success
    val config = (configState as? UiState.Success)?.data ?: BotConfig()

    var lastSyncedBridgeConfig by remember { mutableStateOf<Pair<String, String>?>(null) }
    var hasUserEditedBridge by remember { mutableStateOf(false) }
    var bridgeUrl by remember { mutableStateOf(config.mt5BridgeUrl) }
    var mt5Login by remember { mutableStateOf(config.mt5AccountLogin) }
    var hasUserEditedMt5Secret by remember { mutableStateOf(false) }
    var hasUserEditedTelegram by remember { mutableStateOf(false) }
    var mt5Secret by remember { mutableStateOf(prefs.mt5ApiSecret) }
    var tgToken by remember { mutableStateOf(prefs.telegramBotToken) }
    var tgChatId by remember { mutableStateOf(prefs.telegramChatId) }
    var reminderHourDraft by remember(prefs.reminderHour) { mutableIntStateOf(prefs.reminderHour) }

    LaunchedEffect(configState) {
        val loaded = (configState as? UiState.Success)?.data ?: return@LaunchedEffect
        val bridgePair = loaded.mt5BridgeUrl to loaded.mt5AccountLogin
        if (bridgePair != lastSyncedBridgeConfig && (!hasUserEditedBridge || lastSyncedBridgeConfig == null)) {
            bridgeUrl = loaded.mt5BridgeUrl
            mt5Login = loaded.mt5AccountLogin
            lastSyncedBridgeConfig = bridgePair
            hasUserEditedBridge = false
        }
    }
    LaunchedEffect(prefs.mt5ApiSecret) {
        if (!hasUserEditedMt5Secret) {
            mt5Secret = prefs.mt5ApiSecret
        }
    }
    LaunchedEffect(prefs.telegramBotToken, prefs.telegramChatId) {
        if (!hasUserEditedTelegram) {
            tgToken = prefs.telegramBotToken
            tgChatId = prefs.telegramChatId
        }
    }

    var hasNotifPerm by remember { mutableStateOf(TradeNotificationHelper.hasNotificationPermission(context)) }
    var ignoringBatteryOpt by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    var pendingTestPush by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPerm = TradeNotificationHelper.hasNotificationPermission(context)
                ignoringBatteryOpt = isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
        if (pendingTestPush) {
            pendingTestPush = false
            viewModel.sendTestPushNotification()
        }
    }
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.syncTimeZoneFromDeviceLocation(granted)
    }

    val biometricSupported = remember { BiometricHelper.canAuthenticate(context) }
    val userEmail = Firebase.auth.currentUser?.email ?: "Authenticated Trader"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (configState is UiState.Error) {
            item {
                ErrorBanner(
                    message = (configState as UiState.Error).message,
                    onRetry = { viewModel.retryCloudSync() }
                )
            }
        }
        item {
            Text(strings.settingsTitle, style = MaterialTheme.typography.headlineSmall)
        }

        // Risk Management Settings Navigation Card
        item {
            SettingsCard(title = strings.riskManagementTitle, icon = Icons.Rounded.Shield) {
                Text(
                    text = strings.riskManagementSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${strings.maxDailyDdLabel}: ${String.format(java.util.Locale.US, "%.1f", config.maxDailyDrawdownPercent)}% • ${strings.riskPerTradeLabel}: ${String.format(java.util.Locale.US, "%.1f", config.maxRiskPercent)}% • ${strings.lotSizeLabel}: ${String.format(java.util.Locale.US, "%.2f", config.lotSize)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedButton(
                    onClick = onOpenRiskManagement,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_open_risk_management_button")
                ) {
                    Text(strings.riskSettingsBtn, textAlign = TextAlign.Center)
                    Spacer(Modifier.size(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Security & Biometrics Card
        item {
            SettingsCard(title = strings.securitySection, icon = Icons.Rounded.Lock) {
                Surface(
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = strings.e2eBadgeText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text(strings.biometricLockTitle, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (biometricSupported) strings.biometricLockSubtitle else strings.biometricUnavailable,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = prefs.biometricEnabled,
                        onCheckedChange = { viewModel.setBiometricEnabled(it) },
                        enabled = biometricSupported || prefs.biometricEnabled,
                        modifier = Modifier.testTag("biometric_lock_switch")
                    )
                }
            }
        }

        // Telegram Bot API Integration Card
        item {
            TelegramIntegrationCard(
                telegramToken = tgToken,
                onTelegramTokenChange = {
                    hasUserEditedTelegram = true
                    tgToken = it
                    viewModel.onTelegramCredentialsEdited()
                },
                telegramChatId = tgChatId,
                onTelegramChatIdChange = {
                    hasUserEditedTelegram = true
                    tgChatId = it
                    viewModel.onTelegramCredentialsEdited()
                },
                telegramAlertsEnabled = config.telegramAlertsEnabled,
                configLoaded = configLoaded,
                onToggleAlerts = { enabled ->
                    viewModel.saveBotConfig(config.copy(telegramAlertsEnabled = enabled))
                },
                connectionState = tgConnectionState,
                onVerifyAndTest = {
                    hasUserEditedTelegram = false
                    viewModel.testTelegramAlert(tgToken, tgChatId)
                },
                onSaveTelegram = {
                    tgToken = tgToken.trim()
                    tgChatId = tgChatId.trim()
                    hasUserEditedTelegram = false
                    viewModel.saveTelegramSettings(
                        telegramToken = tgToken,
                        telegramChatId = tgChatId,
                        alertsEnabled = config.telegramAlertsEnabled
                    )
                }
            )
        }

        // MT5 REST Bridge Card
        item {
            SettingsCard(title = strings.integrationsSection, icon = Icons.Rounded.SettingsEthernet) {
                OutlinedTextField(
                    value = bridgeUrl,
                    onValueChange = {
                        hasUserEditedBridge = true
                        bridgeUrl = it.take(300)
                    },
                    label = { Text(strings.mt5BridgeUrlLabel) },
                    placeholder = { Text("https://your-mt5-vps.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("mt5_bridge_url_input")
                )
                OutlinedTextField(
                    value = mt5Login,
                    onValueChange = {
                        hasUserEditedBridge = true
                        mt5Login = it.take(40)
                    },
                    label = { Text(strings.mt5LoginLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("mt5_login_input")
                )
                OutlinedTextField(
                    value = mt5Secret,
                    onValueChange = {
                        hasUserEditedMt5Secret = true
                        mt5Secret = it.take(256)
                    },
                    label = { Text(strings.mt5SecretLabel) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("mt5_secret_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.pingMt5Bridge(bridgeUrl, mt5Secret) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ping_mt5_button")
                    ) {
                        Text(
                            text = measuredLatency?.let { "${strings.testMt5Btn} (${it}ms)" } ?: strings.testMt5Btn,
                            textAlign = TextAlign.Center
                        )
                    }
                    Button(
                        onClick = {
                            hasUserEditedBridge = false
                            hasUserEditedMt5Secret = false
                            hasUserEditedTelegram = false
                            viewModel.saveEncryptedCredentials(bridgeUrl, mt5Login, mt5Secret, tgToken, tgChatId)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("save_credentials_button")
                    ) {
                        Text(strings.saveCredentialsBtn, textAlign = TextAlign.Center)
                    }
                }
            }
        }

        // Location Clock & Timezone Card
        item {
            SettingsCard(title = strings.locationTimeSectionTitle, icon = Icons.Rounded.Schedule) {
                SettingsLocationClockBanner(
                    activeTimeZone = activeTimeZone,
                    locationTimeInfo = locationTimeInfo,
                    localClockLabel = strings.localClockLabel
                )

                OutlinedButton(
                    onClick = {
                        if (LocationTimeHelper.hasLocationPermission(context)) {
                            viewModel.syncTimeZoneFromDeviceLocation(true)
                        } else {
                            locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("sync_location_time_button")
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(strings.syncLocationTimeBtn, textAlign = TextAlign.Center)
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = locationTimeInfo.mode == LocationTimeHelper.MODE_AUTO_LOCATION,
                        onClick = { viewModel.setLocationTimePreference(LocationTimeHelper.MODE_AUTO_LOCATION) },
                        label = { Text(strings.locationAutoModeLabel, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("timezone_mode_auto_chip")
                    )
                    FilterChip(
                        selected = locationTimeInfo.mode == LocationTimeHelper.MODE_FOLLOW_VPS,
                        onClick = { viewModel.setLocationTimePreference(LocationTimeHelper.MODE_FOLLOW_VPS) },
                        label = { Text(strings.locationFollowVpsLabel, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("timezone_mode_vps_chip")
                    )
                    LocationTimeHelper.COMMON_ZONE_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = locationTimeInfo.mode == LocationTimeHelper.MODE_CUSTOM && prefs.customTimeZoneId == preset.id,
                            onClick = { viewModel.setLocationTimePreference(LocationTimeHelper.MODE_CUSTOM, preset.id) },
                            label = {
                                Text(
                                    text = if (prefs.language == AppLanguage.INDONESIAN) preset.labelId else preset.labelEn,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            }
        }

        // Cloud VPS Region + Appearance + Multi-language
        item {
            SettingsCard(title = strings.appearanceSection, icon = Icons.Rounded.Public) {
                Text(strings.cloudRegionLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CLOUD_REGION_OPTIONS.forEach { region ->
                        FilterChip(
                            selected = config.cloudServerRegion == region,
                            enabled = configLoaded,
                            onClick = { viewModel.saveBotConfig(config.copy(cloudServerRegion = region)) },
                            label = { Text(region, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text(strings.themeModeLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.DARK,
                        onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
                        label = { Text(strings.themeDark) },
                        modifier = Modifier.testTag("theme_dark_chip")
                    )
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.LIGHT,
                        onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
                        label = { Text(strings.themeLight) },
                        modifier = Modifier.testTag("theme_light_chip")
                    )
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.SYSTEM,
                        onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
                        label = { Text(strings.themeSystem) }
                    )
                }

                Text(strings.languageLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = prefs.language == AppLanguage.INDONESIAN,
                        onClick = { viewModel.setLanguage(AppLanguage.INDONESIAN) },
                        label = { Text("Bahasa Indonesia") },
                        modifier = Modifier.testTag("lang_id_chip")
                    )
                    FilterChip(
                        selected = prefs.language == AppLanguage.ENGLISH,
                        onClick = { viewModel.setLanguage(AppLanguage.ENGLISH) },
                        label = { Text("English") },
                        modifier = Modifier.testTag("lang_en_chip")
                    )
                }
            }
        }

        // Push Notifications & Daily Reminder
        item {
            SettingsCard(title = strings.notificationsSection, icon = Icons.Rounded.NotificationsActive) {
                if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Button(
                        onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("request_notif_perm_button")
                    ) {
                        Text(strings.requestNotifPermBtn, textAlign = TextAlign.Center)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.pushAlertsLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(
                        checked = config.pushAlertsEnabled,
                        enabled = configLoaded,
                        onCheckedChange = { viewModel.saveBotConfig(config.copy(pushAlertsEnabled = it)) },
                        modifier = Modifier.testTag("push_alerts_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${strings.dailyReminderLabel} (${String.format(java.util.Locale.US, "%02d", reminderHourDraft)}:00 ${locationTimeInfo.shortLabel})",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = prefs.dailyReminderEnabled,
                        onCheckedChange = { viewModel.setDailyReminder(it, reminderHourDraft) }
                    )
                }
                if (prefs.dailyReminderEnabled) {
                    Slider(
                        value = reminderHourDraft.toFloat(),
                        onValueChange = { reminderHourDraft = it.roundToInt() },
                        onValueChangeFinished = { viewModel.setDailyReminder(true, reminderHourDraft) },
                        valueRange = 6f..23f
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pendingTestPush = true
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.sendTestPushNotification()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("test_push_button")
                ) {
                    Text(strings.sendReminderTestBtn, textAlign = TextAlign.Center)
                }
            }
        }

        // 24/7 Background Watchdog & Battery Optimization
        item {
            SettingsCard(title = strings.bgStabilitySection, icon = Icons.Rounded.Sync) {
                val watchdogActive = config.botRunning || isServiceRunning || isWatchdogScheduled
                Surface(
                    color = (if (watchdogActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant)
                        .copy(alpha = 0.16f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (watchdogActive) strings.watchdogActiveStatus else strings.watchdogStandbyStatus,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (watchdogActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                Text(
                    text = if (ignoringBatteryOpt) strings.batteryUnrestrictedStatus else strings.batteryRestrictedStatus,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ignoringBatteryOpt) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                )

                if (!ignoringBatteryOpt) {
                    OutlinedButton(
                        onClick = {
                            val optIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            val fallbackIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            runCatching { context.startActivity(optIntent) }
                                .onFailure { runCatching { context.startActivity(fallbackIntent) } }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("battery_optimization_settings_button")
                    ) {
                        Text(strings.openBatterySettingsBtn, textAlign = TextAlign.Center)
                    }
                }
            }
        }

        // Account & Sign Out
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(userEmail, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    Button(
                        onClick = { signOut(credentialManager, scope) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Text(strings.signOutBtn, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsLocationClockBanner(
    activeTimeZone: TimeZone,
    locationTimeInfo: LocationTimeInfo,
    localClockLabel: String
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "$localClockLabel: ${LocationTimeHelper.formatClock(activeTimeZone, nowMs)} ${locationTimeInfo.shortLabel}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${locationTimeInfo.locationName} • ${locationTimeInfo.zoneId} (${locationTimeInfo.offsetLabel})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    } else {
        true
    }
}
