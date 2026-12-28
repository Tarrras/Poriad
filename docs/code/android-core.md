# Android app core

This page covers the non-feature half of `androidApp/`: process startup and DI, the MVI base class, navigation, the
design system, the map, platform services and the build. Screens themselves live under
[`feature/`](../../androidApp/src/main/java/app/poruch/android/feature/) and are documented separately.

Paths below are relative to
[`androidApp/src/main/java/app/poruch/android/`](../../androidApp/src/main/java/app/poruch/android/).

| Area | Files |
|---|---|
| Startup & DI | [`PoruchApplication.kt`](../../androidApp/src/main/java/app/poruch/android/PoruchApplication.kt), [`di/AppModule.kt`](../../androidApp/src/main/java/app/poruch/android/di/AppModule.kt), [`SessionStore.kt`](../../androidApp/src/main/java/app/poruch/android/SessionStore.kt) |
| Activity & root UI | [`MainActivity.kt`](../../androidApp/src/main/java/app/poruch/android/MainActivity.kt) |
| MVI | [`mvi/Mvi.kt`](../../androidApp/src/main/java/app/poruch/android/mvi/Mvi.kt) |
| Navigation | [`navigation/`](../../androidApp/src/main/java/app/poruch/android/navigation/) |
| Design system | [`ui/`](../../androidApp/src/main/java/app/poruch/android/ui/) |
| Map | [`EventMap.kt`](../../androidApp/src/main/java/app/poruch/android/EventMap.kt) |
| Platform services | [`platform/`](../../androidApp/src/main/java/app/poruch/android/platform/) |
| Build | [`build.gradle.kts`](../../androidApp/build.gradle.kts), [`compose-stability.conf`](../../androidApp/compose-stability.conf), [`proguard-rules.pro`](../../androidApp/proguard-rules.pro), [`release.sh`](../../androidApp/release.sh) |

## Startup and DI

All business state lives in the shared KMP store `PoruchApp` (module `:shared`). The Android app is a thin shell
around it.

`PoruchApplication.onCreate` runs, in this order:

1. `PoruchLog.enabled` (debug builds only) and `PlatformSetup.initialize`.
2. Analytics sinks: `PoruchAnalytics.sink` → Firebase Analytics; `PoruchLog.breadcrumbs`/`reporter` → Crashlytics.
   Non-fatals are wrapped in `NonFatal`, which drops the foreign exception's `message` (it can carry URLs with ids or
   JSON) and keeps only the issue name and a safe summary.
3. `startKoin(appModule, navigationModule)`.
4. Amplitude, only when the build has a key (prod). The sink queues events from the start, but the SDK and Session
   Replay are created only after the first frame (`MainActivity` posts `startAnalytics()` on the decor view; a process
   without a window, e.g. one woken by a push, starts them after 5 s). Started late, the SDK still picks up open
   windows (Curtains) and the foreground state (`ProcessLifecycleOwner`); only the autocaptured "Screen Viewed" of the
   very first activity start is lost. At creation the saved analytics opt-out is already in `PoruchAnalytics.enabled`. Autocapture excludes `DEEP_LINKS` because the SDK would log the full
   `intent.data`, including the auth callback with codes or tokens. Session Replay uses `MaskLevel.CONSERVATIVE`.
5. `PoruchAnalytics.collection` toggles Firebase, Crashlytics and Amplitude together.
6. `Push.start` sends the FCM token to the store.
7. A process-wide `ConnectivityManager` default-network callback calls `app.networkChanged`. It is never unregistered
   on purpose. If there is no network at start the app reports it itself, because `onLost` only fires for a network
   that existed.
8. `app.observe` clears the event draft when the user signs out.

