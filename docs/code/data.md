# core/data

Kotlin Multiplatform module (JVM, Android, iOS) that implements the [core/domain](domain.md) interfaces against
Supabase (PostgREST, GoTrue, Storage, Edge Functions), the Photon geocoder and a local SQLDelight database. It holds
no product rules: limits, ranking and time logic live in `core/domain`, permissions live in the database.

Wiring happens in `shared/src/commonMain/kotlin/app/poruch/shared/AppGraph.kt`: one `HttpClient` from
`platformHttpClient()` and one `SqlDriver` from `platformDatabaseDriver()` are shared by everything here and closed
in `AppGraph.close()`. Swift sees the public classes through the `shared` framework, so renaming a public declaration
breaks iOS as well as Kotlin callers.

Source: [`core/data/src`](../../core/data/src). Tests: [`commonTest`](../../core/data/src/commonTest/kotlin/app/poruch/data),
run as `./gradlew :core:data:jvmTest` (Ktor `MockEngine`, in-memory SQLite on the JVM).

## File map

| File | What it does |
|---|---|
| [api/ApiClient.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/api/ApiClient.kt) | Transport to Supabase: headers, retries, 401 re-authorization, timing logs, JSON config. |
| [api/ApiErrors.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/api/ApiErrors.kt) | `apiFailure()`: maps PostgREST / GoTrue / Edge Function failures to `AppError`. |
| [api/ImageStorage.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/api/ImageStorage.kt) | Supabase Storage: upload, server-side copy, private download, delete. |
| [account/SupabaseAuthRepository.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/account/SupabaseAuthRepository.kt) | Session `StateFlow`, refresh, sign-in flows, PKCE callback, account deletion. |
| [account/Pkce.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/account/Pkce.kt) | RFC 7636 verifier/challenge and a hand-written SHA-256. |
| [account/SupabaseProfileRepository.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/account/SupabaseProfileRepository.kt), [SupabasePreferencesRepository.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/account/SupabasePreferencesRepository.kt) | Profile card, own profile fields and avatar; interests on the server. |
| [safety/SupabaseSafetyRepository.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/safety/SupabaseSafetyRepository.kt) | Account facts (age, status), reports, blocks. |
| [events/EventData.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/events/EventData.kt) | Public facade: builds the `internal` event repositories and exposes them as domain interfaces. |
| [events/EventRpc.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/events/EventRpc.kt) | `POST /rest/v1/rpc/<name>` helpers (`call`, `read`, `readText`, `anonymous`, `function`) and `isMissingFunction()`. |
| [events/SupabaseEventDiscovery.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/events/SupabaseEventDiscovery.kt) | Map index, cards, details, search, artists, places, districts, companions; the only cached reads. |
| [events/EventCache.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/events/EventCache.kt), [MineCache.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/events/MineCache.kt) | Last discovery answer per map area; last "My events" for offline use. |
| [events/EventDto.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/events/EventDto.kt), [DiscoveryDto.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/events/DiscoveryDto.kt), [AnnouncementDto.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/events/AnnouncementDto.kt) | Wire formats and their mapping to domain models. |
| `events/Supabase*.kt` | Saved events (table + RLS), participation, authoring, join requests, chat, follows, push tokens. |
| [geo/PhotonGeoSearchRepository.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/geo/PhotonGeoSearchRepository.kt) | City search, address search and reverse geocoding through Photon. |
| [geo/PlatformTimeZoneLocator.kt](../../core/data/src/commonMain/kotlin/app/poruch/data/geo/PlatformTimeZoneLocator.kt), `geo/TimeZoneAtPlace*.kt` | Time zone of an event place; `Europe/Kiev` → `Europe/Kyiv`. |
| `local/*.kt` | Small key/value stores over `device_store` (taste, city, tickets, zones, flags, seen keys, creation id). |
| [Cache.sq](../../core/data/src/commonMain/sqldelight/app/poruch/data/cache/Cache.sq), [1.sqm](../../core/data/src/commonMain/sqldelight/app/poruch/data/cache/1.sqm) | SQLDelight schema, queries and the v1 → v2 migration. |
| `Platform*.kt` | `platformHttpClient()`, `platformDatabaseDriver()`, `secureRandomBytes()` actuals; `AndroidStorage`. |

