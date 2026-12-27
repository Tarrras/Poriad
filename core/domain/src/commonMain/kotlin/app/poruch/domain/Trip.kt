package app.poruch.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable

/** [to] — «до Львова», [at] — «у Львові», [from] — «зі Львова». */
@Serializable
data class TripCity(val city: String, val to: String, val at: String, val from: String, val latitude: Double, val longitude: Double)

/** [saleFrom] — день відкриття продажу, є лише поки він закритий; [fare] — ціна «від» в один бік. */
@Serializable
data class TripRun(
    val number: String, val departsAt: String, val arrivesAt: String, val fast: Boolean, val url: String,
    val saleFrom: String? = null, val fare: Int? = null
)

/** Лише місце в перемикачі: яке слово показати, каже [TripRules.backWhen]. */
@Serializable
enum class TripBackKind { NIGHT, SUNDAY }

enum class TripBackWhen { NIGHT, SATURDAY, SUNDAY, MONDAY_NIGHT }

enum class TripOutWhen { MORNING, DAY, EVENING, NIGHT }

@Serializable
data class TripBack(val kind: TripBackKind, val sameDay: Boolean, val run: TripRun)

@Serializable
data class TripEvent(
    val id: String, val title: String, val category: String, val startsAt: String, val place: String?,
    val imageUrl: String?, val priceFrom: Int?, val free: Boolean, val why: String?
)

/** [timetable] — дата розкладу, «2026-12-24». */
@Serializable
data class Trip(
    val home: TripCity, val city: TripCity, val event: TripEvent, val out: TripRun, val backs: List<TripBack>,
    val spares: List<TripEvent>, val timetable: String
)

data class TripWeekend(val saturday: String, val trips: List<Trip>)

data class TripBoard(val home: TripCity, val cities: List<TripCity>, val weekends: List<TripWeekend>)

/** [POSTPONED] і [OFF_SALE] — те саме, що на картці події кажуть [ListingState.POSTPONED] і [ListingState.UNKNOWN]. */
@Serializable
enum class TripState { OK, CANCELLED, MOVED, OUT_GONE, BACK_GONE, UNKNOWN, POSTPONED, OFF_SALE }

/** Копія поїздки на телефоні: працює без звʼязку. [back] — обраний потяг назад. */
@Serializable
data class SavedTrip(val trip: Trip, val back: TripBackKind, val savedAt: String, val state: TripState = TripState.OK) {
    val chosenBack: TripBack? get() = trip.backs.firstOrNull { it.kind == back } ?: trip.backs.firstOrNull()
    /** Субота вихідних події — для «9–10 січня». */
    val saturday: String? get() = TripRules.saturday(trip.event.startsAt)
    /** Стан, про який треба сказати людині; null — усе гаразд або не знаємо. */
    val broken: TripState? get() = state.takeIf { it != TripState.OK && it != TripState.UNKNOWN }
    /** Їхати ще є куди й чим, тож нагадуємо. «Не знайшли в продажу» — лише примітка: квиток у людини може вже бути. */
    val stands: Boolean get() = state == TripState.OK || state == TripState.UNKNOWN || state == TripState.OFF_SALE
}

interface TripRepository {
    /** Null — сервер ще не вміє. */
    suspend fun trips(home: String, interests: List<String>): TripBoard?
    suspend fun trip(home: String, eventId: String): Trip?
    /** Ключ — id події. */
    suspend fun check(trips: List<SavedTrip>): Map<String, TripState>
}

interface TripStore {
    fun savedTrips(): List<SavedTrip>
    fun saveTrips(trips: List<SavedTrip>)
    fun tripHome(): String?
    fun saveTripHome(city: String)
}

/** Потяги й події поїздок — завжди за Києвом, хоч у якому поясі телефон. */
internal val TRIP_ZONE = kyivZone()

/** `Europe/Kyiv` зʼявилась у tzdata 2022b: на старішому Android є лише `Europe/Kiev`. Пояс телефона тут не годиться. */
internal fun kyivZone(of: (String) -> TimeZone = TimeZone::of): TimeZone =
    runCatching { of("Europe/Kyiv") }.getOrElse { of("Europe/Kiev") }