`appModule` builds the shared `AppGraph` with the Android implementations of its ports, all on `androidContext()`
(the Application, never an Activity): `SessionStore`, `AlarmReminderScheduler`, `RequestNotificationCenter`,
`ChatNotificationCenter`. Only `PoruchApp` is exposed from the graph. View models that need an argument receive the
whole route object (`viewModel { (route: Detail) -> … }`), so a nullable id never goes through `parametersOf(null)`.

`SessionStore` keeps the auth session as AES-GCM ciphertext in `secure_session` prefs; the key lives in the Android
Keystore and is not exportable. It wipes the stored session only when the ciphertext can never be read again
(`AEADBadTagException`, `UnrecoverableKeyException`, `KeyPermanentlyInvalidatedException`); a transient Keystore error
keeps it for the next start.

## MainActivity and the root

`MainActivity` is a single `ComponentActivity` that implements Koin's `AndroidScopeComponent` with
`activityRetainedScope()`: the `Navigator` and the navigation entries survive rotation.

- `attachBaseContext` forces the `uk` locale: the app is single-language, and system pickers and `java.time` would
  otherwise follow the phone's language.
- `onStart` calls `app.resume()` and reports whether notifications are allowed.
- `handle(intent)` runs for the launch intent (only without saved state) and in `onNewIntent`. It ignores intents
  re-delivered from Recents, routes shared ticket files to the wallet, passes `scheme://auth` callbacks to the store,
  and opens events from `poriad.app/e/…` / `scheme://event/…` links.
- Notification extras are trusted only if they carry the per-install random key from `launchKey()`. The Activity is
  exported, so another app could otherwise inject a push reason or force navigation. The `open*` factories in the
  companion object build every notification intent; use them instead of building intents by hand.

`PoruchRoot` collects `app.state` with `collectAsStateWithLifecycle`, owns the shared map view, and runs the one-off
prompts: location, weekly digest, notification permission after the first follow/save/ticket, Play review, password
recovery. Follows made in onboarding are not a first follow: its push step already asked, and «Не зараз» is an answer.
The digest question (`DigestPrompt`) shows the next real notification from `app.digestAsk()`, comes after the first closed
event card or from the second launch, only at a stack root, and counts a swipe as "later"; how often it may ask is
`DigestAsks` in the core, not a flag here.
"Asked once" flags live in the `prompts` SharedPreferences file (`PROMPTS`), shared with `CoachMarks`. The
location prompt is the fallback for people who skipped onboarding: when the city was chosen by hand (`app.cityChosen()`,
the onboarding step «Де шукаємо?» or the map), it asks nothing and reports answered and settled at once, so the
first-session deck still opens.

`RootLayout` switches to a navigation rail from 600 dp of window width (not device type), shows onboarding *instead*
of the app while `needsOnboarding`, and hosts `NavDisplay`, the tab bar, coach marks, the create-choice sheet, the
notice banner and the mutation progress bar. Overlays that must cover every tab (`TicketOverlay`, `UnfoldLayer`, the
first-session deck dialog, the ticket intake sheet) sit above it in `PoruchRoot`.

The splash is a Compose overlay over the already-loading app; the system splash uses the same canvas colour, so there
is no seam. Data does not wait for it: `PoruchApp` is created in `PoruchApplication.onCreate`, and its `init` launches
the first home request; only Amplitude waits for the first frame. The core scope runs on `Dispatchers.Main`, so that
launch is queued behind the activity start and sometimes lands after the first frame. The splash plays the `intro` marker of
`splash.json` once (1.5 s) and shows the name at 0.75 s. If `AppState.launchReady` is already true by then, it leaves at
once (scale ×2.4 and fade, 450 ms); otherwise it loops the `idle` marker and leaves the moment `launchReady` turns true,
even mid-loop, so the home screen opens with its first results instead of a loader. A fallback ends it 3.5 s after it
appears whatever the state. With reduced motion there is no splash.

## MVI base contract

```kotlin
abstract class MviViewModel<State : Any, Intent : Any, Effect : Any>(initial: State) : ViewModel()
```

