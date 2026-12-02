package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.model.AiStrategy
import com.example.data.model.BacktestRun
import com.example.data.model.BotConfig
import com.example.data.model.TradeLog
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

internal fun isTransientFirestoreError(error: Throwable): Boolean {
    val fsErr = generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull() ?: return false
    return when (fsErr.code) {
        FirebaseFirestoreException.Code.UNAVAILABLE,
        FirebaseFirestoreException.Code.ABORTED,
        FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
        FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED,
        FirebaseFirestoreException.Code.UNKNOWN -> true
        else -> false
    }
}

class TradingRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun <T> Flow<T>.retryTransient(userId: String): Flow<T> = retryWhen { cause, attempt ->
        if (attempt < 5L &&
            auth.currentUser?.uid == userId &&
            isTransientFirestoreError(cause)
        ) {
            val backoffMs = (2000L shl attempt.toInt().coerceAtMost(4)).coerceAtMost(30_000L)
            Log.w("TradingRepository", "Transient Firestore error, retrying in ${backoffMs}ms (attempt ${attempt + 1})", cause)
            delay(backoffMs)
            true
        } else {
            false
        }
    }

    fun observeBotConfig(userId: String): Flow<BotConfig> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val docRef = db.collection("users").document(userId).collection("bot_config").document("primary")
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    snapshot.toObject(BotConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?: BotConfig(userId = userId)
                }
                .retryTransient(userId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
                    }
                    throw error
                }
        )
    }

    fun observeTradeLogs(userId: String): Flow<List<TradeLog>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val colRef = db.collection("users").document(userId).collection("trade_logs")
        emitAll(
            colRef.orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(TradeLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .retryTransient(userId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, colRef.path)
                    }
                    throw error
                }
        )
    }

    fun observeBacktests(userId: String): Flow<List<BacktestRun>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val colRef = db.collection("users").document(userId).collection("backtests")
        emitAll(
            colRef.orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(20)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(BacktestRun::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .retryTransient(userId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, colRef.path)
                    }
                    throw error
                }
        )
    }

    fun observeAiStrategies(userId: String): Flow<List<AiStrategy>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val colRef = db.collection("users").document(userId).collection("ai_strategies")
        emitAll(
            colRef.orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(15)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(AiStrategy::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .retryTransient(userId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, colRef.path)
                    }
                    throw error
                }
        )
    }

    private suspend fun <T> withTransientWriteRetry(uid: String, operation: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                if (auth.currentUser?.uid != uid) {
                    throw IllegalStateException("Authenticated session changed during Firestore write.")
                }
                return operation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (attempt < 3 && auth.currentUser?.uid == uid && isTransientFirestoreError(e)) {
                    val backoffMs = 1000L shl attempt
                    attempt++
                    Log.w("TradingRepository", "Transient Firestore write error, retrying in ${backoffMs}ms (attempt $attempt)", e)
                    delay(backoffMs)
                } else {
                    throw e
                }
            }
        }
    }

    suspend fun fetchBotConfigOnce(userId: String): Result<BotConfig> {
        var docPath = "users/$userId/bot_config/primary"
        return try {
            val uid = requireUserId()
            require(uid == userId) { "User ID mismatch for background config fetch" }
            val docRef = db.collection("users").document(userId).collection("bot_config").document("primary")
            docPath = docRef.path
            val snapshot = withTransientWriteRetry(uid) { docRef.get().await() }
            val config = snapshot.toObject(BotConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: BotConfig(userId = userId)
            Result.success(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun fetchTradeLogsOnce(userId: String, limitCount: Long = 100L): Result<List<TradeLog>> {
        var colPath = "users/$userId/trade_logs"
        return try {
            val uid = requireUserId()
            require(uid == userId) { "User ID mismatch for background logs fetch" }
            val colRef = db.collection("users").document(userId).collection("trade_logs")
            colPath = colRef.path
            val snapshot = withTransientWriteRetry(uid) {
                colRef.orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(limitCount)
                    .get()
                    .await()
            }
            val logs = snapshot.toObjects(TradeLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            Result.success(logs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, colPath)
            Result.failure(e)
        }
    }

    suspend fun saveBotConfig(config: BotConfig): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bot_config/primary"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("bot_config").document("primary")
            docPath = docRef.path
            withTransientWriteRetry(uid) {
                try {
                    docRef.update(config.toUpdateMap(uid)).await()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    val fsErr = generateSequence<Throwable>(e) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr?.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                        docRef.set(config.toCreateMap(uid)).await()
                    } else {
                        throw e
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addTradeLog(trade: TradeLog): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/trade_logs"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("trade_logs").document()
            docPath = docRef.path
            val payload = trade.toCreateMap(uid)
            withTransientWriteRetry(uid) {
                docRef.set(payload).await()
            }
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markTradeTelegramNotified(tradeId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/trade_logs/$tradeId"
        return try {
            val uid = requireUserId()
            if (tradeId.isBlank()) return Result.success(Unit)
            val docRef = db.collection("users").document(uid).collection("trade_logs").document(tradeId)
            docPath = docRef.path
            withTransientWriteRetry(uid) {
                docRef.update(
                    mapOf(
                        "telegramNotified" to true,
                        "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveBacktestRun(run: BacktestRun): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/backtests"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("backtests").document()
            docPath = docRef.path
            val payload = run.toCreateMap(uid)
            withTransientWriteRetry(uid) {
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveAiStrategy(strategy: AiStrategy): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/ai_strategies"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("ai_strategies").document()
            docPath = docRef.path
            val payload = strategy.toCreateMap(uid)
            withTransientWriteRetry(uid) {
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }
}