internal fun tripTime(iso: String): LocalDateTime? = runCatching { Instant.parse(iso).toLocalDateTime(TRIP_ZONE) }.getOrNull()

object TripRules {
    private const val NIGHT_ENDS = 5
    private val ARRIVAL_SHIFT = 30.minutes

    /** Пояс потягів і подій поїздок — для форматування часу в застосунках. */
    val zoneId: String get() = TRIP_ZONE.id

    /** Перші вихідні, до суботи яких ще є доба. */
    fun defaultWeekend(weekends: List<TripWeekend>, now: Instant): Int {
        val today = now.toLocalDateTime(TRIP_ZONE).date
        return weekends.indexOfFirst {
            val saturday = runCatching { LocalDate.parse(it.saturday) }.getOrNull()
            saturday != null && today < saturday.minus(1, DateTimeUnit.DAY)
        }.coerceAtLeast(0)
    }

    fun nextWithTrips(weekends: List<TripWeekend>, after: Int): Int? =
        (after + 1..weekends.lastIndex).firstOrNull { weekends[it].trips.isNotEmpty() }

    /** «Потяг в обидва боки від»; null — «ціну покаже УЗ». */
    fun trainsFare(trip: Trip, back: TripBack): Int? {
        return (trip.out.fare ?: return null) + (back.run.fare ?: return null)
    }

    /** «Разом від»: квиток на подію й потяг в обидва боки; null — якоїсь ціни нема. */
    fun total(trip: Trip, back: TripBack): Int? {
        val ticket = (if (trip.event.free) 0 else trip.event.priceFrom) ?: return null
        return ticket + (trainsFare(trip, back) ?: return null)
    }

    /** Субота вихідних, на які припадає подія суботи чи неділі. */
    fun saturday(startsAt: String): String? {
        val day = tripTime(startsAt)?.date ?: return null
        return (if (day.dayOfWeek == DayOfWeek.SUNDAY) day.minus(1, DateTimeUnit.DAY) else day).toString()
    }

    /** День відкриття продажу, лише поки він попереду: збережена копія поїздки старіє на телефоні. */
    fun saleFrom(run: TripRun, now: Instant): String? {
        val day = run.saleFrom ?: return null
        val opens = runCatching { LocalDate.parse(day) }.getOrNull() ?: return null
        return day.takeIf { opens > now.toLocalDateTime(TRIP_ZONE).date }
    }

    /** Потяг у дорозі між 00:00 і 05:00 за Києвом — «спиш у вагоні». */
    fun nightRide(run: TripRun): Boolean {
        val departs = tripTime(run.departsAt) ?: return false
        val arrives = tripTime(run.arrivesAt) ?: return false
        if (departs.hour < NIGHT_ENDS) return true
        return arrives.date > departs.date && (arrives.hour > 0 || arrives.minute > 0 || departs.date.daysUntil(arrives.date) > 1)
    }

    /** «Туди зранку», «туди нічним»: слово про потяг туди. */
    fun outWhen(run: TripRun): TripOutWhen? {
        val hour = tripTime(run.departsAt)?.hour ?: return null
        return when {
            nightRide(run) -> TripOutWhen.NIGHT
            hour < 12 -> TripOutWhen.MORNING
            hour < 17 -> TripOutWhen.DAY
            else -> TripOutWhen.EVENING
        }
    }

    /** Ті самі потяги (туди й обраний назад) і той самий час події: свіжа відповідь лише оновлює копію. */
    fun sameTrains(saved: SavedTrip, fresh: Trip): Boolean = sameBack(saved, fresh) != null

    /** Обраний потяг назад у свіжій відповіді: після неділі він міняє колонку разом із днем прибуття. */
    fun sameBack(saved: SavedTrip, fresh: Trip): TripBack? {
        val chosen = saved.chosenBack?.run ?: return null
        return fresh.backs.firstOrNull { chosen.same(it.run) }?.takeIf { sameWayThere(saved.trip, fresh) }
    }

    /** Та сама подія в той самий час тим самим потягом туди, з того самого міста. */
    fun sameWayThere(a: Trip, b: Trip): Boolean = a.event.id == b.event.id && a.event.startsAt == b.event.startsAt &&
        a.home.city == b.home.city && a.city.city == b.city.city && a.out.same(b.out)

