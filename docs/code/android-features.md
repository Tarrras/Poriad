# Android feature screens

What lives in [`androidApp/src/main/java/app/poruch/android/feature/`](../../androidApp/src/main/java/app/poruch/android/feature/):
every screen of the Android app, its ViewModel and the glue that turns effects into navigation. Design-system components
are in `ui/`, the MVI base in [`mvi/Mvi.kt`](../../androidApp/src/main/java/app/poruch/android/mvi/Mvi.kt), navigation keys
in `navigation/`, platform helpers (share, maps, calendar, ticket files) in `platform/`. Business rules and most of the
screen state come from the KMP modules (`app.poruch.shared.*`, `app.poruch.domain.*`), so the same fold runs on iOS.

Code comments in this package are deliberately sparse: they only mark workarounds, ordering, accessibility and magic
numbers. The "why" of behaviour lives here and in the product docs linked below.

## Cross-cutting conventions

### Route, screen, ViewModel

- [`Routes.kt`](../../androidApp/src/main/java/app/poruch/android/feature/Routes.kt) is the seam between a screen and the
  platform. A `…Route` gets the ViewModel from Koin, collects its effects and turns them into navigation, intents or
  system calls (permissions, share sheets, maps, Credential Manager). `…Screen` composables only draw state and call
  `onIntent`; they never touch the store. The one exception is the wallet and a couple of sheets (`RadarPickerSheet`,
  `DeckScreen`, `TicketIntakeSheet`) that call `PoruchApp` directly because they have no ViewModel.
- Every ViewModel extends `MviViewModel<State, Intent, Effect>`: `StateFlow` state, `Channel` effects, `reduce {}`,
  `send()`, `refresh()` for pull-to-refresh, and `observe(app) { fold }` to fold the shared `PoruchApp.state` into screen
  state. Contracts (`…Contract.kt`) hold the state, intents and effects of a screen.
- State is read with `collectAsStateWithLifecycle()`. Effects are collected by the private `Flow.handle {}` in
  `Routes.kt`: only while the route is at least `STARTED`, on `Dispatchers.Main.immediate` (an effect already taken from
  the channel is not lost when collection stops), and through `rememberUpdatedState`, so a handler always sees the
  latest captured values (`DetailRoute.back` depends on `Unfold.canFold`, which changes after the first composition).
  Effects sent while a route is off screen stay buffered in the channel.

### Two ViewModel lifetimes

- Tabs and onboarding (`Home`, `Explore`, `MyEvents`, `Profile`, `Onboarding`) take `activityStoreOwner()`: the model
  survives tab switches. `NewPasswordRoute` reuses the activity-scoped `ProfileViewModel`, because the recovery flag and
  the password field live there. When `passwordRecovery` turns false after a save (still signed in), the route shows the
  "Готово" ticket and pops on "Далі"; any other way it pops at once.
- Pushed screens (`Detail`, `Artist`, `Chat`, `Editor`, `Auth`, `Follows`, `MyPlaces`, `Published`) use their Navigation 3
  entry store and are cleared on pop. Route parameters arrive via `parametersOf(route)`.

### Shared single slots

The shared store keeps one "open" detail event, one artist, one chat and one person card. Two screens of the same kind
can be stacked (detail → other event → back), so:

- the screen that comes back on top reclaims the slot on `ON_RESUME` (`DetailIntent.Reopen`, `ArtistIntent.Reopen`), not
  on first composition: during a predictive back gesture the screen underneath is only `STARTED` and must not steal the
  slot from the one still under the finger;
- `onCleared` releases the slot only if it is still ours (`ArtistViewModel`), or hands it over (`DetailViewModel` keeps it
  when the event was opened on the map, which uses it as its focus);
- `ChatViewModel` matches `eventId` and `thread` before folding `shared.chat`.

### Thin wrappers over shared presenters

`HomeViewModel`, `ExploreViewModel`, `MyEventsViewModel` and `DetailViewModel` wrap `HomePresenter`, `ExplorePresenter`,
`MyEventsPresenter` and `DetailPresenter` from `shared/` (created with `viewModelScope`). The presenter builds the lists;
the ViewModel keeps only device-local UI state (sheets, limits, detents, flags) and translates intents into store calls
and effects.

### State that must survive recreation

The manifest declares no `configChanges`, so rotation, dark mode and font changes recreate the activity. Anything a person
types into a sheet whose open flag lives in a ViewModel or a singleton is `rememberSaveable` (profile edit, report and
rating sheets, companion and meet-time sheets, ticket import fields). Non-saveable payloads (picked photo bytes, the
radar picker selection) are intentionally left in `remember`.

### Compose performance rules used here

- Domain types are unstable to the Compose compiler. Cards take the `Event` instance the store already holds (not a fresh
  wrapper like `FeedEntry`) so strong skipping can compare by identity — see `CityTicket` in Home.
- Scroll-, gesture- and animation-driven values are read in `graphicsLayer {}`, `offset {}`, `Modifier.layout {}` or draw
  lambdas, and boolean thresholds go through `derivedStateOf`. Examples: hero title fade in Detail, the map sheet height
  and IME lift in `ExploreDeck.kt`, the world tab bar in Home (`Modifier.layout` reads the bar position; tab bounds are
  written only when they change, a write per placement looped layout into an ANR).
