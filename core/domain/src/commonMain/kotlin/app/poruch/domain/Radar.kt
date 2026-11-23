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

data class ArtistRadar(
    val artistId: String,
    val name: String,
    val kind: ArtistKind?,
    val next: RadarEvent?,
    val inCity: Int,
    val elsewhere: List<RadarCity>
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

    const val PICKER = 24
}