## API client and error mapping

Every request carries `apikey` (the publishable key), an optional `Authorization: Bearer <token>`, `Prefer`
(default `return=representation`) and a JSON content type. A blank key fails fast with `AppError.NotConfigured`.

`ApiClient.json` ignores unknown keys and uses `coerceInputValues`, so a null or unknown enum value in a field that has
a default takes the default instead of failing the whole list. `request()` returns a `JsonElement`; `requestText()`
returns the raw body for large answers that are decoded straight into DTOs (the discovery index), avoiding a JSON tree.

Retries:

- Only idempotent requests are retried: `GET` by default, and read RPCs, which are `POST` and opt in through
  `EventRpc.read` / `readText` (`idempotent = true`). Writes are never retried: a lost `join_event` answer retried
  would join twice.
- One retry after a random 200–1000 ms (so that phones do not all come back at once after an outage), on a transport failure or on 502/503/504 (the Supabase gateway sometimes answers 504 on a
  freshly closed PostgREST connection). 500 comes from the database itself and is not retried.

401 handling: if a request with a token gets 401, `ApiClient` calls `reauthorize(rejectedToken)` once (set by
`SupabaseAuthRepository`), and repeats the request with the new token. Writes are repeated too, because a 401 means
the database never saw them. Pass `reauthorizable = false` when the token is not the current session's (unregistering
the push token of an account that already signed out) and for requests made while holding the session mutex.

`apiFailure()` turns a failed response into `AppFailure(error, serverCode)`:

1. Exact constant names from `raise exception 'NAME'` (PostgREST `message`) in `SERVER_ERRORS`. Never match
   substrings of the body: `"capacity" in body` once turned `CAPACITY_BELOW_ATTENDANCE` into "event full".
2. GoTrue `error_code`, or `error` from our Edge Functions, in `AUTH_ERRORS`.
3. Old GoTrue answers without `error_code`: a few known `msg` / `error_description` texts.
4. Otherwise by status: 401 → `SessionRequired`, 403 → `NotOwner`, 429 → `TooManyAttempts`, other 4xx → `Rejected`,
   anything else → `ServiceUnavailable`.

Transport failures (no network, DNS, TLS, timeouts) become `AppError.Network`; so does a 2xx body that is not JSON
(also reported). Unrecognized failures (step 4, except 401/429) are sent to
`PoruchLog.report` with method, path, status, server code and the raised constant name only. The free text of a
Postgres error is never reported, it contains values. A new server error name belongs in `SERVER_ERRORS`.

`serverCode` exists for compatibility: `PGRST202` ("no function with this signature") is how the app tells an older
database from a refusal (`Throwable.isMissingFunction()`).

## Older servers

Production can lag behind the app, so the client degrades instead of failing:

- Optional RPCs (`search_places`, `place_cards`, `search_artists`, `artist_radar`, `popular_artists`, `city_districts`,
  `company_teaser`, `my_chat_unread`, `event_questions`, `my_payment_details`, `my_join_requests`, push RPCs) answer
  empty or silent on `PGRST202`.
- `discover_events` missing → falls back to `search_events_in_view` for the rest of the process
  (`hasIndexRpc`), without caching.
- Optional parameters are sent only when set (`p_contact_url`, `p_thread`, `p_image`). Parameters that are always
  sent (`p_cinema`, `p_prepay`, `p_link_only`, `p_address_hidden`) need their migration on the server first: PostgREST answers `PGRST202`
  to an unknown parameter.
- DTO fields are added only with defaults: `jsonb_strip_nulls` drops empty fields, and older servers and the SQLite
  cache do not have new ones. A required field fails the whole list because of one row.
