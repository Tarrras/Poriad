package app.poruch.android.ui

import androidx.compose.ui.graphics.vector.ImageVector
import app.poruch.android.R
import app.poruch.domain.EventCategory
import app.poruch.domain.EventRules
import app.poruch.domain.Event
import app.poruch.domain.EventSession
import app.poruch.domain.Listing
import app.poruch.domain.Offer
import app.poruch.domain.Trip
import app.poruch.domain.TripRules
import app.poruch.domain.TripRun
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

val categories = EventCategory.selectable

fun categoryLabel(category: EventCategory) = when (category) {
    EventCategory.MUSIC -> R.string.music
    EventCategory.SPORT -> R.string.sport
    EventCategory.ART -> R.string.art
    EventCategory.FOOD -> R.string.food
    EventCategory.GAMES -> R.string.games
    EventCategory.OUTDOORS -> R.string.outdoors
    EventCategory.SOCIAL -> R.string.social
    EventCategory.COMEDY -> R.string.comedy
    EventCategory.KIDS -> R.string.kids
    EventCategory.TOURS -> R.string.tours
    EventCategory.CONFERENCE -> R.string.conference
    EventCategory.CINEMA -> R.string.cinema
    EventCategory.UNKNOWN -> R.string.category_other
}

fun categoryIcon(category: EventCategory): ImageVector = when (category) {
    EventCategory.MUSIC -> PoruchIcons.music
    EventCategory.SPORT -> PoruchIcons.sport
    EventCategory.ART -> PoruchIcons.art
    EventCategory.FOOD -> PoruchIcons.food
    EventCategory.GAMES -> PoruchIcons.games
    EventCategory.OUTDOORS -> PoruchIcons.outdoors
    EventCategory.COMEDY -> PoruchIcons.comedy
    EventCategory.KIDS -> PoruchIcons.kids
    EventCategory.TOURS -> PoruchIcons.tours
    EventCategory.CONFERENCE -> PoruchIcons.conference
    EventCategory.CINEMA -> PoruchIcons.cinema
    EventCategory.SOCIAL, EventCategory.UNKNOWN -> PoruchIcons.social
}

private val ukrainian: Locale = Locale.forLanguageTag("uk")

private fun zoned(event: Event) = runCatching { Instant.parse(event.startsAt).atZone(ZoneId.of(event.timeZone)) }.getOrNull()

private fun zonedEnd(event: Event) = runCatching { Instant.parse(event.endsAt).atZone(ZoneId.of(event.timeZone)) }.getOrNull()

/** Кеш форматерів за шаблоном: `ofPattern` дорогий, а `eventOverline` кличуть на кожен рядок скролу. */
private val patterns = ConcurrentHashMap<String, DateTimeFormatter>()

private fun pattern(value: String): DateTimeFormatter =
    patterns.getOrPut(value) { DateTimeFormatter.ofPattern(value, ukrainian) }

/** Слова для дат: форматування без Context, тож служить і composable, і шерингу. */
data class DateWords(
    val today: String, val tomorrow: String, val underway: String,
    val until: String,
    val weekdayOn: List<String>,
    val alsoAt: String = "+%1\$s",
    val moreDates: (Int) -> String = { "+$it" },
    val moreShowings: (Int) -> String = { "+$it" }
)

/** Раз на конфігурацію, а не на картку: `getStringArray` будує новий масив щоразу. */
@Composable
fun dateWords(): DateWords {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { context.dateWords() }
}

fun Context.dateWords(): DateWords = DateWords(
    today = getString(R.string.today),
    tomorrow = getString(R.string.tomorrow),
    underway = getString(R.string.underway_now),
    until = getString(R.string.underway_until),
    weekdayOn = resources.getStringArray(R.array.weekday_on).toList(),
    alsoAt = getString(R.string.series_also_at),
    moreDates = { resources.getQuantityString(R.plurals.series_more_dates, it, it) },
    moreShowings = { resources.getQuantityString(R.plurals.series_more_showings, it, it) }
)

private const val HOUR = "HH:mm"

