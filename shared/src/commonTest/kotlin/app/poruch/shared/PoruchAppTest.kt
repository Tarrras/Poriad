package app.poruch.shared

import app.poruch.domain.*
import app.poruch.events.EventActions
import app.poruch.account.AccountActions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import kotlin.test.*
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class PoruchAppTest {
    private fun app(events:Events,scope:CoroutineScope,auth:Auth=Auth(),cities:CityStore?=null,follows:Follows?=null,remind:SeenRequestStore?=null,guestSaves:GuestSavedStore?=null,goodDays:SeenRequestStore?=null,tickets:TicketStore?=null,guestArtists:GuestArtistStore?=null,zones:ZoneStore?=null)=
        testApp(events,scope,auth,safety=safety,profiles=profiles,taste=taste,reminders=reminders,cities=cities,follows=follows,remind=remind,guestSaves=guestSaves,goodDays=goodDays,tickets=tickets,guestArtists=guestArtists,zones=zones)

    private var profiles = Profiles()
    private var safety = Safety()
    private var taste = Answers()
    private var reminders = Reminders()

    private fun event(id:String,category:EventCategory,startsAt:String)=Event(
        id,id,"",category,"Київ","Поділ",startsAt,startsAt,"Europe/Kyiv",
        EventStatus.PUBLISHED,50.45,30.52,null,
        Gathering("organizer","Організатор",20,0,false)
    )
    private fun listed(id:String,startsAt:String,placeId:String?="p1")=event(id,EventCategory.MUSIC,startsAt).copy(
        title=id,gathering=null,listing=Listing("Karabas",placeId=placeId,placeName=placeId?.let { "Малевич" })
    )
    private val malevych=Place("p1","Малевич","Київ","вул. Велика Васильківська, 1",50.45,30.52,3)

    @Test fun theFirstFeedRequestLeavesDuringConstructionNotAfterTheFirstFrame()=runTest {
        val events=Events()
        app(events,backgroundScope)
        assertEquals(1,events.queries.size,"запит видачі пішов у конструкторі, до першого проходу диспетчера")
    }

    @Test fun othersAtTheVenueComeFromPlaceEvents()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        val opened=listed("b","2090-12-23T18:00:00Z")
        events.results=listOf(opened)
        events.detailsById=mapOf("b" to opened.copy(listing=opened.listing!!.copy(placeId=null,placeName=null)))
        events.atPlace=mapOf("p1" to listOf(listed("a","2090-12-22T18:00:00Z"),opened,listed("c","2090-12-30T18:00:00Z")))
        runCurrent(); advanceTimeBy(101); runCurrent()

        app.openEvent("b"); advanceTimeBy(1000); runCurrent()
        val detail=app.state.value.detail.event!!
        assertEquals("p1",detail.placeId,"заклад узято з картки")
        assertEquals("Малевич",detail.placeLabel)
        assertEquals(listOf("a","c"),app.state.value.othersAt(detail).map { it.id })
        app.close()
    }

    @Test fun seekingCompanyOnAListing()=runTest {
        val tracked=mutableListOf<String>()
        PoruchAnalytics.sink={ name,_ -> tracked+=name }
        try {
            val events=Events(); val app=app(events,backgroundScope)
            val concert=listed("b","2090-12-23T18:00:00Z")
            events.results=listOf(concert); events.detailsById=mapOf("b" to concert)
            events.companionCards=listOf(CompanionCard("other","2090-12-23T17:30:00Z","Europe/Kyiv","Біля входу",4,2,Membership.NONE,false))
            runCurrent(); advanceTimeBy(101); runCurrent()
            app.openEvent("b"); advanceTimeBy(1000); runCurrent()
            val now=kotlin.time.Clock.System.now()
            assertEquals(listOf("other"),app.state.value.detail.companions?.map { it.id })
            assertTrue(app.state.value.detail.canSeekCompany(now))

            app.createCompanion("b","2090-12-23T18:30:00Z",null,4); runCurrent()
            assertTrue(events.companionsCreated.isEmpty(),"after the start is refused before the network")
            assertTrue(app.state.value.notice is AppNotice.Failed)

            app.createCompanion("b","2090-12-23T17:30:00Z","  Біля входу  ",4); advanceTimeBy(1000); runCurrent()
            assertEquals(listOf<Any?>("b","2090-12-23T17:30:00Z","Біля входу",4),events.companionsCreated.single())
            assertEquals("c1",app.state.value.createdCompanion)
            assertFalse(app.state.value.detail.canSeekCompany(now),"one search per person")
            app.clearCreatedCompanion()
            assertNull(app.state.value.createdCompanion)

            app.joinEvent("other"); advanceTimeBy(1000); runCurrent()
            assertEquals(1,tracked.count { it=="companion_create" })
            assertEquals(1,tracked.count { it=="companion_join" })
            assertEquals(AppNotice.Told(AppMessage.REQUEST_SENT),app.state.value.notice,"companions are by request")
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun wantingCompanyOnAListing()=runTest {
        val tracked=mutableListOf<String>()
        PoruchAnalytics.sink={ name,_ -> tracked+=name }
        try {
            val events=Events(); val auth=Auth(); auth.session.value=null
            val app=app(events,backgroundScope,auth)
            val concert=listed("b","2090-12-23T18:00:00Z")
            events.results=listOf(concert); events.detailsById=mapOf("b" to concert)
            events.teaser=CompanyTeaser(2,emptyList(),false)
            runCurrent(); advanceTimeBy(101); runCurrent()
            app.openEvent("b"); advanceTimeBy(1000); runCurrent()
            assertEquals(2,app.state.value.detail.company?.count,"a guest sees the teaser")
            assertTrue(app.state.value.detail.companyPeople.isEmpty())

            app.wantCompany(); runCurrent()
            assertEquals("b",app.state.value.pendingCompany,"a guest signs in first")
            assertTrue(events.intents.isEmpty())

            auth.session.value=UserSession("user","token","refresh",9999999999); advanceTimeBy(1000); runCurrent()
            assertEquals(listOf("b" to true),events.intents,"the intent follows the sign-in")
            assertNull(app.state.value.pendingCompany)
            app.openEvent("b"); advanceTimeBy(1000); runCurrent()
            assertEquals(listOf("anna"),app.state.value.detail.companyPeople.map { it.userId },"with my intent I see people")

            app.sayCompanyYes("anna"); advanceTimeBy(1000); runCurrent()
            assertNull(app.state.value.matchedCompanion,"not mutual yet")
            events.mutual=true
            app.sayCompanyYes("anna"); advanceTimeBy(1000); runCurrent()
            assertEquals("c9",app.state.value.matchedCompanion,"a match opens the companion")
            app.clearMatchedCompanion()
            assertNull(app.state.value.matchedCompanion)

            app.dropCompany(); advanceTimeBy(1000); runCurrent()
            assertEquals("b" to false,events.intents.last())
            assertTrue(app.state.value.detail.companyPeople.isEmpty(),"no intent — no people")
            assertEquals(2,tracked.count { it=="company_intent" })
            assertEquals(2,tracked.count { it=="company_yes" })
            assertEquals(1,tracked.count { it=="company_match" })
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun invitingAFriend()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events(); val auth=Auth(); val app=app(events,backgroundScope,auth)
            val concert=listed("b","2090-12-23T18:00:00Z")
            events.results=listOf(concert); events.detailsById=mapOf("b" to concert)
            runCurrent(); advanceTimeBy(101); runCurrent()

            val link=app.inviteLink("b")
            assertEquals(EventLinks.url("b",events.invite("b")),link)
            assertEquals("b",events.invited.first())
            events.failInvite=true
            assertEquals(EventLinks.url("b"),app.inviteLink("b"),"refused token still shares the event")
            auth.session.value=null; runCurrent()
            events.invited.clear()
            assertEquals(EventLinks.url("b"),app.inviteLink("b"),"guest shares a plain link")
            assertTrue(events.invited.isEmpty(),"guest does not ask the server")
            assertEquals(listOf("invite","event","event"),tracked.filter { it.first=="share" }.map { it.second["kind"] })

            val id="a1000000-0000-4000-8000-000000000005"
            val friend=concert.copy(id=id)
            events.detailsById=mapOf(id to friend)
            events.invites=mapOf("AbCdEfGhIjKlMnOpQrSt_-" to (id to Inviter("Тарас",null)))
            app.eventLinkOpened("poriad-dev://event/$id?by=AbCdEfGhIjKlMnOpQrSt_-"); runCurrent()
            assertEquals(id to Inviter("Тарас",null),app.state.value.invite,"known before the details arrive")
            app.openEvent(id); advanceTimeBy(1000); runCurrent()
            val screen=DetailPresenter(app,id,backgroundScope,StandardTestDispatcher(testScheduler)); runCurrent()
            assertEquals(Inviter("Тарас",null),screen.state.value.inviter)
            app.dismissEvent(); runCurrent()
            assertEquals(id,app.state.value.invite?.first,"reopening the same event keeps the invite")
            app.eventLinkOpened("poriad-dev://event/$id?by=WrongToken_00000000000"); runCurrent()
            assertNull(app.state.value.invite,"unknown token shows nothing")
            app.eventLinkOpened("poriad-dev://event/$id?by=AbCdEfGhIjKlMnOpQrSt_-"); runCurrent()
            events.invites=emptyMap()
            auth.session.value=UserSession("taras","token","refresh",9999999999); runCurrent()
            assertNull(app.state.value.invite,"after sign-in the server is asked again: own link shows no inviter")
            app.eventLinkOpened("https://poriad.app/e/$id"); runCurrent()
            assertNull(app.state.value.invite,"a plain link drops the invite")
            assertEquals(listOf("invite","invite","invite","event"),tracked.filter { it.first=="link_open" }.map { it.second["kind"] })
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun othersAtFallsBackToTheIndexWhenPlaceEventsFail()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        events.results=listOf(listed("a","2090-12-22T18:00:00Z"),listed("b","2090-12-23T18:00:00Z"))
        events.detailsById=events.results.associateBy { it.id }
        events.failPlaceEvents=true
        runCurrent(); advanceTimeBy(101); runCurrent()
        app.openEvent("b"); advanceTimeBy(1000); runCurrent()
        assertNull(app.state.value.detail.placeEvents)
        assertEquals(listOf("a"),app.state.value.othersAt(app.state.value.detail.event!!).map { it.id })
        app.close()
    }

    @Test fun mapSearchFindsPlaces()=runTest {
        val events=Events(); events.places=listOf(malevych)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setSearchText("мал"); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("p1"),app.state.value.map.places.map { it.id })
        val (text,bounds)=events.placeQueries.last()
        assertEquals("мал",text)
        assertEquals(HomeLocation.Kyiv.south,bounds?.south)
        app.setSearchText(""); runCurrent()
        assertEquals(emptyList(),app.state.value.map.places)
        app.close()
    }

    @Test fun homeSearchFindsPlacesEverywhere()=runTest {
        val events=Events(); events.places=listOf(malevych)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setHomeSearchText("мал"); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("p1"),app.state.value.home.places.map { it.id })
        assertNotNull(events.placeQueries.last().second)
        app.setHomeSearchEverywhere(true); advanceTimeBy(1000); runCurrent()
        assertNull(events.placeQueries.last().second)
        app.cancelHomeSearch(); runCurrent()
        assertEquals(emptyList(),app.state.value.home.places)
        app.close()
    }

    @Test fun focusPlaceResolvesItsStack()=runTest {
        val events=Events(); events.places=listOf(malevych)
        events.results=listOf(listed("c","2090-12-24T18:00:00Z"),listed("a","2090-12-22T18:00:00Z"),
            listed("far","2090-12-22T18:00:00Z",placeId="p2").copy(latitude=50.46))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setSearchText("мал"); advanceTimeBy(1000); runCurrent()

        app.focusPlace(malevych); runCurrent()
        assertEquals("",app.state.value.map.searchText)
        assertNull(app.state.value.map.placeFocus?.eventIds,"видача ще їде")
        advanceTimeBy(1000); runCurrent()
        val focus=app.state.value.map.placeFocus!!
        assertEquals(listOf("a","c"),focus.eventIds)
        assertNull(events.queries.last().text)

        app.placeFocusShown()
        assertNull(app.state.value.map.placeFocus)
        app.close()
    }

    @Test fun othersAtTheVenueComeFromTheMapIndex()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        events.results=listOf("a" to "2090-12-22T18:00:00Z","b" to "2090-12-23T18:00:00Z","c" to "2090-12-24T18:00:00Z")
            .map { (id,at) -> event(id,EventCategory.ART,at).copy(title=id) }+
            event("far",EventCategory.ART,"2090-12-22T18:00:00Z").copy(latitude=50.46)
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(101); runCurrent()
        val opened=app.state.value.cards.getValue("b")
        assertEquals(listOf("a","c"),app.state.value.othersAt(opened).map { it.id })
        app.setSearchText("c"); advanceTimeBy(101); runCurrent()
        assertEquals(listOf("a","c"),app.state.value.othersAt(opened).map { it.id })
        app.close()
    }

    @Test fun replacementQueryCancelsPreviousDiscovery()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        runCurrent(); app.searchArea(1.0,2.0,3.0,4.0); runCurrent()
        assertEquals(3,events.queries.size)
        assertEquals(HomeLocation.Kyiv.south,events.queries[1].south)
        assertEquals(1.0,events.queries.last().south)
        advanceTimeBy(101);runCurrent()
        assertFalse(app.state.value.map.loading);app.close()
    }
    @Test fun pullToRefreshWaitsForTheAnswersBeforeReturning()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        runCurrent(); advanceTimeBy(101); runCurrent()
        val before=events.queries.size
        var returned=false
        backgroundScope.launch { app.reloadAll(); returned=true }
        runCurrent()
        assertEquals(before+1,events.queries.size)
        assertTrue(app.state.value.map.loading); assertFalse(returned)
        advanceTimeBy(101); runCurrent()
        assertFalse(app.state.value.map.loading); assertTrue(returned); app.close()
    }
    @Test fun tappingAVenueStackAsksForItsOwnCardsNotTheStartOfTheList()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        val all=(1..40).map { event("e${it.toString().padStart(2,'0')}",EventCategory.MUSIC,"2090-01-01T10:00:00Z") }
        events.results=all; events.inlineCards=2
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(101); runCurrent()
        events.cardRequests.clear()

        val stack=all.takeLast(10).map { it.id }
        app.loadCards(stack); runCurrent()

        assertEquals(listOf(stack),events.cardRequests)
        assertTrue(stack.all { it in app.state.value.cards })
        app.close()
    }

    @Test fun aStackAlreadyInHandCostsNoRequest()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        val all=(1..10).map { event("e${it.toString().padStart(2,'0')}",EventCategory.MUSIC,"2090-01-01T10:00:00Z") }
        events.results=all; events.inlineCards=10
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(101); runCurrent()
        events.cardRequests.clear()

        app.loadCards(all.map { it.id }); runCurrent()

        assertEquals(emptyList(),events.cardRequests)
        app.close()
    }

    @Test fun pickingACategoryNarrowsTheScreenNotTheQuery()=runTest {
        val events=Events()
        events.results=listOf(event("m",EventCategory.MUSIC,"2090-01-05T19:00:00Z"),event("a",EventCategory.ART,"2090-01-06T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val searches=events.queries.size

        app.setCategory(EventCategory.MUSIC); runCurrent(); advanceTimeBy(101); runCurrent()

        assertEquals(searches,events.queries.size,"категорія не має коштувати запиту")
        assertEquals(EventCategory.MUSIC,app.state.value.map.category)
        assertEquals(listOf("m","a"),app.state.value.map.index.map { it.id })
        app.close()
    }

    @Test fun aRunIsOneCardButEveryDateStaysReachable()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        events.results=listOf("s1" to "2090-12-22T18:00:00Z", "s2" to "2090-12-23T18:00:00Z",
                              "s3" to "2090-12-30T18:00:00Z").map { (id,at) ->
            event(id,EventCategory.ART,at).copy(title="Лускунчик", gathering=null) }
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(101); runCurrent()

        assertEquals(1,app.state.value.map.index.size,"прокат — одна картка")
        assertEquals("s1",app.state.value.map.index[0].id,"показуємо найближчу дату")
        assertEquals(3,app.state.value.map.index[0].sessionCount)

        assertEquals(listOf("s1","s2","s3"),app.state.value.sessionsOf("s1").map { it.id })
        assertEquals(listOf("s1","s2","s3"),app.state.value.sessionsOf("s3").map { it.id })
        assertEquals(emptyList(),app.state.value.sessionsOf("невідомий"))

        assertEquals("s1",app.cardIdOf("s3"))
        assertEquals("невідомий",app.cardIdOf("невідомий"))
        app.close()
    }

    @Test fun aRunCardCarriesItsSessionsWhereverItIsRead()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        events.results=listOf("s1" to "2090-12-22T18:00:00Z","s2" to "2090-12-23T18:00:00Z").map { (id,at) ->
            event(id,EventCategory.ART,at).copy(title="Лускунчик",gathering=null) }
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(101); runCurrent()

        assertEquals(listOf("s1","s2"),app.state.value.cards.getValue("s1").sessions.map { it.id })
        assertTrue(app.state.value.map.events.single().isSeries)
        assertTrue(app.state.value.cards.getValue("s2").sessions.isEmpty(),"поглинутий сеанс сам прокатом не є")
        app.close()
    }

    @Test fun switchingTheDateShowsTheCardAtOnce()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        events.results=listOf("s1" to "2090-12-22T18:00:00Z","s2" to "2090-12-23T18:00:00Z","s3" to "2090-12-30T18:00:00Z").map { (id,at) ->
            event(id,EventCategory.ART,at).copy(title="Лускунчик",gathering=null) }
        events.inlineCards=1
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(101); runCurrent()
        events.cardRequests.clear()

        app.openEvent("s1"); runCurrent()
        assertEquals(listOf(listOf("s2","s3")),events.cardRequests,"решта дат — одним запитом на відкриття")

        app.openEvent("s2")
        assertEquals("s2",app.state.value.detail.event?.id,"картка обраної дати одразу, без порожнього екрана")
        runCurrent()
        assertEquals(1,events.cardRequests.size,"вдруге за тими самими картками не питаємо")
        app.close()
    }

    @Test fun aDateWhoseCardFailsToArriveKeepsTheCurrentOneOnScreen()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        events.results=listOf("s1" to "2090-12-22T18:00:00Z","s2" to "2090-12-23T18:00:00Z").map { (id,at) ->
            event(id,EventCategory.ART,at).copy(title="Лускунчик",gathering=null) }
        events.inlineCards=1
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(101); runCurrent()
        app.selectEvent("s1")
        events.failDetails=true

        app.openEvent("s2")
        assertEquals("s1",app.state.value.detail.event?.id,"до відповіді на екрані лишається поточна дата")
        runCurrent()
        assertEquals("s1",app.state.value.detail.event?.id,"і після відмови сервера теж")
        assertNotNull(app.state.value.notice)

        app.selectEvent("s1"); app.openEvent("невідомий")
        assertNull(app.state.value.detail.event)
        app.close()
    }

    @Test fun retryCreationReusesIdAfterUncertainNetworkFailure()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events(); val app=app(events,backgroundScope)
            val draft=EventDraft("Прогулянка","Зустріч у центрі міста",EventCategory.OUTDOORS,"Київ","Поділ",50.45,30.5,"2090-01-01T10:00:00Z","2090-01-01T12:00:00Z","Europe/Kyiv",10)
            events.failCreate=true;app.createEvent(draft);runCurrent()
            assertNull(app.state.value.completedEventId)
            events.failCreate=false;app.createEvent(draft);runCurrent()
            assertEquals(2,events.createIds.size)
            assertEquals(events.createIds.first(),events.createIds.last())
            assertEquals(events.createIds.last(),app.state.value.completedEventId)
            assertEquals(
                listOf("create_failed" to mapOf("reason" to "Network"),"event_create" to mapOf("category" to "outdoors","approval" to "false","template" to "none","seats" to "10","media" to "0","paid" to "false","age" to "false","chat" to "false","link_only" to "false","address_hidden" to "false")),
                tracked.filter { it.first.startsWith("create_") || it.first=="event_create" }
            )
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }
    @Test fun invalidCreationNeverReachesRepository()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        app.createEvent(EventDraft("","",EventCategory.SOCIAL,"Київ","Поділ",50.0,30.0,"2090-01-01T10:00:00Z","2090-01-01T12:00:00Z","Europe/Kyiv",0));runCurrent()
        assertTrue(events.createIds.isEmpty())
        val notice=app.state.value.notice
        assertIs<AppNotice.Failed>(notice)
        val error=notice.error
        assertIs<AppError.InvalidDraft>(error)
        assertTrue(DraftField.TITLE in error.fields && DraftField.CAPACITY in error.fields)
        app.close()
    }
    @Test fun changePasswordVerifiesCurrentFirst()=runTest {
        val auth=Auth().apply { currentPassword="right-one" }
        val app=app(Events(),backgroundScope,auth)
        runCurrent();app.changePassword("wrong-one","password1");runCurrent()
        assertFalse(auth.updated)
        assertEquals(AppNotice.Failed(AppError.InvalidCredentials),app.state.value.notice)
        app.changePassword("right-one","password1");runCurrent()
        assertTrue(auth.updated)
        assertEquals("right-one",auth.updatedWithCurrent,"сервер теж звіряє поточний пароль")
        assertEquals(AppNotice.Told(AppMessage.PASSWORD_CHANGED),app.state.value.notice)
        app.close()
    }
    @Test fun recoveryFlagSurvivesIdentityChange()=runTest {
        val app=app(Events(),backgroundScope)
        runCurrent();app.handleAuthCallback("poriad://auth/callback");runCurrent()
        assertTrue(app.state.value.session.passwordRecovery)
        app.close()
    }
    @Test fun remindersToggleIsStoredOnTheDevice()=runTest {
        val app=app(Events(),backgroundScope)
        app.setRemindersEnabled(true)
        assertTrue(app.state.value.remindersEnabled); assertTrue(reminders.on)
        app.setRemindersEnabled(false)
        assertFalse(app.state.value.remindersEnabled); assertFalse(reminders.on)
        app.close()
    }
    @Test fun theDigestIsOfferedWithTheRealNextOneAndLaterIsNotNever()=runTest {
        reminders=Reminders()
        val events=Events()
        // Кожного вечора два тижні: у найближчому вікні подій досить, хоч коли тест запустять.
        val today=Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        events.results=(1..14).map { day ->
            event("d$day",EventCategory.MUSIC,today.plus(day,DateTimeUnit.DAY).atTime(19,0).toInstant(TimeZone.currentSystemDefault()).toString())
        }
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val offered=app.digestAsk()
        assertNotNull(offered); assertTrue(offered.count>=DigestRules.MIN_EVENTS)
        app.digestPromptLater()
        assertNull(app.digestAsk(),"щойно сказали «не зараз»")
        assertEquals(1,reminders.asks.count)
        reminders.asks=reminders.asks.copy(lastAtEpochMillis=(Clock.System.now()-15.days).toEpochMilliseconds())
        assertNotNull(app.digestAsk(),"за два тижні питаємо знову")
        app.digestPromptAnswered(false)
        reminders.asks=reminders.asks.copy(lastAtEpochMillis=0)
        assertNull(app.digestAsk(),"відмова системі — остання")
        app.close()
    }
    @Test fun digestPromptConsentEnablesDigestAndReminders()=runTest {
        reminders=Reminders(digest=false)
        val app=app(Events(),backgroundScope)
        assertFalse(app.state.value.digestEnabled)
        app.digestPromptAnswered(false)
        assertFalse(app.state.value.digestEnabled); assertFalse(app.state.value.remindersEnabled)
        app.digestPromptAnswered(true)
        assertTrue(app.state.value.digestEnabled); assertTrue(reminders.digest)
        assertTrue(app.state.value.remindersEnabled); assertTrue(reminders.on)
        app.close()
    }
    @Test fun theBellsAreChosenNotGuessed()=runTest {
        fun bells(vararg stops:Int)=stops.map(::DigestBell)
        reminders=Reminders()
        val events=Events()
        val app=app(events,backgroundScope)
        assertEquals(bells(8),app.state.value.digestBells,"доки не рухала — здогад із вільного часу")
        val first=BellPresenter(app,DigestPeriod.WEEKDAYS,allowed=false,scope=backgroundScope)
        assertFalse(first.state.value.on,"дозволу ще нема — здогад не «діє»")
        assertEquals(bells(0),first.state.value.bells,"дзвоник стоїть на тій «Підбірці», з якої відкрили")
        first.move(3); first.answered(false)
        assertEquals(bells(8),app.state.value.digestBells,"відмова системи нічого не міняє")
        first.answered(true)
        assertEquals(bells(3),app.state.value.digestBells); assertEquals(bells(3),reminders.bells)

        val sheet=BellPresenter(app,null,allowed=true,scope=backgroundScope)
        assertTrue(sheet.state.value.on); assertFalse(sheet.state.value.changed)
        sheet.add(); assertEquals(bells(3,8) to 1,sheet.state.value.let { it.bells to it.active })
        sheet.move(3); assertEquals(bells(3,8),sheet.state.value.bells,"зайнята зупинка")
        sheet.move(1); assertTrue(sheet.state.value.changed)
        assertEquals(bells(3),app.state.value.digestBells,"до «Надсилати» нічого не збережено")
        sheet.save(); assertEquals(bells(1,3),app.state.value.digestBells)
        sheet.remove(); assertEquals(bells(3) to 0,sheet.state.value.let { it.bells to it.active })
        sheet.off()
        assertTrue(app.state.value.digestBells.isEmpty()); assertFalse(reminders.digest)
        app.setDigestEnabled(true)
        assertEquals(bells(1,3),app.state.value.digestBells,"перемикач повертає дзвоники на місце")
        app.close()
    }
    @Test fun signingOutForgetsTheRecoveryStep()=runTest {
        val app=app(Events(),backgroundScope)
        runCurrent();app.handleAuthCallback("poriad://auth/callback");runCurrent()
        app.signOut();runCurrent()
        assertFalse(app.state.value.session.passwordRecovery)
        assertEquals(null,app.state.value.session.userId)
        app.close()
    }

    @Test fun textSearchDebouncesAndKeepsLatestQuery()=runTest {
        val events=Events();val app=app(events,backgroundScope)
        runCurrent();advanceTimeBy(101);runCurrent()
        val before=events.queries.size
        app.setSearchText("Муз");runCurrent();advanceTimeBy(100)
        app.setSearchText("Музика");runCurrent();advanceTimeBy(250);runCurrent()
        assertEquals(before,events.queries.size)
        advanceTimeBy(101);runCurrent()
        assertEquals("Музика",events.queries.last().text)
        assertEquals(before+1,events.queries.size);app.close()
    }
    @Test fun mapFiltersLeaveHomeWhole()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"),event("yoga",EventCategory.SPORT,"2090-01-06T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        assertEquals(1,events.queries.size)
        assertEquals(2,app.state.value.home.index.size)

        app.setSearchText("jazz"); advanceTimeBy(1000); runCurrent()
        app.setOnlyAvailable(true); advanceTimeBy(1000); runCurrent()
        app.setDateFilter(DateFilter.TODAY); advanceTimeBy(1000); runCurrent()

        assertEquals(listOf("jazz"),app.state.value.map.index.map { it.id })
        assertEquals(setOf("jazz","yoga"),app.state.value.home.index.map { it.id }.toSet())
        assertTrue(events.queries.drop(1).all { it.text=="jazz" },"мапа без головної: ${events.queries}")
        assertTrue(app.state.value.home.index.all { it.id in app.state.value.cards },"картки головної пережили видачу мапи")
        app.close()
    }

    @Test fun showingPeopleOnTheMapAsksOnceAndResetsLeftoverFilters()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"),event("yoga",EventCategory.SPORT,"2090-01-06T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setSearchText("jazz"); advanceTimeBy(1000); runCurrent()
        app.setCategory(EventCategory.MUSIC); app.setDateFilter(DateFilter.TODAY); advanceTimeBy(1000); runCurrent()
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(1000); runCurrent()
        app.selectEvent("jazz"); runCurrent()
        assertEquals("jazz",app.state.value.detail.event?.id)
        val before=events.queries.size

        app.showPeopleOnMap(); advanceTimeBy(1000); runCurrent()

        assertNull(app.state.value.detail.event,"обрана подія не тягне камеру до себе")
        val map=app.state.value.map
        assertTrue(map.onlyAvailable); assertNull(map.category); assertEquals(DateFilter.ANY,map.dateFilter); assertEquals("",map.searchText)
        assertFalse(app.state.value.city.custom,"власна область скинута до міста")
        assertEquals(before+1,events.queries.size,"один запит, а не по одному на фільтр")
        val asked=events.queries.last()
        assertTrue(asked.available); assertNull(asked.text); assertNull(asked.from); assertNull(asked.to)
        assertEquals(HomeLocation.Kyiv.south,asked.south)
        assertEquals(setOf("jazz","yoga"),app.state.value.home.index.map { it.id }.toSet(),"головна лишилась цілою")
        app.close()
    }

    @Test fun showingEverythingClearsThePeopleFilter()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.showPeopleOnMap(); advanceTimeBy(1000); runCurrent()
        assertTrue(events.queries.last().available)

        app.showEverythingOnMap(); advanceTimeBy(1000); runCurrent()

        assertFalse(app.state.value.map.onlyAvailable)
        assertFalse(events.queries.last().available)
        app.close()
    }

    @Test fun showingEverythingOnAnUntouchedMapSkipsTheNetworkButCountsTheArrival()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val before=events.queries.size

        app.showEverythingOnMap(); advanceTimeBy(1000); runCurrent()
        assertEquals(before,events.queries.size,"мапа вже була без фільтрів")
        assertEquals(1,app.state.value.map.arrivals)

        app.showEverythingOnMap(); runCurrent()
        assertEquals(2,app.state.value.map.arrivals)
        app.close()
    }

    @Test fun openRoomsCountsOnlyCommunityEntriesWithFreeSeats() {
        fun entry(id:String,origin:EventOrigin,capacity:Int?,going:Int)=EventIndexEntry(
            id=id,latitude=0.0,longitude=0.0,category=EventCategory.SOCIAL,startsAt="2090-01-01T10:00:00Z",timeZone="Europe/Kyiv",
            title=id,origin=origin,capacity=capacity,attendeeCount=going
        )
        val feed=HomeFeed(index=listOf(
            entry("open",EventOrigin.COMMUNITY,4,1),entry("last",EventOrigin.COMMUNITY,4,3),
            entry("full",EventOrigin.COMMUNITY,2,2),entry("listing",EventOrigin.IMPORT,null,0)
        ))
        assertEquals(2,feed.openRooms)
        assertEquals(0,HomeFeed().openRooms)
    }

    @Test fun tomorrowFilterAsksForTheNextLocalDayOnly()=runTest {
        val events=Events(); val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()

        app.setDateFilter(DateFilter.TOMORROW); advanceTimeBy(1000); runCurrent()

        val zone=TimeZone.currentSystemDefault()
        val today=Clock.System.now().toLocalDateTime(zone).date
        val asked=events.queries.last()
        assertEquals(today.plus(1,DateTimeUnit.DAY).atStartOfDayIn(zone).toString(),asked.from)
        assertEquals(today.plus(2,DateTimeUnit.DAY).atStartOfDayIn(zone).toString(),asked.to)
        assertEquals(DateFilter.TOMORROW,app.state.value.map.dateFilter)
        app.close()
    }

    @Test fun homeSearchIsItsOwnQuery()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"),event("yoga",EventCategory.SPORT,"2090-01-06T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()

        app.setHomeSearchText("yoga"); advanceTimeBy(1000); runCurrent()

        val home=app.state.value.home
        assertEquals(listOf("yoga"),home.results.map { it.id })
        assertEquals(1,home.resultsTotal)
        assertFalse(home.searchLoading)
        assertEquals("yoga",events.queries.last().text)
        assertEquals("",app.state.value.map.searchText)
        assertEquals(2,app.state.value.map.index.size)

        app.setHomeSearchText(""); runCurrent()
        assertEquals(emptyList(),app.state.value.home.results)
        app.close()
    }

    @Test fun homeSearchFiltersAndScope()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        app.setHomeSearchEverywhere(true); runCurrent()
        val idle=events.queries.size
        assertEquals(idle,events.queries.size,"без тексту фільтр лише запам'ятовується")

        app.setHomeSearchText("jazz"); advanceTimeBy(1000); runCurrent()
        val world=events.queries.last()
        assertEquals(-90.0,world.south); assertEquals(180.0,world.east); assertEquals(null,world.category)

        app.setHomeSearchCategory(EventCategory.MUSIC); runCurrent()
        assertEquals(EventCategory.MUSIC,events.queries.last().category)
        app.setHomeSearchDate(DateFilter.TODAY); runCurrent()
        assertTrue(events.queries.last().from!=null && events.queries.last().to!=null)

        app.setHomeSearchEverywhere(false); runCurrent()
        assertTrue(events.queries.last().south > -90.0,"назад до міста")
        assertEquals(1,app.state.value.home.index.size,"стрічка без фільтрів пошуку")

        app.setHomeSearchEverywhere(true); runCurrent()
        app.cancelHomeSearch(); runCurrent()
        val home=app.state.value.home
        assertEquals("",home.searchText); assertFalse(home.searchEverywhere)
        assertNull(home.searchCategory); assertEquals(DateFilter.ANY,home.searchDate)
        assertEquals(emptyList(),home.results)
        app.close()
    }

    @Test fun searchHereMovesOnlyTheMap()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"),event("yoga",EventCategory.SPORT,"2090-01-06T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        app.setHomeSearchText("yoga"); advanceTimeBy(1000); runCurrent()
        val before=events.queries.size

        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(1000); runCurrent()

        val fresh=events.queries.drop(before)
        assertEquals(1,fresh.size,"лише мапа: $fresh")
        assertEquals(1.0,fresh.single().south)
        assertTrue(app.state.value.city.custom)
        assertEquals(2,app.state.value.home.index.size)
        assertEquals(listOf("yoga"),app.state.value.home.results.map { it.id })
        app.close()
    }

    @Test fun newCityReloadsHomeWithoutMapFilters()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"),event("yoga",EventCategory.SPORT,"2090-01-06T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        app.setSearchText("jazz"); advanceTimeBy(1000); runCurrent()
        app.setHomeSearchText("yoga"); advanceTimeBy(1000); runCurrent()
        app.searchArea(1.0,2.0,3.0,4.0); advanceTimeBy(1000); runCurrent()
        val before=events.queries.size

        val kharkiv=HomeLocation.covered.first { it.city=="Харків" }
        app.selectCity(CityResult(kharkiv.city,kharkiv.latitude,kharkiv.longitude)); advanceTimeBy(1000); runCurrent()

        val fresh=events.queries.drop(before)
        assertEquals(setOf("jazz",null,"yoga"),fresh.map { it.text }.toSet())
        assertTrue(fresh.all { it.south==kharkiv.south && it.north==kharkiv.north })
        assertFalse(app.state.value.city.custom)
        assertEquals(2,app.state.value.home.index.size)
        app.close()
    }

    @Test fun filterDuringSharedLoadStillFillsHome()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent()
        app.setOnlyAvailable(true); advanceTimeBy(1000); runCurrent()
        assertEquals(1,app.state.value.home.index.size)
        assertFalse(app.state.value.home.loading)
        assertTrue(events.queries.any { !it.available })
        app.close()
    }

    @Test fun mapAndHomeDoNotAskForTheSameCardsTwice()=runTest {
        val events=Events(); events.results=(1..40).map { event("e${it.toString().padStart(2,'0')}",EventCategory.MUSIC,"2090-01-01T10:00:00Z") }; events.inlineCards=0
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val asked=events.cardRequests.flatten()
        assertEquals(asked.distinct(),asked)
        assertEquals(DiscoveryRules.FIRST_CARDS,app.state.value.home.events.size)
        app.close()
    }

    @Test fun openRoomsFarDownTheFeedAreStillLoadedForTheHome()=runTest {
        val events=Events()
        val full=event("full",EventCategory.SOCIAL,"2090-03-02T19:00:00Z").copy(gathering=Gathering("organizer","Організатор",2,2,false))
        events.results=(1..30).map { listed("l${it.toString().padStart(2,'0')}","2090-01-01T10:00:00Z") } +
            event("room",EventCategory.SOCIAL,"2090-03-01T19:00:00Z") + full
        events.inlineCards=0
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val home=app.state.value.home.events.map { it.id }
        assertTrue("room" in home,"an open room past the first cards is loaded")
        assertFalse("full" in home,"a full room is not worth a card of its own")
        assertEquals(events.cardRequests.flatten().distinct(),events.cardRequests.flatten(),"each card is asked for once")
        app.close()
    }

    @Test fun homeFeedArrivesTogetherWithItsFirstCards()=runTest {
        val events=Events(); events.inlineCards=0; events.cardsDelay=300
        events.results=(1..30).map { listed("l${it.toString().padStart(2,'0')}","2090-01-01T10:00:00Z") }+event("room",EventCategory.SOCIAL,"2090-03-01T19:00:00Z")
        val app=app(events,backgroundScope)
        val seen=mutableListOf<HomeFeed>()
        backgroundScope.launch { app.state.collect { seen+=it.home } }
        runCurrent(); advanceTimeBy(1000); runCurrent()
        val shown=seen.filter { it.loaded }
        assertTrue(shown.isNotEmpty())
        assertTrue(shown.all { home -> "room" in home.events.map { it.id } },"no frame shows the feed without its rail")
        app.close()
    }

    @Test fun slowCardsDoNotHoldTheHomeBack()=runTest {
        val events=Events(); events.inlineCards=0; events.cardsDelay=10_000
        events.results=listOf(event("room",EventCategory.SOCIAL,"2090-03-01T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent()
        advanceTimeBy(100+DiscoveryRules.HOME_CARDS_WAIT_MS+50); runCurrent()
        assertTrue(app.state.value.home.loaded); assertTrue(app.state.value.home.events.isEmpty())
        advanceTimeBy(10_000); runCurrent()
        assertEquals(listOf("room"),app.state.value.home.events.map { it.id })
        app.close()
    }

    @Test fun hangingFeedDoesNotHideTheHomeForever()=runTest {
        val events=Events(); events.discoverDelay=60_000
        val app=app(events,backgroundScope); runCurrent()
        advanceTimeBy(DiscoveryRules.HOME_FIRST_LOAD_PATIENCE_MS-1); runCurrent()
        assertFalse(app.state.value.home.loaded)
        advanceTimeBy(2); runCurrent()
        assertTrue(app.state.value.home.loaded); assertTrue(app.state.value.home.loading)
        app.close()
    }

    @Test fun reloadingMineKeepsTheIndexWhenTasteIsTheSame()=runTest {
        val events=Events(); events.results=listOf(event("a",EventCategory.MUSIC,"2090-01-05T19:00:00Z"),event("b",EventCategory.ART,"2090-01-06T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val version=app.state.value.map.indexVersion
        app.loadMyEvents(); advanceTimeBy(1000); runCurrent()
        assertEquals(version,app.state.value.map.indexVersion)
        app.close()
    }

    @Test fun resumeRightAfterLaunchDoesNotRepeatTheSearch()=runTest {
        val events=Events(); events.results=listOf(event("jazz",EventCategory.MUSIC,"2090-01-05T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent()
        app.resume(); advanceTimeBy(1000); runCurrent()
        app.resume(); advanceTimeBy(1000); runCurrent()
        assertEquals(1,events.queries.size)
        assertEquals(1,app.state.value.map.index.size)

        backgroundScope.launch { app.reloadAll() }; advanceTimeBy(1000); runCurrent()
        assertEquals(2,events.queries.size,"потяг униз перечитує завжди")
        app.close()
    }

    @Test fun launchStartsFromTheRememberedCity()=runTest {
        val odesa=HomeLocation.covered.first { it.city=="Одеса" }
        val cities=Cities(CityResult(odesa.city,odesa.latitude,odesa.longitude))
        val events=Events(); val app=app(events,backgroundScope,cities=cities); runCurrent()
        assertEquals("Одеса",app.state.value.city.name)
        assertEquals(odesa.south,events.queries.single().south)
        app.close()
    }

    @Test fun selectedCityIsRememberedAndTheSameCityCostsNothing()=runTest {
        val cities=Cities(); val events=Events(); val app=app(events,backgroundScope,cities=cities)
        runCurrent(); advanceTimeBy(1000); runCurrent()
        val kharkiv=CityResult("Харків",49.9935,36.2304)
        app.selectCity(kharkiv); advanceTimeBy(1000); runCurrent()
        assertEquals(kharkiv,cities.stored)
        val before=events.queries.size

        app.selectCity(CityResult("Харків",49.99,36.23)); advanceTimeBy(1000); runCurrent()
        assertEquals(before,events.queries.size)
        assertEquals(kharkiv,cities.stored)
        app.close()
    }

    @Test fun newCityIsLoadingAtOnce()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        runCurrent(); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.home.loading)
        app.selectCity(CityResult("Львів",49.8397,24.0297))
        assertEquals("Львів",app.state.value.city.name)
        assertTrue(app.state.value.home.loading)
        advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.home.loading)
        app.close()
    }

    @Test fun placeInAnotherCityDoesNotReplaceChosenCity()=runTest {
        val cities=Cities(); val events=Events(); val app=app(events,backgroundScope,cities=cities)
        runCurrent(); advanceTimeBy(1000); runCurrent()
        val lviv=CityResult("Львів",49.8397,24.0297)
        app.selectCity(lviv); advanceTimeBy(1000); runCurrent()

        app.focusPlace(malevych.copy(city="Київ",latitude=50.45,longitude=30.52)); advanceTimeBy(1000); runCurrent()
        assertEquals("Київ",app.state.value.city.name)
        assertEquals("Львів",cities.stored?.name,"перегляд закладу не міняє обране місто")
        assertTrue(cities.manual)
        app.close()
    }

    @Test fun manualCityWinsOverStartupLocation()=runTest {
        val cities=Cities(); val events=Events(); val app=app(events,backgroundScope,cities=cities)
        runCurrent(); advanceTimeBy(1000); runCurrent()
        val lviv=CityResult("Львів",49.8397,24.0297); val odesa=CityResult("Одеса",46.4825,30.7233)
        app.selectCity(lviv); advanceTimeBy(1000); runCurrent()
        app.locatedCity(odesa); advanceTimeBy(1000); runCurrent()
        assertEquals("Львів",app.state.value.city.name)
        assertTrue(cities.manual)

        app.followLocation(odesa); advanceTimeBy(1000); runCurrent()
        assertEquals("Одеса",app.state.value.city.name)
        assertFalse(cities.manual)
        app.locatedCity(CityResult("Київ",50.4501,30.5234)); advanceTimeBy(1000); runCurrent()
        assertEquals("Київ",app.state.value.city.name,"без ручного вибору місто йде за геолокацією")
        app.close()
    }

    @Test fun availabilityIsPartOfServerQuery()=runTest {
        val events=Events();val app=app(events,backgroundScope)
        runCurrent();app.setOnlyAvailable(true);runCurrent()
        assertTrue(events.queries.last().available)
        assertTrue(app.state.value.map.onlyAvailable);app.close()
    }

    @Test fun answeringTheOpeningQuestionsEndsThemAndReordersWhatWasFound()=runTest {
        val events=Events(); events.results=listOf(event("social-later",EventCategory.SOCIAL,"2090-01-06T19:00:00Z"),event("music-sooner",EventCategory.MUSIC,"2090-01-05T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        assertTrue(app.state.value.needsOnboarding)
        assertEquals("music-sooner",app.state.value.map.index.first().id)
        app.saveTaste(listOf(EventCategory.SOCIAL),emptyList(),Crowd.ANY); runCurrent()
        assertFalse(app.state.value.needsOnboarding)
        assertEquals(listOf(EventCategory.SOCIAL),taste.stored.interests)
        assertTrue(taste.stored.answered)
        assertEquals("social-later",app.state.value.map.index.first().id)
        assertEquals(listOf("social-later"),app.state.value.map.suggested.map { it.id })
        app.close()
    }

    @Test fun unknownAnswersAreDropped()=runTest {
        val app=app(Events(),backgroundScope); runCurrent()
        app.saveTaste(listOf(EventCategory.MUSIC,EventCategory.UNKNOWN),emptyList(),Crowd.ANY); runCurrent()
        assertEquals(listOf(EventCategory.MUSIC),taste.stored.interests)
        app.close()
    }

    @Test fun skippingAnswersNothingButStillEndsTheQuestions()=runTest {
        val app=app(Events(),backgroundScope); runCurrent()
        app.skipOnboarding(); runCurrent()
        assertFalse(app.state.value.needsOnboarding)
        assertTrue(app.state.value.taste.isBlank)
        assertTrue(app.state.value.map.suggested.isEmpty())
        app.close()
    }

    @Test fun signingOutKeepsTheAnswers()=runTest {
        val app=app(Events(),backgroundScope); runCurrent()
        app.saveTaste(listOf(EventCategory.MUSIC),emptyList(),Crowd.ANY); runCurrent()
        app.signOut(); runCurrent()
        assertEquals(listOf(EventCategory.MUSIC),app.state.value.interests)
        assertFalse(app.state.value.needsOnboarding)
        app.close()
    }

    @Test fun blockingHidesTheOpenEventAndAsksTheMapAgain()=runTest {
        val events=Events(); events.results=listOf(event("theirs",EventCategory.SOCIAL,"2090-01-05T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val before=events.queries.size
        app.selectEvent("theirs"); runCurrent()
        app.blockUser("organizer"); runCurrent(); advanceTimeBy(101); runCurrent()
        assertEquals(listOf("organizer"),safety.blocked)
        assertTrue(app.state.value.library.blocked.any { it.userId=="organizer" })
        assertTrue(events.queries.size > before)
        assertNull(app.state.value.detail.event)
        app.close()
    }

    @Test fun reportingNeedsAnAccountAndCarriesItsReason()=runTest {
        val app=app(Events(),backgroundScope); runCurrent()
        app.reportEvent("event-1",ReportReason.MINORS,"опис"); runCurrent()
        assertEquals(Triple("event-1",ReportReason.MINORS,"опис"),safety.reports.single())
        assertEquals(AppNotice.Told(AppMessage.REPORT_SENT),app.state.value.notice)
        app.close()
    }

    @Test fun anUnderageDeclarationIsRefused()=runTest {
        val app=app(Events(),backgroundScope); runCurrent()
        app.declareBirthDate("2015-01-01"); runCurrent()
        assertNull(safety.declared)
        val notice=app.state.value.notice
        assertIs<AppNotice.Failed>(notice)
        assertEquals(AppError.Underage,notice.error)
        app.close()
    }

    @Test fun savingShowsUpBeforeTheNetworkAnswers()=runTest {
        val events=Events();val app=app(events,backgroundScope);runCurrent()
        app.toggleSaved("event-1");runCurrent()
        assertTrue(app.state.value.isSaved("event-1"),"закладка має спрацювати одразу")
        assertFalse(app.state.value.mutating)
        advanceTimeBy(200);runCurrent()
        assertEquals(listOf("event-1"),events.saves)
        assertTrue(app.state.value.isSaved("event-1"))

        app.toggleSaved("event-1");runCurrent()
        assertFalse(app.state.value.isSaved("event-1"),"зняття теж миттєве")
        advanceTimeBy(200);runCurrent()
        assertEquals(listOf("event-1"),events.unsaves)
        app.close()
    }

    @Test fun quickSaveAndUnsaveReachTheServerInOrder()=runTest {
        val events=Events();val app=app(events,backgroundScope);runCurrent()
        app.toggleSaved("e1");app.toggleSaved("e1");runCurrent()
        advanceTimeBy(150);runCurrent()
        assertEquals(listOf("e1"),events.saves)
        assertTrue(events.unsaves.isEmpty(),"зняття чекає, поки дійде закладка")
        advanceTimeBy(100);runCurrent()
        assertEquals(listOf("e1"),events.unsaves)
        app.close()
    }

    private val later="2030-01-10T18:00:00Z"

    @Test fun zonesLiveOnThePhone()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val podil=District(7,"Київ","Подільський район",rings=listOf(doubleArrayOf(30.0,50.0,31.0,50.0,31.0,51.0,30.0,51.0,30.0,50.0)))
            val stored=Zones(listOf(Zone.Area(3,"Київ","Печерський район")))
            val auth=Auth().apply { session.value=null }
            val app=app(Events(),backgroundScope,auth,zones=stored); runCurrent()
            assertEquals(listOf("d:3"),app.state.value.zones.map { it.key },"read on start")

            app.toggleDistrictZone(podil,"map")
            app.followCircle(50.45123,30.52,2000,"places")
            app.followCircle(50.4512,30.52,2000,"places")
            assertEquals(listOf("d:3","d:7","c:50.451,30.520,2000"),stored.stored.map { it.key },"the same circle again does not unfollow")
            assertEquals(app.state.value.zones,stored.stored)
            assertEquals(2,app.state.value.library.followsMade,"each follow is a chance to ask about notifications")
            assertEquals(mapOf("kind" to "district","from" to "map","zones" to "2"),tracked.first { it.first=="zone_follow" }.second)

            app.toggleDistrictZone(podil,"map"); app.removeZone("d:3")
            assertEquals(listOf("c:50.451,30.520,2000"),app.state.value.zones.map { it.key })
            assertEquals(2,tracked.count { it.first=="zone_unfollow" })
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun aGuestFollowsArtistsAndTheyMoveIntoTheAccount()=runTest {
        val events=Events().apply { radar=listOf(ArtistRadar("a1","ТІК",ArtistKind.GROUP,RadarEvent("e1","ТІК у Києві",later,"Europe/Kyiv"),1,emptyList())) }
        val guest=GuestArtists(); val follows=FollowsFake(); val auth=Auth().apply { session.value=null }
        val app=app(events,backgroundScope,auth,follows=follows,guestArtists=guest); runCurrent(); advanceTimeBy(1000); runCurrent()
        app.followArtist("a1","ТІК","hint"); runCurrent(); advanceTimeBy(200); runCurrent()
        assertTrue(app.state.value.isFollowing(FollowKind.ARTIST,"a1"),"гість стежить без входу")
        assertNotEquals(AppNotice.Failed(AppError.SessionRequired),app.state.value.notice)
        assertEquals(listOf(GuestArtist("a1","ТІК")),guest.stored)
        assertEquals(1,app.state.value.library.followsMade,"платформа питає про сповіщення")
        assertTrue(follows.calls.isEmpty(),"сервер підписок нічого не знає до входу")
        assertEquals("e1",app.state.value.radar.single().next?.eventId,"«Ваші артисти» з датою в місті")
        app.setFollowing(FollowKind.PLACE,"p1","Клуб",true); runCurrent()
        assertEquals(AppNotice.Failed(AppError.SessionRequired),app.state.value.notice,"заклад — лише з акаунтом")
        auth.session.value=UserSession("user","token","refresh",9999999999); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("follow artist a1"),follows.calls)
        assertTrue(guest.stored.isEmpty(),"переїхали в акаунт")
        assertTrue(app.state.value.isFollowing(FollowKind.ARTIST,"a1"),"після входу — з акаунта")
        app.close()
    }

    @Test fun aTicketLivesOnThePhone()=runTest {
        val events=Events().apply { offFeedCards=listOf(event("e1",EventCategory.MUSIC,later)) }
        val guest=GuestSaves(); val store=Tickets(); val auth=Auth().apply { session.value=null }
        val app=app(events,backgroundScope,auth,guestSaves=guest,tickets=store); runCurrent(); advanceTimeBy(1000); runCurrent()
        val start=kotlin.time.Instant.parse(later).toEpochMilliseconds()
        app.addTicket("t1","t1.pdf",TicketKind.PDF,"Концерт",null,start,2,listOf(TicketSeat("7","12"),TicketSeat("7","13")),"e1","share","full","abc"); runCurrent()
        app.addTicket("t2","t2.pdf",TicketKind.PDF," Дюна ","Multiplex",start-3_600_000,1,emptyList(),null,"picker","partial",null); runCurrent()
        assertEquals("t1",app.ticketWithFingerprint("abc")?.id,"той самий файл впізнається")
        assertEquals(listOf("t2","t1"),app.state.value.tickets.map { it.id },"за часом початку")
        assertEquals("Дюна",store.stored.first().title)
        assertTrue(app.state.value.isSaved("e1"),"квиток на афішу ставить закладку")
        assertEquals(listOf("e1"),guest.stored)
        assertEquals(listOf("t1"),app.state.value.tickets.filter { it.eventId=="e1" }.map { it.id })
        val reminders=ReminderRules.tickets(app.state.value.tickets,true,kotlin.time.Instant.parse("2030-01-01T00:00:00Z"))
        assertEquals(listOf("ticket:t2","ticket:t1"),reminders.map { it.eventId })
        assertEquals("Multiplex",reminders.first().address)
        app.updateTicket("t2"," Дюна: Частина друга ","Multiplex Lavina",start-7_200_000,null); runCurrent()
        val edited=store.stored.first { it.id=="t2" }
        assertEquals("Дюна: Частина друга" to "Multiplex Lavina",edited.title to edited.place,"«Змінити» правит назву й місце")
        assertEquals("t2.pdf",edited.file,"файл лишається")
        app.removeTicket("t1"); runCurrent()
        assertEquals(listOf("t2"),store.stored.map { it.id })
        assertTrue(app.state.value.isSaved("e1"),"закладка лишається")
        app.close()
        val reopened=app(events,backgroundScope,auth,guestSaves=guest,tickets=store)
        assertEquals(listOf("t2"),reopened.state.value.tickets.map { it.id },"з першого кадру")
        reopened.close()
    }

    @Test fun aGuestSavesOnThePhone()=runTest {
        val events=Events().apply { offFeedCards=listOf(event("e1",EventCategory.MUSIC,later)) }
        val guest=GuestSaves(); val auth=Auth().apply { session.value=null }
        val app=app(events,backgroundScope,auth,guestSaves=guest); runCurrent(); advanceTimeBy(1000); runCurrent()
        app.toggleSaved("e1"); runCurrent()
        assertTrue(app.state.value.isSaved("e1"))
        assertNotEquals(AppNotice.Failed(AppError.SessionRequired),app.state.value.notice)
        assertEquals(listOf("e1"),guest.stored)
        assertEquals(listOf("e1"),app.state.value.library.myEvents.map { it.id },"картка — для нагадування й «Моїх подій»")
        assertEquals(1,app.state.value.library.savesMade,"платформа питає про сповіщення")
        advanceTimeBy(200); runCurrent()
        assertTrue(events.saves.isEmpty(),"сервер нічого не знає до входу")
        app.toggleSaved("e1"); runCurrent()
        assertTrue(guest.stored.isEmpty())
        assertEquals(1,app.state.value.library.savesMade,"зняття — не закладка")
        app.close()
    }

    @Test fun aMergedGuestSaveBecomesTheLiveEvent()=runTest {
        val events=Events().apply { offFeedCards=listOf(event("live",EventCategory.MUSIC,later)); mergedInto=mapOf("twin" to "live") }
        val guest=GuestSaves(listOf("twin","live")); val auth=Auth().apply { session.value=null }
        val app=app(events,backgroundScope,auth,guestSaves=guest); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("live"),guest.stored)
        assertTrue(app.state.value.isSaved("live"))
        app.close()
    }

    @Test fun guestSavesMoveIntoTheAccountOnSignIn()=runTest {
        val events=Events().apply { offFeedCards=listOf(event("e1",EventCategory.MUSIC,later)) }
        val guest=GuestSaves(listOf("e1","gone")); val auth=Auth().apply { session.value=null }
        val app=app(events,backgroundScope,auth,guestSaves=guest); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("e1"),guest.stored)
        assertTrue(app.state.value.isSaved("e1"))
        auth.session.value=UserSession("user","token","refresh",9999999999); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("e1"),events.saves)
        assertTrue(guest.stored.isEmpty())
        auth.session.value=null; runCurrent(); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.isSaved("e1"),"після виходу гість починає з порожнього")
        app.close()
    }

    @Test fun aFailedAdoptionKeepsGuestSavesUntilTheNextLoad()=runTest {
        val events=Events().apply { offFeedCards=listOf(event("e1",EventCategory.MUSIC,later)); failSave=true }
        val guest=GuestSaves(listOf("e1","gone"))
        val app=app(events,backgroundScope,guestSaves=guest); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("e1","gone"),guest.stored)
        assertTrue(app.state.value.isSaved("e1"),"закладки не блимають")
        events.failSave=false; events.saves.clear()
        app.loadMyEvents(); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("e1"),events.saves,"зникла подія не йде: вона завалила б увесь масив")
        assertTrue(guest.stored.isEmpty())
        app.close()
    }

    @Test fun aRefusedSaveRollsBackAndSaysSo()=runTest {
        val events=Events().apply { failSave=true };val app=app(events,backgroundScope);runCurrent()
        app.toggleSaved("event-1");runCurrent()
        assertTrue(app.state.value.isSaved("event-1"))
        advanceTimeBy(200);runCurrent()
        assertFalse(app.state.value.isSaved("event-1"),"після відмови стан повертається")
        assertIs<AppNotice.Failed>(app.state.value.notice)
        app.close()
    }

    @Test fun wrappedMapBoundsPreserveAntimeridianAndWholeWorld()=runTest {
        val events=Events();val app=app(events,backgroundScope)
        runCurrent();app.searchArea(-10.0,170.0,10.0,190.0);runCurrent()
        assertEquals(170.0,events.queries.last().west)
        assertEquals(-170.0,events.queries.last().east)
        app.searchArea(-90.0,-230.0,90.0,230.0);runCurrent()
        assertEquals(-180.0,events.queries.last().west)
        assertEquals(180.0,events.queries.last().east);app.close()
    }

    @Test fun chatPollsWhileOpenAndStopsWhenClosed()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        events.chatMessages=listOf(ChatMessage("m0","ev","host","Host",null,"Привіт","2026-09-16T09:00:00Z"))
        app.openChat("ev"); runCurrent()
        assertEquals(listOf("m0"),app.state.value.chat?.messages?.map { it.id })
        assertFalse(app.state.value.chat!!.loading)

        app.sendMessage("  Буду о сьомій  "); runCurrent()
        assertEquals(listOf("ev" to "Буду о сьомій"),events.sent)
        assertEquals(listOf("m0","m1"),app.state.value.chat?.messages?.map { it.id })

        app.sendMessage("   "); runCurrent()
        assertEquals(1,events.sent.size,"порожнє не летить на сервер")
        assertIs<AppNotice.Failed>(app.state.value.notice)

        events.chatMessages=events.chatMessages+ChatMessage("m9","ev","other","Інший",null,"Ок","2026-09-16T10:30:00Z")
        advanceTimeBy(ChatRules.POLL_INTERVAL_MS+1); runCurrent()
        assertEquals(listOf("m0","m1","m9"),app.state.value.chat?.messages?.map { it.id })

        app.closeChat("ev"); runCurrent()
        assertNull(app.state.value.chat)
        app.close()
    }

    @Test fun askingTheOrganizerTalksInItsOwnThread()=runTest {
        val events=Events(); events.results=listOf(event("ev",EventCategory.GAMES,"2090-01-05T19:00:00Z"))
        events.detailsById=mapOf("ev" to events.results.single())
        events.questions=listOf(QuestionThread("user","Я",null,"Ні, усе є","2026-09-16T10:00:00Z",false,1))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openEvent("ev"); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("ev"),events.questionCalls,"розмови питаємо для події від людей")
        assertEquals(1,app.state.value.detail.questions.single().unread)

        app.openQuestion("ev","user"); runCurrent()
        assertEquals("user",app.state.value.chat?.thread)
        assertEquals(0,app.state.value.detail.questions.single().unread,"відкрита розмова вже прочитана")
        assertEquals(listOf<String?>("user"),events.readThreads)
        assertEquals(listOf<String?>("user"),events.readMarkThreads)

        app.sendMessage(" Треба свої ігри? "); runCurrent()
        assertEquals(listOf("ev" to "Треба свої ігри?"),events.sent)
        assertEquals(listOf<String?>("user"),events.sentThreads)

        events.questions=listOf(QuestionThread("user","Я",null,"Треба свої ігри?","2026-09-16T10:05:00Z",true,0))
        app.closeChat("ev"); runCurrent()
        assertNull(app.state.value.chat)
        assertEquals(2,events.questionCalls.size,"закриття розмови перечитує розмови")
        assertTrue(app.state.value.detail.questions.single().lastMine)
        app.close()
    }

    @Test fun paymentScreenshotGoesOnlyIntoMyThreadOfAnOnlineEvent()=runTest {
        val events=Events()
        val online=event("ev",EventCategory.GAMES,"2090-01-05T19:00:00Z").let { it.copy(gathering=it.gathering!!.copy(price=300,payOnline=true,membership=Membership.REQUESTED)) }
        events.results=listOf(online); events.detailsById=mapOf("ev" to online)
        events.chatMessages=listOf(
            ChatMessage("o1","ev","organizer","Організатор",null,"Картка 4111…","2026-09-16T09:00:00Z",paymentDetails=true),
            ChatMessage("o2","ev","organizer","Організатор",null,"Старий скрін","2026-09-16T09:01:00Z",image="organizer/ev/gone.jpg")
        )
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openEvent("ev"); advanceTimeBy(1000); runCurrent()
        app.openQuestion("ev","user"); runCurrent()
        assertTrue(app.state.value.canSendPaymentProof(),"моя розмова, оплата онлайн")
        assertTrue(app.state.value.chat!!.messages.first().paymentDetails)
        assertEquals(setOf("organizer/ev/gone.jpg"),app.state.value.chat!!.missingProofs,"недоступний — заглушка")

        val jpeg=byteArrayOf(1,2,3)
        app.sendPaymentProof(jpeg,"  "); runCurrent()
        assertEquals("user/ev/p1.jpg",events.uploadedProofs.single().first)
        assertEquals(listOf("ev" to ChatRules.PROOF_BODY),events.sent,"порожнє поле — «Скріншот оплати»")
        assertEquals(listOf<String?>("user/ev/p1.jpg"),events.sentImages)
        assertTrue(app.state.value.chat!!.proofs["user/ev/p1.jpg"].contentEquals(jpeg),"свій видно одразу")
        advanceTimeBy(ChatRules.POLL_INTERVAL_MS*2); runCurrent()
        assertEquals(listOf("organizer/ev/gone.jpg"),events.proofDownloads,"свій не вантажимо назад, недоступний не просимо вдруге")

        val asking=online.copy(gathering=online.gathering!!.copy(membership=Membership.NONE))
        assertFalse(app.state.value.copy(detail=app.state.value.detail.copy(event=asking)).canSendPaymentProof(),"лише записаним")
        val paid=online.copy(gathering=online.gathering!!.copy(membership=Membership.APPROVED,joined=true))
        assertFalse(app.state.value.copy(detail=app.state.value.detail.copy(event=paid)).canSendPaymentProof(),"оплачено — «+» більше не потрібен")

        app.closeChat("ev"); runCurrent(); app.openChat("ev"); runCurrent()
        assertFalse(app.state.value.canSendPaymentProof(),"загальний чат")
        app.sendPaymentProof(jpeg,"x"); runCurrent()
        assertEquals(1,events.uploadedProofs.size)
        app.close()
    }

    @Test fun organizerGetsTheRequisitesHeAlreadySent()=runTest {
        val events=Events()
        val own=event("ev",EventCategory.GAMES,"2090-01-05T19:00:00Z").let {
            it.copy(gathering=it.gathering!!.copy(price=300,payOnline=true,approvalRequired=true,organizerId="user"))
        }
        events.results=listOf(own); events.detailsById=mapOf("ev" to own); events.paymentDetails="Картка 4111 1111 1111 1111"
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openEvent("ev"); advanceTimeBy(1000); runCurrent()
        app.openQuestion("ev","ira"); runCurrent()
        assertEquals("Картка 4111 1111 1111 1111",app.state.value.chat?.savedPaymentDetails)
        val onsite=own.copy(gathering=own.gathering!!.copy(payOnline=false))
        events.detailsById=mapOf("ev" to onsite); app.closeChat("ev"); app.dismissEvent(); runCurrent()
        app.openEvent("ev"); advanceTimeBy(1000); runCurrent()
        app.openQuestion("ev","ira"); runCurrent()
        assertNull(app.state.value.chat?.savedPaymentDetails)
        app.close()
    }

    @Test fun onlineRequestNeedsTermsAndCancelledChatStaysOpen()=runTest {
        val events=Events()
        val online=event("ev",EventCategory.GAMES,"2090-01-05T19:00:00Z").let {
            it.copy(gathering=it.gathering!!.copy(price=300,payOnline=true,approvalRequired=true,refundPolicy=RefundPolicy.BEFORE_48H))
        }
        events.results=listOf(online); events.detailsById=mapOf("ev" to online)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openEvent("ev"); advanceTimeBy(1000); runCurrent()
        app.requestOnlineEvent("ev"); runCurrent()
        assertEquals(listOf("terms:ev","join:ev"),events.participationCalls.take(2),"спершу згода, потім заявка")

        val cancelled=online.copy(status=EventStatus.CANCELLED,gathering=online.gathering!!.copy(membership=Membership.REQUESTED))
        app.openQuestion("ev","user"); runCurrent()
        val s=app.state.value.let { it.copy(detail=it.detail.copy(event=cancelled)) }
        assertEquals(PaymentStatus.CANCELLED,s.paymentInOpenChat())
        assertFalse(s.canSendPaymentProof(),"після скасування скріншот не потрібен")
        val end=Instant.parse(cancelled.endsAt)
        assertFalse(cancelled.chatReadOnlyAt(thread=true,now=end+29.days),"розмова про оплату — 30 днів")
        assertTrue(cancelled.chatReadOnlyAt(thread=true,now=end+31.days))
        assertTrue(cancelled.chatReadOnlyAt(thread=false,now=end),"загальний чат скасованої — лише читати")
        assertTrue(online.copy(gathering=online.gathering!!.copy(payOnline=false)).chatReadOnlyAt(thread=true,now=end+8.days),"звичайне питання — тиждень")
        app.close()
    }

    @Test fun payerSeesWhoTheOrganizerIs()=runTest {
        val events=Events()
        val online=event("ev",EventCategory.GAMES,"2090-01-05T19:00:00Z").let {
            it.copy(gathering=it.gathering!!.copy(price=300,payOnline=true,approvalRequired=true,membership=Membership.REQUESTED,organizerId="org"))
        }
        events.results=listOf(online); events.detailsById=mapOf("ev" to online)
        val marta=Profile("org","Марта",null,null,"2026-09-12T10:00:00Z",3,0)
        profiles.cards=mapOf("org" to marta)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openEvent("ev"); advanceTimeBy(1000); runCurrent()
        app.openQuestion("ev","user"); runCurrent()
        assertEquals(marta,app.state.value.chat?.organizer)
        app.closePerson(); runCurrent()
        assertEquals(marta,app.state.value.chat?.organizer,"інший екран закрив картку людини — шапка розмови лишається")
        app.close()
    }

    @Test fun onlineRequestAndPaymentChatAreOneFlow()=runTest {
        val events=Events()
        val online=event("ev",EventCategory.GAMES,"2090-01-05T19:00:00Z").let {
            it.copy(gathering=it.gathering!!.copy(price=300,payOnline=true,approvalRequired=true,membership=Membership.REQUESTED))
        }
        events.results=listOf(online); events.detailsById=mapOf("ev" to online)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openEvent("ev"); advanceTimeBy(1000); runCurrent()
        app.openQuestion("ev","user"); runCurrent()
        val mine=app.state.value
        assertEquals(PaymentStatus.WAITING_FOR_DETAILS,mine.paymentInOpenChat(),"моя заявка — у моїй розмові")
        val details=ChatMessage("m1","ev","org","Організатор",null,"Картка 4444","2026-11-03T10:00:00Z",paymentDetails=true)
        val proof=ChatMessage("m2","ev","user","Я",null,"Скріншот оплати","2026-11-03T10:05:00Z",image="user/ev/1.jpg")
        val withDetails=mine.copy(chat=mine.chat!!.copy(messages=listOf(details)))
        assertEquals(PaymentStatus.WAITING_FOR_PAYMENT,withDetails.paymentInOpenChat())
        assertEquals(PaymentStatus.PROOF_SENT,withDetails.copy(chat=withDetails.chat!!.copy(messages=listOf(details,proof))).paymentInOpenChat())
        val paid=online.copy(gathering=online.gathering!!.copy(membership=Membership.APPROVED,joined=true))
        assertEquals(PaymentStatus.PAID,mine.copy(detail=mine.detail.copy(event=paid)).paymentInOpenChat())
        val onsite=online.copy(gathering=online.gathering!!.copy(payOnline=false))
        assertNull(mine.copy(detail=mine.detail.copy(event=onsite)).paymentInOpenChat(),"на місці — розмова не про оплату")

        val own=online.copy(gathering=online.gathering!!.copy(organizerId="user",membership=Membership.NONE))
        val ira=Attendee("ira","Іра",null)
        val organizer=mine.copy(detail=mine.detail.copy(event=own,joinRequests=listOf(ira)),chat=mine.chat.copy(thread="ira"))
        assertEquals(PaymentStatus.WAITING_FOR_DETAILS,organizer.paymentInOpenChat())
        assertEquals(PaymentStatus.PAID,organizer.copy(detail=organizer.detail.copy(joinRequests=emptyList(),attendees=listOf(ira))).paymentInOpenChat())
        assertNull(organizer.copy(chat=organizer.chat!!.copy(thread=null)).paymentInOpenChat(),"загальний чат")

        val saved=organizer.copy(chat=organizer.chat.copy(savedPaymentDetails="Картка 4111 1111 1111 1111"))
        assertEquals("Картка 4111 1111 1111 1111",saved.repeatablePaymentDetails())
        val sentHere=ChatMessage("m3","ev","user","Я",null,"Картка 4111 1111 1111 1111","2026-11-03T11:00:00Z",paymentDetails=true)
        assertNull(saved.copy(chat=saved.chat!!.copy(messages=listOf(sentHere))).repeatablePaymentDetails(),"цій людині вже надіслано")

        assertTrue(DetailScreenState(event=online,signedIn=true,userId="user").opensPaymentChat)
        assertFalse(DetailScreenState(event=onsite,signedIn=true,userId="user").opensPaymentChat)
        val asked=QuestionThread("ira","Іра",null,"Оплатила","2026-11-03T10:00:00Z",lastMine=false,unread=2)
        val other=QuestionThread("max","Макс",null,"Що взяти?","2026-11-03T09:00:00Z",lastMine=false,unread=0)
        val screen=DetailScreenState(event=own,organizer=true,userId="user",requests=listOf(ira),questions=listOf(asked,other))
        assertEquals(listOf(other),screen.questionsWithoutRequests)
        assertEquals(2,screen.unreadInThread("ira"))
        assertFalse(screen.proofInThread("ira"))
        assertTrue(screen.copy(questions=listOf(asked.copy(hasProof=true))).proofInThread("ira"),"скріншот — видно на заявці")
        assertEquals(listOf(asked,other),screen.copy(event=own.copy(gathering=own.gathering!!.copy(payOnline=false))).questionsWithoutRequests)
        app.close()
    }

    @Test fun closingTheOldChatScreenKeepsTheNewChatOpen()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        app.openChat("a"); runCurrent()
        app.openChat("b"); runCurrent()
        app.closeChat("a"); runCurrent()
        assertEquals("b",app.state.value.chat?.eventId)
        app.closeChat("b"); runCurrent()
        assertNull(app.state.value.chat)
        app.close()
    }

    @Test fun unreadChatsRingOnceAndClearWhenOpened()=runTest {
        val events=Events()
        val seen=object:SeenRequestStore { val keys=mutableSetOf<String>(); override fun seen()=keys.toSet(); override fun markSeen(keys:Set<String>) { this.keys+=keys } }
        val rung=mutableListOf<ChatAlert>()
        val app=PoruchApp(
            events=events, saved=events, authoring=events, participation=events, requests=events, chat=events,
            auth=Auth(), geo=object:GeoSearchRepository { override suspend fun search(query:String)=emptyList<CityResult>() },
            eventActions=EventActions(events,events,Auth()), accountActions=AccountActions(Auth()),
            safety=safety, tasteStore=taste, scope=backgroundScope,
            reminderStore=object:ReminderPreferenceStore { override fun enabled()=true; override fun setEnabled(enabled:Boolean) {}; override fun digestEnabled()=false; override fun setDigestEnabled(enabled:Boolean) {} },
            seenMessages=seen, chatNotifier=object:ChatNotifier { override fun notifyMessages(alerts:List<ChatAlert>) { rung+=alerts } }
        )
        events.unreadChats=listOf(ChatUnread("ev","Настілки",2,"m9","Інший","Ок","2026-09-16T10:30:00Z"))
        app.loadMyEvents(); advanceTimeBy(200); runCurrent()
        assertEquals(1,app.state.value.chatUnread.size)
        assertEquals(listOf(ChatAlert("ev","Настілки",2,"Інший","Ок")),rung)

        app.loadMyEvents(); advanceTimeBy(200); runCurrent()
        assertEquals(1,rung.size,"те саме повідомлення не дзвонить удруге")

        app.openChat("ev"); runCurrent()
        assertEquals(0,app.state.value.chatUnread.size,"відкритий чат більше не непрочитаний")
        assertEquals(listOf("ev"),events.readMarks)
        app.close()
    }

    @Test fun aNewJoinRequestRingsOnceAndShowsOnTheFeed()=runTest {
        val events=Events()
        val mine=event("mine",EventCategory.GAMES,"2090-01-01T10:00:00Z").let { it.copy(gathering=it.gathering!!.copy(organizerId="user")) }
        val seen=object:SeenRequestStore { val keys=mutableSetOf<String>(); override fun seen()=keys.toSet(); override fun markSeen(keys:Set<String>) { this.keys+=keys } }
        val rung=mutableListOf<RequestAlert>()
        val app=PoruchApp(
            events=events, saved=events, authoring=events, participation=events, requests=events, chat=events,
            auth=Auth(), geo=object:GeoSearchRepository { override suspend fun search(query:String)=emptyList<CityResult>() },
            eventActions=EventActions(events,events,Auth()), accountActions=AccountActions(Auth()),
            safety=safety, tasteStore=taste, scope=backgroundScope,
            reminderStore=object:ReminderPreferenceStore { override fun enabled()=true; override fun setEnabled(enabled:Boolean) {}; override fun digestEnabled()=false; override fun setDigestEnabled(enabled:Boolean) {} },
            seenRequests=seen, requestNotifier=object:RequestNotifier { override fun notify(alerts:List<RequestAlert>) { rung+=alerts } }
        )
        events.pending=listOf(JoinRequest("mine","guest","Гість",null,"2026-09-16T10:00:00Z"))
        events.mine=listOf(mine)
        app.loadMyEvents(); advanceTimeBy(200); runCurrent()
        assertEquals(listOf(RequestAlert("mine","mine",1)),rung)
        assertEquals(1,app.state.value.library.pendingRequests.size)

        app.loadMyEvents(); advanceTimeBy(200); runCurrent()
        assertEquals(1,rung.size,"той самий запит не дзвонить удруге")
        app.close()
    }

    @Test fun theAnyDateFilterHasNoBounds()=runTest {
        val events=Events(); val app=app(events,backgroundScope); runCurrent()
        app.setDateFilter(DateFilter.TODAY); runCurrent()
        assertNotNull(events.queries.last().from)
        app.setDateFilter(DateFilter.ANY); runCurrent()
        assertNull(events.queries.last().from); assertNull(events.queries.last().to)
        app.close()
    }

    @Test fun aPushIsHandledOnTheAppScope()=runTest {
        val events=Events()
        val seen=object:SeenRequestStore { val keys=mutableSetOf<String>(); override fun seen()=keys.toSet(); override fun markSeen(keys:Set<String>) { this.keys+=keys } }
        val app=PoruchApp(
            events=events, saved=events, authoring=events, participation=events, requests=events, chat=events,
            auth=Auth(), geo=object:GeoSearchRepository { override suspend fun search(query:String)=emptyList<CityResult>() },
            eventActions=EventActions(events,events,Auth()), accountActions=AccountActions(Auth()),
            seenMessages=seen, chatNotifier=object:ChatNotifier { override fun notifyMessages(alerts:List<ChatAlert>) {} }, scope=backgroundScope
        )
        app.pushReceived("chat","m1",null)
        assertTrue(seen.keys.isEmpty(),"не в потоці виклику")
        runCurrent()
        assertEquals(setOf("m1"),seen.keys)
        app.close()
    }

    @Test fun aChangePushRefreshesThatCard()=runTest {
        val goal=GatherGoal(8,"2090-01-04T19:00:00Z",GatherState.GATHERING)
        val gathering=event("g",EventCategory.GAMES,"2090-01-05T19:00:00Z").let { it.copy(gathering=it.gathering!!.copy(goal=goal)) }
        val events=Events(); events.results=listOf(gathering)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.cards.getValue("g").gathering!!.isGathering)
        events.results=listOf(gathering.copy(gathering=gathering.gathering!!.copy(goal=goal.copy(state=GatherState.GATHERED))))
        app.pushReceived("chat","m1","g"); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.cards.getValue("g").gathering!!.isGathering,"чат картку не чіпає")
        app.pushReceived("moved","g:gathered:1","g"); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(GatherState.GATHERED,app.state.value.cards.getValue("g").gathering!!.goal?.state)
        app.close()
    }

    @Test fun onlyAJoinedGuestOfAGatheringEventIsAskedToCallFriends() {
        val goal=GatherGoal(8,"2090-01-04T19:00:00Z",GatherState.GATHERING)
        val base=event("g",EventCategory.GAMES,"2090-01-05T19:00:00Z")
        fun with(joined:Boolean,state:GatherState?)=base.copy(gathering=base.gathering!!.copy(joined=joined,goal=state?.let { goal.copy(state=it) }))
        assertTrue(DetailScreenState(event=with(true,GatherState.GATHERING)).callFriends)
        assertFalse(DetailScreenState(event=with(false,GatherState.GATHERING)).callFriends)
        assertFalse(DetailScreenState(event=with(true,GatherState.GATHERED)).callFriends)
        assertFalse(DetailScreenState(event=with(true,null)).callFriends)
        assertNull(DetailScreenState(event=with(true,GatherState.GATHERING),ended=true).gather,"after the end there is nothing to gather")
    }

    @Test fun theStickyBarsSayOneThingOnBothPlatforms() {
        val meet=event("m",EventCategory.GAMES,"2090-01-05T19:00:00Z")
        val room=meet.gathering!!
        fun guest(gathering:Gathering=room,ended:Boolean=false,cancelled:Boolean=false)=DetailScreenState(
            event=meet.copy(gathering=gathering,status=if (cancelled) EventStatus.CANCELLED else EventStatus.PUBLISHED),ended=ended
        ).guestBar
        assertEquals(DetailBar.Free,guest())
        assertEquals(DetailBar.Price(250),guest(room.copy(price=250)))
        assertEquals(DetailBar.Yours,guest(room.copy(joined=true,price=250)))
        assertNull(guest(room.copy(price=250),ended=true),"a past meetup shows only the hint")
        assertEquals(DetailBar.Cancelled,guest(room.copy(price=250),cancelled=true),"cancelled wins over the price")
        val listing=listed("l","2090-01-05T19:00:00Z").listing!!
        fun afisha(listing:Listing,cancelled:Boolean=false)=DetailScreenState(
            event=listed("l","2090-01-05T19:00:00Z").copy(listing=listing,status=if (cancelled) EventStatus.CANCELLED else EventStatus.PUBLISHED)
        ).guestBar
        val sold=listing.copy(canonicalUrl="https://karabas.com/e")
        assertEquals(DetailBar.PriceFrom(300.0),afisha(sold.copy(priceMin=300.0)),"a listing shows its price, not its state")
        assertEquals(DetailBar.PriceAtSource,afisha(sold))
        assertEquals(DetailBar.Free,afisha(sold.copy(isFree=true)))
        assertNull(afisha(listing.copy(isFree=true)),"open entry without a source: only the hint")
        assertEquals(DetailBar.Cancelled,afisha(sold,cancelled=true))

        fun org(gathering:Gathering?,queue:Int=0,ended:Boolean=false,cancelled:Boolean=false)=DetailScreenState(
            event=meet.copy(gathering=gathering,status=if (cancelled) EventStatus.CANCELLED else EventStatus.PUBLISHED),
            organizer=true,queue=queue,ended=ended
        ).orgBar
        assertEquals(OrgBar.SeatsLeft(20),org(room))
        assertEquals(OrgBar.Full,org(room.copy(attendeeCount=20)))
        assertEquals(OrgBar.Queue(3),org(room.copy(attendeeCount=20),queue=3))
        assertEquals(OrgBar.Organize,org(room.copy(capacity=0)),"no seats: just «you organize»")
        assertEquals(OrgBar.Organize,org(null))
        assertEquals(OrgBar.Ended,org(room,ended=true))
        assertEquals(OrgBar.Cancelled,org(room,ended=true,cancelled=true))
    }

    @Test fun signingOutLeavesNoMembershipInTheCards()=runTest {
        val events=Events(); events.results=listOf(event("mine",EventCategory.GAMES,"2090-01-05T19:00:00Z").let { it.copy(gathering=it.gathering!!.copy(joined=true)) })
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.cards.getValue("mine").gathering!!.joined)
        app.signOut(); runCurrent()
        assertTrue(app.state.value.cards.isEmpty())
        assertTrue(app.state.value.home.events.isEmpty() && app.state.value.map.events.isEmpty())
        app.close()
    }

    @Test fun signingOutWithAnExpiredTokenShowsNoError()=runTest {
        val auth=Auth().apply { signOutRefused=true }
        val app=app(Events(),backgroundScope,auth); runCurrent()
        app.signOut(); runCurrent()
        assertNull(app.state.value.session.userId)
        assertNull(app.state.value.notice)
        app.close()
    }

    @Test fun aFailedMessageComesBackAndClosingDoesNotCancelSending()=runTest {
        val events=Events(); val app=app(events,backgroundScope)
        app.openChat("ev"); runCurrent()
        events.failSend=true
        app.sendMessage("Буду о сьомій"); runCurrent()
        assertEquals("Буду о сьомій",app.state.value.chat?.failedDraft)
        assertEquals("Буду о сьомій",app.consumeFailedDraft())
        assertNull(app.consumeFailedDraft())

        events.failSend=false; events.slowSend=true
        app.sendMessage("Ще одне"); runCurrent()
        app.closeChat("ev"); advanceTimeBy(200); runCurrent()
        assertEquals(listOf("ev" to "Ще одне"),events.sent)
        app.close()
    }

    @Test fun joiningReloadsTheCardNotTheWholeCity()=runTest {
        val events=Events(); events.results=listOf(event("e",EventCategory.GAMES,"2090-01-05T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val searches=events.queries.size; events.cardRequests.clear()
        events.results=listOf(event("e",EventCategory.GAMES,"2090-01-05T19:00:00Z").let { it.copy(gathering=it.gathering!!.copy(joined=true)) })
        app.joinEvent("e"); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(searches,events.queries.size)
        assertEquals(listOf(listOf("e")),events.cardRequests)
        assertTrue(app.state.value.cards.getValue("e").gathering!!.joined)
        app.close()
    }

    @Test fun aSaveMadeDuringALoadSurvivesIt()=runTest {
        val events=Events(); val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        app.loadMyEvents(); app.toggleSaved("e"); runCurrent()
        assertTrue(app.state.value.isSaved("e"))
        app.close()
    }

    @Test fun aFailedOptionalReadKeepsWhatWasKnown()=runTest {
        val events=Events(); events.pending=listOf(JoinRequest("mine","guest","Гість",null,"2026-09-16T10:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.library.account.ageDeclared)
        safety.fail=true; events.failPending=true
        app.loadMyEvents(); runCurrent()
        assertTrue(app.state.value.library.account.ageDeclared)
        assertEquals(1,app.state.value.library.pendingRequests.size)
        assertFalse(app.state.value.library.loading)
        app.close()
    }

    @Test fun theOrganizerSeesWhoWaitsInTheQueue()=runTest {
        val events=Events()
        events.mine=listOf(event("mine1",EventCategory.SOCIAL,"2090-03-02T19:00:00Z").copy(gathering=Gathering("user","Я",2,2,false)))
        events.queues=mapOf("mine1" to 3)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(mapOf("mine1" to 3),app.state.value.library.queues)
        val presenter=MyEventsPresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(200); runCurrent()
        assertEquals(3,presenter.state.value.queueOf("mine1"))
        app.close()
    }

    @Test fun myEventsKnowTicketGenresAndWhatTheOrganizerShares()=runTest {
        val events=Events()
        val mine=event("mine1",EventCategory.SOCIAL,"2090-03-02T19:00:00Z").copy(gathering=Gathering("user","Я",6,2,false))
        val linkOnly=event("link1",EventCategory.SOCIAL,"2090-03-03T19:00:00Z").copy(gathering=Gathering("user","Я",6,2,false,linkOnly=true))
        val concert=listed("gig","2090-03-04T19:00:00Z")
        events.mine=listOf(mine,linkOnly,concert)
        val app=app(events,backgroundScope,tickets=Tickets()); runCurrent(); advanceTimeBy(1000); runCurrent()
        val start=Instant.parse("2090-03-04T19:00:00Z").toEpochMilliseconds()
        app.addTicket("t1","t1.pdf",TicketKind.PDF,"gig",null,start,1,emptyList(),"gig","picker","full",null)
        app.addTicket("t2","t2.pdf",TicketKind.PDF,"other",null,start,1,emptyList(),null,"picker","partial",null)
        runCurrent(); advanceTimeBy(1000); runCurrent()
        val presenter=MyEventsPresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(200); runCurrent()
        val screen=presenter.state.value
        assertEquals(2,screen.tickets.size)
        assertEquals(listOf(EventCategory.MUSIC,EventCategory.UNKNOWN),screen.tickets.sortedBy { it.title }.map(screen::categoryOf))
        assertEquals(ShareMode.PROMOTE,screen.shareMode("mine1"))
        assertEquals(ShareMode.FRIEND,screen.shareMode("link1"),"link-only is shared person to person")
        assertEquals(ShareMode.FRIEND,screen.shareMode("unknown"))
        app.close()
    }

    @Test fun onlyOrganizersAskForQueues()=runTest {
        val events=Events()
        events.mine=listOf(event("theirs",EventCategory.SOCIAL,"2090-03-02T19:00:00Z").copy(gathering=Gathering("organizer","Інша",2,1,true)))
        events.queues=mapOf("theirs" to 3)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(0,events.queueReads)
        assertEquals(emptyMap(),app.state.value.library.queues)
        app.close()
    }

    @Test fun anAccountsInterestsDoNotMoveToTheNextOne()=runTest {
        val app=app(Events(),backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        app.saveTaste(listOf(EventCategory.MUSIC),emptyList(),Crowd.ANY); runCurrent()
        app.handleAuthCallback("poriad://auth/callback"); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals("recovered",app.state.value.session.userId)
        assertEquals(emptyList(),app.state.value.interests)
        app.close()
    }

    @Test fun anEventViewIsCountedOncePerOpening()=runTest {
        val tracked=mutableListOf<String>()
        PoruchAnalytics.sink={ name,_ -> tracked+=name }
        try {
            val events=Events(); events.results=listOf(event("a",EventCategory.ART,"2090-01-05T19:00:00Z"),event("b",EventCategory.ART,"2090-01-06T19:00:00Z"))
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
            app.selectEvent("a"); app.selectEvent("b"); runCurrent()
            assertEquals(0,tracked.count { it=="event_view" })
            app.openEvent("b")
            assertTrue(app.state.value.detail.loading)
            runCurrent()
            assertFalse(app.state.value.detail.loading)
            app.resume(); runCurrent()
            assertEquals(1,tracked.count { it=="event_view" })
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun anEventViewNamesWhereItWasOpenedFrom()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events(); events.results=listOf(event("a",EventCategory.ART,"2090-01-05T19:00:00Z"),event("b",EventCategory.ART,"2090-01-06T19:00:00Z"))
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
            app.selectEvent("a","home_poster"); app.openEvent("a"); runCurrent()
            app.selectEvent("b"); app.openEvent("b"); runCurrent()
            app.selectEvent("a"); app.openEvent("a"); runCurrent()
            assertEquals(
                listOf(mapOf("from" to "home_poster","category" to "art"),mapOf("category" to "art"),mapOf("category" to "art")),
                tracked.filter { it.first=="event_view" }.map { it.second }
            )
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun startingToCreateIsCountedWithItsEntryPointAndWhetherTheUserIsAGuest()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val auth=Auth(); auth.session.value=null
            val app=app(Events(),backgroundScope,auth); runCurrent(); advanceTimeBy(1000); runCurrent()
            app.createStarted("home_top")
            app.handleAuthCallback("poriad://auth/callback"); runCurrent(); advanceTimeBy(1000); runCurrent()
            app.createStarted("fab")
            assertEquals(
                listOf(mapOf("from" to "home_top","guest" to "true"),mapOf("from" to "fab","guest" to "false")),
                tracked.filter { it.first=="create_start" }.map { it.second }
            )
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun theTabBadgeCountsEachWaitingEventOnce() {
        fun unread(id:String)=ChatUnread(id,"Подія",3,"m","Ім'я","Привіт","2026-09-16T10:30:00Z")
        fun ask(id:String,user:String)=JoinRequest(id,user,"Ім'я",null,"2026-09-16T10:30:00Z")
        val state=AppState(
            chatUnread=listOf(unread("a"),unread("b")),
            library=LibraryState(pendingRequests=listOf(ask("b","u1"),ask("c","u2"),ask("c","u3")))
        )
        assertEquals(3,state.waitingEvents)
        assertEquals(0,AppState().waitingEvents)
    }

    @Test fun turningAnalyticsOffStopsEventsAndTellsThePlatform()=runTest {
        val tracked=mutableListOf<String>(); val collection=mutableListOf<Boolean>()
        val stored=object:AnalyticsPreferenceStore { var on=true; override fun enabled()=on; override fun setEnabled(enabled:Boolean) { on=enabled } }
        PoruchAnalytics.sink={ name,_ -> tracked+=name }
        try {
            val events=Events()
            val app=PoruchApp(
                events=events, saved=events, authoring=events, participation=events, requests=events, chat=events,
                auth=Auth(), geo=object:GeoSearchRepository { override suspend fun search(query:String)=emptyList<CityResult>() },
                eventActions=EventActions(events,events,Auth()), accountActions=AccountActions(Auth()),
                analyticsStore=stored, scope=backgroundScope
            )
            PoruchAnalytics.collection={ collection+=it }
            assertEquals(listOf(true),collection,"хук отримує поточне значення одразу")
            app.setAnalyticsEnabled(false)
            assertFalse(stored.on); assertFalse(app.state.value.analyticsEnabled)
            assertEquals(listOf(true,false),collection)
            PoruchAnalytics.track("login")
            assertTrue(tracked.isEmpty())
            app.close()
        } finally { PoruchAnalytics.sink=null; PoruchAnalytics.collection=null; PoruchAnalytics.enabled=true }
    }

    @Test fun aRequestWithoutATitleIsNotMarkedSeen()=runTest {
        val events=Events()
        val seen=object:SeenRequestStore { val keys=mutableSetOf<String>(); override fun seen()=keys.toSet(); override fun markSeen(keys:Set<String>) { this.keys+=keys } }
        val app=PoruchApp(
            events=events, saved=events, authoring=events, participation=events, requests=events, chat=events,
            auth=Auth(), geo=object:GeoSearchRepository { override suspend fun search(query:String)=emptyList<CityResult>() },
            eventActions=EventActions(events,events,Auth()), accountActions=AccountActions(Auth()),
            safety=safety, tasteStore=taste, scope=backgroundScope,
            reminderStore=object:ReminderPreferenceStore { override fun enabled()=true; override fun setEnabled(enabled:Boolean) {}; override fun digestEnabled()=false; override fun setDigestEnabled(enabled:Boolean) {} },
            seenRequests=seen, requestNotifier=object:RequestNotifier { override fun notify(alerts:List<RequestAlert>) {} }
        )
        events.pending=listOf(JoinRequest("unknown","guest","Гість",null,"2026-09-16T10:00:00Z"))
        app.loadMyEvents(); advanceTimeBy(200); runCurrent()
        assertTrue(seen.keys.isEmpty())
        app.close()
    }

    @Test fun ownProfileLoadsWithTheAccountAndLeavesWithIt()=runTest {
        val app=app(Events(),backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        assertEquals("me@example.invalid",app.state.value.library.profile?.email)
        app.signOut(); runCurrent()
        assertNull(app.state.value.library.profile)
        app.close()
    }

    @Test fun replacingTheAvatarRemovesTheOldFileAfterwards()=runTest {
        val app=app(Events(),backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.saveProfile(" ",null,byteArrayOf(9),"image/jpeg"); runCurrent()
        assertEquals(0,profiles.uploads)
        app.saveProfile("Оля",null,byteArrayOf(1),"image/jpeg"); runCurrent()
        assertEquals("https://test.invalid/avatar/1.jpg",app.state.value.library.profile?.avatarUrl)
        assertTrue(profiles.deleted.isEmpty())
        app.saveProfile("Оля",null,byteArrayOf(2),"image/jpeg"); runCurrent()
        assertEquals(listOf("https://test.invalid/avatar/1.jpg"),profiles.deleted)
        app.saveProfile("Оля",null,removePhoto=true); runCurrent()
        assertNull(app.state.value.library.profile?.avatarUrl)
        assertEquals("https://test.invalid/avatar/2.jpg",profiles.deleted.last())
        app.close()
    }

    @Test fun savingTheProfileValidatesTheNameAndTrimsTheBio()=runTest {
        val app=app(Events(),backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.saveProfile(" ",null); runCurrent()
        assertEquals(AppNotice.Failed(AppError.InvalidName),app.state.value.notice)
        app.saveProfile(" Оля ","  Люблю настолки  "); runCurrent()
        assertEquals("Оля",app.state.value.library.profile?.name)
        assertEquals("Люблю настолки",app.state.value.library.profile?.bio)
        app.close()
    }

    @Test fun aLateCardForAnotherPersonIsDropped()=runTest {
        profiles.cards=mapOf("a" to Profile("a","А",null,null,null,1,2),"b" to Profile("b","Б",null,null,null,0,0))
        profiles.slow=setOf("a")
        val app=app(Events(),backgroundScope); runCurrent()
        app.openPerson("a"); runCurrent()
        assertTrue(app.state.value.person?.loading==true)
        app.openPerson("b"); runCurrent(); advanceTimeBy(101); runCurrent()
        assertEquals("Б",app.state.value.person?.profile?.name)
        app.openPerson("hidden"); runCurrent()
        assertEquals(PersonState("hidden",null,loading=false),app.state.value.person)
        app.closePerson(); runCurrent()
        assertNull(app.state.value.person)
        app.close()
    }

    @Test fun followingAPlaceFlipsAtOnceAndTheServerConfirmsIt()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val follows=FollowsFake(); val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
            assertFalse(app.state.value.isFollowing(FollowKind.PLACE,"p1"))
            app.setFollowing(FollowKind.PLACE,"p1","Малевич",true); runCurrent()
            assertTrue(app.state.value.isFollowing(FollowKind.PLACE,"p1"),"the button flips before the network answers")
            assertEquals("Малевич",app.state.value.library.follows.single().name)
            assertTrue(follows.calls.isEmpty())
            advanceTimeBy(300); runCurrent()
            assertEquals(listOf("follow place p1"),follows.calls)
            assertEquals("srv p1",app.state.value.library.follows.single().name,"the list is re-read from the server")
            assertEquals(listOf("follow" to mapOf("target" to "place")),tracked.filter { it.first=="follow" })
            assertEquals(1,app.state.value.library.followsMade,"the platform is told: time to ask about notifications")

            app.setFollowing(FollowKind.PLACE,"p1","Малевич",true); advanceTimeBy(300); runCurrent()
            assertEquals(1,follows.calls.size,"already following: nothing to send")
            app.setFollowing(FollowKind.PLACE,"p1","",false); runCurrent()
            assertFalse(app.state.value.isFollowing(FollowKind.PLACE,"p1"))
            advanceTimeBy(300); runCurrent()
            assertEquals("unfollow place p1",follows.calls.last())
            assertEquals(1,tracked.count { it.first=="follow" },"unfollowing is not a follow")
            app.loadMyEvents(); advanceTimeBy(300); runCurrent()
            assertEquals(1,app.state.value.library.followsMade,"neither unfollowing nor a reload resets or adds to it")
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun aFailedFollowRollsBackAndIsNotCounted()=runTest {
        val tracked=mutableListOf<String>()
        PoruchAnalytics.sink={ name,_ -> tracked+=name }
        try {
            val follows=FollowsFake().apply { failFollow=true }
            val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
            app.setFollowing(FollowKind.ORGANIZER,"u1","Олена",true); runCurrent()
            assertTrue(app.state.value.isFollowing(FollowKind.ORGANIZER,"u1"))
            advanceTimeBy(300); runCurrent()
            assertFalse(app.state.value.isFollowing(FollowKind.ORGANIZER,"u1"),"back to how it was")
            assertEquals(AppNotice.Failed(AppError.Network),app.state.value.notice)
            assertFalse("follow" in tracked)
            assertEquals(0,app.state.value.library.followsMade,"a failed follow asks for nothing")
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun aFailedUnfollowBringsTheFollowBackWithItsData()=runTest {
        val place=Follow(FollowKind.PLACE,"p1","Малевич","Київ","Хрещатик",50.45,30.52,upcoming=3)
        val follows=FollowsFake().apply { list=listOf(place) }
        val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        follows.failUnfollow=true; follows.failMine=true
        app.setFollowing(FollowKind.PLACE,"p1","Малевич",false); runCurrent()
        assertFalse(app.state.value.isFollowing(FollowKind.PLACE,"p1"))
        advanceTimeBy(300); runCurrent()
        assertEquals(listOf(place),app.state.value.library.follows,"the same follow, with its city, coordinates and count")
        assertEquals(AppNotice.Failed(AppError.Network),app.state.value.notice)
        app.close()
    }

    @Test fun aReloadThatMissedTheRequestInFlightDoesNotUndoTheFollow()=runTest {
        val follows=FollowsFake(); val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setFollowing(FollowKind.PLACE,"p1","Малевич",true); runCurrent()
        app.loadMyEvents(); runCurrent()
        assertTrue(app.state.value.isFollowing(FollowKind.PLACE,"p1"),"the server has not seen it yet, the list does not say it is gone")
        advanceTimeBy(300); runCurrent()
        assertEquals("srv p1",app.state.value.library.follows.single().name,"the request is done: the list is re-read")
        app.close()
    }

    @Test fun followThenUnfollowQuicklyEndsUpUnfollowedWithoutFlicker()=runTest {
        val follows=FollowsFake(); val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setFollowing(FollowKind.PLACE,"p1","Малевич",true); runCurrent()
        app.setFollowing(FollowKind.PLACE,"p1","",false); runCurrent()
        assertFalse(app.state.value.isFollowing(FollowKind.PLACE,"p1"))
        advanceTimeBy(120); runCurrent()
        assertEquals(listOf("follow place p1"),follows.calls,"the first request is done, the second is on its way")
        assertFalse(app.state.value.isFollowing(FollowKind.PLACE,"p1"),"the list that saw only the first request is not written")
        advanceTimeBy(500); runCurrent()
        assertEquals(listOf("follow place p1","unfollow place p1"),follows.calls)
        assertFalse(app.state.value.isFollowing(FollowKind.PLACE,"p1"))
        assertTrue(app.state.value.library.follows.isEmpty())
        app.close()
    }

    @Test fun aFailureAfterTheAccountSwitchedTellsTheNewAccountNothing()=runTest {
        val follows=FollowsFake().apply { failFollow=true }; val auth=Auth()
        val app=app(Events(),backgroundScope,auth,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setFollowing(FollowKind.PLACE,"p1","Малевич",true); runCurrent()
        auth.session.value=UserSession("other","token","refresh",9999999999); runCurrent()
        advanceTimeBy(300); runCurrent()
        assertNotEquals(AppNotice.Failed(AppError.Network),app.state.value.notice,"the other account is not told about the old one's failure")
        assertFalse(app.state.value.isFollowing(FollowKind.PLACE,"p1"))
        app.close()
    }

    @Test fun aGuestIsSentToSignInAndNothingGoesOut()=runTest {
        val follows=FollowsFake(); val auth=Auth().apply { session.value=null }
        val app=app(Events(),backgroundScope,auth,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setFollowing(FollowKind.PLACE,"p1","Малевич",true); advanceTimeBy(300); runCurrent()
        assertEquals(AppNotice.Failed(AppError.SessionRequired),app.state.value.notice)
        assertFalse(app.state.value.isFollowing(FollowKind.PLACE,"p1"))
        assertTrue(follows.calls.isEmpty())
        app.close()
    }

    @Test fun followsAndTheirEventsLoadWithTheLibrary()=runTest {
        val follows=FollowsFake().apply {
            list=listOf(Follow(FollowKind.PLACE,"p1","Малевич","Київ","Хрещатик",50.45,30.52,upcoming=3),Follow(FollowKind.ORGANIZER,"u1","Олена"))
            feed=listOf(listed("a","2090-12-22T18:00:00Z"))
        }
        val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        assertEquals(listOf("p1","u1"),app.state.value.library.follows.map { it.targetId })
        assertEquals(listOf("a"),app.state.value.library.followEvents.map { it.id })
        assertTrue(app.state.value.isFollowing(FollowKind.ORGANIZER,"u1"))
        app.close()
    }

    @Test fun openingFollowsClearsWhatIsNewUnlessTheServerMissedIt()=runTest {
        val follows=FollowsFake().apply {
            list=listOf(Follow(FollowKind.PLACE,"p1","Малевич",fresh=2),Follow(FollowKind.ARTIST,"a1","МУР",fresh=1),Follow(FollowKind.ORGANIZER,"u1","Олена"))
        }
        val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        assertEquals(3,app.state.value.library.newFollowEvents)
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals(2,presenter.state.value.newFollowEvents)

        follows.failSeen=true
        app.followsSeen()
        assertEquals(0,app.state.value.library.newFollowEvents,"gone at once")
        advanceTimeBy(300); runCurrent()
        assertEquals(3,app.state.value.library.newFollowEvents,"the server did not hear: still new")

        follows.failSeen=false
        app.followsSeen(); advanceTimeBy(300); runCurrent()
        assertEquals(listOf("seen"),follows.calls)
        assertEquals(0,app.state.value.library.newFollowEvents)
        runCurrent()
        assertEquals(0,presenter.state.value.newFollowEvents)
        app.followsSeen(); advanceTimeBy(300); runCurrent()
        assertEquals(listOf("seen"),follows.calls)
        app.close()
    }

    @Test fun appleSignInSavesTheNameAndConfirmsTheAgeFromConsent()=runTest {
        val auth=Auth().apply { session.value=null; idTokenUser="user" }
        safety=Safety(AccountFacts(null))
        profiles.mine=profiles.mine.copy(name=ProfileRules.DEFAULT_NAME)
        val app=app(Events(),backgroundScope,auth); runCurrent(); advanceTimeBy(101); runCurrent()
        app.signInWithIdToken(IdProvider.APPLE,"apple-token","  Олена Коваль "); advanceTimeBy(1000); runCurrent()
        val session=app.state.value.session
        assertEquals("user",session.userId)
        assertTrue(session.passwordless); assertTrue(session.viaApple)
        assertFalse(session.askBirthDate,"the consent line under the buttons confirms the age")
        assertEquals(1,safety.adultConfirmations)
        assertNotEquals(AppNotice.Told(AppMessage.AGE_CONFIRMED),app.state.value.notice,"no «age confirmed» toast")
            assertNotEquals(AppNotice.Told(AppMessage.SIGNED_IN),app.state.value.notice,"the sign-in sheet shows «Готово» itself, no toast")
        assertEquals("Олена Коваль",profiles.mine.name)
        app.close()
    }

    @Test fun appleNameDoesNotReplaceAChosenName()=runTest {
        val auth=Auth().apply { session.value=null; idTokenUser="user" }
        val app=app(Events(),backgroundScope,auth); runCurrent(); advanceTimeBy(101); runCurrent()
        app.signInWithIdToken(IdProvider.APPLE,"apple-token","Олена Коваль"); advanceTimeBy(1000); runCurrent()
        assertEquals("Я",profiles.mine.name)
        app.close()
    }

    @Test fun googleSignInOfAnAdultAccountDoesNotAskTheAge()=runTest {
        val auth=Auth().apply { session.value=null; idTokenUser="user" }
        val app=app(Events(),backgroundScope,auth); runCurrent(); advanceTimeBy(101); runCurrent()
        app.signInWithIdToken(IdProvider.GOOGLE,"google-token",null); advanceTimeBy(1000); runCurrent()
        assertEquals("user",app.state.value.session.userId)
        assertFalse(app.state.value.session.askBirthDate)
        assertFalse(app.state.value.session.viaApple)
        assertEquals("Я",profiles.mine.name)
        app.close()
    }

    @Test fun passwordlessAccountIsDeletedWithoutAPassword()=runTest {
        val auth=Auth().apply { session.value=null; currentPassword="password123" }
        val app=app(Events(),backgroundScope,auth); runCurrent(); advanceTimeBy(101); runCurrent()
        app.signInWithIdToken(IdProvider.APPLE,"apple-token"); advanceTimeBy(1000); runCurrent()
        app.deleteAccount(null,"apple-code"); advanceTimeBy(1000); runCurrent()
        assertNull(app.state.value.session.userId)
        assertEquals("apple-code",auth.deletedWithAppleCode)
        assertNull(auth.deletedWithPassword)
        assertEquals(AppNotice.Told(AppMessage.ACCOUNT_DELETED),app.state.value.notice)
        app.close()
    }

    @Test fun restoredAppleSessionStaysPasswordless()=runTest {
        val auth=Auth().apply { session.value=UserSession("user","token","refresh",9999999999,setOf("apple")) }
        val app=app(Events(),backgroundScope,auth); runCurrent(); advanceTimeBy(101); runCurrent()
        assertTrue(app.state.value.session.passwordless,"restored before any sign-in in this run")
        assertTrue(app.state.value.session.viaApple)
        auth.session.value=UserSession("user","token2","refresh",9999999999,setOf("apple","email")); runCurrent()
        assertFalse(app.state.value.session.passwordless)
        app.close()
    }

    @Test fun passwordAccountStillNeedsItsPasswordToBeDeleted()=runTest {
        val auth=Auth().apply { currentPassword="password123" }
        val app=app(Events(),backgroundScope,auth); runCurrent(); advanceTimeBy(101); runCurrent()
        app.deleteAccount(null,null); advanceTimeBy(1000); runCurrent()
        assertEquals(AppNotice.Failed(AppError.InvalidCredentials),app.state.value.notice)
        assertEquals("user",app.state.value.session.userId)
        app.deleteAccount("password123",null); advanceTimeBy(1000); runCurrent()
        assertNull(app.state.value.session.userId)
        assertEquals("password123",auth.deletedWithPassword,"сервер теж звіряє пароль")
        app.close()
    }

    @Test fun goodRatingIsAMomentToAskForAStoreReview()=runTest {
        val events=Events().apply { mine=listOf(event("a",EventCategory.MUSIC,"2020-01-01T18:00:00Z")) }
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.rateEvent("a",3); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.reviewMoment,"a so-so evening is not the moment")
        app.rateEvent("a",4); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.reviewMoment)
        app.reviewMomentHandled(prompted = false)
        assertFalse(app.state.value.reviewMoment)
        app.close()
    }

    @Test fun saveOrJoinOnASecondDayIsAMomentToAskForAStoreReview()=runTest {
        val events=Events(); events.results=listOf(event("e",EventCategory.GAMES,"2090-01-05T19:00:00Z"),event("f",EventCategory.MUSIC,"2090-01-06T19:00:00Z"),event("g",EventCategory.MUSIC,"2090-01-07T19:00:00Z"))
        val days=object:SeenRequestStore { val keys=mutableSetOf<String>(); override fun seen()=keys.toSet(); override fun markSeen(keys:Set<String>) { this.keys+=keys } }
        val app=app(events,backgroundScope,goodDays=days); runCurrent(); advanceTimeBy(1000); runCurrent()
        app.toggleSaved("e"); runCurrent()
        app.joinEvent("f"); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.reviewMoment,"the first day is not the moment, however busy")
        assertEquals(1,days.keys.size)
        days.keys+="2000-01-01"
        app.toggleSaved("g"); runCurrent()
        assertTrue(app.state.value.reviewMoment)
        app.reviewMomentHandled(prompted = false)
        app.joinEvent("f"); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.reviewMoment,"each later moment goes to the platform, which asks once per version")
        app.close()
    }

    @Test fun ratingCanFollowTheOrganizerAndAFailedFollowDoesNotSpoilTheRating()=runTest {
        val events=Events().apply { mine=listOf(event("a",EventCategory.MUSIC,"2020-01-01T18:00:00Z")) }
        val follows=FollowsFake(); val app=app(events,backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        app.rateEvent("a",5,null,emptyList(),true); runCurrent()
        assertEquals(AppNotice.Told(AppMessage.RATING_SENT),app.state.value.notice,"the rating is confirmed before the follow request is done")
        assertTrue(follows.calls.isEmpty())
        advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("a"),events.rated)
        assertEquals(listOf("follow organizer organizer"),follows.calls)
        assertTrue(app.state.value.isFollowing(FollowKind.ORGANIZER,"organizer"))
        assertEquals(AppNotice.Told(AppMessage.RATING_SENT),app.state.value.notice)

        app.rateEvent("a",4,null,emptyList(),null); advanceTimeBy(1000); runCurrent()
        assertEquals(1,follows.calls.size,"no switch, no change")
        app.rateEvent("a",4,null,emptyList(),false); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.isFollowing(FollowKind.ORGANIZER,"organizer"))

        follows.failFollow=true
        app.rateEvent("a",5,null,emptyList(),true); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("a","a","a","a"),events.rated,"the rating went out anyway")
        assertEquals(AppNotice.Told(AppMessage.RATING_SENT),app.state.value.notice,"and the person is not told off")
        assertFalse(app.state.value.isFollowing(FollowKind.ORGANIZER,"organizer"))
        app.close()
    }

    private val berezhko=ArtistHit("a1","Андрій Бережко",ArtistKind.PERSON,23)

    @Test fun searchFindsArtistsFromTwoCharacters()=runTest {
        val events=Events(); events.artists=listOf(berezhko)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setSearchText("б"); advanceTimeBy(1000); runCurrent()
        assertEquals(emptyList(),events.artistQueries,"one character is not searched")
        app.setSearchText("бер"); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("a1"),app.state.value.map.artists.map { it.id })
        assertEquals("бер" to HomeLocation.Kyiv.city,events.artistQueries.last(),"scoped to the chosen city")
        app.setSearchText(""); runCurrent()
        assertEquals(emptyList(),app.state.value.map.artists)

        app.setHomeSearchText("бер"); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("a1"),app.state.value.home.artists.map { it.id })
        app.setHomeSearchEverywhere(true); advanceTimeBy(1000); runCurrent()
        assertNull(events.artistQueries.last().second,"everywhere means every city")
        app.cancelHomeSearch(); runCurrent()
        assertEquals(emptyList(),app.state.value.home.artists)
        app.close()
    }

    @Test fun thePickerSearchesArtistsAcrossTheCountry()=runTest {
        val events=Events(); events.artists=listOf(berezhko)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.searchArtists("б"); advanceTimeBy(1000); runCurrent()
        assertNull(app.state.value.artistMatches,"one character is not searched")
        app.searchArtists("бер"); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("a1"),app.state.value.artistMatches?.map { it.artistId })
        assertEquals("бер" to null,events.artistQueries.last(),"not only the city")
        app.searchArtists(""); runCurrent()
        assertNull(app.state.value.artistMatches)
        app.searchArtists("бер"); advanceTimeBy(1000); runCurrent()
        app.loadPopularArtists(everywhere = true); runCurrent()
        assertNull(app.state.value.artistMatches,"a new opening starts without old matches")
        app.close()
    }

    @Test fun anArtistScreenLoadsItsEventsAndLearnsItsName()=runTest {
        val events=Events()
        val a=listed("a","2090-12-22T18:00:00Z").copy(artists=listOf(Artist("a1","Андрій Бережко",ArtistKind.PERSON,ArtistRole.HEADLINER)))
        events.ofArtist=mapOf("a1" to listOf(a))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openArtist("a1","Андрій Бережко",ArtistKind.PERSON)
        assertEquals(ArtistState("a1","Андрій Бережко",ArtistKind.PERSON),app.state.value.artist,"shown before the events arrive")
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("a"),app.state.value.artist!!.events.map { it.id })
        assertFalse(app.state.value.artist!!.loading)

        app.closeArtist(); assertNull(app.state.value.artist)
        app.openArtist("a1"); advanceTimeBy(100); runCurrent()
        assertEquals("Андрій Бережко",app.state.value.artist!!.name,"a push carries only the id")
        assertEquals(ArtistKind.PERSON,app.state.value.artist!!.kind)

        events.failArtistEvents=true
        app.openArtist("a1"); advanceTimeBy(100); runCurrent()
        assertFalse(app.state.value.artist!!.loading)
        assertEquals(AppNotice.Failed(AppError.Network),app.state.value.notice)
        app.close()
    }

    @Test fun anArtistScreenFoldsARunIntoOneCard()=runTest {
        val events=Events()
        fun show(id:String,day:Int)=listed(id,"2090-12-${day}T18:30:00Z").copy(title="Грай Марку")
        events.ofArtist=mapOf("a1" to listOf(show("s1",19),show("s2",20),show("s3",21),listed("other","2090-12-22T18:00:00Z")))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openArtist("a1"); advanceTimeBy(100); runCurrent()
        val shown=app.state.value.artist!!.events
        assertEquals(listOf("s1","other"),shown.map { it.id })
        assertEquals(listOf("s1","s2","s3"),shown.first().sessions.map { it.id })
        app.close()
    }

    @Test fun anArtistCanBeFollowed()=runTest {
        val follows=FollowsFake(); val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setFollowing(FollowKind.ARTIST,"a1","Андрій Бережко",true); runCurrent()
        assertTrue(app.state.value.isFollowing(FollowKind.ARTIST,"a1"))
        advanceTimeBy(300); runCurrent()
        assertEquals(listOf("follow artist a1"),follows.calls)
        assertTrue(app.state.value.isFollowing(FollowKind.ARTIST,"a1"))
        app.setFollowing(FollowKind.ARTIST,"a1","",false); advanceTimeBy(300); runCurrent()
        assertFalse(app.state.value.isFollowing(FollowKind.ARTIST,"a1"))
        app.close()
    }

    @Test fun openingAPlaceFromAPushFocusesItsStack()=runTest {
        val events=Events()
        val all=listOf(listed("c","2090-12-24T18:00:00Z"),listed("a","2090-12-22T18:00:00Z"))
        events.results=all; events.atPlace=mapOf("p1" to all.sortedBy { it.startsAt })
        val app=app(events,backgroundScope,follows=FollowsFake()); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openPlace("p1"); advanceTimeBy(1000); runCurrent()
        val focus=app.state.value.map.placeFocus!!
        assertEquals("p1",focus.place.id)
        assertEquals("Малевич",focus.place.name)
        assertEquals(listOf("a","c"),focus.eventIds)
        assertEquals(1,events.placeEventCalls,"the place came from its events")

        val follows=FollowsFake().apply { list=listOf(Follow(FollowKind.PLACE,"p2","Клуб","Київ","Хрещатик",50.44,30.5,upcoming=1)) }
        val known=app(events,backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        known.openPlace("p2"); advanceTimeBy(1000); runCurrent()
        assertEquals("Клуб",known.state.value.map.placeFocus?.place?.name)
        assertEquals(1,events.placeEventCalls,"a followed place needs no request")

        known.openPlace("gone"); advanceTimeBy(1000); runCurrent()
        assertEquals(AppNotice.Failed(AppError.EventUnavailable),known.state.value.notice)
        app.close(); known.close()
    }

    @Test fun aDeepLinkedListingGetsItsPlaceFromItsCard()=runTest {
        val events=Events(); val opened=listed("z","2090-12-23T18:00:00Z")
        events.detailsById=mapOf("z" to opened.copy(listing=opened.listing!!.copy(placeId=null,placeName=null)))
        events.offFeedCards=listOf(opened)
        events.atPlace=mapOf("p1" to listOf(opened))
        val app=app(events,backgroundScope,follows=FollowsFake()); runCurrent(); advanceTimeBy(101); runCurrent()
        assertNull(app.state.value.cards["z"],"nothing in the feed")

        app.openEvent("z"); advanceTimeBy(1000); runCurrent()
        val detail=app.state.value.detail.event!!
        assertEquals("p1",detail.placeId)
        assertEquals("Малевич",detail.placeLabel)
        assertTrue(FollowRules.canFollowPlace(detail))
        assertEquals(listOf("p1"),app.state.value.detail.placeEvents?.let { listOf(it.placeId) },"and the venue's events follow from it")
        app.close()
    }

    @Test fun detailsTakeTheirArtistsFromTheCard()=runTest {
        val events=Events(); val cast=listOf(Artist("a1","Андрій Бережко",ArtistKind.PERSON,ArtistRole.HEADLINER))
        val card=listed("z","2090-12-23T18:00:00Z").copy(artists=cast)
        events.detailsById=mapOf("z" to card.copy(artists=emptyList(),listing=card.listing!!.copy(placeId=null,placeName=null)))
        events.offFeedCards=listOf(card)
        val app=app(events,backgroundScope,follows=FollowsFake()); runCurrent(); advanceTimeBy(101); runCurrent()
        app.openEvent("z"); advanceTimeBy(1000); runCurrent()
        assertEquals(cast,app.state.value.detail.event!!.artists)
        app.close()
    }

    @Test fun theStackKnowsItsPlaceOnlyForListings() {
        val state=AppState(cards=listOf(listed("a","2090-12-22T18:00:00Z"),event("room",EventCategory.SOCIAL,"2090-12-23T18:00:00Z")).associateBy { it.id })
        assertEquals(PlaceRef("p1","Малевич"),state.placeOfStack(listOf("room","a")))
        assertNull(state.placeOfStack(listOf("room")),"community events have no place")
        assertNull(state.placeOfStack(listOf("not loaded yet")))
    }

    @Test fun pushOpenedIsCountedWithItsReason()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val app=app(Events(),backgroundScope); runCurrent()
            app.pushOpened("place")
            assertEquals(listOf("push_open" to mapOf("reason" to "place")),tracked.filter { it.first=="push_open" })
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun aCollectionLoadsItsDayCardsAndTellsWhereItWasOpenedAndSavedFrom()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events()
            // 2090-03-04 — субота. Кожна у своєму місці: схожі назви поруч індекс зливає в сеанси.
            val saturday=(1..2).map { listed("sat$it","2090-03-04T1${it}:00:00Z",placeId="p$it").copy(latitude=50.0+it*0.01) }
            events.results=saturday+listed("sun","2090-03-05T12:00:00Z",placeId="p9").copy(latitude=50.2)
            events.inlineCards=0
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
            val wednesday=object:Clock { override fun now()=Instant.parse("2090-03-01T12:00:00Z") }
            val presenter=CollectionPresenter(app,DigestPeriod.WEEKEND,"push",backgroundScope,StandardTestDispatcher(testScheduler),wednesday)
            runCurrent(); advanceTimeBy(1000); runCurrent()
            val view=presenter.state.value
            assertEquals(3,view.count)
            assertEquals(listOf(2,1),view.days.map { it.count })
            assertEquals(listOf("sat1","sat2"),view.rows.map { it.event.id },"картки вибраного дня їдуть самі")
            presenter.selectDay(view.days[1].start); runCurrent(); advanceTimeBy(1000); runCurrent()
            assertEquals(listOf("sun"),presenter.state.value.rows.map { it.event.id })
            presenter.toggleSaved("sun"); runCurrent()
            assertEquals(1,presenter.state.value.saved)
            assertEquals(listOf(mapOf("kind" to "weekend","from" to "push","count" to "3","personal" to "false")),
                tracked.filter { it.first=="collection_view" }.map { it.second })
            assertEquals("collection",tracked.single { it.first=="save" }.second["from"])
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    /** Набір сервера: [set] — відповідь, [gate] — доки вона в дорозі. */
    private class Sets(val set:DigestSet?,val gate:CompletableDeferred<Unit>?=null): PushTokens {
        override suspend fun register(token:String,platform:PushPlatform) {}
        override suspend fun unregister(token:String,accessToken:String?) {}
        override suspend fun release(token:String,userId:String) {}
        override suspend fun touchDevice(token:String,platform:PushPlatform,city:String?,interests:List<String>,slots:List<String>,bells:List<Int>,quiet:Boolean)=true
        override suspend fun forgetDevice(token:String) {}
        override suspend fun digestSet(id:String):DigestSet? { gate?.await(); return set }
    }

    @Test fun aServerDigestOpensItsOwnSetAndWaitsForIt()=runTest {
        val events=Events()
        events.results=(1..4).map { listed("sat$it","2090-03-04T1${it}:00:00Z",placeId="p$it").copy(latitude=50.0+it*0.01) }
        val gate=CompletableDeferred<Unit>()
        val app=testApp(events,backgroundScope,push=Sets(DigestSet(DigestPeriod.WEEKEND,DigestAngle.RARE,EventCategory.MUSIC,"sat3",listOf("sat2","sat3")),gate))
        runCurrent(); advanceTimeBy(1000); runCurrent()
        val wednesday=object:Clock { override fun now()=Instant.parse("2090-03-01T12:00:00Z") }
        fun open(app:PoruchApp)=CollectionPresenter(app,DigestPeriod.WEEKEND,"push",backgroundScope,StandardTestDispatcher(testScheduler),wednesday,"set")
        val presenter=open(app)
        runCurrent(); advanceTimeBy(1000); runCurrent()
        assertFalse(presenter.state.value.ready,"доки набір у дорозі, число було б не те, що в пуші")
        gate.complete(Unit); runCurrent(); advanceTimeBy(1000); runCurrent()
        val view=presenter.state.value
        assertTrue(view.ready)
        assertEquals(2,view.count)
        assertEquals(DigestAngle.RARE to EventCategory.MUSIC,view.angle to view.genre)
        assertEquals("Музика в Києві",view.placed("Музика"))
        assertEquals("Спорт у Києві",view.placed("Спорт"),"після приголосного — «у», як у пуші")
        assertEquals("Спорт в Одесі",view.copy(where="в Одесі").placed("Спорт"))
        assertTrue(view.dated,"дві події стрічки днів не варті")
        assertEquals("sat3",view.lead?.event?.id)
        assertEquals(listOf("sat2"),view.rows.map { it.event.id })

        val gone=testApp(events,backgroundScope,push=Sets(null)); runCurrent(); advanceTimeBy(1000); runCurrent()
        val usual=open(gone); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(usual.state.value.ready)
        assertNull(usual.state.value.angle)
        assertEquals(4,usual.state.value.count,"набору нема — звичайна «Підбірка»")
        assertEquals(3,usual.state.value.rows.size,"день один, стрічки нема: головна — лише вгорі")
        app.close()
    }

    @Test fun thePhoneDropsItsDigestOnceTheServerTookOver()=runTest {
        val plans=mutableListOf<List<WeekendDigest>>()
        val scheduler=object:ReminderScheduler {
            override fun replace(reminders:List<EventReminder>) {}
            override fun replaceDigests(digests:List<WeekendDigest>) { plans+=digests }
        }
        val events=Events()
        val now=Clock.System.now()
        events.results=(1..60).map { listed("e$it",(now+(it*12).hours).toString(),placeId="p$it").copy(latitude=50.0+it*0.01) }
        val devices=object:DeviceTouchStore {
            var value:DeviceTouch?=null
            override fun last()=value
            override fun save(touch:DeviceTouch?) { value=touch }
        }
        val app=testApp(events,backgroundScope,push=Sets(null),reminder=scheduler,devices=devices)
        runCurrent(); advanceTimeBy(2000); runCurrent()
        assertTrue(plans.last().isNotEmpty(),"доти планує телефон")
        app.pushTokenChanged("t",PushPlatform.IOS); app.notificationsAllowed(true); runCurrent(); advanceTimeBy(2000); runCurrent()
        assertTrue(app.state.value.digestServed)
        assertTrue(plans.last().isEmpty(),"два дайджести поспіль не приходять")
        val again=testApp(events,backgroundScope,push=Sets(null),reminder=scheduler,devices=devices)
        assertTrue(again.state.value.digestServed,"після перезапуску — одразу, без зайвого плану")
        app.close()
    }

    @Test fun aSavedEventIsRemindedOnceEvenWhenTheAppOpensAfterTheEvening()=runTest {
        val now=Clock.System.now()
        // За пʼять годин «напередодні о 18:00» завжди вже минуло, за чотири дні — завжди попереду.
        val events=Events().apply { results=listOf(listed("soon",(now+5.hours).toString()),listed("later",(now+4.days).toString())) }
        fun open(store:Reminders,tickets:List<WalletTicket> = emptyList()):List<EventReminder> {
            var plan=emptyList<EventReminder>()
            val scheduler=object:ReminderScheduler {
                override fun replace(reminders:List<EventReminder>) { plan=reminders }
                override fun replaceDigests(digests:List<WeekendDigest>) {}
            }
            testApp(events,backgroundScope,Auth().apply { session.value=null },reminders=store,guestSaves=GuestSaves(listOf("soon","later")),tickets=Tickets(tickets),reminder=scheduler)
            runCurrent(); advanceTimeBy(2000); runCurrent()
            return plan
        }
        val fresh=Reminders(on=true)
        val first=open(fresh)
        assertEquals(listOf("soon","later"),first.map { it.eventId },"зберегли запізно для вечора — за годину")
        assertNull(first.first().tomorrowAt); assertNotNull(first.last().tomorrowAt)
        assertEquals(setOf("later"),fresh.evening.keys)

        val fired=(now-1.hours).toEpochMilliseconds()
        val told=Reminders(on=true).apply { evening=mapOf("soon" to fired) }
        assertEquals(listOf("later"),open(told).map { it.eventId },"про цю вже нагадали ввечері")
        assertEquals(fired,told.evening["soon"],"памʼятаємо до самої події"); assertTrue("later" in told.evening)

        val ticket=WalletTicket("t1","t1.pdf",TicketKind.PDF,"soon",startsAt=(now+5.hours).toString(),timeZone="Europe/Kyiv",eventId="soon",addedAt=now.toString())
        assertEquals(listOf("ticket:t1","later"),open(Reminders(on=true),listOf(ticket)).map { it.eventId },"за годину нагадає сам квиток")
    }

    @Test fun homePresenterDerivesFeedOncePerInputChange()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        events.results=(1..12).map {
            event("e$it",if(it%2==0) EventCategory.MUSIC else EventCategory.SPORT,soon).copy(gathering=null,listing=Listing("Karabas"))
        }
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        val first=presenter.state.value
        assertTrue(first.feed.isNotEmpty())
        val known=events.results.map { it.id }.toSet()
        assertTrue(first.feed.all { it.event.id in known })
        app.setRemindersEnabled(true); runCurrent()
        assertSame(first,presenter.state.value)
        val chip=first.chips.first { it.kind==FeedFilterKind.CATEGORY }
        presenter.selectFeedFilter(chip); runCurrent()
        val filtered=presenter.state.value
        assertEquals(first.feed.take(HomeRules.HERO_COUNT),filtered.feed.take(HomeRules.HERO_COUNT))
        assertTrue(filtered.feed.drop(HomeRules.HERO_COUNT).isNotEmpty())
        assertTrue(filtered.feed.drop(HomeRules.HERO_COUNT).all { it.event.category==chip.category })
        assertEquals(chip,filtered.feedFilter)
        presenter.selectFeedFilter(chip); runCurrent()
        assertEquals(FeedFilter(),presenter.state.value.feedFilter)
        assertEquals(first.feed,presenter.state.value.feed)
        app.close()
    }
    @Test fun thePeopleWorldListsEveryRoomItCounts()=runTest {
        val events=Events()
        events.results=listOf(event("games",EventCategory.GAMES,"2090-03-01T19:00:00Z"),event("sport",EventCategory.SPORT,"2090-03-02T19:00:00Z"))
        val app=app(events,backgroundScope); runCurrent()
        app.saveTaste(listOf(EventCategory.MUSIC),emptyList(),Crowd.ANY); runCurrent(); advanceTimeBy(1000); runCurrent()
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        val view=presenter.state.value
        assertEquals(setOf("games","sport"),view.people.map { it.event.id }.toSet(),"rooms outside the interests are still the city's rooms")
        assertTrue(view.openRooms>=view.people.size)
        app.close()
    }

    @Test fun aMoodOpensItsRailWhichGrowsFromItsEdgeUntilEveryPostIsShown()=runTest {
        val events=Events()
        // Кожен у своєму місці: схожі назви поруч індекс зливає в сеанси однієї події.
        val posts=(1..60).map {
            listed("post$it",(Instant.parse("2090-03-01T10:00:00Z")+it.hours).toString(),placeId="p$it").copy(latitude=50.0+it*0.01)
        }
        events.results=posts
        events.inlineCards=0
        events.indexed={ it.copy(source=EventIndexEntry.ORGANIZER_SOURCE) }
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        val soonest=posts.map { it.id }
        val first=presenter.state.value
        assertEquals(60,first.postCount)
        assertTrue(first.posts.isEmpty(),"no rail until a mood is open")
        val tile=first.postMoods.single()
        assertEquals(PostMood.LISTEN,tile.mood)
        assertEquals(60,tile.count)
        assertEquals(soonest.take(3),tile.fan.map { it.id })
        assertEquals(soonest.drop(HomeRules.POSTS_PAGE),first.nextPosts,"the tiles ask for the rest of the city's cards")
        presenter.selectPostMood(PostMood.LISTEN); runCurrent()
        val open=presenter.state.value
        assertTrue(open.posts.size in HomeRules.POSTS_PAGE until 60,"the first load brings a page, not the whole city: ${open.posts.size}")
        assertEquals(soonest.take(open.posts.size),open.posts.map { it.id })
        assertEquals(soonest.drop(open.posts.size).take(HomeRules.POSTS_PAGE),open.nextPosts)
        repeat(3) { presenter.state.value.nextPosts.takeIf { it.isNotEmpty() }?.let { app.loadCards(it); runCurrent(); advanceTimeBy(1000); runCurrent() } }
        assertEquals(soonest,presenter.state.value.posts.map { it.id })
        assertTrue(presenter.state.value.nextPosts.isEmpty())
        app.close()
    }

    @Test fun moodTilesShowTheirFanAndPricesAndOpenTheirOwnRail()=runTest {
        val events=Events()
        val posts=(1..30).map {
            val post=listed("post$it",(Instant.parse("2090-03-01T10:00:00Z")+it.hours).toString(),placeId="p$it")
                .copy(latitude=50.0+it*0.01,category=if(it==30) EventCategory.FOOD else EventCategory.MUSIC)
            post.copy(listing=post.listing?.copy(priceMin=if(it==30) null else 100.0+it,isFree=it==30))
        }
        events.results=posts
        events.inlineCards=0
        events.indexed={ it.copy(source=EventIndexEntry.ORGANIZER_SOURCE) }
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        val all=presenter.state.value
        assertEquals(listOf(PostMood.LISTEN,PostMood.TASTE),all.postMoods.map { it.mood },"the bigger mood first")
        assertEquals(29,all.postMoods[0].count)
        assertEquals(101.0,all.postMoods[0].priceFrom)
        assertFalse(all.postMoods[0].free)
        assertTrue(all.postMoods[1].free)
        presenter.selectPostMood(PostMood.TASTE); runCurrent()
        assertEquals(listOf("post30"),presenter.state.value.posts.map { it.id })
        assertEquals(30,presenter.state.value.postCount)
        presenter.selectPostMood(PostMood.TASTE); runCurrent()
        assertEquals(null,presenter.state.value.postMood)
        assertTrue(presenter.state.value.posts.isEmpty())
        app.close()
    }

    @Test fun theDayPanelLivesApartFromTheCityFeed()=runTest {
        val events=Events()
        val now=Clock.System.now()
        val zone=TimeZone.currentSystemDefault()
        val noon=now.toLocalDateTime(zone).date.plus(1,DateTimeUnit.DAY).atTime(12,0).toInstant(zone)
        val today=listed("today",(now-1.hours).toString()).copy(endsAt=(now+5.minutes).toString())
        val tomorrow=listed("tomorrow",noon.toString()).copy(endsAt=(noon+2.hours).toString())
        events.results=listOf(today,tomorrow)
        events.inlineCards=0
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        val first=presenter.state.value
        assertEquals(FeedFilter(FeedFilterKind.TODAY),first.daySelected)
        assertEquals(listOf("today"),first.day.map { it.event.id })
        assertEquals(1,first.dayCount)
        presenter.selectDay(FeedFilter(FeedFilterKind.TOMORROW)); runCurrent()
        val next=presenter.state.value
        assertEquals(listOf("tomorrow"),next.day.map { it.event.id })
        assertEquals(first.feed,next.feed,"чип дня стрічку міста не звужує")
        app.close()
    }
    @Test fun aPinnedEventStaysFirstInTheCityFeedWhenPeopleSeekCompany()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val listings=(1..6).map { event("e$it",EventCategory.MUSIC,soon).copy(gathering=null,listing=Listing("Karabas")) }
        events.results=listings+event("pin",EventCategory.MUSIC,(Clock.System.now()+3.days).toString()).copy(gathering=null,listing=Listing("Ottry"))
        // Як ORYA на prod: закріплена, і п'ятеро шукають компанію.
        events.indexed={ when(it.id) { "pin"->it.copy(pinned=true,tier=0,companyCount=5); "e2"->it.copy(companyCount=2); else->it } }
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        val screen=presenter.state.value
        assertEquals("pin",screen.feed.first().event.id)
        assertEquals(listOf("pin","e2"),screen.company.map { it.event.id },"«Від людей» — окремий світ: пін і там, і вгорі «Афіші»")
        app.close()
    }
    @Test fun followedEventsFromOtherCitiesStayOutOfTheCityFeed()=runTest {
        val soon=(Clock.System.now()+1.hours).toString()
        val lviv=listed("lviv",soon,placeId="p2").copy(city="Львів",latitude=49.84,longitude=24.03)
        val follows=FollowsFake().apply {
            list=listOf(Follow(FollowKind.PLACE,"p1","Малевич"),Follow(FollowKind.PLACE,"p2","Опера"))
            feed=listOf(listed("kyiv",soon),lviv)
        }
        val app=app(Events(),backgroundScope,follows=follows); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        val state=presenter.state.value
        assertEquals(listOf("kyiv","lviv"),state.followed.map { it.id })
        assertEquals(listOf("Малевич","Опера"),state.followNames)
        assertEquals(listOf("kyiv" to "Малевич"),state.feed.map { it.event.id to it.followName })
        app.close()
    }

    @Test fun detailPresenterDrivesTheScreen()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val room=event("r1",EventCategory.SOCIAL,soon)
        events.results=listOf(room); events.detailsById=mapOf("r1" to room)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=DetailPresenter(app,"r1",backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(200); runCurrent()
        val shown=presenter.state.value
        assertEquals("r1",shown.event?.id)
        assertFalse(shown.loading)
        assertEquals(DetailAction.JOIN,shown.action)
        assertEquals("r1",shown.sessionId)
        app.setDigestEnabled(false); runCurrent()
        assertSame(shown,presenter.state.value)
        presenter.release(keepSlot=false); runCurrent()
        assertNull(app.state.value.detail.event)
        app.close()
    }
    @Test fun theOrganizersDetailShowsSeatsQueueAndChat()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val mine=event("mine1",EventCategory.SOCIAL,soon).copy(gathering=Gathering("user","Я",8,8,false,outside=1))
        events.mine=listOf(mine); events.results=listOf(mine); events.detailsById=mapOf("mine1" to mine)
        events.queues=mapOf("mine1" to 2)
        events.unreadChats=listOf(ChatUnread("mine1","mine1",3,"m1","Денис","Я біля входу","2026-09-16T10:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        val presenter=DetailPresenter(app,"mine1",backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(200); runCurrent()
        val shown=presenter.state.value
        assertTrue(shown.organizer)
        assertEquals(SeatLayout.Dots(7,1,0,2),shown.seats)
        assertEquals("Я біля входу",shown.chatUnread?.lastBody)
        assertFalse(shown.canRepeat)
        presenter.release(keepSlot=false); runCurrent()
        app.close()
    }
    @Test fun aDroppedSessionReloadsAnEventNotShownYet()=runTest {
        val events=Events(); val auth=Auth()
        val linked=event("link1",EventCategory.SOCIAL,(Clock.System.now()+1.hours).toString())
        events.detailsById=mapOf("link1" to linked)
        val app=app(events,backgroundScope,auth); runCurrent(); advanceTimeBy(101); runCurrent()
        events.hangDetails=true
        val screen=DetailPresenter(app,"link1",backgroundScope,StandardTestDispatcher(testScheduler)); runCurrent()
        assertNull(screen.state.value.event)
        // Посилання на подію, а refresh-токен відкинуто: сеанс злітає, поки картка ще вантажиться.
        events.hangDetails=false
        auth.session.value=null; runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals("link1",screen.state.value.event?.id,"the guest sees the event, not «unavailable»")
        assertFalse(screen.state.value.loading)
        app.close()
    }
    @Test fun aLateReleaseOfTheSameEventKeepsTheNewScreen()=runTest {
        val events=Events()
        val room=event("r1",EventCategory.SOCIAL,(Clock.System.now()+1.hours).toString())
        events.results=listOf(room); events.detailsById=mapOf("r1" to room)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        // Кожному екрану свій scope, як на платформах: `release` скасовує свій, і спільний зупинив би й новий екран.
        fun screen()=DetailPresenter(app,"r1",CoroutineScope(backgroundScope.coroutineContext+Job(backgroundScope.coroutineContext[Job])),StandardTestDispatcher(testScheduler))
        val old=screen()
        runCurrent(); advanceTimeBy(200); runCurrent()
        val again=screen()
        runCurrent(); advanceTimeBy(200); runCurrent()
        old.release(keepSlot=false); runCurrent()
        assertEquals("r1",again.state.value.event?.id,"the new screen keeps its event")
        assertFalse(again.state.value.loading)
        again.release(keepSlot=false); runCurrent()
        assertNull(app.state.value.detail.event,"the last screen frees the slot")
        app.close()
    }
    @Test fun theSimilarRailOpensTheNextCardAndComesBackWithoutASecondView()=runTest {
        val tracked=mutableListOf<Map<String,String>>()
        PoruchAnalytics.sink={ name,params -> if (name=="event_view") tracked+=params }
        try {
            val events=Events()
            val tonight=Clock.System.now().toLocalDateTime(TimeZone.of("Europe/Kyiv")).date.plus(2,DateTimeUnit.DAY)
            fun at(hour:Int)=tonight.atTime(hour,0).toInstant(TimeZone.of("Europe/Kyiv")).toString()
            val rest=(1..9).map { event("m$it",EventCategory.MUSIC,at(if (it<5) 20 else 12)) }
            events.results=listOf(event("a",EventCategory.MUSIC,at(19)))+rest+event("art",EventCategory.ART,at(19))
            // Повний опис лише в деталях: на картці його нема, і саме він тримає висоту сторінки.
            events.detailsById=events.results.associate { it.id to it.copy(description="повний опис") }
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
            fun screen(id:String,from:String?=null)=DetailPresenter(app,id,CoroutineScope(backgroundScope.coroutineContext+Job(backgroundScope.coroutineContext[Job])),StandardTestDispatcher(testScheduler),from=from)
            app.selectEvent("a","map"); val first=screen("a"); runCurrent(); advanceTimeBy(500); runCurrent()
            val rail=first.state.value.similar!!
            assertEquals(SimilarKind.GENRE,rail.kind)
            assertEquals(listOf("m1","m2","m3","m4"),rail.cards.take(4).map { it.event.id })
            assertEquals(SimilarKind.EVENING,rail.cards.first().same)
            assertEquals(SimilarRules.LIMIT,rail.cards.size); assertEquals(10,rail.all)

            val next=screen("m1","similar"); runCurrent(); advanceTimeBy(500); runCurrent()
            assertTrue("a" in next.state.value.similar!!.cards.map { it.event.id })
            assertEquals(rail,first.state.value.similar,"рейка під верхнім екраном не міняється")
            assertEquals("повний опис",first.state.value.event?.description,"накрита картка лишається цілою")
            assertFalse(first.state.value.loading)
            events.hangDetails=true
            next.release(); runCurrent(); first.reopen(); runCurrent()
            assertEquals("a",app.state.value.detail.event?.id)
            assertEquals("повний опис",first.state.value.event?.description,"«назад» не чекає на мережу")
            events.hangDetails=false; app.openEvent("a"); runCurrent(); advanceTimeBy(500); runCurrent()
            assertEquals("a",first.state.value.event?.id)
            assertEquals(listOf("map","similar"),tracked.map { it["from"] })

            app.showGenreOnMap(EventCategory.MUSIC); runCurrent(); advanceTimeBy(500); runCurrent()
            assertEquals(EventCategory.MUSIC,app.state.value.map.category)
            assertEquals(rail.all,app.state.value.map.index.count { it.category==EventCategory.MUSIC },"«Усі N» — те саме число, що на мапі")
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }
    @Test fun aStaleScreenThatGrabsTheSlotHandsItBack()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val a=event("a",EventCategory.SOCIAL,soon); val b=event("b",EventCategory.GAMES,soon)
        events.results=listOf(a,b); events.detailsById=mapOf("a" to a,"b" to b)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        fun screen(id:String)=DetailPresenter(app,id,CoroutineScope(backgroundScope.coroutineContext+Job(backgroundScope.coroutineContext[Job])),StandardTestDispatcher(testScheduler))
        val old=screen("a"); runCurrent(); advanceTimeBy(200); runCurrent()
        app.selectEvent("b"); runCurrent()
        val fresh=screen("b"); runCurrent()
        old.reopen(); runCurrent()
        assertEquals("a",app.state.value.detail.event?.id,"the old screen grabbed the slot")
        old.release(keepSlot=false); runCurrent(); advanceTimeBy(200); runCurrent()
        assertEquals("b",fresh.state.value.event?.id,"the slot goes back to the screen that is still there")
        assertFalse(fresh.state.value.loading)
        fresh.release(keepSlot=false); runCurrent()
        assertNull(app.state.value.detail.event)
        app.close()
    }
    @Test fun aMergedEventOpensItsLiveTwin()=runTest {
        val events=Events()
        val start=(Clock.System.now()+30.hours).toString()
        val stale=listed("old",start); val live=listed("live",start)
        events.results=listOf(stale); events.detailsById=mapOf("old" to live)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val screen=DetailPresenter(app,"old",backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals("live",screen.state.value.event?.id)
        assertFalse(screen.state.value.loading)
        assertEquals("live",screen.sessionId,"actions go to the live event")
        screen.release(keepSlot=false); runCurrent()
        assertNull(app.state.value.detail.event,"releasing frees the live event's slot")
        app.close()
    }
    @Test fun anInviteToAMergedEventStillNamesTheInviter()=runTest {
        val events=Events()
        val start=(Clock.System.now()+30.hours).toString()
        val old="a1000000-0000-4000-8000-0000000000a1"; val live=listed("a1000000-0000-4000-8000-0000000000a2",start)
        events.results=listOf(listed(old,start)); events.detailsById=mapOf(old to live)
        events.invites=mapOf("AbCdEfGhIjKlMnOpQrSt_-" to (old to Inviter("Тарас",null)))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.eventLinkOpened("poriad-dev://event/$old?by=AbCdEfGhIjKlMnOpQrSt_-"); runCurrent()
        val screen=DetailPresenter(app,old,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(live.id,screen.state.value.event?.id)
        assertEquals(Inviter("Тарас",null),screen.state.value.inviter)
        app.close()
    }
    @Test fun anEventOpenedOfflineWaitsForTheNetwork()=runTest {
        val events=Events()
        val room=event("r1",EventCategory.SOCIAL,(Clock.System.now()+1.hours).toString())
        events.detailsById=mapOf("r1" to room)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.networkChanged(false); events.failDetails=true; events.detailsError=AppError.Network
        val screen=DetailPresenter(app,"r1",backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(screen.state.value.offline)
        assertNull(app.state.value.notice,"the screen says it; no banner on top")
        events.failDetails=false
        app.networkChanged(true); advanceTimeBy(1000); runCurrent()
        assertEquals("r1",screen.state.value.event?.id)
        assertFalse(screen.state.value.offline)

        events.failDetails=true; events.detailsError=AppError.ServiceUnavailable
        app.dismissEvent(); val other=DetailPresenter(app,"r1",backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(1000); runCurrent()
        assertFalse(other.state.value.offline,"a server failure is not «no connection»")
        app.close()
    }
    @Test fun myEventsShowTheCachedPlanOffline()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+30.hours).toString()
        val cached=event("c1",EventCategory.SOCIAL,soon); val fresh=event("f1",EventCategory.SOCIAL,soon)
        events.cachedMineValue=CachedMine(listOf(cached),listOf("c1"),emptyList())
        events.offlineMine=true; events.mine=listOf(fresh)
        val app=app(events,backgroundScope); app.networkChanged(false); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("c1"),app.state.value.library.myEvents.map { it.id },"the plan from the phone")
        assertTrue(app.state.value.library.offline)
        assertEquals(1,app.state.value.myEventsBoard(Clock.System.now()).savedAhead,"cached saved ids keep the «Збережені» tab")
        assertNull(app.state.value.notice,"the screen says it; no banner")
        events.offlineMine=false
        app.networkChanged(true); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("f1"),app.state.value.library.myEvents.map { it.id })
        assertFalse(app.state.value.library.offline)
        app.close()
    }
    @Test fun discoveryOfflineIsNotAServerFailure()=runTest {
        val events=Events()
        events.results=listOf(listed("a",(Clock.System.now()+30.hours).toString()))
        events.discoverError=AppError.Network
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.map.offline); assertTrue(app.state.value.home.offline)
        assertNull(app.state.value.notice)
        events.discoverError=null
        app.networkChanged(false); app.networkChanged(true); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.map.offline); assertFalse(app.state.value.home.offline)
        assertEquals(listOf("a"),app.state.value.home.index.map { it.id },"asked again when the network came back")
        events.discoverError=AppError.ServiceUnavailable; events.cachedResults=events.results
        app.refresh(); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.map.offline)
        assertFalse(app.state.value.map.outage,"є збережене — досить банера"); assertFalse(app.state.value.home.outage)
        assertEquals(AppNotice.Failed(AppError.ServiceUnavailable),app.state.value.notice)
        app.close()
    }
    @Test fun aServerFailureIsNotAnEmptyCity()=runTest {
        val events=Events()
        events.results=listOf(listed("a",(Clock.System.now()+30.hours).toString()))
        events.discoverError=AppError.ServiceUnavailable
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.map.outage); assertTrue(app.state.value.home.outage)
        assertNull(app.state.value.notice,"the screen says it; no banner on top")
        val home=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler)); runCurrent()
        assertTrue(home.state.value.outage)
        events.discoverError=null
        app.refresh(); advanceTimeBy(1000); runCurrent()
        assertFalse(app.state.value.map.outage); assertFalse(app.state.value.home.outage)
        assertEquals(listOf("a"),app.state.value.home.index.map { it.id })
        app.close()
    }
    @Test fun aSlowServerDoesNotHideTheSavedListing()=runTest {
        val events=Events(); events.discoverDelay=30_000
        val soon=(Clock.System.now()+30.hours).toString()
        events.cachedResults=listOf(listed("old",soon)); events.results=listOf(listed("new",soon))
        val app=app(events,backgroundScope); runCurrent()
        advanceTimeBy(DiscoveryRules.CACHE_PATIENCE_MS-1); runCurrent()
        assertTrue(app.state.value.home.index.isEmpty(),"швидка відповідь приходить одним оновленням")
        advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("old"),app.state.value.home.index.map { it.id }); assertEquals(listOf("old"),app.state.value.map.index.map { it.id })
        assertTrue(app.state.value.home.loaded); assertTrue(app.state.value.home.loading); assertTrue(app.state.value.map.loading)
        assertFalse(app.state.value.home.offline)
        advanceTimeBy(40_000); runCurrent()
        assertEquals(listOf("new"),app.state.value.home.index.map { it.id }); assertFalse(app.state.value.home.loading)
        app.close()
    }
    @Test fun chatOfflineWaitsForTheNetwork()=runTest {
        val events=Events()
        events.chatMessages=listOf(ChatMessage("m0","ev","host","Host",null,"Привіт","2026-09-16T09:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        events.offlineChat=true; app.networkChanged(false)
        app.openChat("ev"); runCurrent(); advanceTimeBy(100); runCurrent()
        assertTrue(app.state.value.chat!!.offline); assertFalse(app.state.value.chat!!.loading)
        assertNull(app.state.value.notice)
        events.offlineChat=false
        app.networkChanged(true); advanceTimeBy(100); runCurrent()
        assertEquals(listOf("m0"),app.state.value.chat!!.messages.map { it.id },"read at once, not on the next poll")
        assertFalse(app.state.value.chat!!.offline)
        app.closeChat("ev"); app.close()
    }
    @Test fun detailsComeBackWithTheNetwork()=runTest {
        val events=Events()
        val room=event("r1",EventCategory.SOCIAL,(Clock.System.now()+1.hours).toString())
        events.results=listOf(room); events.detailsById=mapOf("r1" to room)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.networkChanged(true); runCurrent()
        app.openEvent("r1"); advanceTimeBy(1000); runCurrent()
        assertEquals(1,events.detailsCalls,"the first word that the network is there asks nothing")

        app.networkChanged(false); events.hangDetails=true
        app.openEvent("r1"); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.detail.loading,"stuck on a dead connection")
        events.hangDetails=false
        app.networkChanged(true); advanceTimeBy(1000); runCurrent()
        assertEquals(3,events.detailsCalls,"the stuck request is replaced")
        assertFalse(app.state.value.detail.loading)

        app.networkChanged(false); events.failDetails=true
        app.openEvent("r1"); advanceTimeBy(1000); runCurrent()
        events.failDetails=false
        app.networkChanged(true); advanceTimeBy(1000); runCurrent()
        assertEquals(5,events.detailsCalls,"failed details are asked again")

        app.networkChanged(false); app.networkChanged(true); advanceTimeBy(1000); runCurrent()
        assertEquals(5,events.detailsCalls,"loaded details are not")
        app.close()
    }
    @Test fun anOpenDetailReloadsAfterTheAccountChanges()=runTest {
        val events=Events(); val auth=Auth()
        val room=event("r1",EventCategory.SOCIAL,(Clock.System.now()+1.hours).toString())
        events.results=listOf(room); events.detailsById=mapOf("r1" to room)
        val app=app(events,backgroundScope,auth); runCurrent(); advanceTimeBy(101); runCurrent()
        val screen=DetailPresenter(app,"r1",backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(200); runCurrent()
        assertEquals("r1",screen.state.value.event?.id)
        auth.session.value=null; runCurrent(); advanceTimeBy(200); runCurrent()
        assertEquals("r1",screen.state.value.event?.id,"the screen asks for its event again")
        assertFalse(screen.state.value.loading)
        app.close()
    }
    @Test fun anOrganizerMovesACompanionWithinTheGrid()=runTest {
        val events=Events()
        val parentStart=(Clock.System.now()+30.hours).toString()
        val meet=(Clock.System.now()+30.hours-kotlin.time.Duration.parse("30m")).toString()
        val companion=event("cb",EventCategory.MUSIC,meet).let {
            it.copy(gathering=it.gathering!!.copy(organizerId="user",companionOf=CompanionParent("p","Концерт",parentStart),
                pendingMeet=PendingMeet(parentStart,(Clock.System.now()+2.hours).toString())))
        }
        events.results=listOf(companion); events.detailsById=mapOf("cb" to companion)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=DetailPresenter(app,"cb",backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(200); runCurrent()
        assertTrue(presenter.state.value.canMoveMeet)
        assertEquals(parentStart,presenter.state.value.pendingMeet?.proposedAt)

        app.moveCompanion("cb",(Clock.System.now()+30.hours-kotlin.time.Duration.parse("20m")).toString()); runCurrent()
        assertTrue(events.companionsMoved.isEmpty(),"off the grid: refused before the network")
        val grid=CompanionRules.meetTimes(parentStart,Clock.System.now()).first()
        app.moveCompanion("cb",grid); advanceTimeBy(1000); runCurrent()
        assertEquals(listOf("cb" to grid),events.companionsMoved)
        assertEquals(AppNotice.Told(AppMessage.CHANGES_SAVED),app.state.value.notice)

        val member=companion.copy(gathering=companion.gathering!!.copy(organizerId="other"))
        events.detailsById=mapOf("cb" to member); app.reloadEvent("cb"); runCurrent(); advanceTimeBy(200); runCurrent()
        assertFalse(presenter.state.value.canMoveMeet,"a member sees the question, not the buttons")
        assertNotNull(presenter.state.value.pendingMeet)
        app.close()
    }

    @Test fun listingStateAndTheRemindPrompt()=runTest {
        reminders.on=true
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events()
            val soon=(Clock.System.now()+72.hours).toString()
            fun afisha(id:String,state:ListingState,startsAt:String=soon)=listed(id,startsAt).let {
                it.copy(listing=it.listing!!.copy(canonicalUrl="https://concert.ua/$id",state=state,checkedAt=Clock.System.now().toString()))
            }
            val concert=afisha("c",ListingState.SCHEDULED); val gone=afisha("x",ListingState.CANCELLED)
            val other=afisha("d",ListingState.SCHEDULED); val tonight=afisha("n",ListingState.SCHEDULED,(Clock.System.now()+1.hours).toString())
            events.results=listOf(concert,gone,other,tonight); events.detailsById=mapOf("c" to concert,"x" to gone,"d" to other,"n" to tonight)
            val asked=object:SeenRequestStore { val keys=mutableSetOf<String>(); override fun seen()=keys.toSet(); override fun markSeen(keys:Set<String>) { this.keys+=keys } }
            val app=app(events,backgroundScope,remind=asked,tickets=Tickets()); runCurrent(); advanceTimeBy(101); runCurrent()

            val live=DetailPresenter(app,"c",backgroundScope,StandardTestDispatcher(testScheduler))
            runCurrent(); advanceTimeBy(200); runCurrent()
            assertEquals(DetailAction.TICKETS,live.state.value.action)
            assertEquals(CheckedDay.TODAY,live.state.value.checked?.day)
            val cancelled=DetailPresenter(app,"x",backgroundScope,StandardTestDispatcher(testScheduler))
            runCurrent(); advanceTimeBy(200); runCurrent()
            assertEquals("x",cancelled.state.value.event?.id)
            assertEquals(DetailAction.NONE,cancelled.state.value.action,"no disabled «Скасовано»: sellers block leads to refunds")
            assertTrue(cancelled.state.value.cancelled)

            fun back(id:String,from:String="bar"):Boolean { app.ticketOpened(id,"Karabas",from,"https://karabas.com"); return app.takeRemindPrompt(id) }
            fun open(id:String) { app.openEvent(id); runCurrent(); advanceTimeBy(200); runCurrent() }
            open("c")
            assertFalse(app.takeRemindPrompt("c"),"nothing opened yet")
            assertEquals("https://karabas.com/c?utm_source=poriad",app.ticketOpened("c","Karabas","bar","https://karabas.com/c"))
            assertFalse(app.takeRemindPrompt("d"),"another event's return")
            assertTrue(back("c"))
            assertFalse(app.takeRemindPrompt("c"),"taken")
            assertFalse(back("c","sellers"),"once per event")
            app.remindPromptAnswered("c",true); advanceTimeBy(200); runCurrent()
            assertTrue(app.state.value.isSaved("c"),"the reminder is the saved event's one")
            open("x"); assertFalse(back("x","refund"),"a refund is not a purchase")
            open("n"); assertFalse(back("n"),"the evening before is gone")
            open("d")
            app.addTicket("t","t.pdf",TicketKind.PDF,"Концерт",null,kotlin.time.Instant.parse(later).toEpochMilliseconds(),1,emptyList(),"d","detail","full",null); runCurrent(); advanceTimeBy(200); runCurrent()
            assertFalse(back("d"),"the ticket reminds by itself")
            app.removeTicket("t"); runCurrent()
            assertTrue(app.state.value.isSaved("d"))
            assertFalse(back("d"),"saved already reminds")
            app.toggleSaved("d"); advanceTimeBy(200); runCurrent()
            app.setRemindersEnabled(false); runCurrent()
            assertFalse(back("d"),"reminders are off in the profile")
            app.setRemindersEnabled(true); runCurrent()
            assertTrue(back("d"))
            app.remindPromptAnswered("d",false); runCurrent()
            assertFalse(app.state.value.isSaved("d"))
            assertEquals(listOf("true","false"),tracked.filter { it.first=="remind_prompt" }.map { it.second["yes"] })
            assertEquals("Karabas",tracked.first { it.first=="ticket_open" }.second["source"])
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun explorePresenterDrivesTheSheet()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val atPlace=(1..3).map { listed("p$it",soon).copy(category=EventCategory.SPORT) }
        val elsewhere=listed("m1",soon,placeId=null).copy(category=EventCategory.MUSIC,latitude=50.5,longitude=30.6)
        events.results=atPlace+elsewhere; events.places=listOf(malevych)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        val all=presenter.state.value
        assertEquals(4,all.mapEvents.size)
        assertEquals(4,all.listCount)
        assertFalse(all.stackFocused)
        presenter.showStack(atPlace.map { it.id }); runCurrent()
        val stacked=presenter.state.value
        assertTrue(stacked.stackFocused)
        assertEquals(atPlace.map { it.id }.toSet(),stacked.listEntries.map { it.id }.toSet())
        assertEquals("p1",stacked.selectedId)
        assertEquals("p1",stacked.stackPlace?.id)
        presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
        val narrowed=presenter.state.value
        assertTrue(narrowed.stackFocused)
        assertEquals(EventCategory.MUSIC,narrowed.category)
        assertEquals(1,narrowed.activeFilters)
        assertEquals(emptyList(),narrowed.listEntries.map { it.id })
        assertEquals(0,narrowed.listCount)
        assertEquals("p1",narrowed.stackPlace?.id)
        assertEquals(listOf("m1"),narrowed.mapEvents.map { it.id })
        presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
        assertEquals(null,presenter.state.value.category)
        assertEquals(atPlace.map { it.id }.toSet(),presenter.state.value.listEntries.map { it.id }.toSet())
        presenter.clearStack(); runCurrent()
        presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
        assertEquals(listOf("m1"),presenter.state.value.listEntries.map { it.id })
        presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
        assertEquals(4,presenter.state.value.listEntries.size)
        presenter.showStack(atPlace.map { it.id }); runCurrent()
        assertTrue(presenter.state.value.stackFocused)
        assertEquals("p1",presenter.state.value.selectedId)
        val queries=presenter.state.value.queries
        app.setDateFilter(DateFilter.TODAY); runCurrent()
        assertEquals(queries+1,presenter.state.value.queries,"карусель платформи стає на першу картку")
        assertTrue(presenter.state.value.stackFocused)
        assertNull(presenter.state.value.selectedId)
        assertNull(app.state.value.detail.event)
        app.setDateFilter(DateFilter.ANY); runCurrent(); advanceTimeBy(200); runCurrent()
        presenter.clearStack(); runCurrent()
        assertFalse(presenter.state.value.stackFocused)
        val before=presenter.state.value.focusToken
        app.focusPlace(malevych); runCurrent(); advanceTimeBy(200); runCurrent()
        val focused=presenter.state.value
        assertTrue(focused.stackFocused)
        assertEquals(before+1,focused.focusToken)
        app.close()
    }
    @Test fun tileCountsMatchTheSheet()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val atPlace=(1..3).map { listed("p$it",soon).copy(category=EventCategory.SPORT) }
        val concert=listed("m1",soon,placeId=null).copy(category=EventCategory.MUSIC,latitude=50.5,longitude=30.6)
        val room=event("r1",EventCategory.MUSIC,soon).copy(latitude=50.48,longitude=30.5)
        events.results=atPlace+concert+room
        events.serves={ q,e -> (q.from==null || e.id!="m1") && (!q.available || e.isCommunity) }
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals(mapOf(EventCategory.SPORT to 3,EventCategory.MUSIC to 2),presenter.state.value.categoryCounts)
        presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
        assertEquals(2,presenter.state.value.listCount)
        assertEquals(2,presenter.state.value.categoryCounts?.get(EventCategory.MUSIC),"категорія свої числа не міняє")
        presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
        app.setDateFilter(DateFilter.TODAY); runCurrent()
        assertNull(presenter.state.value.categoryCounts)
        advanceTimeBy(200); runCurrent()
        assertEquals(mapOf(EventCategory.SPORT to 3,EventCategory.MUSIC to 1),presenter.state.value.categoryCounts)
        app.setOnlyAvailable(true); runCurrent(); advanceTimeBy(200); runCurrent()
        assertEquals(mapOf(EventCategory.MUSIC to 1),presenter.state.value.categoryCounts)
        app.setOnlyAvailable(false); app.setDateFilter(DateFilter.ANY); runCurrent(); advanceTimeBy(200); runCurrent()
        presenter.showStack(atPlace.map { it.id }); runCurrent()
        assertEquals(mapOf(EventCategory.SPORT to 3),presenter.state.value.categoryCounts)
        presenter.toggleCategory(EventCategory.SPORT); runCurrent()
        assertEquals(3,presenter.state.value.listCount)
        presenter.toggleCategory(EventCategory.SPORT); presenter.clearStack(); runCurrent()
        app.showEverythingOnMap(); runCurrent()
        assertNotNull(presenter.state.value.categoryCounts)
        app.close()
    }
    @Test fun theCatchBarBoundsComeWithTheScreenOnlyForToday()=runTest {
        val app=app(Events(),backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        assertNull(presenter.state.value.catchWindow,"no bar without «Сьогодні»")
        app.setDateFilter(DateFilter.TODAY); runCurrent(); advanceTimeBy(200); runCurrent()
        val expected=CatchWindow.of(Clock.System.now(),TimeZone.currentSystemDefault())
        assertEquals(expected?.dayStart,presenter.state.value.catchWindow?.dayStart)
        assertEquals(expected?.latest,presenter.state.value.catchWindow?.latest)
        app.close()
    }
    @Test fun catchFromHidesWhatEndsBeforeOnlyToday()=runTest {
        val events=Events()
        val start=Clock.System.now()+1.hours
        val short=listed("short",start.toString()).copy(endsAt=(start+30.minutes).toString())
        val long=listed("long",start.toString()).copy(endsAt=(start+4.hours).toString(),latitude=50.5)
        events.results=listOf(short,long)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        presenter.catchFrom(start+1.hours); runCurrent()
        assertEquals(setOf("short","long"),presenter.state.value.mapEvents.map { it.id }.toSet(),"без «Сьогодні» не гасимо")
        app.setDateFilter(DateFilter.TODAY); runCurrent(); advanceTimeBy(200); runCurrent()
        assertEquals(listOf("long"),presenter.state.value.mapEvents.map { it.id })
        presenter.catchFrom(null); runCurrent()
        assertEquals(setOf("short","long"),presenter.state.value.mapEvents.map { it.id }.toSet())
        app.close()
    }
    @Test fun nearMeOrdersTheSheetByDistance()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events()
            val soon=(Clock.System.now()+1.hours).toString()
            val far=listed("far",soon,placeId=null).copy(latitude=50.45,longitude=30.70)
            val mid=listed("mid",soon,placeId=null).copy(latitude=50.47,longitude=30.52)
            val close=listed("close",soon,placeId=null).copy(latitude=50.454,longitude=30.52)
            val near=listed("near",soon,placeId=null).copy(latitude=50.4505,longitude=30.5205)
            events.results=listOf(far,mid,close,near)
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
            val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
            runCurrent()
            val before=presenter.state.value
            val taste=before.listEntries.map { it.id }
            assertNull(before.kmFromMe(near))
            presenter.nearMe(50.45,30.52,accuracy=30.0); runCurrent()
            val sorted=presenter.state.value
            assertTrue(sorted.nearMe)
            assertEquals(listOf("near","close","mid","far"),sorted.listEntries.map { it.id })
            assertEquals(listOf("near","close","mid","far"),sorted.deckEvents.map { it.id },"карусель — той самий порядок")
            assertSame(before.mapEvents,sorted.mapEvents,"піни не перебудовуються")
            assertEquals(1,sorted.nearWithinKm)
            assertEquals(listOf(0,0,2,13),listOf(near,close,mid,far).map { sorted.kmFromMe(it) })
            presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
            assertEquals(listOf("near","close","mid","far"),presenter.state.value.listEntries.map { it.id })
            presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
            presenter.nearMe(50.45,30.52,accuracy=2600.0); runCurrent()
            assertEquals(3,presenter.state.value.nearWithinKm)
            assertEquals(listOf(0,0,13),listOf(near,mid,far).map { presenter.state.value.kmFromMe(it) })
            assertEquals(taste.filter { it!="far" }+"far",presenter.state.value.listEntries.map { it.id })
            presenter.clearNearMe(); runCurrent()
            assertFalse(presenter.state.value.nearMe)
            assertEquals(taste,presenter.state.value.listEntries.map { it.id })
            presenter.nearMeUnavailable()
            assertEquals(
                listOf(mapOf("on" to "true","located" to "true","within_km" to "1"),mapOf("on" to "false"),mapOf("on" to "true","located" to "false")),
                tracked.filter { it.first=="map_nearest" }.map { it.second }
            )
            presenter.toggleCategory(EventCategory.FOOD); runCurrent()
            assertEquals(mapOf("category" to "food","date" to "any","people" to "false"),tracked.single { it.first=="empty_category" }.second)
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }
    @Test fun venueStackIsAPlace()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val games=(1..2).map { listed("g$it",soon).copy(category=EventCategory.SPORT) }
        val concert=listed("c1",soon).copy(category=EventCategory.MUSIC)
        events.results=games+concert
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent()
        presenter.toggleCategory(EventCategory.SPORT); runCurrent()
        presenter.showStack(games.map { it.id }); runCurrent()
        assertEquals(setOf("g1","g2"),presenter.state.value.listEntries.map { it.id }.toSet())
        presenter.toggleCategory(EventCategory.SPORT); runCurrent()
        assertTrue(presenter.state.value.stackFocused)
        assertEquals(setOf("g1","g2","c1"),presenter.state.value.listEntries.map { it.id }.toSet())
        app.close()
    }
    @Test fun filterRevealsTheNearestEventWhenTheScreenIsEmpty()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val here=listed("here",soon).copy(category=EventCategory.SPORT)
        val near=listed("near",soon,placeId=null).copy(category=EventCategory.MUSIC,latitude=50.47,longitude=30.55)
        val far=listed("far",soon,placeId=null).copy(category=EventCategory.MUSIC,latitude=50.6,longitude=30.9)
        events.results=listOf(here,near,far)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        // Як Main.immediate на Android: підписка прокидається ще всередині зміни фільтра.
        val immediate=CoroutineScope(backgroundScope.coroutineContext+UnconfinedTestDispatcher(testScheduler))
        val presenter=ExplorePresenter(app,immediate,StandardTestDispatcher(testScheduler))
        runCurrent()
        presenter.viewport(50.44,30.51,50.46,30.53)
        presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
        assertEquals("near",presenter.state.value.selectedId)
        presenter.viewport(50.4,30.4,50.7,31.0)
        presenter.toggleCategory(EventCategory.MUSIC); runCurrent()
        assertNull(presenter.state.value.selectedId)
        presenter.viewport(50.0,29.0,50.1,29.1)
        app.setDateFilter(DateFilter.TODAY); runCurrent(); advanceTimeBy(200); runCurrent()
        assertEquals("here",presenter.state.value.selectedId)
        app.close()
    }
    private val podil=District(1,"Київ","Подільський район",rings=listOf(doubleArrayOf(30.50,50.44,30.54,50.44,30.54,50.46,30.50,50.46,30.50,50.44)))
    private val odesaKyivskyi=District(2,"Одеса","Київський район",formerName=null,rings=listOf(doubleArrayOf(30.6,46.3,30.8,46.3,30.8,46.5,30.6,46.5,30.6,46.3)))

    @Test fun districtNarrowsTheMapLikeACategory()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events()
            val soon=(Clock.System.now()+1.hours).toString()
            val inside=(1..3).map { listed("in$it",soon,placeId=null).copy(latitude=50.45+it*0.001) } +
                listed("sport",soon,placeId=null).copy(category=EventCategory.SPORT,latitude=50.455)
            val outside=(1..2).map { listed("out$it",soon,placeId=null).copy(latitude=50.5,longitude=30.6+it*0.01) }
            events.results=inside+outside
            events.districts=listOf(podil,odesaKyivskyi)
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
            assertEquals(listOf(podil),app.state.value.city.districts,"лише райони міста на екрані")
            val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
            runCurrent()
            app.setSearchText("Поділ"); runCurrent()
            val hit=presenter.state.value.districts.single()
            assertEquals(podil to 4,hit.district to hit.upcoming)
            val serverQueries=events.queries.size
            presenter.selectDistrict(hit); runCurrent(); advanceTimeBy(200); runCurrent()
            val shown=presenter.state.value
            assertEquals(podil,shown.district)
            assertEquals("",shown.searchText,"текст пошуку знято, як для закладу")
            assertTrue(shown.districts.isEmpty())
            assertEquals(inside.map { it.id }.toSet(),shown.mapEvents.map { it.id }.toSet())
            assertEquals(4,shown.listCount)
            assertEquals(mapOf(EventCategory.MUSIC to 3,EventCategory.SPORT to 1),shown.categoryCounts)
            assertEquals(serverQueries+1,events.queries.size,"лише щоб зняти текст пошуку")
            presenter.toggleCategory(EventCategory.SPORT); runCurrent()
            assertEquals(listOf("sport"),presenter.state.value.listEntries.map { it.id })
            assertEquals(1,presenter.state.value.listCount)
            presenter.toggleCategory(EventCategory.SPORT); runCurrent()
            presenter.clearDistrict(); runCurrent()
            assertNull(presenter.state.value.district)
            assertEquals(6,presenter.state.value.listCount)
            presenter.selectDistrict(hit); runCurrent()
            assertEquals(serverQueries+1,events.queries.size)
            assertEquals(4,presenter.state.value.listCount)
            presenter.showWholeCity(); runCurrent()
            assertEquals(
                listOf(
                    "district_select" to mapOf("city" to "Київ","district" to "Подільський район","kind" to "district","from" to "map","events" to "4"),
                    "district_clear" to mapOf("city" to "Київ","via" to "chip"),
                    "district_select" to mapOf("city" to "Київ","district" to "Подільський район","kind" to "district","from" to "map","events" to "4"),
                    "district_clear" to mapOf("city" to "Київ","via" to "empty")
                ),
                tracked.filter { it.first.startsWith("district_") }
            )
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun districtsListWithoutTyping()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events()
            val soon=(Clock.System.now()+1.hours).toString()
            events.results=listOf(listed("a",soon),listed("b",soon,placeId=null).copy(latitude=50.451))
            val empty=District(3,"Київ","Голосіївський район",rings=listOf(doubleArrayOf(30.6,50.3,30.7,50.3,30.7,50.35,30.6,50.35,30.6,50.3)))
            events.districts=listOf(empty,podil,odesaKyivskyi)
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
            val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
            runCurrent()
            assertEquals(listOf(podil to 2,empty to 0),presenter.state.value.cityDistricts.map { it.district to it.upcoming })
            presenter.pickDistrict(presenter.state.value.cityDistricts.first()); runCurrent()
            assertEquals(podil,presenter.state.value.district)
            assertEquals("picker",tracked.single { it.first=="district_select" }.second["from"])
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun localitiesAreCirclesWithEvents()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events()
            val soon=(Clock.System.now()+1.hours).toString()
            events.results=listOf(listed("a",soon),listed("far",soon,placeId=null).copy(latitude=50.6))
            val square=doubleArrayOf(30.51,50.445,30.53,50.445,30.53,50.455,30.51,50.455,30.51,50.445)
            val kontraktova=District(-1,"Київ","Контрактова",rings=listOf(square),radiusM=1500)
            val empty=District(-2,"Київ","Троєщина",rings=listOf(doubleArrayOf(30.6,50.5,30.62,50.5,30.62,50.52,30.6,50.52,30.6,50.5)),radiusM=1500)
            events.districts=listOf(podil,kontraktova,empty)
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
            val presenter=ExplorePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
            runCurrent()
            assertEquals(listOf(podil),presenter.state.value.cityDistricts.map { it.district })
            assertEquals(listOf(kontraktova to 1),presenter.state.value.cityLocalities.map { it.district to it.upcoming })
            app.setSearchText("троєщ"); runCurrent()
            assertEquals(listOf(empty),presenter.state.value.districts.map { it.district })
            presenter.pickDistrict(presenter.state.value.cityLocalities.single()); runCurrent()
            assertEquals(1,presenter.state.value.listCount)
            assertEquals("locality",tracked.single { it.first=="district_select" }.second["kind"])
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun widerAreasLeaveTheDistrict()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val events=Events()
            val soon=(Clock.System.now()+1.hours).toString()
            events.results=listOf(listed("a",soon))
            events.districts=listOf(podil,odesaKyivskyi)
            val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
            val hit=DistrictHit(podil,1)
            fun via()=tracked.last { it.first=="district_clear" }.second["via"]
            app.selectDistrict(hit,fromHome=false); runCurrent()
            app.focusPlace(malevych); runCurrent()
            assertNull(app.state.value.map.district); assertEquals("place",via())
            app.selectDistrict(hit,fromHome=false); runCurrent()
            app.searchArea(50.0,30.0,50.1,30.1); runCurrent()
            assertNull(app.state.value.map.district); assertEquals("area",via())
            assertTrue(app.state.value.city.custom)
            app.selectDistrict(hit,fromHome=true); runCurrent(); advanceTimeBy(200); runCurrent()
            assertFalse(app.state.value.city.custom)
            assertEquals(HomeLocation.Kyiv.south,events.queries.last().south,0.0001)
            assertEquals("home",tracked.last { it.first=="district_select" }.second["from"])
            app.showEverythingOnMap(); runCurrent()
            assertNull(app.state.value.map.district); assertEquals("home",via())
            app.selectDistrict(hit,fromHome=false); runCurrent()
            app.selectCity(CityResult("Одеса",46.48,30.72)); runCurrent(); advanceTimeBy(200); runCurrent()
            assertNull(app.state.value.map.district); assertEquals("city",via())
            assertEquals(listOf(odesaKyivskyi),app.state.value.city.districts,"райони нового міста, не старого")
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun districtsLoadOncePerCity()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        events.results=listOf(listed("a",soon))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        app.setDateFilter(DateFilter.TODAY); runCurrent(); advanceTimeBy(200); runCurrent()
        app.setOnlyAvailable(true); runCurrent(); advanceTimeBy(200); runCurrent()
        assertEquals(listOf("Київ"),events.districtCalls)
        assertTrue(app.state.value.city.districts.isEmpty())
        app.close()
    }

    @Test fun homeSearchFindsDistricts()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        events.results=listOf(listed("a",soon),listed("b",soon,placeId=null).copy(latitude=50.6))
        events.districts=listOf(podil)
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=HomePresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        app.setHomeSearchText("podil"); runCurrent(); advanceTimeBy(1000); runCurrent()
        val hit=presenter.state.value.districts.single()
        assertEquals(1,hit.upcoming)
        assertFalse(presenter.state.value.isEmpty,"район — теж знайдене")
        app.selectDistrict(hit,fromHome=true); runCurrent()
        assertEquals(podil,app.state.value.map.district)
        app.close()
    }
    @Test fun myEventsPresenterDrivesTheBoard()=runTest {
        val events=Events()
        val soon=(Clock.System.now()+1.hours).toString()
        val mine=event("mine1",EventCategory.SOCIAL,soon).copy(gathering=Gathering("user","Я",20,1,false))
        events.mine=listOf(mine); events.results=listOf(mine)
        events.unreadChats=listOf(ChatUnread("mine1","mine1",3,"m1","Хтось","Привіт","2026-09-16T10:00:00Z"))
        val app=app(events,backgroundScope); runCurrent(); advanceTimeBy(101); runCurrent()
        val presenter=MyEventsPresenter(app,backgroundScope,StandardTestDispatcher(testScheduler))
        runCurrent(); advanceTimeBy(200); runCurrent()
        val shown=presenter.state.value
        assertTrue(shown.signedIn)
        assertEquals(listOf("mine1"),shown.myEvents.map { it.id })
        assertEquals(3,shown.unread["mine1"])
        assertTrue(shown.board.organizing.isNotEmpty()||shown.board.going.isNotEmpty())
        app.setDigestEnabled(false); runCurrent()
        assertSame(shown,presenter.state.value)
        app.close()
    }
}
