package com.example.ui.screens

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Streetview
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.BuildConfig
import com.example.data.LiveConnectionState
import com.example.ui.WatchedTargetSnapshot
import com.example.ui.components.DARK_MAP_STYLE_JSON
import com.example.ui.components.GlassCard
import com.example.ui.components.LiveStatusBadge
import com.example.ui.components.TelemetryMetricBox
import com.example.ui.components.formatCompassHeading
import com.example.ui.components.formatRelativeAge
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiveGreen
import com.example.ui.theme.LiveGreenContainer
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NavyGlass
import com.example.ui.theme.NavySurfaceElevated
import com.example.ui.theme.OfflineRed
import com.example.ui.theme.OfflineRedContainer
import com.example.ui.theme.OnCyanDark
import com.example.ui.theme.StaleAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.StreetViewPanoramaView
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.launch

enum class ViewerMode {
    MAP, SATELLITE, STREET_VIEW
}

@Composable
fun LiveMapViewerScreen(
    snapshot: WatchedTargetSnapshot,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val scope = rememberCoroutineScope()
    var viewerMode by remember { mutableStateOf(ViewerMode.MAP) }
    var followTarget by remember { mutableStateOf(true) }

    val mapsKeyConfigured = remember {
        BuildConfig.MAPS_API_KEY.isNotBlank() &&
            !BuildConfig.MAPS_API_KEY.contains("YOUR_GOOGLE_MAPS_API_KEY")
    }

    val latestLocation = snapshot.location
    val targetLatLng = remember(latestLocation?.latitude, latestLocation?.longitude) {
        latestLocation?.let { LatLng(it.latitude, it.longitude) }
    }

    // Smooth marker position & heading animation between real GPS fixes
    val animLat = remember { Animatable((latestLocation?.latitude ?: 0.0).toFloat()) }
    val animLng = remember { Animatable((latestLocation?.longitude ?: 0.0).toFloat()) }
    val animHeading = remember { Animatable((latestLocation?.heading ?: 0.0).toFloat()) }

    LaunchedEffect(latestLocation?.latitude, latestLocation?.longitude, latestLocation?.heading) {
        latestLocation ?: return@LaunchedEffect
        if (animLat.value == 0f && animLng.value == 0f) {
            animLat.snapTo(latestLocation.latitude.toFloat())
            animLng.snapTo(latestLocation.longitude.toFloat())
            animHeading.snapTo(latestLocation.heading.toFloat())
        } else {
            launch {
                animLat.animateTo(
                    latestLocation.latitude.toFloat(),
                    animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing)
                )
            }
            launch {
                animLng.animateTo(
                    latestLocation.longitude.toFloat(),
                    animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing)
                )
            }
            launch {
                animHeading.animateTo(
                    latestLocation.heading.toFloat(),
                    animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    val animatedLatLng = LatLng(animLat.value.toDouble(), animLng.value.toDouble())
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(targetLatLng ?: LatLng(37.4220, -122.0841), 16f)
    }

    LaunchedEffect(targetLatLng, followTarget) {
        if (followTarget && targetLatLng != null) {
            cameraPositionState.animate(
                CameraUpdateFactory.newLatLngZoom(targetLatLng, 16.5f),
                durationMs = 700
            )
        }
    }

    val targetLabel = snapshot.permission?.targetName?.ifBlank {
        snapshot.permission.targetContact
    } ?: "Target Device"

    val isLive = snapshot.connectionState == LiveConnectionState.LIVE
    val isRevoked = snapshot.connectionState == LiveConnectionState.REVOKED

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NavyBackground)
    ) {
        // 1. Map / Satellite / Street View Surface
        if (viewerMode == ViewerMode.STREET_VIEW) {
            if (!mapsKeyConfigured) {
                MapsUnavailablePlaceholder(
                    title = "Google Street View Requires Maps API Key",
                    message = "Add MAPS_API_KEY in AI Studio Secrets to enable Google Maps and Street View Panorama."
                )
            } else if (targetLatLng == null || isRevoked) {
                MapsUnavailablePlaceholder(
                    title = if (isRevoked) "Location Access Revoked" else "No Coordinates Yet",
                    message = if (isRevoked) {
                        "Access was revoked by the target. Street View is unavailable."
                    } else {
                        "Waiting for the target device to share its first GPS coordinate."
                    }
                )
            } else {
                StreetViewPanoramaContainer(
                    position = targetLatLng,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            if (!mapsKeyConfigured) {
                MapsUnavailablePlaceholder(
                    title = "Google Maps API Key Not Configured",
                    message = "Add MAPS_API_KEY in the Secrets panel in AI Studio to render the interactive Google Map. Live GPS telemetry below continues updating in real time."
                )
            } else if (isRevoked) {
                MapsUnavailablePlaceholder(
                    title = "Location Access Revoked",
                    message = "The target user revoked location sharing access. Future coordinates are blocked."
                )
            } else {
                val mapStyle = remember {
                    try {
                        MapStyleOptions(DARK_MAP_STYLE_JSON)
                    } catch (_: Exception) {
                        null
                    }
                }
                val mapProperties = MapProperties(
                    mapType = if (viewerMode == ViewerMode.SATELLITE) MapType.SATELLITE else MapType.NORMAL,
                    mapStyleOptions = if (viewerMode == ViewerMode.MAP) mapStyle else null
                )
                val mapUiSettings = remember {
                    MapUiSettings(
                        zoomControlsEnabled = false,
                        compassEnabled = true,
                        myLocationButtonEnabled = false
                    )
                }

                GoogleMap(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("google_map_canvas"),
                    cameraPositionState = cameraPositionState,
                    properties = mapProperties,
                    uiSettings = mapUiSettings
                ) {
                    if (targetLatLng != null && latestLocation != null) {
                        // Recent real movement trail
                        val trailPoints = latestLocation.trail.map { LatLng(it.lat, it.lng) }
                        if (trailPoints.size >= 2) {
                            Polyline(
                                points = trailPoints,
                                color = if (isLive) CyanPrimary else StaleAmber,
                                width = 9f
                            )
                        }

                        // Accuracy Circle
                        val markerColor = when (snapshot.connectionState) {
                            LiveConnectionState.LIVE -> LiveGreen
                            LiveConnectionState.STALE -> StaleAmber
                            else -> OfflineRed
                        }
                        Circle(
                            center = animatedLatLng,
                            radius = latestLocation.accuracy.coerceIn(4.0, 1500.0),
                            fillColor = markerColor.copy(alpha = 0.16f),
                            strokeColor = markerColor.copy(alpha = 0.6f),
                            strokeWidth = 3f
                        )

                        // Animated Live Marker with Heading Arrow
                        val markerState = remember { MarkerState(position = animatedLatLng) }
                        LaunchedEffect(animatedLatLng) {
                            markerState.position = animatedLatLng
                        }
                        MarkerComposable(
                            keys = arrayOf<Any>(snapshot.connectionState, animHeading.value),
                            state = markerState,
                            anchor = Offset(0.5f, 0.5f),
                            flat = true,
                            title = if (isLive) "Live Location" else "Last Known Location"
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(markerColor.copy(alpha = 0.25f))
                                    .border(2.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Navigation,
                                    contentDescription = "Target direction",
                                    tint = markerColor,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .rotate(animHeading.value)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Top Floating Glass Header
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = NavyGlass,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("map_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = TextPrimary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Viewing $targetLabel",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isRevoked) "Authorization Revoked" else "Authorization Active",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isRevoked) OfflineRed else LiveGreen
                            )
                        }
                    }
                    LiveStatusBadge(
                        state = snapshot.connectionState,
                        modifier = Modifier.testTag("live_status_badge")
                    )
                }
            }

            // Street View explicit non-live panorama disclaimer (Part 22)
            if (viewerMode == ViewerMode.STREET_VIEW) {
                Surface(
                    color = NavyGlass,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CyanPrimary.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = CyanPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Google Street View — Nearby Panorama. Street View is a panorama and is NOT live camera footage. The actual live position comes from the Android GPS service.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        // 3. Bottom Glass Controls & Telemetry Panel
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Controls row: Center / Follow / Map / Satellite / Street View
            Surface(
                color = NavyGlass,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModePillButton(
                        selected = viewerMode == ViewerMode.MAP,
                        icon = Icons.Default.Map,
                        label = "Map",
                        onClick = { viewerMode = ViewerMode.MAP },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_map_button")
                    )
                    ModePillButton(
                        selected = viewerMode == ViewerMode.SATELLITE,
                        icon = Icons.Default.SatelliteAlt,
                        label = "Satellite",
                        onClick = { viewerMode = ViewerMode.SATELLITE },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_satellite_button")
                    )
                    ModePillButton(
                        selected = viewerMode == ViewerMode.STREET_VIEW,
                        icon = Icons.Default.Streetview,
                        label = "Street View",
                        onClick = { viewerMode = ViewerMode.STREET_VIEW },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_street_view_button")
                    )
                    if (viewerMode != ViewerMode.STREET_VIEW && targetLatLng != null && mapsKeyConfigured) {
                        IconButton(
                            onClick = {
                                followTarget = !followTarget
                                if (followTarget) {
                                    scope.launch {
                                        cameraPositionState.animate(
                                            CameraUpdateFactory.newLatLngZoom(targetLatLng, 16.5f)
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (followTarget) CyanPrimary.copy(alpha = 0.22f)
                                    else NavySurfaceElevated
                                )
                                .testTag("center_follow_button")
                        ) {
                            Icon(
                                imageVector = if (followTarget) Icons.Default.GpsFixed else Icons.Default.CenterFocusStrong,
                                contentDescription = "Center and follow location",
                                tint = if (followTarget) CyanPrimary else TextSecondary
                            )
                        }
                    }
                }
            }

            // Telemetry & Status Detail Card (Part 18, 19, 31)
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                when (snapshot.connectionState) {
                    LiveConnectionState.REVOKED -> {
                        Text(
                            text = "Location access revoked",
                            style = MaterialTheme.typography.titleMedium,
                            color = OfflineRed
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "The target stopped authorization. Future GPS updates cannot be received until a new consent request is approved.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    LiveConnectionState.OFFLINE, LiveConnectionState.STOPPED -> {
                        Text(
                            text = "The target device is not currently sending live location.",
                            style = MaterialTheme.typography.titleMedium,
                            color = OfflineRed
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Last known location: ${formatRelativeAge(snapshot.lastUpdateAgeMs)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    LiveConnectionState.STALE -> {
                        Text(
                            text = "No recent GPS update — signal may be paused or offline",
                            style = MaterialTheme.typography.titleMedium,
                            color = StaleAmber
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Last known location: ${formatRelativeAge(snapshot.lastUpdateAgeMs)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    LiveConnectionState.LIVE -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Updated ${formatRelativeAge(snapshot.lastUpdateAgeMs)}",
                                style = MaterialTheme.typography.titleMedium,
                                color = LiveGreen
                            )
                            Text(
                                text = "Trail: ${latestLocation?.trail?.size ?: 0} pts",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                if (latestLocation != null && !isRevoked) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryMetricBox(
                            label = "ACCURACY",
                            value = "±${latestLocation.accuracy.toInt()} m",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricBox(
                            label = "SPEED",
                            value = "${"%.1f".format(latestLocation.speed)} m/s",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricBox(
                            label = "HEADING",
                            value = formatCompassHeading(latestLocation.heading),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModePillButton(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) CyanPrimary else NavySurfaceElevated,
            contentColor = if (selected) OnCyanDark else TextSecondary
        ),
        modifier = modifier.height(48.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MapsUnavailablePlaceholder(
    title: String,
    message: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NavyBackground)
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = StaleAmber,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun StreetViewPanoramaContainer(
    position: LatLng,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var panoramaUnavailable by remember(position) { mutableStateOf(false) }

    val streetView = remember {
        StreetViewPanoramaView(context).apply {
            onCreate(Bundle())
        }
    }

    DisposableEffect(lifecycleOwner, streetView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> streetView.onStart()
                Lifecycle.Event.ON_RESUME -> streetView.onResume()
                Lifecycle.Event.ON_PAUSE -> streetView.onPause()
                Lifecycle.Event.ON_STOP -> streetView.onStop()
                Lifecycle.Event.ON_DESTROY -> streetView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            streetView.onDestroy()
        }
    }

    LaunchedEffect(position) {
        panoramaUnavailable = false
        streetView.getStreetViewPanoramaAsync { panorama ->
            panorama.setPosition(position, 200)
            panorama.setOnStreetViewPanoramaChangeListener { loc ->
                panoramaUnavailable = (loc == null)
            }
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { streetView },
            modifier = Modifier.fillMaxSize()
        )
        if (panoramaUnavailable) {
            MapsUnavailablePlaceholder(
                title = "Street View Unavailable Here",
                message = "Google Street View does not have a nearby panorama within 200 meters of the target's GPS coordinates."
            )
        }
    }
}