/** Дата словами людини. Поза поточним роком — з роком, інакше «13 березня» читається як минуле. */
private fun dayLabel(at: ZonedDateTime, now: ZonedDateTime, words: DateWords, short: Boolean): String {
    val date = at.toLocalDate()
    val today = now.toLocalDate()
    val days = ChronoUnit.DAYS.between(today, date)
    return when {
        days == 0L -> words.today
        days == 1L -> words.tomorrow
        days in 2L..6L -> words.weekdayOn.getOrElse(at.dayOfWeek.value - 1) {
            at.format(pattern(if (short) "EEE, d MMM" else "EEEE, d MMMM"))
        }
        date.year != today.year ->
            at.format(pattern(if (short) "EEE, d MMM yyyy" else "d MMMM yyyy"))
        else ->
            at.format(pattern(if (short) "EEE, d MMM" else "EEEE, d MMMM"))
    }
}

/** Не через [dayLabel], бо «до у суботу» — не речення. */
private fun plainDate(at: ZonedDateTime, withYear: Boolean): String =
    at.format(pattern(if (withYear) "d MMMM yyyy" else "d MMMM"))

private fun rangeLabel(start: ZonedDateTime, end: ZonedDateTime, now: ZonedDateTime): String {
    val year = now.toLocalDate().year
    val withYear = start.year != year || end.year != year
    return "${plainDate(start, withYear)} – ${plainDate(end, withYear)}"
}

/**
 * Надрядок картки: «СЬОГОДНІ · 18:30», «СБ, 13 БЕР. 2027 · 18:00», у поясі події. Для того,
 * що вже йде: сеанс — «ТРИВАЄ ЗАРАЗ», прокат — «ДО 30 ВЕРЕСНЯ». Минуле — просто датою:
 * «20 ВЕРЕСНЯ · 14:00», бо «НД» тижневої давності читається як найближча неділя.
 */
fun eventOverline(event: Event, words: DateWords, now: Instant = Instant.now()): String {
    val at = zoned(event) ?: return event.startsAt
    val instant = now.toKotlin()
    if (event.hasEnded(instant)) {
        val withYear = at.year != now.atZone(at.zone).year
        return "${plainDate(at, withYear)} · ${at.format(pattern(HOUR))}".uppercase(ukrainian)
    }
    // Про прокат питаємо лише коли подія вже йде: невідкрита виставка показує початок, як усі.
    if (event.isUnderway(instant)) {
        val end = if (event.isMultiDay) zonedEnd(event) else null
        if (end != null) {
            val withYear = end.year != now.atZone(at.zone).toLocalDate().year
            return words.until.format(ukrainian, plainDate(end, withYear)).uppercase(ukrainian)
        }
        return words.underway.uppercase(ukrainian)
    }
    val day = dayLabel(at, now.atZone(at.zone), words, short = true)
    return "$day · ${at.format(pattern(HOUR))}".uppercase(ukrainian)
}

/**
 * Пояс називаємо лише коли він відрізняється від поясу читача. Прокат — без години: вона читалась би як щоденний час
 * відкриття.
 */
fun eventTime(event: Event, words: DateWords, now: Instant = Instant.now()): String {
    val at = zoned(event) ?: return event.startsAt
    val here = now.atZone(at.zone)
    val instant = now.toKotlin()
    val prefix = if (event.isUnderway(instant)) "${words.underway} · " else ""
    if (event.isMultiDay) {
        zonedEnd(event)?.let { return prefix + rangeLabel(at, it, here) }
    }
    val day = dayLabel(at, here, words, short = false)
    val hour = at.format(pattern(HOUR))
    val zoneSuffix =
        if (at.zone.rules.getOffset(at.toInstant()) == ZoneId.systemDefault().rules.getOffset(at.toInstant())) ""
        else " " + at.format(pattern("z"))
    return "$prefix$day · $hour$zoneSuffix"
}

fun cardOverline(event: Event, words: DateWords, now: Instant = Instant.now()): String {
    val base = eventOverline(event, words, now)
    val note = seriesNote(event, words) ?: return base
    return "$base · ${note.uppercase(ukrainian)}"
}

