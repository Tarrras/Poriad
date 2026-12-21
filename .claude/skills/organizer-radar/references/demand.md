# Попит і дефіцит жанрів

Радар шукає те, що люди обирають в онбордингу, а афіша майже не дає. Поле `demand` файлу стану — знімок цього
розриву, `gap_queries` — запити Google під кожен жанр дефіциту.

## Оновлення `demand` (раз на місяць або коли змінилась афіша міста)

Prod, лише SELECT (ToolSearch `select:mcp__supabase__execute_sql`). Місто людини лежить у `private.devices`
(застосунок пише його й для гостей), вибір жанрів — там само в `interests`.

```sql
with d as (
  select city, unnest(interests) g, count(*) over (partition by city) n
  from private.devices where city is not null and coalesce(array_length(interests,1),0) > 0
), want as (
  select city, g, round(100.0*count(*)/max(n),0) picked, max(n) devices from d group by city, g
), e as (
  select city, category g, count(*) over (partition by city) n from events
  where status='published' and merged_into is null and companion_of is null
    and starts_at >= now() and starts_at < now() + interval '14 days'
), have as (
  select city, g, round(100.0*count(*)/max(n),1) afisha from e group by city, g
)
select w.city, w.devices, w.g, w.picked, coalesce(h.afisha,0) afisha,
       round(w.picked*(1-coalesce(h.afisha,0)/100.0)) gap
from want w left join have h using (city, g)
where w.city = '<Місто>' and w.g not in ('kids','art')
order by gap desc;
```

У `demand.gaps` пиши жанри, яких в афіші до 3%: `"жанр": [обрали %, частка в афіші %]`. Музику й стендап, якщо
їх в афіші більше, не шукай: їх уже везуть афіші. Діти й мистецтво в афіші в надлишку, їх радар не шукає взагалі.
Онови `demand.updated` і `demand.devices`.

## Запити під дефіцит

`gap_queries`: `{"жанр": {"\"<Місто>\" <запит>": дата або null}}`. Шаблони:

| Жанр | Запити |
|---|---|
| food | дегустація; "винна вечеря" OR гастровечеря; "кулінарний майстер-клас"; "сирна дегустація" OR "кавова дегустація" OR "чайна церемонія" |
| social | "speaking club" OR "розмовний клуб"; нетворкінг; "вечір знайомств" OR "speed dating"; "клуб за інтересами" OR "зустріч однодумців" |
| outdoors | "похід вихідного дня" OR хайкінг; велопрогулянка OR велозаїзд; "йога в парку" OR "ранкова йога"; "еко-прогулянка" OR екостежка OR "прогулянка парком" |
| games | квіз; мафія; настолки OR ігротека OR "настільні ігри"; "рольова гра" OR НРІ |
| sport | "біговий клуб" OR пробіжка; забіг; "аматорський турнір" OR турнір; падел OR волейбол OR "настільний теніс" |
| tours, conference, comedy | екскурсія, лекція, стендап — лише там, де вони в дефіциті |

Шукай `site:instagram.com <запит>` з `&tbs=qdr:m` у посиланні (лише пости за місяць): без нього Google дає
минулорічні анонси. Новий акаунт — у queue з текстом «google <дата> (ніша, <жанр>): <що знайдено>».

## Де живуть події дефіцитних жанрів (пошук 20.12)

Радар бере лише пости Instagram. Подія з сайту йде не в `events`, а в окреме джерело `tools/ingest/sources.py`
(`NOT_INSTAGRAM`). Акаунти, знайдені через сайти, лежать у queue з приміткою «сайт …».

| Жанр | Де анонсують | Відкриті сайти з датами (robots дозволяє) |
|---|---|---|
| food | пости закладів і винних крамниць; ресторанні вечері — разові | Київ: sabotage.wine/events, lemon.kiev.ua/ua/calendar, badboy.ua/catalog/events (Київ і Львів, оферта п. 11.3 — спитати); cookeryschool.com.ua — умови забороняють парсинг, лише з дозволу. Одеса — лише Instagram |
| social | пости клубів, побачення — сайти-бізнеси | Київ: lukl.kyiv.ua (REST і iCal), tetatet.kyiv.ua, dates.ua; Львів: americahouselviv.org/events, lmb.lviv.ua/events |
| games | Instagram і Telegram клубів | Одеса: debude.in.ua (Event JSON-LD, /tags/kviz/); Львів: ttrpg.otawara.org (без імен гравців); Київ: fainoquiz.com/kyiv |
| tours | сайти бюро | Київ: interesniy.kiev.ua (Event JSON-LD), the-city.kiev.ua (без автобусних); Одеса: tudoy-sudoy.od.ua |
| outdoors, sport | Instagram, Telegram, Strava, Luma, PADO, «Активні парки» | нема: parkrun в Україні не працює, біг і падел без сайтів з датами |

Концертні каталоги клали ігри й побачення в чужі жанри (PubQuiz і «Швидкі побачення» Concert.ua — у music). З 20.12
їх виправляє `normalize.named_format`, але перш ніж шукати таку подію в Instagram, перевір prod за назвою.
