package com.example.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.LiveLocatePreferences
import com.example.data.LiveLocateRepository
import com.example.data.SessionStatus
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LiveLocationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var repository: LiveLocateRepository
    private lateinit var preferences: LiveLocatePreferences

    private var heartbeatJob: Job? = null
    private var isLocationRegistered = false
    private var deviceId: String = "android_device"

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            if (!hasLocationPermission()) {
                stopSharingGracefully(SessionStatus.OFFLINE, "Location permission was revoked.")
                return
            }
            val gpsTs = if (location.time > 0L) location.time else System.currentTimeMillis()
            val accuracy = if (location.hasAccuracy()) location.accuracy else 15f
            val speed = if (location.hasSpeed()) location.speed else 0f
            val bearing = if (location.hasBearing()) location.bearing else 0f

            LiveLocationStateHolder.updateFix(
                latitude = location.latitude,
                longitude = location.longitude,
                accuracy = accuracy,
                speed = speed,
                timestampMs = gpsTs
            )

            serviceScope.launch {
                repository.pushRealGpsLocation(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    accuracy = accuracy.toDouble(),
                    speed = speed.toDouble(),
                    heading = bearing.toDouble(),
                    gpsTimestamp = gpsTs,
                    deviceId = deviceId
                )
            }
        }

        override fun onLocationAvailability(availability: LocationAvailability) {
            val available = availability.isLocationAvailable && isDeviceLocationEnabled()
            LiveLocationStateHolder.updateGpsAvailability(available)
            if (!available) {
                serviceScope.launch {
                    repository.markSessionStopped(SessionStatus.OFFLINE)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        repository = LiveLocateRepository(applicationContext)
        preferences = LiveLocatePreferences(applicationContext)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SHARING -> {
                stopSharingGracefully(SessionStatus.STOPPED, null)
                return START_NOT_STICKY
            }
            ACTION_REVOKE_STOP -> {
                stopSharingGracefully(SessionStatus.STOPPED, null)
                return START_NOT_STICKY
            }
            else -> {
                startSharingForeground()
                return START_STICKY
            }
        }
    }

    private fun startSharingForeground() {
        if (Firebase.auth.currentUser == null) {
            stopSelf()
            return
        }
        if (!hasLocationPermission()) {
            LiveLocationStateHolder.updateError("Location permission is required to share.")
            stopSelf()
            return
        }

        val notification = buildForegroundNotification()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    0
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unable to start location foreground service", e)
            LiveLocationStateHolder.updateError("Android prevented background location service from starting.")
            stopSelf()
            return
        }

        LiveLocationStateHolder.updateRunning(true)

        serviceScope.launch {
            deviceId = preferences.getOrCreateDeviceId()
            preferences.setServiceActive(true)
            repository.startOrResumeSession(deviceId)
        }

        registerLocationUpdates()
        startHeartbeatLoop()
    }

    private fun registerLocationUpdates() {
        if (isLocationRegistered) return
        if (!hasLocationPermission()) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 4000L)
            .setMinUpdateIntervalMillis(2500L)
            .setMaxUpdateDelayMillis(6000L)
            .setWaitForAccurateLocation(false)
            .build()

        try {
            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper()
            )
            isLocationRegistered = true

            // Seed immediate real lastLocation if available (not mocked)
            fusedLocationClient.lastLocation.addOnSuccessListener { location ->
                if (location != null) {
                    val gpsTs = if (location.time > 0L) location.time else System.currentTimeMillis()
                    LiveLocationStateHolder.updateFix(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        accuracy = if (location.hasAccuracy()) location.accuracy else 20f,
                        speed = if (location.hasSpeed()) location.speed else 0f,
                        timestampMs = gpsTs
                    )
                    serviceScope.launch {
                        repository.pushRealGpsLocation(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            accuracy = (if (location.hasAccuracy()) location.accuracy else 20f).toDouble(),
                            speed = (if (location.hasSpeed()) location.speed else 0f).toDouble(),
                            heading = (if (location.hasBearing()) location.bearing else 0f).toDouble(),
                            gpsTimestamp = gpsTs,
                            deviceId = deviceId
                        )
                    }
                }
            }
        } catch (se: SecurityException) {
            Log.e(TAG, "Location permission missing", se)
            stopSharingGracefully(SessionStatus.OFFLINE, "Location permission revoked.")
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                delay(15_000L)
                if (!hasLocationPermission()) {
                    stopSharingGracefully(SessionStatus.OFFLINE, "Location permission was revoked.")
                    break
                }
                if (!isDeviceLocationEnabled()) {
                    LiveLocationStateHolder.updateGpsAvailability(false)
                    repository.markSessionStopped(SessionStatus.OFFLINE)
                } else {
                    LiveLocationStateHolder.updateGpsAvailability(true)
                    repository.sendHeartbeat(deviceId)
                }
            }
        }
    }

    private fun stopSharingGracefully(status: SessionStatus, errorMsg: String?) {
        heartbeatJob?.cancel()
        heartbeatJob = null
        if (isLocationRegistered) {
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback)
            } catch (_: Exception) {
            }
            isLocationRegistered = false
        }
        LiveLocationStateHolder.updateRunning(false)
        if (!errorMsg.isNullOrBlank()) {
            LiveLocationStateHolder.updateError(errorMsg)
        }
        serviceScope.launch {
            preferences.setServiceActive(false)
            repository.markSessionStopped(status)
            ServiceCompat.stopForeground(this@LiveLocationService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        heartbeatJob?.cancel()
        if (isLocationRegistered) {
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback)
            } catch (_: Exception) {
            }
            isLocationRegistered = false
        }
        LiveLocationStateHolder.updateRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun isDeviceLocationEnabled(): Boolean {
        val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LiveLocate Active Sharing",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible notification shown whenever live GPS location sharing is active."
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_SHARE_TAB, true)
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LiveLocationService::class.java).apply {
            action = ACTION_STOP_SHARING
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("LiveLocate • Location sharing is active")
            .setContentText("Your live GPS location is being shared with authorized contacts.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Open", openPendingIntent)
            .addAction(0, "Stop Sharing", stopPendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "LiveLocationService"
        private const val CHANNEL_ID = "livelocate_fg_location"
        private const val NOTIFICATION_ID = 4107

        const val ACTION_START_SHARING = "com.example.action.START_SHARING"
        const val ACTION_STOP_SHARING = "com.example.action.STOP_SHARING"
        const val ACTION_REVOKE_STOP = "com.example.action.REVOKE_STOP"
        const val EXTRA_OPEN_SHARE_TAB = "open_share_tab"

        fun start(context: Context) {
            val intent = Intent(context, LiveLocationService::class.java).apply {
                action = ACTION_START_SHARING
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context, revoked: Boolean = false) {
            val intent = Intent(context, LiveLocationService::class.java).apply {
                action = if (revoked) ACTION_REVOKE_STOP else ACTION_STOP_SHARING
            }
            context.startService(intent)
        }
    }
}
