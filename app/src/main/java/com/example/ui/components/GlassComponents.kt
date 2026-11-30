package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.LiveConnectionState
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiveGreen
import com.example.ui.theme.LiveGreenContainer
import com.example.ui.theme.NavyGlass
import com.example.ui.theme.NavySurfaceElevated
import com.example.ui.theme.OfflineRed
import com.example.ui.theme.OfflineRedContainer
import com.example.ui.theme.StaleAmber
import com.example.ui.theme.StaleAmberContainer
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = GlassBorder,
    containerColor: Color = NavyGlass,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun LiveStatusBadge(
    state: LiveConnectionState,
    modifier: Modifier = Modifier
) {
    val (label, dotColor, bgColor) = when (state) {
        LiveConnectionState.LIVE -> Triple("LIVE", LiveGreen, LiveGreenContainer)
        LiveConnectionState.STALE -> Triple("STALE", StaleAmber, StaleAmberContainer)
        LiveConnectionState.OFFLINE -> Triple("OFFLINE", OfflineRed, OfflineRedContainer)
        LiveConnectionState.STOPPED -> Triple("OFFLINE", OfflineRed, OfflineRedContainer)
        LiveConnectionState.REVOKED -> Triple("REVOKED", OfflineRed, OfflineRedContainer)
    }
    val animatedDot by animateColorAsState(targetValue = dotColor, label = "dot_color")
    val animatedBg by animateColorAsState(targetValue = bgColor, label = "bg_color")

    Surface(
        color = animatedBg,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, animatedDot.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(animatedDot)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = animatedDot,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun TelemetryMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accentColor: Color = CyanPrimary
) {
    Surface(
        color = NavySurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, GlassBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

fun formatRelativeAge(ageMs: Long?): String {
    if (ageMs == null) return "No GPS fix yet"
    val seconds = (ageMs / 1000L).coerceAtLeast(0L)
    return when {
        seconds < 5L -> "just now"
        seconds < 60L -> "$seconds seconds ago"
        seconds < 3600L -> {
            val mins = seconds / 60L
            if (mins == 1L) "1 minute ago" else "$mins minutes ago"
        }
        else -> {
            val hours = seconds / 3600L
            if (hours == 1L) "1 hour ago" else "$hours hours ago"
        }
    }
}

fun formatCompassHeading(degrees: Double): String {
    val normalized = ((degrees % 360.0) + 360.0) % 360.0
    val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val index = ((normalized + 22.5) / 45.0).toInt() % 8
    return "${normalized.toInt()}° ${dirs[index]}"
}

const val DARK_MAP_STYLE_JSON = """
[
  {"elementType": "geometry", "stylers": [{"color": "#0b152e"}]},
  {"elementType": "labels.icon", "stylers": [{"visibility": "off"}]},
  {"elementType": "labels.text.fill", "stylers": [{"color": "#8aa0c9"}]},
  {"elementType": "labels.text.stroke", "stylers": [{"color": "#060d1f"}]},
  {"featureType": "administrative", "elementType": "geometry", "stylers": [{"color": "#1e325c"}]},
  {"featureType": "poi", "elementType": "geometry", "stylers": [{"color": "#101e3f"}]},
  {"featureType": "road", "elementType": "geometry.fill", "stylers": [{"color": "#162852"}]},
  {"featureType": "road", "elementType": "geometry.stroke", "stylers": [{"color": "#081226"}]},
  {"featureType": "road.highway", "elementType": "geometry", "stylers": [{"color": "#1d3a6e"}]},
  {"featureType": "transit", "elementType": "geometry", "stylers": [{"color": "#112247"}]},
  {"featureType": "water", "elementType": "geometry", "stylers": [{"color": "#040917"}]}
]
"""
