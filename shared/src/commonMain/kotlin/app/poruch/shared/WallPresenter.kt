package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * «Живі стіни» (docs/walls.md). [loading] — лише про [marks]. [opened] є, а [openedMap] ще null — мапа стіни в дорозі;
 * не відкрилась — [opened] знову null, а причина в [AppState.notice]. [sent] — щойно залишений напис, [takenMark] —
 * щойно взяте: обидва живуть до [WallPresenter.close]. [picked] — картка на мапі, від камери не залежить. [places] — свої заклади поруч, порожньо — подарунок лишити ніде.
 */
data class WallState(
    val marks: List<WallMark> = emptyList(),
    val loading: Boolean = false,
    val sending: Boolean = false,
    val opened: WallMark? = null,
    val openedMap: ByteArray? = null,
    /** Фото за стіною, якщо [opened] — подарунок. Приходить не пізніше за [openedMap]. */
    val openedRoom: ByteArray? = null,
    val sent: WallMark? = null,
    val takenMark: WallMark? = null,
    val places: List<WallPlace> = emptyList(),
    /** Від дотику до піна й до мапи простору. Стало `false` без [openedMap] — відкрити не вдалось. */
    val opening: Boolean = false,
    val picked: WallMark? = null
)

/** Один на застосунок ([PoruchApp.walls]): мапа й камера дивляться на ті самі [WallState.marks]. */
class WallPresenter internal constructor(private val walls: WallRepository?, private val store: AppStore) {
    private val current = MutableStateFlow(WallState())
    val state: StateFlow<WallState> = current.asStateFlow()

    private val loadJob = LatestJob(store.scope)
    private val openJob = LatestJob(store.scope)
    private val pickJob = LatestJob(store.scope)

    fun observe(onEach: (WallState) -> Unit): Subscription {
        val job = store.scope.launch { state.collect { onEach(it) } }
        return Subscription { job.cancel() }
    }

    /** [quiet] — мапа підвантажує сусідство сама: збій лише в лозі, без банера. */
    fun load(latitude: Double, longitude: Double, quiet: Boolean = false) {
        current.update { it.copy(loading = true) }
        loadJob.launch {
            try {
                val marks = repository().near(latitude, longitude)
                current.update { it.copy(marks = marks, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.update { it.copy(loading = false) }
                failed("load", e, quiet)
            }
            val places = placesNear(latitude, longitude)
            current.update { it.copy(places = places) }
        }
    }

    /** Доповнення до мапи: збій лише в лог. */
    private suspend fun placesNear(latitude: Double, longitude: Double): List<WallPlace> = try {
        if (store.value.signedIn) repository().places(latitude, longitude) else emptyList()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        PoruchLog.w("walls") { "places not loaded: ${e.asAppError()}" }
        emptyList()
    }

    fun open(id: String) {
        PoruchLog.i("walls") { "open ${id.shortId()}" }
        current.update { state -> state.copy(opened = state.marks.firstOrNull { it.id == id }, openedMap = null, openedRoom = null, takenMark = null, opening = true) }
        openJob.launch {
            try {
                val mark = repository().one(id)
                current.update { it.copy(opened = mark).with(mark) }
                val room = repository().room(mark)
                val map = repository().worldMap(mark)
                current.update { it.copy(openedMap = map, openedRoom = room, opening = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.update { it.copy(opened = null, openedMap = null, openedRoom = null, opening = false) }
                if ((e as? AppFailure)?.error == AppError.WallGone) forget(id)
                failed("open", e)
            }
        }
    }

    /** Картка на мапі: з піна видно одразу, за посиланням — щойно відповість сервер. Файлів стіни ще не тягнемо. */
    fun pick(id: String) {
        current.update { state -> state.copy(picked = state.marks.firstOrNull { it.id == id }) }
        pickJob.launch {
            try {
                val mark = repository().one(id)
                current.update { it.with(mark).copy(picked = mark) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? AppFailure)?.error == AppError.WallGone) forget(id)
                failed("pick", e)
            }
        }
    }

    fun unpick() {
        pickJob.cancel()
        current.update { it.copy(picked = null) }
    }

    fun leave(draft: WallMarkDraft, photo: ByteArray, worldMap: ByteArray, room: ByteArray? = null) = store.mutate {
        val repository = signedInRepository()
        if (!WallRules.isReady(draft.text)) fail(AppError.Rejected)
        PoruchLog.i("walls") { "leave ${draft.id.shortId()} kind=${draft.kind.key} map=${worldMap.size}" }
        current.update { it.copy(sending = true, sent = null) }
        try {
            val mark = repository.leave(draft, photo, worldMap, room)
            current.update { it.copy(marks = listOf(mark) + it.marks.filterNot { old -> old.id == mark.id }, sent = mark) }
        } finally {
            current.update { it.copy(sending = false) }
        }
    }

    fun take(id: String) = store.mutate {
        val mark = signedInRepository().take(id)
        current.update { it.with(mark).copy(takenMark = mark) }
    }

    fun remove(mark: WallMark) = store.mutate {
        try {
            signedInRepository().remove(mark)
        } catch (e: AppFailure) {
            // Уже нема — саме цього й хотіли.
            if (e.error != AppError.WallGone) throw e
        }
        forget(mark.id)
    }

    fun report(id: String, reason: ReportReason, details: String?) = store.mutate {
        val repository = signedInRepository()
        PoruchLog.i("safety") { "report wall ${id.shortId()} reason=${reason.key}" }
        repository.report(id, reason, details)
        store.tell(AppMessage.REPORT_SENT)
    }

    fun close() {
        openJob.cancel()
        current.update { it.copy(opened = null, openedMap = null, openedRoom = null, sent = null, takenMark = null, opening = false) }
    }

    private fun repository() = walls ?: fail(AppError.ServiceUnavailable)
    private fun signedInRepository() = repository().also { if (!store.value.signedIn) fail(AppError.SessionRequired) }

    private fun failed(what: String, e: Exception, quiet: Boolean = false) {
        val error = e.asAppError()
        PoruchLog.w("walls") { "$what failed: $error" }
        if (!quiet) store.failed(error)
    }

    private fun WallState.with(mark: WallMark) = copy(
        marks = marks.map { if (it.id == mark.id) mark else it },
        opened = if (opened?.id == mark.id) mark else opened,
        picked = if (picked?.id == mark.id) mark else picked
    )

    private fun forget(id: String) = current.update { state ->
        val here = state.opened?.id == id
        state.copy(
            marks = state.marks.filterNot { it.id == id },
            opened = state.opened.takeUnless { here }, openedMap = state.openedMap.takeUnless { here },
            openedRoom = state.openedRoom.takeUnless { here },
            sent = state.sent?.takeUnless { it.id == id }, picked = state.picked?.takeUnless { it.id == id }
        )
    }
}