/** Число, а не проміжок: прокат буває з розривами. Дні, а не сеанси, коли днів кілька. */
fun seriesNote(event: Event, words: DateWords): String? {
    if (!event.isSeries) return null
    val days = event.otherSessionDays
    if (days > 0) return words.moreDates(days)
    val others = event.otherSessionCount
    if (others == 1) {
        val next = event.sessions.firstOrNull { it.id != event.id } ?: return null
        val at = zoned(next) ?: return null
        return words.alsoAt.format(ukrainian, at.format(pattern(HOUR)))
    }
    return words.moreShowings(others)
}

/** Корінець зустрічі, якої ще нема (редактор): як [stubParts] з `medium`. */
fun draftStubParts(at: ZonedDateTime, words: DateWords, now: Instant = Instant.now()): Pair<String, String> {
    val days = ChronoUnit.DAYS.between(now.atZone(at.zone).toLocalDate(), at.toLocalDate())
    val day = if (days in 0L..6L) dayLabel(at, now.atZone(at.zone), words, short = true) else at.format(pattern("EE dd.MM"))
    return at.format(pattern(HOUR)) to day.uppercase(ukrainian)
}

/**
 * Велике й мале на корінці квитка. [compact] — малий корінець 56–60 dp: «СЬОГОДНІ» туди не влазить, тож і майбутнє датою
 * числом. Слова ті самі, що в iOS `stubParts`.
 */
fun stubParts(
    event: Event, words: DateWords, compact: Boolean = false,
    /** День словом лише на найближчий тиждень, далі коротко «ЧТ 12.11». */
    medium: Boolean = false, now: Instant = Instant.now()
): Pair<String, String> {
    val at = zoned(event) ?: return "—" to ""
    val instant = now.toKotlin()
    if (event.hasEnded(instant)) return at.format(pattern(HOUR)) to at.format(pattern("dd.MM"))
    if (event.isUnderway(instant)) {
        val end = if (event.isMultiDay) zonedEnd(event) else null
        // «ДО 30.11» великим, як «ЗАРАЗ»: малим словом після дати корінець читався задом наперед — «30.11 до».
        return if (end != null) "ДО ${end.format(pattern("dd.MM"))}" to "ТРИВАЄ" else "ЗАРАЗ" to "ТРИВАЄ"
    }
    val days = ChronoUnit.DAYS.between(now.atZone(at.zone).toLocalDate(), at.toLocalDate())
    val day = when {
        compact -> at.format(pattern("dd.MM"))
        medium && days !in 0L..6L -> at.format(pattern("EE dd.MM")).uppercase(ukrainian)
        else -> dayLabel(at, now.atZone(at.zone), words, short = true).uppercase(ukrainian)
    }
    return at.format(pattern(HOUR)) to day
}

/** День під годиною на великому корінці деталей: «сьогодні», «у пʼятницю», «19 грудня»; що вже йде чи минуло — як [stubParts]. */
fun stubDayLong(event: Event, words: DateWords, now: Instant = Instant.now()): String {
    val at = zoned(event) ?: return ""
    val instant = now.toKotlin()
    if (event.hasEnded(instant) || event.isUnderway(instant)) return stubParts(event, words, now = now).second
    return dayLabel(at, now.atZone(at.zone), words, short = false)
}

/** «неділя, 20 грудня, 18:00» у «Деталях» організатора. */
fun fullWhen(event: Event): String = zoned(event)?.format(pattern("EEEE, d MMMM, $HOUR")) ?: event.startsAt

/** «пт» і «19:00» на корінці в шапці чату. */
fun chatStub(event: Event): Pair<String, String>? = zoned(event)?.let { it.format(pattern("EEE")) to it.format(pattern(HOUR)) }

/** [text] — рядок корінця, [spoken] — те саме для TalkBack з повним днем тижня. */
data class CardWhen(val text: String, val spoken: String, val today: Boolean)

