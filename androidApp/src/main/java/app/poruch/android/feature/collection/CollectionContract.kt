package app.poruch.android.feature.collection

sealed interface CollectionIntent {
    data object Back : CollectionIntent
    data class OpenEvent(val id: String) : CollectionIntent
    data class ToggleSaved(val id: String) : CollectionIntent
    data class SelectDay(val start: Long) : CollectionIntent
    data object ShowCity : CollectionIntent
}

sealed interface CollectionEffect {
    data object Back : CollectionEffect
    data class OpenDetail(val id: String) : CollectionEffect
    data object OpenMap : CollectionEffect
}
