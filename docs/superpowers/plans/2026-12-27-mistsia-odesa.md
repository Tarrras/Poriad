# «Місця» в Одесі: Implementation Plan

> **Changed on 27.12.2026:** `first_time` became `about` (sentences with proofs, `until`, `now`), and venue events come through the
> ingest source `places`. See the note at the top of the design doc.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.
> Steps use checkbox (`- [ ]`) syntax for tracking. Execution: native, one fresh reviewer at the end (Task 11).

**Goal:** 50 permanent places in Odesa show on the map as rings, open as a card, and have a web page an owner can claim.

**Architecture:** Nine card columns on `public.places`; one SQL function decides whether a card is visible, and both the city
list RPC and the site read through it. Shared Kotlin loads cards per city, filters them and holds the opened card; Android and
iOS only draw. A repo JSON file is the source of truth, written to the database by a Python tool that refuses unproven fields.

**Tech Stack:** Postgres/PostgREST, Python 3 (`tools/apply_sql.py`), Kotlin Multiplatform, Compose + MapLibre, SwiftUI +
MapLibre, Cloudflare Worker, static site JS.

**Spec:** [2026-12-25-mistsia-odesa-design.md](../specs/2026-12-25-mistsia-odesa-design.md)

**Worktree:** `.claude/worktrees/mistsia-odesa`, branch `feat/mistsia-odesa`. All paths below are relative to it.

## Global Constraints

- Dev only (`--env dev`). Prod, commits, pushes, `wrangler deploy` and release scripts need the owner's separate «так». "Commit" steps are
  therefore absent: every task ends uncommitted.
- Card visible: `kind` set, Kyiv date − `checked_at` ≤ 120 days, `until` empty or ≥ today. Lives only in the database.
- `genre`, `kind`, `first_time`, `checked_at`: all or none. `link` starts with `https://`, `phone` with `+380`.
- Cards never enter `totalFound`, category counters, «Сьогодні», the home feed, collections or pushes. `search_places` is unchanged.
- Row cap 200, guest statement timeout 8 s. An old server without the function gives an empty list.
- Copy is Ukrainian, «ви», in `strings.xml` only; iOS via `tools/generate_copy.py`. Colors and sizes come from tokens.
- Code comments: Ukrainian and rare. Docs in English, in the same change. Never swallow `CancellationException`.
- Analytics carries no ids or names. iOS ≥ 17, Android API ≥ 26.

## Review Focus

1. The person opens a followed place on a dead connection: the map must not hang waiting for cards. After 2 s it behaves as today
   (Task 4, `aFollowedPlaceOpensAsBeforeWhenCardsHang`).
2. The city changes while the old city's cards are still loading: they must never appear in the new city (Task 4,
   `cardsOfTheOldCityNeverLandInTheNewOne`).
3. A refresh drops the card the person is reading: the sheet stays until they close it (Task 4, `anOpenCardSurvivesARefreshThatDropsIt`).
4. The daily import upserts a row at a card's coordinates: card fields must survive (Task 1, SQL test).
5. A card value with `<`, `"` or a non-https link reaches the web page: escaped, and never a clickable `javascript:` (Task 9).

---

### Task 1: Database

**Files:** Create `supabase/migrations/20261227120000_place_cards.sql`, `supabase/tests/place_cards.sql`. Modify `supabase/README.md`.

**Interfaces — produces:**
- `public.place_card(p public.places) returns jsonb` (stable, computed field): null when not visible, else `{genre, kind, first_time,
  price, hours, link, phone, checked_at}`. PostgREST selects it as `place_card`.
- `public.place_cards(p_city text) returns jsonb`: array of the same object plus `id, name, address, latitude, longitude, upcoming`, by name, ≤ 200.

- [ ] SQL test in one transaction with rollback, ids `…-pc-…` made in the test city «Тестоград»: fresh card visible; no `kind`, `checked_at` =
  today − 121, `until` = yesterday, other city are absent; today − 120 and `until` = today are present; half a card raises
  `check_violation`; `http://` link and bad phone raise; `anon` selects through the RPC and cannot update; an import-style upsert on the same
  coordinates keeps `kind`; `upcoming` equals the number of `place_events(id, p_cinema => true)` rows.
- [ ] Run on dev: fails with «function place_cards does not exist».
- [ ] Migration: columns, constraints, two functions, grants as in other guest RPCs, `statement_timeout = '8s'`. `upcoming` repeats the `where`
  of `place_events` for `p_cinema => true`.