/** Коли — одним рядком на корінці картки події: «Сьогодні, 19:00», «Сб, 26 грудня, 19:00»; що вже йде — «До 30 листопада». */
fun cardWhen(event: Event, words: DateWords, now: Instant = Instant.now()): CardWhen {
    val at = zoned(event) ?: return CardWhen("", "", false)
    val instant = now.toKotlin()
    val here = now.atZone(at.zone)
    if (event.isUnderway(instant)) {
        val end = if (event.isMultiDay) zonedEnd(event) else null
        val text = end?.let { words.until.format(plainDate(it, it.year != here.year)).replaceFirstChar(Char::uppercase) } ?: words.underway
        return CardWhen(text, text, false)
    }
    val ahead = if (event.hasEnded(instant)) -1L else ChronoUnit.DAYS.between(here.toLocalDate(), at.toLocalDate())
    val hour = at.format(pattern(HOUR))
    if (ahead in 0L..1L) return "${dayLabel(at, here, words, short = false)}, $hour".let { CardWhen(it, it, ahead == 0L) }
    val date = plainDate(at, at.year != here.year)
    return CardWhen("${at.format(pattern("EE")).replaceFirstChar(Char::uppercase)}, $date, $hour", "${at.format(pattern("EEEE"))}, $date, $hour", false)
}

/** «пʼятниця» й «25 грудня»; попереду найближчі — «сьогодні» чи «завтра». */
private fun dayAndDate(at: ZonedDateTime, here: ZonedDateTime, words: DateWords, ahead: Long) = Pair(
    if (ahead in 0L..1L) dayLabel(at, here, words, short = false).lowercase(ukrainian) else at.format(pattern("EEEE")),
    plainDate(at, at.year != here.year)
)

/** Квиток у списку дат: «пʼятниця» і «25 грудня». */
fun sessionDay(session: EventSession, words: DateWords, now: Instant = Instant.now()): Pair<String, String> {
    val at = zoned(session) ?: return session.startsAt to ""
    val here = now.atZone(at.zone)
    return dayAndDate(at, here, words, ChronoUnit.DAYS.between(here.toLocalDate(), at.toLocalDate()))
}

/** «18:30» для «до 18:30» — лише коли кінець справжній ([Event.endKnown]), а не вигаданий імпортом. */
fun cardUntil(event: Event, now: Instant = Instant.now()): String? {
    val end = zonedEnd(event)?.takeIf { event.endKnown } ?: return null
    if (event.isMultiDay) return if (event.isUnderway(now.toKotlin())) null else end.format(pattern("d MMMM"))
    return end.format(pattern(HOUR))
}

/** «16 грудня» під словом дня на корінці панелі «Найближча». */
fun stubDate(event: Event): String? = zoned(event)?.format(pattern("d MMMM"))

/** «19:00» у поясі події. */
fun clockAt(at: kotlin.time.Instant, zone: String): String? =
    runCatching { Instant.ofEpochMilli(at.toEpochMilliseconds()).atZone(ZoneId.of(zone)).format(pattern(HOUR)) }.getOrNull()

fun sessionLabel(session: EventSession, words: DateWords, now: Instant = Instant.now()): Pair<String, String> {
    val at = zoned(session) ?: return session.startsAt to ""
    return dayLabel(at, now.atZone(at.zone), words, short = true) to at.format(pattern(HOUR))
}

private fun zoned(session: EventSession) =
    runCatching { Instant.parse(session.startsAt).atZone(ZoneId.of(session.timeZone)) }.getOrNull()

private fun Instant.toKotlin(): kotlin.time.Instant = kotlin.time.Instant.fromEpochSeconds(epochSecond, nano)

/** Невідома ціна — «джерело не сказало», а не нуль. */
@Composable
fun listingPrice(listing: Listing): String = priceLabel(listing.isFree, listing.priceMin)

/** Лише відома ціна: «Ціну вкаже джерело» на малому квитку — шум. */
@Composable
fun knownPrice(event: Event): String? {
    if (event.gathering != null) return peoplePrice(event) ?: stringResource(R.string.listing_free)
    return event.listing?.takeIf { it.isFree == true || it.priceMin != null }?.let { listingPrice(it) }
}

/** Ціна зустрічі точна, без «від». Null — безкоштовна чи афіша. */
@Composable
fun peoplePrice(event: Event): String? =
    event.gathering?.price?.let { stringResource(R.string.price_value, EventRules.formatPrice(it)) }

