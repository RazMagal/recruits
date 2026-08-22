package com.talhanation.recruits.world;

/**
 * Everything an NPC settlement can build. Sizes are the local footprint the generator in
 * {@code SettlementGenerators} draws (x, y, z) — keep them in sync. {@code tier} is the
 * settlement tier required before the type is considered; {@code maxPerSettlement} caps
 * how many are built (walls/gates are bounded by the claim outline instead).
 */
public enum SettlementStructureType {
    TOWN_HALL(0, 1, 200, 0, 0, "town_hall/town_hall_1", 11, 11, 13),
    HOUSE(0, 10, 20, 0, 0, "house/house_1", 7, 8, 9),
    FARM(0, 6, 10, 0, 0, "farm/farm_1", 9, 3, 9),
    WELL(0, 1, 10, 0, 0, "well/well_1", 5, 5, 5),
    BARRACKS(1, 2, 60, 5, 0, "barracks/barracks_1", 11, 10, 13),
    MARKET(1, 1, 30, 0, 0, "market/market_1", 11, 5, 11),
    WALL_SEGMENT(1, 64, 15, 0, 0, "wall/wall_segment", 16, 10, 1),
    WATCHTOWER(1, 4, 50, 1, 32, "watchtower/watchtower_1", 5, 11, 5),
    GATE(2, 4, 80, 0, 0, "gate/gate_1", 16, 10, 1),
    CORNER_TOWER(2, 4, 70, 1, 48, "corner_tower/corner_tower_1", 5, 13, 5),
    FORGE(2, 1, 30, 2, 0, "forge/forge_1", 9, 8, 9),
    STABLES(2, 1, 30, 3, 0, "stables/stables_1", 13, 6, 9),
    KEEP(3, 1, 300, 6, 16, "keep/keep_1", 13, 15, 13);

    private final int tier;
    private final int maxPerSettlement;
    private final int healthBonus;
    private final int garrisonBonus;
    private final int detectionBonus;
    private final String templatePath;
    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;

    SettlementStructureType(int tier, int maxPerSettlement, int healthBonus, int garrisonBonus, int detectionBonus, String templatePath, int sizeX, int sizeY, int sizeZ) {
        this.tier = tier;
        this.maxPerSettlement = maxPerSettlement;
        this.healthBonus = healthBonus;
        this.garrisonBonus = garrisonBonus;
        this.detectionBonus = detectionBonus;
        this.templatePath = templatePath;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
    }

    public int getTier() { return tier; }
    public int getMaxPerSettlement() { return maxPerSettlement; }
    public int getHealthBonus() { return healthBonus; }
    public int getGarrisonBonus() { return garrisonBonus; }
    public int getDetectionBonus() { return detectionBonus; }
    public String getTemplatePath() { return templatePath; }
    public int getSizeX() { return sizeX; }
    public int getSizeY() { return sizeY; }
    public int getSizeZ() { return sizeZ; }

    /** Built on the claim outline (walls, gates) or against it (towers). */
    public boolean isPerimeter() {
        return this == WALL_SEGMENT || this == WATCHTOWER || this == GATE || this == CORNER_TOWER;
    }

    /** Lies on the claim outline itself and is bounded by it rather than by maxPerSettlement. */
    public boolean isOutline() {
        return this == WALL_SEGMENT || this == GATE;
    }

    public boolean isCore() {
        return !isPerimeter();
    }

    /** A tower is a "proper" building; a wall segment is a piece of one. Used for structure caps. */
    public boolean countsTowardStructureCap() {
        return !isOutline();
    }
}
