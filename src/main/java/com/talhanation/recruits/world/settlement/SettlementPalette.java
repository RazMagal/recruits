package com.talhanation.recruits.world.settlement;

import net.minecraft.core.Holder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Which blocks a settlement is built from. Picked once per faction from the biome at the
 * village centre so a taiga hold looks like spruce and a desert hold like sandstone, the
 * way vanilla villages do.
 */
public final class SettlementPalette {

    public final String name;
    /** Main wall filler. */
    public final BlockState planks;
    /** Vertical corner posts / beams. */
    public final BlockState log;
    /** Horizontal beams — a RotatedPillarBlock is rotated by the canvas when needed. */
    public final Block logBlock;
    public final Block stairs;
    public final Block slab;
    public final Block fence;
    public final Block fenceGate;
    public final Block door;
    public final Block trapdoor;
    /** Roof material (stairs/slab pair). */
    public final Block roofStairs;
    public final Block roofSlab;
    /** Masonry used for foundations, defensive works and the town hall/keep. */
    public final BlockState stone;
    public final BlockState stoneDecor;
    public final Block stoneStairs;
    public final Block stoneSlab;
    public final Block stoneWall;
    public final BlockState foundation;
    public final BlockState floor;
    public final BlockState path;
    public final BlockState window;
    public final Block crop;
    public final boolean snowy;

    private SettlementPalette(String name, Block planks, Block log, Block stairs, Block slab, Block fence, Block fenceGate,
                              Block door, Block trapdoor, Block roofStairs, Block roofSlab,
                              Block stone, Block stoneDecor, Block stoneStairs, Block stoneSlab, Block stoneWall,
                              Block foundation, Block floor, Block path, Block window, Block crop, boolean snowy) {
        this.name = name;
        this.planks = planks.defaultBlockState();
        this.log = log.defaultBlockState();
        this.logBlock = log;
        this.stairs = stairs;
        this.slab = slab;
        this.fence = fence;
        this.fenceGate = fenceGate;
        this.door = door;
        this.trapdoor = trapdoor;
        this.roofStairs = roofStairs;
        this.roofSlab = roofSlab;
        this.stone = stone.defaultBlockState();
        this.stoneDecor = stoneDecor.defaultBlockState();
        this.stoneStairs = stoneStairs;
        this.stoneSlab = stoneSlab;
        this.stoneWall = stoneWall;
        this.foundation = foundation.defaultBlockState();
        this.floor = floor.defaultBlockState();
        this.path = path.defaultBlockState();
        this.window = window.defaultBlockState();
        this.crop = crop;
        this.snowy = snowy;
    }

    public static final SettlementPalette OAK = new SettlementPalette("oak",
            Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.OAK_FENCE_GATE,
            Blocks.OAK_DOOR, Blocks.OAK_TRAPDOOR, Blocks.OAK_STAIRS, Blocks.OAK_SLAB,
            Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.COBBLESTONE_WALL,
            Blocks.COBBLESTONE, Blocks.OAK_PLANKS, Blocks.DIRT_PATH, Blocks.GLASS_PANE, Blocks.WHEAT, false);

    public static final SettlementPalette SPRUCE = new SettlementPalette("spruce",
            Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_LOG, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_FENCE_GATE,
            Blocks.SPRUCE_DOOR, Blocks.SPRUCE_TRAPDOOR, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB,
            Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.COBBLESTONE_WALL,
            Blocks.COBBLESTONE, Blocks.SPRUCE_PLANKS, Blocks.DIRT_PATH, Blocks.GLASS_PANE, Blocks.POTATOES, false);

    public static final SettlementPalette SNOWY = new SettlementPalette("snowy",
            Blocks.SPRUCE_PLANKS, Blocks.STRIPPED_SPRUCE_LOG, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_FENCE_GATE,
            Blocks.SPRUCE_DOOR, Blocks.SPRUCE_TRAPDOOR, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB,
            Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.COBBLESTONE_WALL,
            Blocks.COBBLESTONE, Blocks.SPRUCE_PLANKS, Blocks.DIRT_PATH, Blocks.GLASS_PANE, Blocks.POTATOES, true);

    public static final SettlementPalette ACACIA = new SettlementPalette("acacia",
            Blocks.ACACIA_PLANKS, Blocks.ACACIA_LOG, Blocks.ACACIA_STAIRS, Blocks.ACACIA_SLAB, Blocks.ACACIA_FENCE, Blocks.ACACIA_FENCE_GATE,
            Blocks.ACACIA_DOOR, Blocks.ACACIA_TRAPDOOR, Blocks.ACACIA_STAIRS, Blocks.ACACIA_SLAB,
            Blocks.TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.ACACIA_STAIRS, Blocks.ACACIA_SLAB, Blocks.COBBLESTONE_WALL,
            Blocks.TERRACOTTA, Blocks.ACACIA_PLANKS, Blocks.DIRT_PATH, Blocks.GLASS_PANE, Blocks.WHEAT, false);

