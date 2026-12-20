package app.disha.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.disha.MainViewModel
import app.disha.data.Geo
import app.disha.data.LatLon
import app.disha.data.SubwayState
import app.disha.data.Place
import app.disha.data.sameAs
import app.disha.map.MapStyle
import app.disha.map.RouteGeoJson
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Polygon
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource

private val MIDTOWN = LatLng(40.7549, -73.9840)
private val NYC = LatLngBounds.from(40.92, -73.68, 40.48, -74.27)
private const val TILT_3D = 60.0
private const val MANHATTAN_GRID = 29.0 // avenues point straight up at this bearing
private const val HIGHLIGHT_DESTINATION = false // paint the destination's building orange (off for now)

@Composable
fun MapScreen(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dark = isSystemInDarkTheme()
    val mapView = rememberMapView()
    val subway by vm.subway.collectAsStateWithLifecycle()
    val accent = MaterialTheme.colorScheme.primary

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var bearing by remember { mutableDoubleStateOf(MANHATTAN_GRID) }
    var tilt by remember { mutableDoubleStateOf(TILT_3D) }
    var hasLocation by remember { mutableStateOf(hasLocationPermission(context)) }
    var flewToUser by remember { mutableStateOf(false) }
    var sheetPx by remember { mutableIntStateOf(0) }
    var topPx by remember { mutableIntStateOf(0) }
    var navIndex by remember { mutableIntStateOf(0) }
    var sheetExpanded by remember { mutableStateOf(false) }
    // Map search: results as pins, the camera fitting them as you type, and a swoop onto the one you pick.
    var camera by remember { mutableIntStateOf(0) } // ticks on every camera move, so pins follow the map
    var flying by remember { mutableStateOf<Place?>(null) }
    var searchTop by remember { mutableIntStateOf(0) }
    var searchBottom by remember { mutableIntStateOf(0) }
    val resultList = rememberLazyListState()
    val focusedCard by remember { derivedStateOf { centeredCard(resultList) } }
    val mapSearch = vm.searchOpen && vm.searchingFor == MainViewModel.Target.DESTINATION && !vm.searchAsList
    val items = if (mapSearch) searchItems(vm) else emptyList()
    val keyboard = LocalSoftwareKeyboardController.current
    val navBottomPx = WindowInsets.navigationBars.getBottom(density).coerceAtLeast(48)
    val journey = vm.shownJourney()
    val instructions = remember(journey, vm.navigating) { if (vm.navigating && journey != null) instructionsFor(journey, vm.displayName(vm.destination)) else emptyList() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> hasLocation = r.values.any { it } }
    LaunchedEffect(Unit) {
        if (!hasLocation) permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    BackHandler(enabled = vm.searchOpen || vm.navigating || vm.destination != null) {
        when {
            vm.searchOpen -> vm.closeSearch()
            vm.navigating -> vm.stopNavigation()
            else -> vm.clear()
        }
    }

    // Load (or reload, when the phone switches between light and dark) the map style.
    LaunchedEffect(map, dark) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromJson(MapStyle.json(context, dark))) { style = it }
    }

    LaunchedEffect(style, subway) {
        val s = style ?: return@LaunchedEffect
        val ready = subway as? SubwayState.Ready ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>("subway")?.setGeoJson(ready.linesGeoJson)
        s.getSourceAs<GeoJsonSource>("stations")?.setGeoJson(ready.stationsGeoJson)
    }

    // Draw the chosen route; fade the rest of the subway map behind it, and frame the whole trip.
    LaunchedEffect(vm.destination) { sheetExpanded = false }
    LaunchedEffect(style, journey, vm.destination, dark) {
        val s = style ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>("route")?.setGeoJson(RouteGeoJson.lines(journey))
        s.getSourceAs<GeoJsonSource>("marks")?.setGeoJson(RouteGeoJson.marks(journey, vm.location, vm.destination))
        // Mute the rest of the subway map behind the route. (Recolour rather than fade: overlapping
        // branch shapes would stack semi-transparent lines back up to full strength.)
        val muted = if (dark) "#262C38" else "#D6D1C8"
        val lineColor = if (journey != null) PropertyFactory.lineColor(muted) else PropertyFactory.lineColor(Expression.get("color"))
        s.getLayer("subway-line")?.setProperties(lineColor)
        s.getLayer("station")?.setProperties(PropertyFactory.circleOpacity(if (journey != null) 0.35f else 1f), PropertyFactory.circleStrokeOpacity(if (journey != null) 0.35f else 1f))
        s.getLayer("station-label")?.setProperties(PropertyFactory.textOpacity(if (journey != null) 0f else 1f))
        if (vm.navigating) return@LaunchedEffect
        val pts = journey?.legs?.flatMap { it.path }.orEmpty() + listOfNotNull(vm.destination?.pos)
        if (pts.isEmpty()) return@LaunchedEffect
        delay(120) // let the sheet measure itself first
        frame(m, pts, density.density, topPx, sheetPx)
    }

    // Gold stars for saved places. The one you're heading to already has the destination pin,
    // and they all step aside while navigating.
    val star = remember(density) { starBitmap(density.density) }
    LaunchedEffect(style, vm.saved, vm.destination, vm.navigating, vm.searchOpen, flying) {
        val s = style ?: return@LaunchedEffect
        if (s.getImage("star") == null) s.addImage("star", star)
        val dest = vm.destination
        val hide = vm.navigating || vm.searchOpen || flying != null // search draws its own pins
        val shown = if (hide) emptyList() else vm.saved.withIndex().filterNot { dest != null && it.value.place.sameAs(dest) }
        s.getSourceAs<GeoJsonSource>("saved")?.setGeoJson(RouteGeoJson.saved(shown))
    }

    // As results come in, ease the camera to fit their pins between the search box and the cards:
    // wide while the search is vague, closing in as it narrows.
    val itemsKey = items.map { it.place.pos }
    LaunchedEffect(mapSearch, itemsKey, searchTop, searchBottom) {
        val m = map ?: return@LaunchedEffect
        if (!mapSearch || flying != null || itemsKey.isEmpty() || searchBottom == 0) return@LaunchedEffect
        delay(150)
        val b = LatLngBounds.Builder().apply {
            itemsKey.forEach { include(LatLng(it.lat, it.lon)) }
            if (itemsKey.size == 1) itemsKey[0].let { include(LatLng(it.lat + 0.003, it.lon + 0.003)); include(LatLng(it.lat - 0.003, it.lon - 0.003)) }
        }.build()
        val pad = (40 * density.density).toInt()
        val cam = m.getCameraForLatLngBounds(b, intArrayOf(pad, searchTop + pad * 2, pad, searchBottom + pad), m.cameraPosition.bearing, 50.0) ?: return@LaunchedEffect
        m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(cam).zoom(cam.zoom.coerceAtMost(16.2)).build()), 900)
    }

    // Picking a place: drop the keyboard, swoop down onto it in 3D, then open directions there.
    LaunchedEffect(flying) {
        val p = flying ?: return@LaunchedEffect
        keyboard?.hide()
        map?.let { m ->
            val swoop = CameraPosition.Builder().target(LatLng(p.pos.lat, p.pos.lon)).zoom(17.3).tilt(62.0)
                .bearing(m.cameraPosition.bearing + 40).padding(0.0, 0.0, 0.0, 0.0).build()
            suspendCancellableCoroutine { done ->
                m.animateCamera(CameraUpdateFactory.newCameraPosition(swoop), 1700, object : MapLibreMap.CancelableCallback {
                    override fun onFinish() { if (done.isActive) done.resume(Unit) }
                    override fun onCancel() { if (done.isActive) done.resume(Unit) }
                })
            }
            delay(350)
        }
        vm.goTo(p)
        flying = null
    }

    // Paint the destination's building orange: find it once its tiles are on screen.
    var destBuilding by remember { mutableStateOf<Set<Long>>(emptySet()) }
    DisposableEffect(map, style, vm.destination) {
        destBuilding = emptySet()
        val m = map; val s = style; val d = vm.destination
        if (!HIGHLIGHT_DESTINATION || m == null || s == null || d == null || d.kind != Place.Kind.PLACE) return@DisposableEffect onDispose {}
        val look = MapLibreMap.OnCameraIdleListener { if (destBuilding.isEmpty()) destBuilding = buildingAt(m, s, d.pos) }
        m.addOnCameraIdleListener(look)
        look.onCameraIdle()
        onDispose { m.removeOnCameraIdleListener(look) }
    }
    LaunchedEffect(style, destBuilding) {
        val s = style ?: return@LaunchedEffect
        val isDest = Expression.any(*(destBuilding.ifEmpty { setOf(-1L) }).map { idIs(it) }.toTypedArray())
        val shown = Expression.all(Expression.not(Expression.has("hide_3d")), Expression.not(isDest))
        for (layer in listOf("building-3d", "building-3d-night", "building-roof")) (s.getLayer(layer) as? FillExtrusionLayer)?.setFilter(shown)
        (s.getLayer("building-dest") as? FillExtrusionLayer)?.setFilter(Expression.all(Expression.not(Expression.has("hide_3d")), isDest))
    }

    // Track where the user is, for routing and the navigation banner.
    LaunchedEffect(style, hasLocation) {
        val m = map; val s = style
        if (m == null || s == null || !hasLocation) return@LaunchedEffect
        enableLocation(context, m, s, accent.toArgb())
        while (true) {
            m.locationComponent.lastKnownLocation?.let { loc ->
                val p = LatLon(loc.latitude, loc.longitude)
                vm.updateLocation(p)
                if (!flewToUser) {
                    flewToUser = true
                    if (vm.destination == null && NYC.contains(LatLng(p.lat, p.lon))) m.animateCamera(CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(15.6).tilt(TILT_3D).bearing(m.cameraPosition.bearing).build()), 1800)
                }
            }
            delay(if (vm.navigating) 1000 else 3000)
        }
    }

    // Navigation: follow the user in 3D and step through instructions as they reach each one.
    LaunchedEffect(vm.navigating, style) {
        val m = map ?: return@LaunchedEffect
        if (style == null || !m.locationComponent.isLocationComponentActivated) return@LaunchedEffect
        val buildings = listOf("building-3d", "building-3d-night", "building-roof").mapNotNull { style?.getLayer(it) }
        if (vm.navigating) {
            navIndex = 0
            // Keep the user in the lower part of the screen so they see what's ahead,
            // and let the route show through buildings.
            m.moveCamera(CameraUpdateFactory.paddingTo(0.0, (mapView.height * 0.42), 0.0, sheetPx.toDouble()))
            buildings.forEach { it.setProperties(PropertyFactory.fillExtrusionOpacity(0.55f)) }
            // Swoop down to street level, then keep the camera on the user, facing where they face.
            m.locationComponent.setCameraMode(CameraMode.TRACKING_COMPASS, 1500, 16.9, null, TILT_3D, null)
            m.locationComponent.renderMode = RenderMode.COMPASS
        } else {
            m.locationComponent.cameraMode = CameraMode.NONE
            m.moveCamera(CameraUpdateFactory.paddingTo(0.0, 0.0, 0.0, 0.0))
            buildings.forEach { it.setProperties(PropertyFactory.fillExtrusionOpacity(1f)) }
        }
    }
    LaunchedEffect(vm.location, instructions) {
        val here = vm.location ?: return@LaunchedEffect
        while (navIndex < instructions.size - 1 && Geo.distance(here, instructions[navIndex].pos) < 25) navIndex++
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.apply {
                    getMapAsync { m ->
                        m.cameraPosition = CameraPosition.Builder().target(MIDTOWN).zoom(15.2).tilt(TILT_3D).bearing(MANHATTAN_GRID).build()
                        m.uiSettings.apply {
                            isCompassEnabled = false
                            isLogoEnabled = false
                            isAttributionEnabled = true
                            setAttributionMargins(navBottomPx / 3, 0, 0, navBottomPx + navBottomPx / 3)
                        }
                        m.addOnCameraMoveListener {
                            bearing = m.cameraPosition.bearing
                            tilt = m.cameraPosition.tilt
                            camera++
                        }
                        // Tap a saved place's star for directions there.
                        m.addOnMapClickListener { at ->
                            val p = m.projection.toScreenLocation(at)
                            val r = 22 * density.density
                            val hit = m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), "saved").firstOrNull()
                            val saved = hit?.getNumberProperty("i")?.toInt()?.let { vm.saved.getOrNull(it) } ?: return@addOnMapClickListener false
                            flying = saved.place
                            true
                        }
                        map = m
                    }
                }
            },
        )

        // Soft fade under the status bar so the clock and icons stay readable over the map.
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Box(
            Modifier.fillMaxWidth().height(topInset + 40.dp).background(
                Brush.verticalGradient(0f to MaterialTheme.colorScheme.background.copy(alpha = 0.92f), 0.55f to MaterialTheme.colorScheme.background.copy(alpha = 0.7f), 1f to Color.Transparent)
            )
        )

        // Top: search bar, or the next instruction while navigating.
        Column(
            Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).onSizeChanged { topPx = it.height },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                vm.navigating && instructions.isNotEmpty() -> NavBanner(instructions[navIndex.coerceAtMost(instructions.lastIndex)], vm.location)
                vm.destination == null && !vm.searchOpen && flying == null -> {
                    SearchBar(onClick = { vm.openSearch() })
                    if (vm.recents.isNotEmpty() || vm.saved.isNotEmpty()) PlaceChips(vm) { flying = it }
                }
            }
            SubwayStatus(subway, onRetry = vm::loadSubway, modifier = Modifier.align(Alignment.CenterHorizontally))
        }

        // Floating map buttons sit just above whatever sheet is showing.
        val controlsBottom by animateDpAsState(with(density) { sheetPx.toDp() } + 16.dp, label = "controls")
        if (!(sheetExpanded && vm.destination != null && !vm.navigating) && !vm.searchOpen && flying == null) Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = controlsBottom).let { if (sheetPx == 0) it.navigationBarsPadding() else it },
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.End,
        ) {
            AnimatedVisibility(visible = bearing % 360.0 > 0.5 && bearing % 360.0 < 359.5, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                MapButton(onClick = { map?.animateCamera(CameraUpdateFactory.bearingTo(0.0), 500) }) {
                    Icon(Icons.Rounded.Navigation, "Point north", Modifier.rotate(-bearing.toFloat()), tint = Color(0xFFE5484D))
                }
            }
            if (!vm.navigating) MapButton(onClick = {
                val m = map ?: return@MapButton
                val target = if (tilt > 10) 0.0 else TILT_3D
                m.animateCamera(CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder(m.cameraPosition).tilt(target).zoom(m.cameraPosition.zoom.coerceAtLeast(if (target > 0) 15.0 else 0.0)).build()), 700)
            }) {
                Text(if (tilt > 10) "2D" else "3D", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            MapButton(onClick = {
                val m = map ?: return@MapButton
                if (!hasLocation) {
                    permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    return@MapButton
                }
                if (vm.navigating) { m.locationComponent.cameraMode = CameraMode.TRACKING_COMPASS; return@MapButton }
                val loc = m.locationComponent.takeIf { it.isLocationComponentActivated }?.lastKnownLocation ?: return@MapButton
                m.animateCamera(CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(loc.latitude, loc.longitude)).zoom(16.5).tilt(TILT_3D).bearing(m.cameraPosition.bearing).build()), 1200)
            }) {
                Icon(Icons.Rounded.MyLocation, "My location", tint = accent)
            }
        }

        // Bottom: directions, or the trip bar while navigating.
        Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { sheetPx = it.height }) {
            when {
                vm.navigating && journey != null -> NavBottomBar(journey, onEnd = vm::stopNavigation)
                vm.destination != null -> DirectionsSheet(vm, sheetExpanded, { sheetExpanded = it })
            }
        }

        // Searching for where to go happens on the map; choosing a starting point keeps the full list.
        val m = map
        if (m != null && (mapSearch || flying != null)) {
            val pins = flying?.let { f -> items.filter { it.place.sameAs(f) }.ifEmpty { listOf(flyingItem(vm, f)) } } ?: items
            SearchPins(m, pins, if (flying != null) 0 else focusedCard, flying, camera) { flying = it.place }
        }
        if (mapSearch) MapSearch(
            vm, (subway as? SubwayState.Ready)?.data, items, resultList, focusedCard, picking = flying != null,
            screenHeight = mapView.height, onTop = { searchTop = it }, onBottom = { searchBottom = it }, onPick = { flying = it.place },
        )
        AnimatedVisibility(vm.searchOpen && !mapSearch && flying == null, enter = fadeIn() + slideInVertically { it / 12 }, exit = fadeOut() + slideOutVertically { it / 12 }) {
            SearchPanel(vm, (subway as? SubwayState.Ready)?.data) { p -> if (vm.searchingFor == MainViewModel.Target.DESTINATION) flying = p else vm.choose(p) }
        }
    }
}

