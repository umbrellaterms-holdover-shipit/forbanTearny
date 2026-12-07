package capabilities;

import java.util.*;

/**
 * Graph exploration: directed nonnegative weighted shortest path.
 * <p>Implementation notes:</p>
 * <ul>
 *   <li>Uses Dijkstra's algorithm with a priority queue that breaks ties by node index
 *       (smaller first). When multiple shortest paths exist, the first one discovered
 *       (strictly shorter distance) is kept; equal distances do not update the predecessor.
 *       This yields a deterministic path that tends to be lexicographically smallest.</li>
 *   <li>All numeric inputs are validated for finiteness and range; caller arrays are never modified.</li>
 *   <li>Early exit when the target is popped from the queue.</li>
 * </ul>
 */
public final class PlayGraphWalk {

    private static class Edge {
        final int to;
        final double weight;
        Edge(int to, double weight) {
            this.to = to;
            this.weight = weight;
        }
    }

    private static class NodeDist implements Comparable<NodeDist> {
        final int node;
        final double dist;
        NodeDist(int node, double dist) {
            this.node = node;
            this.dist = dist;
        }
        @Override
        public int compareTo(NodeDist o) {
            int cmp = Double.compare(this.dist, o.dist);
            if (cmp != 0) return cmp;
            return Integer.compare(this.node, o.node);
        }
    }

    /**
     * Shortest path from start to target (inclusive).
     *
     * @param nodes   number of nodes (0 … nodes-1)
     * @param edges   directed edges, each row [from, to]
     * @param weights edge weights, same length as edges, nonnegative finite
     * @param start   source node
     * @param target  destination node
     * @return array of node indices forming a shortest path,
     *         empty if unreachable, singleton if start == target
     * @throws IllegalArgumentException if any input is invalid
     */
    public static int[] shortest(int nodes, int[][] edges, double[] weights,
                                 int start, int target) {
        // ---------- validation ----------
        if (nodes < 0) {
            throw new IllegalArgumentException("nodes must be non-negative: " + nodes);
        }
        if (start < 0 || start >= nodes) {
            throw new IllegalArgumentException("start out of range: " + start);
        }
        if (target < 0 || target >= nodes) {
            throw new IllegalArgumentException("target out of range: " + target);
        }
        if (edges == null) {
            throw new IllegalArgumentException("edges must not be null");
        }
        if (weights == null) {
            throw new IllegalArgumentException("weights must not be null");
        }
        if (edges.length != weights.length) {
            throw new IllegalArgumentException("edges length (" + edges.length
                    + ") != weights length (" + weights.length + ")");
        }
        for (int i = 0; i < edges.length; i++) {
            int[] e = edges[i];
            if (e == null || e.length != 2) {
                throw new IllegalArgumentException("edge " + i + " is not a pair");
            }
            int from = e[0];
            int to   = e[1];
            if (from < 0 || from >= nodes) {
                throw new IllegalArgumentException("edge " + i + " from out of range: " + from);
            }
            if (to < 0 || to >= nodes) {
                throw new IllegalArgumentException("edge " + i + " to out of range: " + to);
            }
            double w = weights[i];
            if (!Double.isFinite(w)) {
                throw new IllegalArgumentException("weight " + i + " is not finite: " + w);
            }
            if (w < 0.0) {
                throw new IllegalArgumentException("weight " + i + " is negative: " + w);
            }
        }

        // ---------- trivial case ----------
        if (start == target) {
            return new int[]{start};
        }

        // ---------- build adjacency list ----------
        @SuppressWarnings("unchecked")
        List<Edge>[] adj = new List[nodes];
        for (int i = 0; i < nodes; i++) {
            adj[i] = new ArrayList<>();
        }
        for (int i = 0; i < edges.length; i++) {
            int from = edges[i][0];
            int to   = edges[i][1];
            double w = weights[i];
            adj[from].add(new Edge(to, w));
        }

        // ---------- Dijkstra ----------
        double[] dist = new double[nodes];
        int[] prev = new int[nodes];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(prev, -1);
        dist[start] = 0.0;

        PriorityQueue<NodeDist> pq = new PriorityQueue<>();
        pq.add(new NodeDist(start, 0.0));

        while (!pq.isEmpty()) {
            NodeDist cur = pq.poll();
            int u = cur.node;
            double d = cur.dist;
            if (d != dist[u]) continue;          // stale entry
            if (u == target) break;              // shortest distance to target found

            for (Edge e : adj[u]) {
                int v = e.to;
                double nd = d + e.weight;
                if (nd < dist[v]) {
                    dist[v] = nd;
                    prev[v] = u;
                    pq.add(new NodeDist(v, nd));
                }
                // equal distance → keep first predecessor (stable tie)
            }
        }

        // ---------- reconstruct path ----------
        if (dist[target] == Double.POSITIVE_INFINITY) {
            return new int[0];                   // unreachable
        }

        // walk backwards from target to start
        int[] path = new int[nodes];             // temporary, max length
        int len = 0;
        int cur = target;
        while (cur != start) {
            path[len++] = cur;
            cur = prev[cur];
            // prev[cur] is guaranteed to be set because reachable
        }
        path[len++] = start;

        // reverse into result
        int[] result = new int[len];
        for (int i = 0; i < len; i++) {
            result[i] = path[len - 1 - i];
        }
        return result;
    }
}
