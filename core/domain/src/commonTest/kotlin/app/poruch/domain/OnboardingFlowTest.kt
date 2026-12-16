package app.poruch.domain

import app.poruch.domain.OnboardingStep.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnboardingFlowTest {
    @Test
    fun eachPurposeHasItsOwnRoad() {
        fun steps(purpose: Purpose?) = OnboardingFlow.steps(purpose, canFollow = true, askPush = true)
        assertEquals(listOf(WELCOME, PURPOSE, CITY, INTERESTS, TIMES, FOLLOW, PUSH), steps(null), "before the answer: the seeker's road")
        assertEquals(steps(null), steps(Purpose.FIND))
        assertEquals(listOf(WELCOME, PURPOSE, CITY, KIND, START_SMALL, PUSH), steps(Purpose.FIRST_MEETUP))
        assertEquals(listOf(WELCOME, PURPOSE, CITY, KIND, OFTEN, PUSH), steps(Purpose.HOST))
        assertEquals(listOf(WELCOME, PURPOSE, CITY, TOOLS, PUSH), steps(Purpose.ORGANIZE))
        // Напрямок переходу Android бере з порядку переліку: він мусить збігатися з дорогою.
        Purpose.entries.forEach { purpose -> steps(purpose).zipWithNext().forEach { (a, b) -> assertTrue(a.ordinal < b.ordinal, "$a before $b") } }

        assertEquals(listOf(WELCOME, PURPOSE, CITY, INTERESTS, TIMES), OnboardingFlow.steps(Purpose.FIND, canFollow = false, askPush = false))
        assertEquals("located", OnboardingAnswers(city = CityChoice.LOCATED).detail(CITY))
        assertTrue(HomeLocation.covered.all { HomeLocation.where(it.city) != null }, "every city with events has a phrase")
        assertNull(HomeLocation.where("Ірпінь"))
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

    @Test
    fun aFirstMeetupTakesOneTemplateTheHostSeveral() {
        val one = OnboardingFlow.toggle(listOf(MeetupTemplate.BOARD_GAMES), MeetupTemplate.WALK, Purpose.FIRST_MEETUP)
        assertEquals(listOf(MeetupTemplate.WALK), one)
        assertEquals(emptyList(), OnboardingFlow.toggle(one, MeetupTemplate.WALK, Purpose.FIRST_MEETUP))
        val two = OnboardingFlow.toggle(listOf(MeetupTemplate.BOARD_GAMES), MeetupTemplate.WALK, Purpose.HOST)
        assertEquals(listOf(MeetupTemplate.BOARD_GAMES, MeetupTemplate.WALK), two)
        assertEquals(listOf(MeetupTemplate.WALK), OnboardingFlow.toggle(two, MeetupTemplate.BOARD_GAMES, Purpose.HOST))
    }

    @Test
    fun answersDecideTheEditorAndTheInterests() {
        val first = OnboardingAnswers(Purpose.FIRST_MEETUP, interests = listOf(EventCategory.MUSIC), templates = listOf(MeetupTemplate.BOARD_GAMES), seats = 6, approve = true)
        assertEquals(CreateStart(MeetupTemplate.BOARD_GAMES, 6, addressHidden = true, approvalRequired = true), first.start)
        assertEquals(listOf(EventCategory.MUSIC, EventCategory.GAMES), first.allInterests)
        assertEquals("6", first.detail(START_SMALL))
        assertEquals("board_games", first.detail(KIND))

        val host = first.copy(purpose = Purpose.HOST)
        assertEquals(CreateStart(MeetupTemplate.BOARD_GAMES), host.start, "seats, address and approval are only for the first meetup")
        assertNull(first.copy(purpose = null).start, "a seeker lands on the home screen")
        assertEquals("weekly", host.detail(OFTEN))
    }

    @Test
    fun theEditorStartsFromTheTemplateAndTheAnswers() {
        val first = CreateStart(MeetupTemplate.BOARD_GAMES, 4, addressHidden = true, approvalRequired = true)
        assertEquals(DraftStart(MeetupTemplate.BOARD_GAMES, 4, addressHidden = true, approvalRequired = true), first.applyTo(10, false, false))
        assertEquals(DraftStart(MeetupTemplate.WALK, MeetupTemplate.WALK.seats, false, false), CreateStart(MeetupTemplate.WALK).applyTo(10, false, false))
        assertEquals(DraftStart(null, 10, true, false), CreateStart().applyTo(10, true, false), "answers never reveal what the draft hid")
    }

    @Test
    fun aRetakeStartsFromTheSavedTaste() {
        val taste = Taste(listOf(EventCategory.CINEMA, EventCategory.MUSIC), listOf(TimeSlot.WEEKEND_EVENING), Crowd.INTIMATE, purpose = Purpose.HOST)
        val answers = OnboardingAnswers.from(taste)
        assertEquals(listOf(EventCategory.MUSIC), answers.interests, "cinema has no tile while the flag is off")
        assertEquals(taste.times, answers.times)
        assertEquals(taste.crowd, answers.crowd)
        assertEquals(Purpose.HOST, answers.purpose)
        assertEquals(PURPOSE, OnboardingFlow.firstStep(taste))
        assertEquals(WELCOME, OnboardingFlow.firstStep(Taste()))

        fun district(name: String, radius: Int? = null) = District(1, "Київ", name, rings = emptyList(), radiusM = radius)
        assertEquals(
            listOf("Поділ", "Шевченківський"),
            OnboardingFlow.districts(listOf(district("Шевченківський"), district("Троєщина", 1500), district("Поділ"))).map { it.name }
        )
        assertEquals(listOf(12 to 7, 3 to 28, 1 to 7), listOf(Frequency.WEEKLY, Frequency.MONTHLY, Frequency.ONCE).map { it.previewDates to it.previewEveryDays })
    }
}