private fun frame(m: MapLibreMap, pts: List<LatLon>, density: Float, topPx: Int, sheetPx: Int) {
    val pad = (48 * density).toInt()
    if (pts.size == 1) {
        m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(pts[0].lat, pts[0].lon)).zoom(15.5).tilt(45.0).build()), 1200)
        return
    }
    val b = LatLngBounds.Builder().apply { pts.forEach { include(LatLng(it.lat, it.lon)) } }.build()
    val cam = m.getCameraForLatLngBounds(b, intArrayOf(pad, topPx + pad, pad + (72 * density).toInt(), sheetPx + pad / 2), m.cameraPosition.bearing, 45.0) ?: return
    m.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 1400)
}

@Composable
private fun SearchBar(onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.height(58.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Text("Where to?", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Saved places, then recent ones, one tap from directions. */
@Composable
private fun PlaceChips(vm: MainViewModel, onPick: (Place) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        vm.saved.forEach { s -> PlaceChip(savedIcon(s.nickname), Gold, s.nickname) { onPick(s.place) } }
        vm.recents.filter { vm.savedFor(it) == null }.take(5).forEach { p ->
            PlaceChip(Icons.Rounded.History, MaterialTheme.colorScheme.onSurfaceVariant, p.name) { onPick(p) }
        }
    }
}

@Composable
private fun PlaceChip(icon: ImageVector, tint: Color, label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 3.dp) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = tint)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
        }
    }
}

