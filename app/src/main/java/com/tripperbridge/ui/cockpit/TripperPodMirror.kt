package com.tripperbridge.ui.cockpit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.ForkLeft
import androidx.compose.material.icons.rounded.ForkRight
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RoundaboutLeft
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tripperbridge.nav.ManeuverType
import com.tripperbridge.nav.NavigationState
import com.tripperbridge.nav.PodAlertOverlay

@Composable
fun TripperPodMirror(
    navigationState: NavigationState,
    activeAlert: PodAlertOverlay?,
    isNightPod: Boolean,
    modifier: Modifier = Modifier
) {
    val dialBackground = if (isNightPod) Color(0xFF07090C) else Color(0xFFF8FAFC)
    val dialForeground = if (isNightPod) Color(0xFFF4F6F9) else Color(0xFF0F172A)
    val dialMuted = if (isNightPod) Color(0xFFA3AEBE) else Color(0xFF475569)
    val accent = MaterialTheme.colorScheme.primary

    val icon = when {
        activeAlert is PodAlertOverlay.IncomingCall -> Icons.Rounded.Call
        activeAlert is PodAlertOverlay.PhoneNotification -> Icons.Rounded.Notifications
        !navigationState.isNavigating -> Icons.Rounded.Navigation
        else -> maneuverIcon(navigationState.maneuver)
    }

    val primaryText = when {
        activeAlert != null -> activeAlert.displayTitle
        navigationState.isNavigating && navigationState.distanceText.isNotBlank() -> navigationState.distanceText
        navigationState.isNavigating -> navigationState.maneuver.label
        else -> "READY"
    }

    val secondaryText = when {
        activeAlert != null -> activeAlert.displayBody
        navigationState.isNavigating -> navigationState.instructionText.ifBlank { navigationState.maneuver.label }
        else -> "Start Google Maps navigation"
    }

    val footerText = when {
        activeAlert is PodAlertOverlay.IncomingCall -> "Nav auto-resumes after call"
        activeAlert is PodAlertOverlay.PhoneNotification -> "Restoring navigation…"
        navigationState.isNavigating && navigationState.etaText.isNotBlank() -> navigationState.etaText
        else -> if (isNightPod) "POD DIAL • NIGHT" else "POD DIAL • DAY"
    }

    Box(
        modifier = modifier
            .size(232.dp)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF2A313E), Color(0xFF12161D))
                )
            )
            .padding(10.dp)
            .semantics {
                contentDescription = "Tripper Pod Mirror: $primaryText, $secondaryText"
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(dialBackground)
                .border(1.dp, dialMuted.copy(alpha = 0.25f), CircleShape)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isNightPod) "TBT • NIGHT" else "TBT • DAY",
                style = MaterialTheme.typography.labelMedium,
                color = dialMuted
            )

            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(54.dp)
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = primaryText,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = dialForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = secondaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = dialMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }

            Text(
                text = footerText,
                style = MaterialTheme.typography.labelMedium,
                color = dialMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun maneuverIcon(maneuver: ManeuverType): ImageVector = when (maneuver) {
    ManeuverType.STRAIGHT -> Icons.Rounded.ArrowUpward
    ManeuverType.SLIGHT_LEFT -> Icons.Rounded.TurnSlightLeft
    ManeuverType.LEFT -> Icons.Rounded.TurnLeft
    ManeuverType.SHARP_LEFT -> Icons.Rounded.TurnSharpLeft
    ManeuverType.SLIGHT_RIGHT -> Icons.Rounded.TurnSlightRight
    ManeuverType.RIGHT -> Icons.Rounded.TurnRight
    ManeuverType.SHARP_RIGHT -> Icons.Rounded.TurnSharpRight
    ManeuverType.U_TURN_LEFT -> Icons.Rounded.UTurnLeft
    ManeuverType.U_TURN_RIGHT -> Icons.Rounded.UTurnRight
    ManeuverType.ROUNDABOUT_GENERIC,
    ManeuverType.ROUNDABOUT_EXIT_1,
    ManeuverType.ROUNDABOUT_EXIT_2,
    ManeuverType.ROUNDABOUT_EXIT_3,
    ManeuverType.ROUNDABOUT_EXIT_4 -> Icons.Rounded.RoundaboutLeft
    ManeuverType.FORK_LEFT -> Icons.Rounded.ForkLeft
    ManeuverType.FORK_RIGHT -> Icons.Rounded.ForkRight
    ManeuverType.MERGE -> Icons.Rounded.Merge
    ManeuverType.DESTINATION -> Icons.Rounded.Flag
    ManeuverType.REROUTING,
    ManeuverType.NONE,
    ManeuverType.UNKNOWN -> Icons.Rounded.Navigation
}
