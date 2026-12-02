package com.example.data.network

import com.example.core.time.LocationTimeHelper
import com.example.data.model.ActiveTradePosition
import com.example.data.model.TradeLog
import com.example.data.model.formatSignedUsd
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class TelegramBotInfo(
    val id: Long,
    val username: String,
    val firstName: String
)

sealed interface TelegramConnectionState {
    data object Idle : TelegramConnectionState
    data object Verifying : TelegramConnectionState
    data class Verified(val botInfo: TelegramBotInfo) : TelegramConnectionState
    data class Error(val message: String) : TelegramConnectionState
}

@JsonClass(generateAdapter = true)
internal data class TelegramSendMessageRequest(
    @Json(name = "chat_id") val chatId: String,
    @Json(name = "text") val text: String,
    @Json(name = "parse_mode") val parseMode: String = "HTML",
    @Json(name = "disable_web_page_preview") val disableWebPagePreview: Boolean = true
)

@JsonClass(generateAdapter = true)
internal data class TelegramGetMeResultJson(
    @Json(name = "id") val id: Long = 0L,
    @Json(name = "username") val username: String = "aurum_bot",
    @Json(name = "first_name") val firstName: String = "AurumScalp Bot"
)

@JsonClass(generateAdapter = true)
internal data class TelegramErrorParamsJson(
    @Json(name = "retry_after") val retryAfter: Int? = null
)

@JsonClass(generateAdapter = true)
internal data class TelegramGetMeResponseJson(
    @Json(name = "ok") val ok: Boolean = false,
    @Json(name = "result") val result: TelegramGetMeResultJson? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "parameters") val parameters: TelegramErrorParamsJson? = null
)

@JsonClass(generateAdapter = true)
internal data class TelegramBasicResponseJson(
    @Json(name = "ok") val ok: Boolean = false,
    @Json(name = "description") val description: String? = null,
    @Json(name = "parameters") val parameters: TelegramErrorParamsJson? = null
)

object TelegramPayloadFormatter {

    private val botTokenRegex = Regex("^\\d{5,16}:[A-Za-z0-9_-]{20,}$")
    private val chatIdRegex = Regex("^(-?\\d{5,20}|@[A-Za-z0-9_]{5,})$")

    fun isValidBotTokenFormat(token: String): Boolean =
        botTokenRegex.matches(token.trim())

    fun isValidChatIdFormat(chatId: String): Boolean =
        chatIdRegex.matches(chatId.trim())

    fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    fun formatTradeOpenedMessage(
        position: ActiveTradePosition,
        region: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val sideEmoji = if (position.side == "BUY") "🟢" else "🔴"
        val strategy = escapeHtml(position.strategyTag.ifBlank { "VWAP_EMA_SCALP" })
        val cleanRegion = escapeHtml(region.ifBlank { "SG-LOW-LATENCY" })
        val localClock = "${LocationTimeHelper.formatClock(timeZone, position.openedAtMs)} ${LocationTimeHelper.shortZoneLabel(timeZone, Date(position.openedAtMs))}"
        return buildString {
            append("$sideEmoji <b>AurumScalp • ORDER EXECUTED</b>\n")
            append("Pair: <b>${escapeHtml(position.symbol)}</b> • <code>${escapeHtml(position.side)}</code>\n")
            append("Entry: <b>${formatPrice(position.entryPrice)}</b> | Lot: <b>${formatLot(position.lotSize)}</b>\n")
            append("SL: <code>${formatPrice(position.stopLoss)}</code> | TP: <code>${formatPrice(position.takeProfit)}</code>\n")
            append("Time: <code>${escapeHtml(localClock)}</code>\n")
            append("Strategy: $strategy • VPS: $cleanRegion")
        }
    }

