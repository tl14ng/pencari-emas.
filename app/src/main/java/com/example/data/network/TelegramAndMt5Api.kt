package com.example.data.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class TelegramAndMt5Client {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    val telegram = TelegramBotApiModule(client)

    fun shutdown() {
        runCatching {
            client.dispatcher.cancelAll()
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    private fun parseValidBridgeBaseUrl(bridgeUrl: String): String? {
        val base = bridgeUrl.trim().trimEnd('/')
        if (base.isBlank()) return null
        val parsed = base.toHttpUrlOrNull() ?: return null
        return if (parsed.scheme.equals("https", ignoreCase = true) ||
            parsed.scheme.equals("http", ignoreCase = true)
        ) {
            parsed.toString().trimEnd('/')
        } else {
            null
        }
    }

    suspend fun sendTelegramAlert(
        botToken: String,
        chatId: String,
        message: String
    ): Result<String> = telegram.sendMessage(botToken, chatId, message).map {
        "Telegram alert delivered"
    }

    suspend fun pingMt5Bridge(
        bridgeUrl: String,
        apiSecret: String
    ): Result<Long> = withContext(Dispatchers.IO) {
        val base = parseValidBridgeBaseUrl(bridgeUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid http(s) MT5 Bridge URL."))
        try {
            val startNs = System.nanoTime()
            val builder = Request.Builder()
                .url("$base/health")
                .get()
            if (apiSecret.isNotBlank()) {
                builder.addHeader("Authorization", "Bearer ${apiSecret.trim()}")
            }
            client.newCall(builder.build()).execute().use { response ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                if (response.isSuccessful) {
                    Result.success(elapsedMs)
                } else {
                    Result.failure(IllegalStateException("MT5 Bridge HTTP ${response.code}"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun dispatchMt5Order(
        bridgeUrl: String,
        apiSecret: String,
        accountLogin: String,
        side: String,
        lotSize: Double,
        stopLoss: Double,
        takeProfit: Double
    ): Result<Pair<Double, Long>> = withContext(Dispatchers.IO) {
        val base = parseValidBridgeBaseUrl(bridgeUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid http(s) MT5 Bridge URL."))
        try {
            val startNs = System.nanoTime()
            val body = JSONObject().apply {
                put("symbol", "XAUUSD")
                put("login", accountLogin.trim())
                put("side", side)
                put("volume", lotSize)
                put("sl", stopLoss)
                put("tp", takeProfit)
                put("magic", 950024)
            }.toString()

            val builder = Request.Builder()
                .url("$base/orders")
                .post(body.toRequestBody(jsonMediaType))
            if (apiSecret.isNotBlank()) {
                builder.addHeader("Authorization", "Bearer ${apiSecret.trim()}")
            }
            client.newCall(builder.build()).execute().use { response ->
                val latency = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val fillPrice = runCatching { JSONObject(raw).optDouble("fillPrice", 0.0) }
                        .getOrDefault(0.0)
                        .let { if (it.isFinite()) it else 0.0 }
                    Result.success(fillPrice to latency)
                } else {
                    Result.failure(IllegalStateException("MT5 Order HTTP ${response.code}"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
