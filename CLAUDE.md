# Recruits — working notes for Claude

Minecraft Forge mod, **MC 1.20.1 / Forge 47.3.0 / Java 17**, official Mojang mappings.
Adds hireable villager recruits with ranks, formations, factions, claims, sieges and
diplomacy (Mount & Blade: Bannerlord flavoured). Fork of `talhanation/recruits`;
`origin` is the fork, `upstream` is the original.

## Workflow (no IDE on this machine)

| Task | Do this | Skill |
|---|---|---|
| build / launch / stop the game | `scripts/dev.sh …` | `dev-run` |
| drive the running client, screenshot it | `scripts/game.sh …` | `game-control` |
| a crash or stack trace | `scripts/dev.sh errors` | `triage-crash` |
| a reproducible in-game setup | `scripts/scenario.sh …` | `test-scenario` |
| add or fix a packet | `Main.registerMessage` | `recruits-networking` |

What to work on: **`docs/bug-queue.md`** holds the open bugs with repro steps.

Quick loop: `scripts/dev.sh compile` → `scripts/dev.sh client --headless` →
`scripts/scenario.sh basic` → `scripts/scenario.sh shot step1` → read the png →
`scripts/dev.sh errors client`.

Run the client **headless** (Xvfb `:77`) unless a human wants to watch — the tooling
follows it there automatically, and it never steals the desktop or the keyboard.

Only one Gradle task may run at a time (exclusive project lock) — stop a running
client before compiling.

## Where things live

`src/main/java/com/talhanation/recruits/`

- `entities/` — `AsyncPathfinderMob` → `AbstractInventoryEntity` →
  `AbstractOrderAbleEntity` / `AbstractRecruitEntity` (the ~2.3k-line core, holds the
  synced data: state, follow, mount/protect ids, xp, level, hunger, morale) →
  `RecruitEntity`, `RecruitShieldmanEntity`, `BowmanEntity` → `CrossBowmanEntity`,
  `NomadEntity`, `HorsemanEntity`, `AbstractChunkLoaderEntity` →
  `AbstractLeaderEntity` → `CommanderEntity`, `CaptainEntity`, `MessengerEntity`,
  `ScoutEntity`. `VillagerNobleEntity` extends the vanilla villager instead.
- `entities/ai/` — one class per goal (combat, movement, survival, targeting,
  navigation, async). Behaviour bugs almost always live here.
- `pathfinding/` + `AsyncManager` — off-thread pathfinding. Never mutate world or
  entity state from those callbacks.
- `network/` — ~100 `Message*` classes, all registered in `Main.setup()`.
- `client/` — ~98 screens (command, faction, diplomacy, group, worldmap, overlay),
  models, renderers, skin layers.
- `world/` — `RecruitsClaim*`, `RecruitsFaction*`, `RecruitsDiplomacyManager`,
  `RecruitsGroup`, `RecruitsRoute`, `*SaveData` (NBT persistence). NPC settlements:
  `SettlementBuilder` (siting/roads), `SettlementData`/`SettlementStructure*` (state,
  tiers), and `world/settlement/` (`SettlementGenerators` procedural blueprints,
  `StructureCanvas` rotated block buffer, `SettlementPalette` biome blocks,
  `WallPlanner` claim-outline walls). Drive with
  `scripts/scenario.sh npcfaction`.
- `events/` — top-level `@Mod.EventBusSubscriber` classes (`FactionEvents`,
  `ClaimEvents`, `RecruitEvents`, `VillagerEvents`, `PillagerEvents`, …).
- `init/` — registries (`ModEntityTypes`, `ModItems`, `ModBlocks`, `ModScreens`,
  `ModProfessions`, `ModPois`, `ModSounds`, `ModShortcuts`).
- `mixin/` — 10 mixins listed in `mixins.recruits.json`; `compat/` — optional-mod
  integration behind `Main.isXxxLoaded` flags.
- `config/` — `RecruitsServerConfig` / `RecruitsClientConfig` (ForgeConfigSpec).

## Conventions

- Persistence is NBT everywhere; there is no database and no serialization framework.
- Some identifiers are German (`Kalkuel` = calculation) — keep the existing name when
  editing that code rather than renaming half of it.
- **There are no tests.** A change is verified by booting the client and exercising it
  in-game, so state the repro steps you ran.
- Optional CurseMaven mods (small ships, musket, epic knights, worldedit, corpse,
  architectury/cloth) load in the dev client; their log noise is not a Recruits bug.
- Local commits are fine (this fork is not merged upstream); **never push**.
- Reproduce bugs with the optional CurseMaven mods loaded — that is the shipped
  environment, so a failure there is the failure that matters.
