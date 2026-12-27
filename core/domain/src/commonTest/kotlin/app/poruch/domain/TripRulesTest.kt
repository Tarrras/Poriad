package app.poruch.domain

import app.poruch.domain.TripBackKind.NIGHT
import app.poruch.domain.TripBackKind.SUNDAY
import kotlin.test.*
import kotlin.time.Instant

private val kyivCity = TripCity("Київ", "до Києва", "у Києві", "з Києва", 50.4501, 30.5234)
private val lviv = TripCity("Львів", "до Львова", "у Львові", "зі Львова", 49.8397, 24.0297)

internal fun run(departsAt: String, arrivesAt: String = departsAt, saleFrom: String? = null, fare: Int? = null) =
    TripRun("9", departsAt, arrivesAt, false, "https://booking.uz.gov.ua/", saleFrom, fare)

/** Субота 9.01.2027 з Києва: туди о 08:37, подія о 19:30, нічним назад — удома в неділю о 06:08. */
internal fun trip(
    id: String = "e", out: TripRun = run("2027-01-09T06:37:00+00:00", "2027-01-09T13:35:00+00:00", fare = 265),
    back: TripRun = run("2027-01-09T21:30:00+00:00", "2027-01-10T04:08:00+00:00", fare = 265),
    startsAt: String = "2027-01-09T17:30:00+00:00", priceFrom: Int? = 590, free: Boolean = false
) = Trip(
    kyivCity, lviv, TripEvent(id, "Rock Legends", "music", startsAt, "Дзеркальна зала опери", null, priceFrom, free, null),
    out, listOf(TripBack(NIGHT, true, back)), emptyList(), "2026-12-24"
)

internal fun saved(trip: Trip = trip(), state: TripState = TripState.OK) =
    SavedTrip(trip, NIGHT, "2026-12-25T10:00:00Z", state)

class TripRulesTest {
    private val weekends = listOf("2026-12-26", "2027-01-02", "2027-01-09", "2027-01-16").map { TripWeekend(it, emptyList()) }

    @Test fun theDefaultWeekendHasADayToGo() {
        assertEquals(0, TripRules.defaultWeekend(weekends, Instant.parse("2026-12-23T12:00:00Z")))
        assertEquals(0, TripRules.defaultWeekend(weekends, Instant.parse("2026-12-24T21:59:00Z")))
        assertEquals(1, TripRules.defaultWeekend(weekends, Instant.parse("2026-12-24T22:01:00Z")))
        assertEquals(0, TripRules.defaultWeekend(emptyList(), Instant.parse("2026-12-24T22:01:00Z")))
    }

    @Test fun theNextWeekendWithTrips() {
        val list = listOf(TripWeekend("a", listOf(trip())), TripWeekend("b", emptyList()), TripWeekend("c", listOf(trip())))
        assertEquals(2, TripRules.nextWithTrips(list, 0))
        assertEquals(2, TripRules.nextWithTrips(list, 1))
        assertNull(TripRules.nextWithTrips(list, 2))
    }

    @Test fun theTotalNeedsEveryPrice() {
        fun total(t: Trip) = TripRules.total(t, t.backs.first())
        assertEquals(1120, total(trip()))
        assertNull(total(trip(out = run("2027-01-09T06:37:00Z"))))
        assertNull(total(trip(back = run("2027-01-09T21:30:00Z"))))
        assertNull(total(trip(priceFrom = null)))
        assertEquals(530, total(trip(priceFrom = null, free = true)))
    }

    @Test fun onlyTheSalesSiteOpens() {
        for (url in listOf("https://booking.uz.gov.ua/", "https://booking.uz.gov.ua/search-trips/2200001/2218000/list?startDate=2027-01-09"))
            assertEquals(url, TripRules.link(url))
        for (url in listOf(
            "http://booking.uz.gov.ua/", "https://booking.uz.gov.ua.evil.com/", "https://booking.uz.gov.ua@evil.com/",
            "https://booking.uz.gov.ua:443/", "https://BOOKING.UZ.GOV.UA/", "https://uz.gov.ua/", "https://booking.uz.gov.ua",
            "https://evil.com/https://booking.uz.gov.ua/", " https://booking.uz.gov.ua/", ""
        )) assertNull(TripRules.link(url), url)
    }

    @Test fun aSavedTripLivesUntilHome() {
        val list = listOf(saved())
        assertEquals(list, TripRules.live(list, Instant.parse("2027-01-10T04:08:00Z")))
        assertEquals(emptyList(), TripRules.live(list, Instant.parse("2027-01-10T04:09:00Z")))
    }

