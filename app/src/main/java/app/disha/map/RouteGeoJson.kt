package app.disha.map

import app.disha.data.LatLon
import app.disha.data.Place
import app.disha.data.SavedPlace
import app.disha.routing.Journey
import app.disha.routing.Leg
import org.json.JSONArray
import org.json.JSONObject

/** GeoJSON for the map's overlay sources: the trip ("route", "marks") and saved places ("saved"). */
object RouteGeoJson {
    private const val CITI_BLUE = "#0A84D6"

    fun lines(j: Journey?): String {
        val feats = JSONArray()
        j?.legs?.forEach { leg ->
            if (leg.path.size < 2) return@forEach
            val (kind, color) = when (leg) {
                is Leg.Walk -> "walk" to "#000000"
                is Leg.Bike -> "bike" to CITI_BLUE
                is Leg.Ride -> "ride" to hex(leg.route.color)
                is Leg.Wait -> return@forEach
            }
            feats.put(feature(line(leg.path), JSONObject().put("kind", kind).put("color", color)))
        }
        return collection(feats)
    }

    fun marks(j: Journey?, origin: LatLon?, dest: Place?): String {
        val feats = JSONArray()
        j?.legs?.forEach { leg ->
            when (leg) {
                is Leg.Ride -> {
                    feats.put(feature(point(leg.path.first()), JSONObject().put("kind", "stop").put("color", hex(leg.route.color)).put("label", leg.from.name)))
                    feats.put(feature(point(leg.path.last()), JSONObject().put("kind", "stop").put("color", hex(leg.route.color)).put("label", leg.to.name)))
                }
                is Leg.Bike -> if (leg.path.isNotEmpty()) {
                    feats.put(feature(point(leg.path.first()), JSONObject().put("kind", "stop").put("color", CITI_BLUE).put("label", "Pick up bike")))
                    feats.put(feature(point(leg.path.last()), JSONObject().put("kind", "stop").put("color", CITI_BLUE).put("label", "Dock bike")))
                }
                else -> {}
            }
        }
        val start = j?.legs?.firstOrNull { it.path.isNotEmpty() }?.path?.first() ?: origin
        if (start != null && j != null) feats.put(feature(point(start), JSONObject().put("kind", "origin")))
        if (dest != null) feats.put(feature(point(dest.pos), JSONObject().put("kind", "dest").put("label", dest.name)))
        return collection(feats)
    }

    /** Each saved place as a point, with its nickname and its index in the saved list (for taps). */
    fun saved(places: List<IndexedValue<SavedPlace>>): String {
        val feats = JSONArray()
        places.forEach { (i, s) -> feats.put(feature(point(s.place.pos), JSONObject().put("name", s.nickname).put("i", i))) }
        return collection(feats)
    }

    private fun line(path: List<LatLon>) = JSONObject().put("type", "LineString")
        .put("coordinates", JSONArray().also { a -> path.forEach { a.put(JSONArray().put(it.lon).put(it.lat)) } })
    private fun point(p: LatLon) = JSONObject().put("type", "Point").put("coordinates", JSONArray().put(p.lon).put(p.lat))
    private fun feature(g: JSONObject, props: JSONObject) = JSONObject().put("type", "Feature").put("geometry", g).put("properties", props)
    private fun collection(f: JSONArray) = JSONObject().put("type", "FeatureCollection").put("features", f).toString()
    private fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)
}
