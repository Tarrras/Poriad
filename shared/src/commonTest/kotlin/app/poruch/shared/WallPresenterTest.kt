package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class WallPresenterTest {
    private fun mark(id: String, left: Int? = null, taken: Boolean = false) = WallMark(id, if (left == null) WallMarkKind.NOTE else WallMarkKind.DROP,
        "ТУТ", null, "u", "Оля", false, 46.48, 30.72, "photo", "map", "2026-12-23T10:00:00Z", "2026-12-24T10:00:00Z", left, taken)
    private val draft = WallMarkDraft("new", WallMarkKind.NOTE, "Я ТУТ", null, 46.48, 30.72, null, null)

    private inner class Walls : WallRepository {
        var error: AppError? = null
        var upload: CompletableDeferred<Unit>? = null
        var marks = listOf(mark("w1"), mark("d1", left = 2))
        val reports = mutableListOf<String>()
        private fun check() { error?.let { fail(it) } }
        override suspend fun near(latitude: Double, longitude: Double): List<WallMark> { check(); return marks }
        var placesError: AppError? = null
        override suspend fun places(latitude: Double, longitude: Double): List<WallPlace> { placesError?.let { fail(it) }; return listOf(WallPlace("p1", "Кавʼярня")) }
        override suspend fun one(id: String): WallMark { check(); return marks.first { it.id == id } }
        override suspend fun worldMap(mark: WallMark): ByteArray { check(); return byteArrayOf(7) }
        override suspend fun room(mark: WallMark): ByteArray? = if (mark.kind == WallMarkKind.DROP) byteArrayOf(9) else null
        override suspend fun leave(draft: WallMarkDraft, photo: ByteArray, worldMap: ByteArray, room: ByteArray?): WallMark { upload?.await(); check(); return mark(draft.id) }
        override suspend fun take(id: String): WallMark { check(); return mark(id, left = 1, taken = true) }
        override suspend fun remove(mark: WallMark) = check()
        override suspend fun report(id: String, reason: ReportReason, details: String?) { check(); reports += id }
    }

    private val walls = Walls()
    private fun TestScope.store(user: String? = "me") = AppStore(AppState(session = SessionState(userId = user)), backgroundScope)
    private fun AppStore.failure() = (value.notice as? AppNotice.Failed)?.error

    @Test fun marksLoadAndAFailureKeepsThem() = runTest {
        val store = store(user = null); val presenter = WallPresenter(walls, store)
        val seen = mutableListOf<WallState>()
        val subscription = presenter.observe { seen += it }
        presenter.load(46.48, 30.72); assertTrue(presenter.state.value.loading)
        runCurrent()
        assertEquals(listOf("w1", "d1"), presenter.state.value.marks.map { it.id })
        assertFalse(seen.last().loading)
        walls.error = AppError.Network
        presenter.load(46.48, 30.72); runCurrent()
        assertEquals(2, presenter.state.value.marks.size)
        assertFalse(presenter.state.value.loading)
        assertEquals(AppError.Network, store.failure())
        subscription.close()
    }

    @Test fun ownPlacesComeOnlyWithAnAccountAndNeverCostTheMarks() = runTest {
        val store = store(); val presenter = WallPresenter(walls, store)
        presenter.load(46.48, 30.72); runCurrent()
        assertEquals(listOf(WallPlace("p1", "Кавʼярня")), presenter.state.value.places)

        walls.placesError = AppError.ServiceUnavailable
        presenter.load(46.48, 30.72); runCurrent()
        assertEquals(2, presenter.state.value.marks.size)
        assertTrue(presenter.state.value.places.isEmpty())
        assertNull(store.value.notice, "the map works without them")

        walls.placesError = null
        presenter.load(46.48, 30.72); runCurrent()
        store.update { it.copy(session = it.session.copy(userId = null)) }
        presenter.load(46.48, 30.72); runCurrent()
        assertTrue(presenter.state.value.places.isEmpty(), "a guest has none")
    }

    @Test fun openingBringsTheMapAndAGoneWallLeavesTheList() = runTest {
        val store = store(user = null); val presenter = WallPresenter(walls, store)
        presenter.load(46.48, 30.72); runCurrent()
        presenter.open("w1")
        assertEquals("w1", presenter.state.value.opened?.id, "a known wall opens at once")
        assertNull(presenter.state.value.openedMap); assertTrue(presenter.state.value.opening)
        runCurrent()
        assertContentEquals(byteArrayOf(7), presenter.state.value.openedMap); assertFalse(presenter.state.value.opening)
        assertNull(presenter.state.value.openedRoom, "nothing is behind a note")
        presenter.open("d1"); runCurrent()
        assertContentEquals(byteArrayOf(9), presenter.state.value.openedRoom)
        presenter.close()
        assertNull(presenter.state.value.openedRoom)
        assertNull(presenter.state.value.opened); assertNull(presenter.state.value.openedMap)

        walls.error = AppError.WallGone
        presenter.open("w1"); runCurrent()
        assertNull(presenter.state.value.opened)
        assertFalse(presenter.state.value.opening, "the camera goes back to a clean wall")
        assertEquals(listOf("d1"), presenter.state.value.marks.map { it.id })
        assertEquals(AppError.WallGone, store.failure())
    }

    @Test fun aCardComesFromAPinOrALinkAndOutlivesTheCamera() = runTest {
        val store = store(user = null); val presenter = WallPresenter(walls, store)
        presenter.pick("w1")
        assertNull(presenter.state.value.picked, "a link knows only the id")
        runCurrent()
        assertEquals("w1", presenter.state.value.picked?.id)
        assertNull(presenter.state.value.openedMap, "the heavy files wait for the camera")
        assertTrue(presenter.state.value.marks.isEmpty(), "someone's private note does not join the map")

        presenter.load(46.48, 30.72); runCurrent()
        presenter.pick("d1")
        assertEquals("d1", presenter.state.value.picked?.id, "a pin opens at once")
        runCurrent(); presenter.close()
        assertEquals("d1", presenter.state.value.picked?.id)
        presenter.unpick()
        assertNull(presenter.state.value.picked)

        walls.error = AppError.Network
        presenter.pick("w1"); runCurrent()
        assertEquals("w1", presenter.state.value.picked?.id, "a known wall stays readable offline")
        walls.error = AppError.WallGone
        presenter.pick("w1"); runCurrent()
        assertNull(presenter.state.value.picked)
        assertEquals(listOf("d1"), presenter.state.value.marks.map { it.id })
        assertEquals(AppError.WallGone, store.failure())
    }

    @Test fun leavingShowsProgressAndTheResult() = runTest {
        val store = store(); val presenter = WallPresenter(walls, store)
        walls.upload = CompletableDeferred()
        presenter.leave(draft, byteArrayOf(1), byteArrayOf(2)); runCurrent()
        assertTrue(presenter.state.value.sending)
        walls.upload!!.complete(Unit); runCurrent()
        assertFalse(presenter.state.value.sending)
        assertEquals("new", presenter.state.value.sent?.id)
        assertEquals(listOf("new"), presenter.state.value.marks.map { it.id })

        walls.error = AppError.TooManyWalls
        presenter.leave(draft, byteArrayOf(1), byteArrayOf(2)); runCurrent()
        assertFalse(presenter.state.value.sending); assertNull(presenter.state.value.sent)
        assertEquals(AppError.TooManyWalls, store.failure())
    }

    @Test fun aGuestLooksButDoesNotWrite() = runTest {
        val store = store(user = null); val presenter = WallPresenter(walls, store)
        presenter.leave(draft, byteArrayOf(1), byteArrayOf(2)); runCurrent()
        assertEquals(AppError.SessionRequired, store.failure())
        assertNull(presenter.state.value.sent)
    }

    @Test fun takingUpdatesTheOpenWall() = runTest {
        val presenter = WallPresenter(walls, store())
        presenter.load(46.48, 30.72); presenter.open("d1"); runCurrent()
        presenter.take("d1"); runCurrent()
        val state = presenter.state.value
        assertEquals("d1", state.takenMark?.id)
        assertEquals(1, state.opened?.left); assertTrue(state.opened!!.taken)
        assertEquals(1, state.marks.first { it.id == "d1" }.left)
    }

    @Test fun removingWhatIsAlreadyGoneStillClearsIt() = runTest {
        val store = store(); val presenter = WallPresenter(walls, store)
        presenter.load(46.48, 30.72); presenter.open("w1"); runCurrent()
        walls.error = AppError.WallGone
        presenter.remove(presenter.state.value.opened!!); runCurrent()
        assertEquals(listOf("d1"), presenter.state.value.marks.map { it.id })
        assertNull(presenter.state.value.opened); assertNull(store.value.notice)
    }

    @Test fun aReportSaysThanks() = runTest {
        val store = store(); val presenter = WallPresenter(walls, store)
        presenter.report("w1", ReportReason.SPAM, null); runCurrent()
        assertEquals(listOf("w1"), walls.reports)
        assertEquals(AppNotice.Told(AppMessage.REPORT_SENT), store.value.notice)
    }
}
