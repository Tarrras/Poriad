# «Сцени»: вільні вечори закладів

Third big bet for small and medium organizers (after «Зберемо — проведемо» and «Замовити»). A venue that owns its `/p/`
page publishes free evenings and its terms. An organizer finds a free evening, applies, and the venue sees what the
organizer has already run on Poriad. Accepted means the evening is theirs: the cabinet pre-fills a new event at that
address and date. Web only (site, cabinet, worker, push mail); the apps are untouched.

Why: a bar wants its empty Tuesday filled, a quiz host needs a room for 40. Instagram, Google Forms and Telegram do not
match the two. It works without an audience on Poriad and every accepted evening is a new event on the map. It also gives
outreach a reason to write to venues, not only to organizers.

Rules:

- No money through Poriad. Terms are information only: free, minimum spend per guest, or rent.
- A venue is a `places` row with `owner_id` (claimed in «Акаунт», up to 3 per person). An evening is shown only while
  the owner's account is active and the viewer is not blocked by or blocking the owner.
- Organizer history for the venue: past published events the organizer created on Poriad and how many people signed up
  to them (approved members other than the organizer), plus upcoming events. Counted at read time.

## Data

`public.venue_nights`: `place_id`, `day`, `time_from`, `time_to` (null = open end; earlier than `time_from` = past
midnight), `capacity` (null = not said), `terms` `free|min_check|rent`, `price` (null for free, else 1..1 000 000),
`note` (≤ 400), `status` `open|taken`. Unique `(place_id, day, time_from)`.

`public.night_requests`: `night_id` (cascade), `organizer_id`, `people` (null or 1..2000), `message` (1..1000), `status`
`new|accepted|declined`, `created_at`, `decided_at`. Unique `(night_id, organizer_id)`.

Both tables: RLS on, no grants; everything goes through RPCs.

## RPCs

| RPC | Who | What |
| --- | --- | --- |
| `open_nights(p_city text, p_place uuid)` | anon, authenticated | Upcoming open evenings (today and later, Kyiv), soonest first, at most 200. Either filter may be null. |
| `my_scenes()` | authenticated | `{places, nights, sent}`: own places; own evenings from 30 days ago with incoming requests and organizer history; own requests for 180 days with the evening and place (venue owner's email only once accepted). |
| `save_nights(p_place, p_days date[], p_time_from, p_time_to, p_capacity, p_terms, p_price, p_note)` | place owner | 1..12 days, each from today to +180 days. Existing `(day, time_from)` is skipped. At most 40 open upcoming evenings per place. Returns the created rows. Errors `NIGHT_INVALID`, `NIGHTS_LIMIT`, `NOT_FOUND`. |
| `delete_night(p_id)` | place owner | Only open evenings; their requests go with them. |
| `request_night(p_night, p_people, p_message)` | any confirmed account but the owner | Evening must be open and not past. One request per evening, five per 24 hours. Errors `NOT_FOUND`, `REQUEST_INVALID`, `REQUEST_LIMIT`, `OBJECTIONABLE_CONTENT`. |
| `decide_night_request(p_id, p_accept)` | place owner | Only `new` requests. Accept takes the evening and declines the other new requests on it. |

## Mail (push, `night_request` and `night_decision`)

- New request → the venue owner: evening, organizer and history, people, message, organizer email; Reply-To the
  organizer. Button «Відкрити Сцени».
- Accepted → the organizer: which evening, Reply-To the venue owner, button «Створити подію» (cabinet `#/scenes`).
- Declined (by the venue, or because another organizer got the evening) → the organizer, button «Інші вільні вечори».

## Site

- Cabinet `#/scenes` (nav «Сцени», with a count of new requests): «Ваш заклад» (only for place owners: add evenings
  with weekly repeat for 1, 4, 8 or 12 weeks, incoming requests with the organizer's history, accept or decline, remove
  open evenings), «Вільні вечори» (city filter, the organizer's own city first; the owner's own evenings are left out;
  apply inline), «Мої заявки» (status; accepted has «Створити подію тут», which replaces the editor draft with the
  venue's name and address, its map point, the date, time and capacity, and «Написати закладу»). `#/scenes/{night}`
  opens the form for that evening, or says it is gone. Helpers are tested in `tools/scenes_test.mjs`; analytics event
  `kab_scenes` ([analytics.md](analytics.md)).
- `/p/{slug}`: block «Провести тут свою подію» after «Замовити для своїх», only for places with an owner: one ticket
  per group of identical evenings (time, capacity, terms, note), dates as links to `/kabinet#/scenes/{night}`.
