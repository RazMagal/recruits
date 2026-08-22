---
name: test-scenario
description: Set up a reproducible in-game situation for testing Recruits — load the dev world, spawn squads, patrols or the ranged units, and clear it again. Use before debugging or verifying any gameplay behaviour so runs are comparable.
---

# Reproducible test scenarios

`scripts/scenario.sh` builds known in-game situations on top of a running client
(`scripts/dev.sh client --headless`). Each scenario loads the world if needed,
quiets the environment, then spawns its cast.

```bash
scripts/scenario.sh load          # title screen → the recruits-dev world
scripts/scenario.sh basic         # one of each unit type in front of the player
scripts/scenario.sh patrol        # a recruit patrol vs a pillager patrol
scripts/scenario.sh ranged        # rocketeer + mortarman + saboteur, zombie 25 blocks out
scripts/scenario.sh clear         # kill every non-player entity within 200 blocks
scripts/scenario.sh shot NAME     # screenshot → logs/shots/NAME.png
```

## The world

`run/saves/recruits-dev` — Creative, cheats on, **Superflat**. Flat ground keeps
software rendering fast and makes pathing, formations and projectile arcs readable.
It is gitignored; if it is missing, recreate it from the title screen using the menu
table in `game-control` (Singleplayer → Create New World → name `recruits-dev`,
Game Mode: Creative, World tab → World Type: Superflat). `load` expects it to be the
first entry in the world list.

Every scenario first runs `doMobSpawning false`, `doDaylightCycle false`,
`/time set day`, `/weather clear`, kills loose slimes, and raises the player's unit
cap to 200 (`/recruits admin unitsManager setUnitsCount talhanation 200`) so summons
are not rejected.

## The showcase save (for a human to look at)

`run/saves/recruits-dev` is parked at a **fix showcase**: loading the world drops
the player (0/-59/44, facing north) at a red-carpet parade of the specialist units
(rocketeer/mortarman/saboteur/bowman/recruit, each holding its real weapon, each
labelled), an info board, a chest of rocks to throw, and the NPC-built town rising
behind. It is rebuilt by a datapack function committed with the world:
`datapacks/showcase/data/showcase/functions/build.mcfunction` — run `/reload` then
`/function showcase:build` to regenerate it (it clears the area and re-places
everything, then sets spawn). Edit that file for NBT-heavy scenes rather than typing
long commands through `game.sh` (simulated keystrokes drop characters).

## Conventions

- Spawn relative to the player (`~ ~ ~4`) so a scenario works wherever you stand.
- Screenshot into `logs/shots/<scenario>-<step>.png` and read it back; a scenario
  that "ran" without a screenshot proves nothing.
- Between attempts run `clear` rather than reloading the world — faster, and it keeps
  the same chunk/claim state.
- Add a new `case` branch when a bug needs its own setup, so the next agent replays
  it instead of rebuilding it by hand.
- Faction/claim/siege scenarios need GUI clicks (factions are created by right-
  clicking a villager noble), not commands — script them with `game-control` and add
  the click fractions to that skill's table once verified.
