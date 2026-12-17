package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingPurposeTest {
    @Test fun thePurposeOutlivesTheAnswers()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val answers=Answers()
            val app=testApp(Events(),backgroundScope,taste=answers)
            runCurrent()
            app.choosePurpose(Purpose.HOST)
            assertEquals(Purpose.HOST,app.state.value.taste.purpose)
            assertTrue(app.state.value.needsOnboarding,"choosing is not finishing")

            app.onboardingStep(OnboardingStep.OFTEN,Frequency.WEEKLY.key)
            app.saveTaste(OnboardingFlow.interestsOf(listOf(MeetupTemplate.BOARD_GAMES)),emptyList(),Crowd.ANY)
            runCurrent()
            assertEquals(Purpose.HOST,answers.stored.purpose)
            assertEquals(listOf(EventCategory.GAMES),answers.stored.interests)
            assertFalse(app.state.value.needsOnboarding)

            assertEquals("host",tracked.single { it.first=="onboarding_purpose" }.second["purpose"])
            assertEquals(mapOf("step" to "often","purpose" to "host","detail" to "weekly"),tracked.single { it.first=="onboarding_step" }.second)
            assertEquals(mapOf("purpose" to "host","skipped" to "false"),tracked.single { it.first=="onboarding_done" }.second)

            app.restartOnboarding()
            assertEquals(Purpose.HOST,app.state.value.taste.purpose,"asking again starts from the old answer")
            app.skipOnboarding()
            assertEquals("true",tracked.last { it.first=="onboarding_done" }.second["skipped"])
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun aPickedCityStopsTheLocationQuestion()=runTest {
        val cities=Cities()
        val app=testApp(Events(),backgroundScope,cities=cities)
        runCurrent()
        assertFalse(app.cityChosen())
        app.chooseCity(CityResult("Львів",49.8397,24.0297),located=true)
        assertEquals("Львів",app.state.value.city.name)
        assertFalse(app.cityChosen(),"a located city is updated by the next location on the home screen")
        app.chooseCity(CityResult("Одеса",46.4825,30.7233),located=false)
        assertEquals("Одеса",app.state.value.city.name)
        assertTrue(app.cityChosen(),"the home screen no longer asks for location")
        app.locatedCity(CityResult("Київ",50.4501,30.5234))
        assertEquals("Одеса",app.state.value.city.name,"location does not override the chosen city")
        app.close()
    }

    @Test fun onboardingFollowsDoNotAskForNotificationsAgain()=runTest {
        val app=testApp(Events(),backgroundScope,auth=Auth().apply { session.value=null },guestArtists=GuestArtists(),zones=Zones())
        runCurrent()
        val podil=District(7,"Київ","Подільський район",rings=listOf(doubleArrayOf(30.0,50.0,31.0,50.0,31.0,51.0,30.0,51.0,30.0,50.0)))
        app.finishOnboarding(OnboardingAnswers(artists=listOf(PopularArtist("a1","ТІК",null,1,null)),artistsShown=8,districts=listOf(podil)))
        runCurrent()
        assertTrue(app.state.value.isFollowing(FollowKind.ARTIST,"a1"))
        assertEquals(listOf("d:7"),app.state.value.zones.map { it.key })
        assertEquals(0,app.state.value.library.followsMade,"the onboarding push step already asked; «Не зараз» is an answer")

        app.followArtist("a2","Другий","artist"); runCurrent()
        assertEquals(1,app.state.value.library.followsMade,"a later follow may ask")
        app.close()
    }

    @Test fun aFirstMeetupEndsInTheEditor()=runTest {
        val app=testApp(Events(),backgroundScope)
        runCurrent()
        app.choosePurpose(Purpose.FIRST_MEETUP)
        val start=CreateStart(MeetupTemplate.BOARD_GAMES,OnboardingFlow.FIRST_DEFAULT_SEATS,addressHidden=true)
        app.finishOnboarding(OnboardingFlow.interestsOf(listOf(MeetupTemplate.BOARD_GAMES)),emptyList(),Crowd.ANY,start)
        runCurrent()
        assertFalse(app.state.value.needsOnboarding)
        assertEquals(start,app.state.value.createStart)
        app.createStartTaken()
        assertNull(app.state.value.createStart)

        app.finishOnboarding(emptyList(),emptyList(),Crowd.ANY,null)
        runCurrent()
        assertNull(app.state.value.createStart,"a seeker lands on the home screen")
        app.close()
    }
}
