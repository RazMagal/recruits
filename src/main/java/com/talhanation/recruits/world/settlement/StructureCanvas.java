package com.talhanation.recruits.world.settlement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.*;

/**
 * A structure is described in its own local coordinates (x to the right, z toward the
 * back, y up, front at z = 0 facing local NORTH) and the canvas maps that onto the world
 * with one of four rotations. Blocks are buffered and committed in one go: the site is
 * cleared of vegetation, a foundation is poured under the footprint, everything is
 * placed without neighbour updates, then a single fix-up pass asks each placed block to
 * recompute its shape so fences, panes, walls, stairs and doors connect properly.
 */
public final class StructureCanvas {

    /** Placement flags: notify clients, but skip shape updates until the whole structure is down. */
    private static final int PLACE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private final BlockPos origin;      // world min corner of the footprint, at floor level
    private final int sizeX, sizeY, sizeZ;
    private final int rotation;         // 0..3, multiples of 90° clockwise
    private final Rotation rot;
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    private final Set<BlockPos> keepTerrain = new HashSet<>();
    private BlockPos door;              // world position in front of the entrance (for roads)

    public StructureCanvas(BlockPos origin, int sizeX, int sizeY, int sizeZ, int rotation) {
        this.origin = origin;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.rotation = ((rotation % 4) + 4) % 4;
        this.rot = Rotation.values()[this.rotation];
    }

    public int sizeX() { return sizeX; }
    public int sizeY() { return sizeY; }
    public int sizeZ() { return sizeZ; }
    public int rotation() { return rotation; }
    public BlockPos origin() { return origin; }
    public Rotation rot() { return rot; }

