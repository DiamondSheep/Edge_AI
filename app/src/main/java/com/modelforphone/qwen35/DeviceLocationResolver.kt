package com.modelforphone.qwen35

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.math.roundToInt

class DeviceLocationResolver(private val context: Context) {
    data class Snapshot(
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float?,
        val placeName: String?,
        val resolvedAtMillis: Long,
    ) {
        fun toSystemPrompt(): String {
            val place = placeName?.takeIf { it.isNotBlank() }
                ?: "未能反查具体地名，仅取得经纬度"
            val accuracy = accuracyMeters
                ?.takeIf { it.isFinite() && it >= 0f }
                ?.let { "约 ±${it.roundToInt()} 米" }
                ?: "未知"
            return buildString {
                append("以下为当前 Android 设备提供的实时位置上下文，可能不是用户正在讨论的地点。")
                append("设备所在地：")
                append(place)
                append("；纬度 ")
                append(String.format(Locale.US, "%.5f", latitude))
                append("，经度 ")
                append(String.format(Locale.US, "%.5f", longitude))
                append("，定位精度")
                append(accuracy)
                append("。回答所在城市、地点或本地性问题时请据此表述，不要编造未提供的位置信息。")
            }
        }
    }

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { command -> mainHandler.post(command) }
    private val resolveMutex = Mutex()

    @Volatile
    private var cachedSnapshot: Snapshot? = null

    fun hasAnyPermission(): Boolean = hasFinePermission() || hasCoarsePermission()

    private fun hasFinePermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasCoarsePermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun resolve(forceRefresh: Boolean = false): Snapshot? = resolveMutex.withLock {
        if (!hasAnyPermission()) {
            cachedSnapshot = null
            return@withLock null
        }

        val now = System.currentTimeMillis()
        val cached = cachedSnapshot
        if (!forceRefresh && cached != null && now - cached.resolvedAtMillis <= CACHE_MAX_AGE_MS) {
            return@withLock cached
        }

        val location = resolveDeviceLocation()
        if (location == null) {
            return@withLock cached
        }

        val placeName = if (
            cached != null &&
            !cached.placeName.isNullOrBlank() &&
            distanceMeters(cached, location) <= PLACE_REUSE_RADIUS_METERS
        ) {
            cached.placeName
        } else {
            reverseGeocode(location)
        }

        Snapshot(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = location.accuracy.takeIf { it.isFinite() && it > 0f },
            placeName = placeName,
            resolvedAtMillis = System.currentTimeMillis(),
        ).also { cachedSnapshot = it }
    }

    @SuppressLint("MissingPermission")
    private suspend fun resolveDeviceLocation(): Location? {
        val manager = locationManager ?: return null
        val enabledProviders = runCatching { manager.getProviders(true) }.getOrDefault(emptyList())
        val candidates = enabledProviders.mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }
        val bestLastKnown = candidates.maxByOrNull { it.elapsedRealtimeNanos }
        if (bestLastKnown != null && isRecent(bestLastKnown)) {
            return bestLastKnown
        }

        val freshLocation = requestFreshLocation(manager, enabledProviders)
        return freshLocation ?: bestLastKnown
    }

    private suspend fun requestFreshLocation(
        manager: LocationManager,
        enabledProviders: List<String>,
    ): Location? {
        val providers = ArrayList<String>(2)
        if (enabledProviders.contains(LocationManager.NETWORK_PROVIDER)) {
            providers.add(LocationManager.NETWORK_PROVIDER)
        }
        if (hasFinePermission() && enabledProviders.contains(LocationManager.GPS_PROVIDER)) {
            providers.add(LocationManager.GPS_PROVIDER)
        }
        for (provider in providers) {
            val location = requestSingleFreshLocation(manager, provider)
            if (location != null) return location
        }
        return null
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private suspend fun requestSingleFreshLocation(
        manager: LocationManager,
        provider: String,
    ): Location? = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
        suspendCancellableCoroutine<Location?> { continuation ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cancellationSignal = CancellationSignal()
                continuation.invokeOnCancellation { cancellationSignal.cancel() }
                runCatching {
                    manager.getCurrentLocation(provider, cancellationSignal, mainExecutor) { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { manager.removeUpdates(this) }
                        if (continuation.isActive) continuation.resume(location)
                    }

                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

                    override fun onProviderEnabled(provider: String) = Unit

                    override fun onProviderDisabled(provider: String) {
                        runCatching { manager.removeUpdates(this) }
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
                continuation.invokeOnCancellation {
                    runCatching { manager.removeUpdates(listener) }
                }
                runCatching {
                    manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }
    }

    private suspend fun reverseGeocode(location: Location): String? =
        withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                if (!Geocoder.isPresent()) return@withContext null
                val geocoder = Geocoder(context, Locale.getDefault())
                val addresses = try {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(location.latitude, location.longitude, 1)
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
                addresses?.firstOrNull()?.let(::formatAddress)
            }
        }

    private fun formatAddress(address: Address): String? {
        fun clean(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

        val primaryParts = listOfNotNull(
            clean(address.countryName),
            clean(address.adminArea),
            clean(address.locality) ?: clean(address.subAdminArea),
            clean(address.subLocality),
            clean(address.featureName) ?: clean(address.thoroughfare),
        )
        val uniqueParts = primaryParts.fold(mutableListOf<String>()) { result, part ->
            if (result.none { existing -> existing.equals(part, ignoreCase = true) }) {
                result.add(part)
            }
            result
        }
        return uniqueParts.joinToString(" ").takeIf { it.isNotBlank() }
            ?: clean(address.getAddressLine(0))
    }

    private fun isRecent(location: Location): Boolean {
        val elapsedAgeMs = if (location.elapsedRealtimeNanos > 0L) {
            ((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L)
                .coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val wallAgeMs = if (location.time > 0L) {
            (System.currentTimeMillis() - location.time).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        return minOf(elapsedAgeMs, wallAgeMs) <= LAST_KNOWN_MAX_AGE_MS
    }

    private fun distanceMeters(snapshot: Snapshot, location: Location): Float {
        val results = FloatArray(1)
        Location.distanceBetween(
            snapshot.latitude,
            snapshot.longitude,
            location.latitude,
            location.longitude,
            results,
        )
        return results[0]
    }

    companion object {
        private const val CACHE_MAX_AGE_MS = 5L * 60L * 1000L
        private const val LAST_KNOWN_MAX_AGE_MS = 10L * 60L * 1000L
        private const val PROVIDER_TIMEOUT_MS = 1_800L
        private const val GEOCODER_TIMEOUT_MS = 2_500L
        private const val PLACE_REUSE_RADIUS_METERS = 300f
    }
}