- The discovery index is an array of tuples; positions in `DiscoveryDto.Column` must match `jsonb_build_array` in
  `discover_events`. Positions from 11 up are optional (`Column.WIDTH`). A row with null coordinates is an event whose
  address is hidden from you: it stays in the feed (`latitude`/`longitude` null) and never becomes a pin. Apps 1.5 and
  older drop such rows entirely.
  Position 16 (`Column.TIER`) is the server's display tier; position 15 still flags a pin for builds before it.
  Position 17 (`Column.MINUTES`, migration `20261216120000_index_minutes`) is the duration in minutes, so the map
  knows when an event ends (`EventIndexEntry.endInstant`); minutes rather than an ISO time keep each row a few bytes.
  Position 18 (`Column.FREE`, migration `20261216130000_index_free`) is 1 for free entry, null otherwise: the same rule
  as `Event.isFreeToAttend`, so the home day panel counts free events from the whole index.

## Auth, session and refresh

`SupabaseAuthRepository` talks to GoTrue REST and keeps one JSON document in `SecureSessionStore` (Keychain /
encrypted preferences): `user_id`, `access_token`, `refresh_token`, `expires_at`, plus a PKCE verifier per pending
email flow (`pkce_signup`, `pkce_recovery`; older builds wrote one `pkce_verifier` with `pkce_flow`). A signup email and
a recovery email can be pending at the same time; writing a session keeps the other flows' verifiers.

- `session: StateFlow<UserSession?>` is set only after the store is written. `UserSession.providers` and `methods`
  come from the access token's `app_metadata.providers` and `amr` claims.
- Expiry is computed from `expires_in` and the device clock, never from the server's `expires_at`: a skewed clock made
  a dead token look fresh, or refreshed on every request. `accessToken()` refreshes when less than 60 s remain.
- A `Mutex` serializes every session change and refresh, so concurrent callers refresh once. Concurrent 401s also
  refresh once: `refreshRejected` returns the current token if the rejected one was already replaced.
- No request made inside the mutex may trigger `reauthorize` (the mutex is not reentrant): those requests send no
  token or use `reauthorizable = false` (logout).
- A refused refresh (`SessionRequired`, `InvalidCredentials`, `Rejected`) drops the session; other failures
  (network, 5xx) keep it. `shared` notices a session that vanished without a sign-out and releases its push token.

Flows:

- Password: `/token?grant_type=password`.
- Email code: `/otp` with `create_user = true`, then `/verify` (`type = email`). GoTrue reports a wrong code as
  `otp_expired` / 403, which becomes `AppError.InvalidCode`. Same request as the site (`site/js/auth.js`).
- Google / Apple: `idTokenNonce()` returns the SHA-256 hex of a one-shot raw nonce for the provider; the raw nonce goes
  to `/token?grant_type=id_token`, so GoTrue can check the provider's token.
- Password recovery uses PKCE (S256) with `redirect_to = <scheme>://auth/callback`. Email/password sign-up was
  removed after 1.5 (new accounts come from the emailed code or Google/Apple), but `pkce_signup` is still read so a
  confirmation link sent by an older build keeps working.
- `handleCallback(url)` accepts only `<scheme>://auth/callback?code=…`. Tokens in the fragment (implicit flow) are
  refused: another app could plant its own session. The email does not say which flow it belongs to, so the code is
  tried with the recovery verifier, then signup, then the legacy one; a wrong verifier is refused as
  `bad_code_verifier` without burning the code. No verifier at all → `LinkExpired`; none matched →
  `LinkOnAnotherDevice`. Returns `true` for recovery.
- `signOut()` gets a fresh token before taking the mutex (an expired one would leave the refresh token alive on the
  server), calls `/logout?scope=local`, and clears the session even if that fails.
- `verifyPassword()` does a separate password grant without storing it, then closes that extra session with
  `scope=local` (a plain logout is global and would sign this device out too).
- `deleteAccount()` calls the `delete-account` Edge Function, which checks the password itself (`{"error":"password"}`)
  and refuses organizers whose upcoming online-paid events already have sign-ups (`paid_events`). Only success or 401 clears the local session; a
  network error keeps the person signed in to retry.

`Pkce` uses `secureRandomBytes()` (`SecureRandom` on JVM/Android, `SecRandomCopyBytes` on iOS) and a local SHA-256,
because there is no common digest across targets.