@Composable
fun offerPrice(offer: Offer): String = priceLabel(offer.isFree, offer.priceMin)

/** Корінець продавця: «400 ₴» великим і «від» дрібно. null — ціни продавець не сказав. */
@Composable
fun offerStub(offer: Offer): Pair<String, String?>? {
    if (offer.isFree == true) return "0 ₴" to null
    val price = offer.priceMin ?: return null
    return "${hryvnia(price)} ₴" to stringResource(R.string.listing_price_from, "").substringBefore(' ')
}

@Composable
private fun priceLabel(isFree: Boolean?, priceMin: Double?): String = when {
    isFree == true -> stringResource(R.string.listing_free)
    priceMin != null -> stringResource(R.string.listing_price_from, hryvnia(priceMin))
    else -> stringResource(R.string.listing_price_unknown)
}

/** Лише година, коли день той самий, що [ref]. Пояс — події. */
fun meetWhen(raw: String, ref: String?, zone: String): String {
    val at = zonedAt(raw, zone) ?: return raw
    return if (ref != null && sameDay(raw, ref, zone)) at.format(pattern(HOUR)) else at.format(pattern("EE, d MMMM 'о' HH:mm"))
}

/** Дедлайн порога: «чт, 12:00»; від тижня — з датою, бо день тижня вже двозначний. Той самий вигляд на iOS. */
fun gatherWhen(raw: String, zone: String): String {
    val at = zonedAt(raw, zone) ?: return raw
    val soon = java.time.Duration.between(Instant.now(), at.toInstant()) < java.time.Duration.ofDays(6)
    return at.format(pattern(if (soon) "EE, HH:mm" else "EE, d MMMM, HH:mm"))
}

fun sameDay(a: String, b: String, zone: String): Boolean {
    val x = zonedAt(a, zone) ?: return false
    val y = zonedAt(b, zone) ?: return false
    return x.toLocalDate() == y.toLocalDate()
}

private fun zonedAt(raw: String, zone: String) =
    runCatching { java.time.OffsetDateTime.parse(raw).toInstant().atZone(ZoneId.of(zone)) }.getOrNull()

fun previousDate(event: Event): String? {
    val raw = event.listing?.previousStartsAt ?: return null
    val zone = runCatching { ZoneId.of(event.timeZone) }.getOrNull() ?: return null
    return runCatching { Instant.parse(raw).atZone(zone).format(pattern("EE, d MMMM, HH:mm")) }.getOrNull()
}


internal fun hryvnia(amount: Double): String =
    if (amount == amount.toLong().toDouble()) amount.toLong().toString()
    else "%.2f".format(ukrainian, amount)

// «Підбірка»: моменти приходять мс зі спільного коду, пишемо їх у поясі пристрою, як і вікно дайджесту.

