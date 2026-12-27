# iOS app (`iosApp/Poruch`)

Native SwiftUI client for «Поряд» (code name Poruch). iOS 17+, Swift 5 language mode. All business logic,
networking, caching and state live in the Kotlin Multiplatform framework `Shared`; Swift renders state and
wires platform services. There is no Swift API client and no duplicated validation: rules come from Kotlin
(`EventRules`, `AccountRules`, `ReminderRules`, `DeckRules`, ...).

Build and environment basics are also in [iosApp/README.md](../../iosApp/README.md). Product docs live one
level up in [docs/](..), e.g. [design-system.md](../design-system.md), [analytics.md](../analytics.md),
[push-setup.md](../push-setup.md), [ticket-wallet.md](../ticket-wallet.md).

## Layout

| Folder | What lives there |
| --- | --- |
| [App/](../../iosApp/Poruch/App) | `PoruchApplication` (`@main`), `RootView` (tab bar, four `NavigationStack`s, root sheets), `AppModel` (bridge to the Kotlin store), `RootScreenModel`, `KeychainSessionStore`, `Copy` (generated strings), `Wording` (`AppNotice`/`AppError` → text). |
| [DesignSystem/](../../iosApp/Poruch/DesignSystem) | Tokens (`Palette`, `PoruchFont`, `Space`, `Corner`, `Elevation`, `Motion`), ticket shapes, buttons, chips, fields, rows, cards, banners, coach marks, generated icons, date/price formatting helpers. |
| [Features/](../../iosApp/Poruch/Features) | One folder per area: `Home`, `Discovery` (map tab), `Detail` (event, chat, media), `Editor`, `MyEvents`, `Wallet` (tickets), `Account` (auth, profile, follows, places), `Artist`, `Trips` («Куди завгодно»), `Onboarding`. |
| [Platform/](../../iosApp/Poruch/Platform) | Wrappers over OS services: push and local notifications, MapLibre map and snapshots, location, image cache, calendar/share/maps hand-off, Apple/Google sign-in, `onSettled` debounce. |

Generated files — edit the generator, not the output:

- `App/Copy.swift` ← `tools/generate_copy.py` from `androidApp/src/main/res/values/strings.xml` (same keys as `R.string.*`; plurals via `ukrainianPlural`: the lowest-numbered `%N$d` is the count `n`, every other
  positional argument is a parameter `aN-1`; an unnumbered `%s` in a plural is an error).
