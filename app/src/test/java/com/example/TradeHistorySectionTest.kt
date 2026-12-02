package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import com.example.core.i18n.EnglishStrings
import com.example.core.i18n.LocalStrings
import com.example.data.model.TradeLog
import com.example.ui.components.TradeHistorySection
import com.example.ui.theme.AurumScalpTheme
import com.google.firebase.Timestamp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TradeHistorySectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tradeHistoryDisplaysOrderTimePairTypeAndProfitLossInLazyColumn() {
        val ts1 = Timestamp(Date(1735689600000L))
        val ts2 = Timestamp(Date(1735686000000L))
        val expectedTime1 = SimpleDateFormat("HH:mm:ss • dd MMM", Locale.getDefault()).format(ts1.toDate())
        val expectedTime2 = SimpleDateFormat("HH:mm:ss • dd MMM", Locale.getDefault()).format(ts2.toDate())

        val logs = listOf(
            TradeLog(
                id = "t-1",
                symbol = "XAUUSD",
                side = "BUY",
                lotSize = 0.25,
                pips = 17.0,
                profitUsd = 42.50,
                win = true,
                createdAt = ts1
            ),
            TradeLog(
                id = "t-2",
                symbol = "XAUUSD",
                side = "SELL",
                lotSize = 0.15,
                pips = -12.1,
                profitUsd = -18.20,
                win = false,
                createdAt = ts2
            )
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    TradeHistorySection(
                        logs = logs,
                        isLoading = false
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trade_history_section").assertIsDisplayed()
        composeRule.onNodeWithTag("trade_history_lazy_column").assertIsDisplayed()
        composeRule.onNodeWithText("Trade History").assertIsDisplayed()
        composeRule.onNodeWithText("Buy").assertIsDisplayed()
        composeRule.onNodeWithText("Sell").assertIsDisplayed()
        composeRule.onNodeWithText("+$42.50").assertIsDisplayed()
        composeRule.onNodeWithText("-$18.20").assertIsDisplayed()
        composeRule.onNodeWithText(expectedTime1).assertIsDisplayed()
        composeRule.onNodeWithText(expectedTime2).assertIsDisplayed()
    }

    @Test
    fun tradeHistoryLazyColumnScrollsToOlderTransactions() {
        val logs = (0 until 15).map { idx ->
            TradeLog(
                id = "trade-$idx",
                symbol = "XAUUSD",
                side = if (idx % 2 == 0) "BUY" else "SELL",
                lotSize = 0.10,
                pips = 10.0 + idx,
                profitUsd = 10.0 + idx,
                win = true,
                createdAt = null
            )
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    TradeHistorySection(
                        logs = logs,
                        isLoading = false
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trade_history_lazy_column").performScrollToIndex(14)
        composeRule.onNodeWithTag("trade_history_item_14").assertIsDisplayed()
        composeRule.onNodeWithText("+$24.00").assertIsDisplayed()
    }

    @Test
    fun tradeHistoryShowsEmptyStateWhenNoTransactions() {
        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    TradeHistorySection(
                        logs = emptyList(),
                        isLoading = false
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Trade History").assertIsDisplayed()
        composeRule.onNodeWithTag("trade_history_empty").assertIsDisplayed()
    }

    @Test
    fun tradeHistoryRendersSafelyInsideOuterDashboardLazyColumn() {
        val logs = (0 until 8).map { idx ->
            TradeLog(
                id = "nested-$idx",
                symbol = "XAUUSD",
                side = if (idx % 2 == 0) "BUY" else "SELL",
                lotSize = 0.20,
                pips = 12.0,
                profitUsd = if (idx % 2 == 0) 24.0 else -11.5,
                win = idx % 2 == 0,
                createdAt = Timestamp(Date(1735689600000L + idx * 60_000L))
            )
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalStrings provides EnglishStrings) {
                AurumScalpTheme(darkTheme = true) {
                    androidx.compose.foundation.lazy.LazyColumn {
                        item(key = "trade_history_section") {
                            TradeHistorySection(
                                logs = logs,
                                isLoading = false
                            )
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trade_history_section").assertIsDisplayed()
        composeRule.onNodeWithTag("trade_history_lazy_column").assertIsDisplayed()
        composeRule.onNodeWithTag("trade_history_item_0").assertIsDisplayed()
    }
}
