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

---

## 6b. Three fixes, 2026-08-22 (void pits, water waypoints, commander death)

### FIXED / VERIFIED — the settlement builder dug VOID PITS through bedrock
**Symptom.** `built TOWN_HALL at [16250, -73, 0]` in a superflat world whose surface is
y = -61. The build cleared the site from -73 *upwards*, which took the bedrock shell at
-64 and the dirt/grass above it with it, leaving a hole into the void that killed
villagers and, once, an entire attacking army mid-siege ("fell out of the world"), which
aborted a siege that was being won.

**Root cause (found 2026-08-22).** `Level.getHeight(Heightmap.Types, x, z)` returns a flat
`getMinBuildHeight()` for any column whose chunk is **not currently loaded** — it tests
`hasChunk()` and never loads one (verified against the 1.20.1 bytecode:
`hasChunk -> ifeq -> getMinBuildHeight`). `StructureCanvas.groundY` called it, and the
settlement AI builds towns wherever a faction lives, which is almost always far outside any
player's view distance. So the heightmap said -64 instead of -60, the walk below it hit void
air (which is in `BlockTags.REPLACEABLE`, i.e. "soft cover") and burned its whole 8-step
guard, and the answer came back **-72** = -64 - 8. `siteFloor` made that the floor and the
canvas origin `floorY - 1` = **-73** — exactly the number in the logs. `commit()`'s
`clearAbove` loop then ran from -73 up and deleted everything "natural", and `isNatural()`
includes `Blocks.BEDROCK`. The writes themselves *do* load the chunk (`Level.setBlock` goes
through `getChunkAt`), which is why the pit was real. It was self-propagating too: the
all-air column left behind made the next probe answer -72 even with the chunk loaded.

**Correlation that pinned it down:** in one session the same faction built at -61 next to
the player and at -73 two thousand blocks away, in the same minute.

**Fix** (`world/settlement/StructureCanvas.java`, `world/SettlementBuilder.java`):
- `groundY()` asks the chunk directly (`level.getChunk(...).getHeight(...)`, a blocking load)
  instead of `level.getHeight()`, stops the downward walk at bedrock, and never answers below
  `minBuildHeight + 1`.
- `commit()` never touches `Blocks.BEDROCK` in either the clear pass or the foundation pour,
  and both loops are clamped to `>= minBuildHeight`.
- `siteFloor()` rejects a site whose column stands on bedrock/nothing, or whose median floor
  would land at or below the world floor; `siteFloorIgnoringWalls()` clamps the same way;
  `buildSegment()` clamps the wall base and its downward fill offsets.

**Evidence.** Before (unfixed build, player 2000 blocks away):
`built WALL_SEGMENT at [15936, -72, -32]`, probe at that trench -> `bedrock@-64 = 0 0 0`,
`air@-61 = 1`, `air@-63 = 1`, control 8 blocks west -> `bedrock@-64 = 1`
(`logs/shots/voidpit-before.png`, `logs/shots/voidpit-before-inside.png` — the camera stands
at y = -68, *under* the world). After: a fresh faction at x = 19000 was built with `buildAll`
while the player stood 19,000 blocks away — **59 structures, all at y = -60 or -61, none
below**; 12 probes across town hall / keep / market / forge / stables / farms / barracks /
gates / corner towers all printed `bedrock = 1` (`logs/shots/town-nopit-after.png`). The
older damaged towns also went back to building at -60/-61 and now log
"no site for WALL_SEGMENT" over their old pits instead of digging deeper.

### FIXED — attack waypoints landing on water
`NpcOffensiveManager.marshalAttackForce` set both waypoints with
`MOTION_BLOCKING_NO_LEAVES`, which fixed tree canopy but still counts fluids, so over a lake
inside the target claim the waypoint sat on the **water surface**: the commander cannot stand
there, never registers arrival, and the offensive stalls. Both waypoints now go through
`groundWaypoint()`, which spiral-searches out to 24 blocks for a column with solid, non-liquid
footing and falls back to the raw surface if there is none. Its `surfacePos()` helper also
asks the chunk directly rather than `level.getHeight()` — the same unloaded-chunk trap as
above, and the claim under attack is by definition far from the attacker, so the waypoint
could otherwise be placed at the bottom of the world. The superflat dev world has no lakes,
so this one is code review + compile + a live offensive that still marched and besieged
normally.