- `DesignSystem/PoruchIcons.swift` ← `tools/generate_icons.py` (one geometry source for Compose and SwiftUI).
- After adding/removing Swift files run `python3 tools/sync_xcode_sources.py` (rewrites the target's source list).

## Bridging the Kotlin store

`AppModel` ([AppModel.swift](../../iosApp/Poruch/App/AppModel.swift)) owns `AppGraph` (and therefore `PoruchApp`,
the Kotlin store). It is created once as a `@StateObject` on the `App` and lives for the whole process.

```
PoruchApp (Kotlin, StateFlow<AppState>)
 ├─ app.observe ──────────────▶ AppModel.apply ─▶ @Published mirrors + RootScreenModel (@Observable)
 ├─ HomePresenter.observe ────▶ HomeScreenModel      (lazy on AppModel, process lifetime)
 ├─ ExplorePresenter.observe ─▶ ExploreScreenModel   (lazy on AppModel, process lifetime)
 ├─ MyEventsPresenter.observe ▶ MyEventsScreenModel  (lazy on AppModel, process lifetime)
 └─ DetailPresenter.observe ──▶ DetailScreenModel    (@StateObject per event screen)
```

### Lifecycle contract

Every `observe(onChange)` returns a Kotlin `Subscription`; whoever stores it must `close()` it.

- **Callbacks arrive on the main thread** (Kotlin `Dispatchers.Main`); `AppModel` additionally applies each
  state via `DispatchQueue.main.async`.
- **Capture `self` weakly.** The subscription's coroutine lives in the presenter/store scope, which the Swift
  wrapper owns; a strong capture is a retain cycle across the bridge.
- **`AppModel`**: `start()` is idempotent (guards on an existing subscription); `scenePhase == .active` calls
  `start()`, `.background` calls `stop()`. `deinit` closes the subscription, cancels `NWPathMonitor` and
  closes the graph. The network monitor is started once in `init` because a cancelled `NWPathMonitor`
  cannot be restarted.
- **Splash** (`SplashView` in `PoruchApp.swift`): the graph is built in `AppModel.init`, and the core starts the home
  request there, so data loads under the splash. It plays the `intro` marker once, then loops `idle` until
  `RootScreenModel.launchReady`, and leaves after 3.5 s whatever the state.
- **Home / Explore / MyEvents / Profile screen models** have no `deinit`: they live as long as `AppModel`, and a
  `@MainActor` class cannot close the subscription from its nonisolated `deinit`. Do not create them per view.
- **First frame from the core, not `Empty`.** A presenter whose `StateFlow` starts from `derive(app.state.value)`
  (Detail, MyEvents, Profile) gives its model that value in `init` (`presenter.state.value as? …ScreenState`); the
  `observe` callback lands a main-loop tick later. «Мої події» used to draw `Empty` first (a guest with nothing saved):
  that empty state was swapped out under an animation before it was ever placed and flew in from the top-left corner.
- **`DetailScreenModel`**: one per event screen, created in `EventDetailView.init` via
  `StateObject(wrappedValue:)` (evaluated once per view identity). Teardown is its `deinit` —
  `subscription.close()` then `presenter.release(keepSlot:)` — **not** `onDisappear`, which also fires when
  another screen is pushed on top. The store has a single "open event" slot: a screen returning to the top
  calls `screen.reopen()`, and "On map" hands the slot to the map (`handedOff`).
- Kotlin `suspend` functions are called from the main thread only, through `@MainActor` wrappers on
  `AppModel` (`reloadAll`, `reloadEvent`, ...), never directly from `.refreshable`. They do not throw to Swift:
  failures surface as `state.notice` and the root banner.
- Kotlin callbacks passed to one-shot APIs (`resolveAddress`, `resolveTimeZone`, `zoneAudience`,
  `searchAddress`) outlive the Swift `Task` that issued them, so `Task.isCancelled` is meaningless inside;
  stale answers are dropped by comparing the coordinates they were asked for.

### Avoiding redraw storms

Each store emission is a new `AppState`, and every read of a Kotlin list crosses the bridge.

- Screens read the model through `@Environment(\.appModel)` (an implicitly unwrapped environment key), not
  `@EnvironmentObject`, so they don't subscribe to `objectWillChange`. The key is IUO because force-unwrapping
  in the getter crashed before the first write.
- `RootScreenModel` and the screen models are `@Observable`, so a view re-renders only for the fields it reads.
- `AppModel` mirrors only what is needed (`mapEntries`, `cards`, `cardsByID`, `savedIDs`, `waitlistedIDs`),
  rebuilds them only when `indexVersion`/`feedVersion` change, uses `Set`s for membership tests, and assigns
  `@Published` values only when they differ.
- `HomeView`, `DiscoveryView`, `MyEventsView`, `EventDetailView` are `Equatable` and used with
  `.equatable()`: `RootView` recreates their closures on every emission. Inside an `Equatable` view, read state
  into a local before a `ForEach`; a closure that only touches `self` is treated as unchanged.
- Kotlin interfaces (e.g. `AppNotice`) bridge as protocols without `Equatable`: compare by reference, or copy
  into a Swift value (`Notice`) for `animation(value:)` / `task(id:)`. Kotlin enums are not exhaustive in Swift
  and not `Codable`: use lookup tables keyed by `.key` and persist the key string. Kotlin classes have no
  identity for `sheet(item:)`: wrap them (`EventRoute`, `PayTermsTarget`, `RepeatDraft`, `DeckCards`, ...).
- Kotlin/Native renames clashing members: `SecureSessionStore.write(value:)` is implemented as
  `write(value_:)` because `PendingUnregisterStore` declares a method with the same name.

## Navigation

`RootView` ([PoruchApp.swift](../../iosApp/Poruch/App/PoruchApp.swift)) holds four explicit `NavigationPath`s
(home, map, my events, profile) and a custom `PoruchTabBar`; the system tab bar is hidden.

- `PoruchTabBar` is one dark ticket (`Palette.tabBar` in both themes, 64 pt, radius 22) with the «+» stub on the right
  (`paint(.art)`, 66 pt, notches and perforation like `TicketShape`). The stub paint is a shape over the whole ticket,
  and the tab row is clipped at the stub, so the spring overshoot of the selection hides under it. The selected tab
  sits on one cream mini-ticket (`SelectedChip`) that moves by index with `.spring(response: 0.5, dampingFraction:
  0.68)` and lands from −7° / 0.92 via `keyframeAnimator`; with Reduce Motion it jumps and «+» does not turn. The
  shadow comes from a static shape behind the bar, so the moving chip does not re-render it. Labels grow up to
  `.xxLarge`, never wider than the chip; above that only icons stay (Large Content Viewer keeps the names).

- Explicit paths instead of `navigationDestination(isPresented:)`: after `dismiss()` SwiftUI did not always
  reset the binding. Jumps across tabs (`showMap`, push taps) reset paths themselves rather than calling
  `dismiss()` in the same transaction, which SwiftUI dropped.
- Push and deep links reuse the same stack slot, so destinations carry `.id(route)` — otherwise SwiftUI keeps
  the previous event's state.
- «Підбірка» is `CollectionRoute(kind, from, digest)` on the home stack (`Features/Collection/CollectionView.swift`;
  `CollectionScreenModel` closes its subscription and presenter in `deinit`). Digest and win-back taps reach it through
  `PushDelegate.open(eventId: collectionPrefix + period key)`, the same prefix trick as wallet tickets; a server digest adds
  `:<set id>`. Without
  a push it opens from `CollectionEntries`, the first block of «Афіша».
- A screen hides the tab bar with `.hidesTabBar()` (preference `HidesTabBarKey`).
- `UINavigationController` is extended to re-enable the edge-swipe back gesture when the bar is hidden, and on
  iOS 26 the full-screen content swipe; it yields to horizontal scroll views, sliders, switches and the map.
- Sheets presented from any tab are closed through the key window's root controller
  (`dismissPresentedSheets`), since each tab has its own SwiftUI flags. SwiftUI drops two presentations started
  in one transaction: chain them via `onDismiss`.
- `onOpenURL` handles, in order: shared ticket files, Google sign-in callbacks, event links
  (`poriad.app/e/…`, `poriad://event/…`) and Supabase auth callbacks.
- iOS 18 zoom transitions (`morphSource` / `morphDestination`) exist but are switched off (`morphs = false`);
  on iOS 17 they are no-ops. `MorphLanding` works around FB21961572.

## Design system

Tokens mirror `androidApp/.../ui/Tokens.kt`; spec in [design-system.md](../design-system.md).

- **Colour**: `Palette` uses dynamic light/dark `UIColor`s. For rasters and map styles resolve with
  `resolvedUIColor(_:_:)` / `Color.resolve(in:)` — `UIColor.resolvedColor(with:)` returned the light variant on
  iOS 18, and rasters never re-read dynamic colours. Text colours keep ≥ 4.5:1 contrast (`accentText` for small
  text). Category hues are lookup tables shared with Android.
- **Type**: system font for UI text; Sofia Sans Condensed / Extra Condensed (`Fonts/`, SIL OFL) only for event
  titles, headers, stub time and stamps. All custom fonts use `relativeTo:` to keep Dynamic Type; a system font at
  the preview's exact size goes through `.textFont(size, weight)` (a `@ScaledMetric` relative to the nearest style),
  never `.font(.system(size:))`.
- **Spacing/shape**: `Space` (4-pt scale, `page` = 16), `Corner` (`pill` = 999, `panel` = 28), `Elevation` (single
  soft shadow). A panel floating over content (sticky bar, toast, ready bar, map card, wallet ticket) uses
  `.floating()` (`Palette.shadowFloat`); colours outside the palette (stamp inks, paper rule, settings switch) live
  in `Palette` too.
- **Motion**: `Motion.quick` (≤ 220 ms easeInOut) and `Motion.spring`. Animate via `withMotion {}` and
  `.motion(value:)`, which respect Reduce Motion.
- **Accessibility**: `tapTarget()` gives ≥ 44 pt and must sit inside the button label (SwiftUI ignores padding
  outside it). Dynamic Type is capped only where layout would break (tab bar labels at `.xxLarge`, then icons only; ticket stubs, map
  cards, badges); accessibility sizes switch rails/grids to one column. Banners and deck answers are announced
  to VoiceOver.
- **Components**: tickets (`Ticket`, `TicketShape`, `StampDrop`), cards (`EventCard`, `EventHeroCard`,
  `EventMapCard`), rows, chips, fields (`DateTimeField`, `BirthDateField`), `PromptSheet` (every question is a
  bottom sheet, never an `alert`), `NoticeBanner` (`.notice(_:)`), `EmptyState`/`OfflineState`, coach marks
  (`.coachTarget` + `.coachMarks`). Imported listings must always show their source.
- Status-bar inset is measured from the window (`tracksStatusBarInset`), not with a `GeometryReader` wrapper
  (broke horizontal rails, caused AttributeGraph cycles).

### Live «Корінець»

The app follows the approved preview v3 ([design-live.md](../design-live.md), `.impeccable/mocks/live-app/`).
Rules every live component keeps: it moves only on real data, only while visible, a touch stops a loop for good, and
Reduce Motion shows the final frame. Screen transitions stay standard (`NavigationStack`, `.sheet`, swipe back).

- **Tokens** (`DesignSystem.swift`): `Palette.paper` / `paperInk` / `paperInkSoft` are the cream ticket face and its
  print in both themes; `paint(category)` / `paintInk(category)` are the genre paint and the print that sits on it;
  `PanelTone` (`.deep`, orange, blue, yellow, violet) gives the big panels' fill and text.
- **Components** ([Live.swift](../../iosApp/Poruch/DesignSystem/Live.swift)): `liveWhileVisible` (on screen,
  ≥ 35 % inside the scroll view by an `onGeometryChange` frame check on every version — iOS 18's
  `onScrollVisibilityChange` together with `onAppear` marked items below the fold as visible — and the scene active;
  `PeoplePanel` also stops under `homeCovered` sheets and on the other home world), `CountdownChip` (a `TimelineView` that
  ticks once a minute, every second in the last hour, and stops off screen), `RollingNumber`, `SeatDots` /
  `SeatMeter` from the core `SeatLayout` (seats taken outside Poriad are a muted fill, never an outline, so they don't
  read as free), `GoingStamp`, `InkStamp` («Ви організатор» / «За посиланням»: ink, slaps in 620 ms after the ticket
  appears), `GenreTag`, `StubTicket` (paint stub with the time + cream
  face), `FlowRow`. VoiceOver reads the countdown and the seats as one sentence each
  (`countdownText`, `seatsSentence`); tickets combine into one element via `ticketAccessibility`.
- **Detail**: a guest sees the calm card, the same structure as on Android ([android-features.md](android-features.md),
  `detail`): `CardTicket` (cover, title, one-line date stub), `CardSections` (start of the description, then a quiet list of
  `CardRow`s: company or seats, place, one action) and
  `CardSheets` (about, place, people, sellers, dates; genre-tinted band with the perforated edge). The parts inside the sheets are
  in `DetailGuestSections`, `DetailListing`, `DetailSafety`; `HallSeats` is shared with the organizer view.
  The sticky bar's big word is `DetailScreenState.guestBar` from the core (`detailBarText`); under it a listing with a
  price shows where tickets come from (`badge`), otherwise the state hint (`seatsSummary`), as on Android.
  `similarRail` («Схоже цими днями») draws `GridTicketFace`, shared with the city grid, with price and source and a calmer, tinted stub (`priced`). Each
  ticket's zoom id includes the opened event, since one event can be in the rails of several stacked cards.
- **«Куди завгодно» on Home** (`HomeTrip.swift`): between «Ваше» and the genres, one button to the list on the card's
  weekend. `ScrollView` does not anchor the position, so `HomeTripSlot` shows a late card only when the page is at the
  very top or its slot is below the visible area, and otherwise waits for one of the two; once shown, scrolling never
  removes it.
- **Home** (`HomeWorlds.swift`): two worlds. Both big counts are `BigCount`: the number shares its baseline with the
  caption's last line, and each caption line is its own `Text` in a frame one line high (0.98 / 1.02 of the size, as in
  the preview), since iOS 17 cannot set line height below the font's own. «Афіша» is the day panel (`dayChips`, `day`, `dayCount` from the core)
  with a rail of tickets; «Від людей» puts the city's open meetups first (count, tickets, «Усі N»), then the Instagram
  announcements of venues and people as mood tiles (`PostMoodGrid`, two per row, one at accessibility sizes: a fan of the three soonest flyers, the verb, «N анонсів · від N ₴», «найближче …»); the open tile unfolds a rail of `PostFlyer`s right under its row (as on Android). Tearing a «Хочу» tab off a flyer calls `toggleSaved` and stamps «Хочу!» (`GoingStamp`); tearing again puts the tab back. The grid's and the rail's `onAppear` load `nextPosts`; the tab badge adds `postCount`. Then the orange
  panel with the fan of example meetups; with no meetups the announcements come first, and with neither the fan stands alone on top. The fan deals once per app
  launch and only when on screen; seat filling and the tour also run only on screen. Each fan ticket is one
  `drawingGroup` layer with a paper drop (`StubTicket(drop:)`, an offset silhouette, no blur), its content does not
  animate on a regroup and it does not shrink on press: a blurred shadow or animated content on a rotating ticket was
  re-rasterized every frame and dropped frames (same approach as Android). Accessibility sizes switch rails
  to wrapped text and grids to one column.
