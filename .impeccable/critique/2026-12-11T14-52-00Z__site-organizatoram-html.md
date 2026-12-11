---
target: poriad.app/organizatoram (лендінг організаторам) після правок за Хормозі
total_score: 32
max_score: 40
na_heuristics: 
p0_count: 0
p1_count: 0
target_identity: "file:site/organizatoram.html"
target_fingerprint: "sha256:1e34767899469cdd12252e47e6f7aa40477b3718fc484edd9cdb0b9c20efed7a"
target_path: site/organizatoram.html
timestamp: 2026-12-11T14-52-00Z
slug: site-organizatoram-html
---
Method: manual, by Claude in a cloud session. The Impeccable CLI and skill were not available there, so this follows the format of earlier reports in .impeccable/ by hand. Live page and the branch preview were viewed at 1280 px and 500 px; contrast was computed from DESIGN.md tokens. Before the edits the same page would score about 28/40 (vague hero promise, no risk removal before the button). Owner decision 11.12: no done-for-you offer on the landing page, since anyone could ask for it; it stays in hand-picked outreach letters only.

## Design Health Score
| # | Heuristic | Score | Key issue |
|---|---|---|---|
| 1 | Visibility of system status | 3 | Static page; mock tickets show what a guest sees (now hidden from screen readers, hints carry the meaning) |
| 2 | Match system / real world | 4 | Organizer language: «+» у директі, біо, черга, перенос |
| 3 | User control and freedom | 3 | «Нічого не ламаєте» + FAQ «Що, як не підійде?» make the exit explicit |
| 4 | Consistency and standards | 4 | One first action everywhere: «Створити подію» in header, hero, #how and final |
| 5 | Error prevention | 3 | Sign-in only at «Опублікувати», so a visitor can fill and preview first |
| 6 | Recognition over recall | 3 | Obstacle → solution pairs in the stub; features list is long but grouped |
| 7 | Flexibility and efficiency | 3 | Self-serve only; paste-announcement autofill shortens the first event |
| 8 | Aesthetic and minimalist | 2 | 10 sections; series/queue repeated 4+ times; three secondary features (поріг, замовлення, сцени) sit before «Під ваш формат» |
| 9 | Error recovery | 3 | n/a for most of the page; scored by FAQ answers on cancelling |
| 10 | Help and documentation | 4 | FAQ now opens with the two main objections (audience size, what if it does not fit) |
| Total | | 32/40 | Good |

Taste: design 7.5 · usability 7.5 · creativity 7 · content 8 → 7.5.

## Detector
Brand false positives as before: zigzag clip-path, --spring easing, system font stack, genre colours, cream canvas. Real: em dashes in visible copy — three removed in this pass (поріг, сцени, «Мінімум людей»); the remaining ones are in HTML comments, the title separator and the footer brand line.

## Remaining priority issues
- [P2] On mobile the risk block («Нічого не ламаєте») renders after the «Створити подію» button in #how. Move the button below the slip on narrow screens.
- [P2] Page length: consider moving #gather, #orders, #scenes below #roles or folding them into one «Ще вміє» block. Not changed: these features are not confirmed on prod in marketing/outreach §3.
- [P2] og:image: generator text and alt now carry «Менше переписок. Більше подій.», but img/og-org.png itself must be re-rendered on a Mac (`node tools/store_creative.mjs og-org`, needs Chrome).
- [P3] Mock buttons («Йду», «Покликати друзів», «Залишити запит») look tappable but are spans; consider a muted style or a caption.
- [P3] Desktop hero: face stretches to stub height, leaving a gap between headline and lead at ~1280 px.

## Questions
- Move #gather, #orders and #scenes below #roles once they are confirmed on prod?