    fun formatTradeClosedMessage(
        trade: TradeLog,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val resultBadge = if (trade.win) "✅" else "❌"
        val formattedPnl = formatSignedUsd(trade.profitUsd)
        val strategy = escapeHtml(trade.strategyTag.ifBlank { "VWAP_EMA_SCALP" })
        val source = escapeHtml(trade.executionSource.ifBlank { "QUANT_ENGINE" })
        val closedDate = trade.createdAt?.toDate() ?: Date()
        val localClock = "${LocationTimeHelper.formatTimestamp(closedDate, timeZone)} ${LocationTimeHelper.shortZoneLabel(timeZone, closedDate)}"
        return buildString {
            append("$resultBadge <b>AurumScalp • TRADE SETTLED</b>\n")
            append("Pair: <b>${escapeHtml(trade.symbol)}</b> • <code>${escapeHtml(trade.side)}</code>\n")
            append("Entry: <b>${formatPrice(trade.entryPrice)}</b> → Exit: <b>${formatPrice(trade.exitPrice)}</b>\n")
            append("Lot: ${formatLot(trade.lotSize)} | Pips: ${String.format(Locale.US, "%.1f", trade.pips)}\n")
            append("PnL: <b>${escapeHtml(formattedPnl)}</b> (${trade.executionLatencyMs}ms)\n")
            append("Time: <code>${escapeHtml(localClock)}</code>\n")
            append("Strategy: $strategy • Source: $source")
        }
    }

    fun formatRiskAlertMessage(
        alertTitle: String,
        detail: String,
        dailyDrawdownPct: Double,
        maxDrawdownPct: Double
    ): String {
        return buildString {
            append("⚠️ <b>AurumScalp • RISK ALERT</b>\n")
            append("<b>${escapeHtml(alertTitle)}</b>\n")
            append("${escapeHtml(detail)}\n")
            append(
                "Daily Drawdown: <b>${String.format(Locale.US, "%.2f", dailyDrawdownPct)}%</b> / " +
                    "${String.format(Locale.US, "%.1f", maxDrawdownPct)}% limit"
            )
        }
    }

    fun formatTestMessage(botUsername: String?): String {
        val botLabel = botUsername?.takeIf { it.isNotBlank() }?.let { " (@${escapeHtml(it)})" }.orEmpty()
        return buildString {
            append("✅ <b>AurumScalp MT5 Terminal$botLabel</b>\n")
            append("Telegram real-time push notifications verified.\n")
            append("• Trade executions (Open &amp; Settled)\n")
            append("• Risk Guard &amp; Spread Guard alerts")
        }
    }

    private fun formatPrice(price: Double): String =
        String.format(Locale.US, "%.2f", price)

    private fun formatLot(lot: Double): String =
        String.format(Locale.US, "%.2f", lot)
}

