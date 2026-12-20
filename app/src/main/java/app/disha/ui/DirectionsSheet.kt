package app.disha.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.disha.MainViewModel
import app.disha.data.Geo
import app.disha.data.Place
import app.disha.routing.Journey
import app.disha.routing.JourneyResult
import app.disha.routing.Leg
import app.disha.routing.Mode

@Composable
fun DirectionsSheet(vm: MainViewModel, expanded: Boolean, onExpanded: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val dest = vm.destination ?: return
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.62f).dp
    val journey = vm.shownJourney()
    var editingSaved by remember { mutableStateOf(false) }
    if (editingSaved) SavePlaceDialog(vm, dest) { editingSaved = false }

    Surface(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 16.dp,
    ) {
        Column(Modifier.navigationBarsPadding()) {
            // Drag handle: swipe or tap to collapse the details.
            Box(
                Modifier.fillMaxWidth().height(22.dp)
                    .clickable { onExpanded(!expanded) }
                    .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> if (dy > 12) onExpanded(false) else if (dy < -12) onExpanded(true) } },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(40.dp, 4.dp).background(MaterialTheme.colorScheme.outline, CircleShape)) }

            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val title = vm.displayName(dest)
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (title != dest.name) Text(dest.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "From " + (vm.origin?.let { vm.displayName(it) } ?: "my location") + " ▾",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { vm.openSearch(MainViewModel.Target.ORIGIN) }.padding(vertical = 2.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (dest.kind != Place.Kind.MY_LOCATION) {
                    val starred = vm.savedFor(dest) != null
                    IconButton(onClick = { editingSaved = true }) {
                        if (starred) Icon(Icons.Rounded.Star, "Edit saved place", tint = Gold)
                        else Icon(Icons.Rounded.StarBorder, "Save place")
                    }
                }
                IconButton(onClick = vm::swap) { Icon(Icons.Rounded.SwapVert, "Swap start and destination") }
                IconButton(onClick = vm::clear) { Icon(Icons.Rounded.Close, "Close directions") }
            }

            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mode.entries.forEach { m ->
                    ModeCard(m, vm.journeys[m], selected = vm.shownMode() == m, modifier = Modifier.weight(1f)) { vm.select(m) }
                }
            }

            if (journey != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(bottom = if (expanded) 16.dp else 8.dp)) {
                    JourneySummary(journey, onStart = vm::startNavigation)
                    if (journey.mode == Mode.SUBWAY && !expanded) TrainTimes(journey)
                    if (journey.mode == Mode.SUBWAY) SubwayOptions(vm)
                    if (!expanded) {
                        Row(Modifier.fillMaxWidth().clickable { onExpanded(true) }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Details and steps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Icon(Icons.Rounded.ExpandLess, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                        return@Column
                    }
                    Timeline(journey, dest.copy(name = vm.displayName(dest)))
                    journey.notes.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeCard(mode: Mode, result: JourneyResult?, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ok = result as? JourneyResult.Ok
    val j = ok?.options?.firstOrNull()
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = j != null, modifier = modifier.height(92.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer else colors.surfaceVariant,
        border = if (selected) BorderStroke(2.dp, colors.primary) else null,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(modeIcon(mode), modeName(mode), tint = if (selected) colors.primary else colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
            when (result) {
                null, JourneyResult.Loading -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                is JourneyResult.Error -> Text(result.message, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                is JourneyResult.Ok -> Column {
                    val jj = result.options.first()
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(Format.minutesOnly(jj.seconds), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                            color = if (selected) colors.onPrimaryContainer else colors.onSurface)
                        Text(" min", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 3.dp),
                            color = if (selected) colors.onPrimaryContainer else colors.onSurface)
                    }
                    Text(
                        when (mode) {
                            Mode.WALK -> Geo.formatDistance(jj.walkMeters)
                            else -> jj.cost ?: ""
                        },
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun JourneySummary(j: Journey, onStart: () -> Unit) {
    Row(Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${Format.time(j.depart)} – ${Format.time(j.arrive)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            val sub = when (j.mode) {
                Mode.SUBWAY -> "Leave by ${Format.time(j.depart)} · ${Geo.formatDistance(j.walkMeters)} walking"
                Mode.BIKE -> "${Format.duration(j.seconds)} · ${Geo.formatDistance(j.legs.filterIsInstance<Leg.Bike>().sumOf { it.meters })} by bike"
                Mode.WALK -> "${Format.duration(j.seconds)} · ${Geo.formatDistance(j.walkMeters)}"
            }
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(onClick = onStart, shape = CircleShape) {
            Icon(Icons.Rounded.Navigation, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Start")
        }
    }
}

/** Each train in the trip with its next three times at the station where you board it. */
@Composable
private fun TrainTimes(j: Journey) {
    val rides = j.legs.filterIsInstance<Leg.Ride>().filter { it.times.isNotEmpty() }
    if (rides.isEmpty()) return
    Column(Modifier.padding(start = 20.dp, end = 16.dp, top = 2.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rides.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RouteBullet(r.route, 22.dp)
                Spacer(Modifier.width(10.dp))
                Text(r.from.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                TimesRow(r.times, r.depart)
            }
        }
    }
}

/**
 * "4:49 · 4:53 · 4:57": the [planned] train in bold, earlier ones you'd have to hurry for faded,
 * and a green dot on real-time ones.
 */
@Composable
private fun TimesRow(times: List<Leg.TrainTime>, planned: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        times.forEachIndexed { i, t ->
            val isPlanned = kotlin.math.abs(t.epoch - planned) < 45
            val early = !isPlanned && t.epoch < planned
            if (i > 0) Text("  ·  ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
            Row(Modifier.alpha(if (early) 0.45f else 1f), verticalAlignment = Alignment.CenterVertically) {
                if (t.live) { Box(Modifier.size(6.dp).background(Color(0xFF1DB954), CircleShape)); Spacer(Modifier.width(4.dp)) }
                Text(Format.clock(t.epoch), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isPlanned) FontWeight.Bold else FontWeight.Normal,
                    color = if (isPlanned) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SubwayOptions(vm: MainViewModel) {
    val opts = (vm.journeys[Mode.SUBWAY] as? JourneyResult.Ok)?.options ?: return
    if (opts.isEmpty()) return
    val fastest = opts.minOf { it.arrive }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(onClick = vm::openTuner, shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
                Text("Tune", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
        opts.forEachIndexed { i, o ->
            val sel = i == vm.subwayOption
            Surface(
                onClick = { vm.selectSubwayOption(i) }, shape = CircleShape,
                color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                border = if (sel) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RouteBullets(o.legs.filterIsInstance<Leg.Ride>().map { it.route }, 18.dp)
                    Text("arrive ${Format.time(o.arrive)}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    val later = ((o.arrive - fastest) / 60).toInt()
                    if (later > 0) Text("+$later min", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Timeline(j: Journey, dest: Place) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        j.legs.forEach { leg ->
            when (leg) {
                is Leg.Walk -> StepsRow(
                    rail = Rail.Dotted(MaterialTheme.colorScheme.onSurfaceVariant),
                    icon = { Icon(modeIcon(Mode.WALK), null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp)) },
                    title = "Walk ${Format.duration(leg.seconds)}",
                    subtitle = (if (leg.toName == "Destination") "to ${dest.name}" else if (leg.toName.startsWith("Transfer")) leg.toName else "to ${leg.toName}") +
                        " · " + Geo.formatDistance(leg.meters),
                    steps = leg.steps,
                )
                is Leg.Wait -> LegRow(Rail.None, { Icon(Icons.Rounded.Schedule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }) {
                    Text("Wait ${Format.duration(leg.seconds)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is Leg.Ride -> {
                    LegRow(Rail.Solid(Color(leg.route.color)), { RouteBullet(leg.route, 28.dp) }) {
                        Text("${leg.route.name} toward ${leg.headsign}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${leg.from.name} · ${Format.time(leg.depart)}", style = MaterialTheme.typography.bodyMedium)
                            if (leg.live) { Spacer(Modifier.width(8.dp)); LiveBadge() }
                        }
                        Text("${leg.stops} stop${if (leg.stops == 1) "" else "s"} · ${Format.duration(leg.seconds)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Get off at ${leg.to.name} · ${Format.time(leg.arrive)}", style = MaterialTheme.typography.bodyMedium)
                        if (leg.alsoRoutes.isNotEmpty()) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Also ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            RouteBullets(leg.alsoRoutes, 18.dp)
                        }
                        if (leg.times.size > 1) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Next trains  ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TimesRow(leg.times, leg.depart)
                        }
                    }
                }
                is Leg.Bike -> StepsRow(
                    rail = Rail.Solid(CitiBlue),
                    icon = { Icon(modeIcon(Mode.BIKE), null, tint = CitiBlue, modifier = Modifier.size(22.dp)) },
                    title = "Citi Bike ${Format.duration(leg.seconds)}",
                    subtitle = "${leg.fromDock} → ${leg.toDock} · ${Geo.formatDistance(leg.meters)}",
                    steps = leg.steps,
                )
            }
        }
        LegRow(Rail.None, { Icon(Icons.Rounded.Flag, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }) {
            Text(dest.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text("Arrive ${Format.time(j.arrive)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private sealed interface Rail {
    data object None : Rail
    data class Solid(val color: Color) : Rail
    data class Dotted(val color: Color) : Rail
}

@Composable
private fun LegRow(rail: Rail, icon: @Composable () -> Unit, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(Modifier.width(40.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(32.dp), contentAlignment = Alignment.Center) { icon() }
            RailLine(rail, Modifier.weight(1f))
        }
        Column(Modifier.weight(1f).padding(start = 8.dp, top = 6.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
    }
}

@Composable
private fun RailLine(rail: Rail, modifier: Modifier) {
    val w: Dp = if (rail is Rail.Solid) 6.dp else 3.dp
    Canvas(modifier.width(w).padding(vertical = 2.dp)) {
        val x = size.width / 2
        when (rail) {
            is Rail.Solid -> drawLine(rail.color, Offset(x, 0f), Offset(x, size.height), size.width, StrokeCap.Round)
            is Rail.Dotted -> drawLine(rail.color.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), size.width, StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, size.width * 2.4f)))
            Rail.None -> {}
        }
    }
}

@Composable
private fun StepsRow(rail: Rail, icon: @Composable () -> Unit, title: String, subtitle: String, steps: List<app.disha.routing.Step>) {
    var open by remember { mutableStateOf(false) }
    LegRow(rail, icon) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (steps.size > 2) {
            Row(Modifier.clickable { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (open) "Hide steps" else "${steps.size} steps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
            if (open) steps.forEach { s ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(maneuverIcon(s.type), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.instruction, style = MaterialTheme.typography.bodyMedium)
                        if (s.meters > 1) Text(Geo.formatDistance(s.meters), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** A blinking green dot: this train's time is live. */
@Composable
private fun LiveBadge() {
    val pulse by rememberInfiniteTransition(label = "live").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    Box(Modifier.semantics { contentDescription = "Live" }.size(8.dp).alpha(pulse).background(Color(0xFF1DB954), CircleShape))
}
