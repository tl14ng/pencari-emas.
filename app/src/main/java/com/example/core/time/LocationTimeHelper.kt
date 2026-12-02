package com.example.core.time

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.model.AppLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

data class LocationTimePreset(
    val id: String,
    val labelId: String,
    val labelEn: String
)

data class LocationTimeInfo(
    val mode: String = LocationTimeHelper.MODE_AUTO_LOCATION,
    val zoneId: String = TimeZone.getDefault().id,
    val shortLabel: String = LocationTimeHelper.shortZoneLabel(TimeZone.getDefault()),
    val offsetLabel: String = LocationTimeHelper.offsetLabel(TimeZone.getDefault()),
    val locationName: String = "",
    val isFromGpsLocation: Boolean = false
) {
    fun toTimeZone(): TimeZone = TimeZone.getTimeZone(zoneId)
}

object LocationTimeHelper {

    const val MODE_AUTO_LOCATION = "AUTO_LOCATION"
    const val MODE_FOLLOW_VPS = "FOLLOW_VPS"
    const val MODE_CUSTOM = "CUSTOM"

    val COMMON_ZONE_PRESETS = listOf(
        LocationTimePreset("Asia/Jakarta", "Jakarta (WIB)", "Jakarta (WIB)"),
        LocationTimePreset("Asia/Makassar", "Makassar / Bali (WITA)", "Makassar / Bali (WITA)"),
        LocationTimePreset("Asia/Jayapura", "Jayapura (WIT)", "Jayapura (WIT)"),
        LocationTimePreset("Asia/Singapore", "Singapura (SGT)", "Singapore (SGT)"),
        LocationTimePreset("Europe/London", "London (LDN)", "London (LDN)"),
        LocationTimePreset("America/New_York", "New York (NYC)", "New York (NYC)")
    )

    fun resolveZoneIdForVpsRegion(cloudServerRegion: String): String = when (cloudServerRegion.trim().uppercase()) {
        "LDN-LD4" -> "Europe/London"
        "NYC-NY4" -> "America/New_York"
        else -> "Asia/Singapore"
    }

    fun resolveZoneIdForCoordinates(
        latitude: Double,
        longitude: Double,
        fallbackZoneId: String = TimeZone.getDefault().id
    ): Pair<String, String> {
        if (!latitude.isFinite() || !longitude.isFinite()) {
            val tz = TimeZone.getTimeZone(fallbackZoneId)
            return tz.id to shortZoneLabel(tz)
        }

        // Indonesia archipelago bounds: WIB (UTC+7), WITA (UTC+8), WIT (UTC+9)
        if (latitude in -11.5..6.5 && longitude in 94.5..141.5) {
            // Check Singapore & West Malaysia enclave first around Malacca Strait / Johor / Singapore
            if (latitude in 1.15..1.50 && longitude in 103.55..104.10) {
                return "Asia/Singapore" to "Singapore"
            }
            if (latitude in 1.50..6.80 && longitude in 99.6..104.5) {
                return "Asia/Kuala_Lumpur" to "Malaysia"
            }
            return when {
                longitude < 115.0 -> "Asia/Jakarta" to "Indonesia Barat (WIB)"
                longitude <= 125.0 -> "Asia/Makassar" to "Indonesia Tengah (WITA)"
                else -> "Asia/Jayapura" to "Indonesia Timur (WIT)"
            }
        }

        // Major global trading hubs
        return when {
            latitude in 49.5..61.0 && longitude in -8.5..2.0 -> "Europe/London" to "United Kingdom"
            latitude in 24.0..48.0 && longitude in -88.0..-66.0 -> "America/New_York" to "US Eastern"
            latitude in 32.0..49.0 && longitude in -125.0..-114.0 -> "America/Los_Angeles" to "US Pacific"
            latitude in 30.0..46.0 && longitude in 129.0..146.0 -> "Asia/Tokyo" to "Japan"
            latitude in -44.0..-10.0 && longitude in 141.0..154.5 -> "Australia/Sydney" to "Australia East"
            latitude in 22.0..26.5 && longitude in 51.0..56.5 -> "Asia/Dubai" to "UAE"
            else -> {
                val expectedOffsetHours = (longitude / 15.0).roundToInt().coerceIn(-12, 14)
                val fallbackTz = TimeZone.getTimeZone(fallbackZoneId)
                val fallbackOffsetHours = (fallbackTz.rawOffset / 3_600_000.0).roundToInt()
                if (abs(fallbackOffsetHours - expectedOffsetHours) <= 1) {
                    fallbackTz.id to fallbackTz.id.substringAfterLast('/').replace('_', ' ')
                } else {
                    val gmtId = when {
                        expectedOffsetHours == 0 -> "UTC"
                        expectedOffsetHours > 0 -> "GMT+$expectedOffsetHours"
                        else -> "GMT$expectedOffsetHours"
                    }
                    gmtId to gmtId
                }
            }
        }
    }

