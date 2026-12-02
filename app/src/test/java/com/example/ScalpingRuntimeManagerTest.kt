package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.core.service.ScalpingBotForegroundService
import com.example.core.service.ScalpingKeepAliveWorker
import com.example.core.service.ScalpingRuntimeManager
import com.example.data.model.ActiveTradePosition
import com.example.data.model.TradeLog
import com.example.data.repository.isTransientFirestoreError
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScalpingRuntimeManagerTest {

    @After
    fun tearDown() {
        ScalpingRuntimeManager.stopSession()
    }

    @Test
    fun `foreground service and application are registered with dataSync type and valid Firebase config`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(context is AurumScalpApplication)

        val component = ComponentName(context, ScalpingBotForegroundService::class.java)
        val serviceInfo = context.packageManager.getServiceInfo(component, 0)

        assertFalse(serviceInfo.exported)
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            serviceInfo.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )

        val webClientId = context.getString(R.string.default_web_client_id)
        val databaseId = context.getString(R.string.firestore_database_id)
        val projectId = context.getString(R.string.project_id)
        val googleAppId = context.getString(R.string.google_app_id)
        val googleApiKey = context.getString(R.string.google_api_key)
        assertTrue(webClientId.endsWith(".apps.googleusercontent.com"))
        assertTrue(databaseId.isNotBlank())
        assertTrue(projectId.isNotBlank() && projectId != "remixed-project-id" && !projectId.contains("placeholder", ignoreCase = true))
        assertTrue(googleAppId.startsWith("1:") && googleAppId.contains(":android:"))
        assertTrue(googleApiKey.startsWith("AIza"))
    }

    @Test
    fun `workmanager watchdog schedules and cancels cleanly without leaks`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        val wm = WorkManager.getInstance(context)

        ScalpingKeepAliveWorker.schedulePeriodic(context)
        assertTrue(ScalpingKeepAliveWorker.isWatchdogScheduled.value)
        val scheduledInfos = wm.getWorkInfosForUniqueWork(ScalpingKeepAliveWorker.UNIQUE_PERIODIC_NAME).get()
        assertEquals(1, scheduledInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, scheduledInfos.first().state)

        ScalpingKeepAliveWorker.cancelAll(context)
        assertFalse(ScalpingKeepAliveWorker.isWatchdogScheduled.value)
        val cancelledInfos = wm.getWorkInfosForUniqueWork(ScalpingKeepAliveWorker.UNIQUE_PERIODIC_NAME).get()
        assertTrue(cancelledInfos.all { it.state == WorkInfo.State.CANCELLED })

        val worker = TestListenableWorkerBuilder<ScalpingKeepAliveWorker>(context).build()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `isTransientFirestoreError classifies retryable vs fatal codes accurately`() {
        val unavailable = FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE)
        val deadline = FirebaseFirestoreException("timeout", FirebaseFirestoreException.Code.DEADLINE_EXCEEDED)
        val aborted = FirebaseFirestoreException("aborted", FirebaseFirestoreException.Code.ABORTED)
        val wrappedUnavailable = RuntimeException("wrapped", unavailable)
        val permissionDenied = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        val unauthenticated = FirebaseFirestoreException("unauth", FirebaseFirestoreException.Code.UNAUTHENTICATED)

        assertTrue(isTransientFirestoreError(unavailable))
        assertTrue(isTransientFirestoreError(deadline))
        assertTrue(isTransientFirestoreError(aborted))
        assertTrue(isTransientFirestoreError(wrappedUnavailable))

        assertFalse(isTransientFirestoreError(permissionDenied))
        assertFalse(isTransientFirestoreError(unauthenticated))
        assertFalse(isTransientFirestoreError(IllegalStateException("local failure")))
    }

    @Test
    fun `active positions cap and drawdown math stay consistent`() {
        ScalpingRuntimeManager.stopSession()
        val samplePos: (String) -> ActiveTradePosition = { id ->
            ActiveTradePosition(
                id = id,
                side = "BUY",
                entryPrice = 2650.0,
                lotSize = 0.05,
                stopLoss = 2648.0,
                takeProfit = 2653.0,
                strategyTag = "Test"
            )
        }

        assertTrue(ScalpingRuntimeManager.tryInsertOpenedPosition(samplePos("p1")))
        assertTrue(ScalpingRuntimeManager.tryInsertOpenedPosition(samplePos("p2")))
        assertTrue(ScalpingRuntimeManager.tryInsertOpenedPosition(samplePos("p3")))
        assertFalse(ScalpingRuntimeManager.tryInsertOpenedPosition(samplePos("p4")))
        assertEquals(3, ScalpingRuntimeManager.activePositions.value.size)

        val removed = ScalpingRuntimeManager.removeActivePosition("p2")
        assertNotNull(removed)
        assertEquals("p2", removed?.id)
        assertEquals(2, ScalpingRuntimeManager.activePositions.value.size)
        assertNull(ScalpingRuntimeManager.removeActivePosition("nonexistent"))

        val nowSec = System.currentTimeMillis() / 1000L
        val logs = listOf(
            TradeLog(id = "t1", profitUsd = -200.0, win = false, createdAt = Timestamp(nowSec, 0)),
            TradeLog(id = "t2", profitUsd = 50.0, win = true, createdAt = Timestamp(nowSec, 0))
        )
        val dd = ScalpingRuntimeManager.computeDailyDrawdownPct(logs, TimeZone.getTimeZone("UTC"))
        assertEquals(2.0, dd, 0.05)
        assertEquals(9850.0, ScalpingRuntimeManager.currentBalanceUsd(logs), 0.01)
    }
}
