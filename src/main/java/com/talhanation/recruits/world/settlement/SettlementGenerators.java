package com.talhanation.recruits.world.settlement;

import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;

/**
 * Procedural blueprints for every settlement structure. Each generator draws into a
 * {@link StructureCanvas} in local coordinates: x grows to the right, z toward the back,
 * the entrance is on the z = 0 face (local NORTH). The canvas rotates the result.
 *
 * Dimensions here must match {@code SettlementStructureType} (sizeX/sizeY/sizeZ).
 */
public final class SettlementGenerators {

    private SettlementGenerators() {}

    // ---- helpers -------------------------------------------------------------------

    private static BlockState stairs(Block block, Direction facing) {
        return block.defaultBlockState().setValue(StairBlock.FACING, facing);
    }

    private static BlockState stairsTop(Block block, Direction facing) {
        return block.defaultBlockState().setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, Half.TOP);
    }

    private static BlockState slab(Block block) {
        return block.defaultBlockState();
    }

    private static BlockState slabTop(Block block) {
        return block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
    }

    private static BlockState logX(Block log) {
        return log.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
    }

    private static BlockState logZ(Block log) {
        return log.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
    }

    private static BlockState wallTorch(Direction facing) {
        return Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, facing);
    }

    private static BlockState lantern(boolean hanging) {
        return Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, hanging);
    }

    private static BlockState crop(Block block, RandomSource random) {
        BlockState s = block.defaultBlockState();
        if (block instanceof CropBlock cb) {
            int max = cb.getMaxAge();
            return cb.getStateForAge(random.nextInt(max + 1));
        }
        if (block instanceof StemBlock) {
            return s.setValue(StemBlock.AGE, random.nextInt(8));
        }
        return s;
    }

    /** A door: bottom at y, top at y+1, hinge chosen so the pair reads as one double door. */
    private static void door(StructureCanvas c, int x, int y, int z, Block door, Direction facing, boolean rightHinge) {
        BlockState lower = door.defaultBlockState().setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(DoorBlock.HINGE, rightHinge ? DoorHingeSide.RIGHT : DoorHingeSide.LEFT);
        c.set(x, y, z, lower);
        c.set(x, y + 1, z, lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    private static void bed(StructureCanvas c, int x, int y, int z, Direction headDir, Block bed) {
        BlockState foot = bed.defaultBlockState().setValue(BedBlock.FACING, headDir).setValue(BedBlock.PART, BedPart.FOOT);
        c.set(x, y, z, foot);
        c.set(x + headDir.getStepX(), y, z + headDir.getStepZ(), foot.setValue(BedBlock.PART, BedPart.HEAD));
    }

    private static Block randomBed(RandomSource r) {
        Block[] beds = { Blocks.RED_BED, Blocks.WHITE_BED, Blocks.BLUE_BED, Blocks.GREEN_BED, Blocks.BROWN_BED, Blocks.YELLOW_BED, Blocks.LIGHT_GRAY_BED };
        return beds[r.nextInt(beds.length)];
    }

    /**
     * Gabled roof over the box [x1..x2] × [z1..z2] whose wall tops are at {@code y}, ridge
     * running along z. Overhangs by one block front/back when {@code overhang}.
     */
    private static void gableRoof(StructureCanvas c, int x1, int x2, int z1, int z2, int y, SettlementPalette p, boolean overhang) {
        gableRoof(c, x1, x2, z1, z2, y, p, overhang, p.roofStairs, p.roofSlab);
    }

    private static void gableRoof(StructureCanvas c, int x1, int x2, int z1, int z2, int y, SettlementPalette p, boolean overhang,
                                  Block roofStairs, Block roofSlab) {
        int zs = overhang ? z1 - 1 : z1;
        int ze = overhang ? z2 + 1 : z2;
        int left = x1, right = x2, level = y;
        while (left <= right) {
            for (int z = zs; z <= ze; z++) {
                boolean gable = z == z1 || z == z2;
                if (left == right) {
                    c.set(left, level, z, slab(roofSlab));
                } else {
                    c.set(left, level, z, stairs(roofStairs, Direction.EAST));
                    c.set(right, level, z, stairs(roofStairs, Direction.WEST));
                    // close the gable ends and give the attic a ceiling on the first row
                    if (gable || level == y) {
                        for (int x = left + 1; x < right; x++) c.set(x, level, z, p.planks);
                    }
                }
            }
            left++;
            right--;
            level++;
        }
    }

    /** Timber-framed walls: log posts at the corners, planks between, optional window row. */
    private static void frameWalls(StructureCanvas c, int x1, int z1, int x2, int z2, int y1, int y2, SettlementPalette p, int windowY) {
        c.walls(x1, y1, z1, x2, y2, z2, p.planks);
        c.column(x1, y1, z1, y2, p.log);
        c.column(x2, y1, z1, y2, p.log);
        c.column(x1, y1, z2, y2, p.log);
        c.column(x2, y1, z2, y2, p.log);
        if (windowY > 0) {
            for (int x = x1 + 2; x <= x2 - 2; x += 2) {
                c.set(x, windowY, z1, p.window);
                c.set(x, windowY, z2, p.window);
            }
            for (int z = z1 + 2; z <= z2 - 2; z += 2) {
                c.set(x1, windowY, z, p.window);
                c.set(x2, windowY, z, p.window);
            }
        }
    }

    // ---- HOUSE 7 x 8 x 9 -----------------------------------------------------------

    public static void house(StructureCanvas c, SettlementPalette p, RandomSource r) {
        // body x 0..6, z 1..7 ; z 0 and z 8 are the roof overhang / doorstep
        c.fill(0, 0, 1, 6, 0, 7, p.floor);
        c.fill(0, 0, 0, 6, 0, 0, p.path);
        frameWalls(c, 0, 1, 6, 7, 1, 3, p, 2);
        // door in the front wall
        c.air(3, 1, 1); c.air(3, 2, 1);
        door(c, 3, 1, 1, p.door, Direction.NORTH, false);
        c.set(3, 0, 0, p.path);
        c.setDoorFront(3, 0);
        // lights flanking the door, attached to the front wall
        c.set(2, 2, 0, wallTorch(Direction.NORTH));
        c.set(4, 2, 0, wallTorch(Direction.NORTH));
        // roof: mostly timber, every third house or so in stone
        if (r.nextInt(3) == 0) gableRoof(c, 0, 6, 1, 7, 4, p, true, p.stoneStairs, p.stoneSlab);
        else gableRoof(c, 0, 6, 1, 7, 4, p, true);
        // interior
        bed(c, 1, 1, 5, Direction.SOUTH, randomBed(r));
        c.set(5, 1, 6, Blocks.CRAFTING_TABLE);
        c.set(5, 1, 2, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST));
        c.set(1, 1, 2, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP));
        c.set(3, 3, 4, lantern(true));
        if (r.nextBoolean()) {
            c.set(5, 1, 4, p.fence);
            c.set(5, 2, 4, Blocks.POTTED_POPPY);
        }
        if (p.snowy) {
            // snow on the roof ridge reads nicely and costs nothing
            c.set(3, 8, 4, Blocks.SNOW);
        }
    }

    // ---- FARM 9 x 3 x 9 ------------------------------------------------------------

    public static void farm(StructureCanvas c, SettlementPalette p, RandomSource r) {
        // log frame ring at ground level, farmland inside, water channel down the middle
        for (int x = 0; x <= 8; x++) {
            c.set(x, 0, 0, logX(p.logBlock));
            c.set(x, 0, 8, logX(p.logBlock));
        }
        for (int z = 1; z <= 7; z++) {
            c.set(0, 0, z, logZ(p.logBlock));
            c.set(8, 0, z, logZ(p.logBlock));
        }
        BlockState farmland = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
        for (int x = 1; x <= 7; x++) {
            for (int z = 1; z <= 7; z++) {
                if (x == 4) {
                    c.set(x, 0, z, Blocks.WATER);
                } else {
                    c.set(x, 0, z, farmland);
                    c.set(x, 1, z, crop(p.crop, r));
                }
            }
        }
        // the channel is only one deep, keep it from spilling: water above a solid base
        // lantern posts on the corners
        for (int[] corner : new int[][] { {0, 0}, {8, 0}, {0, 8}, {8, 8} }) {
            c.set(corner[0], 1, corner[1], p.fence);
            c.set(corner[0], 2, corner[1], lantern(false));
        }
        c.set(0, 1, 4, Blocks.COMPOSTER);
        c.setDoorFront(4, 0);
    }

    // ---- WELL 5 x 5 x 5 ------------------------------------------------------------

    public static void well(StructureCanvas c, SettlementPalette p, RandomSource r) {
        c.fill(0, 0, 0, 4, 0, 4, p.path);
        c.fill(1, 0, 1, 3, 1, 3, p.stone);
        c.set(2, 0, 2, Blocks.WATER);
        c.set(2, 1, 2, Blocks.WATER);
        c.air(2, 2, 2);
        // posts and a little roof
        for (int[] corner : new int[][] { {1, 1}, {3, 1}, {1, 3}, {3, 3} }) {
            c.column(corner[0], 2, corner[1], 3, p.fence);
        }
        c.fill(1, 4, 1, 3, 4, 3, slab(p.roofSlab));
        c.set(2, 4, 2, p.planks);
        c.set(2, 3, 2, lantern(true));
        c.setDoorFront(2, 0);
    }

    // ---- TOWN HALL 11 x 9 x 13 -----------------------------------------------------

    public static void townHall(StructureCanvas c, SettlementPalette p, RandomSource r) {
        // stone plinth, timber hall above, porch with the bell in front
        c.fill(0, 0, 2, 10, 0, 11, p.stone);
        c.fill(1, 0, 3, 9, 0, 10, p.floor);
        c.fill(0, 0, 0, 10, 0, 1, p.path);
        frameWalls(c, 0, 2, 10, 11, 1, 4, p, 2);
        c.walls(0, 1, 2, 10, 1, 11, p.stoneDecor); // stone base course
        // grand double door
        c.air(4, 1, 2); c.air(4, 2, 2); c.air(5, 1, 2); c.air(5, 2, 2);
        c.fill(4, 3, 2, 5, 3, 2, p.planks);
        door(c, 4, 1, 2, p.door, Direction.NORTH, false);
        door(c, 5, 1, 2, p.door, Direction.NORTH, true);
        c.set(3, 2, 1, wallTorch(Direction.NORTH));
        c.set(6, 2, 1, wallTorch(Direction.NORTH));
        c.setDoorFront(5, 0);
        // bell on a post beside the entrance
        c.column(8, 1, 0, 3, p.fence);
        c.set(8, 4, 0, p.planks);
        c.set(7, 4, 0, p.planks);
        c.set(7, 3, 0, Blocks.BELL.defaultBlockState().setValue(BellBlock.ATTACHMENT, BellAttachType.CEILING));
        // roof
        gableRoof(c, 0, 10, 2, 11, 5, p, true);
        // interior: carpet aisle, lectern, seats, banners, chests
        for (int z = 4; z <= 9; z++) {
            c.set(5, 1, z, Blocks.RED_CARPET);
            c.set(4, 1, z, Blocks.RED_CARPET);
        }
        c.set(5, 1, 10, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.NORTH));
        c.set(4, 1, 10, stairs(p.stairs, Direction.NORTH));
        c.set(3, 1, 10, stairs(p.stairs, Direction.NORTH));
        c.set(6, 1, 10, stairs(p.stairs, Direction.NORTH));
        for (int z = 5; z <= 8; z += 3) {
            c.set(1, 1, z, stairs(p.stairs, Direction.EAST));
            c.set(9, 1, z, stairs(p.stairs, Direction.WEST));
        }
        c.set(1, 1, 3, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        c.set(9, 1, 3, Blocks.BOOKSHELF);
        c.set(9, 2, 3, Blocks.BOOKSHELF);
        c.set(3, 4, 6, lantern(true));
        c.set(7, 4, 6, lantern(true));
        c.set(5, 4, 9, lantern(true));
        c.set(2, 3, 11, Blocks.WHITE_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        c.set(8, 3, 11, Blocks.WHITE_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
    }

    // ---- BARRACKS 11 x 8 x 13 ------------------------------------------------------

    public static void barracks(StructureCanvas c, SettlementPalette p, RandomSource r) {
        // training yard z 0..3 in front, hall z 4..12
        c.fill(0, 0, 0, 10, 0, 3, p.path);
        c.fill(0, 0, 4, 10, 0, 12, p.floor);
        // yard fence with a gate on the front
        for (int x = 0; x <= 10; x++) { c.set(x, 1, 0, p.fence); }
        for (int z = 1; z <= 3; z++) { c.set(0, 1, z, p.fence); c.set(10, 1, z, p.fence); }
        c.set(5, 1, 0, p.fenceGate.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.NORTH));
        c.setDoorFront(5, 0);
        // targets and a hay dummy
        c.set(2, 1, 2, Blocks.HAY_BLOCK);
        c.set(2, 2, 2, Blocks.CARVED_PUMPKIN.defaultBlockState().setValue(CarvedPumpkinBlock.FACING, Direction.NORTH));
        c.set(8, 1, 2, p.fence);
        c.set(8, 2, 2, Blocks.TARGET);
        c.set(0, 2, 0, lantern(false));
        c.set(10, 2, 0, lantern(false));
        // hall
        frameWalls(c, 0, 4, 10, 12, 1, 3, p, 2);
        c.walls(0, 1, 4, 10, 1, 12, p.stone);
        c.air(5, 1, 4); c.air(5, 2, 4);
        door(c, 5, 1, 4, p.door, Direction.NORTH, false);
        c.set(4, 2, 3, wallTorch(Direction.NORTH));
        c.set(6, 2, 3, wallTorch(Direction.NORTH));
        gableRoof(c, 0, 10, 4, 12, 4, p, true);
        // bunks along both walls, footlockers, weapon racks
        Block bed = Blocks.WHITE_BED;
        for (int z = 6; z <= 10; z += 2) {
            bed(c, 1, 1, z, Direction.SOUTH, bed);
            bed(c, 9, 1, z, Direction.SOUTH, bed);
        }
        c.set(1, 1, 5, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        c.set(9, 1, 5, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        c.set(5, 1, 12, Blocks.SMITHING_TABLE);
        c.set(4, 1, 12, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP));
        c.set(6, 1, 12, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP));
        c.set(3, 3, 8, lantern(true));
        c.set(7, 3, 8, lantern(true));
        c.set(5, 3, 11, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
    }

    // ---- MARKET 11 x 5 x 11 --------------------------------------------------------

    public static void market(StructureCanvas c, SettlementPalette p, RandomSource r) {
        c.fill(0, 0, 0, 10, 0, 10, p.path);
        Block[] awnings = { Blocks.RED_WOOL, Blocks.WHITE_WOOL, Blocks.YELLOW_WOOL, Blocks.LIME_WOOL, Blocks.LIGHT_BLUE_WOOL, Blocks.ORANGE_WOOL };
        int[][] stalls = { {0, 0}, {8, 0}, {0, 8}, {8, 8} };
        int i = 0;
        for (int[] s : stalls) {
            int sx = s[0], sz = s[1];
            Block a = awnings[(r.nextInt(awnings.length) + i++) % awnings.length];
            Block b = awnings[(r.nextInt(awnings.length) + i) % awnings.length];
            // posts
            c.column(sx, 1, sz, 3, p.fence);
            c.column(sx + 2, 1, sz, 3, p.fence);
            c.column(sx, 1, sz + 2, 3, p.fence);
            c.column(sx + 2, 1, sz + 2, 3, p.fence);
            // striped awning
            for (int x = 0; x <= 2; x++)
                for (int z = 0; z <= 2; z++)
                    c.set(sx + x, 4, sz + z, ((x + z) % 2 == 0 ? a : b));
            // counter: barrel + a crate of goods
            c.set(sx + 1, 1, sz + 1, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP));
            c.set(sx + 1, 2, sz + 1, r.nextBoolean() ? Blocks.HAY_BLOCK.defaultBlockState() : slab(p.slab));
            c.set(sx + 1, 1, sz + (sz == 0 ? 2 : 0), p.fence);
            c.set(sx + 1, 2, sz + (sz == 0 ? 2 : 0), Blocks.OAK_PRESSURE_PLATE);
        }
        // centre: lantern post and a little fountain
        c.fill(4, 0, 4, 6, 0, 6, p.stone);
        c.set(5, 0, 5, Blocks.WATER);
        c.set(5, 1, 5, p.stoneWall);
        c.set(5, 2, 5, lantern(false));
        c.setDoorFront(5, 0);
    }

    // ---- FORGE 9 x 7 x 9 -----------------------------------------------------------

    public static void forge(StructureCanvas c, SettlementPalette p, RandomSource r) {
        c.fill(0, 0, 0, 8, 0, 8, p.stone);
        c.fill(0, 0, 0, 8, 0, 1, p.path);
        // stone workshop, open across most of the front
        c.walls(0, 1, 2, 8, 3, 8, p.stoneDecor);
        c.fill(2, 1, 2, 6, 3, 2, Blocks.AIR);        // wide opening
        c.set(2, 3, 2, p.stoneDecor); c.set(6, 3, 2, p.stoneDecor);
        c.fill(3, 3, 2, 5, 3, 2, p.stoneDecor);
        c.column(0, 1, 2, 4, p.log); c.column(8, 1, 2, 4, p.log);
        c.column(0, 1, 8, 4, p.log); c.column(8, 1, 8, 4, p.log);
        c.set(2, 2, 5, p.window); c.set(0, 2, 5, p.window); c.set(8, 2, 5, p.window);
        c.setDoorFront(4, 0);
        // flat slab roof with a raised skylight and chimney
        c.fill(0, 4, 2, 8, 4, 8, p.planks);
        c.fill(0, 5, 2, 8, 5, 8, slab(p.roofSlab));
        c.column(7, 4, 7, 6, p.stoneDecor);
        c.set(7, 4, 7, p.stoneDecor);
        c.set(7, 7, 7, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true).setValue(CampfireBlock.SIGNAL_FIRE, true));
        c.set(7, 6, 7, Blocks.HAY_BLOCK);
        // equipment
        c.set(4, 1, 7, Blocks.BLAST_FURNACE.defaultBlockState().setValue(BlastFurnaceBlock.FACING, Direction.NORTH));
        c.set(3, 1, 7, Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.NORTH));
        c.set(5, 1, 7, Blocks.SMITHING_TABLE);
        c.set(1, 1, 4, Blocks.ANVIL.defaultBlockState().setValue(AnvilBlock.FACING, Direction.NORTH));
        c.set(7, 1, 4, Blocks.GRINDSTONE.defaultBlockState().setValue(GrindstoneBlock.FACING, Direction.WEST));
        c.set(1, 1, 6, Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3));
        c.set(7, 1, 6, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST));
        c.set(4, 3, 5, lantern(true));
        c.set(1, 2, 3, wallTorch(Direction.EAST));
    }

    // ---- STABLES 13 x 6 x 9 --------------------------------------------------------

    public static void stables(StructureCanvas c, SettlementPalette p, RandomSource r) {
        c.fill(0, 0, 0, 12, 0, 8, p.path);
        c.fill(1, 0, 2, 11, 0, 7, Blocks.COARSE_DIRT);
        // open-sided shed: posts, slab roof
        for (int x = 0; x <= 12; x += 4) {
            c.column(x, 1, 2, 3, p.log);
            c.column(x, 1, 8, 3, p.log);
        }
        c.fill(0, 4, 1, 12, 4, 8, slab(p.roofSlab));
        c.fill(0, 4, 4, 12, 4, 6, p.planks);
        c.fill(1, 5, 4, 11, 5, 6, slab(p.roofSlab));
        // back wall and stall partitions
        c.fill(0, 1, 8, 12, 3, 8, p.planks);
        for (int x = 4; x <= 8; x += 4) {
            c.fill(x, 1, 3, x, 2, 7, p.fence);
        }
        // front fence line with gates into each stall
        for (int x = 0; x <= 12; x++) c.set(x, 1, 2, p.fence);
        for (int x = 2; x <= 10; x += 4) {
            c.set(x, 1, 2, p.fenceGate.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.NORTH));
        }
        c.setDoorFront(6, 0);
        // feed and water
        for (int x = 1; x <= 9; x += 4) {
            c.set(x, 1, 7, Blocks.HAY_BLOCK);
            c.set(x + 2, 1, 7, Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3));
        }
        c.set(2, 3, 5, lantern(true));
        c.set(6, 3, 5, lantern(true));
        c.set(10, 3, 5, lantern(true));
        c.set(11, 1, 3, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST));
        c.set(12, 2, 2, lantern(false));
        c.set(0, 2, 2, lantern(false));
    }

    // ---- WATCHTOWER 5 x 11 x 5  /  CORNER TOWER 5 x 13 x 5 -------------------------

    public static void watchtower(StructureCanvas c, SettlementPalette p, RandomSource r) {
        tower(c, p, 7, false);
    }

    public static void cornerTower(StructureCanvas c, SettlementPalette p, RandomSource r) {
        tower(c, p, 9, true);
    }

    /** Square stone tower: hollow shaft with a ladder, arrow slits, platform and battlements. */
    private static void tower(StructureCanvas c, SettlementPalette p, int platformY, boolean decor) {
        BlockState stone = decor ? p.stoneDecor : p.stone;
        c.fill(0, 0, 0, 4, 0, 4, p.stone);
        c.fill(1, 1, 1, 3, platformY - 1, 3, Blocks.AIR);   // hollow shaft (also clears wall stones when built on a wall)
        c.walls(0, 1, 0, 4, platformY - 1, 4, stone);
        // corner accents
        for (int[] k : new int[][] { {0, 0}, {4, 0}, {0, 4}, {4, 4} }) {
            c.column(k[0], 1, k[1], platformY - 1, p.stoneDecor);
        }
        // entrance on the front
        c.air(2, 1, 0); c.air(2, 2, 0);
        door(c, 2, 1, 0, p.door, Direction.NORTH, false);
        c.setDoorFront(2, 0);
        // arrow slits on every face at two heights
        for (int y = 4; y < platformY - 1; y += 3) {
            c.air(2, y, 0); c.air(2, y, 4); c.air(0, y, 2); c.air(4, y, 2);
        }
        // ladder up the back wall
        for (int y = 1; y <= platformY; y++) {
            c.set(2, y, 3, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
        }
        // platform with a hatch, battlements around it
        c.fill(0, platformY, 0, 4, platformY, 4, p.planks);
        c.set(2, platformY, 3, Blocks.AIR);
        c.set(2, platformY, 3, p.trapdoor.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.SOUTH)
                .setValue(TrapDoorBlock.HALF, Half.TOP).setValue(TrapDoorBlock.OPEN, true));
        for (int i = 0; i <= 4; i++) {
            boolean merlon = i % 2 == 0;
            BlockState top = merlon ? stone : p.stoneWall.defaultBlockState();
            c.set(i, platformY + 1, 0, top);
            c.set(i, platformY + 1, 4, top);
            c.set(0, platformY + 1, i, top);
            c.set(4, platformY + 1, i, top);
        }
        c.set(0, platformY + 2, 0, Blocks.TORCH);
        c.set(4, platformY + 2, 4, Blocks.TORCH);
        if (decor) {
            c.set(4, platformY + 2, 0, Blocks.TORCH);
            c.set(0, platformY + 2, 4, Blocks.TORCH);
            c.set(2, platformY + 2, 2, p.fence);
            c.set(2, platformY + 3, 2, Blocks.WHITE_BANNER);
        }
        c.set(1, 2, 2, wallTorch(Direction.EAST));
    }

    // ---- KEEP 13 x 15 x 13 (tier 3) ------------------------------------------------

    public static void keep(StructureCanvas c, SettlementPalette p, RandomSource r) {
        BlockState stone = p.stoneDecor;
        c.fill(0, 0, 0, 12, 0, 12, p.stone);
        c.fill(1, 0, 1, 11, 0, 11, p.floor);
        c.fill(1, 1, 1, 11, 7, 11, Blocks.AIR);
        c.walls(0, 1, 0, 12, 8, 12, stone);
        // corner turrets
        for (int[] k : new int[][] { {0, 0}, {11, 0}, {0, 11}, {11, 11} }) {
            c.walls(k[0], 1, k[1], k[0] + 1, 11, k[1] + 1, p.stone);
            c.fill(k[0], 12, k[1], k[0] + 1, 12, k[1] + 1, p.stoneWall.defaultBlockState());
            c.set(k[0], 13, k[1], Blocks.TORCH);
        }
        // battlements
        for (int i = 2; i <= 10; i++) {
            BlockState top = (i % 2 == 0) ? stone : p.stoneWall.defaultBlockState();
            c.set(i, 9, 0, top); c.set(i, 9, 12, top); c.set(0, 9, i, top); c.set(12, 9, i, top);
        }
        // roof walkway
        c.fill(1, 8, 1, 11, 8, 11, p.planks);
        // windows
        for (int y = 3; y <= 6; y += 3) {
            for (int i = 3; i <= 9; i += 3) {
                c.set(i, y, 0, p.window); c.set(i, y, 12, p.window); c.set(0, y, i, p.window); c.set(12, y, i, p.window);
            }
        }
        // gatehouse entrance: double door under an arch
        c.fill(5, 1, 0, 7, 3, 0, Blocks.AIR);
        c.set(5, 3, 0, stone); c.set(7, 3, 0, stone); c.set(6, 3, 0, stairsTop(p.stoneStairs, Direction.NORTH));
        door(c, 5, 1, 0, p.door, Direction.NORTH, false);
        c.set(6, 1, 0, stone); c.set(6, 2, 0, stone);
        door(c, 7, 1, 0, p.door, Direction.NORTH, true);
        c.set(4, 3, 1, wallTorch(Direction.NORTH));
        c.set(8, 3, 1, wallTorch(Direction.NORTH));
        c.setDoorFront(6, 0);
        // first floor: hall with throne, carpet, banners, braziers; second floor: quarters
        c.fill(1, 4, 1, 11, 4, 11, p.planks);      // upper floor
        c.fill(5, 4, 3, 7, 4, 9, Blocks.AIR);      // stairwell opening
        for (int z = 2; z <= 9; z++) { c.set(6, 1, z, Blocks.RED_CARPET); }
        c.set(6, 1, 10, stairs(p.stairs, Direction.NORTH));
        c.set(5, 1, 10, Blocks.RED_CARPET); c.set(7, 1, 10, Blocks.RED_CARPET);
        c.set(5, 2, 11, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        c.set(7, 2, 11, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        c.set(6, 3, 11, Blocks.WHITE_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        c.set(2, 1, 2, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
        c.set(10, 1, 2, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
        c.set(2, 1, 10, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.EAST));
        c.set(10, 1, 10, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST));
        // stairs up
        for (int i = 0; i < 4; i++) {
            c.set(5, 1 + i, 3 + i, stairs(p.stairs, Direction.SOUTH));
            c.set(6, 1 + i, 3 + i, stairs(p.stairs, Direction.SOUTH));
            c.set(7, 1 + i, 3 + i, stairs(p.stairs, Direction.SOUTH));
            if (i > 0) { c.fill(5, 1, 3 + i, 7, i, 3 + i, p.planks); }
        }
        c.set(6, 1, 7, p.planks); c.set(5, 1, 7, p.planks); c.set(7, 1, 7, p.planks);
        // upper quarters
        bed(c, 2, 5, 2, Direction.SOUTH, Blocks.RED_BED);
        bed(c, 10, 5, 2, Direction.SOUTH, Blocks.RED_BED);
        c.set(2, 5, 10, Blocks.BOOKSHELF); c.set(3, 5, 10, Blocks.BOOKSHELF); c.set(2, 6, 10, Blocks.BOOKSHELF);
        c.set(10, 5, 10, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.NORTH));
        // ladder from quarters to roof
        for (int y = 5; y <= 8; y++) c.set(1, y, 6, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.EAST));
        c.set(1, 8, 6, Blocks.AIR);
        c.set(1, 8, 6, p.trapdoor.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.EAST)
                .setValue(TrapDoorBlock.HALF, Half.TOP).setValue(TrapDoorBlock.OPEN, true));
        // light
        c.set(6, 3, 6, lantern(true)); c.set(3, 3, 6, lantern(true)); c.set(9, 3, 6, lantern(true));
        c.set(6, 7, 6, lantern(true)); c.set(3, 7, 3, lantern(true)); c.set(9, 7, 9, lantern(true));
        c.set(6, 9, 6, p.fence); c.set(6, 10, 6, p.fence); c.set(6, 11, 6, Blocks.RED_BANNER);
    }

    // ---- WALL SEGMENT / GATE (16 long, 1 thick) ------------------------------------

    /**
     * One chunk-edge of curtain wall. Local x runs along the edge (0..15), z = 0 is the
     * single row; the canvas origin y is the wall's base level for this segment and
     * {@code groundOffsets[x]} says how far each column's terrain sits below that base
     * (filled with stone so the top stays level).
     *
     * @param gate carve the 3-wide arched gateway in the middle
     * @param skip columns occupied by a tower; left untouched
     */
    public static void wallSegment(StructureCanvas c, SettlementPalette p, int[] groundOffsets, boolean gate, boolean[] skip, boolean torchEnd) {
        int height = 5; // body height above base; merlons on top
        for (int x = 0; x < 16; x++) {
            if (skip != null && skip[x]) continue;
            int below = groundOffsets[x];
            boolean isGateway = gate && x >= 6 && x <= 9;
            boolean isPillar = gate && (x == 5 || x == 10);
            // fill down to terrain
            for (int y = -below; y < 0; y++) c.set(x, y, 0, p.stone);
            if (isGateway) {
                // opening 3 wide (6..8) with x=9 as the second pillar side; arch over it
                c.set(x, 0, 0, p.path);
                for (int y = 1; y <= 3; y++) c.air(x, y, 0);
                c.set(x, 4, 0, x == 6 || x == 9 ? p.stoneDecor : stairsTop(p.stoneStairs, x == 7 ? Direction.EAST : Direction.WEST));
                c.set(x, 5, 0, p.stoneDecor);
                c.set(x, 6, 0, p.stoneDecor);
                c.set(x, 7, 0, (x % 2 == 0) ? p.stoneDecor : p.stoneWall.defaultBlockState());
                if (x == 7) c.set(x, 3, 0, lantern(true));
                continue;
            }
            if (isPillar) {
                c.column(x, 0, 0, 7, p.stoneDecor);
                c.set(x, 8, 0, p.stoneDecor);
                c.set(x, 9, 0, Blocks.TORCH);
                continue;
            }
            // cobble body with a stone-brick course on top
            for (int y = 0; y < height - 1; y++) c.set(x, y, 0, p.stone);
            c.set(x, height - 1, 0, p.stoneDecor);
            // merlons
            if (x % 2 == 0) c.set(x, height, 0, p.stoneDecor);
            else c.set(x, height, 0, p.stoneWall);
            if (torchEnd && x == 0) c.set(x, height + 1, 0, Blocks.TORCH);
        }
    }

    // ---- ROAD ------------------------------------------------------------------------

    /** Path block suitable for the terrain block it replaces; null = leave it. */
    public static BlockState pathFor(BlockState ground, SettlementPalette p) {
        if (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT) || ground.is(Blocks.COARSE_DIRT)
                || ground.is(Blocks.PODZOL) || ground.is(Blocks.MYCELIUM) || ground.is(Blocks.ROOTED_DIRT)) {
            return Blocks.DIRT_PATH.defaultBlockState();
        }
        if (ground.is(Blocks.SAND) || ground.is(Blocks.RED_SAND)) {
            return p.path;
        }
        if (ground.is(Blocks.SNOW_BLOCK)) return Blocks.DIRT_PATH.defaultBlockState();
        if (ground.is(Blocks.STONE) || ground.is(Blocks.GRAVEL)) return Blocks.COBBLESTONE.defaultBlockState();
        return null;
    }
}
