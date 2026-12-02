package com.example

import com.example.core.time.LocationTimeHelper
import com.example.data.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date
import java.util.TimeZone

class LocationTimeHelperTest {

    @Test
    fun resolveZoneIdForCoordinates_mapsIndonesianRegionsAccurately() {
        val jakarta = LocationTimeHelper.resolveZoneIdForCoordinates(-6.20, 106.84)
        assertEquals("Asia/Jakarta", jakarta.first)

        val makassar = LocationTimeHelper.resolveZoneIdForCoordinates(-5.14, 119.43)
        assertEquals("Asia/Makassar", makassar.first)

        val jayapura = LocationTimeHelper.resolveZoneIdForCoordinates(-2.54, 140.70)
        assertEquals("Asia/Jayapura", jayapura.first)
    }

    @Test
    fun resolveZoneIdForCoordinates_mapsGlobalHubsAccurately() {
        val singapore = LocationTimeHelper.resolveZoneIdForCoordinates(1.35, 103.82)
        assertEquals("Asia/Singapore", singapore.first)

        val london = LocationTimeHelper.resolveZoneIdForCoordinates(51.50, -0.12)
        assertEquals("Europe/London", london.first)

        val nyc = LocationTimeHelper.resolveZoneIdForCoordinates(40.71, -74.00)
        assertEquals("America/New_York", nyc.first)

        val la = LocationTimeHelper.resolveZoneIdForCoordinates(34.05, -118.24)
        assertEquals("America/Los_Angeles", la.first)
    }

    @Test
    fun resolveZoneIdForVpsRegion_mapsCloudServers() {
        assertEquals("Asia/Singapore", LocationTimeHelper.resolveZoneIdForVpsRegion("SG-LOW-LATENCY"))
        assertEquals("Europe/London", LocationTimeHelper.resolveZoneIdForVpsRegion("LDN-LD4"))
        assertEquals("America/New_York", LocationTimeHelper.resolveZoneIdForVpsRegion("NYC-NY4"))
    }

    @Test
    fun resolveLocationTimeInfo_respectsModePrecedence() {
        val systemTz = TimeZone.getTimeZone("Asia/Jakarta")

        val custom = LocationTimeHelper.resolveLocationTimeInfo(
            mode = LocationTimeHelper.MODE_CUSTOM,
            customZoneId = "Asia/Jayapura",
            detectedZoneId = "Asia/Makassar",
            detectedLocationName = "Makassar",
            cloudServerRegion = "SG-LOW-LATENCY",
            systemTimeZone = systemTz,
            language = AppLanguage.INDONESIAN
        )
        assertEquals("Asia/Jayapura", custom.zoneId)
        assertEquals("WIT", custom.shortLabel)
        assertFalse(custom.isFromGpsLocation)

        val vps = LocationTimeHelper.resolveLocationTimeInfo(
            mode = LocationTimeHelper.MODE_FOLLOW_VPS,
            customZoneId = "Asia/Jayapura",
            detectedZoneId = "Asia/Makassar",
            detectedLocationName = "Makassar",
            cloudServerRegion = "LDN-LD4",
            systemTimeZone = systemTz,
            language = AppLanguage.INDONESIAN
        )
        assertEquals("Europe/London", vps.zoneId)
        assertTrue(vps.locationName.contains("LDN-LD4"))

        val autoWithDetected = LocationTimeHelper.resolveLocationTimeInfo(
            mode = LocationTimeHelper.MODE_AUTO_LOCATION,
            customZoneId = "",
            detectedZoneId = "Asia/Makassar",
            detectedLocationName = "Denpasar, Indonesia",
            cloudServerRegion = "SG-LOW-LATENCY",
            systemTimeZone = systemTz,
            language = AppLanguage.INDONESIAN
        )
        assertEquals("Asia/Makassar", autoWithDetected.zoneId)
        assertEquals("WITA", autoWithDetected.shortLabel)
        assertEquals("Denpasar, Indonesia", autoWithDetected.locationName)
        assertTrue(autoWithDetected.isFromGpsLocation)

        val autoFallback = LocationTimeHelper.resolveLocationTimeInfo(
            mode = LocationTimeHelper.MODE_AUTO_LOCATION,
            customZoneId = "",
            detectedZoneId = "",
            detectedLocationName = "",
            cloudServerRegion = "SG-LOW-LATENCY",
            systemTimeZone = systemTz,
            language = AppLanguage.INDONESIAN
        )
        assertEquals("Asia/Jakarta", autoFallback.zoneId)
        assertEquals("WIB", autoFallback.shortLabel)
        assertFalse(autoFallback.isFromGpsLocation)
    }

    @Test
    fun shortZoneLabelAndTimestampFormatting_shiftHoursByTimezone() {
        assertEquals("WIB", LocationTimeHelper.shortZoneLabel(TimeZone.getTimeZone("Asia/Jakarta")))
        assertEquals("WITA", LocationTimeHelper.shortZoneLabel(TimeZone.getTimeZone("Asia/Makassar")))
        assertEquals("WIT", LocationTimeHelper.shortZoneLabel(TimeZone.getTimeZone("Asia/Jayapura")))
        assertEquals("SGT", LocationTimeHelper.shortZoneLabel(TimeZone.getTimeZone("Asia/Singapore")))

        // 2026-01-15T00:00:00Z -> Jakarta (UTC+7) = 07:00:00, Jayapura (UTC+9) = 09:00:00
        val fixedUtc = Date(1768435200000L)
        val jakartaStamp = LocationTimeHelper.formatTimestamp(fixedUtc, TimeZone.getTimeZone("Asia/Jakarta"))
        val jayapuraStamp = LocationTimeHelper.formatTimestamp(fixedUtc, TimeZone.getTimeZone("Asia/Jayapura"))
        assertTrue(jakartaStamp.startsWith("07:00:00"))
        assertTrue(jayapuraStamp.startsWith("09:00:00"))
    }
}
