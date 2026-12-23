# How it works

This page explains how «Поряд» fits together, from a listing on a ticket site to a card in the app. Each part
has its own page with details; links are at the end of each section.

```text
 ticket sellers, venue sites                      people in the apps and on poriad.app/kabinet
          │                                                    │
          ▼                                                    ▼
 tools/ingest  (daily, GitHub Actions             androidApp (Compose)     iosApp (SwiftUI)
 on a self-hosted Mac)                                     └────────┬────────┘
          │  SQL dumps via tools/apply_sql.py                       │ intents / state
          ▼                                                         ▼
 ┌──────────────────────── Supabase ───────────────────┐   shared: PoruchApp (one store)
 │ Postgres + PostGIS: tables behind RLS,              │◀── core/data: PostgREST, GoTrue,
 │ public RPCs → private definers, pg_cron, pg_net     │    Storage, Edge Functions
 │ Auth (GoTrue) · Storage (event images, avatars)     │    + SQLDelight cache
 │ Edge Functions: push · delete-account ·             │
 │   offer-check · parse-announcement                  │──▶ FCM / APNs / e-mail (Resend)
 └─────────────────────────────────────────────────────┘
          ▲ public RPC (publishable key)
          │
 worker (Cloudflare, poriad.app/*) ── event pages /e/{id}, app-link files, /api/*, CSP
          │ proxies
          ▼
 site/ on GitHub Pages ── landing, web listings, organizer cabinet
 tools/telegram_post.mjs ── daily posts in city Telegram channels
```

## 1. Where events come from

There are two kinds of events:

- **Listings** (афіша): imported every day from public sources.
- **Community events**: created by people in the apps or in the cabinet on the site.

Both kinds live in the same `events` table.

The import is `tools/ingest`, which `.github/workflows/ingest.yml` runs daily. It uses a self-hosted Mac runner
because Concert.ua blocks GitHub's addresses. For each city and source the pipeline goes:

1. **Fetch** listing pages and event pages, politely: robots.txt, a crawl delay, one thread per host.
2. **Extract** fields from JSON-LD or HTML.
3. **Normalize** time zones, prices and statuses.
4. **Venue**: geocode the address against an OSM venue index and Photon.
5. **Dedupe** copies of the same session. A group becomes one event, with an *offer* from each seller.
6. **Score** and **emit** SQL.

With `--agent`, categories and artist line-ups come from `claude -p`. `tools/apply_sql.py run` writes the SQL dumps
to dev or prod. After every run, a background Claude Code session reads the run statistics (`run_stats.py`) and
writes a report.

A listing that is missing from one crawl is **not** removed: sources are often incomplete. Only an explicit
cancellation or postponement changes it.

More: [tools/ingest/README.md](../../tools/ingest/README.md), [event-ingestion.md](../event-ingestion.md),
[event-offers.md](../event-offers.md).

## 2. The backend is the authority

Everything a client may do is decided in Postgres:

- **Clients never write tables directly.** Public RPCs are thin `security invoker` wrappers that call privileged
  functions in the unexposed `private` schema. Every mutation takes the user from `auth.uid()`.
- **RLS decides who sees what.** For example, member names are visible only to the organizer and the members.
  Everyone else gets a count. Blocked and restricted accounts disappear from projections.
- **Hidden address** (`events.address_hidden`, events with sign-up only). The address, the real point and nearby
  shelters go only to the organizer and approved members (`private.sees_address`). Everyone else gets `address = ''`,
  the centre of a 0.1° grid cell as coordinates (apps 1.5 need numbers), and no coordinates in the discovery index, so
  no pin. `events.location` of such an event is that cell, so map-box search cannot narrow it down, and text search
  skips the address. `anon`/`authenticated` cannot select `address`, `latitude`, `longitude`, `location` from the table
  at all; everything goes through the RPCs. The event is not attached to a venue page and not pushed to people nearby.
- **Concurrency is handled in SQL.** Join, leave, cancel and edit lock the event row. Capacity holds under parallel
  joins, and a freed place goes to the head of the waiting list in the same transaction. Creating an event is
  idempotent: the client sends a UUID it generated.
