package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AppStoreTest {
    @Test fun launchWaitsForTheFirstFeedUnlessOnboardingIsNext() {
        assertTrue(AppState().launchReady, "новачок іде в онбординг, видачу не чекаємо")
        val returning = AppState(taste = Taste(answered = true))
        assertFalse(returning.launchReady)
        assertTrue(returning.copy(home = returning.home.copy(loaded = true)).launchReady)
    }

    @Test fun aSecondMutationWhileOneRunsIsIgnored() = runTest {
        val store = AppStore(AppState(), backgroundScope)
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        store.mutate { runs++; gate.await() }
        store.mutate { runs++ }
        runCurrent()
        assertEquals(1, runs)
        assertTrue(store.value.mutating)
        gate.complete(Unit); runCurrent()
        assertFalse(store.value.mutating)
        store.mutate { runs++ }; runCurrent()
        assertEquals(2, runs, "після завершення наступна зміна проходить")
    }

    @Test fun aFailureBecomesANoticeAndReleasesTheGate() = runTest {
        val store = AppStore(AppState(notice = AppNotice.Told(AppMessage.SIGNED_IN)), backgroundScope)
        store.mutate { fail(AppError.EventFull) }; runCurrent()
        assertEquals(AppNotice.Failed(AppError.EventFull), store.value.notice)
        assertFalse(store.value.mutating)
        store.mutate { throw IllegalStateException("boom") }; runCurrent()
        assertEquals(AppNotice.Failed(AppError.ServiceUnavailable), store.value.notice)
    }

    @Test fun startingAMutationClearsThePreviousNotice() = runTest {
        val store = AppStore(AppState(notice = AppNotice.Told(AppMessage.SIGNED_IN)), backgroundScope)
        store.mutate { }; runCurrent()
        assertNull(store.value.notice)
        store.tell(AppMessage.JOINED_EVENT)
        assertEquals(AppNotice.Told(AppMessage.JOINED_EVENT), store.value.notice)
    }

    @Test fun aQueuedMutationRunsAfterTheCurrentOne() = runTest {
        val store = AppStore(AppState(), backgroundScope)
        val gate = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        store.mutate { gate.await(); order += "first" }
        store.mutate(queued = true) { order += "callback" }
        runCurrent()
        assertEquals(emptyList(), order)
        gate.complete(Unit); runCurrent()
        assertEquals(listOf("first", "callback"), order)
    }

    @Test fun onlyAPersonsActionCountsAsAnAuthWall() = runTest {
        val tracked = mutableListOf<String>()
        PoruchAnalytics.sink = { name, _ -> tracked += name }
        try {
            val store = AppStore(AppState(), backgroundScope)
            store.failed(AppError.SessionRequired)
            assertEquals(emptyList(), tracked)
            store.mutate { fail(AppError.SessionRequired) }; runCurrent()
            assertEquals(listOf("auth_wall"), tracked)
        } finally { PoruchAnalytics.sink = null }
    }
}
