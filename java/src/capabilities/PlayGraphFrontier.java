package capabilities;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.ArrayDeque;
import java.util.Queue;

/**
 * Directed BFS frontier exploration.
 * <p>Intended design: compute shortest distances via BFS, then collect nodes
 * within depth, sort by distance then node ID.  This is simple and correct;
 * level‑by‑level sorting would be equivalent but more code.</p>
 */
public final class PlayGraphFrontier {

    /**
     * Returns all nodes reachable from {@code start} via directed edges,
     * within at most {@code depth} hops (inclusive), ordered by increasing
     * hop distance then ascending node ID.  The start node is always included.
     *
     * @param nodes  number of nodes (must be &gt; 0)
     * @param edges  directed edges, each as [from, to] (must be non‑null)
     * @param start  starting node index (0‑based, must be in [0, nodes‑1])
     * @param depth  maximum hop distance (must be &ge; 0)
     * @return array of node IDs satisfying the criteria
     * @throws IllegalArgumentException if any input is invalid
     */
    public static int[] within(int nodes, int[][] edges, int start, int depth) {
        // ---------- validation ----------
        if (nodes <= 0) {
            throw new IllegalArgumentException("nodes must be positive, got " + nodes);
        }
        if (edges == null) {
            throw new IllegalArgumentException("edges must not be null");
        }
        if (start < 0 || start >= nodes) {
            throw new IllegalArgumentException(
                "start " + start + " out of range [0, " + (nodes - 1) + "]");
        }
        if (depth < 0) {
            throw new IllegalArgumentException("depth must be >= 0, got " + depth);
        }
        for (int i = 0; i < edges.length; i++) {
            int[] e = edges[i];
            if (e == null || e.length != 2) {
                throw new IllegalArgumentException(
                    "edge " + i + " must be an int[2], got " + Arrays.toString(e));
            }
            int from = e[0], to = e[1];
            if (from < 0 || from >= nodes || to < 0 || to >= nodes) {
                throw new IllegalArgumentException(
                    "edge " + i + " contains out‑of‑range node: [" + from + ", " + to + "]");
            }
        }

        // ---------- adjacency list ----------
        @SuppressWarnings("unchecked")
        List<Integer>[] adj = new List[nodes];
        for (int i = 0; i < nodes; i++) {
            adj[i] = new ArrayList<>();
        }
        for (int[] e : edges) {
            adj[e[0]].add(e[1]);
        }

        // ---------- BFS distance computation ----------
        int[] dist = new int[nodes];
        Arrays.fill(dist, -1);
        dist[start] = 0;
        Queue<Integer> q = new ArrayDeque<>();
        q.add(start);

        while (!q.isEmpty()) {
            int u = q.poll();
            int nextDist = dist[u] + 1;
            for (int v : adj[u]) {
                if (dist[v] == -1) {
                    dist[v] = nextDist;
                    q.add(v);
                }
            }
        }

        // ---------- collect and sort ----------
        List<Integer> resultList = new ArrayList<>();
        for (int i = 0; i < nodes; i++) {
            if (dist[i] != -1 && dist[i] <= depth) {
                resultList.add(i);
            }
        }

        resultList.sort(Comparator.comparingInt((Integer i) -> dist[i])
                                  .thenComparingInt(i -> i));

        int[] result = new int[resultList.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = resultList.get(i);
        }
        return result;
    }
}