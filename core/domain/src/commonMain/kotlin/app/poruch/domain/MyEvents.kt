package app.poruch.domain

import kotlin.time.Instant
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

enum class MyEventsTab {
    GOING, ORGANIZING, SAVED, TICKETS;

    companion object {
        val guest = listOf(SAVED, TICKETS)
    }
}

enum class MyEventsGroup { TODAY, UPCOMING, THIS_WEEK, LATER, PAST }

data class MyEventsSection(val group: MyEventsGroup, val events: List<Event>)

data class MyEventsBoard(
    val going: List<MyEventsSection> = emptyList(),
    val organizing: List<MyEventsSection> = emptyList(),
    val saved: List<MyEventsSection> = emptyList(),
    val goingAhead: Int = 0,
    val awaiting: Int = 0,
    val organizingAhead: Int = 0,
    val requests: Int = 0,
    val savedAhead: Int = 0,
    val savedThisWeek: Int = 0,
    val goingBadge: Int = 0,
    val organizingBadge: Int = 0,
    val ticketsAhead: Int = 0
) {
    fun sections(tab: MyEventsTab) = when (tab) {
        MyEventsTab.GOING -> going
        MyEventsTab.ORGANIZING -> organizing
        MyEventsTab.SAVED -> saved
        MyEventsTab.TICKETS -> emptyList()
    }

    fun isEmpty(tab: MyEventsTab) = sections(tab).isEmpty()

    /** «Найближча» — велика картка: в «Іду» перша з першого розділу попереду, в «Організовую» — з «Найближчих». */
    fun hero(tab: MyEventsTab): String? = when (tab) {
        MyEventsTab.GOING -> going.firstOrNull { it.group != MyEventsGroup.PAST }?.events?.firstOrNull()?.id
        MyEventsTab.ORGANIZING -> organizing.firstOrNull { it.group == MyEventsGroup.UPCOMING }?.events?.firstOrNull()?.id
        else -> null
    }

    fun nothingAhead(tab: MyEventsTab) = when (tab) {
        MyEventsTab.GOING -> goingAhead == 0
        MyEventsTab.ORGANIZING -> organizingAhead == 0
        MyEventsTab.SAVED -> savedAhead == 0
        MyEventsTab.TICKETS -> ticketsAhead == 0
    }

    /** Доти розріз за замовчуванням не обираємо: порожній знімок до завантаження закріпив би «Іду». */
    val anythingAhead: Boolean get() = goingAhead + organizingAhead + savedAhead + ticketsAhead > 0

    val openingTab: MyEventsTab
        get() = when {
            goingAhead > 0 -> MyEventsTab.GOING
            organizingAhead > 0 -> MyEventsTab.ORGANIZING
            ticketsAhead > 0 -> MyEventsTab.TICKETS
            savedAhead > 0 -> MyEventsTab.SAVED
            else -> MyEventsTab.GOING
        }
}

/** Дії на панелі «Іду»: квиток з гаманця, маршрут, чат. */
enum class GoingAction { TICKET, ROUTE, CHAT }

object MyEventsRules {
    const val PAST_PREVIEW = 3

    /** Дві дії, що є, у такому порядку. Адресу, яку сервер приховав, не прокласти; чат бачать лише підтверджені. */
    fun goingActions(event: Event, hasTicket: Boolean): List<GoingAction> = buildList {
        if (hasTicket) add(GoingAction.TICKET)
        if (!event.addressLocked) add(GoingAction.ROUTE)
        if (event.gathering?.joined == true) add(GoingAction.CHAT)
    }.take(2)

    const val COUNTDOWN_MAX_MINUTES = 24 * 60

    /** «Сьогодні» і «цього тижня» — за поясом телефона [zone]: це про день людини, а не події. */
    fun board(
        events: List<Event>,
        userId: String?,
        savedIds: Collection<String>,
        waitlistedIds: Collection<String>,
        requests: List<JoinRequest>,
        unreadEventIds: Collection<String>,
        now: Instant,
        zone: TimeZone,
        tickets: List<WalletTicket> = emptyList()
    ): MyEventsBoard {
        val saved = savedIds.toSet(); val queued = waitlistedIds.toSet(); val unread = unreadEventIds.toSet()
        val today = now.toLocalDateTime(zone).date
        val weekEnd = today.plus(DatePeriod(days = DayOfWeek.SUNDAY.ordinal - today.dayOfWeek.ordinal))
        fun startDate(event: Event): LocalDate? = event.startInstant?.toLocalDateTime(zone)?.date
        fun past(event: Event) = event.hasEnded(now)

        // Гість лише зберігає: без перевірки `null == null` зібрав би в «Організую» всі імпортовані закладки.
        val mine = if (userId == null) emptyList() else events.filter { it.organizerId == userId }
        val going = if (userId == null) emptyList() else events.filter { event ->
            val room = event.gathering ?: return@filter false
            room.organizerId != userId && (room.joined || room.awaitingApproval || event.id in queued)
        }

        val goingAhead = going.filterNot(::past)
        val (todays, next) = goingAhead.partition { event ->
            event.isUnderway(now) || startDate(event)?.let { it <= today } == true
        }
        val goingPast = going.filter { past(it) && it.gathering?.joined == true && !it.isCancelled }.asReversed()

        val mineAhead = mine.filterNot(::past)
        val minePast = mine.filter { past(it) && !it.isCancelled }.asReversed()

        val savedAhead = events.filter { it.id in saved && !past(it) }
        val (thisWeek, afterWeek) = savedAhead.partition { event ->
            event.isUnderway(now) || startDate(event)?.let { it <= weekEnd } == true
        }

        val aheadIds = mineAhead.mapTo(HashSet()) { it.id }
        val openRequests = requests.count { it.eventId in aheadIds }

        return MyEventsBoard(
            going = sections(MyEventsGroup.TODAY to todays, MyEventsGroup.UPCOMING to next, MyEventsGroup.PAST to goingPast),
            organizing = sections(MyEventsGroup.UPCOMING to mineAhead, MyEventsGroup.PAST to minePast),
            saved = sections(MyEventsGroup.THIS_WEEK to thisWeek, MyEventsGroup.LATER to afterWeek),
            goingAhead = goingAhead.size,
            awaiting = goingAhead.count { it.gathering?.awaitingApproval == true },
            organizingAhead = mineAhead.size,
            requests = openRequests,
            savedAhead = savedAhead.size,
            savedThisWeek = thisWeek.size,
            // Непрочитане рахуємо й у минулих: бейдж вкладки знає про всі чати, і чип не має з ним розходитись.
            goingBadge = going.count { it.id in unread },
            organizingBadge = mine.count { it.id in unread } + openRequests,
            ticketsAhead = tickets.count { !it.isPast(now) }
        )
    }

    private fun sections(vararg groups: Pair<MyEventsGroup, List<Event>>) =
        groups.filter { it.second.isNotEmpty() }.map { MyEventsSection(it.first, it.second) }
}