- `state: StateFlow<State>` — screens collect it with `collectAsStateWithLifecycle`.
- `dispatch(intent)` → `onIntent(intent)` is the only input from UI. Composables never call `PoruchApp` directly.
- `reduce { copy(…) }` updates state atomically.
- `send(effect)` emits one-shot effects (navigation, toasts) through a `Channel(BUFFERED)` exposed as `effects`.
  There is one consumer; effects sent while no screen collects stay buffered until the next collector. Routes collect
  them in a `LaunchedEffect` (`feature/Routes.kt`).
- `observe(app) { shared -> fold }` folds `PoruchApp.state` into screen state for the model's whole life. Tab models
  live in the Activity's store, so they keep folding while the app is in the background; that is intended (state is
  ready when the tab reappears) and cheap because `StateFlow` conflates.
- `refresh(refreshing, set) { … }` keeps a pull-to-refresh flag up until the block returns, and ignores a second
  pull while the first is running.

Tabs and onboarding take their models from the Activity store via `activityStoreOwner()`; every other entry gets its
own store from `rememberViewModelStoreNavEntryDecorator`, so pushed screens survive rotation and are cleared when
popped.

## Navigation

Navigation 3 with Koin entries. Keys are in
[`navigation/Routes.kt`](../../androidApp/src/main/java/app/poruch/android/navigation/Routes.kt): the `Tab` roots
(`Home`, `Explore(focusId)`, `Mine`, `Profile`) and pushed screens (`Detail`, `ArtistPage`, `Editor`, `Chat`, `Auth`,
`Follows`, `MyPlaces`, `Published`, `NewPassword`). `Explore` is not called `Map` because of `kotlin.collections.Map`.

`Navigator` (one per retained Activity scope) owns `stack: SnapshotStateList<NavKey>`:

- The stack always has exactly one tab at the bottom. `open(tab)` resets the stack instead of keeping roots of all
  tabs, because `NavDisplay` does not show a moved entry.
- Tabs compare by class: `Explore("id")` and `Explore()` are the same tab.
- `open(screen)` ignores a double tap that would push the same key twice.
- `back()` from the root of a non-home tab goes to `Home`. `handlesRootBack` tells the root `BackHandler` when that
  applies, since `NavDisplay` only handles back when there is an entry underneath.
- `createEvent()` / `chooseCreate()` drive the "listing or own meetup" sheet drawn by the root.

`navigationModule` declares one `navigation<Key>` entry per route. Every screen except the map is wrapped in
`ContentColumn`, which centres content at `ContentMaxWidth` on wide windows. `DetailMorphTransitions` must stay above
the module in the file: top-level `val`s initialise in order and `module {}` reads it immediately.

## Design system (`ui/`)

The source of truth for values is [`docs/design-system.md`](../design-system.md); many numbers are shared with the iOS
design system and say so in a comment.

**Tokens** ([`Tokens.kt`](../../androidApp/src/main/java/app/poruch/android/ui/Tokens.kt)):
`PoruchColors` (light/dark), category colour helpers (`categoryColor` raw hue for pins, `categoryInk` for text,
`categoryStub` for ticket stubs, gradients), `Spacing`, `Corner`/`Radius` (`Corner.ticket` 16 for small tickets, `Corner.ticketLarge` 20 for full-width ones), `Elevation`, `Paper` (the cream ticket face and its inks, the same in both themes; raw paper colours live only here), `PoruchType` (Sofia Sans
Condensed for titles, stubs and stamps; system font elsewhere; plus role aliases matching iOS `PoruchFont`), `Motion`,
and `PoruchTheme`. Read tokens through `Poruch.colors` and `Poruch.reducedMotion`. Reduced motion is detected from the
system animator scale being 0.

**Component families:**

