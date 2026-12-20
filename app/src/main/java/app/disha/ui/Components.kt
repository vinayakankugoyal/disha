package app.disha.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.DirectionsBoat
import androidx.compose.material.icons.rounded.DirectionsSubway
import androidx.compose.material.icons.rounded.Elevator
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.PedalBike
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TripOrigin
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.disha.data.Route
import app.disha.routing.Mode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val CitiBlue = Color(0xFF0A84D6)
private val nyc = ZoneId.of("America/New_York")
private val clock = DateTimeFormatter.ofPattern("h:mm a")
private val shortClock = DateTimeFormatter.ofPattern("h:mm")

object Format {
    fun time(epoch: Long): String = Instant.ofEpochSecond(epoch).atZone(nyc).format(clock)
    /** "4:10", without AM/PM, for compact lists of train times. */
    fun clock(epoch: Long): String = Instant.ofEpochSecond(epoch).atZone(nyc).format(shortClock)
    fun duration(seconds: Int): String {
        val m = (seconds + 30) / 60
        return when {
            m < 1 -> "<1 min"
            m < 60 -> "$m min"
            else -> "${m / 60} hr" + if (m % 60 > 0) " ${m % 60} min" else ""
        }
    }
    fun minutesOnly(seconds: Int): String = ((seconds + 30) / 60).coerceAtLeast(1).toString()
}

/** The round MTA line badge; express variants (6X, 7X, FX) are diamonds. */
@Composable
fun RouteBullet(name: String, color: Color, textColor: Color, size: Dp = 24.dp) {
    val express = name.length == 2 && name.endsWith("X")
    val label = if (express) name.dropLast(1) else if (name == "GS" || name == "FS" || name == "H") "S" else name
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
        Box(
            Modifier.size(if (express) size * 0.74f else size).rotate(if (express) 45f else 0f)
                .background(color, if (express) RoundedCornerShape(3.dp) else CircleShape)
        )
        Text(label, color = textColor, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.56f).sp, lineHeight = (size.value * 0.6f).sp)
    }
}

@Composable
fun RouteBullet(route: Route, size: Dp = 24.dp) =
    RouteBullet(route.name, Color(route.color), Color(route.textColor), size)

@Composable
fun RouteBullets(routes: List<Route>, size: Dp = 20.dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { routes.forEach { RouteBullet(it, size) } }
}

fun modeIcon(mode: Mode): ImageVector = when (mode) {
    Mode.SUBWAY -> Icons.Rounded.DirectionsSubway
    Mode.BIKE -> Icons.Rounded.PedalBike
    Mode.WALK -> Icons.AutoMirrored.Rounded.DirectionsWalk
}

fun modeName(mode: Mode) = when (mode) {
    Mode.SUBWAY -> "Subway"
    Mode.BIKE -> "Citi Bike"
    Mode.WALK -> "Walk"
}

/** Icon for a Valhalla maneuver type. */
fun maneuverIcon(type: Int): ImageVector = when (type) {
    1, 2, 3 -> Icons.Rounded.TripOrigin
    4, 5, 6 -> Icons.Rounded.Flag
    9 -> Icons.Rounded.TurnSlightRight
    10 -> Icons.Rounded.TurnRight
    11 -> Icons.Rounded.TurnSharpRight
    12 -> Icons.Rounded.UTurnRight
    13 -> Icons.Rounded.UTurnLeft
    14 -> Icons.Rounded.TurnSharpLeft
    15 -> Icons.Rounded.TurnLeft
    16 -> Icons.Rounded.TurnSlightLeft
    18, 20, 23 -> Icons.Rounded.TurnSlightRight
    19, 21, 24 -> Icons.Rounded.TurnSlightLeft
    25, 37, 38 -> Icons.Rounded.Merge
    26, 27 -> Icons.Rounded.RoundaboutRight
    28, 29 -> Icons.Rounded.DirectionsBoat
    39 -> Icons.Rounded.Elevator
    40, 41 -> Icons.Rounded.Stairs
    else -> Icons.Rounded.Straight
}
