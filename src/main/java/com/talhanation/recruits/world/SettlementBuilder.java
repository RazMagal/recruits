package com.talhanation.recruits.world;

import com.talhanation.recruits.ClaimEvents;
import com.talhanation.recruits.Main;
import com.talhanation.recruits.config.RecruitsServerConfig;
import com.talhanation.recruits.world.settlement.SettlementGenerators;
import com.talhanation.recruits.world.settlement.SettlementPalette;
import com.talhanation.recruits.world.settlement.StructureCanvas;
import com.talhanation.recruits.world.settlement.WallPlanner;
import com.talhanation.recruits.world.settlement.WallPlanner.Edge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Grows an NPC faction's settlement one structure per call. Buildings are generated
 * procedurally from a biome palette (an NBT template under
 * {@code structures/settlement/<type>} still wins if a resource pack ships one), sited
 * on flat, natural, unbuilt ground inside (or just beyond) the claim, rotated to face the
 * town hall and connected to it by a road. Walls, gates and towers follow the claim
 * outline so the ring grows consecutively and encloses what the settlement owns.
 */
public class SettlementBuilder {

    private static final int ROAD_MAX_LENGTH = 110;

    public static boolean tryBuildNextStructure(ServerLevel level, RecruitsFaction faction, RecruitsClaim claim) {
        if (!RecruitsServerConfig.NpcFactionBuildEnabled.get()) return false;

        SettlementData data = faction.getSettlementData();
        BlockPos center = faction.getVillageCenter();
        if (center == null) return false;

        SettlementPalette palette = paletteFor(level, data, center);

        // Once the town has a core worth defending, make the claim a solid padded
        // rectangle around its buildings so the wall follows ONE clean perimeter
        // instead of tracing a ragged, holey chunk-blob (which scatters wall and gate
        // pieces through the middle of town).
        if (data.getTier() >= 1 && data.getBuildingCount() >= 4) {
            ensureSolidClaim(claim, data);
        }

        Set<ChunkPos> claimed = new HashSet<>(claim.getClaimedChunks());

        // bookkeeping first: the claim may have grown since the last wall was laid
        demolishStaleWalls(level, data, claimed, palette);
        refreshWallStats(data, claimed, center);

        int maxBuildings = RecruitsServerConfig.NpcFactionMaxStructures.get();
        for (SettlementStructureType type : data.getBuildQueue()) {
            if (type.countsTowardStructureCap() && data.getBuildingCount() >= maxBuildings) continue;

            SettlementStructure built;
            if (type.isOutline()) {
                built = buildOutline(level, data, claimed, center, type, palette);
            } else if (type.isPerimeter()) {
                built = buildTower(level, data, claimed, center, type, palette);
            } else {
                built = buildCore(level, data, claim, claimed, center, type, palette);
            }
            if (built == null) {
                Main.LOGGER.debug("NPC Faction '{}': no site for {}", faction.getTeamDisplayName(), type.name());
                continue;
            }

            data.addStructure(built);

            int added = 0;
            for (ChunkPos cp : built.getOccupiedChunks()) {
                if (!claim.containsChunk(cp) && ClaimEvents.recruitsClaimManager.getClaim(cp) == null) {
                    claim.addChunk(cp);
                    added++;
                }
            }
            if (added > 0) recalculateClaimCenter(claim);
            refreshWallStats(data, new HashSet<>(claim.getClaimedChunks()), center);

            // Guarantee every gate is passable: the shifting claim can let a later wall
            // pass overbuild a gateway, so re-clear all gate openings after each build.
            carveGateOpenings(level, data);

            ClaimEvents.recruitsClaimManager.addOrUpdateClaim(level, claim);
            ClaimEvents.recruitsClaimManager.save(level);

            Main.LOGGER.info("NPC Faction '{}' built {} at [{}, {}, {}] facing {} (tier {}, {} buildings, {}/{} wall, +{} chunks, {} palette).",
                    faction.getTeamDisplayName(), type.name(),
                    built.getOrigin().getX(), built.getOrigin().getY(), built.getOrigin().getZ(),
                    Rotation.values()[built.getRotation()].rotate(Direction.NORTH).getName(),
                    data.getTier(), data.getBuildingCount(),
                    data.getCountOf(SettlementStructureType.WALL_SEGMENT) + data.getCountOf(SettlementStructureType.GATE), data.getWallEdgesTotal(),
                    added, palette.name);
            return true;
        }
        return false;
    }

    // ---- palette -----------------------------------------------------------------