    @Test fun theWordForTheWayBackFollowsTheDeparture() {
        fun word(kind: TripBackKind, at: String) = TripRules.backWhen(TripBack(kind, false, run(at)))
        assertEquals(TripBackWhen.NIGHT, word(NIGHT, "2027-01-09T21:30:00Z"))
        assertEquals(TripBackWhen.SATURDAY, word(NIGHT, "2027-01-09T13:30:00Z"))
        assertEquals(TripBackWhen.SUNDAY, word(NIGHT, "2027-01-10T16:10:00Z"))
        assertEquals(TripBackWhen.NIGHT, word(NIGHT, "2027-01-10T22:40:00Z"))
        assertEquals(TripBackWhen.SUNDAY, word(SUNDAY, "2027-01-10T14:25:00Z"))
        assertEquals(TripBackWhen.SUNDAY, word(SUNDAY, "2027-01-10T20:00:00Z"))
        assertEquals(TripBackWhen.MONDAY_NIGHT, word(SUNDAY, "2027-01-10T22:40:00Z"))
    }

    private fun inside(p: TripPoint): Boolean {
        val o = TripMap.outline
        return o.indices.count { i ->
            val a = o[i]
            val b = o[(i + 1) % o.size]
            (a.y > p.y) != (b.y > p.y) && p.x < a.x + (p.y - a.y) / (b.y - a.y) * (b.x - a.x)
        } % 2 == 1
    }

    @Test fun everyCityIsInsideTheOutline() {
        val cities = mapOf(
            "Київ" to (50.4501 to 30.5234), "Львів" to (49.8397 to 24.0297), "Одеса" to (46.4825 to 30.7233),
            "Харків" to (49.9935 to 36.2304), "Дніпро" to (48.4647 to 35.0462), "Вінниця" to (49.2328 to 28.4810),
            "Івано-Франківськ" to (48.9226 to 24.7111), "Чернівці" to (48.2921 to 25.9358), "Тернопіль" to (49.5535 to 25.5948),
            "Луцьк" to (50.7472 to 25.3254), "Рівне" to (50.6199 to 26.2516), "Ужгород" to (48.6208 to 22.2879),
            "Хмельницький" to (49.4230 to 26.9871), "Житомир" to (50.2547 to 28.6587), "Полтава" to (49.5883 to 34.5514),
            "Черкаси" to (49.4444 to 32.0598), "Сімферополь" to (44.95 to 34.10)
        )
        fun place(at: Pair<Double, Double>) = TripMap.place(TripCity("", "", "", "", at.first, at.second))
        cities.forEach { (name, at) -> assertTrue(inside(place(at)), name) }
        assertFalse(inside(place(52.23 to 21.01)), "Варшава")
        assertEquals(280.99, place(cities.getValue("Київ")).x, 0.01)
        assertEquals(99.50, place(cities.getValue("Київ")).y, 0.01)
        assertTrue(TripMap.outline.all { it.x in 0.0..TripMap.WIDTH && it.y in 0.0..TripMap.HEIGHT })
    }

    @Test fun anOldPhoneKnowsKyivByItsOldName() {
        val old = kyivZone { if (it == "Europe/Kyiv") throw IllegalArgumentException(it) else kotlinx.datetime.TimeZone.of(it) }
        assertEquals("Europe/Kiev", old.id)
        assertEquals("Europe/Kyiv", kyivZone().id)
    }

    @Test fun aSaleDayIsShownOnlyWhileItIsAhead() {
        fun day(saleFrom: String?, at: String) = TripRules.saleFrom(run("2027-01-09T06:37:00Z", saleFrom = saleFrom), Instant.parse(at))
        assertEquals("2026-12-21", day("2026-12-21", "2026-12-20T10:00:00Z"))
        assertNull(day("2026-12-20", "2026-12-20T10:00:00Z"))
        assertNull(day("2026-12-21", "2026-12-20T22:30:00Z"), "у Києві вже 21-ше")
        assertNull(day(null, "2026-12-20T10:00:00Z"))
    }

    @Test fun aNightRideIsOnTheWayBetweenMidnightAndFive() {
        fun night(from: String, to: String) = TripRules.nightRide(run(from, to))
        assertTrue(night("2027-01-09T22:40:00Z", "2027-01-10T05:30:00Z"), "00:40 → 07:30")
        assertTrue(night("2027-01-09T16:00:00Z", "2027-01-09T22:30:00Z"), "18:00 → 00:30")
        assertFalse(night("2027-01-09T16:00:00Z", "2027-01-09T22:00:00Z"), "прибуття рівно опівночі")
        assertFalse(night("2027-01-09T03:00:00Z", "2027-01-09T10:00:00Z"), "05:00 → 12:00")
    }