- Store reads outside ViewModels use narrow `map {}.distinctUntilChanged()` projections (`RadarPickerSheet`,
  `walletTicket()`), so chat polling does not recompose a full-screen ticket.
- Lazy lists use stable keys; mixed lists add `contentType`.

### Morph (Unfold)

Tickets on Home, map, My events, artist, wallet and "others here" are wrapped in `UnfoldSource`. Opening a detail from a
pending ticket unfolds it (`Navigator.openDetail` in `Routes.kt`), other paths (push, links) do a plain transition and
`Unfold.forget` the id. Back from such a detail — gesture or arrow — folds the page back into its source
(`PredictiveBackHandler` in `DetailRoute`, `Unfold.preview` with progress). The full-screen wallet ticket does the same.

### Guests and sign-in

Guests can browse, save events, follow artists, keep zones and tickets on the phone. Actions that need an account send
`RequireSignIn(AuthReason)` / `SignIn` effects; the reason only changes the Auth subtitle. Publishing as a guest sets
`publishAfterSignIn` in the store: Auth opens over the editor and, once signed in (and age confirmed), the editor
publishes by itself.

### Permissions

- Location is `ACCESS_COARSE_LOCATION` only. `lastKnownPosition` uses the freshest last-known fix, otherwise asks the
  network provider once (GPS with only COARSE throws `SecurityException` on Android 11). `cityAt` prefers our own covered
  city (`HomeLocation.around`) over the geocoder's community name.
- `POST_NOTIFICATIONS` is requested by ViewModels only when `NotificationPermission.required` (API 33+), hence the
  `@SuppressLint("InlinedApi")` on routes. Moments: first join (Detail), new event (Editor), reminders/digest toggles
  (Profile), end of the weekly deck. A denial is never written into the store, so granting later in settings just works.

### Accessibility and large fonts

- Thresholds: `fontScale >= 1.3` stacks row actions and sticky-bar buttons (largest system size without "extra"),
  `>= 1.5` switches Home to its "stacked" layout (iOS accessibility sizes). Headers that are chrome cap the font at 1.3.
- Whole rows are one TalkBack stop (`mergeDescendants`, `toggleable` rows for switches), changing status lines are
  `liveRegion`, drag-only actions get `customActions` (make media cover, sheet height).

### Analytics `from` values

Intents that open events carry a source used by `event_view`: `home_day`, `home_poster`, `home_your`, `home_people`,
`home_company`, `home_post`, `home_search`, `collection`, `radar`, `artist`, `map`, `similar`, `trip` (passed in the `Detail` route). Creation funnels use
`createStarted(from)` and `createStep`. See [analytics.md](../analytics.md).

## Packages

### `Routes.kt`, `EventMediaLoad.kt`

Routes as above. `PoruchApp.withMedia(event)` returns an event with full media: list cards carry none, so "Repeat" and the
Threads post reload `event_details` first; `null` means the reload failed (the shared banner already says so) and the
action is dropped. Mirrors `withMedia` on iOS.

### `onboarding`

Roles from the core ([Onboarding.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Onboarding.kt), preview v3
`.impeccable/mocks/live-app/Onboarding`): WELCOME, then PURPOSE, then CITY on every road, then what `OnboardingFlow.steps(purpose,
canFollow, askPush)` gives — FIND: INTERESTS → TIMES → FOLLOW → PUSH; FIRST_MEETUP: KIND (one template) → START_SMALL → PUSH;
HOST: KIND (several) → OFTEN → PUSH; ORGANIZE: TOOLS → PUSH. «Крок i з N» counts from PURPOSE. A role tap calls `choosePurpose` and
moves on 380 ms later, when the stub has filled (at once with reduced motion). Leaving a step reports
`onboardingStep(step, detail)`. PUSH exists only on API 33+ without the permission (`OnboardingRoute` sends `AskPush`); the
system answer goes to `digestPromptAnswered(granted, "onboarding")`, «Не зараз» to `digestPromptLater("onboarding")`. The first
note on that step is the real digest of the city just chosen (`digestNote`), when there is one. The end is one
`finishOnboarding(interests, times, crowd, start)`: FIND also follows the picked artists and districts; the other roles add
`interestsOf(templates)` and pass a `CreateStart`. `MainActivity` sees `createStart`, opens the editor and counts
`createStarted("onboarding")`; the editor takes it (`createStartTaken`). Scenes (`OnboardingWelcome.kt`,
`OnboardingPickers.kt`, `OnboardingCreate.kt`, `OnboardingPush.kt`; shared buttons in `OnboardingLive.kt`): fan of genre tickets,
role and genre tiles that fill with paint, day/evening slot cards, the pill picker with seats, the first-meetup ticket
that obeys seats/address/approval, series dates, the Instagram post printed as a ticket (tap replays), and the push stack
(every 2.8 s, stops on touch for good, pauses outside RESUMED, static with reduced motion). Cinema is not offered while the
`cinema` flag is off. A repeat run starts from the saved taste: `OnboardingAnswers.from(taste)` (drops cinema while the
flag is off), `OnboardingFlow.firstStep(taste)` and `OnboardingFlow.districts(all)`; series dates under OFTEN are
`Frequency.previewDates` every `previewEveryDays`. Artists start country-wide (`loadPopularArtists(true)`); picking a city
reloads them for it. At most 8 plus picked ones.