- **Map** (`EventMap.swift`, pin bitmaps in `MapImages.swift`): stub pins, a glow per genre, 3D buildings in tilt only, light columns over events that
  are underway, the «Встигнути з» carousel.
- **Create** (`CreateLive.swift`): the choice sheet, the draft ticket above the form, template mini-tickets, the
  readiness bar.
- **My Events** ([MineLive.swift](../../iosApp/Poruch/Features/MyEvents/MineLive.swift)): the nearest event is a big
  panel (violet if you go, blue if you organize, with `MyEventsScreenState.queueOf` for queue seats and the first join
  request), the rest are stub rows, past ones are cards with one action, wallet tickets are a stack that spreads on
  touch. The title, the saved trips and the chips are the top of the same `ScrollView` as the list, so they scroll away
  with it. If the tab changes when they have all scrolled away (`ticketAdded`, `showOrganizing`), the screen returns to the
  top, as on Android; while any part of them is visible, it stays where it is. Saved trips (`RootScreenModel.savedTrips`, by
  departure) sit above the chips on every tab: one takes the full width, several are a horizontal strip.
- **Organizer detail** ([OrgDetail.swift](../../iosApp/Poruch/Features/Detail/OrgDetail.swift)): when
  `DetailScreenState.organizer` and the event is not a listing, `EventDetailView` shows `orgSections` instead of the
  guest sections: the hall (`HallSeats` from `seats`: via Poriad = paint + initial, or a person glyph when the name
  is not known, i.e. attendees not loaded or past the list; outside Poriad = muted fill + glyph; queue seats after a
  dash; faces), join requests as tickets (decline : approve = 1 : 1.35; decline after confirmation), questions, the chat card (`chatUnread`), ratings once it ended, facts,
  then edit / cancel (edit only before the start, from full details). The sticky bar shows `orgBar` from the core (seats left or the queue),
  and its button is promote / share with a friend, «Повторити» after the end (`canRepeat`, `repeatDraft`) or a disabled
  «Скасовано».
