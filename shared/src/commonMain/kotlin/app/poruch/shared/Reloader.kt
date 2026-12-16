package app.poruch.shared

internal class Reloader(private val discovery: DiscoveryEngine, private val library: UserLibrary) {
    fun lists() { discovery.refresh(); library.load() }

    fun all() { lists(); library.openEventId?.let { library.select(it, full = true) } }

    fun resumed() { discovery.refreshIfStale(); library.loadIfStale(); library.openEventId?.let { library.select(it, full = true) } }

    /** Індекс міста (до 5000 подій) — лише з [index]: участь, черга чи оцінка міняють лише свою картку. */
    fun changed(id: String, index: Boolean = false) {
        if (index) discovery.refresh()
        discovery.reloadCard(id); library.load()
        if (library.openEventId == id) library.select(id, full = true)
    }

    suspend fun awaitAll() { discovery.awaitSearch(); library.awaitList(); library.awaitDetail() }
}
