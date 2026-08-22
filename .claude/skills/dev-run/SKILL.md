---
name: dev-run
description: Build the Recruits mod and launch/stop a live Forge 1.20.1 dev client or dedicated server from the shell, headless or on screen, without an IDE. Use for "compile", "build", "run the mod", "launch the client/server", "does it still boot", or before/after any code change that should be verified in-game.
---

# Building and live-running Recruits

No IDE is installed on this machine and none is needed. Everything goes through
`scripts/dev.sh`, which wraps ForgeGradle and handles logs, readiness and shutdown.

```bash
scripts/dev.sh compile              # javac + mixin AP only — the fast loop (~40s warm)
scripts/dev.sh build                # full build → build/libs/recruits-1.20.1-<ver>.jar
scripts/dev.sh client --headless    # DEFAULT CHOICE: run on Xvfb :77, invisible
scripts/dev.sh client               # run on the real desktop (only if a human wants to watch)
scripts/dev.sh server               # dedicated dev server (writes run/eula.txt for you)
scripts/dev.sh smoke                # compile + headless boot + shutdown; exit 0 = still boots
scripts/dev.sh status               # what is running, and on which display
scripts/dev.sh logs client -f       # tail
scripts/dev.sh errors               # exceptions / crash reports pulled out of the logs
scripts/dev.sh stop all             # kill the client/server tree and the Xvfb display
```

**Prefer `--headless`.** It starts Xvfb on `:77` (1280x720), so the game never steals
the user's screen or keyboard, and `scripts/game.sh` picks that display up
automatically via `logs/display`. GL then runs on llvmpipe (software): fine for AI,
pathing, networking, world data and GUI work; slow for framerate-sensitive things.
Boot takes ~25s warm. Override with `RECRUITS_DISPLAY` / `RECRUITS_RES`.

Logs: `logs/client.log`, `logs/server.log`, `logs/xvfb.log` (all gitignored).
`client`/`server` return non-zero if the run dies or throws before coming up.

## Rules that matter

- **One Gradle task at a time.** ForgeGradle holds an exclusive project lock, so a
  second `gradlew` blocks forever instead of failing. `dev.sh` refuses to build while
  a run is active — including one started outside the script — so stop it first. This
  is the easiest way to hang a session.
- `dev.sh` writes `run/options.txt` on first launch, most importantly
  **`pauseOnLostFocus:false`** (without it the client freezes the instant focus moves
  and every injected keystroke is silently dropped), plus low render/simulation
  distance, no shadows/AO, narrator off — the settings that make a software-rendered
  client usable. Delete the file to get vanilla defaults back.
- `org.gradle.daemon=false` in `gradle.properties`: every task pays JVM startup.
- The client boots offline as user `talhanation`; no Minecraft account is involved.
- Toolchain: Java 17, Gradle 8.1.1 wrapper, Forge 47.3.0, official Mojang mappings.
- The optional CurseMaven mods (small ships, musket, epic knights, worldedit, corpse,
  architectury/cloth) load in the dev client — that is the intended test environment,
  so reproduce bugs with them present. Their mixin/registry noise in the log is not a
  Recruits bug.

## After changing code

`compile` proves it builds; it does not prove the mod works. For anything touching
entities, AI, networking, GUIs or world data, boot a headless client and exercise the
change — see `test-scenario` for ready-made setups and `game-control` for driving the
window.
