package com.example.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ServiceTelemetrySnapshot(
    val isServiceRunning: Boolean = false,
    val lastAccuracyMeters: Float? = null,
    val lastGpsTimestampMs: Long? = null,
    val lastLatitude: Double? = null,
    val lastLongitude: Double? = null,
    val lastSpeedMps: Float? = null,
    val gpsProviderAvailable: Boolean = true,
    val lastErrorMessage: String? = null
)

object LiveLocationStateHolder {
    private val _telemetry = MutableStateFlow(ServiceTelemetrySnapshot())
    val telemetry: StateFlow<ServiceTelemetrySnapshot> = _telemetry.asStateFlow()

    fun updateRunning(running: Boolean) {
        _telemetry.value = _telemetry.value.copy(
            isServiceRunning = running,
            lastErrorMessage = if (running) null else _telemetry.value.lastErrorMessage
        )
    }

    fun updateFix(
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        speed: Float,
        timestampMs: Long
    ) {
        _telemetry.value = _telemetry.value.copy(
            isServiceRunning = true,
            lastLatitude = latitude,
            lastLongitude = longitude,
            lastAccuracyMeters = accuracy,
            lastSpeedMps = speed,
            lastGpsTimestampMs = timestampMs,
            gpsProviderAvailable = true,
            lastErrorMessage = null
        )
    }

    fun updateGpsAvailability(available: Boolean) {
        _telemetry.value = _telemetry.value.copy(
            gpsProviderAvailable = available,
            lastErrorMessage = if (!available) "Device location (GPS) is disabled." else null
        )
    }

    fun updateError(message: String) {
        _telemetry.value = _telemetry.value.copy(lastErrorMessage = message)
    }
}