@Composable
private fun MapButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp, modifier = Modifier.size(52.dp)) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun SubwayStatus(state: SubwayState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(state !is SubwayState.Ready, modifier, enter = fadeIn(), exit = fadeOut()) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp).width(260.dp)) {
                when (state) {
                    is SubwayState.Loading -> {
                        Text(state.message, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(8.dp))
                        if (state.progress != null) LinearProgressIndicator(progress = { state.progress }, Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    is SubwayState.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(state.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = onRetry) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Retry")
                        }
                    }
                    is SubwayState.Ready -> {}
                }
            }
        }
    }
}

@Composable
private fun rememberMapView(): MapView {
    val context = LocalContext.current
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return mapView
}

private fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
private fun enableLocation(context: Context, map: MapLibreMap, style: Style, accent: Int) {
    val options = LocationComponentOptions.builder(context)
        .foregroundTintColor(accent)
        .bearingTintColor(accent)
        .accuracyColor(accent)
        .accuracyAlpha(0.12f)
        .pulseEnabled(true)
        .pulseColor(accent)
        .build()
    map.locationComponent.apply {
        activateLocationComponent(
            LocationComponentActivationOptions.builder(context, style)
                .locationComponentOptions(options)
                .useDefaultLocationEngine(true)
                .build()
        )
        isLocationComponentEnabled = true
        renderMode = RenderMode.COMPASS
        cameraMode = CameraMode.NONE
    }
}