- **Seats taken outside Poriad** (`events.offline_taken`). Organizers keep their own sign-up too (DMs, "+" in
  comments, phone), so the web dashboard has a −/+ counter on the event screen (`set_offline_taken`). Every seat
  count goes through `private.seats_taken` = approved members + `offline_taken`: `attendee_count` in details, cards,
  the discovery index and companion groups, "event full" in `join_event`, the waiting list and its promotion, approving
  a request, and the capacity floor in `update_event`. The apps and `/e/` read `attendee_count`, so they need no code
  of their own. The number itself is returned only to the organizer (`event_result.offline_taken`). It cannot exceed
  the free seats (`CAPACITY_BELOW_ATTENDANCE`), lowering it promotes the queue, and switching the event away from
  sign-up resets it to 0.
- **Gathering threshold** ("Зберемо — проведемо", [docs/gathering.md](../gathering.md), migration
  `20261212120000_gathering`). An organizer event with sign-up through Poriad may say "happens if `gather_min` people
  sign up by `gather_by`" (2…capacity; deadline from now + 30 min to start − 1 h; else `GATHER_INVALID`).
  `gather_state` is `gathering` → `gathered` or `unmet`; `event_result` and cards carry `gather_min`, `gather_by`,
  `gather_state`, and the count is the usual `attendee_count`. Triggers decide in the same transaction: an approved
  member row (join, `join_event_web`, approval, promotion) or a change of `offline_taken`/`gather_min` that makes
  `seats_taken ≥ gather_min` flips the event to `gathered`. `confirm_gathering` ("Проводимо попри все") does it by
  hand. A decision never reverts (leaving does not undo it; changing the threshold after it is `GATHER_CLOSED`). In
  `update_event`, a null `p_gather_min` keeps the threshold (apps 1.5.x do not send it), `p_gather_min = 0` removes it
  while gathering, and a new minimum needs `p_gather_by` too. `private.resolve_gatherings` runs every 10 minutes behind the
  `gathering` flag: past the deadline it cancels with `gather_state = 'unmet'`, and once per event, 12 hours before the
  deadline and outside quiet hours in the event's zone, it sends a reminder. Pushes go as `type: gather` to the `push`
  function, which sends kind `moved` (`gathered`, `gather_short`) or `cancelled` (`unmet`) with the exact `change`,
  so released apps show the server text and open the event; the plain "Подію скасовано" push is skipped for `unmet`.
- **Offers and requests** ("Замовити", [docs/orders.md](../orders.md), migration `20261213120000_orders`).
  An organizer keeps up to 6 offers in `public.services` ("Квіз для команди · 20–60 людей · від 8 000 ₴"). They
  show on the place (`/p/`) and artist or club (`/a/`) pages the organizer owns (`places.owner_id`,
  `artists.owner_id`): the worker passes the page's `owner_id` to `page_services`, which returns an empty array if
  the owner has no such page, the account is not active, or the viewer and the owner have blocked each other.
  Signed-in guests send `request_service` for one offer; the row in `public.service_requests` keeps a snapshot of
  the offer's title. Both tables are closed: only RPCs read and write them. The cabinet reads `my_services` (offers,
  180 days of requests with the guest's e-mail taken from `auth.users`, and the owned pages). `request_service`
  needs a confirmed e-mail and allows 1 request per organizer and 3 in total per guest per 24 h. An insert trigger
  sends `type: service_request` to `push`, which mails the organizer (Reply-To is the guest, the button opens
  `kabinet#/orders`) and the guest (a confirmation). There is no app push for it yet, and no money goes through
  Poriad.
- **Venue evenings** ("Сцени", [docs/scenes.md](../scenes.md), migration `20261214120000_scenes`). The owner of a
  claimed place publishes free evenings in `public.venue_nights` (date, time, capacity, terms: free, minimum spend
  or rent). Organizers apply with `request_night`; the row in `public.night_requests` is what the venue decides on
  with `decide_night_request` (accepting takes the evening and declines the other new requests). Both tables are
  closed: only RPCs. `open_nights` is public (anon) and hides evenings of inactive or blocked owners; the worker
  shows a place's open evenings on its `/p/` page only when the place has an owner. `my_scenes` gives the cabinet
  the owner's places and evenings with requests and the organizer's Poriad history (`private.organizer_history`:
  events run, people signed up, upcoming), plus the organizer's own requests. A trigger sends `night_request` /
  `night_decision` to `push`, which mails the venue (Reply-To the organizer) or the organizer (Reply-To the venue
  once accepted). Web only; no money goes through Poriad.
