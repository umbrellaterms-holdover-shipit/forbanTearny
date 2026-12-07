package capabilities;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Graph exploration: undirected components with isolated nodes.
 * <p>
 * Design: Union-Find (DSU) with path compression and union by rank.
 * Nodes are 0-indexed. Self-loops and duplicate edges are harmless.
 * Output components sorted ascending internally, then groups sorted by smallest member.
 */
public final class PlayGraphComponents {

    // Maximum allowed nodes per spec.
    private static final int MAX_NODES = 65536;

    private PlayGraphComponents() {
        // prevent instantiation
    }

    /**
     * Compute connected components of an undirected graph.
     *
     * @param nodes number of vertices (0..65536)
     * @param edges array of undirected edges, each edge is int[2] with endpoints in [0, nodes-1]
     * @return list of components, each component is a sorted list of vertex indices,
     *         outer list sorted by the smallest vertex in each component
     * @throws IllegalArgumentException if nodes out of range or any endpoint invalid
     */
    public static List<List<Integer>> components(int nodes, int[][] edges) {
        // Validate nodes count
        if (nodes < 0 || nodes > MAX_NODES) {
            throw new IllegalArgumentException(
                "nodes must be between 0 and " + MAX_NODES + ", got " + nodes);
        }

        // Quick return for empty graph
        if (nodes == 0) {
            return Collections.emptyList();
        }

        // Initialize DSU structures
        int[] parent = new int[nodes];
        int[] rank = new int[nodes];
        for (int i = 0; i < nodes; i++) {
            parent[i] = i;
        }

        // Process edges: validate endpoints and union (skip self-loops)
        if (edges != null) {
            for (int[] edge : edges) {
                // Assume edge is non-null and length 2 (defensive)
                if (edge == null || edge.length != 2) {
                    throw new IllegalArgumentException("Each edge must be an int[2]");
                }
                int u = edge[0];
                int v = edge[1];
                // Validate endpoints
                if (u < 0 || u >= nodes || v < 0 || v >= nodes) {
                    throw new IllegalArgumentException(
                        "Edge endpoint out of range [0, " + (nodes - 1) + "]: (" + u + ", " + v + ")");
                }
                // Self-loop does not affect connectivity; skip to avoid unnecessary work
                if (u == v) {
                    continue;
                }
                union(parent, rank, u, v);
            }
        }

        // Group nodes by root
        // Use a list of lists, indexed by root, but roots are not contiguous.
        // Instead, collect all roots and map them to component indices.
        // Since nodes <= 65536, we can use an array of lists.
        @SuppressWarnings("unchecked")
        List<Integer>[] groups = new List[nodes];
        for (int i = 0; i < nodes; i++) {
            int root = find(parent, i);
            if (groups[root] == null) {
                groups[root] = new ArrayList<>();
            }
            groups[root].add(i);
        }

        // Build result: sort each component, then sort components by smallest element
        List<List<Integer>> result = new ArrayList<>();
        for (List<Integer> comp : groups) {
            if (comp != null) {
                Collections.sort(comp);
                result.add(comp);
            }
        }

        // Sort outer list by the first (smallest) element of each component
        result.sort((a, b) -> Integer.compare(a.get(0), b.get(0)));

        return result;
    }

    // DSU find with path compression
    private static int find(int[] parent, int x) {
        if (parent[x] != x) {
            parent[x] = find(parent, parent[x]);
        }
        return parent[x];
    }

    // DSU union by rank
    private static void union(int[] parent, int[] rank, int x, int y) {
        int rx = find(parent, x);
        int ry = find(parent, y);
        if (rx == ry) {
            return;
        }
        if (rank[rx] < rank[ry]) {
            parent[rx] = ry;
        } else if (rank[rx] > rank[ry]) {
            parent[ry] = rx;
        } else {
            parent[ry] = rx;
            rank[rx]++;
        }
    }
}