    @Test fun theWordForTheWayThere() {
        fun word(from: String, to: String) = TripRules.outWhen(run(from, to))
        assertEquals(TripOutWhen.MORNING, word("2027-01-09T06:37:00Z", "2027-01-09T13:35:00Z"))
        assertEquals(TripOutWhen.DAY, word("2027-01-09T11:00:00Z", "2027-01-09T15:00:00Z"))
        assertEquals(TripOutWhen.EVENING, word("2027-01-08T16:00:00Z", "2027-01-08T20:00:00Z"))
        assertEquals(TripOutWhen.NIGHT, word("2027-01-08T20:12:00Z", "2027-01-09T04:44:00Z"))
    }

    @Test fun theTrainsFareDoesNotNeedTheEventPrice() {
        fun fare(t: Trip) = TripRules.trainsFare(t, t.backs.first())
        assertEquals(530, fare(trip(priceFrom = null)))
        assertNull(fare(trip(out = run("2027-01-09T06:37:00Z"))))
        assertNull(fare(trip(back = run("2027-01-09T21:30:00Z"))))
    }

    @Test fun theWeekendOfASaturdayOrSundayEvent() {
        assertEquals("2027-01-09", TripRules.saturday("2027-01-09T17:30:00Z"))
        assertEquals("2027-01-09", TripRules.saturday("2027-01-10T10:00:00Z"))
        assertEquals("2027-01-09", saved().saturday)
    }

    @Test fun whatIsWrongWithASavedTrip() {
        assertNull(saved().broken)
        assertNull(saved(state = TripState.UNKNOWN).broken)
        for (state in TripState.entries - TripState.OK - TripState.UNKNOWN)
            assertEquals(state, saved(state = state).broken)
        assertEquals(
            listOf(TripState.OK, TripState.UNKNOWN, TripState.OFF_SALE), TripState.entries.filter { saved(state = it).stands },
            "«не знайшли в продажу» — примітка: з квитком на руках їдуть"
        )
    }

    /** Як у `check_trips`: той самий виїзд і прибуття в межах 30 хвилин. */
    @Test fun theSameTrainMayArriveHalfAnHourOff() {
        fun same(departs: String = "2027-01-09T06:37:00Z", arrives: String) =
            TripRules.sameTrains(saved(), trip(out = run(departs, arrives, fare = 265)))
        assertTrue(same(arrives = "2027-01-09T14:05:00Z"), "+30")
        assertTrue(same(arrives = "2027-01-09T13:05:00Z"), "-30")
        assertFalse(same(arrives = "2027-01-09T14:06:00Z"), "+31")
        assertFalse(same(arrives = "2027-01-09T13:04:00Z"), "-31")
        assertFalse(same("2027-01-09T06:38:00Z", "2027-01-09T13:35:00Z"), "інший виїзд")
        fun back(arrives: String) = TripRules.sameTrains(saved(), trip(back = run("2027-01-09T21:30:00+00:00", arrives, fare = 265)))
        assertTrue(back("2027-01-10T04:38:00Z"))
        assertFalse(back("2027-01-10T04:39:00Z"))
    }

    /** Після недільної події колонку вирішує день прибуття: той самий потяг переходить із SUNDAY у NIGHT. */
    @Test fun theSameTrainMayMoveToTheOtherColumn() {
        fun trip(kind: TripBackKind, arrives: String) =
            saved().trip.copy(backs = listOf(TripBack(kind, false, run("2027-01-10T17:00:00Z", arrives))))
        val saved = saved(trip(TripBackKind.SUNDAY, "2027-01-10T21:50:00Z")).copy(back = TripBackKind.SUNDAY)
        assertTrue(TripRules.sameTrains(saved, trip(TripBackKind.NIGHT, "2027-01-10T22:05:00Z")))
        assertEquals(TripBackKind.NIGHT, TripRules.sameBack(saved, trip(TripBackKind.NIGHT, "2027-01-10T22:05:00Z"))?.kind)
    }

    @Test fun labelsDoNotOverlap() {
        val first = TripBox(0.0, 0.0, 10.0, 10.0)
        val second = TripBox(20.0, 0.0, 30.0, 10.0)
        val third = TripBox(5.0, 5.0, 15.0, 15.0)
        assertEquals(listOf(0, 1), TripMap.labels(listOf(first, second, third), emptyList()))
        // Крапка 1 — під першим боксом, крапка 0 — під ним самим: своя не заважає.
        assertEquals(listOf(1), TripMap.labels(listOf(first, second), listOf(TripPoint(2.0, 2.0), TripPoint(5.0, 5.0))))
        assertEquals(listOf(0), TripMap.labels(listOf(first, second), listOf(TripPoint(2.0, 2.0), TripPoint(50.0, 50.0), TripPoint(25.0, 5.0))))
    }

