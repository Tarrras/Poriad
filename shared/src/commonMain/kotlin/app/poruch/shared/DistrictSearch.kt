package app.poruch.shared

import app.poruch.domain.District
import app.poruch.domain.DistrictHit
import app.poruch.domain.EventIndexEntry

/** Один екземпляр — одне застосування ([hits] чи [all]): кеш тримає лише останній вхід. */
internal class DistrictSearch {
    private var from: Triple<String?, List<District>, List<EventIndexEntry>>? = null
    private var hits: List<DistrictHit> = emptyList()

    fun hits(text: String, districts: List<District>, index: List<EventIndexEntry>): List<DistrictHit> =
        remember(text, districts, index) { if (text.isBlank()) emptyList() else District.search(districts, text, index) }

    fun all(districts: List<District>, index: List<EventIndexEntry>): List<DistrictHit> =
        remember(null, districts, index) { District.ranked(districts, index) }

    private inline fun remember(
        text: String?, districts: List<District>, index: List<EventIndexEntry>, compute: () -> List<DistrictHit>
    ): List<DistrictHit> {
        val last = from
        if (last == null || last.first != text || last.second !== districts || last.third !== index) {
            hits = compute()
            from = Triple(text, districts, index)
        }
        return hits
    }
}
