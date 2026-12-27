# `shared/` — the app store for Android and iOS

`shared/` is the Kotlin Multiplatform module both apps run on. It owns all app state, every network call the screens
trigger, and the per-screen folds that turn that state into what a screen draws. Android (Jetpack Compose) and iOS
(SwiftUI, through the static `Shared` framework) only render and forward intents.

Two tiny companion modules hold validation that runs before the network:

- [`feature/events`](../../feature/events/src/commonMain/kotlin/app/poruch/events/EventActions.kt) — `EventActions`:
  draft validation and the session check for create / update / join / leave / cancel.
- [`feature/account`](../../feature/account/src/commonMain/kotlin/app/poruch/account/AccountActions.kt) — `AccountActions`:
  e-mail, password and sign-in code checks. `AccountRules.CODE_DIGITS` is how many code cells the apps draw and the digit
  that submits by itself; it must equal the Supabase Auth "Email OTP Length" of each environment (dev is 8).

`shared` depends on `core:domain` (exported to the iOS framework, so domain types are visible from Swift) and
`core:data` (Supabase, SQLite cache, device stores). Comments in the code are Ukrainian; this file is the English map.

## Component map

All paths are under [`shared/src/commonMain/kotlin/app/poruch/shared/`](../../shared/src/commonMain/kotlin/app/poruch/shared/).

