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
