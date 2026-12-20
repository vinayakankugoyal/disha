package app.disha.routing

/**
 * How subway options are ranked, set in the Train tuner. An option's score is its arrival time in
 * minutes, plus [transferMin] for each transfer and [walkExtra] of its walking minutes. Lowest wins.
 * [walkLimitMin] is the longest walk to or from a station that the planner considers.
 */
data class TrainPrefs(
    val transferMin: Float = 2f,
    val walkExtra: Float = 0f,
    val walkLimitMin: Int = 15,
) {
    enum class Preset(val label: String, val transferMin: Float, val walkExtra: Float) {
        FASTEST("Fastest", 2f, 0f),
        FEWER_TRANSFERS("Fewer transfers", 8f, 0f),
        LESS_WALKING("Less walking", 2f, 1f),
    }

    fun with(p: Preset) = copy(transferMin = p.transferMin, walkExtra = p.walkExtra)
    val preset get() = Preset.entries.firstOrNull { it.transferMin == transferMin && it.walkExtra == walkExtra }

    /** The parts of an option's score, in minutes after [now]. */
    class Score(val arrive: Float, val transfers: Float, val walking: Float) {
        val total get() = arrive + transfers + walking
    }

    fun score(j: Journey, now: Long): Score {
        val rides = j.legs.count { it is Leg.Ride }
        return Score(
            arrive = (j.arrive - now) / 60f,
            transfers = (rides - 1).coerceAtLeast(0) * transferMin,
            walking = j.legs.filterIsInstance<Leg.Walk>().sumOf { it.seconds } / 60f * walkExtra,
        )
    }

    /** Every distinct option, best first. */
    fun ordered(candidates: List<Journey>, now: Long): List<Journey> =
        candidates.sortedBy { score(it, now).total }.distinctBy(::lines)

    /** The options to offer: the best [max]. */
    fun rank(candidates: List<Journey>, now: Long, max: Int = MAX_OPTIONS): List<Journey> = ordered(candidates, now).take(max)

    companion object {
        const val MAX_OPTIONS = 10

        /** The lines an option rides, in order, e.g. "2>1". Options with the same lines are one choice. */
        fun lines(j: Journey) = j.legs.filterIsInstance<Leg.Ride>().joinToString(">") { it.route.name }
    }
}
