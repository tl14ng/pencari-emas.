package com.example.data.repository

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.security.CryptoManager
import com.example.core.time.LocationTimeHelper
import com.example.data.model.AppLanguage
import com.example.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.aurumPrefsDataStore by preferencesDataStore(
    name = "aurumscalp_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class UserPrefs(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val language: AppLanguage = AppLanguage.INDONESIAN,
    val biometricEnabled: Boolean = false,
    val dailyReminderEnabled: Boolean = true,
    val reminderHour: Int = 20,
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val mt5ApiSecret: String = "",
    val locationTimeMode: String = LocationTimeHelper.MODE_AUTO_LOCATION,
    val customTimeZoneId: String = "",
    val detectedLocationZoneId: String = "",
    val detectedLocationName: String = ""
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val DAILY_REMINDER_ENABLED = booleanPreferencesKey("daily_reminder_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val ENCRYPTED_TELEGRAM_TOKEN = stringPreferencesKey("enc_telegram_token")
        val ENCRYPTED_TELEGRAM_CHAT_ID = stringPreferencesKey("enc_telegram_chat_id")
        val ENCRYPTED_MT5_SECRET = stringPreferencesKey("enc_mt5_secret")
        val LOCATION_TIME_MODE = stringPreferencesKey("location_time_mode")
        val CUSTOM_TIMEZONE_ID = stringPreferencesKey("custom_timezone_id")
        val DETECTED_LOCATION_ZONE_ID = stringPreferencesKey("detected_location_zone_id")
        val DETECTED_LOCATION_NAME = stringPreferencesKey("detected_location_name")
    }

    val prefsFlow: Flow<UserPrefs> = context.aurumPrefsDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            UserPrefs(
                themeMode = enumValues<ThemeMode>().firstOrNull { it.name == prefs[Keys.THEME_MODE] } ?: ThemeMode.DARK,
                language = enumValues<AppLanguage>().firstOrNull { it.name == prefs[Keys.LANGUAGE] } ?: AppLanguage.INDONESIAN,
                biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
                dailyReminderEnabled = prefs[Keys.DAILY_REMINDER_ENABLED] ?: true,
                reminderHour = prefs[Keys.REMINDER_HOUR] ?: 20,
                telegramBotToken = CryptoManager.decrypt(prefs[Keys.ENCRYPTED_TELEGRAM_TOKEN].orEmpty()),
                telegramChatId = CryptoManager.decrypt(prefs[Keys.ENCRYPTED_TELEGRAM_CHAT_ID].orEmpty()),
                mt5ApiSecret = CryptoManager.decrypt(prefs[Keys.ENCRYPTED_MT5_SECRET].orEmpty()),
                locationTimeMode = prefs[Keys.LOCATION_TIME_MODE] ?: LocationTimeHelper.MODE_AUTO_LOCATION,
                customTimeZoneId = prefs[Keys.CUSTOM_TIMEZONE_ID].orEmpty(),
                detectedLocationZoneId = prefs[Keys.DETECTED_LOCATION_ZONE_ID].orEmpty(),
                detectedLocationName = prefs[Keys.DETECTED_LOCATION_NAME].orEmpty()
            )
        }
        .distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.aurumPrefsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.aurumPrefsDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.aurumPrefsDataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setDailyReminder(enabled: Boolean, hour: Int) {
        context.aurumPrefsDataStore.edit {
            it[Keys.DAILY_REMINDER_ENABLED] = enabled
            it[Keys.REMINDER_HOUR] = hour.coerceIn(0, 23)
        }
    }

    suspend fun setLocationTimeMode(mode: String, customZoneId: String = "") {
        context.aurumPrefsDataStore.edit {
            it[Keys.LOCATION_TIME_MODE] = mode
            if (mode == LocationTimeHelper.MODE_CUSTOM && customZoneId.isNotBlank()) {
                it[Keys.CUSTOM_TIMEZONE_ID] = customZoneId
            }
        }
    }

    suspend fun setDetectedLocation(zoneId: String, locationName: String) {
        context.aurumPrefsDataStore.edit {
            it[Keys.LOCATION_TIME_MODE] = LocationTimeHelper.MODE_AUTO_LOCATION
            it[Keys.DETECTED_LOCATION_ZONE_ID] = zoneId
            it[Keys.DETECTED_LOCATION_NAME] = locationName
        }
    }

    suspend fun updateDetectedLocationOnly(zoneId: String, locationName: String) {
        context.aurumPrefsDataStore.edit {
            it[Keys.DETECTED_LOCATION_ZONE_ID] = zoneId
            it[Keys.DETECTED_LOCATION_NAME] = locationName
        }
    }

    suspend fun clearDetectedLocation() {
        context.aurumPrefsDataStore.edit {
            it[Keys.LOCATION_TIME_MODE] = LocationTimeHelper.MODE_AUTO_LOCATION
            it.remove(Keys.DETECTED_LOCATION_ZONE_ID)
            it.remove(Keys.DETECTED_LOCATION_NAME)
        }
    }

    suspend fun saveTelegramCredentials(
        telegramToken: String,
        telegramChatId: String
    ): String {
        val cleanToken = telegramToken.trim()
        val cleanChat = telegramChatId.trim()
        val encToken = CryptoManager.encrypt(cleanToken)
        val encChat = CryptoManager.encrypt(cleanChat)
        var hasMt5 = false
        context.aurumPrefsDataStore.edit {
            it[Keys.ENCRYPTED_TELEGRAM_TOKEN] = encToken
            it[Keys.ENCRYPTED_TELEGRAM_CHAT_ID] = encChat
            hasMt5 = it[Keys.ENCRYPTED_MT5_SECRET].orEmpty().isNotBlank()
        }
        return CryptoManager.encrypt("tg=${cleanChat.isNotBlank()};mt5=$hasMt5")
    }

    suspend fun saveEncryptedCredentials(
        telegramToken: String,
        telegramChatId: String,
        mt5Secret: String
    ): String {
        val encToken = CryptoManager.encrypt(telegramToken.trim())
        val encChat = CryptoManager.encrypt(telegramChatId.trim())
        val encMt5 = CryptoManager.encrypt(mt5Secret.trim())
        context.aurumPrefsDataStore.edit {
            it[Keys.ENCRYPTED_TELEGRAM_TOKEN] = encToken
            it[Keys.ENCRYPTED_TELEGRAM_CHAT_ID] = encChat
            it[Keys.ENCRYPTED_MT5_SECRET] = encMt5
        }
        return CryptoManager.encrypt("tg=${telegramChatId.trim().isNotBlank()};mt5=${mt5Secret.trim().isNotBlank()}")
    }
}