- **Living walls** ("Живі стіни", [docs/walls.md](../walls.md), migrations `20261223120000_walls`, `20261223130000_wall_room`, `20261223140000_wall_link`). A person leaves up
  to two lines of six letters on a real wall; the app draws them out of the wall's own bricks. `public.wall_marks`
  holds the text, the exact point and the author, `public.wall_takes` who took a venue's giveaway (`kind = 'drop'`,
  only the owner of a claimed place, within 300 m of it, limited `stock`). Both tables are closed: only RPCs.
  `walls_near` (3 km, newest 60) and `wall_mark` are public (anon) and hide expired and reported marks and those of
  inactive or blocked authors. A note left with `link_only` is missing from `walls_near` for everyone but its author
  and opens by id: the author sends `poriad.app/w/{id}`. `create_wall_mark` has the gate of `create_event` (active account, declared age), is
  idempotent by the client's UUID, allows 5 live marks per person and checks that the files are already in Storage.
  `my_wall_places` lists the caller's own places close enough for a giveaway. `take_wall_drop` locks the mark's row,
  so the stock holds under parallel takes. Files live in the public bucket `wall-files` as `<uid>/<mark>/photo.jpg` and
  `wall.map` (ARWorldMap), plus `room.jpg` for a giveaway: the photo of the venue's interior that shows behind the wall,
  required and at most 2 MB. The database composes the paths itself. A report (`report_wall_mark`) is its own subject,
  `reports.subject_type = 'wall'` with `wall_mark_id`: as a plain `user` report it would merge with a report on the
  person. Three qualified reporters hide the mark. A mark stops being served 24 hours after creation;
  `private.purge_walls` runs every 10 minutes and deletes expired rows and every file older than an hour that has no
  mark.
- **Discovery** is `discover_events` for the map, home and web listings (`private.discover_index` builds the index,
  `private.event_cards` the first cards; `search_events_in_view` is the fallback for older servers), `event_details`
  for one event, and `search_places`, `place_events` and artist RPCs for search. `discover_events` is the heaviest
  call guests make (a city is ~1.5k index rows). `anon` has a `statement_timeout` of 3 s, but on the small
  instance the first query on a fresh connection can take longer, so the guest RPCs (`discover_events`,
  `event_details`, `event_cards_by_ids`, `event_safety`, `indexed_event_ids`) set their own 8 s, the same as
  `authenticated`. A new heavy RPC for guests should get the same setting. The per-row
  helpers are SQL functions Postgres cannot inline (`set search_path`, subqueries), about 10 µs a call, so
  `discover_index` filters on plain columns first (`ends_at > now()`, the first condition of `is_listed`) and calls
  `sees_address` and `is_pinned` only when they can change the answer (`address_hidden` set, a row in `event_pins`).
  If either helper starts to depend on anything else, change these fast paths with it.
  `events` has RLS with per-row helpers too, so an invoker RPC that finds the caller's rows (`my_events`) reads
  `auth.uid()` into a variable first: inline, it expands to `current_setting(...)`, which Postgres will not run before
  the policy, so `organizer_id = auth.uid()` becomes a scan of every event with `has_event_access` on each row.
- **Notifications** start in the database. Triggers (new chat message, join request, cancellation or
  rescheduling, a new event from someone you follow, …) call `private.notify_push`. It holds back pushes during
  quiet hours, then `pg_net` POSTs to the `push` edge function. That function picks the recipients and their tokens
  and sends to FCM (Android) and APNs (iOS). People with no device get an e-mail through Resend, but only for
  messages that need an answer or that are about their own event.
- **Scheduled work** runs on `pg_cron`. For example, `offer-check` re-reads offer pages every 15 minutes.

Schema changes are new files in `supabase/migrations`. They go to dev first, then to prod.
`supabase/schema/current.sql` is a read-only snapshot for finding the current definition of a function.

More: [supabase/README.md](../../supabase/README.md), [supabase/schema/README.md](../../supabase/schema/README.md),
[push-setup.md](../push-setup.md).

