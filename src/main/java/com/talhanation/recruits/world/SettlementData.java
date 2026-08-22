package com.talhanation.recruits.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class SettlementData {
    private final List<SettlementStructure> structures = new ArrayList<>();
    @Nullable
    private BlockPos townHallPos;
    /** Biome palette chosen when the settlement was founded; "" = decide on first build. */
    private String palette = "";
    /** Set by the builder: the wall currently encloses the whole claim outline. */
    private boolean wallRingComplete = false;
    /** Outline length at the last build so the info command can show progress. */
    private int wallEdgesTotal = 0;
    /** How many gate sites the outline offers (0 = none needed for tier 3). */
    private int wallGatesTotal = 0;

    public List<SettlementStructure> getStructures() { return structures; }

    @Nullable
    public BlockPos getTownHallPos() { return townHallPos; }

    public void setTownHallPos(@Nullable BlockPos pos) { this.townHallPos = pos; }

    public String getPalette() { return palette; }
    public void setPalette(String palette) { this.palette = palette == null ? "" : palette; }

    public boolean isWallRingComplete() { return wallRingComplete; }
    public int getWallEdgesTotal() { return wallEdgesTotal; }
    public int getWallGatesTotal() { return wallGatesTotal; }
    public void setWallStats(int edgesTotal, int gatesTotal, boolean complete) {
        this.wallEdgesTotal = edgesTotal;
        this.wallGatesTotal = gatesTotal;
        this.wallRingComplete = complete;
    }

    public void addStructure(SettlementStructure structure) {
        structures.add(structure);
        if (structure.getType() == SettlementStructureType.TOWN_HALL) {
            townHallPos = structure.getOrigin();
        }
    }

    public boolean removeStructure(SettlementStructure structure) {
        return structures.remove(structure);
    }

    public int getCountOf(SettlementStructureType type) {
        int count = 0;
        for (SettlementStructure s : structures) {
            if (s.getType() == type) count++;
        }
        return count;
    }

    /** Buildings that count toward the configured structure cap (walls and gates do not). */
    public int getBuildingCount() {
        int count = 0;
        for (SettlementStructure s : structures) {
            if (s.getType().countsTowardStructureCap()) count++;
        }
        return count;
    }

    /**
     * Tier 0: a hamlet. Tier 1: town hall, 3 houses, 2 farms, a well. Tier 2: barracks,
     * market, a watchtower and a good stretch of wall. Tier 3: the ring closed, gated and
     * towered, with forge and stables — a real hold, ready for a keep.
     */
    public int getTier() {
        boolean hasTownHall = getCountOf(SettlementStructureType.TOWN_HALL) > 0;
        boolean hasHouses = getCountOf(SettlementStructureType.HOUSE) >= 3;
        boolean hasFarms = getCountOf(SettlementStructureType.FARM) >= 2;
        boolean hasWell = getCountOf(SettlementStructureType.WELL) >= 1;
        if (!(hasTownHall && hasHouses && hasFarms && hasWell)) return 0;

        boolean hasBarracks = getCountOf(SettlementStructureType.BARRACKS) > 0;
        boolean hasMarket = getCountOf(SettlementStructureType.MARKET) > 0;
        boolean hasWatch = getCountOf(SettlementStructureType.WATCHTOWER) >= 1;
        int walls = getCountOf(SettlementStructureType.WALL_SEGMENT) + getCountOf(SettlementStructureType.GATE);
        boolean someWalls = walls >= 8 || wallRingComplete;
        if (!(hasBarracks && hasMarket && hasWatch && someWalls)) return 1;

        boolean ring = wallRingComplete || walls >= 20;
        boolean hasGate = getCountOf(SettlementStructureType.GATE) >= Math.min(1, wallGatesTotal);
        boolean hasCorners = getCountOf(SettlementStructureType.CORNER_TOWER) >= 2;
        boolean hasForge = getCountOf(SettlementStructureType.FORGE) > 0;
        boolean hasStables = getCountOf(SettlementStructureType.STABLES) > 0;
        if (!(ring && hasGate && hasCorners && hasForge && hasStables)) return 2;

        return 3;
    }

    public int getTotalHealthBonus() {
        int total = 0;
        for (SettlementStructure s : structures) {
            total += s.getType().getHealthBonus();
        }
        return total;
    }

    public int getTotalGarrisonBonus() {
        int total = 0;
        for (SettlementStructure s : structures) {
            total += s.getType().getGarrisonBonus();
        }
        return total;
    }

    public int getTotalDetectionBonus() {
        int total = 0;
        for (SettlementStructure s : structures) {
            total += s.getType().getDetectionBonus();
        }
        return total;
    }

    public boolean canBuild(SettlementStructureType type) {
        if (type.getTier() > getTier()) return false;
        if (type.isOutline()) return true; // bounded by the claim outline, checked by the builder
        return getCountOf(type) < type.getMaxPerSettlement();
    }

    /** Priority order per tier: required structures first, then whatever has the most room to grow. */
    private static final SettlementStructureType[][] PRIORITIES = {
        { SettlementStructureType.TOWN_HALL, SettlementStructureType.HOUSE, SettlementStructureType.FARM, SettlementStructureType.WELL },
        { SettlementStructureType.BARRACKS, SettlementStructureType.WATCHTOWER, SettlementStructureType.WALL_SEGMENT, SettlementStructureType.MARKET },
        { SettlementStructureType.GATE, SettlementStructureType.CORNER_TOWER, SettlementStructureType.FORGE, SettlementStructureType.STABLES },
        { SettlementStructureType.KEEP },
    };

    /**
     * Everything worth trying this cycle, best first. The builder walks the list until one
     * placement succeeds, so a type with no valid site (walls on a finished ring, a house
     * with no free land) no longer stalls the whole settlement.
     */
    public List<SettlementStructureType> getBuildQueue() {
        int tier = getTier();
        List<SettlementStructureType> queue = new ArrayList<>();
        int maxIndex = Math.min(tier, PRIORITIES.length - 1);
        for (int t = 0; t <= maxIndex; t++) {
            // anything of this tier not yet built at all
            for (SettlementStructureType type : PRIORITIES[t]) {
                if (canBuild(type) && getCountOf(type) == 0 && !queue.contains(type)) queue.add(type);
            }
            // then by fill ratio
            List<SettlementStructureType> rest = new ArrayList<>();
            for (SettlementStructureType type : PRIORITIES[t]) {
                if (canBuild(type) && !queue.contains(type)) rest.add(type);
            }
            rest.sort((a, b) -> Double.compare(fillRatio(a), fillRatio(b)));
            queue.addAll(rest);
        }
        // walls keep growing with the claim even when everything else is saturated
        if (tier >= 1 && !queue.contains(SettlementStructureType.WALL_SEGMENT) && canBuild(SettlementStructureType.WALL_SEGMENT)) {
            queue.add(SettlementStructureType.WALL_SEGMENT);
        }
        return queue;
    }

    private double fillRatio(SettlementStructureType type) {
        if (type.isOutline()) return wallRingComplete ? 1.0 : 0.5;
        return (double) getCountOf(type) / type.getMaxPerSettlement();
    }

    @Nullable
    public SettlementStructureType getNextToBuild() {
        List<SettlementStructureType> q = getBuildQueue();
        return q.isEmpty() ? null : q.get(0);
    }

    public CompoundTag toNBT() {
        CompoundTag nbt = new CompoundTag();
        ListTag structureList = new ListTag();
        for (SettlementStructure s : structures) {
            structureList.add(s.toNBT());
        }
        nbt.put("structures", structureList);
        if (townHallPos != null) nbt.putLong("townHallPos", townHallPos.asLong());
        nbt.putString("palette", palette);
        nbt.putBoolean("wallRingComplete", wallRingComplete);
        nbt.putInt("wallEdgesTotal", wallEdgesTotal);
        nbt.putInt("wallGatesTotal", wallGatesTotal);
        return nbt;
    }

    public static SettlementData fromNBT(CompoundTag nbt) {
        SettlementData data = new SettlementData();
        if (nbt.contains("townHallPos")) {
            data.townHallPos = BlockPos.of(nbt.getLong("townHallPos"));
        }
        data.palette = nbt.getString("palette");
        data.wallRingComplete = nbt.getBoolean("wallRingComplete");
        data.wallEdgesTotal = nbt.getInt("wallEdgesTotal");
        data.wallGatesTotal = nbt.getInt("wallGatesTotal");
        ListTag structureList = nbt.getList("structures", 10);
        for (int i = 0; i < structureList.size(); i++) {
            SettlementStructure s = SettlementStructure.fromNBT(structureList.getCompound(i));
            if (s != null) data.structures.add(s);
        }
        return data;
    }
}
