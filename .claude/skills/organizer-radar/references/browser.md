# Браузер для радара

Claude in Chrome, де Тарас увійшов в Instagram і Threads. Завантаж інструменти одним викликом ToolSearch:
`select:mcp__claude-in-chrome__tabs_context_mcp,mcp__claude-in-chrome__navigate,mcp__claude-in-chrome__browser_batch,mcp__claude-in-chrome__javascript_tool,mcp__claude-in-chrome__get_page_text,mcp__claude-in-chrome__find,mcp__claude-in-chrome__computer,mcp__claude-in-chrome__tabs_close_mcp`,
потім `tabs_context_mcp` з `createIfEmpty: true`. Якщо Chrome недоступний або просить увійти — нічого не міняй у
файлах, напиши «Chrome недоступний, радар не запускався» і заверши. Наприкінці закрий свою вкладку.

Збирай кілька кроків в одному `browser_batch`: navigate → wait 3 с → javascript_tool. Прямий вивід `javascript_tool`
обрізається приблизно на 1000 символах. Довгий результат пиши в сторінку й читай `get_page_text`:

```js
document.body.innerHTML='<main><pre id=x></pre></main>'; document.getElementById('x').textContent=out.join('\n'); 'done'
```

## Instagram

**Профіль** (`https://www.instagram.com/<нік>/`): біо, підписники й дати шести перших постів (закріплені — першими,
у рілсах «?»).

```js
const h=(document.querySelector('header')?.innerText||'NONE').replace(/\n+/g,' | ').replace(/ \| Follow.*$/,'').replace(/\S+\.\S+\/\S*/g,'').replace(/\S*[?=&]\S*/g,'').replace(/[\d,.K]+ following \| /,'').slice(0,230);const d=[...document.querySelectorAll('a[href*="/p/"],a[href*="/reel/"]')].slice(0,6).map(a=>{const m=(a.querySelector('img')?.alt||'').match(/on (\w{3})\w* (\d+)(, \d{4})?/);return m?m[1]+m[2]+(m[3]?m[3].slice(-2):''):'?'}).join(',');h+' || '+d
```
Якщо `header` порожній — сторінки нема або акаунт закритий. Посилання в біо вирізано навмисно: рядки з `?`/`=`
блокує фільтр виводу.

**Пости в сітці** — ідентифікатори дев'яти перших:
```js
[...document.querySelectorAll('a[href*="/p/"],a[href*="/reel/"]')].slice(0,9).map(a=>a.getAttribute('href').split('/').slice(-2,-1)[0]).join(' ')
```

**Підпис поста** (`https://www.instagram.com/p/<id>/`): `get_page_text`. Для доказу бери саме його: дата, час,
формат події. @згадки з підпису:
```js
const c=(document.querySelector('main')?.innerText||'').split('More posts from')[0];[...new Set([...c.matchAll(/@([a-z0-9._]{3,30})/gi)].map(x=>x[1].replace(/\.+$/,'').toLowerCase()))].join(' ')
```

**Пошук акаунта за назвою:** відкрий `https://www.instagram.com/explore/`, знайди поле Search (`find`), клікни, введи
назву латиницею з `odesa` (кирилиця з «одеса» майже нічого не дає), `get_page_text`. Наступний запит: потрійний клік у
поле й новий текст. Беремо лише однозначний збіг з містом у підписі акаунта.

## Google

Відкривай `https://www.google.com/search?q=site%3Ainstagram.com+<запит, закодований для URL>&num=30` у тій самій
вкладці Chrome. Для добірки медіа: `https://www.google.com/search?q=site%3Asuspilne.media%2Fodesa+%D0%BA%D1%83%D0%B4%D0%B8+%D0%BF%D1%96%D1%82%D0%B8&tbs=qdr:w`
(останній тиждень). Результати з автором кожного поста (пише в сторінку, далі `get_page_text`):

