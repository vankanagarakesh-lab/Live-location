package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.data.LocationPermission
import com.example.data.LocationRequest
import com.example.data.PermissionStatus
import com.example.data.UiState
import com.example.location.LiveLocationService
import com.example.location.ServiceTelemetrySnapshot
import com.example.ui.IncomingConsentState
import com.example.ui.components.GlassCard
import com.example.ui.components.TelemetryMetricBox
import com.example.ui.components.formatRelativeAge
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiveGreen
import com.example.ui.theme.LiveGreenContainer
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NavySurfaceElevated
import com.example.ui.theme.OfflineRed
import com.example.ui.theme.OfflineRedContainer
import com.example.ui.theme.OnCyanDark
import com.example.ui.theme.StaleAmber
import com.example.ui.theme.StaleAmberContainer
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
fun ShareScreen(
    telemetry: ServiceTelemetrySnapshot,
    incomingConsentState: IncomingConsentState,
    targetAuthorizationsState: UiState<List<LocationPermission>>,
    savedPhoneNumber: String,
    onOpenConsentLink: (String) -> Unit,
    onApproveConsent: (LocationRequest) -> Unit,
    onDeclineConsent: (LocationRequest) -> Unit,
    onClearConsentState: () -> Unit,
    onRevokePermission: (String) -> Unit,
    onSavePhoneNumber: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var linkInput by remember { mutableStateOf("") }
    var phoneInput by remember(savedPhoneNumber) { mutableStateOf(savedPhoneNumber) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    var hasForegroundLoc by remember { mutableStateOf(hasForegroundLocationPermission(context)) }
    var hasBackgroundLoc by remember { mutableStateOf(hasBackgroundLocationPermission(context)) }
    var hasNotifPerm by remember { mutableStateOf(hasNotificationPermission(context)) }
    var gpsEnabled by remember { mutableStateOf(isLocationEnabled(context)) }
    var permissionDeniedMsg by remember { mutableStateOf<String?>(null) }

    fun refreshPermissions() {
        hasForegroundLoc = hasForegroundLocationPermission(context)
        hasBackgroundLoc = hasBackgroundLocationPermission(context)
        hasNotifPerm = hasNotificationPermission(context)
        gpsEnabled = isLocationEnabled(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
        if (!granted) {
            permissionDeniedMsg = "Notification permission helps keep the visible location sharing indicator active."
        }
    }

    val backgroundLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasBackgroundLoc = granted
        if (!granted) {
            permissionDeniedMsg = "Background location was not granted yet. Choose 'Allow all the time' in Location Settings so sharing continues when the screen is locked or UI is closed."
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val foregroundLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasForegroundLoc = granted
        if (!granted) {
            permissionDeniedMsg = "Location permission denied. LiveLocate cannot read GPS coordinates without your permission."
        } else {
            permissionDeniedMsg = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasBackgroundLoc) {
                backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val activeAuthorizations = remember(targetAuthorizationsState) {
        (targetAuthorizationsState as? UiState.Success)?.data
            ?.filter { PermissionStatus.safeParse(it.status) == PermissionStatus.ACTIVE }
            .orEmpty()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NavyBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(LiveGreenContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = "Share Controls",
                            tint = LiveGreen,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Share Location",
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Target Android Foreground Location Service",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CyanPrimary
                        )
                    }
                }
            }

            // 1. Incoming Consent Prompt (Part 6, Part 30, Part 34)
            when (incomingConsentState) {
                is IncomingConsentState.Loading -> {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(color = CyanPrimary, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Text("Loading consent request...", color = TextPrimary)
                            }
                        }
                    }
                }
                is IncomingConsentState.Review -> {
                    val req = incomingConsentState.request
                    item {
                        GlassCard(
                            borderColor = CyanPrimary.copy(alpha = 0.7f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("consent_review_card")
                        ) {
                            Text(
                                text = "Location Sharing Request",
                                style = MaterialTheme.typography.titleLarge,
                                color = CyanPrimary
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "${req.requesterName} (${req.requesterContact}) wants to view your live location.",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Your location will be shared only while sharing is active. You will still review official Android permission dialogs and can stop or revoke anytime.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onDeclineConsent(req) },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, OfflineRed.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("decline_consent_button")
                                ) {
                                    Text("Decline", color = OfflineRed)
                                }
                                Button(
                                    onClick = { onApproveConsent(req) },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = CyanPrimary,
                                        contentColor = OnCyanDark
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("continue_consent_button")
                                ) {
                                    Text("Continue", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                is IncomingConsentState.ApprovedReady -> {
                    item {
                        GlassCard(
                            borderColor = LiveGreen.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Authorization Saved",
                                style = MaterialTheme.typography.titleLarge,
                                color = LiveGreen
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${incomingConsentState.permission.requesterName} is authorized. Complete the Android permissions below and tap Start Location Sharing when ready.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = onClearConsentState) {
                                Text("Dismiss", color = CyanPrimary)
                            }
                        }
                    }
                }
                is IncomingConsentState.Declined -> {
                    item {
                        GlassCard(
                            borderColor = StaleAmber.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Request Declined",
                                style = MaterialTheme.typography.titleMedium,
                                color = StaleAmber
                            )
                            Text(
                                text = "You declined ${incomingConsentState.requesterName}'s location request. No location is shared.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            TextButton(onClick = onClearConsentState) {
                                Text("OK", color = CyanPrimary)
                            }
                        }
                    }
                }
                is IncomingConsentState.Error -> {
                    item {
                        GlassCard(
                            borderColor = OfflineRed.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = incomingConsentState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = OfflineRed
                            )
                            TextButton(onClick = onClearConsentState) {
                                Text("Dismiss", color = CyanPrimary)
                            }
                        }
                    }
                }
                IncomingConsentState.Idle -> Unit
            }

            // 2. Official Android Permission Checklist (Part 6 & Part 34)
            if (!hasForegroundLoc || !hasBackgroundLoc || !hasNotifPerm || !gpsEnabled) {
                item {
                    GlassCard(
                        borderColor = StaleAmber.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Required Android Permissions",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Android requires explicit system permissions before continuous background GPS sharing can run.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))

                        PermissionStatusRow(
                            title = "Precise GPS Location",
                            subtitle = "Reads real GPS latitude, longitude, accuracy, and speed.",
                            granted = hasForegroundLoc,
                            actionLabel = "Allow GPS",
                            onAction = {
                                foregroundLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        )

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            Spacer(Modifier.height(10.dp))
                            PermissionStatusRow(
                                title = "Background Location (Allow all the time)",
                                subtitle = "Allows Android's Foreground Service to keep sharing when the UI is closed or screen is locked.",
                                granted = hasBackgroundLoc,
                                actionLabel = if (hasForegroundLoc) "Enable" else "GPS First",
                                onAction = {
                                    if (!hasForegroundLoc) {
                                        foregroundLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    } else {
                                        backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                    }
                                }
                            )
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Spacer(Modifier.height(10.dp))
                            PermissionStatusRow(
                                title = "Foreground Notification",
                                subtitle = "Shows a persistent notification whenever location sharing is active.",
                                granted = hasNotifPerm,
                                actionLabel = "Allow",
                                onAction = {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            )
                        }

                        if (!gpsEnabled) {
                            Spacer(Modifier.height(10.dp))
                            PermissionStatusRow(
                                title = "Device Location (GPS) Disabled",
                                subtitle = "Turn on device location services so GPS fixes can be acquired.",
                                granted = false,
                                actionLabel = "Open Settings",
                                onAction = {
                                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                }
                            )
                        }

                        if (!permissionDeniedMsg.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = StaleAmberContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = permissionDeniedMsg ?: "",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = StaleAmber
                                    )
                                    TextButton(
                                        onClick = {
                                            val intent = Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.fromParts("package", context.packageName, null)
                                            )
                                            context.startActivity(intent)
                                        }
                                    ) {
                                        Text("Open App Permission Settings", color = CyanPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Target Sharing Control Card (Part 8, 12, 29)
            item {
                val primaryViewer = activeAuthorizations.firstOrNull()
                val viewerLabel = primaryViewer?.let {
                    "${it.requesterName} (${it.requesterContact})"
                } ?: if (activeAuthorizations.isEmpty()) "No authorized viewer yet" else "${activeAuthorizations.size} authorized viewers"

                if (telemetry.isServiceRunning) {
                    // PART 12: Active Sharing Card
                    GlassCard(
                        borderColor = LiveGreen.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("active_sharing_card")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = LiveGreen,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Location Sharing Active",
                                style = MaterialTheme.typography.titleLarge,
                                color = LiveGreen
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Sharing with: $viewerLabel",
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val ageMs = telemetry.lastGpsTimestampMs?.let { (nowMs - it).coerceAtLeast(0L) }
                            TelemetryMetricBox(
                                label = "GPS ACCURACY",
                                value = telemetry.lastAccuracyMeters?.let { "±${it.toInt()} meters" } ?: "Acquiring...",
                                accentColor = LiveGreen,
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryMetricBox(
                                label = "LAST UPDATE",
                                value = formatRelativeAge(ageMs),
                                accentColor = CyanPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = LiveGreenContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.NotificationsActive,
                                    contentDescription = null,
                                    tint = LiveGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Background sharing: ACTIVE — GPS updates continue even when you close the LiveLocate UI or lock your screen.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                            }
                        }

                        if (!telemetry.lastErrorMessage.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = OfflineRedContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = telemetry.lastErrorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = OfflineRed,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    LiveLocationService.stop(context, revoked = false)
                                    onShowMessage("Location sharing stopped. Authorization remains active.")
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StaleAmber,
                                    contentColor = OnCyanDark
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("stop_sharing_button")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("STOP SHARING", fontWeight = FontWeight.Bold)
                            }
                            if (primaryViewer != null) {
                                OutlinedButton(
                                    onClick = {
                                        LiveLocationService.stop(context, revoked = true)
                                        onRevokePermission(primaryViewer.id)
                                        onShowMessage("Access revoked and sharing stopped.")
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, OfflineRed),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("revoke_access_button")
                                ) {
                                    Text("REVOKE ACCESS", color = OfflineRed, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                } else {
                    // PART 8 & PART 29: Ready / Stopped Card (Explicit tap required!)
                    val hasAuthorizedViewers = activeAuthorizations.isNotEmpty()
                    GlassCard(
                        borderColor = if (hasForegroundLoc && hasAuthorizedViewers) CyanPrimary.copy(alpha = 0.6f) else GlassBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ready_or_stopped_sharing_card")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (hasAuthorizedViewers) Icons.Default.CheckCircle else Icons.Default.PauseCircle,
                                contentDescription = null,
                                tint = if (hasAuthorizedViewers && hasForegroundLoc) LiveGreen else StaleAmber
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    !hasAuthorizedViewers -> "Ready When Authorized"
                                    telemetry.lastGpsTimestampMs != null -> "Location Sharing Stopped"
                                    else -> "Ready"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                !hasAuthorizedViewers -> "Open a consent link from a requester (or paste one below) before sharing your location."
                                telemetry.lastGpsTimestampMs != null -> "Authorization remains active. Tap Resume Sharing to restart the Android location service."
                                else -> "Continuous location sharing is ready. Tap Start Location Sharing to start Android's foreground location service."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        if (hasAuthorizedViewers) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Sharing with: $viewerLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = CyanPrimary
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = {
                                refreshPermissions()
                                if (!hasForegroundLoc) {
                                    foregroundLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                } else if (!gpsEnabled) {
                                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                } else {
                                    LiveLocationService.start(context)
                                }
                            },
                            enabled = hasAuthorizedViewers,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LiveGreen,
                                contentColor = OnCyanDark
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("start_location_sharing_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (telemetry.lastGpsTimestampMs != null) "Resume Sharing" else "Start Location Sharing",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 4. Open / Paste Consent Request Link Card
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Link, contentDescription = null, tint = CyanPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Open a Consent Request Link",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Deep links open automatically when tapped. You can also paste a request URL or token here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = linkInput,
                            onValueChange = { linkInput = it },
                            placeholder = { Text("https://livelocate.app/request/...", color = TextSecondary) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanPrimary,
                                unfocusedBorderColor = GlassBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedContainerColor = NavySurfaceElevated,
                                unfocusedContainerColor = NavySurfaceElevated
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("paste_consent_link_input")
                        )
                        Button(
                            onClick = { onOpenConsentLink(linkInput) },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyanPrimary,
                                contentColor = OnCyanDark
                            ),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("open_pasted_link_button")
                        ) {
                            Text("Open", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 5. Authorized Viewers Management (Part 28)
            if (activeAuthorizations.isNotEmpty()) {
                item {
                    Text(
                        text = "People Who Can View Your Location",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                }
                items(activeAuthorizations, key = { it.id }) { perm ->
                    Surface(
                        color = NavySurfaceElevated,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = perm.requesterName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = perm.requesterContact,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    if (activeAuthorizations.size <= 1 && telemetry.isServiceRunning) {
                                        LiveLocationService.stop(context, revoked = true)
                                    }
                                    onRevokePermission(perm.id)
                                    onShowMessage("Access revoked for ${perm.requesterName}")
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, OfflineRed.copy(alpha = 0.6f))
                            ) {
                                Text("Revoke", color = OfflineRed)
                            }
                        }
                    }
                }
            }

            // 6. Optional Phone Identifier Registration (so requesters can look you up by phone)
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Phone, contentDescription = null, tint = CyanPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Your Lookup Identifier",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Your Google email is indexed as a one-way SHA-256 hash. Optionally register your phone number too so contacts can find you by phone without exposing PII.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it },
                            placeholder = { Text("+91 98765 43210", color = TextSecondary) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanPrimary,
                                unfocusedBorderColor = GlassBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedContainerColor = NavySurfaceElevated,
                                unfocusedContainerColor = NavySurfaceElevated
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                onSavePhoneNumber(phoneInput)
                                onShowMessage("Lookup identifier updated")
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyanPrimary,
                                contentColor = OnCyanDark
                            ),
                            modifier = Modifier.height(54.dp)
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        color = NavySurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (granted) LiveGreen.copy(alpha = 0.4f) else StaleAmber.copy(alpha = 0.4f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
            if (granted) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Granted",
                    tint = LiveGreen,
                    modifier = Modifier.size(26.dp)
                )
            } else {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPrimary,
                        contentColor = OnCyanDark
                    ),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(actionLabel, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun hasForegroundLocationPermission(context: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}

private fun hasBackgroundLocationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
}

private fun hasNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

private fun isLocationEnabled(context: Context): Boolean {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        manager.isLocationEnabled
    } else {
        @Suppress("DEPRECATION")
        manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }
}
