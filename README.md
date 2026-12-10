# Fourth & Forever

_Formerly Gridiron Dynasty: renamed because other football games already use that name._

A text-based pro football dynasty simulator for Android. No graphics — you run the front office, call your own plays if you want to, and the game reports back in drive summaries, box scores, and league news.

The design target is CPU-vs-CPU slow-sim play: the fun lives in roster construction, scheme fit, player development, and the draft.

---

## Status

**Version 1.0.** Everything on the v1.0 roadmap is built: seasons, the
offseason, free agency, the draft, trades, staffs you hire and fire, and
play-calling for your own games. It is headed for Google Play.

See [`docs/SPEC.md`](docs/SPEC.md) §14 for the full roadmap.

---

## Architecture

```
engine/       Pure Kotlin/JVM simulation. Zero Android dependencies.
engine-cli/   JVM entry point for batch sims and calibration reports.
data/         Save/load, serialization, schema migration, seed data.
app/          Android + Jetpack Compose UI.
```

Dependency direction: `app → data → engine`. Nothing depends on `app`.

**The engine must never import `android.*`.** CI enforces this.

---

## Building

```bash
./gradlew build              # everything
./gradlew :engine:test       # fast — the tests you run constantly
./gradlew :app:assembleDebug # APK
```

Calibration run (see [`docs/CALIBRATION.md`](docs/CALIBRATION.md)):

```bash
./gradlew :engine-cli:run --args="calibrate --seasons 1000"
```

---

## Documentation

| File | What it holds |
|---|---|
| [`docs/SPEC.md`](docs/SPEC.md) | The technical specification. Source of truth. |
| [`docs/DECISIONS.md`](docs/DECISIONS.md) | Architecture decision log — what was chosen and why. |
| [`docs/CALIBRATION.md`](docs/CALIBRATION.md) | Target statistical bands and the latest run's results. |
| [`AGENTS.md`](AGENTS.md) | House rules for AI coding assistants working in this repo. |

---

## Conventions

- Model classes are immutable `data class`es with `val` only.
- All randomness comes from the injected `Rng`. Never `Math.random()`, `java.util.Random`, `System.currentTimeMillis()`, or `UUID.randomUUID()`.
- All simulation coefficients live in `TuningTable`, never as literals inside functions.
- Every engine change gets a unit test.
- `docs/SPEC.md` is updated in the same commit as behavior it describes.

Commit prefixes: `feat:` `fix:` `test:` `docs:` `tune:` `refactor:` `chore:`

---

## License

Copyright © 2026 itstrue54. All rights reserved.

The source is public so it can be read. No license is granted to copy,
modify or distribute it, in whole or in part.

The bundled fonts, IBM Plex Sans and Big Shoulders Display, are under the
SIL Open Font License 1.1; their license texts ship with the app in
[`app/src/main/assets/licenses/`](app/src/main/assets/licenses/).

Fictional players and teams; no licensed pro football content.