## Events

`EventData` builds `EventRpc`, `MineCache` and the `internal` repositories; outside the module only the domain
interfaces are visible. `EventRpc.call` (writes, no retry), `read` / `readText` (retried reads), `anonymous`
(anon role, used to release a push token without a session) and `function` (Edge Function, e.g.
`parse-announcement`, also open to guests). `people()` returns an empty list for guests instead of asking.

- Discovery: `discover_events` returns the whole index for the area (capped by `DiscoveryRules.INDEX_CAP`) and the
  first cards; further cards come from `event_cards_by_ids` in batches of `CARD_BATCH`. Decoding and cache writes run
  on `compute` (`Dispatchers.Default`; `Dispatchers.IO` is not in commonMain).
- `EventDto` splits the flat `event_result` row into `Gathering` (origin `community`, requires organizer and
  capacity, otherwise an event without actions) or `Listing` (source name required for attribution, falling back to
  `organizer_name`). `media == null` means "not loaded" (cards), not "no media": `Event.mediaLoaded` relies on it.
- The "gather or cancel" threshold ([gathering.md](../gathering.md)): `gather_min`, `gather_by` and `gather_state` are
  optional; `Gathering.goal` is set only when all three are present and the state is known, so an older server (or
  an event without a threshold) decodes as a plain event.
- Authoring (`draftParams`): `p_price` is always sent, 0 clears the price (null is read as an old client that keeps
  it); `p_media = null` keeps the server's media, a list must contain only files already in the event's folder.
- Saved events go straight to the `saved_events` table (RLS owns the rule), with `ignore-duplicates`.
- Push tokens: `register` sends `p_features` (which pushes this build can show) and retries without it on an older
  server; every push call is silent on `PGRST202`.