- **Chat** ([ChatView.swift](../../iosApp/Poruch/Features/Detail/ChatView.swift)): the header carries the event stub
  (day and time); `ChatRoute.fromDetail` makes a tap go back instead of opening the details a second time. Messages of
  one author within 5 minutes form a group: name on the first (not in a question thread), avatar and time on the last.
  For a guest the organizer's messages get the genre tint and the «Організатор» badge. A long press opens a sheet
  (copy, report, block, delete with the confirmation inside the sheet); report and block open after it closes
  (`afterMenu` in `onDismiss`), since SwiftUI drops a second presentation in the same transaction. VoiceOver gets the
  same actions through the rotor. New messages rise in with `Motion.bounce`; Reduce Motion skips it.
- **Profile** ([ProfilePass.swift](../../iosApp/Poruch/Features/Account/ProfilePass.swift),
  [ProfileGame.swift](../../iosApp/Poruch/Features/Account/ProfileGame.swift)): `ProfileScreenModel`
  (`ProfilePresentation.swift`) wraps the shared
  `ProfilePresenter`; the screen computes nothing and reads no `AppModel.state`: account, recovery, age, follows and
  interests come in `ProfileScreenState` (a guest gets them too). The pass is a cream `TicketShape` with a stub in the paint of
  `pass.color`: level number (`ordinal + 1`, «0» before the first stub) and its name; a guest gets «№» and the sign-in
  button. The tape fills once per launch. The blue organizer panel appears only when `organizer != null` and sets
  `RootScreenModel.showOrganizing`, which switches «Мої події» to «Організовую». Stubs drop as a pile once per launch when
  first visible (`liveWhileVisible`); the pile is a `ZStack` of only its top spots, and a tap swaps it for a lazy
  horizontal strip of the whole history (`matchedGeometryEffect` carries the top stubs over); «Стосом» folds them back; each stub is one `drawingGroup` layer with an unblurred drop, like the fan on Home. A stub without `eventId` opens its wallet ticket.
  Stamps cycle four inks among the earned ones; a tap slams an earned stamp again (none under Reduce Motion). The
  gear opens `SettingsView` (switches, password, blocked list, about, sign out with a confirmation sheet, delete).
  «Так вас бачать» (`EditProfileSheet`) shows a live person card above the fields.
