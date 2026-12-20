package app.disha.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A live train from the MTA feeds: station indexes and unix arrival times, in stop order. */
class LiveTrip(val routeId: String, val stations: IntArray, val times: LongArray)

class LiveSnapshot(val fetchedAt: Long, val trips: List<LiveTrip>, val coveredRoutes: Set<String>, val horizonByRoute: Map<String, Long>)

/** Fetches the MTA subway GTFS-realtime feeds (no API key needed) and keeps them for 30 seconds. */
object Realtime {
    private const val BASE = "https://api-endpoint.mta.info/Dataservice/mtagtfsfeeds/nyct%2Fgtfs"
    private val FEEDS = mapOf(
        "" to listOf("1", "2", "3", "4", "5", "6", "6X", "7", "7X", "GS"),
        "-ace" to listOf("A", "C", "E", "H"),
        "-bdfm" to listOf("B", "D", "F", "FX", "M", "FS"),
        "-g" to listOf("G"),
        "-jz" to listOf("J", "Z"),
        "-nqrw" to listOf("N", "Q", "R", "W"),
        "-l" to listOf("L"),
        "-si" to listOf("SI"),
    )
    private val lock = Mutex()
    private var cached: LiveSnapshot? = null

    suspend fun snapshot(data: SubwayData): LiveSnapshot? = lock.withLock {
        cached?.takeIf { System.currentTimeMillis() - it.fetchedAt < 30_000 }?.let { return it }
        val stationIdx = data.stations.withIndex().associate { it.value.id to it.index }
        val results = coroutineScope {
            FEEDS.map { (suffix, routes) -> async { routes to runCatching { decode(Net.bytes(BASE + suffix, 10_000)) }.getOrNull() } }.map { it.await() }
        }
        val trips = ArrayList<LiveTrip>()
        val covered = HashSet<String>()
        val horizon = HashMap<String, Long>()
        for ((routes, feed) in results) {
            feed ?: continue
            covered += routes
            var feedHorizon = 0L
            for (t in feed) {
                val st = ArrayList<Int>(); val tm = ArrayList<Long>()
                for ((stopId, time) in t.stops) {
                    val s = stationIdx[stopId.dropLast(1)] ?: stationIdx[stopId] ?: continue
                    if (st.isNotEmpty() && st.last() == s) continue
                    st += s; tm += time
                }
                if (st.size < 2) continue
                trips += LiveTrip(t.routeId, st.toIntArray(), tm.toLongArray())
                feedHorizon = maxOf(feedHorizon, tm.first())
            }
            routes.forEach { horizon[it] = feedHorizon }
        }
        if (covered.isEmpty()) return null
        return LiveSnapshot(System.currentTimeMillis(), trips, covered, horizon).also { cached = it }
    }

    private class RawTrip(val routeId: String, val stops: List<Pair<String, Long>>)

    /** Minimal protobuf walk over FeedMessage -> FeedEntity.trip_update. */
    private fun decode(buf: ByteArray): List<RawTrip> {
        val out = ArrayList<RawTrip>()
        Pb(buf).fields { f, _, v -> if (f == 2 && v is Pb) v.fields { ef, _, ev ->
            if (ef != 3 || ev !is Pb) return@fields
            var route = ""; val stops = ArrayList<Pair<String, Long>>()
            ev.fields { tf, _, tv ->
                if (tv !is Pb) return@fields
                if (tf == 1) tv.fields { df, _, dv -> if (df == 5 && dv is Pb) route = dv.str() }
                if (tf == 2) {
                    var stop = ""; var arr = 0L; var dep = 0L
                    tv.fields { sf, _, sv ->
                        if (sv !is Pb) return@fields
                        when (sf) {
                            4 -> stop = sv.str()
                            2 -> sv.fields { xf, _, xv -> if (xf == 2 && xv is Long) arr = xv }
                            3 -> sv.fields { xf, _, xv -> if (xf == 2 && xv is Long) dep = xv }
                        }
                    }
                    val time = if (dep > 0) dep else arr
                    if (stop.isNotEmpty() && time > 0) stops += stop to time
                }
            }
            if (stops.isNotEmpty()) out += RawTrip(route, stops)
        } }
        return out
    }

    private class Pb(val b: ByteArray, var p: Int = 0, val end: Int = b.size) {
        fun varint(): Long {
            var x = 0L; var shift = 0
            while (true) {
                val byte = b[p++].toInt() and 0xff
                x = x or ((byte and 0x7f).toLong() shl shift)
                if (byte < 0x80) return x
                shift += 7
            }
        }
        fun str() = String(b, p, end - p)
        inline fun fields(block: (Int, Int, Any) -> Unit) {
            while (p < end) {
                val key = varint(); val f = (key ushr 3).toInt(); val w = (key and 7).toInt()
                when (w) {
                    0 -> block(f, w, varint())
                    2 -> { val len = varint().toInt(); val sub = Pb(b, p, p + len); p += len; block(f, w, sub) }
                    1 -> p += 8
                    5 -> p += 4
                    else -> return
                }
            }
        }
    }
}