| File | Components |
|---|---|
| `Buttons.kt` | `PrimaryButton`, `SecondaryButton`, `GhostButton` (the only way to make a text action: 48 dp target), `SaveButton`, `RoundAction` |
| `Chips.kt` | `IconPill`, `PoruchChip`, `FollowPill`, `SegmentedPill`, `CategoryTile`, `StatusBadge`, `CountBadge`, `BadgeTone` |
| `Components.kt` | `Modifier.cardSurface`, `Modifier.pressable` (use instead of bare `clickable`), `ScrimButton`, tab-bar clearance helpers, `StatusBarBand`, `HairLine`, `CategoryDot`, `Modifier.decorative` |
| `Ticket.kt` | `TicketShape`, `HalfTicketShape` (one half of a torn ticket: notches on the tear edge), `Ticket` (body + stub behind a perforation), `StubTime`, `StubTile`, `TicketStamp`, `MiniTickets`, `Avatar`, `MetaLine`, `ticketA11yLabel` + `Modifier.ticketSemantics` (the lambda overload reads ticking state inside semantics, so a tick does not recompose the ticket; `a11yWith` joins the parts) |
| `EventCards.kt` / `HomeCards.kt` | `EventResultRow`, `EventHeroCard`, `CreateEventCard`, `EventImage`/`EventArt`, `eventState`, `EventDescriptor` |
| `Live.kt` | live «Корінець»: `LiveTicket` (stub in the genre paint, dotted perforation; its own layout, no intrinsic measuring of the face), `StubClock`, `GenreTag`, `DrawScope.perforation`/`Modifier.perforation` (the one dotted line of the whole app; dash effects are cached per size), `rememberCountdown` (returns `State`: read it only in a leaf such as `Ticking` or inside `semantics`, otherwise every tick recomposes the caller)/`CountdownChip`, `RollingNumber` (only its inner leaf reads the animation frame), `SeatDots`/`SeatMeter`, `PaperStamp`, `ChromeButton`, `TicketButton`, `DayTicket`, `Modifier.paperDrop` (flat offset shadow for moving tickets instead of a blurred one), `Modifier.panel`, `Modifier.bleed`, `heavy` |
| `Fields.kt` | `PoruchSearchField`, `PoruchField`, `LabelledField`, `DateTimeField`, `PoruchSwitch`, `rememberBufferedText` |
| `Rows.kt` | search rows (`ArtistRow`, `PlaceRow`, `DistrictRow`), `LinkRow`, `GroupLabel`, `GroupedRows`, `ZoneBell` |
| `States.kt` | `PullToRefresh`, `SectionHeader`, `PageHeader`, `EmptyState`/`OfflineState`/`OutageState`, `PoruchLoader`, `BannerCard`, `TicketFan`, `NoticeBanner` |
| `Sheets.kt`, `PersonSheet.kt` | `PoruchSheet` (+ `PoruchSheetScope.close`), `PoruchConfirmSheet`, `PersonSheet`, `ProfileSummary` |
| `Navigation.kt` | `PoruchTabBar` (tab-bar ticket: four tabs and the «+» stub in ART paint; the selected tab is a cream mini-ticket on a spring, a jump with reduced motion; labels shrink to 85 % under a large system font, then only glyphs remain), `PoruchNavRail` (the same ticket upright from 600 dp, «+» on top), `TabItem` (outline `icon`, filled `iconOn`), `TabBarHeight`, `LocalWideLayout`, `ContentColumn` |
| `CoachMarks.kt` | first-run spotlight tips (`CoachMarks`, `Modifier.coachTarget`), see [`docs/coach-marks.md`](../coach-marks.md) |
| `Morph.kt` | ticket-to-screen unfold (`Unfold`, `UnfoldSource`, `UnfoldLayer`) — currently disabled by `UNFOLDS = false` |
| `Format.kt`, `Wording.kt`, `Refund.kt` | date/price formatting shared in wording with iOS, `AppNotice`/`AppError` → text |
| `PoruchIcons.kt` | **generated** by `tools/generate_icons.py`; edit the generator, not the file. Icons are `by lazy`, built once. |

