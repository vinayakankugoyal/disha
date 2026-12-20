package app.disha.routing

import app.disha.data.LatLon
import app.disha.data.Route
import app.disha.data.Station

enum class Mode { SUBWAY, BIKE, WALK }

/** One turn-by-turn instruction. [pathIndex] is where on the leg's path it starts. */
data class Step(val instruction: String, val meters: Double, val seconds: Int, val type: Int, val pathIndex: Int)

sealed interface Leg {
    val seconds: Int
    val path: List<LatLon>

    data class Walk(
        override val path: List<LatLon>, override val seconds: Int, val meters: Double,
        val steps: List<Step>, val toName: String, val estimated: Boolean = false,
    ) : Leg

    data class Bike(
        override val path: List<LatLon>, override val seconds: Int, val meters: Double, val steps: List<Step>,
        val fromDock: String, val toDock: String,
    ) : Leg

    /** One train's time at a station; [live] when it comes from real-time data. */
    data class TrainTime(val epoch: Long, val live: Boolean)

    data class Ride(
        val route: Route, val headsign: String, val from: Station, val to: Station,
        val depart: Long, val arrive: Long, val stops: Int, override val path: List<LatLon>,
        val live: Boolean, val alsoRoutes: List<Route>,
        /** This line's next few trains at [from] toward [to], starting with the planned one. */
        val times: List<TrainTime> = emptyList(),
    ) : Leg {
        override val seconds get() = (arrive - depart).toInt()
    }

    /** Waiting on the platform before a train. */
    data class Wait(override val seconds: Int, val at: Station) : Leg {
        override val path get() = emptyList<LatLon>()
    }
}

/** A complete trip; times are unix seconds. */
data class Journey(
    val mode: Mode,
    val legs: List<Leg>,
    val depart: Long,
    val arrive: Long,
    val cost: String? = null,
    val notes: List<String> = emptyList(),
) {
    val seconds get() = (arrive - depart).toInt()
    val walkMeters get() = legs.filterIsInstance<Leg.Walk>().sumOf { it.meters }
}

sealed interface JourneyResult {
    data object Loading : JourneyResult
    data class Ok(val options: List<Journey>) : JourneyResult
    data class Error(val message: String) : JourneyResult
}
