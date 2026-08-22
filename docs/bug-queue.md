# Bug queue

The open items on this fork, taken from the commit history and confirmed by raz.
Each entry says how to reproduce it with the dev harness (`scripts/dev.sh`,
`scripts/scenario.sh`, `scripts/game.sh` — see the `dev-run`, `test-scenario` and
`game-control` skills). Update the status line when you touch one.

---

## 1. Rocks: throwing and damage
**Status:** partly fixed (`e7cc48bb` "Fixed rocks, not sure about damage",
`19906b8d` "Rock not throwable"). Needs verification.

Rocks replaced snowballs (`27c1b7e6`, `b53193d6`). Open questions: does a player /
recruit actually throw one, and does `ThrownRockEntity` deal sensible damage?

Repro: `scripts/scenario.sh ranged` gives you 64 `recruits:rock`; right-click to
throw at the zombie 25 blocks out. Code: `items/RockItem.java`,
`entities/ThrownRockEntity.java`, `entities/ai/villager/VillagerKidSnowballGoal.java`
(still snowball-named), `init/ModItems.java`.

## 2. Rocketeer / mortarman / saboteur hold a sword
**Status:** open (`e7cc48bb`: "I want to add textures of weapons to their hands
instead of a sword").

The three new units render a generic sword in hand instead of their own weapon.
Item textures exist (`d99cd670` "gave images for mortar and rocket, bigger when
handheld by NPCs"), so this is the entity's held-item / render layer, not the item.

Repro: `scripts/scenario.sh ranged`, then screenshot the trio.
Code: `client/render/` + `client/render/layer/`, the entities under `entities/`,
`items/RocketItem.java`, `items/MortarRoundItem.java`.

## 3. Settlement walls built in random places
**Status:** FIXED (2026-08-21). Walls now follow the claim outline consecutively.

`world/settlement/WallPlanner.java` derives the claim's boundary edges, walks them
into an ordered ring, and the builder lays each segment adjacent to the last so the
wall grows as a continuous curtain. Gates are sited where roads leave town, corner
towers at the convex corners. Segment base height is taken from the open ground only,
so a boundary building no longer levers a segment up onto its roof. Verified: a
full ring of `WALL_SEGMENT`/`GATE`/`CORNER_TOWER` all at y=-60, see
`logs/shots/final-overhead.png`. Reproduce with `scripts/scenario.sh npcfaction`.

## 4. Structure creation is thin and gets stuck at tier 2
**Status:** FIXED (2026-08-21). Procedural buildings, biome palettes, tier 3.

Replaced the cobblestone-box placeholder with real procedural blueprints in
`world/settlement/SettlementGenerators.java` drawn through a rotation-aware
`StructureCanvas`: town hall, houses (gabled roofs, beds, chests, windows), farms
(crops + irrigation), well, barracks (bunks + training yard), market (awning stalls),
forge, stables, watch/corner towers (battlements, arrow slits, ladders) and a tier-3
keep. `SettlementPalette` picks oak/spruce/acacia/sandstone/jungle/dark-oak/snowy from
the biome so a village matches its surroundings. `SettlementData.getTier()` now runs
0→3 with a real build queue that skips a type with no valid site instead of stalling.
Buildings site on flat, natural, unbuilt ground, face the town hall, and get a dirt
road to it. An NBT template under `structures/settlement/<type>` still overrides the
generator if a pack ships one. Verified tier 3 (32 buildings + walls + keep), see
`logs/shots/final-overhead.png`. Reproduce with `scripts/scenario.sh npcfaction`.

Known rough edges (follow-ups, not blockers): building-to-building spacing can leave
gaps; roads are simple L-paths; the vanilla-village bootstrap places approximate
footprints from bell/bed/composter scans.

## 5. Rocketeer explosion / interaction
**Status:** claimed fixed in `2bd49ed5` ("fixed interaction bug and rocketeer
explosion bug") — re-verify before closing.

Repro: `scripts/scenario.sh ranged`, let the rocketeer engage the zombie, then
`scripts/dev.sh errors client`.

---

## Verified fixed

- **`Unknown custom packet identifier: recruits:default` spam** — fixed by the local
  `Main.registerMessage` helper (corelib 1.0.0 never called `setPacketHandled`).
  Confirmed: a full headless client boot + world load + ~20 mod packets produced
  **zero** occurrences in `logs/client.log` (2026-08-19). Keep new messages on that
  helper — see the `recruits-networking` skill.
