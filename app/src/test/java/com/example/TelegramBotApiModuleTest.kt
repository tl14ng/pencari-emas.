package com.example

import com.example.data.model.ActiveTradePosition
import com.example.data.model.TradeLog
import com.example.data.network.TelegramBotApiModule
import com.example.data.network.TelegramPayloadFormatter
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramBotApiModuleTest {

    @Test
    fun `credential format validators accept valid tokens and chat ids and reject malformed ones`() {
        assertTrue(TelegramPayloadFormatter.isValidBotTokenFormat("7123456789:AAH_validTokenExample123456789"))
        assertFalse(TelegramPayloadFormatter.isValidBotTokenFormat("invalid-token"))
        assertFalse(TelegramPayloadFormatter.isValidBotTokenFormat("123456:bad token with spaces12345"))

        assertTrue(TelegramPayloadFormatter.isValidChatIdFormat("987654321"))
        assertTrue(TelegramPayloadFormatter.isValidChatIdFormat("-1001928374655"))
        assertTrue(TelegramPayloadFormatter.isValidChatIdFormat("@aurum_alerts"))
        assertFalse(TelegramPayloadFormatter.isValidChatIdFormat("abc"))
        assertFalse(TelegramPayloadFormatter.isValidChatIdFormat("12 3456"))
    }

    @Test
    fun `payload formatters escape html and include execution and risk telemetry`() {
        val openPos = ActiveTradePosition(
            id = "pos-99",
            symbol = "XAUUSD",
            side = "BUY",
            entryPrice = 2655.40,
            lotSize = 0.25,
            stopLoss = 2652.10,
            takeProfit = 2657.20,
            strategyTag = "EMA & VWAP <M1>"
        )
        val openMsg = TelegramPayloadFormatter.formatTradeOpenedMessage(openPos, "SG-LOW-LATENCY")
        assertTrue(openMsg.contains("ORDER EXECUTED"))
        assertTrue(openMsg.contains("2655.40"))
        assertTrue(openMsg.contains("EMA &amp; VWAP &lt;M1&gt;"))

        val closedTrade = TradeLog(
            symbol = "XAUUSD",
            side = "SELL",
            entryPrice = 2658.00,
            exitPrice = 2656.20,
            lotSize = 0.20,
            profitUsd = 35.30,
            pips = 18.0,
            win = true,
            executionLatencyMs = 14L,
            strategyTag = "Aurum <Pro>",
            executionSource = "MT5_BRIDGE"
        )
        val closeMsg = TelegramPayloadFormatter.formatTradeClosedMessage(closedTrade)
        assertTrue(closeMsg.contains("TRADE SETTLED"))
        assertTrue(closeMsg.contains("+$35.30"))
        assertTrue(closeMsg.contains("Aurum &lt;Pro&gt;"))
        assertTrue(closeMsg.contains("MT5_BRIDGE"))

        val riskMsg = TelegramPayloadFormatter.formatRiskAlertMessage(
            alertTitle = "DAILY LOSS KILL-SWITCH TRIGGERED",
            detail = "Bot paused automatically.",
            dailyDrawdownPct = 3.12,
            maxDrawdownPct = 3.0
        )
        assertTrue(riskMsg.contains("RISK ALERT"))
        assertTrue(riskMsg.contains("3.12%"))
        assertTrue(riskMsg.contains("3.0%"))
    }

    @Test
    fun `sendTestAlert verifies getMe and dispatches formatted test message`() = runTest {
        val recordedRequests = mutableListOf<Pair<String, String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val bodyText = req.body?.let { body ->
                    val buffer = Buffer()
                    body.writeTo(buffer)
                    buffer.readUtf8()
                }.orEmpty()
                recordedRequests.add(req.url.encodedPath to bodyText)

                val jsonPayload = if (req.url.encodedPath.endsWith("/getMe")) {
                    """{"ok":true,"result":{"id":7123456789,"is_bot":true,"first_name":"Aurum Signal","username":"aurum_signal_bot"}}"""
                } else {
                    """{"ok":true,"result":{"message_id":42}}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(jsonPayload.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val module = TelegramBotApiModule(client = client, baseUrl = "https://api.telegram.org")
        val result = module.sendTestAlert(
            botToken = "7123456789:AAH_validTokenExample123456789",
            chatId = "-1001928374655"
        )

        assertTrue(result.isSuccess)
        val info = result.getOrThrow()
        assertEquals("aurum_signal_bot", info.username)
        assertEquals(2, recordedRequests.size)
        assertTrue(recordedRequests[0].first.endsWith("/getMe"))
        assertTrue(recordedRequests[1].first.endsWith("/sendMessage"))
        val sentBody = recordedRequests[1].second
        assertTrue(sentBody.contains("\"chat_id\":\"-1001928374655\""))
        assertTrue(sentBody.contains("\"parse_mode\":\"HTML\""))
        assertTrue(sentBody.contains("@aurum_signal_bot"))
    }

    @Test
    fun `sendRiskAlert surfaces Telegram API rate limit errors cleanly`() = runTest {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val jsonPayload = """{"ok":false,"error_code":429,"description":"Too Many Requests","parameters":{"retry_after":12}}"""
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .body(jsonPayload.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val module = TelegramBotApiModule(client = client, baseUrl = "https://api.telegram.org")
        val res = module.sendRiskAlert(
            botToken = "7123456789:AAH_validTokenExample123456789",
            chatId = "987654321",
            alertTitle = "SPREAD GUARD ACTIVE",
            detail = "Spread exceeded threshold",
            dailyDrawdownPct = 1.2,
            maxDrawdownPct = 3.0
        )

        assertTrue(res.isFailure)
        assertEquals("Too Many Requests (retry after 12s)", res.exceptionOrNull()?.message)
    }

    @Test
    fun `sendMessage rejects non-JSON HTTP 200 captive portal or proxy HTML responses`() = runTest {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("<html><body>Captive Portal</body></html>".toResponseBody("text/html".toMediaType()))
                    .build()
            })
            .build()

        val module = TelegramBotApiModule(client = client, baseUrl = "https://api.telegram.org")
        val res = module.sendMessage(
            botToken = "7123456789:AAH_validTokenExample123456789",
            chatId = "987654321",
            htmlMessage = "Test"
        )
        assertTrue(res.isFailure)
    }
}
