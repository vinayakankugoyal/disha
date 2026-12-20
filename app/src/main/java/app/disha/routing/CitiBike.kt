package app.disha.routing

import app.disha.data.Geo
import app.disha.data.LatLon
import app.disha.data.Net
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Live Citi Bike docks (official GBFS feed) and bike trip planning. */
object CitiBike {
    private const val INFO = "https://gbfs.citibikenyc.com/gbfs/en/station_information.json"
    private const val STATUS = "https://gbfs.citibikenyc.com/gbfs/en/station_status.json"

    data class Dock(val id: String, val name: String, val pos: LatLon, val bikes: Int, val ebikes: Int, val docks: Int, val renting: Boolean, val returning: Boolean)

    class NoBikeTrip(message: String) : Exception(message)

    private val lock = Mutex()
    private var info: Map<String, Triple<String, LatLon, Int>>? = null
    private var infoAt = 0L
    private var docks: List<Dock> = emptyList()
    private var docksAt = 0L

    suspend fun docks(): List<Dock> = lock.withLock {
        val now = System.currentTimeMillis()
        if (now - docksAt < 60_000 && docks.isNotEmpty()) return docks
        coroutineScope {
            val infoJob = if (info == null || now - infoAt > 86_400_000) async { Net.getJson(INFO) } else null
            val status = Net.getJson(STATUS)
            infoJob?.await()?.let { j ->
                val arr = j.getJSONObject("data").getJSONArray("stations")
                info = (0 until arr.length()).associate { i ->
                    val s = arr.getJSONObject(i)
                    s.getString("station_id") to Triple(s.getString("name"), LatLon(s.getDouble("lat"), s.getDouble("lon")), s.optInt("capacity"))
                }
                infoAt = now
            }
            val inf = info!!
            val arr = status.getJSONObject("data").getJSONArray("stations")
            docks = (0 until arr.length()).mapNotNull { i ->
                val s = arr.getJSONObject(i)
                val (name, pos, _) = inf[s.getString("station_id")] ?: return@mapNotNull null
                val ebikes = s.optInt("num_ebikes_available")
                Dock(
                    s.getString("station_id"), name, pos,
                    s.optInt("num_bikes_available"), ebikes, s.optInt("num_docks_available"),
                    s.optInt("is_renting", 1) == 1 && s.optInt("is_installed", 1) == 1, s.optInt("is_returning", 1) == 1,
                )
            }
            docksAt = now
        }
        docks
    }

    suspend fun plan(from: LatLon, to: LatLon, departEpoch: Long): Journey {
        val all = docks()
        val pickup = all.filter { it.renting && it.bikes >= 1 }.minByOrNull { Geo.distance(from, it.pos) + if (it.bikes < 3) 150 else 0 }
            ?: throw NoBikeTrip("No Citi Bikes available nearby")
        val dropoff = all.filter { it.returning && it.docks >= 2 }.minByOrNull { Geo.distance(to, it.pos) + if (it.docks < 4) 150 else 0 }
            ?: throw NoBikeTrip("No open docks near your destination")
        if (Geo.distance(from, pickup.pos) > 1500) throw NoBikeTrip("Nearest Citi Bike dock is too far to walk")
        if (Geo.distance(to, dropoff.pos) > 1500) throw NoBikeTrip("No Citi Bike dock near your destination")
        if (pickup.id == dropoff.id || Geo.distance(pickup.pos, dropoff.pos) < 300) throw NoBikeTrip("Too short for a bike ride")

        val (walk1, ride, walk2) = coroutineScope {
            val a = async { StreetRouter.walk(from, pickup.pos) }
            val b = async { StreetRouter.bike(pickup.pos, dropoff.pos) }
            val c = async { StreetRouter.walk(dropoff.pos, to) }
            Triple(a.await(), b.await(), c.await())
        }
        val legs = listOf(
            Leg.Walk(walk1.path, walk1.seconds, walk1.meters, walk1.steps, pickup.name),
            Leg.Bike(ride.path, ride.seconds + UNLOCK + DOCK, ride.meters, ride.steps, pickup.name, dropoff.name),
            Leg.Walk(walk2.path, walk2.seconds, walk2.meters, walk2.steps, "Destination"),
        )
        val total = legs.sumOf { it.seconds }
        val rideMin = (ride.seconds + 59) / 60
        val notes = buildList {
            add("${pickup.bikes} bikes at pickup (${pickup.ebikes} e-bikes) · ${dropoff.docks} open docks at drop-off")
            if (rideMin > 30) add("Ride is over 30 min — single rides pay extra after 30 (members get 45)")
            add("E-bike: about $${"%.2f".format(4.99 + 0.41 * rideMin)} single ride, $${"%.2f".format(0.27 * rideMin)} for members")
        }
        return Journey(Mode.BIKE, legs, departEpoch, departEpoch + total, cost = "$4.99", notes = notes)
    }

    private const val UNLOCK = 60
    private const val DOCK = 60
}