    private static SettlementPalette paletteFor(ServerLevel level, SettlementData data, BlockPos center) {
        if (data.getPalette().isEmpty()) {
            SettlementPalette p = SettlementPalette.forBiome(level, center);
            data.setPalette(p.name);
            return p;
        }
        return SettlementPalette.byName(data.getPalette());
    }

    // ---- core buildings ----------------------------------------------------------

    @Nullable
    private static SettlementStructure buildCore(ServerLevel level, SettlementData data, RecruitsClaim claim, Set<ChunkPos> claimed,
                                                 BlockPos center, SettlementStructureType type, SettlementPalette palette) {
        BlockPos anchor = data.getTownHallPos() != null ? data.getTownHallPos() : center;
        int maxClaim = RecruitsServerConfig.NpcFactionMaxClaimSize.get();
        boolean mayExpand = claimed.size() < maxClaim;

        // scan rectangle: the claim's bounding box, plus one chunk of slack for expansion
        int minCx = Integer.MAX_VALUE, maxCx = Integer.MIN_VALUE, minCz = Integer.MAX_VALUE, maxCz = Integer.MIN_VALUE;
        for (ChunkPos cp : claimed) {
            minCx = Math.min(minCx, cp.x); maxCx = Math.max(maxCx, cp.x);
            minCz = Math.min(minCz, cp.z); maxCz = Math.max(maxCz, cp.z);
        }
        if (claimed.isEmpty()) {
            minCx = maxCx = center.getX() >> 4;
            minCz = maxCz = center.getZ() >> 4;
        }
        int slack = mayExpand ? 16 : 0;
        int minX = (minCx << 4) - slack, maxX = ((maxCx + 1) << 4) + slack;
        int minZ = (minCz << 4) - slack, maxZ = ((maxCz + 1) << 4) + slack;

        RandomSource random = level.random;
        List<double[]> candidates = new ArrayList<>(); // {score, x, z, rotation}
        int step = 3;
        for (int x = minX; x <= maxX; x += step) {
            for (int z = minZ; z <= maxZ; z += step) {
                int rot = rotationToward(x, z, type, anchor);
                int wsx = (rot % 2 == 0) ? type.getSizeX() : type.getSizeZ();
                int wsz = (rot % 2 == 0) ? type.getSizeZ() : type.getSizeX();
                double cx = x + wsx / 2.0, cz = z + wsz / 2.0;
                double dist = Math.sqrt((cx - anchor.getX()) * (cx - anchor.getX()) + (cz - anchor.getZ()) * (cz - anchor.getZ()));

                // cheap rejections first
                if (type == SettlementStructureType.TOWN_HALL) {
                    if (dist > 40) continue;
                } else if (dist < 8) {
                    continue; // leave the square in front of the hall open
                }
                if (overlapsExisting(x, z, wsx, wsz, data, 3)) continue;

                List<ChunkPos> occ = SettlementStructure.getOccupiedChunks(new BlockPos(x, 0, z), wsx, wsz, 0);
                boolean inside = true, adjacent = false;
                for (ChunkPos cp : occ) {
                    if (!claimed.contains(cp)) {
                        inside = false;
                        if (isAdjacentToClaim(cp, claimed)) adjacent = true;
                    }
                }
                if (!inside && !(mayExpand && adjacent)) continue;
                if (!inside && claimed.size() + occ.size() > maxClaim) continue;
                // other factions' land is never built on
                if (!inside) {
                    boolean foreign = false;
                    for (ChunkPos cp : occ) {
                        RecruitsClaim other = ClaimEvents.recruitsClaimManager.getClaim(cp);
                        if (other != null && other != claim) { foreign = true; break; }
                    }
                    if (foreign) continue;
                }

                double score = inside ? 0 : 10_000;
                score += switch (type) {
                    case FARM, STABLES -> Math.abs(dist - 34);      // farmland on the edge of town
                    case BARRACKS, FORGE -> Math.abs(dist - 22);
                    case KEEP -> dist * 0.5;
                    default -> dist;
                };
                score += random.nextDouble() * 5;
                candidates.add(new double[] { score, x, z, rot });
            }
        }
        candidates.sort(Comparator.comparingDouble(c -> c[0]));

        int checked = 0;
        for (double[] cand : candidates) {
            if (checked++ > 400) break;
            int x = (int) cand[1], z = (int) cand[2], rot = (int) cand[3];
            int wsx = (rot % 2 == 0) ? type.getSizeX() : type.getSizeZ();
            int wsz = (rot % 2 == 0) ? type.getSizeZ() : type.getSizeX();
            int floorY = siteFloor(level, x, z, wsx, wsz, type.getSizeY(), type == SettlementStructureType.FARM ? 1 : 3);
            if (floorY == Integer.MIN_VALUE) continue;

            // the canvas floor (y = 0) replaces the top terrain block, so doors open at ground level
            BlockPos origin = new BlockPos(x, floorY - 1, z);
            StructureCanvas canvas = new StructureCanvas(origin, type.getSizeX(), type.getSizeY(), type.getSizeZ(), rot);
            if (!placeFromTemplateOrGenerate(level, canvas, type, palette, random)) continue;

            SettlementStructure structure = new SettlementStructure(type, origin, rot, level.getGameTime());
            if (canvas.doorFront() != null) {
                buildRoad(level, canvas.doorFront(), anchor, data, structure, palette);
            }
            return structure;
        }
        return null;
    }

