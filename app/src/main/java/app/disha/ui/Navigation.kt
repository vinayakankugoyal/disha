package app.disha.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.disha.data.Geo
import app.disha.data.LatLon
import app.disha.data.Route
import app.disha.routing.Journey
import app.disha.routing.Leg
import app.disha.routing.Mode

/** One thing to do along the way, anchored at the place where it happens. */
data class NavInstruction(val text: String, val pos: LatLon, val maneuver: Int, val route: Route? = null, val mode: Mode = Mode.WALK)

fun instructionsFor(j: Journey, destName: String): List<NavInstruction> {
    val out = ArrayList<NavInstruction>()
    for (leg in j.legs) when (leg) {
        is Leg.Walk -> if (leg.steps.isEmpty()) {
            out += NavInstruction(if (leg.toName == "Destination") "Walk to $destName" else "Walk to ${leg.toName.removePrefix("Transfer to ")}", leg.path.last(), 0)
        } else leg.steps.filter { it.type !in 4..6 }.forEach { s ->
            out += NavInstruction(s.instruction, leg.path[s.pathIndex.coerceIn(0, leg.path.lastIndex)], s.type)
        }
        is Leg.Bike -> {
            out += NavInstruction("Unlock a Citi Bike at ${leg.fromDock}", leg.path.first(), 0, mode = Mode.BIKE)
            leg.steps.filter { it.type !in 1..6 }.forEach { s -> out += NavInstruction(s.instruction, leg.path[s.pathIndex.coerceIn(0, leg.path.lastIndex)], s.type, mode = Mode.BIKE) }
            out += NavInstruction("Dock your bike at ${leg.toDock}", leg.path.last(), 0, mode = Mode.BIKE)
        }
        is Leg.Ride -> {
            out += NavInstruction("Take the ${leg.route.name} toward ${leg.headsign} · ${Format.time(leg.depart)}", leg.path.first(), 0, leg.route, Mode.SUBWAY)
            out += NavInstruction("Get off at ${leg.to.name} (${leg.stops} stops)", leg.path.last(), 0, leg.route, Mode.SUBWAY)
        }
        is Leg.Wait -> {}
    }
    out += NavInstruction("Arrive at $destName", j.legs.last { it.path.isNotEmpty() }.path.last(), 4)
    return out
}

@Composable
fun NavBanner(instr: NavInstruction, here: LatLon?, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = accent, shadowElevation = 10.dp) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).background(Color.White.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                if (instr.route != null) RouteBullet(instr.route, 34.dp)
                else Icon(if (instr.maneuver in 4..6) Icons.Rounded.Flag else if (instr.maneuver == 0) modeIcon(instr.mode) else maneuverIcon(instr.maneuver),
                    null, tint = Color.White, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                here?.let { Text(Geo.formatDistance(Geo.distance(it, instr.pos)), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge) }
                Text(instr.text, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun NavBottomBar(j: Journey, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 16.dp) {
        Row(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Arrive ${Format.time(j.arrive)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                val left = (j.arrive - System.currentTimeMillis() / 1000).toInt().coerceAtLeast(0)
                Text("${Format.duration(left)} · ${modeName(j.mode)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = onEnd, shape = CircleShape, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE5484D), contentColor = Color.White)) { Text("End") }
        }
    }
}