CITY («Де шукаємо?», `OnboardingCity.kt`, states on `OnboardingCity.dc.html`) keeps its own `CityStep` in the state, so going
back into the step shows it as it was. Four phases: ASK (teal card with a paper map on a Canvas, a bobbing pin, five mini
tickets blinking around it; «Визначити, де я» / «Обрати місто», no «Далі»), FINDING (dimmed «Шукаємо…», two ripples), FOUND
(the pin lands, the tickets pop, the «Ваше місто» stamp in the city's paint, the «Інше місто» link) and PICK (the card shrinks
to ~214 dp, the pin moves to the right edge, the text says why if location was denied or failed; tiles of
`HomeLocation.covered` painted COMEDY, GAMES, SOCIAL, MUSIC, ART in that order, plus «Інше місто» with `searchCity` and
suggestion chips). `OnboardingRoute` asks only for coarse location, then `lastKnownPosition` and `cityAt`, and sends
`Located` / `LocateFailed`; «Шукаємо…» stays at least `LOCATING_MS` from the permission answer (the system dialog hides it).
FOUND calls `chooseCity(city, located = true)`, a tile or a suggestion `chooseCity(city, located = false)`, «Далі» with nothing
picked keeps the current city as manual; `OnboardingAnswers.city` (LOCATED, PICKED, SEARCHED, KEPT) is the step's analytics
detail. The bottom bar treats CITY in ASK/FINDING as its own kind. The map and the pin draw in their own layers; with reduced
motion nothing loops and every phase is its final frame. The FIND push demo names the city (`HomeLocation.where`) and the
district picked on FOLLOW (the first one if none was picked), or says «поруч» for a city without events.

### `home`

- Files: `HomeScreen.kt` (screen, city row, the two worlds), `HomeWorlds.kt` (`WorldTabs`), `HomeGenres.kt` (genre tiles), `HomeDay.kt` (day chips,
  `DayPanel`, `CityTicket`), `HomeCity.kt` (the «У місті» grid), `HomePeople.kt` (`PeoplePanel`, `MeetupFan`,
  `PeopleTicket`), `HomeYours.kt` («Ваше», `NextPlanCard`), `HomeSearch.kt` (search mode).
- **HomeScreen** — pull-to-refresh over two "worlds" (preview v3, `.impeccable/mocks/live-app/Main`): a fixed city row
  (tap = city sheet, search button) and `WorldTabs` («Афіша» / «Від людей» with the `openRooms` count), then a
  `HorizontalPager` with one `LazyColumn` per world. A tab tap moves the bar with `Motion.springy` and the pages with
  `Motion.nav` (500 ms); a swipe drags the bar with the finger; reduced motion switches at once. The fan runs only on the
  settled «Від людей» page and only while the fan itself is at least 35 % on screen (`Motion.SCENE_VISIBLE`): it sits
  under the meetups, so its entrance waits until it is scrolled into view.
  - **Афіша**: today's wallet tickets, a single loader until `screen.ready`, the way into «Підбірка»
    ([digest-screen.md](../digest-screen.md) В5: `CollectionEntries`, one compact ticket per open collection, always the
    first block → `OpenCollection`, same count and wording as the push), day chips (Today/Tomorrow/Weekend from
    `timeChips`, no "All"), the deep `DayPanel` (rolling count, rail of `DayTicket`s with countdown chips dealt in from
    the right 55 ms apart on a chip change, "All of the day" → `ShowDayOnMap` with the matching `DateFilter`), "Yours",
    genre tiles while the taste is small (`GenreSection` from `screen.genres`, tap → `ToggleInterest`: the collections turn
    «для вас» and the grid below reorders), then «У місті» as a grid of `CityTicket`s (poster on top for listings with a cover, printed with a genre tag for
    people's meetups; listing source always shown), "Show more". The day comes from the presenter (`dayChips`,
    `daySelected`, `day`, `dayCount` from the whole index; `SelectDay` → `selectDay`, which does not narrow «У місті»).
    Top item keys stay even when empty, otherwise the late day panel lands above the anchored "Yours".
  - **Від людей** (owner, 16.12: meetups first, the animation below): the `openRooms` count, `PeopleTicket`s (host ·
    place, seat dots, "N more seats · countdown", pink when one is left; company rows show how many look for company),
    «Усі N» (or «Знайти на мапі» when no card is listed) → `ShowPeopleOnMap` when the index has more rooms than cards, then
    `PostMoods`: «N анонсів від закладів і людей» and mood tiles (`HomeScreenState.postMoods`, two per row, one at font
    scale above 1.3): a fan of the three soonest flyers, the verb, «N анонсів · від N ₴» and «найближче …». A tile sends
    `SelectPostMood`; the open one unfolds `PostsRail` right under its row: a `LazyRow` of `PostFlyer`s, each a paper
    notice tilted ±1.5° under a strip of tape, place, title, time and day, and six «Хочу» tabs in the genre colour.
    Tearing one off sends `ToggleSaved` and stamps «Хочу!» (`PaperStamp`); tearing again puts it back. The section and
    the rail's last flyer send `ShowMorePosts`, which loads `nextPosts`. Then the orange `PeoplePanel`. The tab badge counts
    rooms and announcements (`openRooms + postCount`). With no meetups (and nothing loading) the panel is alone at the top. The panel: template
    chips, `MeetupFan` of five «Ваша зустріч» tickets at the time `QuickEvent.defaultStart` would propose, the front one
    fills seat by seat then two in the queue, a new one comes forward every 5.6 s, «Зібрати своїх» →
    `CreateEvent("home_people")`. `FanSession` is per process: the entrance (fan opening, first fill) plays once per app
    launch, and a touch stops the tour until the next launch. The ticket shadow is an offset underlay without blur, since
    a blurred shadow on a rotating layer is recomputed every frame.
  - Search mode pins the field (local text, 250 ms debounce — the presenter's echo arrived a frame late and scrambled
    fast typing), filters, and results (districts, events with "On map" only for in-city search, places, artists). The
    search `BackHandler` sits at screen level.
