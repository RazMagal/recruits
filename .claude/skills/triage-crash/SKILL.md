---
name: triage-crash
description: Turn a Forge dev-client/server log or crash report into the actual failing Recruits code. Use when the game crashes, a stack trace appears, the client fails to boot, or something silently misbehaves in-game.
---

# Reading what the dev run tells you

`logs/client.log` / `logs/server.log` (and `run/crash-reports/*.txt` for hard
crashes) are written by `scripts/dev.sh`. Start with:

```bash
scripts/dev.sh errors client
grep -nE "Caused by:|at com\.talhanation" logs/client.log | head -40
ls -t run/crash-reports/ 2>/dev/null | head -3
```

## Triage order

1. **Find the real frame.** Ignore the vanilla/Forge frames at the top; the first
   `com.talhanation.recruits.*` frame is the one to open. Class names map 1:1 to
   `src/main/java/com/talhanation/recruits/…`.
2. **Note the thread.** `[Server thread]` = logic/AI/world data. `[Render thread]`
   = client GUI/renderer. Crashes on the render thread from entity state usually
   mean data that was never synced to the client.
3. **`forge.logging.console.level=debug` is on** (set in `build.gradle`), so the log
   is enormous and full of harmless mixin/registry chatter from the CurseMaven mods.
   Filter before reading; do not skim it linearly.

## Signatures that recur in this mod

- `Unknown custom packet identifier: recruits:default` — a network message that was
  registered through corelib instead of `Main.registerMessage`. See the
  `recruits-networking` skill; the handler still runs, so this is log spam, not a
  functional break.
- `NullPointerException` inside an AI goal (`entities/ai/…Goal`) — a goal ran against
  an owner/target/mount that despawned or was never resolved. Goals must re-check
  `getOwner()`, `getTarget()` and mount ids every tick; ids are synced entity data
  and can point at nothing.
- Pathfinding stalls or `AsyncManager` exceptions — the mod pathfinds off-thread
  (`pathfinding/`, `AsyncPathfinderMob`). Never touch world/entity state from those
  callbacks; queue it back onto the server thread.
- Missing/blank GUI or desync after an action — client and server disagree because
  a `Message*` was sent one way only. Check both the sender and the handler.
- Mixin apply failures (`mixins.recruits.json`) after a Minecraft/Forge bump — the
  injection point moved; the log names the target method.

## Rules

- Fix the cause in Recruits code, not by defensive `if (x == null) return;` at the
  crash site, unless the null is genuinely legitimate state.
- Reproduce first (see `game-control`), then fix, then re-run the same repro and
  attach the screenshot/log lines that show it gone.
- `scripts/dev.sh smoke` after any fix: it proves the mod still registers and boots.
