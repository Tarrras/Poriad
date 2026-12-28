package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/** Заклади, куди можна прийти без події: список міста й відкрита картка. */
internal class PlaceCards(
    private val events: EventDiscovery,
    private val store: AppStore,
    scope: CoroutineScope,
    private val now: () -> Instant
) {
    private val listJob = LatestJob(scope)
    private val eventsJob = LatestJob(scope)
    private var askedAt: Instant? = null

    fun load() {
        val city = store.value.city.name
        val fresh = askedAt?.let { now() - it < PlaceCardRules.FRESH_MS.milliseconds } == true
        if (listJob.active || (fresh && store.value.city.placeCardsOf == city)) return
        listJob.launch {
            val found = ask(city) ?: return@launch
            askedAt = now()
            store.update { if (it.city.name != city) it else it.copy(city = it.city.copy(placeCards = found, placeCardsOf = city)) }
        }
    }

    /** Місто змінюється: відповідь на старе вже не потрібна. */
    fun cancel() = listJob.cancel()

    suspend fun find(place: Place): PlaceCard? {
        if (place.city.isBlank()) return null
        val listed = store.value.city.takeIf { it.placeCardsOf == place.city }?.placeCards
            ?: withTimeoutOrNull(PlaceCardRules.WAIT_MS) { ask(place.city) }
        return listed?.firstOrNull { it.id == place.id }
    }

    fun open(card: PlaceCard, from: String) {
        PoruchLog.i("discovery") { "place card ${card.id.shortId()} from $from" }
        PoruchAnalytics.track("place_open", "from" to from, "genre" to card.genre.key, "city" to card.place.city)
        store.update {
            it.copy(map = it.map.copy(openCard = OpenCard(card), cardFocus = it.map.cardFocus + if (from == "map" || from == "pin") 0 else 1))
        }
        eventsJob.cancel()
        if (card.place.upcoming == 0) return
        eventsJob.launch {
            val next = try {
                // Спершу те, що почнеться: виставка чекатиме ще тижні, а чотири виставки сховали б завтрашній концерт.
                events.placeEvents(card.id).foldedRuns().sortedBy { it.hasStarted(now()) }.take(PlaceCardRules.EVENTS_SHOWN)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("discovery") { "events of place ${card.id.shortId()} failed: ${e.asAppError()}" }
                return@launch
            }
            store.update {
                if (it.map.openCard?.card?.id != card.id) it else it.copy(map = it.map.copy(openCard = OpenCard(card, next)))
            }
        }
    }

    fun close() {
        eventsJob.cancel()
        if (store.value.map.openCard != null) store.update { it.copy(map = it.map.copy(openCard = null)) }
    }

    /** Null — збій: попередній список лишається, людині про це не кажемо. */
    private suspend fun ask(city: String): List<PlaceCard>? = try {
        events.placeCards(city)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        PoruchLog.w("discovery") { "place cards of $city failed: ${e.asAppError()}" }
        null
    }
}

/** Широта центру камери, за якої [latitude] стоїть вище за середину мапи заввишки [height] точок: низ накриває картка. */
fun latitudeUnderCard(latitude: Double, height: Double, zoom: Double): Double =
    latitude - height * CARD_LIFT * 360 / (512 * 2.0.pow(zoom)) * cos(latitude * PI / 180)

private const val CARD_LIFT = .14