Conventions that matter:

- Accessibility first: every ticket is one TalkBack button with `ticketA11yLabel` (fixed order: title, genre, place,
  time, seats, state) and "Save" as a custom action; touch targets are at least 48 dp; text that would be clipped at
  large font scales shrinks with `TextAutoSize` or grows the container instead.
- Fields keep a local buffer (`rememberBufferedText`) because the store echo arrives a frame later and fast typing
  would drop characters.
- Inside `PoruchSheet`, fields and chips switch to `surfaceMuted` via `LocalFieldSurface`.
- Animated values are read in draw/layout lambdas (`graphicsLayer {}`, `layout {}`, `Canvas`) rather than in
  composition, so animations don't recompose their hosts.

**Compose stability.** `:core:domain` and `:shared` are compiled without the Compose compiler, so their classes would
be inferred unstable. [`compose-stability.conf`](../../androidApp/compose-stability.conf) declares
`kotlin.collections.*` and an explicit list of domain/shared models stable. Add a class there only after checking it
holds only `val`s of immutable types; `District` (arrays, id-based equality) and `ChatState` (byte arrays) are
deliberately left out.

## Map

[`EventMap.kt`](../../androidApp/src/main/java/app/poruch/android/EventMap.kt) wraps MapLibre Native in an
`AndroidView`. Layer builders live in `MapLayers.kt`, pin and stack bitmaps in `MapBitmaps.kt`.

- **Shared map.** Creating a `MapView` and parsing the style are the most expensive main-thread work in the app, so the
  Explore tab reuses one `SharedMapView` created lazily by `PoruchRoot` and provided through `LocalSharedMapView`. The
  root destroys it; `EventMap` only pauses/stops it when the tab leaves. Detail and editor mini-maps create and destroy
  their own `MapView`. `styledDark` records which theme the shared style was built for, so re-entering the tab reuses
  it.
- **Lifecycle.** A `LifecycleEventObserver` forwards start/resume/pause/stop; `onDispose` removes every named listener
  (otherwise the shared map would accumulate them), pauses/stops the view, and destroys it only if it is not shared. A
  `getMapAsync` callback that arrives after dispose is ignored.
- **Style.** `poruchMapStyle` (shared) builds the JSON from palette tokens; tile and glyph servers come from
  `BuildConfig.MAP_TILES_URL`/`MAP_GLYPHS_URL` (blank → `MapEndpoints` defaults). The renderer logo is hidden; data
  attribution stays. Sources and layers are added in a fixed order (district casing and dots under pins).
- **Clustering** happens inside MapLibre (`GeoJsonOptions.withCluster`), so panning never rebuilds markers. A pin is a
  place, so the cluster sums a custom `events` property instead of using `point_count`. Each genre adds an `f_<key>`
  max-flag; the cluster icon name is `poruch-stack-` plus those bits, and `OnStyleImageMissingListener` draws the stack
  of up to three genre tickets the first time the map asks for it (too many combinations to pre-register).
- **Pins** are stubs from preview v3 (genre paint square with the glyph, stem and foot). **Selection** changes only the
  pin layer's expression and redraws one `poruch-pin-selected` image with "HH:mm · title" in Sofia Sans; each feature
  stores its event ids as `,id1,id2,` so the layer can match `,id,` without substring false positives. The count badge
  uses `text-offset` (em), not `text-translate`, which shrank with the map plane when pitched.
- **Rings** are place cards («Місця»): a separate unclustered source `poruch-places` with a `circle` layer under the
  event pins, so an event always wins. A tap is checked at the exact point first and then within ±26 dp: without the
  first step a ring next to a pin would take the pin's tap. `placeFocus` moves the camera to a card opened from a list.
