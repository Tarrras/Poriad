---
target: poriad.app/organizatoram (лендінг організаторам) після правок за Хормозі
total_score: 31
max_score: 40
na_heuristics: 
p0_count: 0
p1_count: 1
target_identity: "file:site/organizatoram.html"
target_fingerprint: "sha256:526a2415f58108e09243aa62cfceb98ef11e79e23e32551502e046578ac6a88f"
target_path: site/organizatoram.html
timestamp: 2026-12-11T14-52-00Z
slug: site-organizatoram-html
---
Method: manual, by Claude in a cloud session. The Impeccable CLI and skill were not available there, so this follows the format of earlier reports in .impeccable/ by hand. Live page and the branch preview were viewed at 1280 px and 500 px; contrast was computed from DESIGN.md tokens. Before the edits the same page would score about 28/40 (vague hero promise, no done-for-you path, no risk removal before the button).

## Design Health Score
| # | Heuristic | Score | Key issue |
|---|---|---|---|
| 1 | Visibility of system status | 3 | Static page; mock tickets show what a guest sees (now hidden from screen readers, hints carry the meaning) |
| 2 | Match system / real world | 4 | Organizer language: «+» у директі, біо, черга, перенос |
| 3 | User control and freedom | 3 | «Нічого не ламаєте» + FAQ «Що, як не підійде?» make the exit explicit; mailto has no in-page fallback form |
| 4 | Consistency and standards | 3 | Header CTA «Створити подію» vs page primary «Надіслати анонс» — two different first actions |
| 5 | Error prevention | 3 | Address shown in text under the mail button, so a missing mail client is not a dead end |
| 6 | Recognition over recall | 3 | Obstacle → solution pairs in the stub; features list is long but grouped |
| 7 | Flexibility and efficiency | 3 | Two paths: done-for-you and self-serve |
| 8 | Aesthetic and minimalist | 2 | 10 sections; series/queue repeated 4+ times; three secondary features (поріг, замовлення, сцени) sit before «Під ваш формат» |
| 9 | Error recovery | 3 | n/a for most of the page; scored by FAQ answers on cancelling |
| 10 | Help and documentation | 4 | FAQ now opens with the two main objections (audience size, what if it does not fit) |
| Total | | 31/40 | Good |

Taste: design 7.5 · usability 7.5 · creativity 7 · content 8 → 7.5.

## Detector
Brand false positives as before: zigzag clip-path, --spring easing, system font stack, genre colours, cream canvas. Real: em dashes in visible copy — three removed in this pass (поріг, сцени, «Мінімум людей»); the remaining ones are in HTML comments, the title separator and the footer brand line.

## Remaining priority issues
- [P1] Done-for-you button is a mailto. On phones it opens the Mail app, while organizers live in Instagram and Telegram. Decide the channel (Instagram DM link, Telegram, or a short form) and swap the href in three places.
- [P2] On mobile the risk block («Нічого не ламаєте») renders after the «Надіслати анонс» button in #how. Move the button below the slip on narrow screens.
- [P2] Page length: consider moving #gather, #orders, #scenes below #roles or folding them into one «Ще вміє» block. Not changed: these features are not confirmed on prod in marketing/outreach §3.
- [P2] og:image (img/og-org.png) still says «Ви робите подію. Решта на нас.» — regenerate with the new headline; alt text left matching the old image until then.
- [P3] Mock buttons («Йду», «Покликати друзів», «Залишити запит») look tappable but are spans; consider a muted style or a caption.
- [P3] Desktop hero: face stretches to stub height, leaving a gap between headline and lead at ~1280 px.

## Questions
- Which channel should the done-for-you button open: email, Instagram DM or Telegram?
- Is it fine for the header button to stay «Створити подію» site-wide while this page leads with «Надіслати анонс»?
