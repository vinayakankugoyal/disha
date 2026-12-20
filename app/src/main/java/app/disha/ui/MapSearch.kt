package app.disha.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsSubway
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.disha.MainViewModel
import app.disha.data.Geo
import app.disha.data.LatLon
import app.disha.data.Place
import app.disha.data.SubwayData
import app.disha.data.sameAs
import kotlinx.coroutines.delay
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** One search result, shown both as a pin on the map and as a card under it. */
data class SearchItem(val place: Place, val title: String, val subtitle: String, val icon: ImageVector, val color: Color)

/** Each result gets its own colour, so a card and its pin are easy to match up. Saved places stay gold. */
private val PinColors = listOf(0xFFFF6B6B, 0xFF7C5CFF, 0xFF00B8A9, 0xFFFF9F1C, 0xFFFF5DA2, 0xFF3A86FF).map { Color(it) }

/** What the map search shows: saved places and recents before you type, then matching saved places and results. */
fun searchItems(vm: MainViewModel): List<SearchItem> {
    val q = vm.query.trim().lowercase()
    val saved = if (q.isEmpty()) vm.saved else vm.saved.filter { q in it.nickname.lowercase() || q in it.place.name.lowercase() }
    val others = if (q.isEmpty()) vm.recents.filter { vm.savedFor(it) == null }
    else vm.results.filterNot { r -> saved.any { it.place.sameAs(r) } }
    return saved.map { SearchItem(it.place, it.nickname, if (it.nickname != it.place.name) it.place.name else it.place.address, savedIcon(it.nickname), Gold) } +
        others.mapIndexed { i, p ->
            val icon = when {
                p.kind == Place.Kind.STATION -> Icons.Rounded.DirectionsSubway
                q.isEmpty() -> Icons.Rounded.History
                else -> Icons.Rounded.Place
            }
            SearchItem(p, p.name, p.address, icon, PinColors[i % PinColors.size])
        }
}

/** The item for a place being flown to that isn't in the list (a home-screen chip or a star on the map). */
fun flyingItem(vm: MainViewModel, p: Place): SearchItem =
    SearchItem(p, vm.displayName(p), p.address, vm.savedFor(p)?.let { savedIcon(it.nickname) } ?: Icons.Rounded.Place, if (vm.savedFor(p) != null) Gold else PinColors[0])

/**
 * The search box floating over the map, and a row of result cards above the keyboard.
 * Reports where the map is left uncovered ([onTop], [onBottom]: pixels from each edge),
 * so the camera can fit the pins into that window.
 */
@Composable
fun MapSearch(
    vm: MainViewModel, subway: SubwayData?, items: List<SearchItem>, list: LazyListState, focused: Int, picking: Boolean,
    screenHeight: Int, onTop: (Int) -> Unit, onBottom: (Int) -> Unit, onPick: (SearchItem) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().onGloballyPositioned { onTop((it.positionInRoot().y + it.size.height).roundToInt()) }) {
            SearchField(vm, "Search places, addresses, stations", shadow = 8.dp, onSubmit = { items.firstOrNull()?.let(onPick) }, listView = false)
        }
        LaunchedEffect(items) { if (items.isNotEmpty()) list.scrollToItem(0) }
        AnimatedVisibility(
            !picking, Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            Column(
                Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(bottom = 12.dp)
                    .onGloballyPositioned { onBottom(screenHeight - it.positionInRoot().y.roundToInt()) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val note = when {
                    vm.searchError != null -> vm.searchError
                    vm.query.isNotEmpty() && !vm.searching && items.isEmpty() && vm.query.trim().length >= 2 -> "No matches in New York City"
                    vm.query.isEmpty() && items.isEmpty() -> "Try a station, a place like MoMA, or an address"
                    else -> null
                }
                if (note != null) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp, modifier = Modifier.padding(bottom = 8.dp)) {
                    Text(note, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                LazyRow(
                    state = list, flingBehavior = rememberSnapFlingBehavior(list),
                    contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(items, key = { _, it -> it.place.name + it.place.address + it.place.pos }) { i, item ->
                        ResultCard(item, vm.location, subway, focused == i) { onPick(item) }
                    }
                }
            }
        }
    }
}


@Composable
private fun ResultCard(item: SearchItem, here: LatLon?, subway: SubwayData?, focused: Boolean, onClick: () -> Unit) {
    val routes = lines(item.place, subway).takeIf { item.title == item.place.name }.orEmpty()
    Surface(
        onClick = onClick, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface,
        shadowElevation = if (focused) 10.dp else 4.dp, border = if (focused) BorderStroke(2.dp, item.color) else null,
        modifier = Modifier.width(268.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(item.color, CircleShape), contentAlignment = Alignment.Center) {
                Icon(item.icon, null, tint = Color.White, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (routes.isNotEmpty()) RouteBullets(routes, 16.dp)
                else if (item.subtitle.isNotEmpty()) Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            here?.let {
                Text(Geo.formatDistance(Geo.distance(it, item.place.pos)), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/**
 * The results as pins standing on the map. Each one pops up with a bounce (a little after the one
 * before), the focused one grows and shows its name, and tapping a pin picks it.
 * [camera] changes whenever the map moves, so the pins follow it.
 */
@Composable
fun SearchPins(map: MapLibreMap, items: List<SearchItem>, focused: Int, flying: Place?, camera: Int, onPick: (SearchItem) -> Unit) {
    val shown = if (flying != null) items.filter { it.place.sameAs(flying) } else items
    Box(Modifier.fillMaxSize()) {
        // Draw the focused pin last so it sits on top of its neighbours.
        val order = shown.indices.sortedBy { if (flying == null && it == focused) 1 else 0 }
        for (i in order) {
            val item = shown[i]
            key(item.place.name, item.place.pos) {
                val pt = map.projection.toScreenLocation(LatLng(item.place.pos.lat, item.place.pos.lon))
                Pin(item, i, big = flying != null || i == focused, Modifier.anchorAt(pt.x, pt.y)) { onPick(item) }
            }
        }
    }
}

/** Places a pin so the tip of its tail is at ([x], [y]) on the map. */
private fun Modifier.anchorAt(x: Float, y: Float) = layout { m, c ->
    val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
    layout(p.width, p.height) { p.place((x - p.width / 2f).roundToInt(), (y - p.height).roundToInt()) }
}

@Composable
private fun Pin(item: SearchItem, index: Int, big: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(index * 45L); appear.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 420f)) }
    val grow by animateFloatAsState(if (big) 1.22f else 0.92f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "pin")
    Column(
        modifier
            .graphicsLayer { val s = appear.value * grow; scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0.5f, 1f) }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (big) Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp, modifier = Modifier.padding(bottom = 4.dp)) {
            Text(item.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp).padding(horizontal = 10.dp, vertical = 5.dp))
        }
        Box(
            Modifier.size(38.dp).shadow(6.dp, CircleShape).background(item.color, CircleShape).border(2.5.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(item.icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
        Canvas(Modifier.size(12.dp, 8.dp)) {
            val tail = Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height); close() }
            drawPath(tail, Color.White)
        }
    }
}

/** The card under the middle of the row: its pin is the one that grows. */
fun centeredCard(list: LazyListState): Int {
    val info = list.layoutInfo
    val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - mid) }?.index ?: 0
}