## 3. One store, two native apps

The apps share all logic through Kotlin Multiplatform:

```text
core/domain   models, rules, repository interfaces, AppError, PoruchLog, PoruchAnalytics
     ▲
core/data     Supabase over Ktor, Photon geocoder, SQLDelight cache, device stores
     ▲
feature/*     validation before the network (EventActions, AccountActions)
     ▲
shared        AppGraph wires everything → PoruchApp: StateFlow<AppState> + one verb per user action
     ▲
androidApp / iosApp   render state, forward intents, own platform services
```

- **State.** `AppState` is one immutable snapshot with slices (`map`, `home`, `detail`, `library`, `chat`,
  `session`, …). Each slice has one writer: an engine or a use-case class inside `shared`. Per-screen presenters
  (`HomePresenter`, `ExplorePresenter`, `DetailPresenter`, `MyEventsPresenter`, `ProfilePresenter`) turn the snapshot into what a screen
  draws, the same way on both platforms.
- **Actions.** A tap becomes a `PoruchApp` verb. User mutations go through `AppStore.mutate`, which runs one at a time
  (a second tap meanwhile is dropped) and turns failures into an `AppNotice`. A notice is a *name*. Each app has its
  own `Wording` file that turns it into Ukrainian text.
- **Android** uses MVI. Each screen has a `Contract` (State / Intent / Effect), a `ViewModel` that observes
  `PoruchApp`, and a `Screen` composable that knows nothing about the store or navigation. `feature/Routes.kt` wires
  them to Navigation 3 and handles effects. Koin is used only on Android: view models, platform services and
  navigation entries. `shared` is wired by hand in `AppGraph`.
- **iOS.** `AppModel` owns `AppGraph` for the life of the process. It mirrors the store into `@Published` fields and
  `@Observable` screen models through presenter `observe` subscriptions.

More: [shared.md](shared.md), [domain.md](domain.md), [data.md](data.md), [android-core.md](android-core.md),
[android-features.md](android-features.md), [ios.md](ios.md).

## 4. A few flows end to end

**Opening the map.**

1. The screen reports its visible area.
2. `DiscoveryEngine` cancels the previous query (`LatestJob`) and calls `discover_events`.
3. Cards load by id.
4. The answer is cached per area in SQLite, so the next cold start, or a start offline, shows the last result at
   once.

While the map has no filters, the same request also feeds home. Category and district filters are applied on the
device, so one index serves every screen. The date filter goes to the server as a window (`p_from`, `p_to`), and an
event matches when it overlaps it, the same rule as the home day chips: an exhibition that opened in October is on
the map for "today".

**Joining an event.**

1. `join` checks the session and the rules locally (`EventActions`).
2. It calls `join_event`. The server checks again: age, blocks, capacity, whether the event needs approval.
3. The new membership updates `detail` and `library`.
4. `ReminderSync` sees the change and schedules a local reminder an hour before the start (AlarmManager on Android,
   UNUserNotificationCenter on iOS).

**Signing in.** You can browse without an account. An action that needs one returns `SessionRequired`, which shows
the sign-in screen. There are several ways to sign in:

- a code sent by e-mail (OTP);
- Google or Apple ID tokens, with a nonce from `idTokenNonce()`;
- a password.

Password recovery, and sign-up confirmation links from older versions, open through PKCE links to
`poriad://auth/callback` (`poriad-dev://` on dev). Tokens live in an encrypted store on Android and in the Keychain
on iOS. `IdentitySync.synchronize` is the single place that resets account state when the account changes. Device
state (taste, city, tickets, places) survives sign-in and sign-out.