/**
 * The OpenStreetMap ids of the building at [p] (all its parts, for towers like the Chrysler Building
 * that are mapped as stacked pieces), once its map tiles are loaded. Falls back to the nearest
 * building within about 30 m when the point sits on the pavement outside.
 */
private fun buildingAt(m: MapLibreMap, s: Style, p: LatLon): Set<Long> {
    if (m.cameraPosition.zoom < 14 || !m.projection.visibleRegion.latLngBounds.contains(LatLng(p.lat, p.lon))) return emptySet()
    val source = s.getSourceAs<VectorSource>("omt") ?: return emptySet()
    val rings = source.querySourceFeatures(arrayOf("building"), null).mapNotNull { f ->
        if (f.hasProperty("hide_3d")) return@mapNotNull null
        val id = f.id()?.toLongOrNull() ?: return@mapNotNull null
        val polys = when (val g = f.geometry()) {
            is Polygon -> listOf(g.coordinates())
            is MultiPolygon -> g.coordinates()
            else -> return@mapNotNull null
        }
        id to polys.mapNotNull { it.firstOrNull()?.map { c -> LatLon(c.latitude(), c.longitude()) } }
    }
    val containing = rings.filter { (_, polys) -> polys.any { inside(p, it) } }.map { it.first }.toSet()
    if (containing.isNotEmpty()) return containing
    return rings.map { (id, polys) -> id to polys.flatten().minOf { Geo.distance(p, it) } }
        .filter { it.second < 30 }.minByOrNull { it.second }?.let { setOf(it.first) }.orEmpty()
}