- [ ] `python3 tools/apply_sql.py migrations --env dev --only place_cards --apply`, rerun the test: passes.

### Task 2: Cards file and writer

**Files:** Create `tools/ingest/places/odesa.json` (moved from the spec folder), `tools/ingest/place_cards.py`, `tools/ingest/test_place_cards.py`.

**Interfaces — produces:** `problems(cards, today) -> list[str]`, `to_sql(cards) -> str`; CLI `python3 -m tools.ingest.place_cards > out.sql`
exits 1 and prints every problem.

- [ ] unittest: the real file has no problems and 50 cards; each of these gives a problem: missing proof for a filled field, `first_time`
  without proof `says`, future `checked_at`, unknown genre, duplicate id, duplicate point, `http://` link; `off` row emits nulls for all nine
  card fields and still keeps name/address; quotes in text are escaped.
- [ ] Writer: one `insert … on conflict (id) do update`, `source = 'manual'`, never mentions `owner_id` or `slug`; a foreign row at the same
  point breaks on the unique constraint and rolls everything back.
- [ ] Write to dev through `apply_sql.py dump … --env dev --apply`. Check: `place_cards('Одеса')` returns 50; writing again with `--force`
  changes nothing but `updated_at`; one row with `off` disappears and the next normal write brings it back.

### Task 3: Domain and data

**Files:** Create `core/domain/…/PlaceCard.kt`. Modify `EventAccess.kt`, `Rules.kt`, `core/data/…/events/{SupabaseEventDiscovery,EventDto}.kt`.
Test `core/domain/…/PlaceCardTest.kt`, `core/data/…/EventDtoTest.kt`.

**Interfaces — produces:**
```kotlin
data class PlaceCard(val place: Place, val genre: EventCategory, val kind: String, val firstTime: String,
    val price: String?, val hours: String?, val link: String?, val phone: String?, val checkedAt: String) {
    val id: String; val isInstagram: Boolean
    fun matches(text: String): Boolean        // name, kind or firstTime, case-insensitive
}
suspend fun EventDiscovery.placeCards(city: String): List<PlaceCard>   // default emptyList()
PlaceCardRules.FRESH_MS = 3_600_000L; WAIT_MS = 2_000L; EVENTS_SHOWN = 3
```
- [ ] Tests: `matches("ПАДЛ")`; `isInstagram` for `https://www.instagram.com/x`, false for `https://instagram.com.evil.ua`; DTO decodes a row with null
  price/hours/link/phone; an unknown genre becomes `UNKNOWN`.

### Task 4: Shared loading and opening

**Files:** Modify `DiscoveryState.kt`, `DiscoveryEngine.kt`, `FollowUseCases.kt`, `PoruchApp.kt`. Test `PlaceCardsTest.kt` (new), `TestFakes.kt`.

**Interfaces — produces:**
```kotlin
CityState(…, placeCards: List<PlaceCard>, placeCardsOf: String?)
data class OpenCard(val card: PlaceCard, val events: List<Event> = emptyList())
MapFeed(…, openCard: OpenCard?, cardFocus: Int)          // cardFocus grows when the camera must move
PoruchApp.openPlaceCard(card: PlaceCard, from: String)   // map | list | search | follow
PoruchApp.closePlaceCard()
PoruchApp.openPlace(placeId)                             // card first, focusPlace otherwise
```
- [ ] Tests (fake `placeCards`, `placeCardCalls`, `failPlaceCards`, `hangPlaceCards`): loaded with the city; reloaded on another city; not reloaded
  within the hour, reloaded after it, also from `refreshIfStale` while the feed is fresh; a failure keeps the list and says nothing; an empty
  server list is fine; `from = "map"` leaves `cardFocus`, others raise it; events are asked only when `upcoming > 0`, at most three; opening from a follow
  in the same city, in another city (city switches), without a card (as before); plus the three Review Focus tests.
- [ ] `loadPlaceCards()` beside `loadDistricts()`, called from `refresh()` and at the top of `refreshIfStale()`. Android `FollowsViewModel` switches
  from `focusPlace` to `openPlace`.

### Task 5: Shared screen state

**Files:** Modify `ExplorePresenter.kt`. Test `PlaceCardsTest.kt`.

