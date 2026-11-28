package com.tripperbridge.ui.cockpit

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BatteryAlert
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tripperbridge.data.preferences.TimeFormatMode
import com.tripperbridge.nav.DistanceUnit
import com.tripperbridge.nav.ManeuverType
import com.tripperbridge.nav.NavigationState
import com.tripperbridge.nav.NotificationTickerFormatter
import com.tripperbridge.nav.PodAlertOverlay
import com.tripperbridge.nav.TrafficLevel
import com.tripperbridge.ui.theme.StatusConnectedDark
import com.tripperbridge.ui.theme.StatusConnectedLight
import com.tripperbridge.ui.theme.StatusErrorDark
import com.tripperbridge.ui.theme.StatusErrorLight
import com.tripperbridge.ui.theme.StatusWarningDark
import com.tripperbridge.ui.theme.StatusWarningLight
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun TripperPodMirror(
    navigationState: NavigationState,
    activeAlert: PodAlertOverlay?,
    isNightPod: Boolean,
    timeFormatMode: TimeFormatMode = TimeFormatMode.SYSTEM_DEFAULT,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(15_000L)
        }
    }

    val use24Hour = when (timeFormatMode) {
        TimeFormatMode.HOUR_24 -> true
        TimeFormatMode.HOUR_12 -> false
        TimeFormatMode.SYSTEM_DEFAULT -> DateFormat.is24HourFormat(context)
    }

    val clockText = remember(nowMs, use24Hour) {
        val pattern = if (use24Hour) "HH:mm" else "h:mm a"
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(nowMs))
    }

    val etaClockText = remember(nowMs, navigationState.etaMinutes, navigationState.etaText, use24Hour) {
        buildEtaSummary(
            nowMs = nowMs,
            etaMinutes = navigationState.etaMinutes,
            rawEtaText = navigationState.etaText,
            use24Hour = use24Hour
        )
    }

    // Contrast-verified palette keyed to pod dial polarity (isNightPod)
    val dialBackground = if (isNightPod) Color(0xFF07090C) else Color(0xFFF8FAFC)
    val dialForeground = if (isNightPod) Color(0xFFF4F6F9) else Color(0xFF0F172A)
    val dialMuted = if (isNightPod) Color(0xFFA3AEBE) else Color(0xFF475569)
    val dialAccent = if (isNightPod) Color(0xFFE8923A) else Color(0xFFB85D14)
    val navAccent = when (navigationState.trafficLevel) {
        TrafficLevel.CLEAR -> if (isNightPod) StatusConnectedDark else StatusConnectedLight
        TrafficLevel.MODERATE -> if (isNightPod) StatusWarningDark else StatusWarningLight
        TrafficLevel.HEAVY -> if (isNightPod) StatusErrorDark else StatusErrorLight
        TrafficLevel.UNKNOWN -> dialAccent
    }
    val tickerBg = if (isNightPod) Color(0xFF0C2D48) else Color(0xFFE0F2FE)
    val tickerFg = if (isNightPod) Color(0xFF38BDF8) else Color(0xFF0369A1)

    val proximityFraction = remember(navigationState) {
        computeTurnProximityFraction(navigationState)
    }
    val cueLabel = remember(navigationState) {
        if (navigationState.isNavigating) NotificationTickerFormatter.maneuverCueLabel(navigationState) else null
    }

    val tickerText = remember(navigationState, activeAlert) {
        when {
            navigationState.isNavigating && activeAlert != null ->
                NotificationTickerFormatter.formatTickerText(activeAlert)
            navigationState.isNavigating ->
                NotificationTickerFormatter.compactNavigationText(navigationState)
            activeAlert != null ->
                activeAlert.displayBody
            else ->
                "Start Google Maps nav"
        }
    }

    val primaryText = when {
        navigationState.isNavigating -> navigationState.distanceText.ifBlank { navigationState.maneuver.label }
        activeAlert != null -> activeAlert.displayTitle
        else -> "READY"
    }

    val footerText = when {
        navigationState.isNavigating && navigationState.remainingDistanceText.isNotBlank() ->
            "${navigationState.remainingDistanceText} to dest"
        navigationState.isNavigating -> "ETA ${etaClockText.ifBlank { "--" }}"
        activeAlert is PodAlertOverlay.IncomingCall -> "Idle Call Alert"
        activeAlert is PodAlertOverlay.PhoneNotification -> "Allowed App Alert"
        activeAlert is PodAlertOverlay.LowBattery -> "Charge phone soon"
        else -> if (isNightPod) "POD DIAL • NIGHT" else "POD DIAL • DAY"
    }

    Box(
        modifier = modifier
            .size(248.dp)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF2A313E), Color(0xFF12161D))
                )
            )
            .padding(9.dp)
            .semantics {
                contentDescription = "Tripper Pod Mirror: $primaryText, $tickerText, $footerText"
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(dialBackground)
                .border(1.dp, dialMuted.copy(alpha = 0.25f), CircleShape)
        ) {
            // Outer turn-proximity capacity gauge arc
            Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                val strokePx = 3.dp.toPx()
                val inset = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                drawArc(
                    color = dialMuted.copy(alpha = 0.22f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx)
                )
                if (navigationState.isNavigating && proximityFraction > 0f) {
                    drawArc(
                        color = navAccent,
                        startAngle = -90f,
                        sweepAngle = 360f * proximityFraction,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top cap: Clock + Polarity + Optional Cue Pill (FLYOVER / EXIT 2)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "${if (isNightPod) "NIGHT" else "DAY"} • $clockText",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = dialMuted,
                        maxLines = 1
                    )
                    if (cueLabel != null) {
                        Surface(
                            color = dialAccent.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = cueLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = dialAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                maxLines = 1
                            )
                        }
                    }
                }

                // Equatorial Wide Chord: Maneuver/Flyover Icon + Distance & ETA
                if (navigationState.isNavigating) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        ManeuverGlyph(
                            maneuver = navigationState.maneuver,
                            tint = navAccent,
                            modifier = Modifier.size(62.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.widthIn(max = 112.dp)) {
                            Text(
                                text = primaryText,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = dialForeground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val etaWithTraffic = buildList {
                                if (etaClockText.isNotBlank()) add(etaClockText)
                                if (navigationState.trafficLevel != TrafficLevel.UNKNOWN) {
                                    add(navigationState.trafficLevel.label)
                                }
                            }.joinToString(" • ")
                            if (etaWithTraffic.isNotBlank()) {
                                Text(
                                    text = etaWithTraffic,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = if (navigationState.trafficLevel != TrafficLevel.UNKNOWN) navAccent else dialMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    val idleIcon = when (activeAlert) {
                        is PodAlertOverlay.IncomingCall -> Icons.Rounded.Call
                        is PodAlertOverlay.PhoneNotification -> Icons.Rounded.Notifications
                        is PodAlertOverlay.LowBattery -> Icons.Rounded.BatteryAlert
                        null -> Icons.Rounded.Navigation
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = idleIcon,
                            contentDescription = null,
                            tint = dialAccent,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = primaryText,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = dialForeground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Wide Lower-Mid Band: 2-line Smart Instruction or Highlighted Inline Ticker
                val showTickerPill = activeAlert != null
                Surface(
                    color = if (showTickerPill) tickerBg else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = tickerText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (showTickerPill) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = if (showTickerPill) tickerFg else dialForeground.copy(alpha = 0.92f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .widthIn(max = 168.dp)
                            .padding(horizontal = if (showTickerPill) 8.dp else 0.dp, vertical = if (showTickerPill) 3.dp else 0.dp)
                    )
                }

                // Bottom Pole: Destination remaining km or idle status
                Text(
                    text = footerText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = dialMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 122.dp)
                )
            }
        }
    }
}

@Composable
private fun ManeuverGlyph(
    maneuver: ManeuverType,
    tint: Color,
    modifier: Modifier = Modifier
) {
    if (maneuver == ManeuverType.FLYOVER) {
        Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            val stroke = w * 0.11f
            // Underpass deck line
            drawLine(
                color = tint.copy(alpha = 0.45f),
                start = Offset(w * 0.18f, h * 0.78f),
                end = Offset(w * 0.84f, h * 0.78f),
                strokeWidth = stroke * 0.8f,
                cap = StrokeCap.Round
            )
            // Elevated ramp rising over the deck
            val ramp = Path().apply {
                moveTo(w * 0.22f, h * 0.66f)
                lineTo(w * 0.50f, h * 0.34f)
                lineTo(w * 0.78f, h * 0.22f)
            }
            drawPath(
                path = ramp,
                color = tint,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Arrowhead at top right
            val head = Path().apply {
                moveTo(w * 0.62f, h * 0.18f)
                lineTo(w * 0.79f, h * 0.21f)
                lineTo(w * 0.73f, h * 0.38f)
            }
            drawPath(
                path = head,
                color = tint,
                style = Stroke(width = stroke * 0.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    } else {
        Icon(
            imageVector = maneuverIcon(maneuver),
            contentDescription = null,
            tint = tint,
            modifier = modifier
        )
    }
}

private fun buildEtaSummary(
    nowMs: Long,
    etaMinutes: Int,
    rawEtaText: String,
    use24Hour: Boolean
): String {
    if (etaMinutes > 0) {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.MINUTE, etaMinutes)
        }
        val pattern = if (use24Hour) "HH:mm" else "h:mm a"
        val arrival = SimpleDateFormat(pattern, Locale.getDefault()).format(cal.time)
        val duration = if (etaMinutes >= 60) {
            "${etaMinutes / 60}h ${etaMinutes % 60}m"
        } else {
            "$etaMinutes min"
        }
        return "$duration • $arrival"
    }
    return rawEtaText
}

private fun computeTurnProximityFraction(state: NavigationState): Float {
    if (!state.isNavigating || state.distanceValueTenths <= 0) return 0f
    val meters = when (state.distanceUnit) {
        DistanceUnit.METERS -> state.distanceValueTenths / 10f
        DistanceUnit.KILOMETERS -> (state.distanceValueTenths / 10f) * 1000f
        DistanceUnit.FEET -> (state.distanceValueTenths / 10f) * 0.3048f
        DistanceUnit.MILES -> (state.distanceValueTenths / 10f) * 1609.34f
        DistanceUnit.NONE -> return 0.5f
    }
    // Closer turns fill more of the circular arc (1000m -> 20%, <=50m -> 95%)
    return (1f - (meters / 1200f)).coerceIn(0.20f, 0.95f)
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
    ManeuverType.FLYOVER -> Icons.Rounded.ArrowUpward
    ManeuverType.DESTINATION -> Icons.Rounded.Flag
    ManeuverType.REROUTING,
    ManeuverType.NONE,
    ManeuverType.UNKNOWN -> Icons.Rounded.Navigation
}