- **«Куди завгодно»** (`HomeTrip.kt`) sits between «Ваше» and the genres: the best trip and «N міст на …», one button
  to the list on that weekend (`from=home`). No placeholder. A card that arrives late appears only when the list is at
  the very top or its slot is below the visible area (`lateCardShown`), and otherwise waits for one of the two; once
  shown, scrolling never removes it.
- **Yours** (`PersonalSection`) packs plans, waiting requests, the weekly deck row, artist radar dates and follows into
  `HomeRules.YOURS_ROWS` rows. The lead plan is `NextPlanCard`: a horizontal live ticket (title, place · role, live
  countdown) with map, chat and requests buttons under it.
- **HomeViewModel** — local search mode, page limits and city sheet; loads cards for result pages beyond the first;
  `SwitchCity` clears the search text before switching (otherwise the old city name stays a filter).
- **DeckScreen** — "Your week" ([return-hooks.md](../return-hooks.md)): yes/no over upcoming "For you" events, swipe is
  only an accelerator, index and kept ids are saveable, `flying` blocks double taps. At the end it may ask for
  notifications when `digestAskDue` allows it; "Not now" is `digestPromptLater("deck")`.
- **HomeRadar.kt** — `radarLine` (artist caption: next date in the city, tour elsewhere, or quiet; with a trip it names the trip's city and date, and `FollowsScreen` adds «Поїхати»), `RadarPickerSheet`
  and `PopularArtistChips` ([artist-radar.md](../artist-radar.md)).

### `explore` (map)

- **ExploreViewModel** — wraps `ExplorePresenter`. Local state: sheet detent, open sheet, pending camera area ("Search
  here"), map failure/retry, recenter token, filter undo (6 s), near-me flow, followed district ids. "All N" from Home
  bumps `screen.arrivals` → clean slate; a new district lowers the sheet. Search, area and city leave a place stack;
  filters narrow it. Only the first position after "Nearer me" reorders the list.
- **ExploreDeck.kt** — custom bottom sheet. Height is plain float state that follows the finger (nested scroll needs
  synchronous consumption, so not `Animatable`) and is applied in the layout phase; `expanded` flips content between the
  carousel and the list. Header drag and list nested scroll both move it; fling settles on PEEK/HALF/FULL. Carousel and
  map share one selection; `userDriven` (finger drags only) breaks the feedback loop; far jumps snap instead of animating;
  new results reset to the first card until the user drags or selects. Cards are the same `DayTicket` as the Home day
  rail (stub clock, countdown, title, place · source); unselected ones shrink to .94. The peek row has «3D» (only when
  `rememberMapDepth()`), recenter and near-me. `QuietCard` offers one action by priority.
- **ExploreScreen / ExploreSheets** — map, top controls (city, district, "With whom", category, date chips), filters,
  city search (shared with Home), districts with follow bells, near-me denial sheet. With «Сьогодні» a «Встигнути з»
  slider (10-minute steps from the next 10 minutes to 23:30, hour labels thinned to five) sends `CatchFrom` →
  `ExplorePresenter.catchFrom`; leaving it resets to "from now".

### `detail`

- **DetailViewModel** — wraps `DetailPresenter`. `detailed` stays false until full `event_details` arrive; Edit and the
  Threads post are disabled before that (a card has no media, and editing it would wipe the event's photos).
- Joining: tickets for listings open the seller link without sign-in. Join/request/waitlist go through `joining {}`, which
  remembers the action; if the server answers `AGE_REQUIRED`, a birth-date sheet appears and the join repeats after
  `AGE_CONFIRMED`. `stampPending` makes the join stamp slam only after a tap. Paid online events show payment terms first,
  then open the payment conversation once the request exists. See [organizer-events.md](../organizer-events.md),
  [organizers-1.5.md](../organizers-1.5.md).
- Company ([companions.md](../companions.md), [return-hooks.md](../return-hooks.md)): "I want company" stores the intent
  before sign-in; the page scrolls to the company section and pulses a ring. Companion creation and meet-time moves use
  `CompanionRules`. Postponed listings ask the companion organizer to move or cancel (`MeetDecision`).
- Threshold ([gathering.md](../gathering.md)): `GatherBlock` shows the goal, a meter and "already M · k more by …"
  while the event gathers, then "gathered" or "not enough people". A joined guest gets "call friends", which is the
  same `DetailIntent.Share` invite link. Cards stamp "Збираємо M/N" ahead of "you're going". Only the web cabinet
  sets or changes the threshold.
- Guest screen, the calm card (board `CardF*`; owner's review on a device, 22.12): the title is the biggest thing on the
  screen, everything else is quieter, and genre paint is a tint (`softPaint`), never a filled panel. Only the small genre
  tag keeps the full paint. At night the ticket paper is `cardPaper()`, darker than `Paper.face`, so it does not glare.
  - `CardTicket.kt`: cover (fixed height), title, place, and a low stub with one line for the day and time (`cardWhen`); to
    its right a countdown, the number of other dates or the end time. The stub opens «Дати» when there are several
    sessions, otherwise the calendar. Cancelled and postponed get a grey cover, a stamp and a struck date.
  - `CardSections.kt`: the description always starts on the card: one sentence (`lead`), then up to three lines of the text
    (`snippet`), then «Детальніше». With a state notice (moved, cancelled) the notice comes first and the text stays. No
    description at all says so (`card_no_about`). Below is one quiet list of `CardRow`s: people, place, then one action
    (ask the organizer or follow the main artist). Finding company matters more than the address (owner, 22.12), so
    `CompanyRow` is first: «З ким піти», or how many are looking with their faces (blank circles for those who are not
    looking themselves). Meetups (`room`) show the seats there instead.
  - `CardSheets.kt` (`ui/Sheets.kt` draws the tinted band with the perforated edge): «Про подію», place, «Хто йде» /
    «З ким піти», sellers, dates. In «Про подію» the same `CompanyRow` stands above the source link. On kids' events it
    is the only place that offers company until somebody is looking (`companyOnCard`). In «Дати» a day is a ticket with
    the date and weekday, its sessions are buttons.
  - The parts inside the sheets stay in `DetailTickets.kt`, `DetailCompany.kt`, `DetailVenue.kt`, `DetailSections.kt`.
    `DetailSimilar.kt` is the «Схоже цими днями» rail: fixed-height ticket faces so places and prices line up, previews
    included. The sticky ticket's measured height pads the content. "Bought a ticket?" appears after returning from a
    seller (auto-hides after 10 s). Source attribution is mandatory for listings; safety (shelters, curfew) is required
    by Ministry of Culture rules, and shelter data needs CC BY attribution.
  - The roster is visible only to the organizer and participants (RLS and the privacy policy). Others see the taken seats
    in genre paint (`HallSeats`, shared with the organizer view) and «Імена бачать лише ті, хто йде».
- Organizer view (`OrgDetail.kt`, approved preview OrgDetail, 16.12): when `screen.organizer`, the body below the hero is
  its own column: the hall (`OrgPeople`: seats as tickets; via «Поряд» in the person's colour with the initial, or the
  person glyph when the name is unknown (attendees not loaded yet, or past the list); outside «Поряд» a solid muted fill
  with the glyph; free dashed; queue yellow after a dash; the organizer is not in `attendee_count`, so has no seat; the
  accepted seat pops in, no toast), `OrgRequests` (ticket cards,
  decline asks first), `OrgQuestions`, `OrgChat` (one unread message from `chatUnread`, or the hint; read-only hint after
  the end or a cancel), `OrgRatings` (ended), `OrgFacts` (full date via `fullWhen`), `OrgManage` (edit only before start,
  cancel with `cancel_event_confirm`). A person's colour comes from their id (`Faces.paint` through `facePaint`), so it matches across sections and on iOS.
  The sticky bar shows mini seats and the text of `orgBar` (core `OrgBar`); its button is share, `repeat_event` after the end (`canRepeat` →
  `DetailEffect.Repeat` → `Editor(repeatOf)`), or a disabled «Скасовано». The top bar shows edit instead of save/share.
  The hero stub speaks time, day and countdown as one sentence; the hall speaks `seatsSentence`.
- **MediaCarousel** — muted looping video only on the settled page while the hero is visible; one process-wide
  `SimpleCache` (Storage egress is paid). **PhotoPicker** — re-encodes any picked image to JPEG without EXIF (public
  bucket), longest side 2048 by default.

### `chat`

`ChatViewModel(eventId, thread)` opens either the event group chat or a 1:1 "Ask the organizer" thread (`thread` = asker's
user id). Polling is owned by the shared layer; the VM closes the chat and person card in `onCleared`. Read-only rules
follow the server (a week after the end; payment threads 30 days, also after cancellation). Failed messages come back into
an empty composer. Online payment threads show a request bar, proofs (Photo Picker → metadata-free JPEG, thumbnails
decoded off the main thread), "payment received" under the last proof, and a warning with copy-number and report under
payment details sent to a payer. The feed is a reversed `LazyColumn`; times are in the device zone.

The «Корінець» look: the header carries the event stub (weekday on paper, time in the genre paint; tap → `ChatEffect.OpenEvent`,
which pops back when the screen below is that event's detail, otherwise opens it) above a dotted perforation. In a
question thread the organizer sees «Питає …» as the title and the event as the subtitle. The note at the top is
`chat_disclaimer` in the group chat, `questions_section_hint` / `question_subtitle` in a thread. Days are perforated pills.
A run is one author within 5 minutes on the same day: the name (plus the genre-painted `organizer_short` badge for the
organizer) on the first bubble, the face (colour by user id, as on the detail) and the time under the last. Own bubbles are
ink on the right; the organizer's bubbles, as others see them, mix 30 % genre paint into the surface. Only messages that
arrive after the first frame rise in (18 dp, scale .94, 500 ms); reduced motion shows them at once. The send button takes
the genre paint while there is text or while sending (spinner inside). Long press opens the action sheet (copy; report and
block for others; delete for own, or any for the organizer). A read-only chat shows `chat_read_only` instead of the field
and drops the "write first" empty state.

### `editor`

- **EditorViewModel** — one-screen "quick event" ([creation-platform-plan-2026-11.md](../creation-platform-plan-2026-11.md)):
  what/when/where/how many up front, the rest under "More". New events persist to `DraftStore` 400 ms after typing (and
  synchronously in `onCleared`, since `viewModelScope` is cancelled earlier); edits never write a draft. Repeat builds a
  new form from a fully loaded event. Address suggestions, point descriptions, time zone and "N people nearby" use
  debounced callbacks with tokens so late answers never overwrite newer input. Media compresses one file at a time in a
  child job that "Start over" can cancel. While publishing, Close is ignored (a second "+" would publish the same draft
  again); the result is shown above the button, not as a banner. While the title is the person's own (no template), it
  repaints the ticket with `QuickEvent.guessCategory`; a template, an announcement fill or a guess bumps `EditorState.bump`,
  which lifts the draft ticket. A `CreateStart` from onboarding is taken once in `init` for a new event and turned into
  a `DraftStart` by the core `applyTo` over the restored draft (onboarding only turns hidden address and approval on, never
  off): address and approval go straight into the form; a template waits in `EditorState.start` until the screen sends
  `PickTemplate` with its label (only the screen has strings), and the seats are applied after it.
- **EditorForm** keeps raw strings (half-typed numbers are not numbers yet), validates with the same rules as
  `EventDraft.validate`, moves the end with the start (like `moveStart` on iOS) and fills an empty description with the
  template text before publishing.
- **EditorScreen / CreateLive.kt** — the live «Корінець» draft ticket sits above the scrolling form (hidden with the IME
  on screens under 700 dp): a new genre washes the stub from its left edge, the face shows genre, title, place and
  seats · entry. Templates are mini tickets (the chosen one lifts; «Своя» focuses the title), seats are genre dots up to
  16, and the bottom «Готовність квитка» marks come from `DraftPart.ready(problems)` — the publish button takes the genre
  paint only when nothing is missing but stays tappable to show what is. The ticket is decorative for TalkBack; the
  readiness row reads as one sentence. Errors focus title/address only. Fields that will eventually be web-only (extra
  media, age limits, pay-when) stay so that editing a web event loses nothing.
- **DraftMediaFiles / DraftStore** — compressed media live in `filesDir/draft_media` until publish (Storage accepts files
  only for existing events). Video: first 30 s, H.264, short side 720 (retry at 540), 30 fps, CBR, HDR tone-mapped,
  metadata stripped. A global mutex serialises Transformers.
- **Published** — «Квиток на місці» on the violet panel: the event's `DayTicket` prints out of a slot (1.1 s after
  0.25 s) and the «Опубліковано» stamp hits at 1.45 s; share (promote or friend link), copy link, calendar, cabinet. It
  closes itself when the store has no `published` event (process restored). **CreateChoice** — the "+" sheet on
  `canvas`: the own-meetup stub flips through templates every 1.7 s while the sheet is resumed and tears off (380 ms)
  before the editor opens; the second ticket leads to company for a listing.

### `mine` (My events)

Wraps `MyEventsPresenter` ([my-events.md](../my-events.md)). Tabs GOING / ORGANIZING / SAVED / TICKETS are all chips
(guests: SAVED and TICKETS only, [guest-saves.md](../guest-saves.md)). The whole page is one `LazyColumn` with one list
state: the title, the saved trips and the chips are its first item and scroll away with the content. On a tab change only
the items below that header deal in from 28 dp to the right; the header never moves. Pull to refresh works on every tab. The
opening tab is chosen once from the first non-empty board. The first event ahead (GOING: first non-past section;
ORGANIZING: first upcoming) becomes the «Найближча» panel (`MineLive.kt`): violet for GOING with the wallet ticket,
route and chat (two of them, in that order), blue for ORGANIZING with seat dots and the queue from `queueOf`, the first
join request, «Написати всім» and «Посилання» (Share). Repeat lives in the long-press menu of the panel ticket and of
organizing rows; SAVED rows unsave from the long-press menu or the TalkBack action. The panel ticket reads the countdown
(and the queue) in its one TalkBack sentence. Other events are ticket rows with a time stub; past ones are cards with
«Оцінити» or «Повторити». Declining a request has a 5 s undo; a pending decline commits when another one starts or the
model is cleared, and Undo sits on the left because the next request's Approve takes the right side. Repeat and Threads
post go through `withMedia`. `countdownOverline` is shared with detail.

Saved trips (`SavedTripTicket` from `trip`) sit above the chips, by departure, on every tab. Several become a horizontal
strip of equal-height tickets, so the chips stay in the same place whatever their number.

### `trip` («Куди завгодно»)

Weekend trips by direct train ([domain.md](domain.md) "Weekend trips"). Routes: `TripsPage(source, saturday)` is the list,
`TripPage(home, eventId, source)` one trip. Both ViewModels only forward to the shared `TripsPresenter` / `TripPresenter`.

- **List.** Weekend chips, «Без ночівлі», the map and one ticket per city (`TripTicket` over `LiveTicket`; its stub keeps
  72 dp at any font size, because the text needs the width). `TripMapView` draws `TripMap` in its own units: land, empty
  cities as rings, trips as dots in the genre paint, the home city in ink, the dashed route to the chosen city. The nearest
  trip dot within 24 dp takes the tap, selects its ticket and scrolls to it unless it is fully visible. The map is hidden
  from TalkBack: the tickets say everything it shows. Reduced motion draws the route at once and scrolls without animation.
  The venue line of a ticket stops at two lines; TalkBack reads it in full.
- **Trip.** A broken saved trip says so first (`brokenText`, also on its ticket). Each train shows either «Продаж з …» or
  «Знайти на УЗ» (`app.tripLink`, which allows only the UZ booking site); `canBuy` says whether a broken trip still offers
  anything. «Не знайшли в продажу» is a neutral note, not a danger one: the ticket keeps its train and reminder under it. Times come from `Format.kt` (`tripClock`, `tripMoment`, `tripTimes`) and are always Kyiv time.
  A day and its hour, a date and its month, «о» and the hour (in `strings.xml`) and a duration are glued with `NBSP`, so a
  narrow screen never leaves an hour alone. The title moves into the header once it has scrolled away; the hairline under
  the header (`HeaderLine`, also on the list) shows while something is under it.
- **«Купити квиток»** is the event card's own «Квитки» sheet (`TripTickets` in `Routes.kt`) with `from=trip`. Its
  `DetailViewModel` lives in a store of its own for as long as the sheet is open: a model left in the entry would share the
  `detailState` slot with an event card opened above. Opening the sheet therefore counts one `event_view` with `from=trip`.
  The store (`TripTicketsStore`) belongs to the navigation entry, so a rotation keeps the sheet and its model; leaving the
  screen clears both, and Back does not open the sheet again.
  If the sellers cannot be loaded the sheet closes with the failure's own words: the root notice, or a toast when the
  notice does not already say it.
- «Купили квиток?» is deliberately not asked after a seller opened from here: a saved trip has its own reminders.
- **Reminder promise.** «Нагадаємо в …» shows only when `remindsAt` is set and notifications are allowed right now
  (`rememberRemindable`, re-read on resume). Only the line under «Зберегти поїздку» about the sale day also shows while
  the permission question is still ahead, because saving asks it.
- **Notifications.** `EventReminder.tripText()` is asked before the ticket and event texts. A tap (`trip:` or `trip-sale:`)
  opens `TripPage`, or the event card when the trip is no longer saved. A trip never fires an hour early without exact
  alarms: the screen promised 18:00.
- **Trip push** (digest angle `trip`): `MainActivity.openTripDigest` builds `Home → TripsPage("push", saturday) →
  TripPage(home, id, "push")`, so «Назад» and «Куди ще поїхати» lead to the list of the same weekend.

`TripTextTest` (`./gradlew :androidApp:testDevDebugUnitTest`) covers the words and the phone in another time zone. CI runs
`jvmTest` only, so run it by hand.

### `wallet`

[ticket-wallet.md](../ticket-wallet.md). `WalletUi` is a process singleton with Compose state: the intake sheet (file →
`TicketIntake` Reading/Ready/Duplicate/Failed, parsed in a process-wide scope so rotation cannot strand it), the shown
ticket id, the "you're not alone" hint and the `added` flag My events reacts to. `TicketOverlay` draws the full-screen
ticket as a layer in the same window (not a `Dialog`, so Morph can unfold into it), maxes screen brightness for scanners,
renders only the visited page, keeps codes on white even at night and scales code crops without filtering.
`TicketsSection` (My events) stacks wallet cards (14 dp apart, 5 % smaller, three visible) until a tap spreads them
with a spring; one ticket is a plain button, and TalkBack sees the folded stack as one «Квитки» button. Cards are paper
tickets in the genre paint of the linked event («other» without one). `TodayTickets` (Home) lists the same cards.

### `collection`

- «Підбірка» (`CollectionPage(kind, from, digest)`, `digest` is the server set's id, [digest-screen.md](../digest-screen.md)): `CollectionViewModel` wraps
  `CollectionPresenter`. Header number + «для вас / ще встигнете / N подій», city, period; genre bar with a wrapping
  legend; the lead `WantTicket` (cream, «Хочу» tab in the genre paint, reasons line); the day strip (full tiles up to four
  days, weekday letters beyond, empty days «—» and disabled); the selected day's rows; «Усе місто …» → map. A
  `WantTicket` row is a `Row(height(IntrinsicSize.Min))`, so the tab is as tall as the ticket. Screen readers hear the
  row's own session time, not the card's start.
- `BellPill` is always there: «Сповіщати» (ink) when nothing comes, «Чт о 18:00» or «Нд і чт» (surface) when it does. It
  opens `BellSheet` ([digest-bell.md](../digest-bell.md)); so does the same pill under «Що поруч цього тижня» in Settings.
  `BellRoute` (`feature/Routes.kt`) gives every opening its own `BellViewModel` key, because the model store outlives the
  sheet. «Надсилати …» without permission asks the system and keeps the sheet open on a refusal. The ribbon is one
  `Canvas`; the drag is a hand-written horizontal gesture, so vertical swipes still move the sheet, and
  `systemGestureExclusion` keeps the Sunday stop away from the back gesture.
- `MainActivity`: a digest tap resets to Home and pushes `CollectionPage(period key, "push")`; win-back opens the weekend one,
  a server digest passes its set id as `digest`.

### `artist`

Artist page with follow and upcoming events. Opened by id from a push it calls `openArtist` itself; otherwise the caller
already did with the name. Guests can follow (stored on the phone).

### `account`

- **Auth** — default sign-in is an emailed code, then Google if the build has a Web client ID; password only for
  existing accounts. After Google or code the store may ask for age (`askBirthDate`) and a name (`askName`); the screen
  closes only on "Далі" of the "Готово" step. A code step the person backed out of is hidden locally, not via
  `dismissConfirmationStep()`, which would also cancel a guest's pending publish. Resend after 60 s, shown only on the
  code step. Steps with nothing to write on a ticket (email, password, reset, "Лист уже в дорозі", new password) are a
  plain heading; the purple ticket appears for code, age, name and "Готово" and prints top-down (550 ms). Code: cells
  in the stub over a hidden OTP-autofill field (`ContentType.SmsOtpCode`); the last cell (`AccountRules.CODE_DIGITS`; the input still takes 6–10 digits)
  submits by itself. A wrong code is the notice turning into `Failed(InvalidCode)`: the ticket shakes, the error sits
  under it, and the global banner is cleared. A good code tears the stub off, the "Ви з нами" stamp falls, then the next
  step; Google or password print the ticket on the next step and stamp it after ~600 ms. Sign-in resets the session
  (`forAccount`) before `mutating` ends, so the model keeps the code address while signed in and mutating, or the screen
  would flash the email step. The name title types live from the field; "Готово" calls `nameYourself`. Reduced motion
  shows the ticket and stamp at once.
- **Profile** — activity-scoped; the screen is the pass (`ProfilePass.kt`): `ProfileViewModel` wraps
  `ProfilePresenter(app, viewModelScope)` into `state.pass`, the UI only renders it (level, tape, stubs, genres, stamps,
  organizer panel, next genre; rules in [domain.md](domain.md) "Profile"). The pile of stubs drops and the tape fills
  once per process (`PassSession`), only after 35 % of the block is on screen; a touch on the pile spreads it into a
  strip and ends the drop; reduced motion shows the end state. A stub opens its event, or its wallet ticket when it has
  no event (`WalletUi.shown`). "Мої зустрічі" opens My events on Organizing through `MinePick`. Edit profile ("Так
  вас бачать") shows a live person card from the fields. See [profile.md](../profile.md).
- **Settings** — a separate `Settings` key behind the gear; `SettingsRoute` shares the activity-scoped
  `ProfileViewModel` and its effects with `ProfileRoute` (`profileModel`). Change password, delete account, blocked
  people and the sign-out question are sheets there and show their errors inside the sheet. One notification request
  serves two toggles (`askingDigest` routes the answer); toggles show store flag AND system permission and are re-read on
  `ON_RESUME`.
- **Follows** — snapshot of "new" counters taken before `followsSeen()` clears them, kept while the screen is in the
  stack ([follows.md](../follows.md)).
- **MyPlaces** — districts and circles for "near you" pushes ([my-places.md](../my-places.md)); district hit ranking is
  memoised by identity and computed only while the sheet is open; `followCircle` is a toggle, so saving checks the key
  first.

## Known follow-ups (not fixed)

- Several folds send effects or call the store from inside `reduce`/`observe` (`AuthViewModel`, `EditorViewModel`,
  `PublishedViewModel`). `MutableStateFlow.update` may retry its block; today everything runs on the main thread so it
  never does, but moving side effects out of the fold would make that explicit.
- `WalletTicketCard` is public without a `modifier` parameter; no caller needs one yet. Its `category` paints the stub.