### FIXED — the siege collapsed when the attack commander died
The commander leads from the front and dies early. Its army follows it through
`setProtectUUID`/`setShouldProtect`, and `AbstractLeaderEntity.die()` used to hand them to
`RecruitCommanderUtil.setRecruitsWanderFreely` (follow state 0). They drifted out of the claim
they were besieging, and since `ClaimEvents.classifyEntities` only counts enemy-faction units
*inside* the claim, the attacker count collapsed in one tick (15 -> 3 observed) and the siege
was ABORTED. `die()` now calls `holdGroundAfterCommanderDeath()`: clear the dangling protect
target, `setHoldPos(position())`, `setFollowState(3)` — the exact hold mechanism
`FormationUtils.lineFormation` uses. The survivors keep fighting where they stand, stay inside
the claim, and the siege keeps counting them. (`die()` still releases the faction's
active-offensive slot.)

**Live verification (2026-08-22).** Two NPC factions ~170 blocks apart at x = 19000
(`plains_hold_3`, defender, tier-3 walled town) and x = 19180 (`plains_hold_4`, attacker,
20 recruits), `setRelations … ENEMY`, offensive launched with 15 recruits, real siege running
at `19 attackers vs 9 defenders, health 2230/2230`. Killed the commander with
`/kill @e[type=recruits:patrol_leader,x=18950,y=-100,z=-120,dx=160,dy=120,dz=220]`:

```
04:09:11  Siege on 'Plains Hold': 19 attackers vs 9 defenders, health 2209/2230
04:09:14  Named entity CommanderEntity['Commander'/858 …] died: Commander was killed
04:09:16  Siege on 'Plains Hold': 18 attackers vs 9 defenders, health 2206/2230   <- no collapse
…
04:11:57  Siege on 'Plains Hold' SUCCEEDED — claim conquered by 'plains_hold_4'.
```

The count went 19 -> 18 (the commander itself) and stayed there for the whole remaining
2m43s; before the fix the same event took it to 3 and the siege ABORTED. A follow-state census
right after the kill: `hold3=15 wander0=3 protect5=0` — the 15 army members hold, the 3
surviving home-reserve recruits (never in the army) still wander, and nobody is left protecting
a dead commander. Screenshot of the conquered town:
`logs/shots/siege-conquered-after-commander-death.png`.

### FIXED / VERIFIED — sieges started on merely *detected* enemies (start/abort loop)
**Symptom.** An enemy army standing well OUTSIDE a towered town started a siege on it; the
next active-siege tick found nobody inside and logged "ABORTED — attackers dropped to 0
(< 10)". Repeated every ~15 s (the detection tick) for as long as the army stayed parked,
burning the claim's siege state and re-running `sendVillagersHome` each time.

