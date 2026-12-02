package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.core.i18n.EnglishStrings
import com.example.core.i18n.LocalStrings
import com.example.data.network.TelegramBotInfo
import com.example.data.network.TelegramConnectionState
import com.example.ui.components.TelegramIntegrationCard
import com.example.ui.theme.AurumScalpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TelegramIntegrationCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun telegramCardAllowsTokenAndChatIdInputAndTriggersVerifyAndSave() {
        var tokenState by mutableStateOf("")
        var chatIdState by mutableStateOf("")
        var alertsEnabled by mutableStateOf(true)
        var verifyClicked = false
        var saveClicked = false

        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        TelegramIntegrationCard(
                            telegramToken = tokenState,
                            onTelegramTokenChange = { tokenState = it },
                            telegramChatId = chatIdState,
                            onTelegramChatIdChange = { chatIdState = it },
                            telegramAlertsEnabled = alertsEnabled,
                            configLoaded = true,
                            onToggleAlerts = { alertsEnabled = it },
                            connectionState = TelegramConnectionState.Idle,
                            onVerifyAndTest = { verifyClicked = true },
                            onSaveTelegram = { saveClicked = true }
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("telegram_integration_card").assertIsDisplayed()
        composeRule.onNodeWithTag("test_telegram_button").performScrollTo().assertIsNotEnabled()

        // Invalid token format displays error banner and keeps verify button disabled
        composeRule.onNodeWithTag("telegram_token_input").performScrollTo().performTextReplacement("bad-token")
        composeRule.onNodeWithTag("telegram_format_error_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("test_telegram_button").performScrollTo().assertIsNotEnabled()

        // Enter valid token and chat ID
        composeRule.onNodeWithTag("telegram_token_input")
            .performScrollTo()
            .performTextReplacement("7123456789:AAH_validTokenExample123456789")
        composeRule.onNodeWithTag("telegram_chat_id_input")
            .performScrollTo()
            .performTextReplacement("-1001928374655")

        composeRule.onNodeWithTag("test_telegram_button").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithTag("save_telegram_button").performScrollTo().assertIsEnabled()

        composeRule.onNodeWithTag("test_telegram_button").performClick()
        assertTrue(verifyClicked)

        composeRule.onNodeWithTag("save_telegram_button").performClick()
        assertTrue(saveClicked)

        composeRule.onNodeWithTag("telegram_alerts_switch").performScrollTo().performClick()
        assertEquals(false, alertsEnabled)
    }

    @Test
    fun telegramCardDisplaysVerifiedBotStatusBanner() {
        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    TelegramIntegrationCard(
                        telegramToken = "7123456789:AAH_validTokenExample123456789",
                        onTelegramTokenChange = {},
                        telegramChatId = "987654321",
                        onTelegramChatIdChange = {},
                        telegramAlertsEnabled = true,
                        configLoaded = true,
                        onToggleAlerts = {},
                        connectionState = TelegramConnectionState.Verified(
                            TelegramBotInfo(id = 7123456789L, username = "aurum_signal_bot", firstName = "Aurum")
                        ),
                        onVerifyAndTest = {},
                        onSaveTelegram = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("telegram_status_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Connected: @aurum_signal_bot").assertIsDisplayed()
    }
}
