package app.poruch.shared

import app.poruch.domain.DigestRules
import app.poruch.domain.FollowRules
import app.poruch.domain.PoruchLog
import app.poruch.domain.ReminderRules
import app.poruch.domain.ReminderScheduler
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
    private val scope: CoroutineScope,
    private val compute: CoroutineContext = EmptyCoroutineContext
) {
    fun start() {
        scope.launch {
            // Лише на нові входи: стан міняється на кожен символ і кожну пачку карток.
            state.distinctUntilChanged { a, b ->
                a.library.myEvents === b.library.myEvents && a.library.savedIds === b.library.savedIds &&
                    a.session.userId == b.session.userId && a.remindersEnabled == b.remindersEnabled && a.tickets === b.tickets
            }.map {
                val now = Clock.System.now()
                (ReminderRules.plan(
                    it.library.myEvents,
                    it.library.savedIds,
                    it.session.userId,
                    it.remindersEnabled,
                    now,
                    TimeZone.currentSystemDefault()
                ) + ReminderRules.tickets(it.tickets, it.remindersEnabled, now, TimeZone.currentSystemDefault()))
                    .sortedBy { reminder -> reminder.fireAtEpochMillis }.take(ReminderRules.MAX_SCHEDULED)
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
                a.home.index === b.home.index && a.digestEnabled == b.digestEnabled && a.taste === b.taste &&
                    a.library.followEvents === b.library.followEvents && a.zones == b.zones && a.city.districts === b.city.districts
            }
                .map {
                    val followed = it.library.followEvents.mapNotNull { event ->
                        FollowRules.via(event, it.library.follows)?.let { follow -> event.id to follow.name }
                    }.toMap()
                    val near = if (it.zones.isEmpty()) emptySet() else
                        it.home.index.filter { e -> e.located { latitude, longitude -> ZoneRules.covers(it.zones, it.city.districts, latitude, longitude) } == true }.map { e -> e.id }.toSet()
                    DigestRules.plan(
                        it.home.index,
                        if (it.city.custom) null else it.city.name,
                        it.digestEnabled,
                        Clock.System.now(),
                        TimeZone.currentSystemDefault(),
                        it.taste,
                        followed,
                        near
                    )
                }
                .flowOn(compute)
                .distinctUntilChanged()
                .collect { digests ->
                    PoruchLog.i("digest") { digests.joinToString { "week ${it.week}: ${it.count} events, fires ${it.fireAtEpochMillis}" }.ifEmpty { "none" } }
                    scheduler.replaceDigests(digests)
                }
        }
    }
}