| Component | Role |
|---|---|
| [`AppGraph`](../../shared/src/commonMain/kotlin/app/poruch/shared/AppGraph.kt) | Production wiring: builds the HTTP client, SQLite driver, repositories and stores by hand and constructs `PoruchApp`. `close()` tears everything down. |
| [`PoruchApp`](../../shared/src/commonMain/kotlin/app/poruch/shared/PoruchApp.kt) | The facade the platforms hold: `state`, `observe`, and one verb per screen action. Delegates to the engines below; owns ticket-wallet and analytics-only verbs itself. |
| [`AppStore`](../../shared/src/commonMain/kotlin/app/poruch/shared/AppStore.kt) | `MutableStateFlow<AppState>` plus `mutate` (one user mutation at a time) and the error → notice translation. |
| [`AppState`](../../shared/src/commonMain/kotlin/app/poruch/shared/AppState.kt), [`DiscoveryState`](../../shared/src/commonMain/kotlin/app/poruch/shared/DiscoveryState.kt), [`AppNotice`](../../shared/src/commonMain/kotlin/app/poruch/shared/AppNotice.kt) | The immutable snapshot and its slices; `forAccount`, `ranked`, `materialized`. `materialized` keeps an unchanged `map`/`home` slice as the same object, so presenters comparing by reference skip card batches that don't touch them. |
| [`DiscoveryEngine`](../../shared/src/commonMain/kotlin/app/poruch/shared/DiscoveryEngine.kt) | Map query: area, filters, text search, city, districts, card loading. Also `LatestJob`, `rank`, `dateRange`. |
| [`HomeDiscovery`](../../shared/src/commonMain/kotlin/app/poruch/shared/HomeDiscovery.kt) | Home feed (whole city, no map filters) and home search; owned by `DiscoveryEngine.homeFeed`. |
| [`UserLibrary`](../../shared/src/commonMain/kotlin/app/poruch/shared/UserLibrary.kt) | Account-bound state: the open event (`select`), "my events", saves, follows, guest-to-account adoption. `select` reads the details first, then the supplements (place, companions, roster, organizer avatar, requests, questions, ratings, safety) in parallel; each one checks that the event is still open before it writes. |
| [`EventUseCases`](../../shared/src/commonMain/kotlin/app/poruch/shared/EventUseCases.kt) | Event actions: join, waitlist, rate, save, create/publish (with media upload), edit, companions, company intent. |
| [`SessionUseCases`](../../shared/src/commonMain/kotlin/app/poruch/shared/SessionUseCases.kt), [`IdentitySync`](../../shared/src/commonMain/kotlin/app/poruch/shared/IdentitySync.kt) | Sign-in/out, codes, passwords, account deletion; `IdentitySync.synchronize` is the single place that resets state on account change. |
| [`ChatEngine`](../../shared/src/commonMain/kotlin/app/poruch/shared/ChatEngine.kt) | The open chat (event chat or "ask the organizer" thread): polling, sending, payment-proof images. |
| [`PushSync`](../../shared/src/commonMain/kotlin/app/poruch/shared/PushSync.kt) | Push token registration per account, pending unregister retries, artist radar and zones. `touch()` tells the server the city, interests, free slots, digest bells, quiet iOS permission and whether a trip push fits (`trips`: the trips home is the device's city, because the server knows no other home). It is sent at once when any of them changes, also after an app update, otherwise every 12 h. The answer decides who sends the digest: `AppState.digestServed` is true only when the device was stored and the city is one of the five ([digest-angles.md](../digest-angles.md)). |
| [`FollowUseCases`](../../shared/src/commonMain/kotlin/app/poruch/shared/FollowUseCases.kt), [`ZoneUseCases`](../../shared/src/commonMain/kotlin/app/poruch/shared/ZoneUseCases.kt) | "Follow" for places, organizers and artists (guests can follow artists), artist screen, "My places" zones. The radar is asked again when the followed artists, the feed city or the trips' home change; on a home change the old rows lose their `trip` at once. |
| [`SafetyUseCases`](../../shared/src/commonMain/kotlin/app/poruch/shared/SafetyUseCases.kt), [`ProfileUseCases`](../../shared/src/commonMain/kotlin/app/poruch/shared/ProfileUseCases.kt), [`TasteUseCases`](../../shared/src/commonMain/kotlin/app/poruch/shared/TasteUseCases.kt) | Reports/blocks/age, own profile and person cards, onboarding answers and device toggles. `choosePurpose` stores the purpose at once (the road depends on it) without finishing onboarding; `saveTaste` and `skipOnboarding` keep it. `finishOnboarding(answers)` takes the raw `OnboardingAnswers`: a seeker follows the picked artists and districts (already followed districts are left alone; these follows do not raise `library.followsMade`, so the platforms do not ask about notifications again after the onboarding push step), interests gain the templates' genres, and roles that end in creation put `AppState.createStart`: the platform opens the editor from it and calls `createStartTaken`. The four-argument `finishOnboarding` stays until both app branches switch. `chooseCity(city, located)` is the «Де шукаємо?» step: a located city is stored as not manual (the next location on the home screen may update it), a picked one as manual; it reloads popular artists for that city if it has events, otherwise for the whole country. `cityChosen()` is true once a city was picked by hand, in onboarding or on the map: then the home screen does not ask for location. Choosing a purpose does not re-rank the city: only interests, times and crowd change the order. Analytics: `onboarding_purpose`, `onboarding_step`, `onboarding_done`. |
| [`TripUseCases`](../../shared/src/commonMain/kotlin/app/poruch/shared/TripUseCases.kt) | «Куди завгодно»: `AppState.trips` (device state, survives account changes). See "Weekend trips" below. |
| [`TripsPresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/TripsPresenter.kt), [`TripPresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/TripPresenter.kt) | The trips list (weekend chips, "без ночівлі", map selection, `trip_list`) and one trip (return-train toggle, save/remove, `trip_open`). Words about trains are enums (`TripOutWhen`, `TripBackWhen`), times stay ISO strings the apps format in `TripRules.zoneId`. |
| [`Reloader`](../../shared/src/commonMain/kotlin/app/poruch/shared/Reloader.kt) | What to re-read after a change or on resume; `awaitAll` for pull-to-refresh. Resume and the My Events / Profile presenters use `UserLibrary.loadIfStale`: no full re-read while one runs or within `RESUME_FRESH_MS` of the last one. Pull-to-refresh and changes still re-read in full. |
| [`PlaceLookup`](../../shared/src/commonMain/kotlin/app/poruch/shared/PlaceLookup.kt) | Editor helpers (address search, reverse geocoding, time zone) that answer through callbacks, not state. |
| [`ReminderSync`](../../shared/src/commonMain/kotlin/app/poruch/shared/ReminderSync.kt), [`RequestAlertSync`](../../shared/src/commonMain/kotlin/app/poruch/shared/RequestAlertSync.kt), [`ChatAlertSync`](../../shared/src/commonMain/kotlin/app/poruch/shared/ChatAlertSync.kt) | State collectors that keep OS reminders/digests in sync and raise local notifications when push is not registered. Digests use `AppState.feltTaste()` (chosen interests plus genres of saves and "going"), the same taste as «Підбірка» and its entry on Home. While `digestServed` is true the digest plan handed to the OS is empty, so the person never gets two. Reminder and digest plans run on `compute` and only when their inputs change. `AppState.digests()` is the same plan that `PoruchApp.nextDigest()` / `digestAsk()` show as the example when asking for consent (null when there is nothing to send). |
| [`CollectionPresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/CollectionPresenter.kt) | «Підбірка» from a digest or its entry in «Афіша»: folds `DigestRules.collection` into `CollectionScreenState` (header, genre mix, lead, day strip, rows up to the first card still loading) every minute, fetches missing cards with `fetchCards` (does not cancel other loads), tracks `collection_view` once when ready; saves carry `from = collection`; «Усе місто» → `collectionMore` (map with the window's dates). Opened from a server push it gets the set's id (`digest`), waits for `digestSet` (up to 6 s) and folds `DigestRules.picked` instead; `angle` / `genre` pick the header words, `placed()` joins genre and city, `dated` means no day strip and rows carry their own date. With one day the lead is not repeated in the rows. `bells` (`AppState.digestBells`, empty when off) feeds the pill. |
| [`BellPresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/BellPresenter.kt) | The «Дзвоник на тижні» sheet ([digest-bell.md](../digest-bell.md)): one or two bells, the week's half-days with their genres and the real first notification of the active bell, all from `DigestRules.week`. Nothing is saved until `save()`; `answered(granted)` saves only after the system said yes; `off()` turns the digest off and keeps the chosen bells. |
| [`HomePresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/HomePresenter.kt), [`ExplorePresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/ExplorePresenter.kt), [`DetailPresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/DetailPresenter.kt), [`MyEventsPresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/MyEventsPresenter.kt), [`ProfilePresenter`](../../shared/src/commonMain/kotlin/app/poruch/shared/ProfilePresenter.kt) | Per-screen folds of `AppState` into `*ScreenState`, shared by both platforms. |
| [`OnlinePayment`](../../shared/src/commonMain/kotlin/app/poruch/shared/OnlinePayment.kt), [`DistrictSearch`](../../shared/src/commonMain/kotlin/app/poruch/shared/DistrictSearch.kt), [`MapStyle`](../../shared/src/commonMain/kotlin/app/poruch/shared/MapStyle.kt), [`AppConfig`](../../shared/src/commonMain/kotlin/app/poruch/shared/AppConfig.kt) | Online-payment chat status helpers, district hit counting with a one-entry cache, the MapLibre style JSON, build config and `Subscription`. |

## State flow

`AppState` is one immutable snapshot split into slices (`map`, `home`, `city`, `cards`, `detail`, `library`, `chat`,
`session`, …). Each slice has one writer — e.g. `DiscoveryEngine` writes `map`/`home`/`city`, `UserLibrary` writes
`detail`/`library` — and screens read only their slices.

- **`AppStore.update`** is `MutableStateFlow.update` (compare-and-set). Inside the lambda read only its argument;
  values captured from `store.value` before a suspension are stale (see `DiscoveryEngine.publish`).
- **`AppStore.mutate`** runs one user mutation at a time. A second tap while one runs is dropped as a double tap.
  `queued = true` is for external events (auth callback links, the guest publish after sign-in): they wait for the
  running mutation instead of being dropped. `mutate` sets `mutating`, clears `notice`, and turns any non-cancellation
  exception into `AppNotice.Failed`.
- **Notices.** `AppNotice` is a name, never text: the platform maps `AppError` / `AppMessage` to its own strings.
  `failed(error, byPerson = true)` additionally counts `auth_wall` when a guest hit `SessionRequired`; background
  re-reads pass `byPerson = false`. Network failures in feeds, "my events", chat and details are *not* bannered: those
  screens show their own offline state (`offline` flags) and re-read when `networkChanged(true)` arrives.
- **Optimistic changes.** Saves and follows change state first and roll back on failure. A `load()` that started
  before the change must not overwrite it, hence the edit counters (`savedEdits`, `followEdits`) and `followBusy` in
  `UserLibrary`. Requests for saves and follows are serialized with a `Mutex` so quick on/off taps reach the server in
  order.
- **Account vs device state.** `forAccount(uid)` is the single list of what belongs to an account (cards — they carry
  membership —, detail, library, chat unread, one-shot results). Taste, city, tickets, zones, the artist screen and
  `pendingCompany` belong to the phone and survive sign-in/out. `IdentitySync.synchronize` also cancels in-flight
  account work (`UserLibrary.clear`, `ChatEngine.close`, `DiscoveryEngine.reset`).
- **One-shot fields** the platform consumes and then clears: `notice` (`clearNotice`), `createdCompanion`
  (`clearCreatedCompanion`), `matchedCompanion` (`clearMatchedCompanion`), `reviewMoment` (`reviewMomentHandled`),
  `published` (`publishDone(DONE)`), `completedEventId` (`clearCompletedEvent`), `ChatState.failedDraft`
  (`consumeFailedDraft`), `MapFeed.placeFocus` (`placeFocusShown`).

### Discovery specifics

- `AppState.launchReady` says when the splash may leave: the home feed has had its first answer (`home.loaded`, set
  after the first publish, offline included) or onboarding comes next anyway (`needsOnboarding`). The splash plays its
  `intro` marker once, loops `idle` while this is false, and gives up after its own fallback (3.5 s from launch).
- The first feed request leaves while `PoruchApp` is being constructed (`CoroutineStart.UNDISPATCHED` in `init`), not
  after the platform's first frame: the store's scope uses `Dispatchers.Main`, whose queue on Android only runs after the
  activity has started. The rest of the store stays dispatched, so `observe` callbacks never run inside a caller.
- While the map has no filters, the map request also carries the home feed (`sharedPending`), and `home.index` is the
  *same list instance* as `map.index` (`===`), so ranking runs once. A filtered map makes home issue its own request.
- Category and district are screen-side filters: they never go to the server, because one index serves every screen.
- The date filter is the one that does go to the server: `dateRange` turns today, tomorrow or the weekend into
  device-local day bounds (`p_from`, `p_to`), and `private.discover_index` keeps an event that starts before `p_to`
  and ends after `p_from`. That is the overlap rule of `HomeRules.dayKey`, so the map and the home day panel count the
  same running exhibitions (migration `20261216140000`; before it only the start counted). The site sends `p_to` only.
  So is "catch from" (`ExplorePresenter.catchFrom`): with the "today" date filter it hides events that end before the
  chosen time (`EventIndexEntry.endInstant`); an entry without a duration (older server) stays. The bar's bounds are
  `ExploreScreenState.catchWindow` (null without "today" or when it is too late today), taken from the clock on each fold
  (no ticker), and a slider value goes back through `catchAt(window, minutes)`. The old `catchWindow()` function is
  deprecated until both apps read the state.
- The home day panel (`HomeScreenState.dayChips` / `daySelected` / `day` / `dayCount`, intent `selectDay`) is separate
  from the city feed: picking a day loads that day's first cards (`HomeDiscovery.setDay`) and never narrows `feed`.
  `city` is `feed` without what the panel already shows, up to `HomeRules.CITY_CARDS` (6); `showDayOnMap(day)` opens the map on the same day. Cards the
  server did not return (`AppState.cardsMissing`) are skipped, so a hidden first event does not blank the panel.
  `listedRooms` / `moreRooms` decide the «Усі N» button under «Від людей».
- The organizer's queue counts (`LibraryState.queues`, `MyEventsScreenState.queueOf`) and followers
  (`LibraryState.followers`) come from `organizer_stats` after the list loads, only when the person organizes
  something: that call is heavier than the rest. `MyEventsScreenState.categoryOf(ticket)` gives a wallet ticket the
  genre of its event in My Events (`UNKNOWN` without one), and `shareMode(eventId)` is `ShareRules.mode` for the
  organizer panel's share button at the presenter's minute.
- `ProfilePresenter` folds the library, wallet, home feed and taste into `ProfileScreenState`: the pass
  (`PassRules`, rules in [domain.md](domain.md#profile)), `nextGenre` and the organizer panel (`OrganizerPanel`, null
  for someone who never organized). It also carries everything else the profile tab reads, so the screen needs no
  `AppState`: `profile`, `needsAgeDeclaration`, `passwordRecovery`, `mutating`, `follows`, `newFollowEvents` and
  `interests` (filled for a guest too: the answers belong to the phone).
- After a code or Apple sign-in, `SessionState.askName` is true while the profile still has the default name
  ("Учасник"). The sign-in screen asks "Як вас підписувати?" after the age step; `nameYourself` saves it without a
  toast and clears the flag, `dismissConfirmationStep` clears it too. `SessionState.finishing` (age, name or new
  password still on screen) keeps the sign-in open and holds a guest's pending publish until the name is given.
- The organizer's detail screen reads the same numbers: `DetailScreenState.queue` (0 for anyone else), `seats`
  (`SeatLayout` from attendees, outside sign-ups, capacity and queue), `chatUnread` (the event's entry in
  `AppState.chatUnread`: count, last author and text) and `canRepeat` (organizer and the event has ended; the action is
  `repeatDraft`, as in My Events). `canEdit` (own meetup before it starts), `chatClosed` (the server's
  `send_message` threshold) and `heroStamp` (which stamp the hero shows) are decided here, not in the apps. So are the
  sticky bars (previews Detail and OrgDetail): `guestBar` (`DetailBar`: cancelled first; a listing shows its price —
  free, "from N" or "price at the source" — or nothing without a source and a price; a meetup shows «Місце ваше» to a
  joined guest, else its price or free; null after the end) and `orgBar` (`OrgBar`: cancelled, ended, «Ви
  організовуєте» without seats, seats left, queue, full). The apps only turn the case into text.
  `ChatState.rows` groups messages once per snapshot; `MyEventsBoard.hero(tab)` and `MyEventsRules.goingActions` pick
  the big card and its two actions; `Faces` gives a person's paint and initials.
- `MapFeed.queries` / `answered`: every map query change goes through `queryChanged()` and must then be answered,
  either by a `refresh` or by `answer(query)` when the existing index already answers it. Category-count tiles stay
  `null` until `answered == queries`.
- `cards` holds loaded cards by id, shared by map and home. `materialized()` rebuilds `map.events` / `home.*` from the
  index; the map list stops at the first missing card rather than skipping it, so cards do not jump when it arrives.
  `inFlight` dedupes card requests between map and home.
- `refreshIfStale()` does not restart an active search; `networkRestored()` replaces a search stuck on a dead
  connection. Only a full network answer marks results fresh (`RESUME_FRESH_MS`).

### Weekend trips

- **Home** (`trips.home`) is the city picked with `setTripHome`, otherwise the feed city (`city.name`, also while the
  map shows a searched area). The app does not know the server's city list until a board arrives, so it just asks:
  `INVALID_CITY` (`Rejected`) means "ask for home", and the board of the first covered city is read for its city list.
  Once the list is known it is trusted: a feed city outside it needs no request, a city inside it is asked once more
  after an odd refusal, and a second refusal is an ordinary failure. `needHome` needs a city list to choose from.
- **Board**: read on the first `loadTrips` (both presenters call it, and `HomePresenter` on creation), again when older than an hour
  (`loadTrips`, resume) or when home or interests change; `force` replaces a running request, and `reloadAll`
  (pull-to-refresh) forces it once the board has been asked for. A request for another key
  cancels the running one, so the last chosen home wins. A failed re-read keeps the old board; the board of another home
  is dropped at once. The board is not stored: offline without one there are only the saved trips. A server without the
  RPC gives `board == null` with no `failed`: no entry points.
- **Home card** (`HomeScreenState.trip`, `HomeTripEntry`): the first trip in the board's own order on
  `TripRules.defaultWeekend`, or on the next weekend with trips, plus that weekend's Saturday (the list opens on it) and
  its number of cities. Null without a board or trips, which is also the case for a home outside the covered cities.
- **Saved trips** live on the phone (`TripStore`), only live ones (`TripRules.live`), one per event. `saveTrip` also
  bookmarks the event the usual way; `removeTrip` leaves the bookmark. Every new trip bumps `AppState.library.savesMade`,
  also when the event was already bookmarked: that is what makes the apps ask for notifications, and a trip promises a
  reminder. Trips are checked with one `check` on start,
  resume, network return and after a change of the return train; a failed check or `UNKNOWN` changes nothing.
  A broken trip is never re-saved as `OK` by the same trains, also after `removeTrip` or a switch of the return train
  (remembered per train until restart). A stored return slot that the trip does not have is corrected on read and save.
- **Trip screen** (`TripPresenter(home, eventId)`): the saved copy of that home, else the board, else a `trip` request.
  Only the list has just shown a fresh board, so a trip opened from it (`source` `list`) makes no request; every other source
  (`push`, `artist`, `mine`, `reminder`) asks the server too. The board copy stays on screen meanwhile and when the request
  fails; an empty answer means the trip no longer works.
  A saved trip is shown at once and re-read: the same trains (`sameTrains`) replace the copy quietly, a different
  answer stays aside and is offered after `remove()`. A merged event answers with its live id; the saved copy is found by
  either id. The screen reads again when the network returns, and by hand with `retry()` (offline state): the server can
  refuse while the network is there.
- **What a broken trip still offers** (`TripScreenState.canBuy`: the ticket, the sum and «Знайти на УЗ»). Only a cancelled or
  postponed event takes them away, together with `outSaleFrom` / `backSaleFrom`. A gone train keeps its search: the link
  opens every train of that day. `movedTo` is the new time of a moved event, set only while the server's answer in this
  screen is at hand and only if the city is the same; the saved copy keeps its own time.
- **`OFF_SALE` never replaces `OUT_GONE` or `BACK_GONE`** on the phone (`TripUseCases.check`): with a stale timetable the server
  answers only `off_sale`, and that state would bring back the reminders for a train known to be gone.
- **Trip push**: `tripPushOpened(kind, digest)` tracks `digest_open` with angle `trip` and calls `digest_set` only so that
  the server counts the opening: «Підбірка», which normally asks for the set, is not opened.
- **Reminders**: `ReminderSync` adds `ReminderRules.trips` to the plan; `tripCovers` decides which trips silence the
  event's own reminder. Trip reminders are not written into the "eve told" map.

## Concurrency rules

- **Main thread owns state.** `PoruchApp.scope` is `SupervisorJob() + Dispatchers.Main`; every engine shares it, so
  plain `var`s in engines are safe. Entry points that platforms may call from other threads (`pushTokenChanged`,
  `notificationsAllowed`, `pushReceived`, `networkChanged`) do all their work inside `scope.launch`.
- **Heavy work goes to `compute`.** Ranking, folding duplicates/series, cache decode and reading draft media run in
  `withContext(compute)`. `AppGraph` passes `Dispatchers.Default`; the `PoruchApp` default is `EmptyCoroutineContext`
  so tests under `runTest` stay on the test dispatcher.
- **`LatestJob`** holds one job per slot: launching cancels the previous one, so a stale response never overwrites a
  fresh one; `cancel`/`join` are always safe. Not every job is one (`prefetch` must not cancel a same-id request).
- **Cancellation.** Every `catch (e: Exception)` around a suspend call is preceded by
  `catch (e: CancellationException) { throw e }`. Use the internal `optional { }` helper (in `UserLibrary.kt`) for
  best-effort reads; do not use `runCatching` around suspend calls — it swallows cancellation.
- **No exception handler.** Nothing installs a `CoroutineExceptionHandler`: an exception escaping `scope.launch` crashes
  the app on both platforms. Engines catch at the network boundary and convert to `AppError` (`asAppError()` reports
  unexpected exceptions to crash reporting).
- **Supplementary data is best-effort.** Places, artists, districts, roster, safety, questions and similar extras fail
  silently (empty/`null`), never with a banner; only the primary request of a screen reports failures.
- **Debounce** lives in shared code: map/home search (`SEARCH_DEBOUNCE_MS`), city search and artist search.

## Presenters and the iOS observation contract

- Each presenter folds `app.state` into a `*ScreenState` with `distinctUntilChanged { sameInputs }` (reference equality
  on the slices it reads — `copy()` keeps untouched slices as the same instances), then `flowOn(compute)` and
  `stateIn(scope, Eagerly, …)`. Home and My events also re-fold every minute.
- `observe(onChange): Subscription` collects `state` on the presenter's (main) scope; `Subscription.close()` cancels
  only that collector. The same contract exists on `PoruchApp.observe`. Swift wrappers capture `[weak self]`; those that
  can go away (`AppModel`, `DetailScreenModel`) close the subscription in `deinit`.
- Swift does not see default arguments, so every presenter has a secondary constructor without dispatchers/clock, and
  every screen state has an `Empty` companion for the first frame.
- Lifetimes: on Android presenters run on `viewModelScope`; on iOS the Home, Explore and My-events presenters live as
  long as `AppModel` (never closed), and `DetailPresenter.release(keepSlot)` must be called when the screen goes
  (`deinit` / `onCleared`). It cancels the presenter scope and gives the open-event slot back.
- **Detail slot.** There is one open event (`AppState.detail`). Several detail screens can be stacked;
  `PoruchApp.detailScreen` is the one that last claimed the slot and only it releases it. Screens are released late
  (after the next one already opened), so `release` hands the slot to the newest remaining screen. A screen whose slot
  was taken keeps its last `DetailState` (`held`, dropped when the account changes) and puts it back into the slot in
  `reopen()` while fresh details load: without it the covered card fell back to "loading", and Back lost the scroll
  position. Coming back is not a new `event_view`. An account change (sign-in, sign-out, or a session dropped
  because its refresh token was refused) empties the slot and cancels its request, so the top screen re-claims it at
  once, even if it has shown nothing yet: otherwise a link opened just as the session dropped would read "unavailable".

## Conventions

- **Optional dependencies are nullable** in `PoruchApp`'s internal constructor. `null` means "absent in tests and
  previews": actions that need it fail with `AppError.ServiceUnavailable`, device stores fall back to in-memory state
  for the process lifetime, notifiers/schedulers are simply off. `AppGraph` passes all of them.
- **Analytics** events are tracked inside shared verbs (`share`, `link_open`, `event_view`, …); platforms do not track
  them again. Event ids are not sent to analytics, except `promo_copy` (public event, partner report).
- **Event card**: what the card shows without a tap is decided in `DetailScreenState`: `lead` / `snippet` / `about` /
  `street` / `sessionDays` (from `EventCardRules`), `companyCount` (intents or companions, whichever is more), `companyOffer`
  and `companyOnCard` (kids' events offer company only in «Про подію» until somebody is looking),
  `mainArtist` (never a host), `nearestShelter`, `refundable`. `DetailBar.OwnTicket` puts "show the ticket" on the bar.
  `DetailState.failure` is also set (`EventUnavailable`) when `event_details` answers null; with a cached card it ends
  `DetailScreenState.loading`, so the card shows «unavailable» and «Квитки» opened from a trip can report it. `retryDetail` (network back) does not ask
  for such an event again.
- **Similar rail** (`DetailScreenState.similar`): `DetailPresenter` runs `SimilarRules` on the city or map index, asks for
  missing cards with `fetchCards` and shows cards up to the first one still loading. «Усі N» is
  `PoruchApp.showGenreOnMap`.
- **Logging** goes through `PoruchLog` with lazy messages; ids are logged via `shortId()`.
- **Privacy at the boundary:** photos, posters and payment proofs arrive from the platform already re-encoded without
  metadata; `contactUrl` is exposed only if it is `https://`; the geocoder `User-Agent` names the app and a contact
  (public Photon policy).
- Tests live in [`shared/src/commonTest`](../../shared/src/commonTest/kotlin/app/poruch/shared/): fakes and `testApp(…)`
  in `TestFakes.kt`, the app under `runTest` with `backgroundScope`. `close()` cancels that shared scope, so a test that
  creates several apps in one `runTest` must not close one while it still uses the others.

## Invariants and gotchas

1. Account change must go through `IdentitySync.synchronize`; adding account-owned state means adding it to
   `forAccount` *and* cancelling its in-flight jobs in `UserLibrary.clear`.
2. Never read `store.value` before a suspension and write it back after; use the `update` lambda argument.
3. Fold duplicates before series (`DuplicateEvents.fold` then `EventSeries.fold`), and both before ranking.
4. Set `loading` before launching a search, not inside the job: the deck read the previous city's cards in between.
5. Filters call `queryChanged()` before writing the filter: collectors may wake inside `store.update`
   (`Main.immediate` on Android) and must already see the new query number.
6. `cardsWithSessions` keeps unchanged cards as the same objects; presenters rely on identity to skip work.
7. The draft creation id (`CreationIdentityStore` / `pendingCreation`) lives until media upload finishes: a restart
   repeats `create_event` with the same id and gets the same event back. Uploaded files are deleted only when the
   server explicitly refused them; on network failure they stay (the server may have saved them). Cleanup runs under
   `NonCancellable`.
8. Editing media: only files the editor opened with (`EventDraft.mediaBase`) and removed are deleted; files added on
   the web meanwhile are kept. `EventDraft.media == null` means "do not touch media".
9. `ChatEngine.close()` stops polling but does not cancel a send in flight. Poll results are applied only to the
   same event *and* thread that requested them.
10. `PushSync.allowed == null` means the platform has not reported a foreground session yet (background FCM process);
    nothing is sent to the win-back channel until it does. Unregister the push token *before* signing out.
11. Merged events: `event_details` may return a live event under a different id; `detail.mergedFrom` lets the
    detail screen follow it instead of spinning forever.
12. `DistrictSearch` caches only its last input: use one instance per call site.