    /** Rotation that points a building's front (local north) at the anchor. */
    private static int rotationToward(int x, int z, SettlementStructureType type, BlockPos anchor) {
        double cx = x + type.getSizeX() / 2.0, cz = z + type.getSizeZ() / 2.0;
        double dx = anchor.getX() - cx, dz = anchor.getZ() - cz;
        Direction front;
        if (Math.abs(dx) > Math.abs(dz)) front = dx > 0 ? Direction.EAST : Direction.WEST;
        else front = dz > 0 ? Direction.SOUTH : Direction.NORTH;
        return StructureCanvas.rotationFacing(front);
    }

    /**
     * Floor level for a footprint, or MIN_VALUE if the site is unusable: too steep, wet,
     * or already built on (anything that is not natural terrain, vanilla village included).
     */
    static int siteFloor(ServerLevel level, int x, int z, int wsx, int wsz, int height, int maxSlope) {
        int worldFloor = level.getMinBuildHeight();
        int[] heights = new int[wsx * wsz];
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int i = 0;
        for (int dx = 0; dx < wsx; dx++) {
            for (int dz = 0; dz < wsz; dz++) {
                int gy = StructureCanvas.groundY(level, x + dx, z + dz);
                heights[i++] = gy;
                if (gy < minY) minY = gy;
                if (gy > maxY) maxY = gy;
                if (maxY - minY > maxSlope) return Integer.MIN_VALUE;
                BlockState below = level.getBlockState(new BlockPos(x + dx, gy - 1, z + dz));
                if (below.liquid() || below.is(Blocks.ICE) || below.is(Blocks.PACKED_ICE)) return Integer.MIN_VALUE;
                // Broken terrain: a column standing on the bedrock shell (or on nothing at all)
                // is the inside of a void pit, not a building site. Building there would put the
                // floor below the world and the clear pass would eat the bedrock.
                if (below.is(Blocks.BEDROCK) || below.isAir() || gy - 1 <= worldFloor) return Integer.MIN_VALUE;
            }
        }
        // median ground = floor
        int[] sorted = heights.clone();
        Arrays.sort(sorted);
        int floorY = sorted[sorted.length / 2];
        // the canvas floor lands at floorY - 1 and pours a foundation below that
        if (floorY - 1 < worldFloor + 1) return Integer.MIN_VALUE;

        // nothing man-made from a bit below the floor to the roof, with a 1-block margin around
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= wsx; dx++) {
            for (int dz = -1; dz <= wsz; dz++) {
                for (int y = minY - 1; y <= floorY + height + 1; y++) {
                    p.set(x + dx, y, z + dz);
                    BlockState s = level.getBlockState(p);
                    if (!StructureCanvas.isNatural(s)) return Integer.MIN_VALUE;
                }
            }
        }
        return floorY;
    }

    private static boolean overlapsExisting(int x, int z, int wsx, int wsz, SettlementData data, int margin) {
        int minX = x - margin, maxX = x + wsx + margin;
        int minZ = z - margin, maxZ = z + wsz + margin;
        for (SettlementStructure existing : data.getStructures()) {
            if (existing.getType().isOutline()) continue; // walls are thin, towers may sit on them
            int[] box = footprint(existing);
            if (minX < box[2] && maxX > box[0] && minZ < box[3] && maxZ > box[1]) return true;
        }
        return false;
    }

    /** World-space footprint {minX, minZ, maxX(excl), maxZ(excl)} of a structure, rotation applied. */
    static int[] footprint(SettlementStructure s) {
        int sx = s.getType().getSizeX(), sz = s.getType().getSizeZ();
        boolean swapped = s.getRotation() % 2 == 1;
        int wsx = swapped ? sz : sx, wsz = swapped ? sx : sz;
        int ox = s.getOrigin().getX(), oz = s.getOrigin().getZ();
        return new int[] { ox, oz, ox + wsx, oz + wsz };
    }

    private static boolean insideAnyBuilding(int x, int z, SettlementData data, @Nullable SettlementStructure except) {
        for (SettlementStructure s : data.getStructures()) {
            if (s == except || s.getType().isOutline()) continue;
            int[] b = footprint(s);
            if (x >= b[0] && x < b[2] && z >= b[1] && z < b[3]) return true;
        }
        return false;
    }

    private static boolean isAdjacentToClaim(ChunkPos cp, Set<ChunkPos> claimed) {
        return claimed.contains(new ChunkPos(cp.x + 1, cp.z)) || claimed.contains(new ChunkPos(cp.x - 1, cp.z))
                || claimed.contains(new ChunkPos(cp.x, cp.z + 1)) || claimed.contains(new ChunkPos(cp.x, cp.z - 1));
    }

    private static boolean placeFromTemplateOrGenerate(ServerLevel level, StructureCanvas canvas, SettlementStructureType type,
                                                       SettlementPalette palette, RandomSource random) {
        StructureTemplateManager templateManager = level.getStructureManager();
        ResourceLocation templateId = new ResourceLocation(Main.MOD_ID, "settlement/" + type.getTemplatePath());
        Optional<StructureTemplate> templateOpt = templateManager.get(templateId);
        if (templateOpt.isPresent()) {
            StructurePlaceSettings settings = new StructurePlaceSettings()
                    .setRotation(Rotation.values()[canvas.rotation()])
                    .setMirror(Mirror.NONE)
                    .setIgnoreEntities(false);
            templateOpt.get().placeInWorld(level, canvas.origin(), canvas.origin(), settings, random, 2);
            return true;
        }
        switch (type) {
            case TOWN_HALL -> SettlementGenerators.townHall(canvas, palette, random);
            case HOUSE -> SettlementGenerators.house(canvas, palette, random);
            case FARM -> SettlementGenerators.farm(canvas, palette, random);
            case WELL -> SettlementGenerators.well(canvas, palette, random);
            case BARRACKS -> SettlementGenerators.barracks(canvas, palette, random);
            case MARKET -> SettlementGenerators.market(canvas, palette, random);
            case FORGE -> SettlementGenerators.forge(canvas, palette, random);
            case STABLES -> SettlementGenerators.stables(canvas, palette, random);
            case WATCHTOWER -> SettlementGenerators.watchtower(canvas, palette, random);
            case CORNER_TOWER -> SettlementGenerators.cornerTower(canvas, palette, random);
            case KEEP -> SettlementGenerators.keep(canvas, palette, random);
            default -> { return false; }
        }
        canvas.commit(level, palette.foundation, true, true);
        return true;
    }

    // ---- roads ---------------------------------------------------------------------

    /** An L-shaped dirt path from a doorstep toward the town hall, stopping at other buildings. */
    private static void buildRoad(ServerLevel level, BlockPos from, BlockPos to, SettlementData data,
                                  SettlementStructure self, SettlementPalette palette) {
        int x = from.getX(), z = from.getZ();
        int dx = Integer.compare(to.getX(), x), dz = Integer.compare(to.getZ(), z);
        boolean xFirst = Math.abs(to.getX() - x) >= Math.abs(to.getZ() - z);
        int steps = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        while ((x != to.getX() || z != to.getZ()) && steps++ < ROAD_MAX_LENGTH) {
            if (xFirst ? x != to.getX() : z != to.getZ()) {
                if (xFirst) x += dx; else z += dz;
            } else {
                if (xFirst) z += dz; else x += dx;
            }
            if (insideAnyBuilding(x, z, data, self)) {
                if (steps > 4) return; // reached another building: the road joins its plot
                continue;
            }
            int gy = StructureCanvas.groundY(level, x, z);
            p.set(x, gy - 1, z);
            BlockState ground = level.getBlockState(p);
            BlockState path = SettlementGenerators.pathFor(ground, palette);
            if (path != null) {
                level.setBlock(p, path, Block.UPDATE_CLIENTS);
                p.set(x, gy, z);
                BlockState above = level.getBlockState(p);
                if (above.is(BlockTags.REPLACEABLE) || above.is(BlockTags.FLOWERS) || above.is(Blocks.SNOW)) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    // ---- towers --------------------------------------------------------------------

    @Nullable
    private static SettlementStructure buildTower(ServerLevel level, SettlementData data, Set<ChunkPos> claimed, BlockPos center,
                                                  SettlementStructureType type, SettlementPalette palette) {
        List<double[]> sites = new ArrayList<>(); // {score, x, z, rot}
        List<BlockPos> existingTowers = new ArrayList<>();
        for (SettlementStructure s : data.getStructures()) {
            if (s.getType() == SettlementStructureType.WATCHTOWER || s.getType() == SettlementStructureType.CORNER_TOWER
                    || s.getType() == SettlementStructureType.KEEP) existingTowers.add(s.getOrigin());
        }

        if (type == SettlementStructureType.CORNER_TOWER) {
            for (BlockPos corner : WallPlanner.convexCorners(claimed)) {
                // door faces into the settlement: south for the north corners, north for the south ones
                boolean northCorner = !claimed.contains(new ChunkPos(corner.getX() >> 4, (corner.getZ() >> 4) - 1));
                int rot = northCorner ? 2 : 0;
                sites.add(new double[] { towerScore(corner, center, existingTowers), corner.getX(), corner.getZ(), rot });
            }
        } else {
            for (Edge e : WallPlanner.boundaryEdges(claimed)) {
                BlockPos s = e.start();
                int x, z, rot;
                switch (e.side()) {
                    case NORTH -> { x = s.getX() + 5; z = s.getZ(); rot = 2; }
                    case SOUTH -> { x = s.getX() + 5; z = s.getZ() - 4; rot = 0; }
                    case WEST -> { x = s.getX(); z = s.getZ() + 5; rot = 1; }
                    default -> { x = s.getX() - 4; z = s.getZ() + 5; rot = 3; }
                }
                BlockPos origin = new BlockPos(x, 0, z);
                sites.add(new double[] { towerScore(origin, center, existingTowers), x, z, rot });
            }
        }
        sites.sort(Comparator.comparingDouble(c -> c[0]));

        for (double[] site : sites) {
            int x = (int) site[1], z = (int) site[2], rot = (int) site[3];
            if (overlapsExisting(x, z, 5, 5, data, 1)) continue;
            int floorY = siteFloor(level, x, z, 5, 5, type.getSizeY(), 3);
            if (floorY == Integer.MIN_VALUE) {
                // a wall already on this spot is ours — tolerate it by checking the footprint minus the wall row
                floorY = siteFloorIgnoringWalls(level, x, z, 5, 5, type.getSizeY(), data, palette);
                if (floorY == Integer.MIN_VALUE) continue;
            }
            BlockPos origin = new BlockPos(x, floorY - 1, z);
            StructureCanvas canvas = new StructureCanvas(origin, 5, type.getSizeY(), 5, rot);
            if (!placeFromTemplateOrGenerate(level, canvas, type, palette, level.random)) continue;
            return new SettlementStructure(type, origin, rot, level.getGameTime());
        }
        return null;
    }

    /** Lower is better: far from other towers, then far from the centre (cover the edge). */
    private static double towerScore(BlockPos site, BlockPos center, List<BlockPos> towers) {
        double nearest = Double.MAX_VALUE;
        for (BlockPos t : towers) nearest = Math.min(nearest, Math.sqrt(t.distSqr(site)));
        if (towers.isEmpty()) nearest = 200;
        double fromCenter = Math.sqrt(center.distSqr(site));
        return -Math.min(nearest, 120) * 2 - fromCenter * 0.5;
    }

    /** Like siteFloor, but our own wall blocks in the footprint don't disqualify the site. */
    private static int siteFloorIgnoringWalls(ServerLevel level, int x, int z, int wsx, int wsz, int height,
                                              SettlementData data, SettlementPalette palette) {
        boolean onWall = false;
        for (SettlementStructure s : data.getStructures()) {
            if (!s.getType().isOutline()) continue;
            int[] b = footprint(s);
            if (x < b[2] && x + wsx > b[0] && z < b[3] && z + wsz > b[1]) { onWall = true; break; }
        }
        if (!onWall) return Integer.MIN_VALUE;
        int[] heights = new int[wsx * wsz];
        int i = 0, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < wsx; dx++) {
            for (int dz = 0; dz < wsz; dz++) {
                // walk down through our wall to the ground it stands on
                int gy = StructureCanvas.groundY(level, x + dx, z + dz);
                p.set(x + dx, gy - 1, z + dz);
                int guard = 0;
                while (guard++ < 12 && p.getY() > level.getMinBuildHeight()
                        && !level.getBlockState(p).is(Blocks.BEDROCK)
                        && isWallBlock(level.getBlockState(p), palette)) p.move(0, -1, 0);
                gy = Math.max(p.getY() + 1, level.getMinBuildHeight() + 1);
                heights[i++] = gy;
                minY = Math.min(minY, gy); maxY = Math.max(maxY, gy);
            }
        }
        if (maxY - minY > 3) return Integer.MIN_VALUE;
        int[] sorted = heights.clone();
        Arrays.sort(sorted);
        int floorY = sorted[sorted.length / 2];
        if (floorY - 1 < level.getMinBuildHeight() + 1) return Integer.MIN_VALUE;
        return floorY;
    }

    private static boolean isWallBlock(BlockState s, SettlementPalette palette) {
        return s.is(palette.stone.getBlock()) || s.is(palette.stoneDecor.getBlock()) || s.is(palette.stoneWall)
                || s.is(palette.stoneStairs) || s.is(Blocks.TORCH) || s.is(Blocks.LANTERN) || s.is(palette.path.getBlock());
    }

    // ---- walls & gates -------------------------------------------------------------

    @Nullable
    private static SettlementStructure buildOutline(ServerLevel level, SettlementData data, Set<ChunkPos> claimed, BlockPos center,
                                                    SettlementStructureType type, SettlementPalette palette) {
        List<Edge> boundary = WallPlanner.boundaryEdges(claimed);
        if (boundary.isEmpty()) return null;
        Map<Edge, SettlementStructure> built = WallPlanner.builtEdges(data.getStructures());
        List<Edge> gates = WallPlanner.gateEdges(boundary, center, SettlementStructureType.GATE.getMaxPerSettlement());

        Edge target = null;
        if (type == SettlementStructureType.GATE) {
            for (Edge g : gates) {
                SettlementStructure existing = built.get(g);
                if (existing != null && existing.getType() == SettlementStructureType.GATE) continue;
                if (existing != null) {
                    demolishSegment(level, existing, palette);
                    data.removeStructure(existing);
                }
                target = g;
                break;
            }
        } else {
            // consecutive growth: continue from the most recently laid segment
            Edge last = null;
            long lastTick = Long.MIN_VALUE;
            for (Map.Entry<Edge, SettlementStructure> e : built.entrySet()) {
                if (e.getValue().getPlacedAtTick() >= lastTick) { lastTick = e.getValue().getPlacedAtTick(); last = e.getKey(); }
            }
            List<Edge> ordered = WallPlanner.orderedOutline(boundary, last);
            Edge firstFree = null;
            for (Edge e : ordered) {
                if (built.containsKey(e) || gates.contains(e)) continue;
                if (firstFree == null) firstFree = e;
                boolean touchesBuilt = false;
                for (Edge b : built.keySet()) { if (e.touches(b)) { touchesBuilt = true; break; } }
                if (touchesBuilt || built.isEmpty()) { target = e; break; }
            }
            if (target == null) target = firstFree;
        }
        if (target == null) return null;

        SettlementStructure s = buildSegment(level, data, target, type == SettlementStructureType.GATE, palette);
        return s;
    }

    private static SettlementStructure buildSegment(ServerLevel level, SettlementData data, Edge edge, boolean gate, SettlementPalette palette) {
        BlockPos start = edge.start();
        int rot = edge.rotation();
        StructureCanvas probe = new StructureCanvas(start, 16, 1, 1, rot);
        int[] ground = new int[16];
        boolean[] skip = new boolean[16];
        List<Integer> openHeights = new ArrayList<>();
        for (int x = 0; x < 16; x++) {
            BlockPos wp = probe.toWorld(x, 0, 0);
            ground[x] = StructureCanvas.groundY(level, wp.getX(), wp.getZ());
            skip[x] = insideAnyBuilding(wp.getX(), wp.getZ(), data, null);
            if (!skip[x]) openHeights.add(ground[x]);
        }
        // base height from the open ground only, so a building sitting on the boundary does
        // not lever the whole segment up onto its roof
        if (openHeights.isEmpty()) for (int g : ground) openHeights.add(g);
        Collections.sort(openHeights);
        int worldFloor = level.getMinBuildHeight();
        int base = Math.max(openHeights.get(Math.min(openHeights.size() - 1, (int) Math.ceil(0.85 * (openHeights.size() - 1)))),
                worldFloor + 1);
        // the segment fills DOWN from base by offsets[x]; never past the world floor
        int maxDown = Math.max(0, base - (worldFloor + 1));
        int[] offsets = new int[16];
        for (int x = 0; x < 16; x++) offsets[x] = Math.max(0, Math.min(Math.min(8, maxDown), base - ground[x]));

        BlockPos origin = new BlockPos(start.getX(), base, start.getZ());
        StructureCanvas canvas = new StructureCanvas(origin, 16, 10, 1, rot);
        SettlementGenerators.wallSegment(canvas, palette, offsets, gate, skip, true);
        canvas.commit(level, palette.foundation, true, false);
        return new SettlementStructure(gate ? SettlementStructureType.GATE : SettlementStructureType.WALL_SEGMENT, origin, rot, level.getGameTime());
    }

    /** Remove a wall/gate's blocks (above its base) so a gate or a re-plan can take its place. */
    private static void demolishSegment(ServerLevel level, SettlementStructure seg, SettlementPalette palette) {
        StructureCanvas probe = new StructureCanvas(seg.getOrigin(), 16, 1, 1, seg.getRotation());
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            BlockPos wp = probe.toWorld(x, 0, 0);
            for (int y = 0; y <= 10; y++) {
                p.set(wp.getX(), wp.getY() + y, wp.getZ());
                BlockState s = level.getBlockState(p);
                if (isWallBlock(s, palette)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static void demolishStaleWalls(ServerLevel level, SettlementData data, Set<ChunkPos> claimed, SettlementPalette palette) {
        Set<Edge> boundary = new HashSet<>(WallPlanner.boundaryEdges(claimed));
        List<SettlementStructure> stale = new ArrayList<>();
        for (SettlementStructure s : data.getStructures()) {
            Edge e = WallPlanner.edgeOf(s);
            if (e != null && !boundary.contains(e)) stale.add(s);
        }
        for (SettlementStructure s : stale) {
            demolishSegment(level, s, palette);
            data.removeStructure(s);
        }
    }

    private static void refreshWallStats(SettlementData data, Set<ChunkPos> claimed, BlockPos center) {
        List<Edge> boundary = WallPlanner.boundaryEdges(claimed);
        Map<Edge, SettlementStructure> built = WallPlanner.builtEdges(data.getStructures());
        List<Edge> gates = WallPlanner.gateEdges(boundary, center, SettlementStructureType.GATE.getMaxPerSettlement());
        if (built.isEmpty()) {
            // nothing laid yet: keep whatever flag is set (the setTier debug command may have forced it)
            data.setWallStats(boundary.size(), data.isWallRingComplete() ? data.getWallGatesTotal() : gates.size(), data.isWallRingComplete());
            return;
        }
        boolean complete = !boundary.isEmpty();
        for (Edge e : boundary) {
            if (built.containsKey(e)) continue;
            if (gates.contains(e) && data.getTier() < 2) continue; // gateway left open until the gate is built
            complete = false;
            break;
        }
        data.setWallStats(boundary.size(), gates.size(), complete);
    }

    // ---- claim & vanilla bootstrap -------------------------------------------------

    /**
     * Claim every free chunk in the bounding box of the town's buildings (padded by one
     * chunk), so the claim is a solid rectangle and its outline is a single clean
     * perimeter. Bounded by the max-claim config and never overrides another faction's
     * chunks. This is what turns "walls scattered through the middle" into "a wall that
     * encircles the town".
     */
    /**
     * Re-open the 4-wide × 3-tall archway of every gate (its opening can be overbuilt by a
     * later wall pass as the claim outline shifts). Idempotent and cheap.
     */
    private static void carveGateOpenings(ServerLevel level, SettlementData data) {
        for (SettlementStructure s : data.getStructures()) {
            if (s.getType() != SettlementStructureType.GATE) continue;
            StructureCanvas gate = new StructureCanvas(s.getOrigin(), 16, 10, 1, s.getRotation());
            for (int x = 6; x <= 9; x++) {
                // floor of the gateway = a path block, walkable
                BlockPos floor = gate.toWorld(x, 0, 0);
                if (!level.getBlockState(floor).isSolid()) {
                    level.setBlock(floor, paletteFloor(data).path, Block.UPDATE_CLIENTS);
                }
                for (int y = 1; y <= 3; y++) {
                    BlockPos wp = gate.toWorld(x, y, 0);
                    if (!level.getBlockState(wp).isAir()) {
                        level.setBlock(wp, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    private static SettlementPalette paletteFloor(SettlementData data) {
        return SettlementPalette.byName(data.getPalette());
    }

    private static void ensureSolidClaim(RecruitsClaim claim, SettlementData data) {
        int minCx = Integer.MAX_VALUE, maxCx = Integer.MIN_VALUE, minCz = Integer.MAX_VALUE, maxCz = Integer.MIN_VALUE;
        boolean any = false;
        for (SettlementStructure s : data.getStructures()) {
            if (!s.getType().countsTowardStructureCap()) continue; // buildings only, not wall pieces
            for (ChunkPos cp : s.getOccupiedChunks()) {
                minCx = Math.min(minCx, cp.x); maxCx = Math.max(maxCx, cp.x);
                minCz = Math.min(minCz, cp.z); maxCz = Math.max(maxCz, cp.z);
                any = true;
            }
        }
        if (!any) return;
        // pad by one chunk so the wall sits just outside the outermost buildings
        minCx--; maxCx++; minCz--; maxCz++;

        int maxClaim = RecruitsServerConfig.NpcFactionMaxClaimSize.get();
        int budget = maxClaim - claim.getClaimedChunks().size();
        if (budget <= 0) return;

        // fill from the centre outward so a too-small budget still yields a compact block
        int cx0 = (minCx + maxCx) / 2, cz0 = (minCz + maxCz) / 2;
        List<ChunkPos> box = new ArrayList<>();
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                ChunkPos cp = new ChunkPos(cx, cz);
                if (claim.containsChunk(cp)) continue;
                if (ClaimEvents.recruitsClaimManager.getClaim(cp) != null) continue; // foreign land
                box.add(cp);
            }
        }
        box.sort(Comparator.comparingInt(cp -> Math.abs(cp.x - cx0) + Math.abs(cp.z - cz0)));
        for (ChunkPos cp : box) {
            if (budget-- <= 0) break;
            claim.addChunk(cp);
        }
        recalculateClaimCenter(claim);
    }

    private static void recalculateClaimCenter(RecruitsClaim claim) {
        List<ChunkPos> chunks = claim.getClaimedChunks();
        if (chunks.isEmpty()) return;
        long totalX = 0, totalZ = 0;
        for (ChunkPos cp : chunks) {
            totalX += cp.x;
            totalZ += cp.z;
        }
        claim.setCenter(new ChunkPos((int) (totalX / chunks.size()), (int) (totalZ / chunks.size())));
    }

    /**
     * Take stock of the vanilla village the faction was founded in: its bell becomes the
     * town hall (if there is one), beds/crafting tables mark houses and composters/hay mark
     * farms — so the settlement does not build on top of them and starts at the right tier.
     */
    public static void registerVanillaStructures(ServerLevel level, RecruitsFaction faction, RecruitsClaim claim, BlockPos center) {
        SettlementData data = faction.getSettlementData();
        long tick = level.getGameTime();
        int scanRadius = 5 * 16;

        BlockPos bell = null;
        int housesFound = 0;
        int farmsFound = 0;
        List<BlockPos> houseMarks = new ArrayList<>();

        for (int dx = -scanRadius; dx <= scanRadius; dx += 3) {
            for (int dz = -scanRadius; dz <= scanRadius; dz += 3) {
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z);
                for (int dy = -4; dy <= 4; dy++) {
                    BlockPos checkPos = new BlockPos(x, y + dy, z);
                    BlockState state = level.getBlockState(checkPos);
                    if (state.is(Blocks.BELL)) {
                        if (bell == null || checkPos.distSqr(center) < bell.distSqr(center)) bell = checkPos;
                        break;
                    } else if (state.is(Blocks.CRAFTING_TABLE) || state.is(BlockTags.BEDS)) {
                        boolean nearOther = false;
                        for (BlockPos m : houseMarks) { if (m.distSqr(checkPos) < 49) { nearOther = true; break; } }
                        if (!nearOther && housesFound < SettlementStructureType.HOUSE.getMaxPerSettlement()) {
                            houseMarks.add(checkPos);
                            data.addStructure(new SettlementStructure(SettlementStructureType.HOUSE, checkPos.offset(-3, 0, -4), 0, tick));
                            housesFound++;
                        }
                        break;
                    } else if (state.is(Blocks.COMPOSTER) || state.is(Blocks.HAY_BLOCK)) {
                        if (farmsFound < SettlementStructureType.FARM.getMaxPerSettlement()) {
                            data.addStructure(new SettlementStructure(SettlementStructureType.FARM, checkPos.offset(-4, 0, -4), 0, tick));
                            farmsFound++;
                        }
                        break;
                    }
                }
            }
        }

        if (bell != null) {
            // the village square is the town hall; the real building comes later only if there is none
            data.addStructure(new SettlementStructure(SettlementStructureType.TOWN_HALL, bell.offset(-5, 0, -6), 0, tick));
        }

        Main.LOGGER.info("NPC Faction '{}' registered {} houses and {} farms from vanilla village (bell: {}).",
                faction.getTeamDisplayName(), housesFound, farmsFound, bell != null);
    }
}