    public static final SettlementPalette SANDSTONE = new SettlementPalette("sandstone",
            Blocks.SMOOTH_SANDSTONE, Blocks.CUT_SANDSTONE, Blocks.SANDSTONE_STAIRS, Blocks.SANDSTONE_SLAB, Blocks.JUNGLE_FENCE, Blocks.JUNGLE_FENCE_GATE,
            Blocks.JUNGLE_DOOR, Blocks.JUNGLE_TRAPDOOR, Blocks.SANDSTONE_STAIRS, Blocks.SANDSTONE_SLAB,
            Blocks.SANDSTONE, Blocks.CHISELED_SANDSTONE, Blocks.SANDSTONE_STAIRS, Blocks.SANDSTONE_SLAB, Blocks.SANDSTONE_WALL,
            Blocks.SANDSTONE, Blocks.SMOOTH_SANDSTONE, Blocks.SMOOTH_SANDSTONE_SLAB, Blocks.GLASS_PANE, Blocks.WHEAT, false);

    public static final SettlementPalette JUNGLE = new SettlementPalette("jungle",
            Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_LOG, Blocks.JUNGLE_STAIRS, Blocks.JUNGLE_SLAB, Blocks.JUNGLE_FENCE, Blocks.JUNGLE_FENCE_GATE,
            Blocks.JUNGLE_DOOR, Blocks.JUNGLE_TRAPDOOR, Blocks.JUNGLE_STAIRS, Blocks.JUNGLE_SLAB,
            Blocks.MOSSY_COBBLESTONE, Blocks.MOSSY_STONE_BRICKS, Blocks.MOSSY_STONE_BRICK_STAIRS, Blocks.MOSSY_STONE_BRICK_SLAB, Blocks.MOSSY_COBBLESTONE_WALL,
            Blocks.MOSSY_COBBLESTONE, Blocks.JUNGLE_PLANKS, Blocks.DIRT_PATH, Blocks.GLASS_PANE, Blocks.MELON_STEM, false);

    public static final SettlementPalette DARK_OAK = new SettlementPalette("dark_oak",
            Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE, Blocks.DARK_OAK_FENCE_GATE,
            Blocks.DARK_OAK_DOOR, Blocks.DARK_OAK_TRAPDOOR, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB,
            Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.COBBLESTONE_WALL,
            Blocks.COBBLESTONE, Blocks.DARK_OAK_PLANKS, Blocks.DIRT_PATH, Blocks.GLASS_PANE, Blocks.BEETROOTS, false);

    public static SettlementPalette forBiome(ServerLevel level, BlockPos pos) {
        Holder<Biome> biome = level.getBiome(pos);
        if (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS)) return SANDSTONE;
        if (biome.is(Biomes.SNOWY_PLAINS) || biome.is(Biomes.SNOWY_TAIGA) || biome.is(Biomes.SNOWY_SLOPES)
                || biome.is(Biomes.ICE_SPIKES) || biome.is(Biomes.GROVE) || biome.is(Biomes.FROZEN_PEAKS)
                || biome.is(Biomes.JAGGED_PEAKS) || biome.is(Biomes.SNOWY_BEACH)) return SNOWY;
        if (biome.is(BiomeTags.IS_TAIGA) || biome.is(Biomes.OLD_GROWTH_PINE_TAIGA) || biome.is(Biomes.OLD_GROWTH_SPRUCE_TAIGA)
                || biome.is(Biomes.WINDSWEPT_FOREST) || biome.is(Biomes.WINDSWEPT_HILLS)) return SPRUCE;
        if (biome.is(BiomeTags.IS_SAVANNA)) return ACACIA;
        if (biome.is(BiomeTags.IS_JUNGLE)) return JUNGLE;
        if (biome.is(Biomes.DARK_FOREST)) return DARK_OAK;
        return OAK;
    }

    public static SettlementPalette byName(String name) {
        return switch (name) {
            case "spruce" -> SPRUCE;
            case "snowy" -> SNOWY;
            case "acacia" -> ACACIA;
            case "sandstone" -> SANDSTONE;
            case "jungle" -> JUNGLE;
            case "dark_oak" -> DARK_OAK;
            default -> OAK;
        };
    }
}
