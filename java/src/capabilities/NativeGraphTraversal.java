package capabilities;

import java.util.*;

public class NativeGraphTraversal {

    public static class Edge {
        public final String from;
        public final String to;

        public Edge(String from, String to) {
            this.from = from;
            this.to = to;
        }

        @Override
        public String toString() {
            return from + " -> " + to;
        }
    }

    public static class Graph {
        private final List<String> nodes;
        private final Map<String, List<String>> adj;
        private final boolean directed;

        /**
         * Constructs an immutable graph with the given nodes and edges.
         * Nodes preserve insertion order (stable order).
         * Duplicate edges cause IllegalArgumentException.
         * All edge endpoints must be present in nodes.
         *
         * @param nodes    list of node identifiers (no duplicates)
         * @param edges    list of edges
         * @param directed true if graph is directed, false for undirected
         */
    public Graph(List<String> nodes, List<Edge> edges, boolean directed) {
        // Validate and deduplicate nodes, preserving order
        LinkedHashSet<String> nodeSet = new LinkedHashSet<>(nodes);
        if (nodeSet.size() != nodes.size()) {
            throw new IllegalArgumentException("Duplicate nodes in list");
        }
        this.nodes = new ArrayList<>(nodeSet);
        this.directed = directed;
        this.adj = new LinkedHashMap<>();
        for (String node : this.nodes) {
            adj.put(node, new ArrayList<>());
        }

        // Validate edges and detect duplicates using pair keys to avoid delimiter collisions
        Set<List<String>> edgeKeys = new HashSet<>();
        for (Edge e : edges) {
            if (!adj.containsKey(e.from) || !adj.containsKey(e.to)) {
                throw new IllegalArgumentException("Edge node not in graph: " + e);
            }
            List<String> key;
            if (directed) {
                key = Arrays.asList(e.from, e.to);
            } else {
                // Normalise order so (a,b) and (b,a) are the same undirected edge
                if (e.from.compareTo(e.to) <= 0) {
                    key = Arrays.asList(e.from, e.to);
                } else {
                    key = Arrays.asList(e.to, e.from);
                }
            }
            if (edgeKeys.contains(key)) {
                throw new IllegalArgumentException("Duplicate edge: " + e);
            }
            edgeKeys.add(key);

            adj.get(e.from).add(e.to);
            if (!directed && !e.from.equals(e.to)) {
                adj.get(e.to).add(e.from);
            }
        }
    }
        public List<String> getNodes() {
            return Collections.unmodifiableList(nodes);
        }

        public boolean isDirected() {
            return directed;
        }

        public List<String> neighbors(String node) {
            List<String> n = adj.get(node);
            if (n == null) {
                throw new IllegalArgumentException("Node not in graph: " + node);
            }
            return Collections.unmodifiableList(n);
        }

        // ---------- traversal results ----------

        public static class BfsResult {
            private final List<String> visitOrder;
            private final Map<String, String> parent;
            private final Map<String, Integer> depth;

            BfsResult(List<String> visitOrder, Map<String, String> parent, Map<String, Integer> depth) {
                this.visitOrder = Collections.unmodifiableList(visitOrder);
                this.parent = Collections.unmodifiableMap(parent);
                this.depth = Collections.unmodifiableMap(depth);
            }

            public List<String> visitOrder() { return visitOrder; }
            public Map<String, String> parent() { return parent; }
            public Map<String, Integer> depth() { return depth; }

            /** Returns shortest path from source to target, or empty list if unreachable. */
            public List<String> shortestPath(String target) {
                if (!parent.containsKey(target)) return Collections.emptyList();
                List<String> path = new ArrayList<>();
                for (String at = target; at != null; at = parent.get(at)) {
                    path.add(at);
                }
                Collections.reverse(path);
                return path;
            }
        }

        public static class DfsResult {
            private final List<String> visitOrder;
            private final Map<String, String> parent;
            private final Map<String, Integer> depth;

            DfsResult(List<String> visitOrder, Map<String, String> parent, Map<String, Integer> depth) {
                this.visitOrder = Collections.unmodifiableList(visitOrder);
                this.parent = Collections.unmodifiableMap(parent);
                this.depth = Collections.unmodifiableMap(depth);
            }

            public List<String> visitOrder() { return visitOrder; }
            public Map<String, String> parent() { return parent; }
            public Map<String, Integer> depth() { return depth; }
        }

        // ---------- traversal algorithms ----------

        public BfsResult bfs(String source) {
            if (!adj.containsKey(source)) {
                throw new IllegalArgumentException("Source not in graph: " + source);
            }
            Map<String, String> parent = new LinkedHashMap<>();
            Map<String, Integer> depth = new LinkedHashMap<>();
            List<String> visitOrder = new ArrayList<>();
            Queue<String> queue = new LinkedList<>();
            Set<String> visited = new HashSet<>();

            queue.add(source);
            visited.add(source);
            parent.put(source, null);
            depth.put(source, 0);

            while (!queue.isEmpty()) {
                String current = queue.poll();
                visitOrder.add(current);
                for (String neighbor : adj.get(current)) {
                    if (!visited.contains(neighbor)) {
                        visited.add(neighbor);
                        parent.put(neighbor, current);
                        depth.put(neighbor, depth.get(current) + 1);
                        queue.add(neighbor);
                    }
                }
            }
            return new BfsResult(visitOrder, parent, depth);
        }

        public DfsResult dfs(String source) {
            if (!adj.containsKey(source)) {
                throw new IllegalArgumentException("Source not in graph: " + source);
            }
            Map<String, String> parent = new LinkedHashMap<>();
            Map<String, Integer> depth = new LinkedHashMap<>();
            List<String> visitOrder = new ArrayList<>();
            Deque<String> stack = new ArrayDeque<>();
            Set<String> visited = new HashSet<>();

            stack.push(source);
            parent.put(source, null);
            depth.put(source, 0);

            while (!stack.isEmpty()) {
                String current = stack.pop();
                if (!visited.contains(current)) {
                    visited.add(current);
                    visitOrder.add(current);
                    // Push neighbours in reverse order to preserve adjacency order
                    List<String> neighbors = adj.get(current);
                    for (int i = neighbors.size() - 1; i >= 0; i--) {
                        String neighbor = neighbors.get(i);
                        if (!visited.contains(neighbor)) {
                            parent.put(neighbor, current);
                            depth.put(neighbor, depth.get(current) + 1);
                            stack.push(neighbor);
                        }
                    }
                }
            }
            return new DfsResult(visitOrder, parent, depth);
        }
    }
}
