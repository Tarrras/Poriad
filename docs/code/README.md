# Code documentation

English notes on how the code is put together. They replace the long explanatory comments that used
to live in the sources: code keeps only the comments whose removal could lead someone to break it
(ordering and concurrency invariants, platform workarounds, privacy rules, `ponytail:` markers).
Product docs, specs and audits stay in [`docs/`](../) (mostly Ukrainian).
Weekend trips («Куди завгодно») have one Ukrainian page for rules, data and rollout: [trips.md](../trips.md).

| Doc | Covers |
| --- | --- |
| [how-it-works.md](how-it-works.md) | The whole system: import, Supabase, the shared store, both apps, worker and site; start here |
| [domain.md](domain.md) | `core/domain`: models, product rules, repository interfaces, logging |
| [data.md](data.md) | `core/data`: Supabase API client, auth and sessions, cache, local stores |
| [shared.md](shared.md) | `shared`, `feature/*`: the app store both platforms observe, use cases, presenters |
| [android-core.md](android-core.md) | `androidApp` outside `feature/`: startup, DI, MVI base, navigation, design system, map, platform services |
| [android-features.md](android-features.md) | `androidApp/.../feature/`: the screens |
| [ios.md](ios.md) | `iosApp`: SwiftUI app, store bridging, design system, platform services |

When you change behaviour that one of these docs describes, update the doc in the same commit.
