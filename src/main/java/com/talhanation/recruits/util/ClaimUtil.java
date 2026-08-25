package com.talhanation.recruits.util;

import com.talhanation.recruits.world.RecruitsClaim;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

public class ClaimUtil {
    public static List<LivingEntity> getLivingEntitiesInClaim(Level level, RecruitsClaim claim, Predicate<LivingEntity> filter) {
        return getLivingEntitiesInClaim(level, claim, filter, 0);
    }

    /**
     * Every living entity that is standing in the claim (optionally widened by a watchtower
     * detection bonus).
     *
     * <p>Queried as ONE box over the claim's bounding rectangle and then filtered by chunk
     * membership. Querying every claimed chunk separately returned an entity once per chunk box
     * its hitbox touched, so anyone standing on a chunk border was counted twice — which inflated
     * the attacker/defender counts the siege threshold and the siege speed are computed from.
     */
    public static List<LivingEntity> getLivingEntitiesInClaim(Level level, RecruitsClaim claim, Predicate<LivingEntity> filter, int detectionBonus) {
        List<ChunkPos> claimedChunks = claim.getClaimedChunks();
        if (claimedChunks == null || claimedChunks.isEmpty()) return new ArrayList<>();

        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (ChunkPos cp : claimedChunks) {
            if (cp == null) continue;
            if (cp.getMinBlockX() < minX) minX = cp.getMinBlockX();
            if (cp.getMinBlockZ() < minZ) minZ = cp.getMinBlockZ();
            if (cp.getMaxBlockX() > maxX) maxX = cp.getMaxBlockX();
            if (cp.getMaxBlockZ() > maxZ) maxZ = cp.getMaxBlockZ();
        }
        if (minX > maxX) return new ArrayList<>();

        AABB box = new AABB(minX, level.getMinBuildHeight(), minZ, maxX + 1, level.getMaxBuildHeight(), maxZ + 1);
        if (detectionBonus > 0) box = box.inflate(detectionBonus, 0, detectionBonus);

        List<LivingEntity> found = level.getEntitiesOfClass(LivingEntity.class, box, filter);
        // Inside the detection radius everything in the box counts; otherwise only entities that
        // are really standing on a claimed chunk (the rectangle can cover unclaimed holes).
        if (detectionBonus > 0) return found;

        Set<ChunkPos> claimed = new HashSet<>(claimedChunks);
        List<LivingEntity> list = new ArrayList<>();
        for (LivingEntity entity : found) {
            if (claimed.contains(new ChunkPos(entity.blockPosition()))) list.add(entity);
        }
        return list;
    }

    public static List<LivingEntity> getLivingEntitiesInChunk(Level level, ChunkPos chunkPos, Predicate<LivingEntity> filter) {
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxX = chunkPos.getMaxBlockX();
        int maxZ = chunkPos.getMaxBlockZ();
        AABB box = new AABB(minX, level.getMinBuildHeight(), minZ, maxX + 1, level.getMaxBuildHeight(), maxZ + 1);
        return level.getEntitiesOfClass(LivingEntity.class, box, filter);
    }

    public static List<LivingEntity> getLivingEntitiesInArea(Level level, AABB area, Predicate<LivingEntity> filter) {
        return level.getEntitiesOfClass(LivingEntity.class, area, filter);
    }
}
