package app.poruch.domain

import app.poruch.domain.OnboardingStep.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OnboardingFlowTest {
    @Test
    fun eachPurposeHasItsOwnRoad() {
        fun steps(purpose: Purpose?) = OnboardingFlow.steps(purpose, canFollow = true, askPush = true)
        assertEquals(listOf(WELCOME, PURPOSE, INTERESTS, TIMES, FOLLOW, PUSH), steps(null), "before the answer: the seeker's road")
        assertEquals(steps(null), steps(Purpose.FIND))
        assertEquals(listOf(WELCOME, PURPOSE, KIND, START_SMALL, PUSH), steps(Purpose.FIRST_MEETUP))
        assertEquals(listOf(WELCOME, PURPOSE, KIND, OFTEN, PUSH), steps(Purpose.HOST))
        assertEquals(listOf(WELCOME, PURPOSE, TOOLS, PUSH), steps(Purpose.ORGANIZE))

        assertEquals(listOf(WELCOME, PURPOSE, INTERESTS, TIMES), OnboardingFlow.steps(Purpose.FIND, canFollow = false, askPush = false))
        assertFalse(Purpose.FIND.endsInCreate)
        assertTrue(Purpose.entries.filter { it != Purpose.FIND }.all { it.endsInCreate })
    }

    @Test
    fun whatYouGatherIsWhatYouLike() {
        assertEquals(
            listOf(EventCategory.GAMES, EventCategory.SPORT),
            OnboardingFlow.interestsOf(listOf(MeetupTemplate.BOARD_GAMES, MeetupTemplate.SPORT, MeetupTemplate.BOARD_GAMES))
        )
        assertTrue(OnboardingFlow.FIRST_DEFAULT_SEATS in OnboardingFlow.FIRST_SEATS)
        assertTrue(Frequency.WEEKLY.offersSeries)
        assertFalse(Frequency.MONTHLY.offersSeries, "the cabinet series is weekly only")
    }
}