    @Test fun aCaptionTakesTheFirstFreeSideOfItsDot() {
        val size = TripPoint(100.0, 20.0)
        fun side(dot: TripPoint, vararg others: TripPoint): String? {
            // Перший підпис є завжди, тож дивимось на другий.
            val box = TripMap.captions(listOf(TripPoint(1.0, 1.0), size), listOf(TripPoint(50.0, 50.0), dot) + others)[1] ?: return null
            return when {
                box.left > dot.x -> "right"
                box.right < dot.x -> "left"
                box.bottom < dot.y -> "above"
                else -> "below"
            }
        }
        val center = TripPoint(300.0, 200.0)
        assertEquals("right", side(center))
        assertEquals("left", side(TripPoint(560.0, 200.0)), "праворуч край мапи")
        assertEquals("left", side(center, TripPoint(350.0, 200.0)), "праворуч чужа крапка")
        val beside = arrayOf(TripPoint(350.0, 200.0), TripPoint(250.0, 200.0))
        assertEquals("above", side(center, *beside))
        assertEquals("below", side(center, *beside, TripPoint(300.0, 175.0)))
        assertNull(side(center, *beside, TripPoint(300.0, 175.0), TripPoint(300.0, 225.0)), "нема куди")
    }

    @Test fun theFirstCaptionIsAlwaysThereAndTheRestGoAroundIt() {
        val dots = listOf(TripPoint(67.0, 122.0), TripPoint(126.0, 193.0), TripPoint(120.0, 120.0))
        val (first, second) = TripMap.captions(listOf(TripPoint(190.0, 40.0), TripPoint(250.0, 40.0)), dots)
        assertTrue(first!!.left >= 0 && first.right <= TripMap.WIDTH, "у межах мапи")
        assertTrue(second == null || TripMap.labels(listOf(first, second), emptyList()) == listOf(0, 1))
    }

    @Test fun anEmptyCityMovesACaptionButNeverHidesIt() {
        val dot = TripPoint(300.0, 200.0)
        fun box(vararg empty: TripPoint) = TripMap.captions(listOf(TripPoint(100.0, 20.0)), listOf(dot), empty.toList()).single()!!
        val (right, left) = TripPoint(350.0, 200.0) to TripPoint(250.0, 200.0)
        assertTrue(box(right).right < dot.x, "праворуч порожнє місто — підпис ліворуч")
        assertTrue(box(right, left, TripPoint(300.0, 175.0), TripPoint(300.0, 225.0)).left > dot.x, "порожні всюди — підпис лишається")
    }

    @Test fun aRingUnderACaptionIsNotDrawn() {
        val box = TripBox(100.0, 100.0, 200.0, 120.0)
        val (under, edge, free) = listOf(TripPoint(150.0, 110.0), TripPoint(204.0, 110.0), TripPoint(210.0, 110.0))
        assertEquals(listOf(free), TripMap.rings(listOf(under, edge, free), listOf(null, box)), "і зачеплене краєм")
    }

    @Test fun captionsDoNotTouchEachOtherAndTheFirstWins() {
        val size = TripPoint(100.0, 20.0)
        val dots = listOf(TripPoint(300.0, 200.0), TripPoint(305.0, 222.0))
        val (first, second) = TripMap.captions(listOf(size, size), dots).map { it!! }
        assertTrue(first.left > dots[0].x, "перший — праворуч")
        assertEquals(listOf(0, 1), TripMap.labels(listOf(first, second), dots))
        assertTrue(second.top >= first.bottom || second.right <= first.left)
    }

    @Test fun theWayDoesNotCrossTheCaptionOfItsCity() {
        val (lviv, kyiv, kharkiv) = listOf(TripPoint(67.0, 122.0), TripPoint(281.0, 99.5), TripPoint(470.0, 115.0))
        fun caption(from: TripPoint, to: TripPoint) =
            TripMap.captions(listOf(TripPoint(90.0, 24.0)), listOf(to, from), emptyList(), TripMap.way(from, to)).single()!!
        assertEquals(kyiv to lviv, TripMap.way(kyiv, lviv).let { it.first() to it.last() })
        assertTrue(caption(kharkiv, kyiv).right < kyiv.x, "лінія приходить справа — підпис ліворуч")
        assertTrue(caption(kyiv, lviv).left > lviv.x, "ліворуч край мапи, а лінія йде над підписом")
    }
}