- **Depth.** Genre light is a blurred `circle` layer on the ground; `fill-extrusion` buildings (openmaptiles
  `render_height`, from zoom 14) and light pillars over events where `EventIndexEntry.isUnderway` (an octagon source,
  refreshed every minute) are visible only while the camera is pitched. No tilt or rotate gestures: the «3D» button
  (`MapController.toggle3D`, 58°, 900 ms, zooms to 14.5 first from the city view) and a chosen district tilt; the city
  recenter flattens. `rememberMapDepth()` is false on low-RAM devices, which keep a flat map without the button.
- `MapController` exposes zoom buttons, `toggle3D` and `pitched`; `MapZoom.city`/`street` are shared with the editor.
- The manifest removes `ACCESS_FINE_LOCATION` that MapLibre adds: the app only asks for coarse location.

## Platform services (`platform/`)

**Reminders and digests** —
[`Reminders.kt`](../../androidApp/src/main/java/app/poruch/android/platform/Reminders.kt). The shared layer computes
the plan; `AlarmReminderScheduler` only sets, cancels and persists it (JSON in `reminders` prefs) and
`ReminderReceiver` restores it after `BOOT_COMPLETED` and when the exact-alarm permission changes. Exact alarms are
used where allowed (`SCHEDULE_EXACT_ALARM`, user-granted from Android 14); otherwise inexact ones, and ticket
reminders are moved one hour earlier because an inexact alarm may be up to an hour late. Each alarm/digest has its
own request code because `PendingIntent` ignores extras when matching.

**Notifications.** `RequestNotificationCenter` and `ChatNotificationCenter` draw every notification (FCM sends data
messages only). Each kind has its own tag and request code so a request, a chat and a reminder for the same event are
separate notifications with separate tap targets. Contexts are wrapped with `inAppLanguage()` because services and
receivers run in the system locale, which would break Ukrainian plurals. Channels: reminders, digest, join requests,
event changes (high importance), follows, companions, company, chat. The local digest, win-back and the server's
`digest` push share one tag and id (`notifyDigest`), so a newer one replaces the older.

**Push** — [`Push.kt`](../../androidApp/src/main/java/app/poruch/android/platform/Push.kt). `Push.start` fetches
the FCM token; `PushService` maps `data["kind"]` to a notifier and skips chat/question alerts for the conversation
that is open in the foreground. It runs on the FCM worker thread; the push entry points of `PoruchApp`
(`pushTokenChanged`, `pushReceived`) hop to the store's own scope.

**Ticket files** — [`TicketFiles.kt`](../../androidApp/src/main/java/app/poruch/android/platform/TicketFiles.kt),
see [`docs/ticket-wallet.md`](../ticket-wallet.md). Tickets are copied to `filesDir/tickets` and never uploaded.
PDF text comes from `PdfRenderer` on Android 15+ and pdfbox below; photos are decoded upright (EXIF) and capped at
2560 px. Barcode boxes (ZXing on a 1600 px raster) are computed once per file, cached next to it as `.codes` and in a
process-scoped `Deferred` map, so concurrent callers share one decode. Sharing a page writes a copy to `cache/send`
and sends it through the `${applicationId}.files` `FileProvider` (the only exported path).

**System actions** — [`SystemActions.kt`](../../androidApp/src/main/java/app/poruch/android/platform/SystemActions.kt):
share/invite intents, the Threads post (media copied to `cache/send/threads`, text also put on the clipboard),
calendar insert without calendar permission, settings deep links, maps, clipboard. Functions return whether a handler
existed so the caller can show a toast.

**Google sign-in** — [`GoogleSignIn.kt`](../../androidApp/src/main/java/app/poruch/android/platform/GoogleSignIn.kt):
Credential Manager ID token with a nonce from the store; the button is hidden when the build has no web client id.

**Analytics and privacy.** Event names are defined in [`docs/analytics.md`](../analytics.md). The manifest removes the
advertising-ID permissions and disables `google_analytics_adid_collection_enabled`; backups are off
(`allowBackup=false`, `data_extraction_rules.xml`).

