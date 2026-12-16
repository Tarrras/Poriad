package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ProfilePassTest {
    private fun event(id:String,startsAt:String,gathering:Gathering)=Event(
        id=id,title=id,description="",category=EventCategory.GAMES,city="Київ",address="Поділ",
        startsAt=startsAt,endsAt=startsAt.replace("T19:","T21:"),timeZone="Europe/Kyiv",status=EventStatus.PUBLISHED,
        latitude=50.45,longitude=30.52,gathering=gathering
    )

    @Test fun aNewCodeAccountIsAskedForANameOnce()=runTest {
        val auth=Auth(); auth.session.value=null
        val profiles=Profiles().apply { mine=mine.copy(userId="code-user",name=ProfileRules.DEFAULT_NAME) }
        val app=testApp(Events(),backgroundScope,auth,profiles=profiles); runCurrent()
        app.verifySignInCode("web@poriad.app","123456"); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.session.askName)

        app.nameYourself("  Олег "); runCurrent()
        assertFalse(app.state.value.session.askName)
        assertEquals("Олег",profiles.mine.name)
        assertNotEquals(AppNotice.Told(AppMessage.CHANGES_SAVED),app.state.value.notice,"«Вітаємо» on the ticket, not a toast")
        app.close()
    }

    @Test fun aNamedAccountIsNotAsked()=runTest {
        val auth=Auth(); auth.session.value=null
        val profiles=Profiles().apply { mine=mine.copy(userId="code-user",name="Соня") }
        val app=testApp(Events(),backgroundScope,auth,profiles=profiles); runCurrent()
        app.verifySignInCode("web@poriad.app","123456"); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.session.askName)
        app.close()
    }

    @Test fun theProfileCountsStubsAndTheOrganizerPanel()=runTest {
        val events=Events()
        events.mine=listOf(
            event("went","2026-11-10T19:00:00Z",Gathering("org","Інший",10,6,true)),
            event("hosted","2026-11-20T19:00:00Z",Gathering("user","Я",10,4,false)),
            event("next","2090-03-02T19:00:00Z",Gathering("user","Я",10,1,false))
        )
        events.followers=11
        val app=testApp(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val presenter=ProfilePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(200); runCurrent()
        val state=presenter.state.value
        assertEquals(listOf("went"),state.pass.stubs.map { it.id },"your own meetups are the blue panel, not stubs")
        assertEquals(PassLevel.FIRST,state.pass.level)
        assertEquals(OrganizerPanel(held=1,came=4,followers=11),state.organizer)
        assertTrue(state.pass.stamps.single { it.stamp==PassStamp.GATHERED }.earned)
        app.close()
    }

    @Test fun theProfileScreenReadsOnlyItsPresenter()=runTest {
        val app=testApp(Events(),backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val presenter=ProfilePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        app.saveTaste(listOf(EventCategory.MUSIC),emptyList(),Crowd.ANY)
        runCurrent(); advanceTimeBy(200); runCurrent()
        val screen=presenter.state.value
        assertTrue(screen.signedIn)
        assertEquals(app.state.value.library.profile,screen.profile)
        assertEquals(app.state.value.needsAgeDeclaration,screen.needsAgeDeclaration)
        assertEquals(listOf(EventCategory.MUSIC),screen.interests)
        assertEquals(app.state.value.library.follows,screen.follows)
        assertFalse(screen.passwordRecovery)
        app.handleAuthCallback("poriad://auth/callback"); runCurrent(); advanceTimeBy(200); runCurrent()
        assertTrue(presenter.state.value.passwordRecovery)
        app.close()
    }

    @Test fun aGuestProfileStillShowsThePhonesAnswers()=runTest {
        val auth=Auth(); auth.session.value=null
        val app=testApp(Events(),backgroundScope,auth); runCurrent(); advanceTimeBy(1000); runCurrent()
        val presenter=ProfilePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        app.saveTaste(listOf(EventCategory.MUSIC),emptyList(),Crowd.ANY)
        runCurrent(); advanceTimeBy(200); runCurrent()
        val guest=presenter.state.value
        assertFalse(guest.signedIn)
        assertNull(guest.profile)
        assertEquals(listOf(EventCategory.MUSIC),guest.interests)
        app.close()
    }
}
