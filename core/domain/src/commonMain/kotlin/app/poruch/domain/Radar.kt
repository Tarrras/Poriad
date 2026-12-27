package app.poruch.domain

data class RadarEvent(
    val eventId: String,
    val title: String,
    val startsAt: String,
    val timeZone: String,
    val category: EventCategory = EventCategory.UNKNOWN
) {
    val displayTitle: String by lazy { TitleRules.display(title) }
}

data class RadarCity(val city: String, val startsAt: String)

/** Найближчі вихідні з датою артиста в іншому місті, що складаються в поїздку з дому поїздок. */
data class RadarTrip(val eventId: String, val city: String, val startsAt: String)

data class ArtistRadar(
    val artistId: String,
    val name: String,
    val kind: ArtistKind?,
    val next: RadarEvent?,
    val inCity: Int,
    val elsewhere: List<RadarCity>,
    val trip: RadarTrip? = null
)

data class RadarDate(val event: RadarEvent, val artists: List<String>)

data class PopularArtist(val artistId: String, val name: String, val kind: ArtistKind?, val upcoming: Int, val firstAt: String?)

data class GuestArtist(val id: String, val name: String)

/** Назви методів не `read`/`write`: Kotlin/Native інакше перейменував би їх у протоколах, які вже реалізує iOS. */
interface GuestArtistStore {
    fun artists(): List<GuestArtist>
    fun saveArtists(artists: List<GuestArtist>)
}

object RadarRules {
    const val HOME_ROWS = 3

    fun dates(rows: List<ArtistRadar>): List<RadarDate> =
        rows.mapNotNull { row -> row.next?.let { it to row.name } }
            .groupBy { it.first.eventId }
            .map { (_, pairs) -> RadarDate(pairs.first().first, pairs.map { it.second }.distinct()) }
            .sortedBy { it.event.startsAt }

    /** «Поїхати» — лише в рядку «Поки не у вашому місті»: є дата в місті «Афіші» — рядок про неї. */
    fun trip(row: ArtistRadar): RadarTrip? = row.trip?.takeIf { row.next == null }

    /** Міста й дати того рядка. З поїздкою — лише її: рядок і екран поїздки мають називати те саме. */
    fun elsewhere(row: ArtistRadar): List<RadarCity> = trip(row)?.let { listOf(RadarCity(it.city, it.startsAt)) } ?: row.elsewhere

    const val PICKER = 24
}