**Push.** `PushSync` registers the device token for the current account (`register_push_token`) and unregisters it
on sign-out. When a push arrives, `PoruchApp.pushReceived` re-reads what it is about; an event change (`moved` /
`cancelled`, including the threshold's `gathered` / `unmet` / `gather_short` in the `change` field) also reloads that
event's card in the feed and on the map. `touch_device` records that the
app was opened, the city, interests and free time. If it answers true, the server also picks and sends this device's
digest, and the phone plans none itself ([digest-angles.md](../digest-angles.md)).

**Sharing a link.**

1. "Share" sends `poriad.app/e/{id}`.
2. The worker renders that page from the public `event_details` RPC, with Open Graph tags for Telegram previews. It
   also serves `apple-app-site-association` and `assetlinks.json`.
3. With the app installed, the link opens it directly. `EventLinks.eventId` parses the link and the app selects the
   event. A wall link (`/w/{id}`, `WallLinks.wallId`) opens the map with the wall's card; iPhone only, on Android the
   page opens in the browser.

## 5. The web side

- **`site/`** is static HTML, CSS and JS, published to GitHub Pages by `site.yml` on every push to `main`. It
  contains the landing page, web listings, legal pages and the organizer cabinet (`kabinet.html`).
- **`worker/`** sits in front of the whole `poriad.app/*` domain:
  - adds the CSP and security headers;
  - renders event pages and venue/artist pages (`/p/`, `/a/`); the latter show the owner's private-event offers
    from `page_services`, and `site/js/order.js` sends guest requests (`request_service`) after an email-code
    sign-in;
  - serves `/api/week?city=` for the landing: the guest `discover_events` result from the edge cache (refreshed in
    the background once it is a minute old), because a cold call to the prod database takes 3+ s;
  - forwards site analytics from `/api/t` to Amplitude, from a closed list of event names, and counts event page
    views by channel for the organizer's stats (`note_event_view`);
  - marks cabinet-made events indexable (schema.org `Event`, city pages) when the database says so (`event_indexed`).

  Routes are the `ROUTES` table in `worker/index.mjs`.
- **The cabinet** lets organizers sign in and create events on the web. "Paste an announcement" calls the
  `parse-announcement` edge function, which uses the Anthropic API to turn free text into form fields. It is
  rate-limited per address. Organizers see views by channel, sign-ups and followers there (`organizer_stats`) and get
  a Monday email report from the `push` function. See [organizer-tools.md](../organizer-tools.md). «Замовлення»
  (`#/orders`) holds up to six private-event offers and the requests guests leave on the organizer's `/p/` and `/a/`
  pages (`my_services`); each request is also emailed to the organizer by `push`. See [orders.md](../orders.md).
  «Сцени» (`#/scenes`, `#/scenes/{nightId}` from the venue page) lists open evenings by city with an inline
  request form, the venue's own evenings and incoming requests, and the organizer's requests; «Створити подію тут»
  on an accepted one writes an editor draft with the venue's address, point, date, time and capacity. See
  [scenes.md](../scenes.md).
- **Telegram channels** for each city get a daily "today" post and a Friday "weekend" post from
  `tools/telegram_post.mjs`, run by `telegram.yml`. It reads the same public RPCs as a guest.

More: [worker/README.md](../../worker/README.md), [site/README.md](../../site/README.md),
[organizers-1.5.md](../organizers-1.5.md), [tools/telegram.md](../../tools/telegram.md).

## 6. Analytics and logs

- `PoruchAnalytics.track` in shared code goes to Firebase Analytics, and also to Amplitude in prod builds. The user
  can turn analytics off in the profile.
- Crashlytics gets breadcrumbs and non-fatals. On Android, messages from foreign exceptions are dropped, because
  they can contain URLs and JSON.
- `PoruchLog` prints only in debug builds. It never prints passwords, tokens, e-mails or request bodies, and ids
  are cut to 8 characters.

More: [analytics.md](../analytics.md), [domain.md](domain.md).

## 7. Environments, CI and releases

- **dev and prod** are separate Supabase projects, separate Firebase projects and separate apps on the device
  («Поряд Dev» next to «Поряд»). Android flavors `dev` / `prod` and iOS schemes `Poruch-Dev` / `Poruch-Prod` pick
  one at build time. Each binary contains only its own environment.
- **CI** (`ci.yml`) runs on every push and runs three suites:
  - the import tests;
  - the worker and site tests (`node --test`);
  - `./gradlew jvmTest` for all KMP modules.

  iOS builds, Android lint and the SQL suites are not in CI.
- **Releases**: `iosApp/release.sh` and `androidApp/release.sh` bump the build number, commit it, build and upload to
  App Store Connect and Google Play. The owner runs them.

More: [development.md](../development.md), [roadmap.md](../roadmap.md).
