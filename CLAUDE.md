# CLAUDE.md

«Поряд» (Poriad): a city events map for Ukraine with native Android and iOS apps, a Supabase backend, a daily
listings import, a site and a link worker. Public name: «Поряд» / Poriad (`app.poriad.*`, `poriad.app`). Code name:
Poruch (Kotlin packages `app.poruch.*`, `iosApp/Poruch`). Do not rename the code name.

How the whole thing fits together: [docs/code/how-it-works.md](docs/code/how-it-works.md). Per-module notes:
[docs/code/](docs/code/README.md). Product: [PRODUCT.md](PRODUCT.md). Visual system: [DESIGN.md](DESIGN.md).
Environments and setup: [docs/development.md](docs/development.md).

## Language

- Talk to the owner in Ukrainian.
- The app has only one language. UI copy is Ukrainian and lives in `androidApp/src/main/res/values/strings.xml`.
  iOS reads the same keys from the generated `Copy.swift`.
- Code comments are Ukrainian and rare: keep only the ones whose removal could make someone break the code
  (ordering, concurrency, platform workarounds, privacy). Put explanations in English in `docs/code/*.md`.
- Commit messages: `type(scope): summary` in Ukrainian, for example `fix(сайт): …`, `feat(застосунки): …`,
  `docs(реліз 1.5): …`.

## Layout

| Path | What |
| --- | --- |
| `core/domain` | Models, product rules (`Rules.kt`, `*Rules`), repository interfaces, `AppError`, `PoruchLog`, `PoruchAnalytics` |
| `core/data` | Supabase client (PostgREST, GoTrue, Storage, Edge Functions), Photon geocoder, SQLDelight cache |
| `feature/events`, `feature/account` | Validation that runs before the network |
| `shared` | `AppGraph` → `PoruchApp`: the one app store both platforms observe, plus per-screen presenters |
| `androidApp` | Compose, Navigation 3, MVI, Koin (Android only), MapLibre |
| `iosApp` | SwiftUI, consumes the `Shared` framework |
| `supabase` | Migrations, RLS, RPCs, edge functions (`push`, `delete-account`, `offer-check`, `parse-announcement`), SQL tests |
| `tools/ingest` | Daily listings import (Python) |
| `worker` | Cloudflare Worker in front of `poriad.app/*` |
| `site` | Static site on GitHub Pages: landing, web listings, organizer cabinet |
| `tools` | Generators and scripts (below) |
| `store`, `marketing`, `docs` | Store copy and assets, ad videos, specs and audits (mostly Ukrainian) |

## Commands

```sh
./gradlew :core:domain:jvmTest :core:data:jvmTest :feature:account:jvmTest :shared:jvmTest   # CI: ./gradlew jvmTest
./gradlew :androidApp:compileDevDebugKotlin        # quick Android check
./gradlew :androidApp:installDevDebug              # run on a device/emulator (dev backend)
xcodebuild -project iosApp/Poruch.xcodeproj -scheme Poruch-Dev \
  -destination 'generic/platform=iOS Simulator' -derivedDataPath iosApp/.build/DerivedData \
  CODE_SIGNING_ALLOWED=NO build                    # a build phase builds the Shared framework through Gradle
python3 -m unittest discover -s tools/ingest -p 'test_*.py' -t .
node --test worker/*.test.mjs tools/*_test.mjs
```

Run the tests for the modules you touched. If you changed shared Kotlin, also compile both apps: Swift sees the
public Kotlin API, so a rename can break iOS while Gradle stays green.

## Generated files: edit the source, not the output

- `iosApp/Poruch/App/Copy.swift` comes from `strings.xml` through `python3 tools/generate_copy.py`.
- `PoruchIcons.kt` / `PoruchIcons.swift` come from `python3 tools/generate_icons.py`.
- After you add or remove Swift files, run `python3 tools/sync_xcode_sources.py` to update the Xcode target.
- `supabase/schema/current.sql` is a read-only snapshot. The migrations are the source of truth.

## Code rules

- Business logic lives in `core` and `shared`. The apps only render state and send intents to `PoruchApp`. Do not
  write the same rule twice in Kotlin and Swift.
- Errors are typed: `AppError` is thrown as `AppFailure`. `AppNotice` / `AppMessage` are names, never text. Each app
  turns them into text itself (`ui/Wording.kt`, `App/Wording.swift`).
- Never swallow `CancellationException`. Rethrow it before `catch (e: Exception)`, and do not use `runCatching`
  around suspend calls.
- Android screens are `feature/<screen>/{…Contract,…ViewModel,…Screen}.kt`. Composables do not know about the store
  or navigation; `feature/Routes.kt` connects them. Collect state and effects with the lifecycle in mind.
  Colors, sizes and spacing come only from the design tokens.
- iOS: presenter `observe(...)` returns a `Subscription`, and you must `close()` it. The minimum is iOS 17, so put
  newer APIs behind `#available`. Android's minimum is API 26.
- The database is the authority. Permissions are RLS, and clients write only through RPCs. Never put the
  service-role key in clients.
- Logs go through `PoruchLog` and must never contain passwords, tokens, emails or request bodies. Shorten ids to
  8 characters.
- When behaviour that a `docs/code/*.md` page describes changes, update that page in the same change.

## Environments and safety

- **dev** is Supabase `ojadoyxeahepycpmjuvf`, Android flavor `dev`, iOS scheme `Poruch-Dev`, MCP `supabase-dev`.
  **prod** is `tzdogzdvctlumsqlqskr`, flavor `prod`, scheme `Poruch-Prod`, MCP `supabase`.
- A schema change is a new file in `supabase/migrations`. Apply it to dev first (`python3 tools/apply_sql.py
  migrations --env dev --apply`), check it, and only then apply it to prod.
- Ask the owner before anything that touches prod: migrations, edge function deploys, `wrangler deploy`, data fixes.
- Test data on dev can stay. Clean up anything you create on prod.
- Do not commit or push unless asked. Never run `iosApp/release.sh` or `androidApp/release.sh`: they bump
  irreversible build numbers and upload to the stores. The owner runs them.

## Videos (TikTok, Reels, ads)

Make them with the `video-content-maker` skill. In this repo its defaults give way to the project playbook:
[marketing/scripts/README.md](marketing/scripts/README.md) (how we make videos, the seven questions, the brand bible:
name, voice, motion, sound, end card, safe zones x 60–920 / y 250–1450, deliverables) and
[marketing/hyperframes/README.md](marketing/hyperframes/README.md) (process, traps).

- The script `marketing/scripts/<series>.md` is the skill's `PRODUCTION.md`; projects live in
  `marketing/hyperframes/<id>/`.
- Facts and numbers only from prod (Supabase MCP `supabase`, read-only queries). UI only from real prod screenshots.
- Sound: one new licensed track per video from `_material/library/music` (see its `CREDITS.md`), SFX from
  `_material/library/sfx` and `_material/korinets/sfx` (real-sfx libraries `poriad_sfx`, `poriad_korinets`). No
  code-made sound bank. earshot only measures and critiques.
- Render with `_material/finish.sh` (master -14 LUFS + `-silent`). The owner publishes: never post, DM or spend
  ad budget.
