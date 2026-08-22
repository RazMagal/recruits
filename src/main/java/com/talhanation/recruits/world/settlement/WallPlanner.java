package com.talhanation.recruits.world.settlement;

import com.talhanation.recruits.world.SettlementStructure;
import com.talhanation.recruits.world.SettlementStructureType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Turns a claim (a set of chunks) into a wall plan: the outline of the claimed area as a
 * list of chunk edges, walked consecutively so a wall grows ring-wise instead of being
 * dropped at random boundary chunks. Each built segment is recorded as a
 * {@code WALL_SEGMENT}/{@code GATE} structure whose origin + rotation identify its edge.
 */
public final class WallPlanner {

    private WallPlanner() {}

    /** One 16-block side of one chunk, facing an unclaimed neighbour. */
    public record Edge(ChunkPos chunk, Direction side) {

        /** Min-corner block of the wall row (y = 0). The row lies on the chunk's outermost blocks. */
        public BlockPos start() {
            int bx = chunk.getMinBlockX(), bz = chunk.getMinBlockZ();
            return switch (side) {
                case NORTH -> new BlockPos(bx, 0, bz);
                case SOUTH -> new BlockPos(bx, 0, bz + 15);
                case WEST -> new BlockPos(bx, 0, bz);
                default -> new BlockPos(bx + 15, 0, bz);   // EAST
            };
        }

        /** Canvas rotation so local +x runs along the edge and local NORTH points outward. */
        public int rotation() {
            // local frame: x along the row, z=0 single row, front (local NORTH) = outside
            return switch (side) {
                case NORTH -> 0;   // x→+x, outward = north
                case EAST -> 1;    // x→+z, outward = east
                case SOUTH -> 2;   // x→-x, outward = south
                default -> 3;      // WEST: x→-z, outward = west
            };
        }

        public boolean runsAlongX() { return side.getAxis() == Direction.Axis.Z; }

        public BlockPos midpoint() {
            BlockPos s = start();
            return runsAlongX() ? s.offset(8, 0, 0) : s.offset(0, 0, 8);
        }

        /** The two neighbouring edges along the outline share an endpoint with this one. */
        public boolean touches(Edge o) {
            if (this.equals(o)) return false;
            BlockPos a1 = start(), a2 = runsAlongX() ? a1.offset(15, 0, 0) : a1.offset(0, 0, 15);
            BlockPos b1 = o.start(), b2 = o.runsAlongX() ? b1.offset(15, 0, 0) : b1.offset(0, 0, 15);
            return adjacent(a1, b1) || adjacent(a1, b2) || adjacent(a2, b1) || adjacent(a2, b2);
        }

        private static boolean adjacent(BlockPos a, BlockPos b) {
            return Math.abs(a.getX() - b.getX()) <= 1 && Math.abs(a.getZ() - b.getZ()) <= 1;
        }
    }