    /** Те саме правило, що в `check_trips`: той самий виїзд і прибуття в межах 30 хвилин. */
    private fun TripRun.same(other: TripRun): Boolean = runCatching {
        Instant.parse(departsAt) == Instant.parse(other.departsAt) &&
            (Instant.parse(arrivesAt) - Instant.parse(other.arrivesAt)).absoluteValue <= ARRIVAL_SHIFT
    }.getOrDefault(false)

    /** Єдині двері для адрес із поїздки. Префікс разом із «/»: інакше пройдуть чужий домен, userinfo чи порт. */
    fun link(url: String): String? = url.takeIf { it.startsWith("https://booking.uz.gov.ua/") }

    fun backWhen(back: TripBack): TripBackWhen {
        val departs = tripTime(back.run.departsAt)
        return when (back.kind) {
            TripBackKind.NIGHT -> when {
                departs == null || departs.hour >= 21 || departs.hour < NIGHT_ENDS -> TripBackWhen.NIGHT
                departs.dayOfWeek == DayOfWeek.SATURDAY -> TripBackWhen.SATURDAY
                else -> TripBackWhen.SUNDAY
            }
            TripBackKind.SUNDAY -> if (departs?.dayOfWeek == DayOfWeek.MONDAY) TripBackWhen.MONDAY_NIGHT else TripBackWhen.SUNDAY
        }
    }

    /** Без минулих: поїздка живе, доки потяг назад не прибув додому. */
    fun live(saved: List<SavedTrip>, now: Instant): List<SavedTrip> = saved.filter { trip ->
        val home = trip.chosenBack?.run?.arrivesAt ?: return@filter false
        runCatching { Instant.parse(home) >= now }.getOrDefault(false)
    }
}

data class TripPoint(val x: Double, val y: Double)

data class TripBox(val left: Double, val top: Double, val right: Double, val bottom: Double)

/** Мапа без тайлів: контур із затвердженого макета й та сама проєкція, що й у нього. */
object TripMap {
    const val WIDTH = 600.0
    const val HEIGHT = 408.0

    val outline: List<TripPoint> = listOf(
        322 to 17, 334 to 19, 343 to 7, 353 to 10, 387 to 5, 408 to 33, 400 to 43, 402 to 59, 429 to 61, 441 to 83,
        440 to 93, 482 to 110, 507 to 102, 527 to 125, 546 to 125, 595 to 141, 596 to 156, 582 to 182, 590 to 209, 584 to 226,
        552 to 229, 536 to 243, 534 to 266, 508 to 270, 486 to 286, 455 to 288, 427 to 307, 429 to 338, 445 to 350, 479 to 347,
        472 to 365, 436 to 373, 391 to 402, 373 to 392, 380 to 369, 344 to 354, 350 to 344, 382 to 328, 372 to 316, 321 to 304,
        319 to 285, 294 to 297, 276 to 319, 250 to 356, 235 to 347, 220 to 355, 205 to 346, 213 to 340, 219 to 323, 228 to 307,
        226 to 299, 233 to 295, 236 to 301, 255 to 303, 264 to 300, 258 to 294, 260 to 287, 249 to 274, 244 to 253, 232 to 245,
        234 to 228, 219 to 215, 206 to 213, 181 to 198, 160 to 202, 152 to 210, 138 to 210, 130 to 221, 105 to 226, 94 to 234,
        79 to 222, 58 to 221, 37 to 216, 23 to 227, 21 to 213, 2 to 200, 9 to 180, 18 to 167, 25 to 170, 17 to 147,
        47 to 106, 63 to 100, 66 to 86, 50 to 43, 66 to 41, 84 to 27, 109 to 26, 143 to 30, 179 to 42, 205 to 43,
        218 to 50, 230 to 42, 239 to 53, 269 to 51, 282 to 56, 284 to 31, 294 to 20
    ).map { TripPoint(it.first.toDouble(), it.second.toDouble()) }

    fun place(city: TripCity): TripPoint {
        val squeeze = cos(48.5 * PI / 180)
        val scale = WIDTH / ((40.2 - 22.0) * squeeze)
        return TripPoint((city.longitude - 22.0) * squeeze * scale, (52.45 - city.latitude) * scale)
    }