Storage (`ImageStorage`): public buckets `event-images` and `event-videos`, private `payment-proofs` (downloaded with
the person's token). The first path segment is always the owner's user id: Storage policies read it, and account
deletion removes the folder. `copy` duplicates our own file into the new event's folder ("Repeat"), so the server's
`assert_media` folder check stays strict. `delete` ignores URLs that are not ours. Uploads get a 120 s request
timeout (the client default of 30 s needs over 2 Mbit/s up for an 8 MB video); stalled sockets still hit the
30 s socket timeout. Upload failures surface as `ImageUploadFailed`, download/delete transport failures as `Network`.

## Place cards

«Місця»: venues a person can visit without an event (a climbing gym, a padel court, a museum). The pilot city is Odesa.

- A card is nine nullable columns on `public.places` (`genre, kind, about, price, hours, link, phone, checked_at,
  until`). A row without `kind` is an ordinary venue. The check `places_card_whole` allows either all four required
  fields or none at all, so there is no half-filled card.
- `public.place_card(places)` is the only place that decides whether a card is visible: it must have been checked in the
  last 120 days and `until` must not have passed. PostgREST exposes it as a computed field (`select=…,place_card`), and
  `place_cards(p_city)` returns the list for the map. `upcoming` counts events by the same rules as `place_events`, so
  a card never promises more events than it opens. Clients do not repeat any of this.
- `about` is a JSON array of sentences, `[{"text", "until"?, "now"?}]`. `place_card()` joins them for the clients: ordinary
  sentences become `about` (paragraphs split by an empty line), sentences with `now` become `now`, the block «Зараз тут»
  (holiday hours, a closure, a group that recruits, an exhibition whose end nobody announced). Anything with a start and
  an end is an event of the venue, never a sentence. After the day in `until` a sentence disappears by itself, so an old exhibition
  never stays on a card. `now` needs `until`: when the venue
  has not announced an end, we put a month, and the sentence is checked again by then. At least one sentence must have
  neither mark.
- The apps fold a long `about` (`PlaceCard.folds`, `ABOUT_OPEN`) behind «Читати далі»; «Зараз тут» is always open.
- The source of truth is `tools/ingest/places/<city>.json`, not the database. `tools/ingest/place_cards.py` turns it into
  SQL and refuses the whole file if a filled field that people see has no `proof`, or if two cards share a point.
  Proofs of `price` and `hours` also need a day: `date` of the proof itself, or `seen`, the day we read an undated page. When it is
  too old (price 183 days, hours 365) the field is written as `null` with a warning, so one old price never blocks another
  change. `until` is only our own hiding date and is never shown, so it has no proof.
- The point is where a visitor walks in, not what the geocoder returns for the address: a wrong house number once put a riding
  club 3 km away. Take the map link the venue itself publishes, compare it with a second map, and note it in `proof.point`.
- Every sentence of `about` has its own `proof`: the page and a literal quote of at most 15 words. Proofs stay in the JSON,
  they never reach the database. `python3 -m tools.ingest.place_cards --check [ref …]` opens those pages again and prints
  every quote that is no longer there. Run it before writing cards. It skips Instagram and pages closed by robots.txt:
  check those by hand.
- Events of a venue, exhibitions included, use the ingest source `places` ([event-ingestion.md](../event-ingestion.md)) and
  stand on the card's own point, or on their own `point` when the venue holds them in another building. The daily CI import
  skips this source (`Source.manual`): a scheduled Claude Code task finds the events in Chrome and writes them itself
  (skill `places-events`). The card shows up to
  `PlaceCardRules.EVENTS_SHOWN` of them right under the description: first what has not started yet, then running
  exhibitions, because `place_events` alone would put four exhibitions before tomorrow's concert.
- To remove a venue at its request, set `"off": true` and write the file again: the card goes, the venue, its events and
  followers stay.
- Never describe a venue from its name or type. `price` or `hours` without a source stays `null`, and the UI says
  «Ціну уточніть у закладі».
- The app loads the list per city and asks again after an hour (`EventDiscovery.placeCards`); an older server without the RPC gives an empty list and the
  chip «Місця» does not appear.

## Caching and local stores

One SQLite database (`PoruchDatabase`, [Cache.sq](../../core/data/src/commonMain/sqldelight/app/poruch/data/cache/Cache.sq))
with two tables that have different promises:

- `cached_response` may be dropped at any time. `EventCache` stores the last discovery answer per area so the map can
  draw before the network answers. The key is `user | centre@zoom | category | from | to | text | available`; the
  centre is rounded to `CACHE_KEY_PRECISION` (≈110 m) and zoom is `floor(log2(height))`, so small map moves hit the
  same row. Each write evicts rows older than `CACHE_TTL_HOURS` and keeps the newest `CACHE_ENTRIES`. A response is
  not written if the account changed while it was in flight. A row that no longer decodes counts as a miss.
- `device_store` is never evicted. Keys starting with `device:` belong to the phone and survive sign-out
  (`clearPrivateDevice` deletes every other key):
  `device:taste`, `device:city`, `device:reminders`, `device:reminder_eves`, `device:digest`, `device:digest_asks`, `device:analytics`, `device:winback`,
  `device:saved` and `device:artists` (guest data, moved to the account after sign-in), `device:zones`,
  `device:tickets`, `device:push-unregister`.
  Account-scoped keys have no prefix and disappear on sign-out: `mine:events|saved|queued` (`MineCache`, offline
  "My events"), `requests-seen:<uid>`, `chat-seen:<uid>`, `bought-asked:<uid>` (events already asked "Remind me the day before?"), `good-days:<uid>`
  (`LocalSeenRequests`), `pending-creation:<uid>` (`PersistentCreationIdentity`).

Stores never crash on corrupted JSON: they return defaults. `PersistentCreationIdentity` fingerprints the whole
`EventDraft.toString()`, so a retried publish reuses the same id only for an identical draft. `LocalPendingUnregister`
stores the push token and user id, never an access token.

Threading: the `Local*` stores and `EventDiscovery.cached()` are synchronous. `shared` calls `cached()` inside
`withContext(compute)`; discovery and `MineCache` writes happen on `Dispatchers.Default`.

Schema changes: snapshots of every version live in `src/commonMain/sqldelight/databases/<version>.db` and
`verifyMigrations` fails the build if the migrations do not reproduce the current schema. Before adding `N.sqm`, run
`./gradlew :core:data:generateCommonMainPoruchDatabaseSchema`. A migration file is mandatory for any `CREATE TABLE`
change: without it `Schema.migrate` is empty and installed apps fail on the first write.

## Geocoding and time zones

`PhotonGeoSearchRepository` uses the public komoot Photon instance; the `User-Agent` with a contact (from `AppConfig`)
is a condition of using it. `limit` is doubled because Photon applies it before our filters. Results from Russia are
dropped by `countrycode` (names depend on the query language). City search keeps only `city`, `town` and `village`
and fails with an `AppError`; address search and reverse geocoding fail silently, because a pin can always be placed
by hand. Reverse geocoding asks for 5 answers and prefers a house, then a street, then any name (the nearest feature
is often a park).

Every request sends `lang=default`, so names come as OSM has them («Одеса», «Дерибасівська вулиця»). Without it Photon
follows `Accept-Language`, and iOS sends the phone's language: an English iPhone wrote «Odesa» and «Kyiv» into events
before 1.5.2. The database guards against older builds: trigger `events_city` (migration `20261209120000_event_city`)
replaces a city name with no Cyrillic letters by the covered city within 25 km of the point (`private.covered_city`, the
same list and radius as `HomeLocation.covered` / `around`); imported events are left alone. Curfew notes, city pushes
and the artist radar match events by city name, so a Latin name cut an event off from them.

`PlatformTimeZoneLocator.zoneAt` wraps the `timeZoneAt` actuals and renames zones from tzdb 2022b
(`Europe/Kiev`, `Uzhgorod`, `Zaporozhye` → `Europe/Kyiv`) when the system knows the new name; the database, migrations
and import all write `Europe/Kyiv`. Failures give `null` (the editor keeps the device zone); cancellation propagates.

- Android: no "zone at point" API, so the country comes from `Geocoder` (listener API on 33+, blocking call on
  `Dispatchers.IO` before) and the zone from ICU. With several zones per country (Ukraine: Kyiv and Simferopol) the
  one with the same rules as the device wins; ICU still returns `Europe/Kiev` as canonical.
- iOS: `CLGeocoder` placemark time zone; cancelling the coroutine cancels the geocode.
- JVM: always `null`.

## Platform actuals

| | Android | iOS | JVM |
|---|---|---|---|
| `platformHttpClient()` | OkHttp | Darwin | CIO |
| `platformDatabaseDriver()` | `AndroidSqliteDriver`, file `poruch.db` | `NativeSqliteDriver`, `poruch.db` | in-memory `JdbcSqliteDriver` |
| `secureRandomBytes()` | `SecureRandom` | `SecRandomCopyBytes` | `SecureRandom` |

All clients install `HttpTimeout` with 10 s connect, 30 s request and 30 s socket timeouts (Darwin would otherwise
wait a minute). On Android, `AndroidStorage.context` must be set before the graph is built; `shared`'s
`PlatformSetup.initialize` stores the application context, never an activity.

## Logging and privacy

- HTTP logs carry method, path, status and duration only. Bodies can contain passwords and tokens and are never logged.
- Geocoder logs carry the query length, not the text.
- Storage paths contain the owner's id, so failures are reported as "storage upload/copy/download/delete" only.
- Unrecognized server failures are reported with constant names only (see above); `PoruchLog.e` adds just the
  exception class, because Ktor messages contain full URLs with ids.
- Ids in debug logs go through `shortId()`.

## Gotchas

- Never swallow `CancellationException`: catch it first and rethrow when catching `Exception`, and do not wrap a
  suspend call in `runCatching` unless every failure but the expected one is rethrown.
- Throw only `AppFailure` out of this module; map transport exceptions (`Network`) so `asAppError()` does not file
  them as unexpected crashes.
- New RPC parameter or required DTO field → server migration first, or old production breaks (`PGRST202` / parse
  failure for the whole list).
- `hasIndexRpc = false` sticks until the process restarts.
- `MineCache.write` and `EventCache` writes check the account at the start of the request against the current one;
  keep that check when adding cached reads, or one account's data survives into the next.