    fun resolveLocationTimeInfo(
        mode: String,
        customZoneId: String,
        detectedZoneId: String,
        detectedLocationName: String,
        cloudServerRegion: String,
        systemTimeZone: TimeZone = TimeZone.getDefault(),
        language: AppLanguage = AppLanguage.INDONESIAN
    ): LocationTimeInfo {
        val cleanMode = when (mode) {
            MODE_FOLLOW_VPS, MODE_CUSTOM, MODE_AUTO_LOCATION -> mode
            else -> MODE_AUTO_LOCATION
        }
        val (resolvedZoneId, locationLabel, fromGps) = when (cleanMode) {
            MODE_FOLLOW_VPS -> {
                val vpsZone = resolveZoneIdForVpsRegion(cloudServerRegion)
                Triple(vpsZone, "VPS $cloudServerRegion", false)
            }
            MODE_CUSTOM -> {
                val chosen = customZoneId.takeIf { it.isNotBlank() } ?: systemTimeZone.id
                Triple(chosen, displayLocationName(TimeZone.getTimeZone(chosen), language), false)
            }
            else -> {
                if (detectedZoneId.isNotBlank()) {
                    val tz = TimeZone.getTimeZone(detectedZoneId)
                    val place = detectedLocationName.ifBlank { displayLocationName(tz, language) }
                    Triple(tz.id, place, true)
                } else {
                    Triple(systemTimeZone.id, displayLocationName(systemTimeZone, language), false)
                }
            }
        }

        val tz = TimeZone.getTimeZone(resolvedZoneId)
        return LocationTimeInfo(
            mode = cleanMode,
            zoneId = tz.id,
            shortLabel = shortZoneLabel(tz),
            offsetLabel = offsetLabel(tz),
            locationName = locationLabel,
            isFromGpsLocation = fromGps
        )
    }

    fun shortZoneLabel(tz: TimeZone, date: Date = Date()): String {
        return when (tz.id) {
            "Asia/Jakarta", "Asia/Pontianak" -> "WIB"
            "Asia/Makassar", "Asia/Ujung_Pandang" -> "WITA"
            "Asia/Jayapura" -> "WIT"
            "Asia/Singapore" -> "SGT"
            "Asia/Kuala_Lumpur", "Asia/Kuching" -> "MYT"
            "Asia/Tokyo" -> "JST"
            "Asia/Dubai" -> "GST"
            "Europe/London" -> if (tz.inDaylightTime(date)) "BST" else "GMT"
            "America/New_York" -> if (tz.inDaylightTime(date)) "EDT" else "EST"
            "America/Los_Angeles" -> if (tz.inDaylightTime(date)) "PDT" else "PST"
            else -> {
                val raw = tz.getDisplayName(tz.inDaylightTime(date), TimeZone.SHORT, Locale.US)
                if (raw.startsWith("GMT") && raw.length > 3) raw.replace("GMT", "UTC") else raw
            }
        }
    }

    fun offsetLabel(tz: TimeZone, nowMs: Long = System.currentTimeMillis()): String {
        val offsetMs = tz.getOffset(nowMs)
        val sign = if (offsetMs >= 0) "+" else "-"
        val totalMinutes = abs(offsetMs) / 60_000
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return String.format(Locale.US, "UTC%s%02d:%02d", sign, hours, mins)
    }

    fun displayLocationName(tz: TimeZone, language: AppLanguage): String {
        return when (tz.id) {
            "Asia/Jakarta", "Asia/Pontianak" -> if (language == AppLanguage.INDONESIAN) "Jakarta (WIB)" else "Jakarta (WIB)"
            "Asia/Makassar", "Asia/Ujung_Pandang" -> "Makassar (WITA)"
            "Asia/Jayapura" -> "Jayapura (WIT)"
            "Asia/Singapore" -> if (language == AppLanguage.INDONESIAN) "Singapura (SGT)" else "Singapore (SGT)"
            "Europe/London" -> "London (UK)"
            "America/New_York" -> "New York (US)"
            "America/Los_Angeles" -> "Los Angeles (US)"
            else -> tz.id.substringAfterLast('/').replace('_', ' ')
        }
    }

    private val formatterCache = ThreadLocal.withInitial { HashMap<String, SimpleDateFormat>(4) }

    private fun formatWithZone(pattern: String, date: Date, timeZone: TimeZone): String {
        val locale = Locale.getDefault()
        val key = "$pattern|${locale.toLanguageTag()}"
        val cache = formatterCache.get() ?: HashMap<String, SimpleDateFormat>(4).also { formatterCache.set(it) }
        val sdf = cache.getOrPut(key) { SimpleDateFormat(pattern, locale) }
        if (sdf.timeZone.id != timeZone.id) {
            sdf.timeZone = timeZone
        }
        return sdf.format(date)
    }

    fun formatClock(timeZone: TimeZone, nowMs: Long = System.currentTimeMillis()): String {
        return formatWithZone("HH:mm:ss", Date(nowMs), timeZone)
    }

    fun formatTimestamp(date: Date, timeZone: TimeZone): String {
        return formatWithZone("HH:mm:ss • dd MMM", date, timeZone)
    }

    fun hasLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun resolveFromDeviceLocation(context: Context): Pair<String, String>? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var bestLocation: Location? = null
        for (provider in providers) {
            val loc = runCatching {
                if (lm.isProviderEnabled(provider)) lm.getLastKnownLocation(provider) else null
            }.getOrNull() ?: runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
            if (loc != null && (bestLocation == null || loc.time > bestLocation.time)) {
                bestLocation = loc
            }
        }
        val location = bestLocation ?: return null
        val (zoneId, defaultLabel) = resolveZoneIdForCoordinates(location.latitude, location.longitude)

        var placeName = defaultLabel
        if (Geocoder.isPresent()) {
            runCatching {
                val geocoder = Geocoder(context, Locale.getDefault())
                val first = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val resolvedAddress = java.util.concurrent.atomic.AtomicReference<android.location.Address?>(null)
                    val latch = CountDownLatch(1)
                    geocoder.getFromLocation(location.latitude, location.longitude, 1) { addresses ->
                        resolvedAddress.set(addresses.firstOrNull())
                        latch.countDown()
                    }
                    latch.await(1500L, TimeUnit.MILLISECONDS)
                    resolvedAddress.get()
                } else {
                    geocoder.getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
                }
                val city = first?.locality ?: first?.subAdminArea ?: first?.adminArea
                val country = first?.countryName
                placeName = listOfNotNull(city, country).joinToString(", ").ifBlank { defaultLabel }
            }
        }
        return zoneId to placeName
    }
}