## Build

- **Flavors.** One `env` dimension: `dev` (`.dev` application id suffix, own Firebase project, app name "Поряд Dev")
  and `prod`. Each flavor gets only its own Supabase URL/key, auth scheme, Google web client id and Amplitude key
  from `gradle.properties` (`poriad.<env>.*`), so the prod binary never carries dev endpoints.
  `google-services.json` lives in `src/<flavor>/`. App Links for `https://poriad.app/e/*` (`autoVerify`) are declared
  only in [`src/prod/AndroidManifest.xml`](../../androidApp/src/prod/AndroidManifest.xml).
- **Versioning.** `versionName` is in `build.gradle.kts`; `versionCode` comes from `-Pporiad.versionCode` or
  `gradle.properties` (default 1). `release.sh` bumps and commits it before every Play upload; the code is
  irreversible in Play.
- **Signing.** The release keystore comes from `local.properties` or the environment (`RELEASE_STORE_FILE`, …).
  Without it `assembleRelease` produces an unsigned build, so CI and other machines don't fail.
- **Release shrinking.** R8 with resource shrinking; keep rules in `proguard-rules.pro` (serialization, MapLibre JNI,
  the push service and Application class named in the manifest). APK size work: pdfbox CJK cmaps are excluded via
  `ignoreAssetsPatterns`, and Bouncy Castle's post-quantum tables via `packaging.resources.excludes`; pdfbox never calls
  them.
- `ui-tooling` is `debugImplementation` only (Prevue previews).
- **Baseline profile.** `:baselineprofile` (a `com.android.test` module) drives the dev build through cold start → home
  → map → detail and writes the profile into `androidApp/src/main/generated/baselineProfiles/` (`mergeIntoMain`, one
  profile for both flavors: the code is the same). Regenerate it after large UI changes, on an emulator or device:
  `./gradlew :androidApp:generateBaselineProfile` (the producer is wired to the `dev` flavor only). `StartupBenchmark`
  measures cold start without and with the profile (`:baselineprofile:connectedDevBenchmarkReleaseAndroidTest`). Only
  dev is driven: a prod build at start talks to the prod backend and sends analytics. To include Amplitude's start
  cost, pass a dummy key (`-Pporiad.dev.amplitudeKey=…`); events then go nowhere.
- There is no unit-test source set in `androidApp`; business logic is tested in the shared modules.

Typical commands:

```bash
./gradlew :androidApp:compileDevDebugKotlin :androidApp:compileProdReleaseKotlin
./gradlew :androidApp:assembleDevDebug
androidApp/release.sh --no-upload   # prodRelease AAB without bumping the build number
```

## Gotchas

- `PoruchIcons.kt` is generated; its Swift twin must stay in sync through `tools/generate_icons.py`.
- Keep `DetailMorphTransitions` above `navigationModule` (initialisation order).
- The decorator list for `NavDisplay` must be `remember`ed; a new list per state emission recomposes the whole screen.
- When the full-screen ticket is open, the root `BackHandler` closes it before navigating: after Activity recreation
  the ticket's own handler is not guaranteed to be registered first.
- Deck and dialogs that must hide the app from TalkBack are real `Dialog` windows; a layer inside a `Box` lets TalkBack
  read the screen underneath.
- `Unfold` and `WalletUi` are process-wide objects. Anything they hold must not capture an Activity beyond the
  current composition (`Unfold.detach()` drops the pending ticket lambda for this reason).
- The first-session deck waits for the location answer and the first results for that city for at most
  `DECK_PATIENCE_MS`; a location callback that arrives after the Activity was recreated sets state on the old
  composition, so in that rare case the deck is skipped.
- `SessionStore.write` uses `apply()`: it is called on the main thread and the in-memory prefs update immediately.