    /** Rotation index that turns local NORTH (the front) into the given world direction. */
    public static int rotationFacing(Direction worldFront) {
        return switch (worldFront) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    /** World footprint width/depth after rotation. */
    public int worldSizeX() { return (rotation % 2 == 0) ? sizeX : sizeZ; }
    public int worldSizeZ() { return (rotation % 2 == 0) ? sizeZ : sizeX; }

    public BlockPos toWorld(int lx, int ly, int lz) {
        int wx, wz;
        switch (rotation) {
            case 1 -> { wx = sizeZ - 1 - lz; wz = lx; }
            case 2 -> { wx = sizeX - 1 - lx; wz = sizeZ - 1 - lz; }
            case 3 -> { wx = lz; wz = sizeX - 1 - lx; }
            default -> { wx = lx; wz = lz; }
        }
        return origin.offset(wx, ly, wz);
    }

    public Direction toWorld(Direction local) {
        return rot.rotate(local);
    }

    // ---- drawing -----------------------------------------------------------------

    public void set(int lx, int ly, int lz, BlockState state) {
        blocks.put(toWorld(lx, ly, lz), state.rotate(rot));
    }

    public void set(int lx, int ly, int lz, Block block) {
        set(lx, ly, lz, block.defaultBlockState());
    }

    public void air(int lx, int ly, int lz) {
        set(lx, ly, lz, Blocks.AIR.defaultBlockState());
    }

    /** Leave whatever the terrain has at this local column/height (used for open yards). */
    public void keep(int lx, int ly, int lz) {
        keepTerrain.add(toWorld(lx, ly, lz));
    }

    public void fill(int x1, int y1, int z1, int x2, int y2, int z2, BlockState state) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++)
                    set(x, y, z, state);
    }

    public void fill(int x1, int y1, int z1, int x2, int y2, int z2, Block block) {
        fill(x1, y1, z1, x2, y2, z2, block.defaultBlockState());
    }

    /** Box with walls only (hollow inside, no top/bottom). */
    public void walls(int x1, int y1, int z1, int x2, int y2, int z2, BlockState state) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                boolean edge = x == Math.min(x1, x2) || x == Math.max(x1, x2) || z == Math.min(z1, z2) || z == Math.max(z1, z2);
                if (!edge) continue;
                for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) set(x, y, z, state);
            }
    }

    public void column(int lx, int y1, int lz, int y2, BlockState state) {
        for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) set(lx, y, lz, state);
    }

    public void column(int lx, int y1, int lz, int y2, Block block) {
        column(lx, y1, lz, y2, block.defaultBlockState());
    }

    public boolean has(int lx, int ly, int lz) {
        return blocks.containsKey(toWorld(lx, ly, lz));
    }

    public void setDoorFront(int lx, int lz) {
        this.door = toWorld(lx, 0, lz);
    }

    public BlockPos doorFront() { return door; }

    // ---- committing --------------------------------------------------------------

    /**
     * Heightmap-based "ground" that ignores grass, flowers and leaves so buildings sit on
     * the soil, not on a bush.
     *
     * <p><b>THE VOID-PIT BUG.</b> This used to call {@code level.getHeight(...)}, and
     * {@link net.minecraft.world.level.Level#getHeight} answers a flat
     * {@code getMinBuildHeight()} for any column whose chunk is <i>not currently loaded</i> —
     * it tests {@code hasChunk()} and never loads one. The settlement AI builds towns wherever
     * a faction lives, which is almost always far from every player, so most probes hit that
     * branch: on a superflat the heightmap said -64 instead of -60, the walk below then found
     * void air (which is {@code REPLACEABLE}, hence "soft cover") and burned its whole 8-step
     * guard, and the answer came back -72. Callers put the floor at -73, and {@link #commit}
     * cleared "terrain" from there upwards — taking the bedrock shell at -64 and the dirt and
     * grass above it with it. The result was a void pit that killed everything that walked in,
     * and it was self-propagating: the all-air column it left behind made the next probe give
     * -72 again even once the chunk WAS loaded.</p>
     *
     * <p>So: force the chunk in (the commit pass writes to it moments later anyway, which loads
     * it regardless), stop at bedrock, and never answer below {@code minBuildHeight + 1}.</p>
     */
    public static int groundY(ServerLevel level, int x, int z) {
        int worldFloor = level.getMinBuildHeight();
        LevelChunk chunk = level.getChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        int surface = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        int y = Math.max(surface, worldFloor + 1);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y - 1, z);
        // MOTION_BLOCKING counts fluids; step down through water so docks etc. sit on the bed
        int guard = 0;
        while (guard++ < 8 && p.getY() > worldFloor) {
            BlockState cur = level.getBlockState(p);
            if (cur.is(Blocks.BEDROCK)) break;              // the world floor: there is no "below"
            if (!cur.liquid() && !isSoftCover(cur)) break;  // solid ground found
            p.move(0, -1, 0);
        }
        return Math.max(p.getY() + 1, worldFloor + 1);
    }

    private static boolean isSoftCover(BlockState s) {
        return s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(BlockTags.REPLACEABLE)
                || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || s.is(Blocks.SNOW)
                || s.is(BlockTags.CROPS);
    }

    /** True for blocks that natural terrain is made of — anything else is "built" and blocks a site. */
    public static boolean isNatural(BlockState s) {
        if (s.isAir()) return true;
        return s.is(BlockTags.DIRT) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.SAND)
                || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(BlockTags.REPLACEABLE)
                || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || s.is(BlockTags.SNOW)
                || s.is(BlockTags.ICE) || s.is(BlockTags.TERRACOTTA) || s.is(BlockTags.STONE_ORE_REPLACEABLES)
                || s.is(BlockTags.CROPS) || s.is(BlockTags.CAVE_VINES)
                || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.WATER) || s.is(Blocks.SNOW_BLOCK)
                || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.MOSS_CARPET) || s.is(Blocks.PUMPKIN) || s.is(Blocks.MELON)
                || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.CACTUS) || s.is(Blocks.BAMBOO) || s.is(Blocks.VINE)
                || s.is(Blocks.LILY_PAD) || s.is(Blocks.SEAGRASS) || s.is(Blocks.TALL_SEAGRASS) || s.is(Blocks.KELP)
                || s.is(Blocks.KELP_PLANT) || s.is(Blocks.COBWEB) || s.is(Blocks.MUD) || s.is(Blocks.PACKED_MUD)
                || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.BEDROCK)
                || s.is(Blocks.CALCITE) || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(Blocks.POINTED_DRIPSTONE)
                || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.OBSIDIAN);
    }

    /** Hard blocks found below ground level that a foundation may rest on. */
    private static boolean isSolidGround(BlockState s) {
        return !s.isAir() && !s.liquid() && !s.is(BlockTags.REPLACEABLE) && !s.is(BlockTags.LEAVES)
                && !s.is(BlockTags.FLOWERS) && !s.is(BlockTags.SAPLINGS) && !s.is(BlockTags.LOGS)
                && !s.is(Blocks.SNOW) && s.isSolid();
    }

    /**
     * Write everything to the world. {@code foundation} fills the ground under the
     * footprint; {@code clearAbove} wipes vegetation/terrain above the floor up to the
     * structure height (false for things like walls that hug the terrain).
     */
    public void commit(ServerLevel level, BlockState foundation, boolean clearAbove, boolean pourFoundation) {
        int floorY = origin.getY();
        // Nothing this pass does may reach below the world floor, and BEDROCK is never touched:
        // clearing it opened a hole straight into the void that swallowed villagers (and once a
        // whole siege force), and left an all-air column that poisoned the next groundY() probe.
        int worldFloor = level.getMinBuildHeight();
        int wsx = worldSizeX(), wsz = worldSizeZ();

        if (clearAbove || pourFoundation) {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int dx = 0; dx < wsx; dx++) {
                for (int dz = 0; dz < wsz; dz++) {
                    int x = origin.getX() + dx, z = origin.getZ() + dz;
                    if (clearAbove) {
                        for (int y = Math.max(floorY, worldFloor); y <= floorY + sizeY + 1; y++) {
                            p.set(x, y, z);
                            if (keepTerrain.contains(p) || blocks.containsKey(p)) continue;
                            BlockState cur = level.getBlockState(p);
                            if (cur.is(Blocks.BEDROCK)) continue;
                            if (!cur.isAir() && isNatural(cur) && !cur.is(BlockTags.BASE_STONE_OVERWORLD)
                                    && !cur.is(BlockTags.DIRT) && !cur.is(BlockTags.SAND) && !cur.is(Blocks.GRAVEL)) {
                                level.setBlock(p, Blocks.AIR.defaultBlockState(), PLACE_FLAGS);
                            } else if (!cur.isAir() && y > floorY && (cur.is(BlockTags.DIRT) || cur.is(BlockTags.SAND)
                                    || cur.is(BlockTags.BASE_STONE_OVERWORLD) || cur.is(Blocks.GRAVEL))) {
                                // a small rise inside the footprint: cut it down to floor level
                                level.setBlock(p, Blocks.AIR.defaultBlockState(), PLACE_FLAGS);
                            }
                        }
                    }
                    if (pourFoundation) {
                        // from one below the floor downwards until we hit solid ground (max 8 deep)
                        for (int y = floorY - 1; y >= floorY - 8 && y >= worldFloor; y--) {
                            p.set(x, y, z);
                            BlockState cur = level.getBlockState(p);
                            if (cur.is(Blocks.BEDROCK) || isSolidGround(cur)) break;
                            level.setBlock(p, foundation, PLACE_FLAGS);
                        }
                    }
                }
            }
        }

        for (Map.Entry<BlockPos, BlockState> e : blocks.entrySet()) {
            level.setBlock(e.getKey(), e.getValue(), PLACE_FLAGS);
        }

        // Shape fix-up: fences, panes, walls, stairs, doors, chests… ask each block to
        // recompute itself against its (now final) neighbours.
        for (BlockPos pos : blocks.keySet()) {
            BlockState cur = level.getBlockState(pos);
            BlockState updated = Block.updateFromNeighbourShapes(cur, level, pos);
            if (updated != cur) {
                level.setBlock(pos, updated, PLACE_FLAGS);
            }
        }
        // Also the ring of terrain blocks touching the footprint (fence lines that continue, grass under slabs…)
        for (BlockPos pos : blocks.keySet()) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = pos.relative(d);
                if (blocks.containsKey(n)) continue;
                BlockState cur = level.getBlockState(n);
                if (cur.isAir()) continue;
                BlockState updated = Block.updateFromNeighbourShapes(cur, level, n);
                if (updated != cur) level.setBlock(n, updated, PLACE_FLAGS);
            }
        }
    }

    public int placedCount() { return blocks.size(); }
}