/** The map marker for a saved place: a white star on a gold disc with a white rim and a soft shadow. */
private fun starBitmap(density: Float): Bitmap {
    val size = (34 * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val r = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0x47000000; c.drawCircle(r, r + 1.5f * density, r - 2f * density, paint)
    paint.color = android.graphics.Color.WHITE; c.drawCircle(r, r, r - 2.5f * density, paint)
    paint.color = Gold.toArgb(); c.drawCircle(r, r, r - 4.5f * density, paint)
    val outer = r * 0.5f; val inner = outer * 0.45f
    val path = Path()
    for (i in 0 until 10) {
        val a = Math.toRadians(-90.0 + i * 36.0)
        val len = if (i % 2 == 0) outer else inner
        val x = r + len * kotlin.math.cos(a).toFloat(); val y = r + len * kotlin.math.sin(a).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    paint.color = android.graphics.Color.WHITE; c.drawPath(path, paint)
    return bmp
}

/**
 * `id == [id]`. MapLibre's Android expressions store numbers as 32-bit floats, which can't hold
 * OpenStreetMap ids exactly, so compare the id in two halves that each fit.
 */
private fun idIs(id: Long): Expression {
    val half = Expression.literal(65536)
    return Expression.all(
        Expression.eq(Expression.floor(Expression.division(Expression.id(), half)), Expression.literal(id / 65536)),
        Expression.eq(Expression.mod(Expression.id(), half), Expression.literal(id % 65536)),
    )
}

private fun inside(p: LatLon, ring: List<LatLon>): Boolean {
    var hit = false
    var j = ring.size - 1
    for (i in ring.indices) {
        val a = ring[i]; val b = ring[j]
        if ((a.lat > p.lat) != (b.lat > p.lat) && p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon) hit = !hit
        j = i
    }
    return hit
}