```js
const out=[...document.querySelectorAll('h3')].map(h=>{const a=h.closest('a');let box=h;for(let i=0;i<6&&box.parentElement;i++){box=box.parentElement;if(box.innerText.length>200)break;}const who=(box.innerText.match(/Instagram\s*·\s*([a-z0-9._]+)/i)||[])[1]||'';return (a?a.href.replace(/^https?:\/\/(www\.)?instagram\.com\//,'').split('?')[0]:'')+' @'+who+' :: '+h.innerText.slice(0,70)}).filter(s=>!s.startsWith(' '));document.body.innerHTML='<main><pre id=x></pre></main>';document.getElementById('x').textContent=out.join('\n');'done'
```
Рядок має вигляд `p/<id>/ @<автор> :: <початок підпису>` або `<нік>/ @<нік> :: <назва профілю>`. Автор поста — кандидат;
підпис — перша підказка, що це за подія. Сам пост відкривай лише при перевірці черги, щоб узяти доказ.

Якщо замість результатів сторінка «unusual traffic» чи капча — не розв'язуй її, кинь крок Google на цей прогін.

## Threads

**Пошук:** `https://www.threads.com/search?q=<запит>&serp_type=default` (вкладка Top), для свіжих анонсів додай
`&filter=recent`. Recent шукає широко, тому фільтруй за містом у JS:

```js
await new Promise(r=>setTimeout(r,3000)); window.scrollTo(0,6000); await new Promise(r=>setTimeout(r,1500));
const out=[],seen=new Set();document.querySelectorAll('div[data-pressable-container]').forEach(c=>{const a=c.querySelector('a[href*="/post/"]');if(!a)return;const u=a.href.split('?')[0].replace('https://www.threads.com/','');if(seen.has(u))return;seen.add(u);let L=c.innerText.split('\n').map(s=>s.trim()).filter(Boolean);const i=L.indexOf('/');if(i>0)L.splice(i-1,3);const t=L.join(' ');if(!/одес|odes/i.test(t))return;const nums=L.filter(s=>/^[\d.,]+K?$/.test(s)).map(s=>s.endsWith('K')?parseFloat(s)*1000:parseFloat(s.replace(',','')));out.push(u+' | ♥'+(nums[0]||0)+' 💬'+(nums[1]||0)+' | '+L.filter(s=>s!=='Translate').join(' ').slice(0,140));});document.body.innerHTML='<main><pre id=x></pre></main>';document.getElementById('x').textContent=out.join('\n')||'-';'done'
```
Для іншого міста заміни `/одес|odes/i` на `threads_match` з файлу стану.

Запити, що працювали для Одеси: «Одеса порадьте», «Одеса куди піти», «Одеса клуби по інтересах», «Одеса ком'юніті»,
«Одеса знайомства зустріч»; з `&filter=recent`: «Одеса залишилось місць», «Одеса шукаємо гравців», «Одеса запрошуємо
на».

**Гілка:** відкрий пост, натисни End двічі з паузою 2 с, `get_page_text`. Видно 10–15 перших відповідей, решта
ховається — це нормально.

Нікнейм у Threads зазвичай той самий, що в Instagram. Перевіряй Instagram-профіль; якщо його нема — профіль
`https://www.threads.com/@<нік>` і `net: "threads"`.

## Уроки Львова (29.11)

**Дата поста — з коду, без відкриття.** Перші 11 символів коду (`/p/<код>/`, `/reel/<код>/`) — число в base64
(`A–Z a–z 0–9 - _`); зсув на 23 біти дає мілісекунди від епохи Instagram. Звірено з датами постів Одеси й Львова
(11 з 11). Так видно `last_post` у рілсах і постерах без дати в alt; радар Львова заощадив ~15 сторінок.