- **Sign-in** ([AuthView.swift](../../iosApp/Poruch/Features/Account/AuthView.swift)): the violet `AuthTicket` appears
  only where there is something to write on it: code, age, name and «Готово». Email, password, recovery, «Лист уже в
  дорозі» and `NewPasswordView` have a plain `AuthHeader`, and the first step fits an 844 pt screen without scrolling.
  The step is derived from the session (`askBirthDate`, `askName`, `finished`) and local flags. The ticket prints top
  to bottom when it appears (an animated `clipShape`, not `.mask`: under the mask the code digits past the fourth
  stopped drawing; −14 pt offset, 0.5 opacity, 550 ms) and stays the same view for the following
  steps. The code step has `AccountRules.CODE_DIGITS` cells in the stub over an invisible `.oneTimeCode` field (up to 10
  digits; cells shrink to fit 320 pt) and submits on the last one; a right code tears the stub off and drops the «Ви з нами» stamp. After Apple, Google, a password or a new password the
  ticket prints straight on the next step and the stamp drops about 600 ms later. `InvalidCode` shakes the ticket and
  shows the error under it instead of the banner. With Reduce Motion the ticket and stamp appear at once. The sheet
  does not close by itself: the last step is «Готово» with «Далі». The new-password sheet is held by local state, so
  it stays open after saving and prints its own «Готово» ticket.

### «Куди завгодно» (`Features/Trips`)

Weekend trips by direct train ([domain.md](domain.md) "Weekend trips"). `TripsRoute(source, saturday)` is the list,
`TripRoute(home, eventId, source)` one trip; `.tripDestinations(app:path:)` registers both on the home, «Мої» and profile stacks (the profile one for «Поїхати» in `FollowsView`).
The screen models only forward to the shared `TripsPresenter` / `TripPresenter`; what each state means is in
[android-features.md](android-features.md) (`trip`), and the two apps show the same thing.

