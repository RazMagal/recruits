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

**FIXED / VERIFIED — long-range unattended march (2026-08-22).** An army now marches the
full distance to an enemy claim and takes it with the player nowhere near. Verified with
two fresh factions 250 blocks apart at x~16000 and the player parked at (16000,-60,800),
792 blocks away — six times the 8-chunk simulation distance — for the whole march, siege
and conquest. The cause was NOT the `ticking` flag; four separate defects:

- **The forced-chunk window was too small.** `AbstractChunkLoaderEntity` force-loads a
  3x3 window, and a radius-r window only *guarantees* 16*r blocks of margin (the leader can
  be standing on a chunk edge), while `lineFormation` stacks ranks 1.75*1.75 blocks apart —
  18 men is ~15 blocks deep, 30 men ~24. The rear ranks fell outside, stopped
  entity-ticking, unloaded, and `NPCArmy.updateArmy()` (which filters on `isAlive`) dropped
  them for good. `getChunkLoadRadius()` is now a hook on the chunk loader;
  `AbstractLeaderEntity` sizes it from the column depth plus 8 blocks of slack (1-3) while
  `PATROLLING`/`ATTACKING`/`WAITING` with a non-empty army, and drops back to 1 otherwise.
  `WAITING` is included because a leader passes through it on every waypoint arrival, and
  collapsing to radius 1 for those ticks unforced and re-forced up to 40 chunks twice over.
- **The window churned every tick.** `RecruitsChunk` had no `equals`/`hashCode`, so
  `currentChunk.equals(loadedChunk.get())` was never true and every leader un-forced and
  re-forced all 9 chunks EVERY tick — each re-add a blocking full chunk load on the server
  thread. Added `equals`/`hashCode`; the radius is persisted as `chunkRadius` in NBT so a
  reload releases exactly what it forced.
- **Nothing recovered a straggler.** `RecruitProtectEntityGoal` only searches 32 blocks
  for its protectee and `clear()`s `shouldProtect` when it fails, so a unit that fell
  behind was gone permanently. `AbstractLeaderEntity.marchCohesionTick()` (every 20 ticks
  during a march) re-resolves the roster from its stored UUIDs every 100 ticks and
  teleports up to 5 units per pass back onto their own formation slot when they are >48
  blocks from it, or further from the leader than the window's guaranteed 16*radius margin.
  It moves the **mount** rather than the rider (`HorsemanEntity` only ever spawns one horse,
  so dismounting a straggler would make it infantry for good) and does **not** re-set
  `shouldProtect`: `lineFormation` has just called `setFollowState(3)`, which clears that
  flag, and setting it again leaves hold-pos and protect both active — `RecruitProtectEntityGoal`
  outranks `RecruitHoldPosGoal`, so the unit would chase the leader instead of taking its slot.
- **The waypoint was outside the path region.** Vanilla builds the path search region from
  the mob's own position and its FOLLOW_RANGE (128 for a commander), so a waypoint 250
  blocks away simply falls outside it: `PathFinder` cannot reach the target node, the path
  is discarded, and the army stands still. It now paths in 24-block hops along the same
  bearing — always a reachable node. The hop is only snapped to the surface where
  `level.hasChunkAt()` is already true, so it never triggers synchronous chunk *generation*
  on the server thread.
- **A stationary loader could end up forcing nothing.** Forge fires the
  `LoadingValidationCallback` *before* it reinstates persisted tickets, so anything the
  callback drops is gone — but `loadedChunk`/`loadedRadius` still come back from NBT, and
  the "nothing changed" early return then skipped forcing entirely. A marching leader
  self-heals at the next chunk boundary; an idle one never would. `updateChunkLoading` now
  does one forced resync pass per load (re-adding an already-forced chunk is a no-op in
  Forge) and skips work entirely while `isDeadOrDying()`.

`setForceChunk` is back to `ticking=false` (superseding commit `730d41af`, which flipped it
to `true`): Forge grants a level-31 ENTITY_TICKING ticket either way, so entities inside
tick regardless. The flag only adds random block ticks and **hostile mob spawning** with no
player around, which turned night marches into endless `State.ATTACKING` against spawned
mobs. `Main.setup()` now registers a `ForgeChunkManager.setForcedChunkLoadingCallback` that
drops legacy *ticking* entity tickets on level load — they are persisted in
`<world>/data/chunks.dat`, re-applied on every boot, and nothing could ever release them
once we stopped registering ticking tickets to match. Non-ticking entity tickets are kept
so an interrupted march resumes after a restart. (Verified: "Released 18 legacy ticking
chunk ticket(s) in minecraft:overworld" on the first boot, and no `TickingEntities` entries
left in `chunks.dat` afterwards.) `remove(RemovalReason)` also releases tickets on any
destroying removal, not just `die()` — `discard()` used to leak them forever.

