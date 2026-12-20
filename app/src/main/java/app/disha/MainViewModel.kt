package app.disha

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.disha.data.Geocoder
import app.disha.data.LatLon
import app.disha.data.Place
import app.disha.data.PlaceJson
import app.disha.data.Realtime
import app.disha.data.SavedPlace
import app.disha.data.ordered
import app.disha.data.sameAs
import app.disha.data.SubwayRepository
import app.disha.data.SubwayState
import app.disha.routing.CitiBike
import app.disha.routing.Journey
import app.disha.routing.JourneyResult
import app.disha.routing.Leg
import app.disha.routing.Mode
import app.disha.routing.StreetRouter
import app.disha.routing.SubwayRouter
import app.disha.routing.TrainPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val subwayRepo = SubwayRepository(app)
    val subway = subwayRepo.state
    private var router: Pair<Any, SubwayRouter>? = null
    private val prefs = app.getSharedPreferences("disha", Context.MODE_PRIVATE)

    var location by mutableStateOf<LatLon?>(null); private set

    // Search
    var searchOpen by mutableStateOf(false); private set
    var searchingFor by mutableStateOf(Target.DESTINATION); private set
    var query by mutableStateOf(""); private set
    var results by mutableStateOf<List<Place>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    var searchError by mutableStateOf<String?>(null); private set
    var recents by mutableStateOf(PlaceJson.places(prefs.getString("recents", null))); private set
    var saved by mutableStateOf(PlaceJson.saved(prefs.getString("saved", null)).ordered()); private set
    private var searchJob: Job? = null

    // Directions
    var origin by mutableStateOf<Place?>(null); private set // null = my location
    var destination by mutableStateOf<Place?>(null); private set
    var journeys by mutableStateOf<Map<Mode, JourneyResult>>(emptyMap()); private set
    var selectedMode by mutableStateOf<Mode?>(null); private set
    var subwayOption by mutableStateOf(0); private set
    private var planJob: Job? = null

    // Train tuner: how subway options are ranked. Every trip found is kept in [subwayCandidates], so
    // changing the ranking is instant; only a new walk limit means searching again.
    var trainPrefs by mutableStateOf(loadTrainPrefs()); private set
    var subwayCandidates by mutableStateOf<List<Journey>>(emptyList()); private set
    var plannedAt by mutableStateOf(0L); private set
    var replanning by mutableStateOf(false); private set
    private var subwayJob: Job? = null

    fun tuneTrains(p: TrainPrefs) {
        val replan = p.walkLimitMin != trainPrefs.walkLimitMin
        trainPrefs = p
        if (replan) replanSubway() else if (subwayCandidates.isNotEmpty()) {
            subwayOption = 0
            journeys = journeys + (Mode.SUBWAY to JourneyResult.Ok(p.rank(subwayCandidates, plannedAt)))
        }
    }

    /** The Train tuner is open. Opening it keeps the trip on the subway, whatever the ranking does. */
    var tunerOpen by mutableStateOf(false); private set
    fun openTuner() { selectedMode = Mode.SUBWAY; tunerOpen = true }

    /** Saves the tuning and fetches real walking routes for the option now on top. */
    fun closeTuner() {
        tunerOpen = false
        prefs.edit()
            .putFloat("trainTransfer", trainPrefs.transferMin).putFloat("trainWalk", trainPrefs.walkExtra)
            .putInt("trainWalkLimit", trainPrefs.walkLimitMin)
            .apply()
        refineSubway(subwayOption)
    }

    private fun loadTrainPrefs() = TrainPrefs(
        prefs.getFloat("trainTransfer", TrainPrefs().transferMin), prefs.getFloat("trainWalk", TrainPrefs().walkExtra),
        prefs.getInt("trainWalkLimit", TrainPrefs().walkLimitMin),
    )

    private suspend fun planSubway(from: LatLon, to: LatLon, now: Long): List<Journey> {
        val ready = subway.first { it is SubwayState.Ready } as SubwayState.Ready
        val r = routerFor(ready)
        val live = runCatching { Realtime.snapshot(ready.data) }.getOrNull()
        val all = withContext(Dispatchers.Default) { r.plan(from, to, now, live, trainPrefs.walkLimitMin * 60) }
        if (all.isEmpty()) throw IllegalStateException("No subway route found")
        subwayCandidates = all; plannedAt = now
        return trainPrefs.rank(all, now)
    }

    private fun replanSubway() {
        val to = destination?.pos ?: return
        val from = origin?.pos ?: location ?: return
        subwayJob?.cancel()
        replanning = true
        subwayJob = viewModelScope.launch {
            try {
                set(Mode.SUBWAY) { planSubway(from, to, System.currentTimeMillis() / 1000) }
                subwayOption = 0
            } finally {
                if (subwayJob === coroutineContext[Job]) replanning = false
            }
        }
    }

    // Navigation
    var navigating by mutableStateOf(false); private set

    enum class Target { ORIGIN, DESTINATION }

    init { loadSubway() }

    fun loadSubway() { viewModelScope.launch { subwayRepo.load() } }

    fun updateLocation(p: LatLon) {
        val first = location == null
        location = p
        if (first && destination != null && origin == null) plan()
    }

    fun openSearch(target: Target = Target.DESTINATION) {
        searchingFor = target; searchOpen = true; query = ""; results = emptyList(); searchError = null
    }

    fun closeSearch() { searchOpen = false; searchJob?.cancel() }

    /** Where-to search shows results as pins on the map, or as a list. Remembered between searches. */
    var searchAsList by mutableStateOf(prefs.getBoolean("searchAsList", false)); private set
    fun toggleSearchView() { searchAsList = !searchAsList; prefs.edit().putBoolean("searchAsList", searchAsList).apply() }

    fun onQuery(q: String) {
        query = q
        searchJob?.cancel()
        if (q.trim().length < 2) { results = emptyList(); searching = false; return }
        searchJob = viewModelScope.launch {
            delay(280)
            searching = true; searchError = null
            try {
                results = Geocoder.search(q, location, (subway.value as? SubwayState.Ready)?.data)
            } catch (e: Exception) {
                searchError = "Search isn't reachable right now"
            } finally { searching = false }
        }
    }

    fun choose(place: Place) {
        closeSearch()
        if (place.kind != Place.Kind.MY_LOCATION) remember(place)
        if (searchingFor == Target.ORIGIN) origin = place.takeIf { it.kind != Place.Kind.MY_LOCATION } else destination = place
        selectedMode = null
        plan()
    }

    /** Directions to [p], whatever the search was last opened for. */
    fun goTo(p: Place) { searchingFor = Target.DESTINATION; choose(p) }

    fun swap() {
        val d = destination ?: return
        val here = location ?: return
        val o = origin ?: Place("My location", "", here, Place.Kind.MY_LOCATION)
        if (o.kind == Place.Kind.MY_LOCATION) { origin = d; destination = o } else { origin = if (d.kind == Place.Kind.MY_LOCATION) null else d; destination = o }
        selectedMode = null
        plan()
    }

    fun clear() {
        planJob?.cancel(); subwayJob?.cancel(); navigating = false
        tunerOpen = false
        destination = null; origin = null; journeys = emptyMap(); selectedMode = null
    }

    fun select(mode: Mode) { selectedMode = mode; if (mode == Mode.SUBWAY) refineSubway(subwayOption) }

    fun selectSubwayOption(i: Int) { subwayOption = i; refineSubway(i) }

    /** The journey drawn on the map: the chosen mode, or the fastest one until the user picks. */
    fun shownJourney(): Journey? {
        val mode = selectedMode ?: journeys.entries
            .mapNotNull { (m, r) -> (r as? JourneyResult.Ok)?.options?.firstOrNull()?.let { m to it } }
            .minByOrNull { it.second.arrive }?.first ?: return null
        val opts = (journeys[mode] as? JourneyResult.Ok)?.options ?: return null
        return if (mode == Mode.SUBWAY) opts.getOrNull(subwayOption) ?: opts.firstOrNull() else opts.firstOrNull()
    }

    fun shownMode(): Mode? = shownJourney()?.mode

    fun startNavigation() { if (shownJourney() != null) navigating = true }
    fun stopNavigation() { navigating = false }

    fun plan() {
        val dest = destination ?: return
        val from = (origin ?: location?.let { Place("My location", "", it, Place.Kind.MY_LOCATION) })
        planJob?.cancel(); subwayJob?.cancel(); replanning = false
        subwayOption = 0; subwayCandidates = emptyList()
        if (from == null) {
            journeys = Mode.entries.associateWith { JourneyResult.Error("Waiting for your location…") }
            return
        }
        journeys = Mode.entries.associateWith { JourneyResult.Loading }
        val now = System.currentTimeMillis() / 1000
        planJob = viewModelScope.launch {
            launch {
                set(Mode.WALK) {
                    val r = StreetRouter.walk(from.pos, dest.pos)
                    listOf(Journey(Mode.WALK, listOf(Leg.Walk(r.path, r.seconds, r.meters, r.steps, dest.name)), now, now + r.seconds, cost = "Free"))
                }
            }
            launch { set(Mode.BIKE) { listOf(CitiBike.plan(from.pos, dest.pos, now)) } }
            launch {
                set(Mode.SUBWAY) { planSubway(from.pos, dest.pos, now) }
                refineSubway(0)
            }
        }
    }

    private suspend fun set(mode: Mode, block: suspend () -> List<Journey>) {
        // Compute first, then merge into the *current* map so parallel results don't overwrite each other.
        val result = try {
            JourneyResult.Ok(block())
        } catch (e: CitiBike.NoBikeTrip) {
            JourneyResult.Error(e.message ?: "Unavailable")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            JourneyResult.Error(if (mode == Mode.SUBWAY && e is IllegalStateException) e.message!! else "Couldn't get directions")
        }
        journeys = journeys + (mode to result)
    }

    /** Replaces the straight-line walking estimates of a subway option with real walking routes. */
    private fun refineSubway(i: Int) {
        val ok = journeys[Mode.SUBWAY] as? JourneyResult.Ok ?: return
        val j = ok.options.getOrNull(i) ?: return
        val ready = subway.value as? SubwayState.Ready ?: return
        viewModelScope.launch {
            val r = routerFor(ready)
            if (j.legs.none { it is Leg.Walk && it.estimated && it.path.size == 2 && !it.toName.startsWith("Transfer") }) return@launch
            val legs = j.legs.map { leg ->
                if (leg is Leg.Walk && leg.estimated && !leg.toName.startsWith("Transfer")) runCatching {
                    val w = StreetRouter.walk(leg.path.first(), leg.path.last())
                    Leg.Walk(w.path, w.seconds, w.meters, w.steps, leg.toName)
                }.getOrDefault(leg) else leg
            }
            val refined = r.withWaits(legs)
            val cur = journeys[Mode.SUBWAY] as? JourneyResult.Ok ?: return@launch
            if (cur.options.getOrNull(i) !== j) return@launch
            journeys = journeys + (Mode.SUBWAY to JourneyResult.Ok(cur.options.toMutableList().also { it[i] = refined }))
            subwayCandidates = subwayCandidates.map { if (it === j) refined else it }
        }
    }

    private fun routerFor(ready: SubwayState.Ready): SubwayRouter =
        router?.takeIf { it.first === ready.data }?.second ?: SubwayRouter(ready.data).also { router = ready.data to it }

    private fun remember(p: Place) {
        recents = (listOf(p) + recents.filter { it.name != p.name || it.address != p.address }).take(8)
        prefs.edit().putString("recents", PlaceJson.places(recents)).apply()
    }

    // Saved places
    fun savedFor(p: Place?): SavedPlace? = p?.let { q -> saved.firstOrNull { it.place.sameAs(q) } }

    /** The nickname for a saved place, otherwise its own name. */
    fun displayName(p: Place?): String = savedFor(p)?.nickname ?: p?.name.orEmpty()

    fun save(p: Place, nickname: String) {
        val nick = nickname.trim().ifEmpty { p.name }
        val i = saved.indexOfFirst { it.place.sameAs(p) }
        saved = (if (i >= 0) saved.toMutableList().also { it[i] = it[i].copy(nickname = nick) } else saved + SavedPlace(nick, p)).ordered()
        prefs.edit().putString("saved", PlaceJson.saved(saved)).apply()
    }

    fun unsave(p: Place) {
        saved = saved.filterNot { it.place.sameAs(p) }
        prefs.edit().putString("saved", PlaceJson.saved(saved)).apply()
    }
}
