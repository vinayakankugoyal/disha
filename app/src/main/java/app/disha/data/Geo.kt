package app.disha.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

/** A place the user can travel from or to. [stationIndex] is set for subway stations. */
data class Place(
    val name: String,
    val address: String,
    val pos: LatLon,
    val kind: Kind = Kind.PLACE,
    val stationIndex: Int = -1,
    val routes: List<String> = emptyList(),
) {
    enum class Kind { PLACE, STATION, MY_LOCATION }
}

object Geo {
    /** Distance in meters. */
    fun distance(a: LatLon, b: LatLon): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(b.lat - a.lat); val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * r * asin(sqrt(h))
    }

    /** Rough walking time on NYC's grid, used to shortlist stations before asking the router. */
    fun walkSeconds(a: LatLon, b: LatLon): Int = (distance(a, b) * GRID_DETOUR / WALK_SPEED).toInt()

    const val WALK_SPEED = 1.3 // m/s, about 3 mph
    const val GRID_DETOUR = 1.25 // street distance vs straight line on a grid

    /** Decodes a Valhalla polyline (precision 6). */
    fun decodePolyline6(s: String): List<LatLon> {
        val out = ArrayList<LatLon>()
        var i = 0; var lat = 0L; var lon = 0L
        while (i < s.length) {
            for (k in 0..1) {
                var shift = 0; var result = 0L
                while (true) {
                    val b = s[i++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                    if (b < 0x20) break
                }
                val d = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                if (k == 0) lat += d else lon += d
            }
            out += LatLon(lat / 1e6, lon / 1e6)
        }
        return out
    }

    fun formatDistance(meters: Double): String {
        val feet = meters * 3.28084
        return if (feet < 1000) "${(feet / 10).toInt() * 10} ft" else String.format("%.1f mi", meters / 1609.34)
    }
}
