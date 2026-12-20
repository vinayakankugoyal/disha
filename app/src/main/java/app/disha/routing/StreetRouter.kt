package app.disha.routing

import app.disha.data.Geo
import app.disha.data.HttpException
import app.disha.data.LatLon
import app.disha.data.Net
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Walking and cycling directions from the public Valhalla server (OpenStreetMap data). */
object StreetRouter {
    private const val URL = "https://valhalla1.openstreetmap.de/route"
    private val gate = Mutex()
    private var lastCall = 0L

    class Result(val path: List<LatLon>, val seconds: Int, val meters: Double, val steps: List<Step>)

    suspend fun walk(from: LatLon, to: LatLon) = route(from, to, "pedestrian", JSONObject().put("walking_speed", 4.8))

    suspend fun bike(from: LatLon, to: LatLon, ebike: Boolean = false) = route(
        from, to, "bicycle",
        JSONObject().put("bicycle_type", "City").put("cycling_speed", if (ebike) 22.0 else 15.0).put("use_roads", 0.3),
    )

    private suspend fun route(from: LatLon, to: LatLon, costing: String, options: JSONObject): Result {
        val body = JSONObject()
            .put("locations", JSONArray().put(loc(from)).put(loc(to)))
            .put("costing", costing)
            .put("costing_options", JSONObject().put(costing, options))
            .put("directions_options", JSONObject().put("units", "kilometers").put("language", "en-US"))
        val json = politely { Net.postJson(URL, body) }
        val leg = json.getJSONObject("trip").getJSONArray("legs").getJSONObject(0)
        val summary = leg.getJSONObject("summary")
        val steps = leg.getJSONArray("maneuvers").let { m ->
            (0 until m.length()).map { i ->
                val s = m.getJSONObject(i)
                Step(s.getString("instruction"), s.optDouble("length") * 1000, s.optDouble("time").toInt(), s.optInt("type"), s.optInt("begin_shape_index"))
            }
        }
        return Result(Geo.decodePolyline6(leg.getString("shape")), summary.getDouble("time").toInt(), summary.getDouble("length") * 1000, steps)
    }

    private fun loc(p: LatLon) = JSONObject().put("lat", p.lat).put("lon", p.lon)

    /** The public server asks for gentle use: space requests out and back off once if rate-limited. */
    private suspend fun <T> politely(call: suspend () -> T): T = gate.withLock {
        val wait = 250 - (System.currentTimeMillis() - lastCall)
        if (wait > 0) delay(wait)
        try {
            call()
        } catch (e: HttpException) {
            if (e.code != 429) throw e
            delay(1500); call()
        } finally {
            lastCall = System.currentTimeMillis()
        }
    }
}