private fun local(ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

private fun String.capital() = replaceFirstChar { it.titlecase(ukrainian) }

/** «18:00» сеансу. */
fun collectionTime(ms: Long): String = local(ms).format(pattern(HOUR))

/** Решта сеансів події: того ж дня — година, інакше день тижня: «сб, нд», «18:00». */
fun collectionMore(at: Long, more: List<Long>): String {
    val day = local(at).toLocalDate()
    return more.map { local(it) }.map { if (it.toLocalDate() == day) it.format(pattern(HOUR)) else it.format(pattern("EEE")) }
        .distinct().joinToString(", ")
}

/** Плитка стрічки: стисла — «Пн», повна — «Сьогодні», «Завтра», «Сб 26». */
fun collectionDayLabel(start: Long, offset: Int, compact: Boolean, words: DateWords): String = when {
    compact -> local(start).format(pattern("EEE")).capital()
    offset == 0 -> words.today
    offset == 1 -> words.tomorrow
    else -> local(start).format(pattern("EEE d")).capital()
}

/** Заголовок дня «Пʼятниця» і підпис «завтра, 25 грудня». */
fun collectionDayTitle(start: Long): String = local(start).format(pattern("EEEE")).capital()

fun collectionDaySub(start: Long, offset: Int, words: DateWords): String {
    val date = local(start).format(pattern("d MMMM"))
    val near = when (offset) { 0 -> words.today; 1 -> words.tomorrow; else -> null }
    return listOfNotNull(near?.lowercase(ukrainian), date).joinToString(", ")
}

/** Корінець головної події: «завтра», «нд 27.12». */
fun collectionStubDay(at: Long, words: DateWords): String {
    val days = ChronoUnit.DAYS.between(java.time.LocalDate.now(), local(at).toLocalDate())
    return when (days) { 0L -> words.today; 1L -> words.tomorrow; else -> local(at).format(pattern("EEE dd.MM")) }
}

/** Дати вікна: «25–27 грудня», через місяць — «30 грудня – 2 січня». [to] — кінець, не включно. */
fun collectionRange(from: Long, to: Long): String {
    val start = local(from)
    val end = local(to - 1)
    return if (start.month == end.month) "${start.dayOfMonth}–${end.format(pattern("d MMMM"))}"
    else "${start.format(pattern("d MMMM"))} – ${end.format(pattern("d MMMM"))}"
}

// «Куди завгодно»: потяги й події поїздок — завжди в поясі [TripRules.zoneId], хоч де телефон. День з годиною й число з
// місяцем склеєні [NBSP]: на вузькому екрані час не йде на інший рядок сам.

/** Нерозривний пробіл. */
internal const val NBSP = '\u00a0'

private fun tripAt(raw: String) = zonedAt(raw, TripRules.zoneId)

/** «19:30». */
fun tripClock(raw: String): String = tripAt(raw)?.format(pattern(HOUR)) ?: raw

/** «сб 19:30». */
fun tripMoment(raw: String): String = tripAt(raw)?.format(pattern("EE${NBSP}HH:mm")) ?: raw

/** Новий час перенесеної події: «сб 9 січня о 18:00». */
fun tripWhen(raw: String): String = tripAt(raw)?.format(pattern("EE${NBSP}d${NBSP}MMMM 'о'${NBSP}HH:mm")) ?: raw

/** Виїзд і прибуття: «сб 08:37» і «15:35», через північ — «пт 22:12» і «сб 06:44». */
fun tripTimes(run: TripRun): Pair<String, String> =
    tripMoment(run.departsAt) to if (sameDay(run.departsAt, run.arrivesAt, TripRules.zoneId)) tripClock(run.arrivesAt) else tripMoment(run.arrivesAt)

/** Година події, а не в день прибуття потяга — з днем: «19:30», «нд 14:00». */
fun tripEventTime(trip: Trip): String =
    if (sameDay(trip.out.arrivesAt, trip.event.startsAt, TripRules.zoneId)) tripClock(trip.event.startsAt) else tripMoment(trip.event.startsAt)

/** «9–10 січня» за суботою «2027-01-09», [short] — «9–10 січ», через місяць — «31 жовтня – 1 листопада». */
fun tripWeekend(saturday: String, short: Boolean = false): String {
    val from = runCatching { java.time.LocalDate.parse(saturday) }.getOrNull() ?: return saturday
    val to = from.plusDays(1)
    // Не `MMM`: воно дає «січ.» із крапкою.
    fun month(day: java.time.LocalDate) = day.format(pattern("d MMMM")).substringAfter(' ').let { if (short) it.take(3) else it }
    return if (from.month == to.month) "${from.dayOfMonth}–${to.dayOfMonth}$NBSP${month(to)}"
    else "${from.dayOfMonth}$NBSP${month(from)} – ${to.dayOfMonth}$NBSP${month(to)}"
}

/** «28 грудня» ([NBSP]) за днем «2026-12-28». */
fun tripDate(day: String): String = runCatching { java.time.LocalDate.parse(day).format(pattern("d${NBSP}MMMM")) }.getOrDefault(day)

/** Нагадування напередодні: день тижня за Києвом і «18:00». */
fun tripEve(ms: Long): Pair<DayOfWeek, String> =
    Instant.ofEpochMilli(ms).atZone(ZoneId.of(TripRules.zoneId)).let { it.dayOfWeek to it.format(pattern(HOUR)) }