- **List.** `TripTicket` keeps its stub at 72 pt, because the words need the width; at accessibility sizes the stub moves to
  the bottom (`Ticket(vertical: true)`), or long words would break by letters. The header is pinned, so its text stops growing
  at `accessibility2`. A tap on a map dot selects the city and calls `scrollTo` *without* an anchor, which moves the list only
  when the ticket is not fully visible. The city is the `id` of its ticket; the map has an `id` of its own.
- **Map.** `TripMapView` draws `TripMap` in a `Canvas`. Swift gets no Kotlin default arguments, so `captions` takes the
  measured label sizes, the dots, the empty cities and the route; a null box means the label is not drawn. `Canvas` cannot
  stroke letters: the halo is the same label drawn twelve times around in the land colour, clipped to the land. The route
  and the chosen dot animate through `Animatable`; a new city is a new view identity, so its route starts from zero.
  VoiceOver skips the map, the tickets say everything it shows.
- **Trip.** `canBuy` says whether a broken trip still offers anything and `SavedTrip.stands` whether it still reminds; do not
  test `broken` for that. «Не знайшли в продажу» is a neutral note, not a danger one.
  A UZ address is opened only after `app.tripLink` has returned it. `scrolled` and `passed` are flags from
  `onGeometryChange`, not offsets, so scrolling does not re-render the screen. At accessibility sizes the poster stands above the
  event's words, sums go under their labels, and a chip wider than the row shrinks its words.
- **«Купити квиток»** is the event card's own «Квитки» sheet: `TicketsSheet` and `YourTickets` (`DetailListing.swift`) with
  `from=trip`. `TripTickets` owns a `DetailScreenModel` exactly while the sheet is needed, because the opened event has one
  shared slot and an event card pushed from here needs it. So each opening counts one `event_view`. If the screen goes away
  while the sellers load, the sheet never appears; if they are gone, the event card opens; a failed load shows its reason.
  An empty `event_details` answer is a failure too («Подія недоступна»). The root notice and the screen's own never show
  the same text twice: `TripTickets` raises its notice only when the root one says something else.
  «Купили квиток?» is deliberately not asked here: a saved trip has its own reminders.
- **Time and dates** come from `Wording.swift` (`tripClock`, `tripMoment`, `tripTimes`, `tripWeekend`, `tripRemind`), always in
  `TripRules.zoneId`. They glue a day with its hour and a number with its month with `U+00A0`; a range of days also has word joiners
  (`U+2060`) around the dash, where iOS would break the line.
- **Reminder promise.** `.readsPermission` reads the permission on appearance, on return to the app (the system question
  included) and after a save. «Нагадаємо в …» needs `.authorized`; provisional permission delivers silently and promises nothing.
  Only the line under «Зберегти поїздку» about the sale day also shows while the question is still ahead, because
  saving asks it.

### Onboarding with roles

`OnboardingView` takes its path from the core: `OnboardingFlow.steps(purpose, canFollow, askPush)`. «Що вас сюди
привело?» sets a `Purpose`; `find` goes through interests, times and follows, the others through `kind` /
`startSmall` / `often` / `tools`. The push step appears only when `NotificationPermission.askable()`.
Each step reports `onboardingStep(step, detail)`. For roles with `endsInCreate`, `finishOnboarding(... start:)` puts a
`CreateStart` into `AppState.createStart`; `RootView` watches its mirror `RootScreenModel.createStart`, takes it
(`createStartTaken()`) and opens `EventEditor` with
the template, seats, address-for-members and approval already set (`CreateStart.applyTo` from the core in
`EventEditorModel.begin`, skipped when a draft is being edited or repeated). Demo cards on the `tools` and push steps (`OnboardingRoles.swift`) are illustrations with
fixed copy, hidden from VoiceOver where they repeat the text.