**Root cause (confirmed live 2026-08-22).** `ClaimEvents.tickDetection` counted prospective
attackers with `ClaimUtil.getLivingEntitiesInClaim(level, claim, filter, detectionBonus)`.
With `detectionBonus > 0` (watchtower +32, corner tower +48, keep +16 each, from the owner
faction's `SettlementData`) that helper inflates the claim's bounding box by the bonus and
returns the result **without the chunk-membership filter** — deliberately, so the towers see
further than the border. `tickActiveSieges` counts with no bonus, i.e. strictly in-claim. So
the start check and the continue check measured two different things: 18 attackers 123 blocks
outside a town with a +336 bonus passed `>= SiegeClaimsRecruitsAmount`, and 5 s later the
siege tick saw 0 of them inside.

**Fix** (`ClaimEvents.tickDetection`, `util/ClaimUtil`): new `ClaimUtil.filterInClaim(claim,
entities)` narrows an already-queried list to entities standing on a claimed chunk (the
non-bonus path of `getLivingEntitiesInClaim` now uses it too). `tickDetection` still walks the
**widened** list for `takeOverVillager` and the unaffiliated-trespasser warning — that is what
the watchtowers buy you — but classifies the **in-claim** list for the siege threshold, the
owner-offline message and `updateParties`. One extra world query is not needed; the widened
result is reused.

**Live evidence (2026-08-22, x = 20000).** Defender `plains_townshi_3`, `buildAll`: 4
watchtowers + 4 corner towers + 1 keep = **+336 detection**, claim x 19952..20047 / z -48..63.
Attacker `plains_townshi_4` at x = 20800, 18 team recruits, `setRelations … ENEMY`. Army parked
at 20170/-60/8 — `CLAIM_AT_PLAYER=0` (outside the claim), 123 blocks from the border, inside the
detection box — with the player next to it so it stays loaded.

```
fixed build,   04:34-04:39 (4m30s parked outside):  Siege STARTED = 0   ABORTED = 0
pre-fix build, 04:42-04:44 (2m30s, same save/army): Siege STARTED = 20  ABORTED = 20
  04:44:33 Siege STARTED on 'Plains Township' (plains_townshi_3) by 18 attackers.
  04:44:38 Siege on 'Plains Township' ABORTED — attackers dropped to 0 (< 10).
```

(The counterfactual run was the same build with only `classifyEntities(inClaim, …)` put back to
`classifyEntities(entities, …)`.) Then, still on the fixed build, the army was teleported INTO
the claim and reinforced — a normal siege ran and conquered:

```
04:50:21  Siege STARTED on 'Plains Township' (plains_townshi_3) by 43 attackers.
04:50:26  … 41 attackers vs 14 defenders, health 2230/2230
04:52:24  Siege on 'Plains Township' SUCCEEDED — claim conquered by 'plains_townshi_4'.
```

(`… claimManager setHealth 3` was used to skip the ~60 min drain of a 2230-health tier-3 town;
one ABORT in between was genuine — the attackers were being killed below the threshold, so 20
reinforcements were summoned.) Screenshot: `logs/shots/siege-conquered.png`.

**Regression check that the towers still see further:** with the conquering faction given a
`buildAll` (+288 detection), a villager summoned at 20120 — 73 blocks OUTSIDE the claim it now
owns — was still taken over into the owner team within one detection tick
(`OUTSIDER_IN_OWNER_TEAM=1`, `CLAIM_AT_PLAYER=0`). Before that faction had any towers the same
probe read 0, which is also correct (bonus 0 -> strictly in-claim).

Repro functions in the showcase datapack: `sdef` / `sbuild` / `satk` / `swar` / `spark`
(park outside) / `sarmy` / `sclaim` (census + claim probe) / `sassault` / `sfinish2` / `sview`.

### Dev-save cosmetics — old void pits filled in (2026-08-22)
The holes the pre-9e73364f builder left in `run/saves/recruits-dev` (bedrock missing at
y = -64, all-air columns under the older test towns) were repaired in place with
`forceload add` + layered `fill … replace minecraft:air` (bedrock -64, dirt -63/-62, grass
-61) over 11 boxes covering the x ~ 9920-16300 towns, including the two sites the log had
flagged ([15936, -72, -32] and the [16250, -73, 0] town hall). A second pass storing every
`fill` count summed to `REMAINING_AIR_IN_REPAIR_BOXES=0`, and 10 of 12 spot probes read
`bedrock@-64 = 1` (the other two columns are solid building material, not holes).
Functions: `pitfixa` / `pitfixb` / `pitfixc` (repair), `pitcheck` (probes), `pitrecount`
(residual-air count). Screenshots: `logs/shots/town16000.png`, `logs/shots/town16250.png`.
