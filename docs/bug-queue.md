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
**Status:** open (`2e1be365`: "WIP walls are built in random places and not
consecutively").

Wall segments are placed scattered instead of forming a continuous perimeter.
Code: `world/SettlementBuilder.java`, `world/SettlementStructure.java`,
`world/SettlementStructureType.java`, `world/SettlementData.java`.

## 4. Structure creation is thin and gets stuck at tier 2
**Status:** open (`c58f9409`: "1. only 3 possibilities 2. Not coherent with original
village structures but understandable 3. Stuck in tier 2").

Three issues in one: too few structure variants, generated buildings do not match
vanilla village style, and settlement growth stops at tier 2.
Code: same settlement package as #3, plus `world/NpcFactionAIManager.java`.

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
