# core/domain

Pure Kotlin Multiplatform module (JVM, Android, iOS) with the app's models, repository interfaces and product
rules. It has no I/O: networking, storage and platform services live in [core/data](data.md) and in the apps.
Both Android and iOS call these rules through `shared/`, so a rule written here behaves the same on both platforms.
Many rules mirror a server function or constraint; when one side moves, the other must move too.

Dependencies: `kotlinx-coroutines-core` (only `StateFlow` in `AuthRepository`), `kotlinx-datetime`, and
`kotlinx-serialization-core` (for `WalletTicket` and for recognising `SerializationException` in `Throwable.summary()`).

Source: [`core/domain/src/commonMain/kotlin/app/poruch/domain`](../../core/domain/src/commonMain/kotlin/app/poruch/domain).
Tests: [`commonTest`](../../core/domain/src/commonTest/kotlin/app/poruch/domain), run as `./gradlew :core:domain:jvmTest`.

## File map

Models and interfaces

| File | What it holds |
|---|---|
| [Event.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Event.kt) | `Event` with its two facets `Gathering` (room made by a person) and `Listing` (imported poster), `Offer`, `EventDraft.validate`, status/origin enums, `CheckedLabel`. |
| [EventIndex.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/EventIndex.kt) | `EventIndexEntry` (thin map row), `DiscoveryPage`, `EventSession`, `Event.asIndexEntry()`. `startInstant` is parsed once per instance (lazy), like `Event`'s: ranking, the day panel and map beams read it in loops. |
| [EventAccess.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/EventAccess.kt) | `EventQuery` and the event repositories split by server permission: discovery, saves, authoring, participation, requests. |
| [Repositories.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Repositories.kt) | Auth (`AuthRepository`, `UserSession`, `SecureSessionStore`), safety, geo search, time zone lookup, preferences, creation idempotency store. |
| [EventCategory.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/EventCategory.kt) | Category enum keyed by `events.category`; `UNKNOWN` for categories newer than the app. |
| [AppError.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/AppError.kt) | `AppError` (named failures, no text), `AppFailure` (the only app exception), `asAppError()`, `fail()`. |
| [Chat.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Chat.kt) | Chat models, `EventChat`, `ChatRules` (limits, payment number detection, merge, `rows`: day breaks and runs of one author within 5 minutes), chat alerts. |
| [JoinRequests.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/JoinRequests.kt) | Join requests, "already shown" keys and `RequestRules.alerts`. |
| [Push.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Push.kt) | `PushTokens` (register, release, device touch, radar, zones) and device-owned stores for pending unregisters. |
| [Profile.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Profile.kt) | `Profile`, `ProfileRules`, `ProfileRepository`. |
| [Pass.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Pass.kt) | The profile game: `Stub`, `PassLevel`, `PassStamp`, `ProfilePass`, `PassRules` (see "Profile" below). |
| [Media.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Media.kt) | `EventMedia`, `DraftMedia` (remote, copied, local), `MediaBytes`, `MediaRules`. |
| [Artist.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Artist.kt), [Radar.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Radar.kt) | Artists in events and the "your artists" radar (`RadarRules.dates`; `RadarTrip`, `RadarRules.trip` / `elsewhere` decide when a followed artist's row offers a trip). |
| [Place.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Place.kt) | Venue from `public.places` and the count that matches its map pin. |
| [Legal.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Legal.kt) | Site, store and event links; deep link parsing (`EventLinks.eventId`, `invite`); ticket `utm_source`. |
| [DescriptionLinks.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/DescriptionLinks.kt) | Clickable links in an event description: `DescriptionLinks.parts` splits the text into plain parts and links. |
| [PoruchLog.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/PoruchLog.kt), [PoruchAnalytics.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/PoruchAnalytics.kt) | Logging, breadcrumbs, non-fatal reports and the analytics sink. |

Rules

| File | What it decides |
|---|---|
| [Rules.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Rules.kt) | Field limits (`EventRules`, `AccountRules`, `ImageRules`), age (`SafetyRules`), contact links, discovery/cache constants, `HomeLocation` and covered cities. |
| [HomeRules.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/HomeRules.kt) | Home screen: "Yours" row budget, people rail, interleaved city feed, lead plan card, time and category chips, the «Афіша» day panel (`dayPanel`: listings still on within the day chip or free today, counted from the whole index; chips without events are dropped; only the chosen chip is sorted). `people` puts a pinned room first before the cap. |
| [Time.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Time.kt) | `zoneOf(id)`: the time zone with a one-entry cache (all events share one zone) and a fallback to the device zone. Use it instead of `TimeZone.of` in rules that run per event. |
| [Taste.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Taste.kt) | Onboarding answers (`Taste`, `TimeSlot`, `Crowd`, `Taste.purpose`) and `TasteRanking`. `Taste.ranksLike` says whether two answers give the same order (interests, times, crowd): only then is the city re-ranked. |
| [Onboarding.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Onboarding.kt) | «Що вас сюди привело?»: `Purpose` (find, first meetup, host, organize; only `FIND` ends on the home screen), `OnboardingStep`, `Frequency` (only weekly offers the cabinet series; `previewDates` / `previewEveryDays` are the dates drawn under the choice: 12 weekly, 3 every 28 days, 1), `OrganizerKind`, `CreateStart` (template, seats, address hidden, approval for the editor after onboarding; no recurrence — the series lives only in the site cabinet; `applyTo(capacity, addressHidden, approvalRequired)` gives the new draft's `DraftStart`: the editor picks the template at once, as a tap would, then sets the answer's seats over the template's, and the answers only switch the hidden address and approval on, never off), `CityChoice` (how «Де шукаємо?» was answered: located, picked a city with events, searched another, kept the default; only for analytics), and `OnboardingFlow`: the steps of each road (the seeker's road until a purpose is picked; every road asks for the city right after the purpose, so districts and artists on the follow step are that city's; follow only with artists or districts; push only if not yet allowed), first-meetup seats 3/4/6/8 with 4 by default, and `interestsOf(templates)` — what a host gathers becomes their interests; `toggle` (one template for a first meetup, several for a host); `firstStep(taste)` (someone who already answered starts at the purpose); `districts(all)` (the follow step lists districts with borders, by name). `OnboardingAnswers.from(taste)` starts a retake from the saved taste without cinema while its tile is hidden. `OnboardingAnswers` holds the raw answers; its `allInterests`, `start` and `detail(step)` (analytics) are the only place these are decided. Why the roads differ: [docs/audience-2026-12.md](../audience-2026-12.md). |
| [Reminders.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Reminders.kt) | Local reminders (`ReminderRules`) and the digest ladder (`DigestRules`); the bells themselves are in [DigestBell.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/DigestBell.kt). |
| [Trip.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Trip.kt) | Weekend trips by train: models, `TripRepository`, `TripStore`, `TripRules` and the tile-less map `TripMap` (see "Weekend trips" below). |
| [Wallet.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Wallet.kt) | Phone tickets: `WalletTicket`, text parser `TicketReader`, `TicketMatch` to a listing session. |
| [MyEvents.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/MyEvents.kt) | "My events" tabs and sections (`MyEventsRules.board`). |
| [Live.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Live.kt) | Live scenes shared with the site: `Event.countdown` and `Event.isUnderway` / `EventIndexEntry.isUnderway` (one "on now" rule: start to end, two hours without an end), `Countdown.TICKET_DAYS` (the big ticket counts days a week ahead), `CatchWindow` (the map's «Встигнути з» bar: next 10 minutes to 23:30), seat dots `SeatLayout`, ticket readiness `DraftPart` (`ready` takes a `List`, so Swift sees `[DraftField]`). |
| [Similar.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Similar.kt) | «Схоже цими днями» on an event card (`SimilarRules.pick`): up to 8 events of the same genre within 3 days and 25 km, same evening first; fewer than 2 gives all genres of that evening, fewer than 2 there gives no rail. `all` (for «Усі N») equals the genre's count on the city map, and is 0 when everything fits or the event is not in the home city. |
| [Deck.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Deck.kt) | "Your week" swipe deck selection. |
| [DuplicateEvents.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/DuplicateEvents.kt) | Merges the same concert sold by several ticket sellers into one card. |
| [EventSeries.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/EventSeries.kt) | Folds runs of the same show at one venue into one card with sessions. |
| [MapPins.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/MapPins.kt) | Groups events into one pin per venue point. |
| [District.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/District.kt), [Zones.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Zones.kt) | City districts (point in polygon, search, transliteration) and "My places" zones. |
| [Companions.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Companions.kt), [Company.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Company.kt) | "Looking for company" companion events and "want to go with company" intents. |
| [Follows.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Follows.kt) | Follows and an executable description of the server's place push. |
| [EventReuse.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/EventReuse.kt) | Edit draft, "Repeat" a week later, share mode, Threads post text. |
| [QuickEvent.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/QuickEvent.kt) | Quick meetup form: templates, day chips, default times, the genre guessed from the title (`guessCategory`, stems at a word start). |
| [Announcement.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Announcement.kt) | "Paste announcement" result, fallback, hidden character cleaning. |
| [Rating.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Rating.kt), [RefundPolicy.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/RefundPolicy.kt) | Ratings and tags per category; refund policy keys. |
| [EventCard.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/EventCard.kt) | Words of the event card (`EventCardRules`): the one sentence (our `blurb`, else the first sentence of the description if it is short), the start of the description under it (for every genre, also when the import only repeated the title), the split of a description into lead and body, sessions grouped by day, the street without the venue and city. |
| [Safety.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/Safety.kt) | Shelters and the curfew note on event details. |
| [TitleRules.kt](../../core/domain/src/commonMain/kotlin/app/poruch/domain/TitleRules.kt) | Display title: de-shouting caps, «» quotes, typographic apostrophe. |

Platform code: `PoruchLog.{android,ios,jvm}.kt` are the `platformLog` actuals (Logcat, `NSLog`, `println`);
[Bytes.ios.kt](../../core/domain/src/iosMain/kotlin/app/poruch/domain/Bytes.ios.kt) copies `NSData` and `ByteArray`
with one `memcpy` (byte-by-byte bridging of an 8 MB video is millions of calls).

## Product rules encoded here

### Time

- Instants travel as ISO-8601 strings in UTC (`startsAt`, `endsAt`); each event also carries its own IANA
  `timeZone`. Parsing is tolerant: a broken date yields `null` and the event degrades (no actions, sorted last),
  it never crashes a list. `Event` parses its instants once per instance (`by lazy`).
- Two different clocks are used on purpose. Event-local time (the event's zone) decides time slots for taste
  ranking, digest windows, series days, curfew and the Threads post. Device-local time (the phone's zone) decides
  "today", "tomorrow", "this week", reminders at 18:00 the day before, and "My events" sections, because those are
  about the person's day.
- Day boundaries are computed with `atStartOfDayIn(zone)` and `plus(…, zone)`, so DST changes do not shift hours
  (for example "Repeat" keeps 19:00 across the October switch).
- Home chips: today is `[00:00, 24:00)`, tomorrow the next day, weekend runs from the nearest Saturday (today if it
  already is the weekend) to Monday 00:00. An event matches a chip when it overlaps the window, so a running
  exhibition is both "today" and "tomorrow". `startingWithin` (used to fetch more cards) only looks at starts.
- A session (concert, standup) is offered until it starts. A run (longer than 24 h) or a one-day drop-in event
  (longer than 4 h with a fair/festival/market word in the title) is offered until it ends. This is
  `Event.isListed` and it mirrors the server's `private.is_listed`, including the word list.
- `WalletTicket` counts as past three hours after the start.
- The countdown (`Event.countdown`) uses the site's formats (`until()` in `site/js/live.js`): `Clock` in the last
  hour ("за 42:15", tick every second), `Hours` within a day ("за 5 год 12 хв"), `Days` only when the caller allows
  more than a day (the big ticket passes `withinDays = 7`), `Underway` from start to end (two hours when the end is
  unknown). A cancelled or postponed event (`isCalledOff`) gets no countdown. It returns names and numbers; each app
  writes the text (`until_*` strings).
- Seats (`SeatLayout.of`) mirror the site's `seatsHtml()`: up to 40 seats are dots (via Poriad, booked outside it,
  free, then up to 12 queue dots after a dash); above 40 a meter. `taken` already includes the outside seats.
- Ticket readiness (`DraftPart.ready`) groups the editor's own `DraftField` problems into title, when, place and
  seats, so both apps light the same four marks.

### Feed and ranking

- Taste is a score, not a filter: everything found stays, only the order changes; cancelled goes last.
- The server's tier comes first, before taste and time: 0 pinned (`private.event_pins`), 1 created in Poriad by
  an organizer (`origin = 'community'`, including events without sign-up that arrive as `partner`, and "looking for
  company" rooms), 2 imported listing. It is position 16 of the discovery index (`Rankable.tier`); an older server
  without it gives pinned 0 and the rest 2. Changing the tiers needs only SQL (`private.discover_index`), no app build.
- A `partner` event (made in the cabinet without sign-up) has no room, so it is a `Listing`, but `Listing.byOrganizer`
  gives it the badge "Організатор · name" instead of "Афіша · sellers" (`Listing.badge()` / `Listing.badge` in each app's
  `Wording`).
- On an equal score the organizer's own announcement (`firsthand`: index source `instagram`, imported from the
  venue's or club's Instagram, with or without consent) goes before a listing, then time decides. Taste still wins: a higher-scored
  listing stays above it.
  Weights: interest 40, free time slot 25, crowd size 15, room with free seats 10, someone looking for company 10,
  soon (fades over 72 h) up to 10. The time key of an event already underway is "now", matching the server's
  `greatest(starts_at, now())`. Sorting is stable; do not add a secondary `startsAt` key (a long run would jump to
  the top again).
- "For you" (`TasteRanking.matches`, which feeds `suggestedIndex`, the deck and the digest lead): chosen subjects are a
  filter and the time slot only adds points. Without subjects the time slot decides. Until 20.12 a time match alone
  was enough, so an evening play counted as "for you" for someone who picked food and evenings, and the deck filled
  up with theatre. The deck has no "whole city" fallback: fewer than `DeckRules.MIN` matches means no deck.
- Felt taste (`TasteRanking.felt`, `Taste.with`): a genre with `FELT_MIN` = 2 or more saves or "going" counts as an
  interest for the digest push, «Підбірка» and its entry on Home (`AppState.feltTaste` in shared), so the push and the screen
  give the same number. It is never stored or sent to the server, and the city ranking, deck and map ignore it.
- `Listing.fromInstagram`: the listing's canonical URL is an Instagram post (source `instagram`, often placed without
  the venue's consent). Detail shows "Це ваша подія?" with a mail to `hello@poriad.app`, and the main button reads
  "Анонс в Instagram" instead of "Купити квиток". The site page does the same (`INSTAGRAM` in `worker/index.mjs`).
  Its badge (`Listing.badge` in both apps' `Wording`, `sourceNote` on the site) reads "Від людей", not
  "Афіша · Instagram": the radar picks up events that people and small venues post themselves.
- Cinema and kids categories are curated only for people who chose them (hundreds of sessions a day would flood
  every list); map, category filter and search still show them (`Taste.curates`).
- Imported listings never get room points (no capacity), which keeps imports as background behind people's events.
- Home has two worlds. "Afisha" (`HomeRules.feed`) never holds a room, whether open, full, cancelled or pinned:
  any event with a `gathering` is skipped, so a `partner` event without sign-up still stands there. The feed is
  stably sorted by tier (`HomeRules.feed(tiers)`): pinned, then organizers' events, then listings, each keeping the
  lane order; only events already present in the filtered lists take part. The "From people" world
  (`HomePresenter`) holds the people rail: every open room of the city, a pinned one first, then interests, your own
  included, so the list matches `openRooms` (which is never smaller than the list: the map does not count rooms
  without a seat limit). Rooms past `PEOPLE_SECTION_MAX` are reached through "Усі N" on the map, not the feed. A
  listing in the company rail leaves the feed, unless it is pinned. Under the rooms the same world shows the radar's
  Instagram announcements (`HomeRules.posts`: index entries with source `instagram`, all of them, soonest first,
  minus the company rail; owner 21.12: «привернути увагу до подій від людей та закладів», «усі анонси в рейці»). They
  stay in «Афіша» too. Owner 21.12: a visitor who does not know what they want gets bored after five dull titles, so
  the posts come as mood tiles, not one long rail. `PostMood.of` picks a verb from title words first (ліпка, майстер-клас
  → HANDS; лекція → LEARN; вечірка, бурлеск → PARTY; трансляція, ліга → SEE), then from the genre; KIDS stays KIDS.
  `HomeRules.postMoods` groups the posts: moods with the visitor's interests first, then bigger ones, soonest first
  inside. `HomePresenter` turns each group into a `PostMoodTile` (the three soonest listed cards for the fan, the count,
  `priceFrom` only when every card of the mood is loaded, `free` when one of them is free); a mood with no listed card
  yet has no tile. `selectPostMood` opens one mood (the same one again closes it); only then `posts` holds its listed
  cards, up to the first card not yet loaded. `HomeDiscovery` preloads `POSTS_PAGE` (48) posts plus the first of each
  mood. `nextPosts` is the next `POSTS_PAGE` ids without cards: of the open mood, or of all posts while none is open, so
  the tiles learn their prices; the apps pass it to `loadCards`. `postCount` counts every post, loaded or not.
  The "Yours" block has a budget of four rows shared by plans, waiting, deck, artist dates and
  "following".
- Duplicates: only listings at the same point and the same minute, different sources, title similarity ≥ 0.55
  (max of Dice and containment over 5-letter stems without genre words). Same-source events are never merged
  (two halls). A pinned duplicate stays the representative, then the organizer's own announcement. Unchanged lists are returned as the same object
  because the platforms compare by reference.
- Series: run after `DuplicateEvents.fold`, otherwise one session from two sellers becomes two sessions. Runs are
  grouped by exact equality of the normalized title tokens at one point; there is deliberately no similarity
  threshold (it would glue different gigs at the same venue).
- Map pins and places use coordinates rounded to six decimals as an exact key; the key is a pair, not a hash.

### Profile

- The game is private: stubs, levels and stamps are computed on the device and shown only to the person. Nothing is
  sent to the server, there is no ranking between people and no push about levels.
- A stub is a past, not cancelled meetup where the person held a confirmed seat (`gathering.joined`, not the
  organizer), or a past wallet ticket added before the event ended (`addedAt < start + PAST_AFTER`). One evening is one
  stub: a ticket for an event that is already a stub, or for the listing a joined «Йдемо разом» room points to
  (`companionOf.id`), is not counted; two tickets for the same event (or, without an event, the same title and start)
  give one stub. `Stub.ticketId` is the wallet ticket to open; `Stub.dayMonth` is the ready «dd.MM» in the event's zone (the apps can't see kotlinx-datetime); `PassLevel.number` is the level shown on the pass. Attendance can't be proven either way: a ticket added after the
  event is a memory, not a visit, and "Іду" on a listing gives no stub because only meetups have seats. A ticket takes
  its event's category when the event is known, otherwise `UNKNOWN` (counts for the level, not for genres).
- Levels by stub count: 1, 5, 12, 25 (`PassLevel.from`). Genres are `EventCategory.selectable` without cinema. The
  pass colour is the most visited genre, ties go to the latest; with no stubs, the first interest, else social.
- Stamps, all from data already on the phone: first stub; a stub starting 05:00–10:59 (event's own zone); a stub
  starting 22:00–04:59; Saturday and the next Sunday; the same place twice (place name or address, case-insensitive);
  five genres; three ratings (`myRatings`); a past own meetup with three or more people (`attendeeCount`).
- "Next genre" is the soonest listed event of a genre with no stubs yet (interests first); with no stubs at all, the
  soonest one from the interests. Only genres the feed shows the person (`Taste.curates`: kids only if chosen). An
  event already on counts as "now", so a three-week exhibition does not beat tonight's concert; ties keep feed order.
- The organizer panel counts past, not cancelled own meetups and the people on them; followers come from
  `organizer_stats` together with the queues.

### Reminders, digest, deck

- Own events and approved participation: one hour before. Saved events: the day before at 18:00 in the phone's zone;
  if that moment has already passed, one hour before with the same "in an hour" text (`tomorrowAt` is null).
  One reminder per event, "going" wins over "saved". The plan is recomputed on every app open, so the evening reminders
  of the last plan are kept on the device (`ReminderPreferenceStore.eves`): those that have fired (`ReminderRules.told`)
  get no second one an hour before. Neither do saved events with a wallet ticket: the ticket reminds by itself. Guests get only saved reminders. At most 52 are scheduled
  because iOS keeps 64 local notifications per app and up to 8 go to digests.
- Ticket reminders use ids prefixed `ticket:` and show the start time instead of "in an hour" (inexact Android alarms).
- Digest ([digest-bell.md](../digest-bell.md)): one or two bells (`DigestBell`, 14 stops from Sunday evening to Sunday
  morning, 10:00 or 18:00). A bell tells about everything after it up to the next bell or the end of Sunday
  (`DigestPeriod.window`): an evening bell starts tomorrow, a morning one at 13:00 the same day. The person drags the bells
  (`AppState.chosenBells`, stored as `device:digest_bells`); until then `DigestRules.bells` guesses from the free slots: Sunday
  evening with weekday slots, Thursday evening otherwise. `private.bell_from` and `bell_period` mirror this on the server.
  An event counts if any of its sessions falls
  in the window and in one of the person's free slots (Friday evening counts as weekend). Up to four weeks ahead, rewritten on every
  open. Fewer than three events in a window means silence. Notification ids: first bell 1–4, second 11–14
  (`WeekendDigest.slot`); the period key travels in the notification, `periodOf(id)` is only for ones set by old builds.
- Asking for the digest: `DigestAsks` allows three asks at least 14 days apart (`due`, `later`); an answer in the system
  dialog is final (`settled`). One counter for the sheet, onboarding and the deck, stored as `device:digest_asks`.
- Collection ([digest-screen.md](../digest-screen.md)): `DigestRules.collection(period, …)` is the push's set for the
  window that is not over yet (`window`): same filters (`curates`, slots), so the screen never disagrees with the push.
  Sessions that already started are dropped, rows group by local day, empty edge days are trimmed, middle ones stay.
  The lead is recomputed with `lead()`; nothing left in this window opens the next one. Weekdays without chosen weekday
  slots count weekday evenings. `DigestCollection.compact` (more than `FULL_DAYS` = 4 days) switches the day strip to
  weekday letters.
- Server digest set ([digest-angles.md](../digest-angles.md)): `DigestRules.picked(set, …)` shows exactly the sessions the
  push counted (`DigestSet.ids`) that are still ahead, matched through merged duplicates and session ids, even beyond the
  window (`rare`, `fresh`). Fewer than `SET_DAYS_FROM` = 6 events or more than a week: no `days`. Nothing left: the
  ordinary `collection` for the set's kind.
- Genre tiles in «Афіша»: `HomeRules.genres` gives the city's
  genres for the next seven days by count while the person has fewer than `GENRES_UNTIL` = 3 interests (chosen ones
  stay among the tiles so they can be undone).
- Deck: next seven days, no cinema, at most three of one category in a row, fewer than four events means no deck.

### Weekend trips

Which trips exist is the database's call (`private.trip_matches`, see [how-it-works.md](how-it-works.md)). The phone
only decides how to show and keep them:

- Every trip time is Europe/Kyiv, whatever the phone's zone (`Europe/Kiev` where the phone's tzdata predates 2022b). The apps format with
  `TripRules.zoneId`.
- The default weekend is the first one whose Saturday is still at least a day away.
- «Потяг в обидва боки від» (`trainsFare`) needs both fares; «Разом від» (`total`) also the event price (0 for free
  entry).
- `nightRide`: the train is on the way between 00:00 and 05:00 Kyiv («спиш у вагоні»). `outWhen` names the way there:
  night if it is a night ride, else morning before 12:00, day before 17:00, evening after.
- `saturday` is the weekend of a Saturday or Sunday event. `saleFrom` returns a run's sale day only while it is after
  today in Kyiv: a stored copy of a trip keeps the day after sale has opened.
- `sameTrains` / `sameBack`: same event and time, home, way there and chosen way back. The chosen run is looked for in
  every slot: after a Sunday event the slot depends on the arrival day. A train is the same as in `check_trips`: the
  same departure and an arrival within 30 minutes. Only such an answer may replace a saved copy. `SavedTrip.broken` is the state worth telling (not `OK`, not `UNKNOWN`);
  `stands` says whether the person can still go (`OK`, `UNKNOWN`, `OFF_SALE`: no seller has the event, but a ticket may already be bought).
- `TripRules.link` is the only gate for an address opened from a trip: it must start with
  `https://booking.uz.gov.ua/`, so no other host, userinfo or port gets through.
- `TripBackKind` is only the slot of the toggle. The word comes from the real departure (`backWhen`): a «night» slot
  leaving between 05:00 and 21:00 says Saturday or Sunday, a «Sunday» train leaving on Monday says «у ніч на понеділок».
- A saved trip lives until its chosen train is home (`live`).
- Reminders (`ReminderRules.trips`): `trip:<eventId>` at 18:00 the day before departure (`eventDay` is set when the
  event is not on the departure day), `trip-sale:<eventId>` at 09:00 on the day both directions are on sale. Only for
  trips that `stand`. Events passed to `plan(trips = …)` get neither the «tomorrow» nor the «in an hour» reminder.
  A trip silences them (`tripCovers`) only if its eve reminder was or will be shown: it was saved before that moment.
  `tripEve` is that moment while it is still ahead and reminders are on («Нагадаємо в пʼятницю о 18:00»).
- `TripMap` draws the outline from the approved mockup in a 600 × 408 box with an equirectangular projection;
  `labels` keeps the labels that overlap neither each other nor another city's dot, earlier ones first. `way` is the
  route curve as a polyline, so both apps draw the same one. `captions` places the measured labels: right, left, above or
  below the dot, the first side that `labels` accepts inside the box. Empty cities and the route are avoided when there is a
  choice and covered when there is none; the first label (the chosen city) is always placed, the others may get null.
  `rings` are the empty cities worth drawing: a ring under a placed label is left out.

### Safety, legal, money

- Minimum age 18 everywhere; organizers may narrow the range, never below that. Age math matches the database `age()`.
- Contact links are only checked for shape (https, no spaces, ≤ 500 chars); `ContactRules.host` strips userinfo and
  port so `https://t.me@evil.example` shows `evil.example`.
- A listing's foreign description is shown only up to 200 characters (copyright, docs/event-ingestion.md §8) and a
  listing always shows its source name (attribution is the condition to show it).
- Links in a description: `http(s)://…` addresses and `@nick`, which always means Instagram
  (`https://instagram.com/<nick>`): gift pages and the `instagram` import copy their text from Instagram posts, and
  organizers write the same way. A nick is `[A-Za-z0-9._]`, at most 30 characters; a letter, digit, `_` or `.`
  right before `@` makes it an email, not a nick. Trailing dots are not part of a nick, and trailing punctuation
  (`.,:;!?…)]}'»`) is not part of an address. Other schemes stay text. Android shows the parts with
  `LinkAnnotation.Url` (`DescriptionText` in `ui/Components.kt`), iOS with `AttributedString.link` (`DescriptionText`
  in `Features/Detail/DetailSheets.swift`), both on the event details and in the deck's description sheet. The web
  copy is `linkify` in `site/js/poriad.js` (the `/e/` page and the listings dialog): it matches the raw text and
  escapes every piece, links get `target="_blank" rel="noopener nofollow ugc"`. Change both together;
  `worker/linkify.test.mjs` runs the same cases as `DescriptionLinksTest`.
- Curfew note: only for events that end within four hours before curfew or during it, and not for runs longer than 12 h.
- "Paste announcement" strips invisible characters (tags, zero width, bidi, private use) the same way as
  `supabase/functions/parse-announcement/announce.ts`.
- `Event.addressLocked` (hidden address and you are not the organizer or approved): the coordinates are a coarse cell,
  not the place. No pin, mini-map, route, "on map", distance or venue grouping for it; the Threads post uses the city.
- Payment numbers in chat are detected like the server's `private.has_payment_details` (UA IBAN, or 13–19 digits
  with a valid Luhn check).

## Conventions

- Server strings stay at the boundary: every enum carries its `key`. `fromKey` returns `UNKNOWN` (or `null`, or a
  safe default) for values from a newer server instead of failing; `UNKNOWN` entries are never selectable or sent back.
- Limits that the server also enforces are constants here (`EventRules`, `CompanionRules`, `ChatRules`,
  `RatingRules`, `ZoneRules`...). A migration that changes a number must change the constant too.
- Errors: logic throws `AppFailure(AppError)` via `fail()`. Screens map `AppError` to localized text. Any other
  exception passed to `asAppError()` is treated as a bug and reported.
- Rules are `object`s with pure functions taking `now: Instant` and a zone; nothing reads the clock itself.
- Interfaces implemented in Swift must not use `read`/`write` method names when another protocol already has them:
  Kotlin/Native would rename `write(value:)` and break existing iOS conformances (`DeviceTouchStore`, `ZoneStore`,
  `GuestArtistStore`). `ChatNotifier.notifyMessages` is not called `notify` for the same reason.
- `District` and `DraftMedia.Local` have hand-written `equals`: by OSM id, and by file key (the creation fingerprint
  must not depend on bytes).

## Logging, analytics, privacy

- `PoruchLog` is off outside debug builds. Never log passwords, tokens, emails or request bodies; ids only through
  `shortId()` (8-char prefix). Messages are lambdas so nothing is formatted while disabled.
- `PoruchLog.e` appends only the exception class, never its message (Ktor messages carry full URLs with ids).
  `Throwable.summary()` adds the gist of a JSON parse error without the JSON.
- `i`, `w` and `e` also go to Crashlytics breadcrumbs when the platform sets `breadcrumbs`; `report()` sends a
  non-fatal with a stable issue name (no ids or free text) for unexpected failures only.
- `PoruchAnalytics.track` sends only action names and coarse dimensions (category, city); no emails, names, texts or
  ids of people and events. Setting `collection` invokes it immediately with the current `enabled`.

## Gotchas

- `Event` has exactly one of `gathering` / `listing` set; both null means a corrupted row shown without actions.
  Participation fields live in `Gathering` so a poster can never say "1 seat left".
- `Gathering.goal` is the "gather or cancel" threshold ([gathering.md](../gathering.md)). `stillNeeded` ("k more") is
  `goal.min − attendeeCount`, never below 0, the same number the site shows. `gatheredSoFar` is null while nobody has
  signed up, so screens say "Збираємо N" / "Ще N до …" instead of a zero, like the seats on the stub. `UNMET` always comes with a cancelled
  event, so `isCancelled` already covers it; apps only show the reason.
- `EventIndexEntry.isCancelled` is always false (the server indexes only published events); keep new index fields
  minimal, each one is multiplied by every event in a city.
- `Listing.state` is computed at construction from `ImportStatus` when the server lacks it; `copy(status = …)` does
  not recompute it.
- `EventDraft.toString()` is the creation idempotency fingerprint (`PersistentCreationIdentity`), so every field,
  including future ones, counts.
- `FollowRules.canFollowPlace`: news about a venue come from the listings, and those exist only in `HomeLocation.covered`,
  so a card from a trip-only city has no «Стежити» for its venue.
- `FollowRules.placePush`, `isNew` and `mayPushPlaces` are not called by the app; they describe the server's
  `private.notify_place_follows` and are kept in sync by `FollowRulesTest` and `supabase/tests/follows.sql`.
- `HomeLocation.around` uses a 25 km circle from the city centre (`ponytail:` marked), and `mentioned` matches city
  names by a rough stem.
- Zone circle keys format coordinates like the server's `to_char(…, 'FM90.000')`; a different format resets the
  zone's `created_at` on every sync.