```js
const A='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';const day=c=>{let n=0n;for(const ch of c.slice(0,11))n=n*64n+BigInt(A.indexOf(ch));return new Date(Number(n>>23n)+1314220021721).toISOString().slice(0,10)};
[...document.querySelectorAll('a[href*="/p/"],a[href*="/reel/"]')].slice(0,9).map(a=>{const c=a.getAttribute('href').split('/').slice(-2,-1)[0];return day(c)+' '+(a.querySelector('img')?.alt||'').slice(0,90)}).join('\n')
```
Закріплені пости теж ідуть першими, тож найновіший — найбільша дата, а не перший рядок.

- **Alt у сітці часто містить увесь підпис** (рілси, колаби): вище виведено 90 символів alt — часто цього досить, щоб
  не відкривати пост. Автоопис («Photo by…», «May be an image…») — не підпис.
- **Короткий вивід (до ~950 символів) `javascript_tool` повертає напряму** — писати в сторінку й читати
  `get_page_text` треба лише для довгого (`c.slice(0,950)` для підпису).
- **Google ігнорує `num=30`** і дає 10 результатів на сторінку.
- **Threads у Львові:** `&filter=recent` майже порожній (1–2 пости на «залишилось місць», «шукаємо гравців»,
  «запрошуємо на»). Працює вкладка Top: «Львів ком'юніті», «Львів порадьте клуби» — гілки з 30–80 відповідями.

## Уроки Києва (29.11)

- **Карусель-розклад читай з однієї сторінки.** Розклад сезону («Розклад подій зима» @book_gossips, «Дайджест НРІ»
  @geekach_center) — це карусель картинок без тексту в підписі. Відкрий пост, `computer` zoom на область картинки
  (на екрані 1413×840 це приблизно `[363, 33, 767, 538]`), потім клік по стрілці «далі» біля правого краю картинки
  (~`[747, 285]`) і знову zoom. Одна сторінка дала 6–9 подій з датами; кліки по стрілці — не нові сторінки.
- **Скріншот у масштабі 0.5–0.6** досить, щоб прочитати постер, і вдвічі дешевший. На сторінці поста внизу «More
  posts from» — сусідні пости; JS зі списком `a[href*="/p/"]` на цій самій сторінці зіставляє мініатюру з кодом
  поста без відкриття.
- **Автоопис у alt можна вирізати**, щоб вмістити більше рядків у ~950 символів прямого виводу:
  `.replace(/Photo by .*? on \w+ \d+, \d+\.? ?/,'')`.
- **Добірка медіа без `site:`:** suspilne.media/kyiv за тиждень порожній; `"куди піти" Київ вихідні квіз OR вечірка
  OR майстер-клас&tbs=qdr:w` дає nashkiev.ua «Культурний Київ» (виставки й театри — вони вже з афіш) і випадкові
  гілки Threads. Для радара користі мало, тому `media_query` не міняли.
- **Threads у Києві:** «Київ шукаємо гравців» — вакансії, «Київ ком'юніті» — дівчата шукають подруг. Організатори
  приходять у відповіді на гілки на кшталт «Київ, де ви берете нових друзів?» (59 відповідей, @alvastar.music кличе
  на настолки) — шукай саме такі запитання.

## Уроки Львова, другий прогін (30.11)
- **Instagram змінив розмітку профілю:** у `header` лишився сам нік, а підписники й біо стоять у перших рядках `main`
  до «Follow». JS профілю вище повертає тільки нік — бери текст з `main` (`get_page_text` теж працює).
- **Підписи й біо обрізано на «more»:** перед читанням клікни через JS усі `main span` з текстом «more».
- **Скріншоти й zoom не працюють, поки вікно Chrome у фоні** (тайм-аут, вікно 0x0): постер не прочитаєш. Лишаються
  підпис і alt, або попроси Тараса тримати вікно Chrome видимим.
- **Черга без відкриття постів:** профіль + alt дев'яти постів (по 170 символів) + `get_page_text` дають доказ для
  більшості акаунтів — 51 нік черги розібрано за 57 сторінок.
- **Колаб-пост стоїть у сітці обох акаунтів** (пост lviv.travel у сітці lviv.city.guide): справжній автор — той, що в
  шапці самого поста.