    public static List<Edge> boundaryEdges(Set<ChunkPos> claimed) {
        List<Edge> edges = new ArrayList<>();
        for (ChunkPos c : claimed) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                ChunkPos n = new ChunkPos(c.x + d.getStepX(), c.z + d.getStepZ());
                if (!claimed.contains(n)) edges.add(new Edge(c, d));
            }
        }
        edges.sort(Comparator.comparingInt((Edge e) -> e.chunk().x).thenComparingInt(e -> e.chunk().z).thenComparingInt(e -> e.side().ordinal()));
        return edges;
    }

    /**
     * Walk the outline so consecutive entries touch. Disconnected outlines (a claim with
     * an island) simply continue with the next unvisited edge.
     */
    public static List<Edge> orderedOutline(List<Edge> edges, @Nullable Edge startNear) {
        List<Edge> remaining = new ArrayList<>(edges);
        List<Edge> out = new ArrayList<>();
        if (remaining.isEmpty()) return out;
        Edge cur = startNear != null && remaining.contains(startNear) ? startNear : remaining.get(0);
        remaining.remove(cur);
        out.add(cur);
        while (!remaining.isEmpty()) {
            Edge next = null;
            for (Edge e : remaining) {
                if (cur.touches(e)) { next = e; break; }
            }
            if (next == null) {
                // try continuing from the other end of the chain
                Edge first = out.get(0);
                for (Edge e : remaining) {
                    if (first.touches(e)) { next = e; break; }
                }
                if (next != null) {
                    remaining.remove(next);
                    out.add(0, next);
                    continue;
                }
                next = remaining.get(0);
            }
            remaining.remove(next);
            out.add(next);
            cur = next;
        }
        return out;
    }

    /** Decode which edge an already-built wall/gate structure covers. */
    @Nullable
    public static Edge edgeOf(SettlementStructure s) {
        if (s.getType() != SettlementStructureType.WALL_SEGMENT && s.getType() != SettlementStructureType.GATE) return null;
        BlockPos o = s.getOrigin();
        ChunkPos c = new ChunkPos(o);
        int lx = o.getX() - c.getMinBlockX(), lz = o.getZ() - c.getMinBlockZ();
        // rotation 0/2 = along x (north/south side), 1/3 = along z (west/east side)
        if (s.getRotation() % 2 == 0) {
            return new Edge(c, lz == 0 ? Direction.NORTH : Direction.SOUTH);
        }
        return new Edge(c, lx == 0 ? Direction.WEST : Direction.EAST);
    }

    public static Map<Edge, SettlementStructure> builtEdges(List<SettlementStructure> structures) {
        Map<Edge, SettlementStructure> map = new HashMap<>();
        for (SettlementStructure s : structures) {
            Edge e = edgeOf(s);
            if (e != null) map.put(e, s);
        }
        return map;
    }

    /** Convex outline corners: a chunk whose two adjacent sides are both boundary. Returns the corner's inside-origin for a 5x5 tower. */
    public static List<BlockPos> convexCorners(Set<ChunkPos> claimed) {
        List<BlockPos> corners = new ArrayList<>();
        for (ChunkPos c : claimed) {
            boolean n = !claimed.contains(new ChunkPos(c.x, c.z - 1));
            boolean s = !claimed.contains(new ChunkPos(c.x, c.z + 1));
            boolean w = !claimed.contains(new ChunkPos(c.x - 1, c.z));
            boolean e = !claimed.contains(new ChunkPos(c.x + 1, c.z));
            int bx = c.getMinBlockX(), bz = c.getMinBlockZ();
            if (n && w) corners.add(new BlockPos(bx, 0, bz));
            if (n && e) corners.add(new BlockPos(bx + 11, 0, bz));
            if (s && w) corners.add(new BlockPos(bx, 0, bz + 11));
            if (s && e) corners.add(new BlockPos(bx + 11, 0, bz + 11));
        }
        return corners;
    }

    /**
     * Gate sites: for each cardinal direction, the boundary edge facing that way whose
     * midpoint is nearest the town centre — i.e. where a road would naturally leave.
     */
    public static List<Edge> gateEdges(List<Edge> boundary, BlockPos center, int maxGates) {
        List<Edge> gates = new ArrayList<>();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            Edge best = null;
            double bestDist = Double.MAX_VALUE;
            for (Edge e : boundary) {
                if (e.side() != d) continue;
                BlockPos m = e.midpoint();
                // must actually lie on the centre's side: e.g. a NORTH gate north of the centre
                int along = d.getAxis() == Direction.Axis.Z ? (m.getZ() - center.getZ()) * d.getStepZ() : (m.getX() - center.getX()) * d.getStepX();
                if (along < 0) continue;
                double dist = m.distSqr(center);
                if (dist < bestDist) { bestDist = dist; best = e; }
            }
            if (best != null) gates.add(best);
        }
        gates.sort(Comparator.comparingDouble(e -> e.midpoint().distSqr(center)));
        return gates.size() > maxGates ? new ArrayList<>(gates.subList(0, maxGates)) : gates;
    }
}