**Interfaces — produces, in `ExploreScreenState`:**
```kotlin
hasPlaceCards: Boolean        // the city has cards: show the chip
placeCards: List<PlaceCard>   // filtered, by distance with «Поруч зі мною», else by name
rings: List<PlaceCard>        // on the map: layer on, no event pin at the point; the opened one always
placesOnMap: Boolean
foundCards: List<PlaceCard>   // for the search group «Місця»; `places` loses the same ids
placesInstead: Int            // cards to offer when there are no events, else 0
openCard: OpenCard?; cardFocus: Int; cardFollowing: Boolean
fun kmTo(card: PlaceCard): Int?
```
and `ExplorePresenter.openCard(id, from)`, `closeCard()`, `showPlaces(on)`, `toggleFollowCard(): Boolean`, `cardLink(to)` (site | call | route).

- [ ] One test per row of the spec's filter table; `countOf` is null (not 0) for a genre with cards and no events, while `empty_category` still fires;
  counters and `totalFound` do not change; guest follow returns false; analytics props of `place_open`, `place_link`, `place_layer`.

### Task 6: Android

**Files:** Modify `EventMap.kt`, `MapLayers.kt`, `ui/Tokens.kt`, `platform/SystemActions.kt` (`dial(phone)`), `feature/explore/*`, `feature/Routes.kt`,
`ui/Rows.kt`, `strings.xml`. Create `feature/explore/PlaceSheets.kt` (`PlacesSheet`, `PlaceCardSheet`).

- [ ] Ring source and `CircleLayer` below `clusterLayer`; radius by zoom 11 → 4 dp, 15 → 9 dp, opened ×1.6; fill `Paper.face`, stroke by genre.
- [ ] `tap`: exact point (pin, cluster, ring), then ±26 dp in the same order.
- [ ] Camera to the ring on `cardFocus`; chip after «З ким»; sheets; search rows; quiet card; filters button; mail through `writeEmail`.
- [ ] `:androidApp:compileDevDebugKotlin`, `:androidApp:testDevDebugUnitTest` if it exists.

### Task 7: iOS

**Files:** Modify `Platform/EventMap.swift`, `Features/Discovery/{DiscoveryView,DiscoverySheet,MapSheets}.swift`, `DesignSystem/ResultRows.swift`,
`Platform/SystemActions.swift`. Create `Features/Discovery/PlaceSheets.swift`. Run `generate_copy.py` and `sync_xcode_sources.py`.

- [ ] Same behaviour, order and copy as Task 6. A sheet opened from another sheet waits for its dismissal.
- [ ] `xcodebuild … -scheme Poruch-Dev … build` succeeds.

### Task 8: Analytics and code docs

- [ ] `docs/analytics.md`: `place_open`, `place_link`, `place_layer`, `follow` `from = place_card`. `docs/code/`: data, shared, domain, Android, iOS, site pages
  that describe the changed behaviour.

### Task 9: Worker

**Files:** Modify `worker/index.mjs`, `worker/profile.test.mjs`, `worker/cities.test.mjs`.

- [ ] Tests: page with a card has title «Dynamica: скеледром і падл, Одеса», «Вперше тут?», price, hours, phone, link, «Дані за 26 грудня»,
  `index, follow`, no «Поки без подій»; without a card it is byte-for-byte as before and `noindex`; `<script>` in a value is escaped and a `javascript:`
  link is not rendered; an ownerless card page links to `/kabinet?from=place#/account/{id}`, an owned one does not.
- [ ] Tests: `/afisha/odesa` lists cards; `/afisha/odesa/vykhidni` does not ask for them; a `place_cards` failure keeps the page at 200 without the block.
- [ ] `profileResponse` selects `…,owner_id,place_card`; `cityResponse` asks `place_cards` only for `key === ""`.

### Task 10: Cabinet

**Files:** Modify `site/js/kabinet.js`, `tools/kabinet_test.mjs`.

- [ ] Route `#/account/{uuid}`: after sign-in (the hash survives Google and mail through `comeback()`), read the place's name, ask «Забрати сторінку
  Dynamica?», call `claim_place` for exactly that id, then replace the hash with `#/account`. Already mine — no question. A refusal does not ask again.
- [ ] Tests: the right id is claimed; refusal claims nothing; a foreign or unknown id shows the existing error text.

### Task 11: Review and device check

- [ ] All suites from CLAUDE.md «Commands», both app builds, SQL test on dev.
- [ ] One fresh reviewer over the whole diff against the spec; fix what is real.
- [ ] Emulator, simulator and local worker by hand: ring beside a pin, touch, chip, camera, card without a link, large font, dark theme, list under
  TalkBack/VoiceOver semantics. Screenshots to the owner.
