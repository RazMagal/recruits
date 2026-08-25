package com.talhanation.recruits.entities.ai;

import com.talhanation.recruits.FactionEvents;
import com.talhanation.recruits.Main;
import com.talhanation.recruits.config.RecruitsServerConfig;
import com.talhanation.recruits.entities.AbstractLeaderEntity;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.CommanderEntity;
import com.talhanation.recruits.entities.VillagerNobleEntity;
import com.talhanation.recruits.init.ModEntityTypes;
import com.talhanation.recruits.util.NPCArmy;
import com.talhanation.recruits.world.RecruitsClaim;
import com.talhanation.recruits.world.RecruitsFaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public class NpcOffensiveManager {

    public static boolean marshalAttackForce(
            ServerLevel level, VillagerNobleEntity noble,
            RecruitsFaction faction, RecruitsClaim targetClaim
    ) {
        if (faction.getVillageCenter() == null) return false;

        PlayerTeam playerTeam = level.getScoreboard().getPlayerTeam(faction.getStringID());
        if (playerTeam == null) return false;

        BlockPos center = faction.getVillageCenter();
        AABB searchBox = new AABB(center).inflate(200);

        // Find faction recruits (exclude existing leaders)
        List<AbstractRecruitEntity> garrison = new ArrayList<>(level.getEntitiesOfClass(
                AbstractRecruitEntity.class, searchBox,
                e -> e.isAlive() && e.getTeam() != null
                        && e.getTeam().getName().equals(faction.getStringID())
                        && !(e instanceof AbstractLeaderEntity)
        ));

        int reserve = RecruitsServerConfig.NpcHomeDefenseReserve.get();
        int available = garrison.size() - reserve;
        if (available <= 0) return false;

        // Sort by distance to village center — keep closest ones home as defense
        garrison.sort(Comparator.comparingDouble(e -> e.blockPosition().distSqr(center)));

        // Muster the commander where its troops are standing, NOT on the heightmap surface of the
        // village centre: once a faction is developed enough to attack, the town hall sits on that
        // centre, so the surface there is its ROOF. A commander spawned up there can never path
        // down and the whole army stays home. garrison.get(reserve) is the first unit of the attack
        // force (available > 0 guarantees it exists) and is by definition on walkable ground.
        BlockPos spawnPos = garrison.get(reserve).blockPosition();

        CommanderEntity commander = ModEntityTypes.PATROL_LEADER.get().create(level);
        if (commander == null) return false;

        commander.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, 0, 0);
        commander.finalizeSpawn(level, level.getCurrentDifficultyAt(spawnPos),
                MobSpawnType.MOB_SUMMONED, null, null);
        commander.setPersistenceRequired();

        // Equip commander
        commander.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        commander.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        commander.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        commander.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));

        level.addFreshEntity(commander);
        level.getScoreboard().addPlayerToTeam(commander.getStringUUID(), playerTeam);

        // One offensive per faction at a time. evaluateOffensive() used to only look for a
        // CommanderEntity within 200 blocks of the village, so as soon as this army marched out
        // of that radius the faction happily marshalled another one every two minutes.
        faction.setActiveOffensive(commander.getUUID(), level.getGameTime());
        FactionEvents.recruitsFactionManager.save(level); // SavedData only writes when marked dirty

        // Set waypoints on the GROUND SURFACE at the target (not a fixed y=64, which on
        // most terrain is high in the air and makes the commander's pathfinding fail — so
        // the army would never march).
        //
        // ORDER MATTERS: WAYPOINTS is a Stack but the patrol walks it by index from 0, so the
        // FIRST push is the first destination. Push the claim EDGE first and the centre second,
        // otherwise the army marched through the whole town to its middle and then back out.
        //
        // MOTION_BLOCKING_NO_LEAVES, not WORLD_SURFACE: WORLD_SURFACE returns the top of tree
        // canopy and of water, so the waypoint sat in mid-air above the target and arrival never
        // registered. MOTION_BLOCKING_NO_LEAVES still counts fluids though, so over a lake it
        // gives the WATER SURFACE — the commander cannot stand there, never "arrives", and the
        // offensive stalls. groundWaypoint() moves such a waypoint to the nearest dry footing.
        ChunkPos nearestChunk = findNearestChunk(targetClaim, center);
        if (nearestChunk != null) {
            commander.WAYPOINTS.push(groundWaypoint(level, nearestChunk.getMiddleBlockX(), nearestChunk.getMiddleBlockZ()));
        }

        ChunkPos claimCenter = targetClaim.getCenter();
        commander.WAYPOINTS.push(groundWaypoint(level, claimCenter.getMiddleBlockX(), claimCenter.getMiddleBlockZ()));

        // Assign attack force — skip the first 'reserve' recruits (closest to village)
        List<AbstractRecruitEntity> attackForce = garrison.subList(reserve, garrison.size());
        List<LivingEntity> armyUnits = new ArrayList<>(attackForce);

        for (AbstractRecruitEntity recruit : attackForce) {
            recruit.setProtectUUID(Optional.of(commander.getUUID()));
            recruit.setShouldProtect(true);
        }

        commander.army = new NPCArmy(level, armyUnits, null);

        // Start patrol
        commander.setPatrolState(AbstractLeaderEntity.State.PATROLLING);

        Main.LOGGER.info("NPC Faction '{}' is launching an attack on '{}' with {} recruits!",
                faction.getTeamDisplayName(),
                targetClaim.getOwnerFaction().getTeamDisplayName(),
                attackForce.size());

        return true;
    }

    /** How far to look for dry land when a waypoint lands on water. */
    private static final int WAYPOINT_SEARCH_RADIUS = 24;

    /**
     * A surface position at (x, z) that a marching army can actually reach, i.e. one with
     * solid, non-liquid footing. If the column itself is water — a lake or river inside the
     * target claim — the nearest walkable column within {@link #WAYPOINT_SEARCH_RADIUS} is
     * used instead; the commander could never path onto open water, so it never registered
     * its arrival and the whole offensive sat still. Falls back to the raw surface position
     * when there is no dry land nearby, which is no worse than the old behaviour.
     */
    private static BlockPos groundWaypoint(ServerLevel level, int x, int z) {
        BlockPos direct = surfacePos(level, x, z);
        if (isStandable(level, direct)) return direct;

        for (int r = 1; r <= WAYPOINT_SEARCH_RADIUS; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue; // ring edge only
                    BlockPos candidate = surfacePos(level, x + dx, z + dz);
                    if (isStandable(level, candidate)) return candidate;
                }
            }
        }
        return direct;
    }

    /**
     * First free block above the terrain at (x, z).
     *
     * <p>Deliberately asks the chunk instead of {@code level.getHeight(...)}: the latter
     * answers a flat {@code getMinBuildHeight()} for any column whose chunk is not loaded
     * (it checks {@code hasChunk()} and never loads one), and the claim being attacked is by
     * definition far from the attacking faction — so the waypoint could silently end up at
     * the bottom of the world.</p>
     */
    private static BlockPos surfacePos(ServerLevel level, int x, int z) {
        LevelChunk chunk = level.getChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        return new BlockPos(x, Math.max(y, level.getMinBuildHeight() + 1), z);
    }

    /** Solid, dry footing with a body's worth of non-liquid space above it. */
    private static boolean isStandable(ServerLevel level, BlockPos pos) {
        if (pos.getY() <= level.getMinBuildHeight() || pos.getY() >= level.getMaxBuildHeight()) return false;
        BlockState below = level.getBlockState(pos.below());
        if (below.isAir() || below.liquid() || !below.isSolid()) return false;
        return !level.getBlockState(pos).liquid() && !level.getBlockState(pos.above()).liquid();
    }

    private static ChunkPos findNearestChunk(RecruitsClaim claim, BlockPos from) {
        ChunkPos fromChunk = new ChunkPos(from);
        ChunkPos nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (ChunkPos cp : claim.getClaimedChunks()) {
            double dist = Math.pow(cp.x - fromChunk.x, 2) + Math.pow(cp.z - fromChunk.z, 2);
            if (dist < nearestDist) {
                nearestDist = dist;
                nearest = cp;
            }
        }
        return nearest;
    }
}