    /** Дуга поїздки ламаною: вигнута вгору, а до південних міст — трохи вниз, щоб обходити підписи. */
    fun way(from: TripPoint, to: TripPoint): List<TripPoint> {
        val bend = TripPoint((from.x + to.x) / 2, minOf(from.y, to.y) + if (to.y > 250) 60 else -46)
        fun at(a: Double, b: Double, c: Double, t: Double) = (1 - t) * (1 - t) * a + 2 * (1 - t) * t * b + t * t * c
        return (0..WAY_STEPS).map { it.toDouble() / WAY_STEPS }.map { TripPoint(at(from.x, bend.x, to.x, it), at(from.y, bend.y, to.y, it)) }
    }

    /**
     * Де стати підписам завбільшки `sizes[i]` біля крапок `dots[i]` (далі можуть іти крапки без підписів): праворуч,
     * ліворуч, над чи під крапкою — перше місце в межах мапи, вільне за [labels]. Порожні міста [empty] і дугу [way] підпис
     * обходить, а як нема куди — закриває. Перші в списку мають перевагу; null — місця нема. Найперший, обране місто,
     * підписаний завжди: без вільного місця стає під крапкою, у межах мапи.
     */
    fun captions(
        sizes: List<TripPoint>, dots: List<TripPoint>, empty: List<TripPoint> = emptyList(), way: List<TripPoint> = emptyList()
    ): List<TripBox?> {
        val nowhere = TripBox(-1.0, -1.0, -1.0, -1.0)
        return sizes.foldIndexed(emptyList()) { i, placed, size ->
            val (x, y) = dots[i]
            fun box(left: Double, top: Double) = TripBox(left, top, left + size.x, top + size.y)
            val free = listOf(
                box(x + GAP, y - size.y * RISE), box(x - GAP - size.x, y - size.y * RISE),
                box(x - size.x / 2, y - GAP - size.y), box(x - size.x / 2, y + GAP)
            ).filter {
                it.left >= 0 && it.right <= WIDTH && it.top >= 0 && it.bottom <= HEIGHT &&
                    i in labels(placed.map { box -> box ?: nowhere } + it, dots)
            }
            // Біля самої крапки дуга виходить із-під підпису, і це не заважає.
            val soft = empty + way.filter { hypot(it.x - x, it.y - y) > NEAR }
            placed + (free.firstOrNull { box -> soft.none { it.x in box.left..box.right && it.y in box.top..box.bottom } }
                ?: free.firstOrNull()
                ?: box((x - size.x / 2).coerceIn(0.0, maxOf(0.0, WIDTH - size.x)), minOf(y + GAP, HEIGHT - size.y)).takeIf { i == 0 })
        }
    }

    /** Кружечки порожніх міст, яких не зачіпає жоден підпис з [captions]: решту не малюємо. */
    fun rings(empty: List<TripPoint>, boxes: List<TripBox?>): List<TripPoint> = empty.filter { ring ->
        boxes.none { it != null && ring.x in it.left - RING..it.right + RING && ring.y in it.top - RING..it.bottom + RING }
    }

    private const val WAY_STEPS = 48
    private const val NEAR = 40.0
    private const val GAP = 21.0
    /** Радіус кружечка разом з обведенням. */
    private const val RING = 6.0
    /** Підпис збоку стоїть трохи вище за крапку: лінія виходить із неї вбік. */
    private const val RISE = 0.8

    /** `dots[i]` — крапка підпису `boxes[i]`, далі можуть іти крапки без підписів. Перші в списку мають перевагу. */
    fun labels(boxes: List<TripBox>, dots: List<TripPoint>): List<Int> {
        val shown = mutableListOf<Int>()
        boxes.forEachIndexed { index, box ->
            val overlaps = shown.any {
                val other = boxes[it]
                box.left < other.right && other.left < box.right && box.top < other.bottom && other.top < box.bottom
            }
            val covers = dots.withIndex().any { (i, dot) -> i != index && dot.x in box.left..box.right && dot.y in box.top..box.bottom }
            if (!overlaps && !covers) shown += index
        }
        return shown
    }
}
