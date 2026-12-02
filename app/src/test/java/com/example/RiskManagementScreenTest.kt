package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.example.core.i18n.EnglishStrings
import com.example.core.i18n.LocalStrings
import com.example.data.model.BotConfig
import com.example.ui.screens.RiskManagementContent
import com.example.ui.theme.AurumScalpTheme
import com.example.ui.viewmodel.UiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RiskManagementScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun riskManagementScreenRendersControlsAndSavesUpdatedLimits() {
        var savedConfig: BotConfig? = null
        val initialConfig = BotConfig(
            userId = "uid_risk",
            maxDailyDrawdownPercent = 3.0,
            maxRiskPercent = 1.0,
            lotSize = 0.15
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    RiskManagementContent(
                        configState = UiState.Success(initialConfig),
                        currentBalanceUsd = 10000.0,
                        dailyDrawdownPct = 0.8,
                        atr14 = 1.25,
                        onBack = {},
                        onSaveRiskSettings = { savedConfig = it }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("risk_management_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Risk Management").assertIsDisplayed()

        // 1. Maximum daily loss limit -> set to 5.0%
        composeRule.onNodeWithTag("risk_management_screen")
            .performScrollToNode(hasTestTag("daily_loss_limit_input"))
        composeRule.onNodeWithTag("daily_loss_limit_input").assertIsDisplayed()
        composeRule.onNodeWithTag("daily_loss_limit_input").performTextReplacement("5.0")

        // 2. Stop-loss percentage -> set to 2.0%
        composeRule.onNodeWithTag("risk_management_screen")
            .performScrollToNode(hasTestTag("stop_loss_percent_input"))
        composeRule.onNodeWithTag("stop_loss_percent_input").assertIsDisplayed()
        composeRule.onNodeWithTag("stop_loss_percent_input").performTextReplacement("2.0")

        // 3. Trade size cap -> set to 0.50 lots
        composeRule.onNodeWithTag("risk_management_screen")
            .performScrollToNode(hasTestTag("trade_size_cap_input"))
        composeRule.onNodeWithTag("trade_size_cap_input").assertIsDisplayed()
        composeRule.onNodeWithTag("trade_size_cap_input").performTextReplacement("0.50")

        // Save button should be enabled and pass updated BotConfig
        composeRule.onNodeWithTag("risk_management_screen")
            .performScrollToNode(hasTestTag("save_risk_settings_button"))
        composeRule.onNodeWithTag("save_risk_settings_button").assertIsEnabled()
        composeRule.onNodeWithTag("save_risk_settings_button").performClick()

        val saved = requireNotNull(savedConfig)
        assertEquals(5.0, saved.maxDailyDrawdownPercent, 0.001)
        assertEquals(2.0, saved.maxRiskPercent, 0.001)
        assertEquals(0.50, saved.lotSize, 0.001)
    }

    @Test
    fun invalidRiskInputDisablesSaveAndShowsValidationBanner() {
        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    RiskManagementContent(
                        configState = UiState.Success(BotConfig()),
                        currentBalanceUsd = 10000.0,
                        dailyDrawdownPct = 0.0,
                        atr14 = 1.20,
                        onBack = {},
                        onSaveRiskSettings = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("risk_management_screen")
            .performScrollToNode(hasTestTag("daily_loss_limit_input"))
        composeRule.onNodeWithTag("daily_loss_limit_input").performTextReplacement("55.0")

        composeRule.onNodeWithTag("risk_management_screen")
            .performScrollToNode(hasTestTag("save_risk_settings_button"))
        composeRule.onNodeWithTag("save_risk_settings_button").assertIsNotEnabled()
        composeRule.onNodeWithText(EnglishStrings.invalidRiskInputError).assertIsDisplayed()
    }

    @Test
    fun resetSafeDefaultsAndBackButtonWorkProperly() {
        var backClicked = false
        var savedConfig: BotConfig? = null
        val aggressiveConfig = BotConfig(
            maxDailyDrawdownPercent = 12.0,
            maxRiskPercent = 4.0,
            lotSize = 2.00
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    RiskManagementContent(
                        configState = UiState.Success(aggressiveConfig),
                        currentBalanceUsd = 10000.0,
                        dailyDrawdownPct = 0.5,
                        atr14 = 1.20,
                        onBack = { backClicked = true },
                        onSaveRiskSettings = { savedConfig = it }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("risk_management_screen")
            .performScrollToNode(hasTestTag("reset_risk_defaults_button"))
        composeRule.onNodeWithTag("reset_risk_defaults_button").performClick()

        composeRule.onNodeWithTag("risk_management_screen")
            .performScrollToNode(hasTestTag("save_risk_settings_button"))
        composeRule.onNodeWithTag("save_risk_settings_button").performClick()

        val saved = requireNotNull(savedConfig)
        assertEquals(3.0, saved.maxDailyDrawdownPercent, 0.001)
        assertEquals(1.0, saved.maxRiskPercent, 0.001)
        assertEquals(0.15, saved.lotSize, 0.001)

        composeRule.onNodeWithTag("risk_management_screen").performScrollToIndex(0)
        composeRule.onNodeWithTag("risk_back_button").performClick()
        assertTrue(backClicked)
    }
}