class TelegramBotApiModule(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = "https://api.telegram.org"
) {
    private val cleanBaseUrl = baseUrl.trim().trimEnd('/')

    suspend fun getMe(botToken: String): Result<TelegramBotInfo> = withContext(Dispatchers.IO) {
        val cleanToken = botToken.trim()
        if (cleanToken.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Telegram Bot Token is required."))
        }
        if (cleanToken.any { it.isWhitespace() } || !TelegramPayloadFormatter.isValidBotTokenFormat(cleanToken)) {
            return@withContext Result.failure(
                IllegalArgumentException("Invalid Telegram Bot Token format (expected 123456789:ABC...).")
            )
        }
        val targetUrl = "$cleanBaseUrl/bot$cleanToken/getMe".toHttpUrlOrNull()
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid Telegram Bot Token URL."))
        try {
            val request = Request.Builder()
                .url(targetUrl)
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                val parsed = runCatching { getMeRespAdapter.fromJson(bodyStr) }.getOrNull()
                if (response.isSuccessful && parsed?.ok == true) {
                    val resObj = parsed.result
                        ?: return@withContext Result.failure(IllegalStateException("Empty Telegram bot metadata."))
                    Result.success(
                        TelegramBotInfo(
                            id = resObj.id,
                            username = resObj.username,
                            firstName = resObj.firstName
                        )
                    )
                } else {
                    Result.failure(
                        IllegalStateException(
                            extractTelegramError(response.code, parsed?.description, parsed?.parameters?.retryAfter)
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendMessage(
        botToken: String,
        chatId: String,
        htmlMessage: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanToken = botToken.trim()
        val cleanChatId = chatId.trim()
        if (cleanToken.isBlank() || cleanChatId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Telegram Bot Token & Chat ID are required."))
        }
        if (cleanToken.any { it.isWhitespace() }) {
            return@withContext Result.failure(IllegalArgumentException("Telegram Bot Token contains invalid whitespace."))
        }
        if (!TelegramPayloadFormatter.isValidBotTokenFormat(cleanToken)) {
            return@withContext Result.failure(
                IllegalArgumentException("Invalid Telegram Bot Token format (expected 123456789:ABC...).")
            )
        }
        if (!TelegramPayloadFormatter.isValidChatIdFormat(cleanChatId)) {
            return@withContext Result.failure(
                IllegalArgumentException("Invalid Telegram Chat ID (expected numeric ID or @username).")
            )
        }
        val targetUrl = "$cleanBaseUrl/bot$cleanToken/sendMessage".toHttpUrlOrNull()
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid Telegram Bot Token URL."))
        try {
            val payload = sendMsgReqAdapter.toJson(
                TelegramSendMessageRequest(
                    chatId = cleanChatId,
                    text = htmlMessage
                )
            )

            val request = Request.Builder()
                .url(targetUrl)
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                val parsed = runCatching { basicRespAdapter.fromJson(bodyStr) }.getOrNull()
                if (response.isSuccessful && parsed?.ok == true) {
                    Result.success(Unit)
                } else {
                    Result.failure(
                        IllegalStateException(
                            extractTelegramError(response.code, parsed?.description, parsed?.parameters?.retryAfter)
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendTestAlert(
        botToken: String,
        chatId: String
    ): Result<TelegramBotInfo> {
        val botInfo = getMe(botToken).getOrElse { return Result.failure(it) }
        val message = TelegramPayloadFormatter.formatTestMessage(botInfo.username)
        return sendMessage(botToken, chatId, message).map { botInfo }
    }

    suspend fun sendTradeOpenedAlert(
        botToken: String,
        chatId: String,
        position: ActiveTradePosition,
        region: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Result<Unit> = sendMessage(
        botToken = botToken,
        chatId = chatId,
        htmlMessage = TelegramPayloadFormatter.formatTradeOpenedMessage(position, region, timeZone)
    )

    suspend fun sendTradeClosedAlert(
        botToken: String,
        chatId: String,
        trade: TradeLog,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Result<Unit> = sendMessage(
        botToken = botToken,
        chatId = chatId,
        htmlMessage = TelegramPayloadFormatter.formatTradeClosedMessage(trade, timeZone)
    )

    suspend fun sendRiskAlert(
        botToken: String,
        chatId: String,
        alertTitle: String,
        detail: String,
        dailyDrawdownPct: Double,
        maxDrawdownPct: Double
    ): Result<Unit> = sendMessage(
        botToken = botToken,
        chatId = chatId,
        htmlMessage = TelegramPayloadFormatter.formatRiskAlertMessage(
            alertTitle = alertTitle,
            detail = detail,
            dailyDrawdownPct = dailyDrawdownPct,
            maxDrawdownPct = maxDrawdownPct
        )
    )

    private fun extractTelegramError(httpCode: Int, description: String?, retryAfter: Int?): String {
        val desc = description?.takeIf { it.isNotBlank() }
        val retry = retryAfter ?: 0
        return when {
            retry > 0 && desc != null -> "$desc (retry after ${retry}s)"
            desc != null -> desc
            else -> "Telegram HTTP $httpCode"
        }
    }

    companion object {
        private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        private val sharedMoshi = Moshi.Builder().build()
        private val sendMsgReqAdapter = sharedMoshi.adapter(TelegramSendMessageRequest::class.java)
        private val getMeRespAdapter = sharedMoshi.adapter(TelegramGetMeResponseJson::class.java)
        private val basicRespAdapter = sharedMoshi.adapter(TelegramBasicResponseJson::class.java)

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .build()
    }
}
