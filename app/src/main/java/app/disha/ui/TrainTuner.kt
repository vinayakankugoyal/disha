package app.disha.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.disha.MainViewModel
import app.disha.routing.Journey
import app.disha.routing.Leg
import app.disha.routing.TrainPrefs
import kotlin.math.ceil
import kotlin.math.roundToInt

private val TransferColor = Color(0xFFFF9F1C)
private val WalkingColor = Color(0xFF8D99AE)
private val ReachColor = Color(0xFF3A86FF)
private val LaneHeight = 31.dp
private val LabelWidth = 86.dp // rank and line icons, before the bar

/**
 * The Train tuner: the subway options race as bars along a clock, and the knobs that rank them.
 * Bars are the real trip; striped tails are the penalties; the black tick is where each one finishes
 * after them. Lowest finish wins and becomes the main option.
 *
 * A full page rather than a sheet, so no drag can close it by accident: only back or Done do. All
 * three knobs stay put at the top, in plain sight and clear of the screen's curved edges; the race
 * under them scrolls on its own.
 */
@Composable
fun TrainTuner(vm: MainViewModel, onDismiss: () -> Unit) {
    val p = vm.trainPrefs
    var walkLimit by remember { mutableFloatStateOf(p.walkLimitMin.toFloat()) }
    val appear = remember { MutableTransitionState(false).apply { targetState = true } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AnimatedVisibility(appear, enter = slideInVertically { it / 8 } + fadeIn()) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close") }
                        Box(
                            Modifier.size(34.dp).background(Brush.linearGradient(listOf(Color(0xFF7C5CFF), Color(0xFFFF6B6B))), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp), tint = Color.White) }
                        Spacer(Modifier.width(10.dp))
                        Text("Train tuner", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (vm.replanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        TextButton(onClick = onDismiss) { Text("Done", fontWeight = FontWeight.Bold) }
                    }

                    // Presets and knobs stay put; only the race under them scrolls.
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TrainPrefs.Preset.entries.forEach { preset ->
                                FilterChip(selected = p.preset == preset, onClick = { vm.tuneTrains(vm.trainPrefs.with(preset)) }, label = { Text(preset.label) })
                            }
                        }

                        Knob(Icons.Rounded.SyncAlt, TransferColor, "Transfer penalty", "+${minutes(p.transferMin)} min per transfer") {
                            ThinSlider(p.transferMin, 0f..10f, 19, TransferColor, { vm.tuneTrains(vm.trainPrefs.copy(transferMin = (it * 2).roundToInt() / 2f)) })
                        }
                        Knob(Icons.AutoMirrored.Rounded.DirectionsWalk, WalkingColor, "Walking penalty", "+${(p.walkExtra * 100).roundToInt()}% on walking time") {
                            ThinSlider(p.walkExtra, 0f..1f, 19, WalkingColor, { vm.tuneTrains(vm.trainPrefs.copy(walkExtra = (it * 20).roundToInt() / 20f)) })
                        }
                        Knob(Icons.Rounded.NearMe, ReachColor, "Walk to a station", "Up to ${walkLimit.roundToInt()} min") {
                            ThinSlider(walkLimit, 5f..20f, 14, ReachColor, { walkLimit = it }, { vm.tuneTrains(vm.trainPrefs.copy(walkLimitMin = walkLimit.roundToInt())) })
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 12.dp))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 48.dp)) {
                        Race(vm)
                        Legend(Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

/**
 * A slim slider: a thin track and a round handle in [color], still a full finger's height to grab.
 * Kept in from the screen edges and excluded from the system back gesture, so dragging toward an
 * edge moves the slider instead of going back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThinSlider(
    value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, color: Color,
    onChange: (Float) -> Unit, onDone: (() -> Unit)? = null,
) {
    Slider(
        value = value, onValueChange = onChange, onValueChangeFinished = onDone, valueRange = range, steps = steps,
        modifier = Modifier.padding(horizontal = 12.dp).systemGestureExclusion(),
        thumb = { Box(Modifier.size(22.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape).border(5.dp, color, CircleShape)) },
        track = { state ->
            val f = ((state.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(color.copy(alpha = 0.2f), cornerRadius = r)
                drawRoundRect(color, size = Size(size.width * f, size.height), cornerRadius = r)
            }
        },
    )
}

/** The options as lanes, best on top, sliding into their new places as the knobs move. */
@Composable
private fun Race(vm: MainViewModel, modifier: Modifier = Modifier) {
    val p = vm.trainPrefs
    val now = vm.plannedAt
    val all = remember(vm.subwayCandidates, p) { p.ordered(vm.subwayCandidates, now) }
    if (all.isEmpty()) {
        Text("Plan a subway trip to see it race.", modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val shown = minOf(all.size, TrainPrefs.MAX_OPTIONS)
    val scores = all.map { p.score(it, now) }
    val end = scores.take(shown).maxOf { it.arrive + it.transfers + it.walking }
    val axis by animateFloatAsState(ceil(end / 10f) * 10f + 2f, tween(450), label = "axis")

    Column(modifier) {
        val step = when { axis <= 70f -> 10; axis <= 140f -> 20; else -> 30 } // minutes between clock labels
        Axis(now, axis, step)
        Box(Modifier.fillMaxWidth().height(LaneHeight * shown).clipToBounds()) {
            all.forEachIndexed { i, j ->
                key(TrainPrefs.lines(j)) {
                    val y by animateDpAsState(LaneHeight * i, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "lane")
                    Lane(j, scores[i], i, axis, step, now, Modifier.offset { IntOffset(0, y.roundToPx()) }.height(LaneHeight))
                }
            }
        }
    }
}

/** Clock times along the top, every [step] minutes from now. */
@Composable
private fun Axis(now: Long, axis: Float, step: Int) {
    val measurer = rememberTextMeasurer()
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.fillMaxWidth().padding(start = LabelWidth).height(16.dp)) {
        val style = TextStyle(fontSize = 10.sp, color = color)
        var m = 0
        while (m <= axis) {
            val label = if (m == 0) "now" else Format.clock(now + m * 60L)
            val w = measurer.measure(label, style).size.width
            val x = (m / axis * size.width - w / 2f).coerceIn(0f, size.width - w)
            drawText(measurer, label, Offset(x, 0f), style)
            m += step
        }
    }
}

@Composable
private fun Lane(j: Journey, s: TrainPrefs.Score, rank: Int, axis: Float, step: Int, now: Long, modifier: Modifier) {
    val rides = j.legs.filterIsInstance<Leg.Ride>()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(LabelWidth), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(20.dp).background(if (rank == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (rank == 0) Icon(Icons.Rounded.Flag, "Winner", Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onPrimary)
                else Text("${rank + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(6.dp))
            RouteBullets(rides.map { it.route }, if (rides.size > 3) 13.dp else 16.dp)
        }
        Box(Modifier.weight(1f)) { Bar(j, s, axis, step, now) }
    }
}

/** The trip along the clock: walking dots, waits, each train in its colour, then the penalty tails and the finish tick. */
@Composable
private fun Bar(j: Journey, s: TrainPrefs.Score, axis: Float, step: Int, now: Long) {
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val h = size.height
        fun x(min: Float) = (min / axis * size.width).coerceIn(0f, size.width)
        fun m(epoch: Long) = (epoch - now) / 60f
        fun span(a: Float, b: Float, color: Color, round: Float = 0f) =
            drawRoundRect(color, Offset(x(a), 0f), Size((x(b) - x(a)).coerceAtLeast(0f), h), CornerRadius(round))

        drawRoundRect(ink.copy(alpha = 0.05f), size = size, cornerRadius = CornerRadius(h / 2))
        var g = step.toFloat()
        while (g < axis) { drawLine(ink.copy(alpha = 0.08f), Offset(x(g), -4f), Offset(x(g), h + 4f), 1f); g += step }

        val arrive = m(j.arrive)
        span(m(j.depart), arrive, ink.copy(alpha = 0.12f))
        var cursor = j.depart
        j.legs.forEachIndexed { idx, leg ->
            when (leg) {
                is Leg.Ride -> { span(m(leg.depart), m(leg.arrive), Color(leg.route.color), h / 3); cursor = leg.arrive }
                is Leg.Wait -> {
                    val next = j.legs.drop(idx + 1).firstOrNull { it is Leg.Ride } as? Leg.Ride
                    val until = next?.depart ?: (cursor + leg.seconds)
                    span(m(until - leg.seconds), m(until), ink.copy(alpha = 0.25f))
                }
                is Leg.Walk -> {
                    val (a, b) = if (idx == j.legs.lastIndex) (j.arrive - leg.seconds) to j.arrive else cursor to (cursor + leg.seconds)
                    dots(x(m(a)), x(m(b)), ink.copy(alpha = 0.6f))
                    cursor = b
                }
                else -> {}
            }
        }

        var t = arrive
        if (s.transfers > 0f) { stripes(x(t), x(t + s.transfers), TransferColor); t += s.transfers }
        if (s.walking > 0f) { stripes(x(t), x(t + s.walking), WalkingColor); t += s.walking }
        val finish = x(t)
        drawLine(ink, Offset(finish, -5f), Offset(finish, h + 5f), 3.dp.toPx(), StrokeCap.Round)
    }
}

private fun DrawScope.dots(from: Float, to: Float, color: Color) {
    val step = 5.dp.toPx()
    var x = from + step / 2
    while (x < to) { drawCircle(color, 1.6.dp.toPx(), Offset(x, size.height / 2)); x += step }
}

private fun DrawScope.stripes(from: Float, to: Float, color: Color) {
    if (to <= from) return
    val h = size.height
    clipRect(from, 0f, to, h) {
        drawRect(color.copy(alpha = 0.22f), Offset(from, 0f), Size(to - from, h))
        var x = from - h
        while (x < to) { drawLine(color, Offset(x, h), Offset(x + h, 0f), 2.dp.toPx()); x += 5.dp.toPx() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LegendItem("walk") { dots(0f, size.width, ink.copy(alpha = 0.6f)) }
        LegendItem("wait") { drawRect(ink.copy(alpha = 0.25f)) }
        LegendItem("train") { drawRoundRect(Color(0xFF0039A6), cornerRadius = CornerRadius(size.height / 3)) }
        LegendItem("transfer penalty") { stripes(0f, size.width, TransferColor) }
        LegendItem("walking penalty") { stripes(0f, size.width, WalkingColor) }
        LegendItem("finish") { drawLine(ink, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 3.dp.toPx(), StrokeCap.Round) }
    }
}

@Composable
private fun LegendItem(label: String, draw: DrawScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(18.dp).height(8.dp), onDraw = draw)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Knob(icon: ImageVector, color: Color, title: String, value: String, slider: @Composable () -> Unit) {
    Column(Modifier.padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = color)
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.Bold)
        }
        slider()
    }
}


/** 2 → "2", 2.5 → "2.5". */
private fun minutes(m: Float) = if (m % 1f == 0f) m.roundToInt().toString() else "%.1f".format(m)