**FIXED — one army per faction.** `evaluateOffensive` only checked for a `CommanderEntity`
within 200 blocks of the village, so the moment an army marched past that the faction
marshalled a fresh one every 2 minutes. `RecruitsFaction` now tracks
`activeOffensiveCommander` + `offensiveStartTick` (persisted in **`RecruitsTeamSaveData`**,
the real save path, and in `RecruitsFaction.toNBT/fromNBT`), set by `marshalAttackForce`
and checked first in `evaluateOffensive`. The 30-minute timeout is evaluated
**unconditionally**, not only when the commander has vanished: an attack commander is
`setPersistenceRequired()` with `cycle=false`, so it patrols its two waypoints forever and
never despawns — keying only on "is it still alive" would have let each faction launch
exactly one offensive per world, ever. A commander that really dies releases the slot at
once via `AbstractLeaderEntity.die()`.

**FIXED — waypoint order and heightmap.** `WAYPOINTS` is a `Stack` but the patrol walks it
by index from 0, so the first push is the first destination — `marshalAttackForce` pushed
the claim CENTRE first, marching the army through the whole town and back out. Edge is now
pushed first. Both waypoints also used `Heightmap.Types.WORLD_SURFACE`, which returns the
top of tree canopy and of water; now `MOTION_BLOCKING_NO_LEAVES`, so arrival registers.
Separately, `AbstractLeaderEntity`'s arrival test compared a **squared** distance against
the linear `getDistanceToReachWaypoint()` (5), so it only fired inside ~2.2 blocks and a
patrol could stall on a waypoint forever; it now compares against the square.

**STILL OPEN (follow-ups):**
- **Settlements dig void pits in low-floor worlds (new, found 2026-08-22).** In the
  superflat dev world (grass y=-61, bedrock y=-64) `NPC Faction 'Plains Domain' built
  TOWN_HALL at [16250, -73, 0]` — the builder cleared the site down to an origin *below*
  `minBuildHeight`, so the bedrock went with it and a hole straight to the void was left at
  the town centre. It killed a villager 4 s after `sendVillagersHome`, then the attacking
  commander and ten of its recruits ("fell out of the world", y -190 to -245), which aborted
  an otherwise-winning siege. Probe: at the town hall `air@-61/-62/-63/-64 = 1111`, at a
  control point 50 blocks away `0000`. Nothing to do with chunk loading — the settlement
  builder needs to clamp its foundation depth to `level.getMinBuildHeight()`.
- Waypoints over **water** are still unreachable: water is motion-blocking, so
  `MOTION_BLOCKING_NO_LEAVES` returns the water surface just like `WORLD_SURFACE` did. Only
  the tree-canopy half of that bug is fixed.
- A leader that walks through a **portal** still leaks its old level's chunk tickets.
  `Entity.removeAfterChangingDimensions()` calls `setRemoved(CHANGED_DIMENSION)` directly
  rather than `remove(RemovalReason)`, and `CHANGED_DIMENSION.shouldDestroy()` is false
  anyway, so neither the new `remove()` override nor Main's callback (which only drops
  *ticking* tickets) cleans them up. Pre-existing, not made worse.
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

Long-range repro (proven, 2026-08-22): same as above but put the two towns 250 blocks
apart in virgin terrain (x~16000, z~8), and seed them **one at a time** — a noble only
founds its faction while it is ticking, so teleport to each site before summoning there.
Once the log prints "is launching an attack", `/tp @s 16000 -60 800` (792 blocks away,
6x the 8-chunk simulation distance) and watch `logs/client.log` only. Datapack functions
`marchspawn1` / `marchspawn2` / `marchwar` / `marchpos` in the showcase datapack do this;
`marchpos` `tellraw`s the leader's x/z and the recruit count in the war box, which is the
only way to see the army once no player is near it (command *feedback* inside a function
is silenced — you must `tellraw` or `say` the values out).