«Де шукаємо?» (`OnboardingStep.city`, [OnboardingCity.swift](../../iosApp/Poruch/Features/Onboarding/OnboardingCity.swift))
has four phases in `CityAnswer.place`: `ask` (teal `CityCard`, a bobbing pin with blinking mini tickets, «Визначити,
де я» + «Обрати місто», no «Далі»), `finding` (two ripple rings, at least ~800 ms), `found` (the pin lands with a
squash, the «Ваше місто» stamp drops in, «Інше місто» link) and `pick` (the card shrinks to ~214 pt, `CityTiles`:
the covered cities as `GenreTile`s plus «Інше місто», which opens a search wired to `searchCity` and shows
`RootScreenModel.citySuggestions` as chips). The step owns its own `LocationFinder`, not the root's: it awaits
`$settled`, and a denial or failure (or the geocoder's «Поруч зі мною» stub) lands in `pick` with a notice instead of
the body text. Every choice calls `chooseCity(city, located:)` right away and is reported as `CityChoice`
(`located` / `picked` / `searched`); «Далі» with nothing picked keeps the current city as `kept`. The answer lives
in `OnboardingView` state, so going back to the step keeps it. FOLLOW then shows that city's districts, and the push
demo names it (`onboarding_push_artist` when `HomeLocation.where(city)` knows the city, `onboarding_push_near_in`
with the district picked on FOLLOW, the first one if none was picked). Reduce Motion stops the loops (`TimelineView` paused) and shows each phase at once; at
accessibility text sizes the card reserves room under the text for the pin, so the art never covers it. When the
search opens, the field and its chips are scrolled above the bottom bar after `keyboardDidShow` (one turn later, or
the system's own scroll to the field wins).

## Platform services

**Notifications** ([Reminders.swift](../../iosApp/Poruch/Platform/Reminders.swift), [Push.swift](../../iosApp/Poruch/Platform/Push.swift)).
`LocalReminderScheduler.shared` implements the Kotlin `ReminderScheduler`, `RequestNotifier` and
`ChatNotifier`; Kotlin decides what and when, Swift only talks to `UNUserNotificationCenter`. It holds no UI
references. It is also the centre's delegate (set in `didFinishLaunching`, otherwise a launch tap is lost; without a
delegate iOS shows no foreground banners). Identifiers: `poruch.event.<id>` (`<id>` may carry a `ReminderRules` prefix:
`trip:` and `trip-sale:` open the trip, or the event card when the trip is no longer saved), `poruch.chat.<id>`,
`poruch.request.<id>`, `poruch.digest.<id>` (bare `poruch.digest` from old versions is cleared by prefix). The
last plan is cached and re-applied by `reschedule()` when permission appears, because iOS drops requests
without permission. First launch asks for *provisional* permission (no prompt); the real prompt comes from the
second launch (`DigestPrompt.due`: the sheet shows the next real digest, `DigestAsks` in the core decides how often), on the
first follow or first save. Provisional permission does not count as consent for the «Підбірка» pill (`BellPill`; it and the one in `DigestPreference` open `BellSheet`, [digest-bell.md](../digest-bell.md): knobs are moved with `.offset`, so the ribbon needs its explicit frame to receive touches below itself, and «Надсилати …» reads the permission again because it may have been granted in Settings meanwhile). Follows made in onboarding do not count as the first follow: the onboarding
push step already asked.
`PushDelegate` (the `UIApplicationDelegate`) is created before `AppModel`: the APNs token and a cold-start tap
are buffered in statics until `PushDelegate.app` / `PushDelegate.openEvent` are set by the root. Tokens are
registered only with permission. The Apple-silicon simulator receives real APNs tokens, but they are 60 bytes long and
`touch_device` takes only 32: a server digest reaches a real iPhone only. A digest about a trip (angle `trip`) goes through
`openEvent` with `tripDigestPrefix` (`trip-push:<saturday>:<home>:<event id>`): the root puts `TripsRoute` under `TripRoute`,
both with source `push`, and «Куди ще поїхати» dismisses to that list.

**Maps** ([EventMap.swift](../../iosApp/Poruch/Platform/EventMap.swift)). MapLibre (`MLNMapView` in a
`UIViewRepresentable`) with a style generated in Kotlin from palette tokens (`poruchMapStyle`); tiles and glyphs
from OpenFreeMap (`MAP_TILES_URL`, `MAP_GLYPHS_URL`). Clustering happens inside the style; pins are grouped by
venue in Kotlin (`MapPins.group`); cluster radius 60 pt matches Android. Gotchas: a local style is parsed before
the delegate is set, so `didFinishLoading` never fires — layers are installed by `installStyleIfReady`; re-adding
a source id throws; the coordinator's change keys must be cheap because `updateUIView` runs on every render;
`dismantleUIView` clears the delegate and `MapController.map`. The detail screen uses `EventMapSnapshot`
(`MLNMapSnapshotter`, released as soon as the image is ready) instead of a live map. Keep data attribution
visible. `LocationFinder` wraps `CLLocationManager` (reduced accuracy) and the system geocoder. `settled` (city,
denial or failure) is `@Published` so the onboarding city step can await it. After onboarding `RootView` calls
`skip()` instead of `request()` when `cityChosen()`: a city picked by hand means no system prompt, and the first
deck and coach marks stop waiting for one (`undecided` is false after `skip()`).

**Calendar & hand-offs** ([SystemActions.swift](../../iosApp/Poruch/Platform/SystemActions.swift)).
`EKEventEditViewController` runs out of process since iOS 17, so no calendar permission is requested. Share
text ends with the event link so messengers render a preview; Apple Maps opens via `maps.apple.com`.

**Keychain**. `KeychainSessionStore` stores the Supabase session under service `app.poruch.session` with
`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`; failures log only the status code.

**Sign-in** ([SocialSignIn.swift](../../iosApp/Poruch/Platform/SocialSignIn.swift)). Apple and Google return an
ID token bound to a nonce from `idTokenNonce()`. `AppleReauthorization` gets a fresh `authorizationCode` before
account deletion so the server can revoke Apple tokens. Email uses one-time codes (resend ≥ 60 s).

**Analytics & crashes**. Events come from Kotlin through `PoruchAnalytics.shared.sink` (Firebase, plus
Amplitude in prod only, set up in a main-actor `Task` after launch, so the first events reach only Firebase); the
profile opt-out flows through `PoruchAnalytics.shared.collection`, which is called
immediately with the current value. Amplitude network autocapture is off (URLs carry ids); Session Replay records
20 % of sessions (`sampleRate: 0.2`) and masks all text, and avatars are blocked explicitly (`amp_setBlocked`). Crashlytics non-fatals group by `NSError.domain`
and carry only a safe summary. No names or free text go to analytics or logs.

**Media & files**. `CachedImage`/`ThumbnailCache` downsample with ImageIO into an `NSCache` (64 MB + 32 MB
"largest" fallback) instead of `AsyncImage`. Event videos cache to `Caches/event-videos` (100 MB LRU, one
download per URL, resumable). Editor media lives in `Application Support/draft-media` (excluded from backup)
until publish; videos are re-encoded with `AVAssetReader/Writer` (H.264 720p SDR, ≤ 30 s, ≤ 8 MB) under a
background task. Photos are re-encoded to JPEG without metadata. Tickets stay on the device in
`Application Support/tickets`, deduplicated by fingerprint. New-event drafts persist in `UserDefaults`
(`poruch.draft.*`) and are wiped on sign-out (`EventEditorModel.clearDrafts`).

## Build configuration

- Configurations `Debug-Dev`, `Release-Dev`, `Debug-Prod`, `Release-Prod`; schemes `Poruch-Dev` and
  `Poruch-Prod`. `KOTLIN_BUILD_TYPE` selects the debug/release `Shared` framework, and a build phase runs
  `./gradlew :shared:link<Type>Framework<Target>` itself (simulator → `IosSimulatorArm64`, device → `IosArm64`).
- [Config.xcconfig](../../iosApp/Config.xcconfig) sets per-environment values with `[config=*-Dev]` /
  `[config=*-Prod]`: `SUPABASE_URL`, `SUPABASE_KEY` (publishable only), `PRODUCT_BUNDLE_IDENTIFIER`
  (`app.poriad.ios[.dev]`), `APP_AUTH_SCHEME` (`poriad[-dev]`), `APP_DISPLAY_NAME`, Google client IDs,
  `APP_FIREBASE_DIR`, `AMPLITUDE_API_KEY` (prod only), map URLs. `//` starts a comment in xcconfig, hence
  `https:/$()/`. Values reach Swift through `Info.plist`, so a prod binary carries no dev values; empty values
  make the shared layer report "not configured". Never put service-role keys here.
- A build phase copies `iosApp/Firebase/<env>/GoogleService-Info.plist` into the bundle; without it Firebase is
  not configured (`FirebaseApp.configure()` would raise).
- Google client ID and reversed client ID must be set together, or GoogleSignIn raises on the first sign-in.
- Entitlements: Associated Domains `applinks:poriad.app`, APNs. `Info.plist` declares PDF/image document types
  (ticket import) and reduced-accuracy location.
- Debug builds enable `PoruchLog`. Release to App Store Connect: `iosApp/release.sh` (bumps
  `CFBundleVersion`, commits, archives `Release-Prod`, uploads).

Verify from the repo root (copy `local.properties` first in a fresh worktree):

```sh
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64
xcodebuild -project iosApp/Poruch.xcodeproj -scheme Poruch-Dev \
  -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath iosApp/.build/DerivedData CODE_SIGNING_ALLOWED=NO build
```

## Other gotchas

- SwiftUI `.task` on a non-lazy stack fires off-screen; gate it on visibility and `scenePhase == .active` (a
  system permission prompt makes the app inactive).
- `.refreshable` belongs on the content `ScrollView`, not the whole screen, or chip rows get their own spinner.
- `clipped()` clips drawing but not touches: `scaledToFill` images need `.allowsHitTesting(false)`.
- iOS 17 has no `onScrollPhaseChange` (carousel selection waits ~180 ms for scrolling to settle) and no
  `onScrollGeometryChange` (map sheet falls back to a `GeometryReader` preference).
- `StoreKit.requestReview` is silently skipped while a sheet is still animating; wait ~1 s.
- Vision barcode detection must use revision 1 on the simulator (newer revisions need the Neural Engine).
