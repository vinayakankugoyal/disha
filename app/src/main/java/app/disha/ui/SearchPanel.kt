package app.disha.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.disha.MainViewModel
import app.disha.data.Geo
import app.disha.data.LatLon
import app.disha.data.Place
import app.disha.data.SubwayData

@Composable
fun SearchPanel(vm: MainViewModel, subway: SubwayData?) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val forOrigin = vm.searchingFor == MainViewModel.Target.ORIGIN

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().imePadding()) {
            Surface(
                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, shadowElevation = 3.dp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp).fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(56.dp)) {
                    IconButton(onClick = vm::closeSearch) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Box(Modifier.weight(1f)) {
                        if (vm.query.isEmpty()) Text(
                            if (forOrigin) "Choose starting point" else "Search places, addresses, stations",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp,
                        )
                        BasicTextField(
                            value = vm.query, onValueChange = vm::onQuery, singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { vm.results.firstOrNull()?.let(vm::choose) }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                    when {
                        vm.searching -> CircularProgressIndicator(Modifier.padding(end = 16.dp).size(20.dp), strokeWidth = 2.dp)
                        vm.query.isNotEmpty() -> IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Rounded.Close, "Clear") }
                    }
                }
            }

            LazyColumn(Modifier.fillMaxSize()) {
                if (vm.query.isEmpty()) {
                    if (forOrigin) item {
                        ResultRow(Icons.Rounded.MyLocation, MaterialTheme.colorScheme.primary, "My location", "Use where you are now", null, null) {
                            vm.choose(Place("My location", "", vm.location ?: LatLon(0.0, 0.0), Place.Kind.MY_LOCATION))
                        }
                    }
                    if (vm.recents.isNotEmpty()) {
                        item { SectionTitle("Recent") }
                        items(vm.recents) { p -> PlaceRow(p, vm.location, subway, recent = true) { vm.choose(p) } }
                    } else if (!forOrigin) item {
                        Text(
                            "Try a station like “Union Sq”, a place like “MoMA”, or an address.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                } else {
                    vm.searchError?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp)) } }
                    if (!vm.searching && vm.results.isEmpty() && vm.searchError == null && vm.query.trim().length >= 2) item {
                        Text("No matches in New York City", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                    }
                    items(vm.results) { p -> PlaceRow(p, vm.location, subway, recent = false) { vm.choose(p) } }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) = Text(
    text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
)

@Composable
private fun PlaceRow(p: Place, here: LatLon?, subway: SubwayData?, recent: Boolean, onClick: () -> Unit) {
    val routes = if (p.kind == Place.Kind.STATION && subway != null) p.routes.mapNotNull { id -> subway.routes.firstOrNull { it.id == id } } else emptyList()
    val dist = here?.let { Geo.formatDistance(Geo.distance(it, p.pos)) }
    ResultRow(
        if (recent) Icons.Rounded.History else Icons.Rounded.Place,
        if (recent) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        p.name, p.address, dist, routes.takeIf { it.isNotEmpty() }?.let { { RouteBullets(it, 18.dp) } }, onClick,
    )
}

@Composable
private fun ResultRow(
    icon: ImageVector, tint: Color, title: String, subtitle: String, trailing: String?,
    badges: (@Composable () -> Unit)?, onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(tint.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (badges != null) badges()
                else if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
        }
        HorizontalDivider(Modifier.padding(start = 76.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}
