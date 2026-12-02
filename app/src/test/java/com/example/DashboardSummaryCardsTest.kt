package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.core.i18n.EnglishStrings
import com.example.core.i18n.LocalStrings
import com.example.data.model.ActiveTradePosition
import com.example.ui.components.BotPerformanceSummarySection
import com.example.ui.theme.AurumScalpTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DashboardSummaryCardsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun summaryCardsDisplayCurrentBalanceActiveTradesAndDailyPnl() {
        val samplePositions = listOf(
            ActiveTradePosition(
                id = "pos-1",
                side = "BUY",
                entryPrice = 2654.40,
                lotSize = 0.25,
                stopLoss = 2651.20,
                takeProfit = 2656.10,
                floatingPnlUsd = 34.50,
                floatingPips = 13.8
            ),
            ActiveTradePosition(
                id = "pos-2",
                side = "SELL",
                entryPrice = 2655.10,
                lotSize = 0.15,
                stopLoss = 2658.00,
                takeProfit = 2653.40,
                floatingPnlUsd = 12.10,
                floatingPips = 8.1
            )
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    BotPerformanceSummarySection(
                        currentBalanceUsd = 10482.75,
                        equityUsd = 10529.35,
                        roiPercent = 4.83,
                        activePositions = samplePositions,
                        dailyPnlUsd = 148.60,
                        todayTradeCount = 9,
                        botRunning = true,
                        isWideLayout = false
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("summary_card_current_balance").assertIsDisplayed()
        composeRule.onNodeWithTag("summary_card_active_trades").assertIsDisplayed()
        composeRule.onNodeWithTag("summary_card_daily_pnl").assertIsDisplayed()
        composeRule.onNodeWithText("Current Balance").assertIsDisplayed()
        composeRule.onNodeWithText("Active Trades").assertIsDisplayed()
        composeRule.onNodeWithText("Daily Profit/Loss").assertIsDisplayed()
        composeRule.onNodeWithText("$10,482.75").assertIsDisplayed()
        composeRule.onNodeWithText("2 (0.40L)").assertIsDisplayed()
        composeRule.onNodeWithText("+$148.60").assertIsDisplayed()
    }
}
