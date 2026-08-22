---
name: game-control
description: Drive the running Minecraft dev client from the shell — focus the window, press keys, run chat commands, click menus, and screenshot what happened. Use to reproduce a bug in-game, verify a fix visually, or navigate menus. Requires a client started with scripts/dev.sh client [--headless].
---

# Controlling the live client

The dev client is an ordinary X11 window, so it can be driven like a user would:
`scripts/game.sh` injects real keyboard/mouse events (XTEST via python-xlib,
bootstrapped into `.dev/venv` on first use) and screenshots with `maim`. It follows
the client onto the headless display automatically by reading `logs/display`.

```bash
scripts/game.sh window                     # id + geometry; fails if no client is running
scripts/game.sh cmd "/summon recruits:recruit ~ ~ ~4"
scripts/game.sh key w --hold 2             # hold a key (walk forward 2s)
scripts/game.sh key escape e f2            # tap keys in order
scripts/game.sh type "some text"
scripts/game.sh click 0.5 0.49             # MENUS ONLY — fraction of the window (0..1)
scripts/game.sh shot logs/shots/after.png
scripts/game.sh reset                      # back to plain in-game state, whatever is up
scripts/game.sh focus --size 1280x720      # only meaningful on the real desktop (i3)
```

Always `Read` the screenshot back — it is the only way to know which screen the game
is really on.

## The two rules that will otherwise cost you an hour

1. **Never click to "focus" the game while in-game.** Minecraft acts on whatever the
   *crosshair* is aimed at, not on the cursor position, so any click can break a
   block, hit a recruit, or open its GUI. `cmd` obtains focus by setting X input
   focus and verifying it — no clicking. Clicks are for menu screens only.
2. **`cmd` verifies itself.** It opens chat with `t`, types, presses Enter, then
   watches `logs/client.log` for a new `[CHAT]` line. If nothing answers it calls
   `unstick` (Escape — and a second Escape if the log shows `Saving and pausing
   game...`, meaning it just opened the pause menu) and retries once, then exits 1.
   So a failing `cmd` is a real failure, not a lost keystroke.

Command *output* scrolls away on screen; read it from the log instead:
`grep '\[CHAT\]' logs/client.log | tail`.

## Entity ids (from init/ModEntityTypes.java)

`recruit`, `recruit_shieldman`, `bowman`, `crossbowman`, `nomad`, `horseman`,
`messenger`, `scout`, `patrol_leader`, `captain`, `villager_noble`, `rocketeer`,
`mortarman`, `saboteur`. Projectiles: `thrown_rock`, `rocket_projectile`,
`mortar_projectile`, `backtab_projectile`. There is **no** `recruits:commander` —
the patrol leader is `patrol_leader`. `assassin`/`assassin_leader` are registered
but commented out of active use.

Mod commands (op level 2, all working in the dev world):

```
/recruits admin unitsManager   setUnitsCount <player> <n> | getUnitsCount <player>
/recruits admin factionManager setNPCCount|getNPCCount|getLeader|setLeader|delete <faction> …
/recruits admin diplomacyManager getRelations <faction> …
/recruits spawn recruitPatrol|pillagerPatrol tiny|small|medium|large
```

Faction creation itself is GUI-driven (right-click a villager noble → Create
Faction), so scripted faction scenarios need menu clicks, not commands.

## Menu navigation

Fractions that work at any window size, verified on the current build:

| Screen | Element | Click |
|---|---|---|
| Title | Singleplayer | `0.5 0.49` |
| World list | first world | `0.5 0.28` |
| World list | Play Selected World | `0.31 0.82` |
| World list | Create New World | `0.68 0.82` |
| Create world | World Name field | `0.5 0.218` |
| Create world | Game Mode (cycles) | `0.5 0.299` |
| Create world | World/Game/More tabs | `0.5 0.037` (World is centre) |
| Create world | World Type (cycles) | `0.373 0.179` |
| Create world | Create New World | `0.373 0.943` |

Screenshot after each click — layouts differ between screens and mod GUIs.

## Reproducing a bug

1. `scripts/dev.sh client --headless`, then `scripts/scenario.sh load` (see
   `test-scenario`).
2. Build the situation with `cmd` summons; screenshot each step into `logs/shots/`.
3. Trigger the behaviour, then `scripts/dev.sh errors client`.
4. Record the exact command sequence in your report so the repro replays verbatim.
