package app.poruch.shared

import app.poruch.domain.DigestPool
import app.poruch.domain.DigestRules
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.FollowRules
import app.poruch.domain.PoruchLog
import app.poruch.domain.ReminderPreferenceStore
import app.poruch.domain.ReminderRules
import app.poruch.domain.ReminderScheduler
import app.poruch.domain.Taste
import app.poruch.domain.TasteRanking
import app.poruch.domain.TripRules
import app.poruch.domain.WeekendDigest
import app.poruch.domain.ZoneRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Clock

internal class ReminderSync(
    private val state: StateFlow<AppState>,
    private val scheduler: ReminderScheduler,
    private val store: ReminderPreferenceStore?,
    private val scope: CoroutineScope,
    private val compute: CoroutineContext = EmptyCoroutineContext
) {
    fun start() {
        scope.launch {
            // Лише на нові входи: стан міняється на кожен символ і кожну пачку карток.
            state.distinctUntilChanged { a, b ->
                a.library.myEvents === b.library.myEvents && a.library.savedIds === b.library.savedIds &&
                    a.session.userId == b.session.userId && a.remindersEnabled == b.remindersEnabled && a.tickets === b.tickets &&
                    a.trips.saved === b.trips.saved
            }.map {
                val now = Clock.System.now()
                val told = ReminderRules.told(store?.eves().orEmpty(), now)
                val trips = TripRules.live(it.trips.saved, now)
                val plan = (ReminderRules.plan(
                    it.library.myEvents,
                    it.library.savedIds,
                    it.session.userId,
                    it.remindersEnabled,
                    now,
                    TimeZone.currentSystemDefault(),
                    told.keys + it.tickets.mapNotNull { ticket -> ticket.eventId },
                    // Лише ті, кому нагадає сама поїздка: перенесена чи без потяга лишає звичайне нагадування.
                    trips.filter(ReminderRules::tripCovers).mapTo(HashSet()) { trip -> trip.trip.event.id }
                ) + ReminderRules.tickets(it.tickets, it.remindersEnabled, now, TimeZone.currentSystemDefault()) +
                    ReminderRules.trips(trips, it.remindersEnabled, now))
                    .sortedBy { reminder -> reminder.fireAtEpochMillis }.take(ReminderRules.MAX_SCHEDULED)
                store?.setEves(told + plan.filter { reminder -> reminder.tomorrowAt != null && reminder.tripTo == null }.associate { reminder -> reminder.eventId to reminder.fireAtEpochMillis })
                plan
            }
                .flowOn(compute)
                .distinctUntilChanged()
                .collect { plan ->
                    PoruchLog.i("reminders") { "${plan.size} scheduled" }
                    scheduler.replace(plan)
                }
        }
        // Індекс міняється рідко, а стан — на кожен кадр: рахуємо лише на нові входи (порівняння за посиланням).
        scope.launch {
            state.distinctUntilChanged { a, b ->
                a.home.index === b.home.index && a.digestBells == b.digestBells && a.digestServed == b.digestServed && a.taste === b.taste &&
                    a.library.myEvents === b.library.myEvents && a.library.savedIds === b.library.savedIds &&
                    a.library.followEvents === b.library.followEvents && a.zones == b.zones && a.city.districts === b.city.districts
            }
                .map { if (it.digestServed) emptyList() else it.digests() }
                .flowOn(compute)
                .distinctUntilChanged()
                .collect { digests ->
                    PoruchLog.i("digest") { digests.joinToString { "week ${it.week}: ${it.count} events, fires ${it.fireAtEpochMillis}" }.ifEmpty { "none" } }
                    scheduler.replaceDigests(digests)
                }
        }
    }
}

/** Смак дайджесту, «Підбірки» й входу в неї з «Афіші»: обрані інтереси й жанри закладок та «Іду» ([TasteRanking.felt]). */
internal fun AppState.feltTaste(): Taste {
    val saved = library.savedIds.toSet()
    val acted = library.myEvents.filter { event ->
        event.id in saved || event.gathering?.let { it.joined && it.organizerId != session.userId } == true
    }
    return taste.with(TasteRanking.felt(acted.map { it.category }))
}

/** Подія → імʼя того, за ким стежу: причина «від …» у дайджесті й «Підбірці». */
internal fun AppState.digestFollowed(): Map<String, String> =
    library.followEvents.mapNotNull { event -> FollowRules.via(event, library.follows)?.let { event.id to it.name } }.toMap()

/** Подія в «Моїх місцях» пристрою. */
internal fun AppState.isNear(entry: EventIndexEntry): Boolean =
    zones.isNotEmpty() && entry.located { latitude, longitude -> ZoneRules.covers(zones, city.districts, latitude, longitude) } == true

internal fun AppState.digests(): List<WeekendDigest> =
    DigestRules.plan(digestPool(), digestBells, Clock.System.now(), TimeZone.currentSystemDefault())

internal fun AppState.digestPool(): DigestPool = DigestPool(
    home.index, if (city.custom) null else city.name, feltTaste(), digestFollowed(),
    if (zones.isEmpty()) emptySet() else home.index.filter(::isNear).mapTo(HashSet()) { it.id }
)
