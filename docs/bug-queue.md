# Bug queue

The open items on this fork, taken from the commit history and confirmed by raz.
Each entry says how to reproduce it with the dev harness (`scripts/dev.sh`,
`scripts/scenario.sh`, `scripts/game.sh` — see the `dev-run`, `test-scenario` and
`game-control` skills). Update the status line when you touch one.

---

## 1. Rocks: throwing and damage
**Status:** VERIFIED WORKING (2026-08-21).

A player holding `recruits:rock` throws it on right-click (`RockItem.use`), and the
`ThrownRockEntity` flies and hurts on contact (2.0 dmg via `onHitEntity`). Confirmed
in a headless client: threw rocks at a zombie and killed it (Monster Hunter
advancement fired, with crit particles on impact). Try it in the save: take rocks
from the chest at the showcase and right-click. Code: `items/RockItem.java`,
`entities/ThrownRockEntity.java`, `init/ModItems.java`. (Minor: the villager
kid still uses `VillagerKidSnowballGoal`, harmlessly named after snowballs.)

## 2. Rocketeer / mortarman / saboteur hold a sword
**Status:** FIXED / VERIFIED (2026-08-21).

Each specialist forces its own weapon into the main hand in `initSpawn()`
(`setItemSlot(MAINHAND, ...)` — rocketeer→Rocket, mortarman→Mortar Round,
saboteur→TNT), overriding any stale sword from the config equipment list. The item
models (`assets/recruits/models/item/rocket.json` etc., with custom third-person
hand transforms) render correctly via the renderer's `ItemInHandLayer`. Confirmed
visually: rocketeer holds the red Rocket, saboteur holds TNT. The showcase parade in
the `recruits-dev` save displays all of them.

**Also (2026-08-21):** the Mortar Round and Rocket items were plain `Item`s with no
`use()`, so a *player* holding one could not throw it (only rocks/backtabs could).
Added a player throw to both: right-click lobs a `MortarProjectileEntity` (arcing,
radius-3 blast) or fires a `RocketProjectileEntity` (straight, radius-1.5), each on a
short cooldown. Verified: threw mortars at a stone wall and blasted a hole in it. The
showcase chest stocks rocks + mortar rounds + rockets to try.

## 3. Settlement walls built in random places / don't encircle
**Status:** FIXED (2026-08-21, revised). Walls now encircle the town with working gates.

Root cause of "walls don't encircle": the claim grew chunk-by-chunk into a ragged,
holey blob, so its outline included interior edges and walls/gates scattered through
the middle. Fixes:
- `ensureSolidClaim` (SettlementBuilder) fills the claim to a padded rectangle around
  the town's buildings once it has a core, so the outline is ONE clean perimeter →
  a wall that actually encircles, with exactly 4 gates (N/S/E/W) and corner towers.
- Segment base height uses only the open ground columns, so walls sit level (all at
  one Y, no segment levered up onto a building).
- `carveGateOpenings` re-clears every gate's 4×3 archway after each build, so a later
  wall pass can never fill a gateway — gates stay passable.
Verified on a fresh town: 4 gates, 22 wall segments all at y=-60, and the north gate
opening probed as pure air (you can walk through it into the town). See
`logs/shots/gate-passable.png`. The walls/gates are built by the settlement AI (the
same `SettlementBuilder` the per-minute AI tick calls); trigger a step manually with
`/recruits admin settlementManager build <faction>`.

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
**Status:** code verified correct (2026-08-21); no crash.

`RocketProjectileEntity` explodes on hit (radius 1.5, `ExplosionInteraction.MOB`,
8 dmg + 3s fire), discards cleanly with particles/sound, and `shouldBurn()=false`.
`RecruitRangedRocketAttackGoal` fires at 6–48 blocks with an 8 s cooldown and backs
the recruit out of its own blast radius. No exception in a full headless boot.

**Note on testing:** a *wild* (un-hired, unowned) recruit is passive by design —
`AbstractRecruitEntity` only acquires targets via hurt-by / owner-hurt / protect /
faction goals, so a lone summoned rocketeer will not fire at a passing mob. To see it
fire, hire it (then command attack), put it in a faction at war, or force it with
`/data merge entity <rocketeer> {AggroState:2}` next to an enemy. Note that
server logs do NOT contain sound/explosion events, so verify rocket fire visually,
not by grepping the log. Summoning a bare `rocket_projectile` does NOT work as a test
— an `AbstractHurtingProjectile` needs `power` (set by the fire code), not `Motion`.

---

## Verified fixed

- **`Unknown custom packet identifier: recruits:default` spam** — fixed by the local
  `Main.registerMessage` helper (corelib 1.0.0 never called `setPacketHandled`).
  Confirmed: a full headless client boot + world load + ~20 mod packets produced
  **zero** occurrences in `logs/client.log` (2026-08-19). Keep new messages on that
  helper — see the `recruits-networking` skill.

---

## 6. NPC-faction raids / wars (end-to-end test, 2026-08-21)
The whole war system (NpcOffensiveManager, NpcFactionAIManager.evaluateOffensive,
ClaimEvents siege tick) was tested end-to-end for the first time. Findings:

**FIXED — NPC-faction state not persisted (critical).** `RecruitsFaction.toNBT/
fromNBT` save the NPC fields but were never called; the real save path
`RecruitsTeamSaveData` dropped `isNpcFaction`, `villageCenter`, `settlementData`
and the AI timers. After any reload every NPC faction became a plain team and the
AI stopped (tick saw "0 npc factions"): no building, recruiting, diplomacy or wars.
Fixed by serializing those fields in `RecruitsTeamSaveData`.

**FIXED — offensive waypoints at y=64.** `marshalAttackForce` used
`ChunkPos.getMiddleBlockPosition(64)`, so the attack commander tried to path into
the air and never marched. Now uses the heightmap surface. The commander now
marshals and marches toward the enemy claim.

**Confirmed working:** offensive fires (enemy detection + garrison check + marshal,
"launching an attack with N recruits"); the commander marches (distance to a
ground-level waypoint steadily decreasing).

**STILL OPEN (follow-ups):**
- The marching army stalls once it passes the player's simulation distance
  (~128 blocks). Leaders are chunk-loaders, but that didn't keep it ticking in the
  test. Long-range attacks (up to the 300-block `NpcMaxAttackRange`) may not
  complete unattended; adjacent-faction attacks are the realistic case to verify.
- The siege trigger (>=`SiegeClaimsRecruitsAmount` enemy attackers standing in a
  claim -> siege, health drain, conquer) did not fire even with 41 attacker recruits
  teleported into the defender's town. Needs its own investigation — likely the
  units were just outside the actual claimed chunks, or a classify/detection gap in
  `ClaimEvents.tickDetection`. Detection runs every 300 ticks (15 s).

Repro: two NPC factions ~250 blocks apart; give the attacker 15+ garrison on its
team; `/recruits admin diplomacyManager setRelations <A> <B> ENEMY`; stay near the
attacker and watch the AI marshal an army within `NpcOffensiveEvaluationInterval`.
