package capabilities;

import java.util.*;

/**
 * Places nodes on concentric rings based on depth.
 * Each node's radius = depth * spacing; depth 0 at origin.
 * Nodes at same depth are placed evenly around the ring, starting at angle 0,
 * in the order they appear in the input array.
 */
public final class InstrumentGraphRing {

    private InstrumentGraphRing() {
        // utility class
    }

    /**
     * Compute layout positions for nodes given their depths.
     *
     * @param depths  array of depth values (non-null, unmodified)
     * @param spacing positive finite distance between rings
     * @return double[n][2] where each row is {x, y} coordinate
     * @throws IllegalArgumentException if spacing is not finite positive
     */
    public static double[][] layout(int[] depths, double spacing) {
        // Validate spacing
        if (!Double.isFinite(spacing) || spacing <= 0.0) {
            throw new IllegalArgumentException("spacing must be finite and positive: " + spacing);
        }

        int n = depths.length;
        double[][] positions = new double[n][2];

        // Group indices by depth, preserving input order within each group
        // Use LinkedHashMap to maintain insertion order of depth keys (optional, but clean)
        Map<Integer, List<Integer>> depthToIndices = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            int d = depths[i];
            depthToIndices.computeIfAbsent(d, k -> new ArrayList<>()).add(i);
        }

        // Assign positions per depth ring
        for (Map.Entry<Integer, List<Integer>> entry : depthToIndices.entrySet()) {
            int depth = entry.getKey();
            List<Integer> indices = entry.getValue();
            int count = indices.size();
            double radius = (double) depth * spacing;

            if (count == 0) continue;

            if (depth == 0) {
                // All nodes at depth 0 share the origin
                for (int idx : indices) {
                    positions[idx][0] = 0.0;
                    positions[idx][1] = 0.0;
                }
            } else {
                double angleStep = 2.0 * Math.PI / count;
                for (int i = 0; i < count; i++) {
                    double angle = i * angleStep;
                    double x = radius * Math.cos(angle);
                    double y = radius * Math.sin(angle);
                    int idx = indices.get(i);
                    positions[idx][0] = x;
                    positions[idx][1] = y;
                }
            }
        }

        return positions;
    }
}