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

**FIXED / VERIFIED — siege trigger, siege and conquest (2026-08-22).** The whole
chain now runs unattended: two NPC factions form -> war -> the attacker marshals and
marches -> siege starts -> health drains -> the claim changes hands. Verified twice
end to end in the dev client (see `logs/shots/siege-hud.png`, `siege-conquered.png`,
`siege-conquest-fixed.png`).

`ClaimEvents.tickDetection` itself was never broken — the failure last time was that
the "defender" claim had *already been conquered* by the attacker faction (a siege had
succeeded unnoticed), so the 41 attackers standing in it matched the claim's own owner
and `classifyEntities` filed them as **defenders**. What was really broken were the
four defects around it:

- **A noble could silently fail to found its faction** (`VillagerNobleEntity`
  `tryCreateNpcFaction`). The scoreboard 16-char truncation ran *after* the uniqueness
  suffix was appended, so `plains_settlement_314` became `plains_settlemen` — a name
  already in use — and `FactionEvents.createNpcFaction` refused it without a word. Two
  villages in the same biome could not both become factions (observed: the second noble
  was stuck for minutes). Now the base name is truncated first, the counter is appended
  after, the scoreboard is checked too, and a failure is logged.
- **The siege ran at double speed.** `ClaimEvents.onServerTick` did not filter
  `TickEvent.Phase`, and ServerTickEvent fires twice per tick — so the siege damage tick
  was every 2.5 s instead of 5 s and detection every 7.5 s instead of 15 s, halving
  `SiegeClaimsConquerTime`. (`FactionEvents.onServerTick` had the filter; this one
  didn't.) Verified: ticks are now exactly 5 s apart.
- **Sieges started on stale health.** `health` was only ever written when the claim was
  created, while `getMaxHealth()` grows with the settlement's walls/towers — a developed
  town went into its first siege at `60/320`, so its defensive bonuses were worth
  nothing. `startSiege` now resets to full; verified `health 280/280` and `500/500` at
  siege start.
- **Attackers/defenders were double counted.** `ClaimUtil.getLivingEntitiesInClaim`
  queried every claimed chunk's AABB separately and concatenated, so anyone standing on
  a chunk border was returned twice — inflating the `SiegeClaimsRecruitsAmount`
  threshold check and the siege-speed ratio. Now one query over the claim's bounding box
  plus a chunk-membership filter.

**ALSO FIXED — the army stalled at home.** `NpcOffensiveManager.marshalAttackForce`
spawned the commander at `getHeightmapPos(WORLD_SURFACE, villageCenter)`, and by the
time a faction is strong enough to attack, the town hall stands on that centre — so the
commander spawned on its **roof** (observed at y=-55 over -60 ground, never on grass),
could not path down, and the army (which protects the commander) never left. It now
musters at the position of the first attack-force recruit, i.e. on walkable ground.
Verified: attack marshalled at 00:20:29, siege started at 00:21:43 — 145 blocks marched
with no teleport help.

**STILL OPEN (follow-ups):**
- Long-range marches beyond the player's simulation distance (~128 blocks) are still
  unproven. `AbstractChunkLoaderEntity.setForceChunk` now forces chunks with
  `ticking=true` (they were loaded but not ticking), but that was not exercised at range
  in this test — both towns were inside one simulation radius. Adjacent-faction attacks
  are the realistic case; up to the 300-block `NpcMaxAttackRange` still needs a run.
- The attack commander leads from the front and gets killed quickly; when it dies the
  army loses its protect target and the siege collapses (observed: attackers 15 -> 3 in
  one tick, siege ABORTED). A siege that has begun probably should not depend on the
  commander staying alive.

Repro (proven, 2026-08-22): the dev world already holds many leftover NPC factions, so
first raise `MaxNpcFactions` in `run/saves/recruits-dev/serverconfig/recruits-server.toml`
(server config — edit it while **no** client runs, the world rewrites it on shutdown).
Then, in a clean area, with the player standing midway between the two towns so both keep
ticking:
1. `summon recruits:villager_noble <x> -60 0` + 8 `minecraft:villager` around it, and the
   same 150 blocks away — via a datapack function, e.g.
   `run/saves/recruits-dev/datapacks/showcase/data/showcase/functions/siegetest5.mcfunction`.
2. Wait for the 60 s AI tick; read both team ids from
   `Noble '…' created NPC faction '…' [team=…]`.
3. `siegetest6.mcfunction`: summon 26 `recruits:recruit` at the attacker centre,
   `team join <attacker> @e[type=recruits:recruit,…]`, then
   `recruits admin diplomacyManager setRelations <attacker> <defender> ENEMY`.
4. Within `NpcOffensiveEvaluationInterval` (2 min) the log prints "is launching an attack
   … with N recruits!", then "Siege STARTED on …", then the health countdown, then
   "SUCCEEDED — claim conquered by …". `/recruits admin claimManager getClaimAtPosition`
   (note: `claimManager` is a sibling of `diplomacyManager`, not nested under it) confirms
   which claim you are standing in; `… claimManager setHealth <n>` shortens a long drain.
