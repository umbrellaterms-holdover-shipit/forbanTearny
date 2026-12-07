package capabilities;

import java.util.*;

class NativeGraphTraversalTest {

    static int passed = 0;
    static int failed = 0;

    static void assertEquals(Object expected, Object actual, String msg) {
        if (!Objects.equals(expected, actual)) {
            failed++;
            throw new RuntimeException("FAIL: " + msg + " expected=" + expected + " actual=" + actual);
        }
        passed++;
    }

    static void assertTrue(boolean condition, String msg) {
        if (!condition) {
            failed++;
            throw new RuntimeException("FAIL: " + msg);
        }
        passed++;
    }

    static void assertFalse(boolean condition, String msg) {
        assertTrue(!condition, msg);
    }

    static void assertThrows(Class<?> clazz, Runnable r, String msg) {
        try {
            r.run();
            failed++;
            throw new RuntimeException("FAIL: " + msg + " - expected exception " + clazz);
        } catch (Exception e) {
            if (!clazz.isInstance(e)) {
                failed++;
                throw new RuntimeException("FAIL: " + msg + " - wrong exception " + e.getClass(), e);
            }
            passed++;
        }
    }

    static void testDirectedBfsOrder() {
        NativeGraphTraversal.Graph g = new NativeGraphTraversal.Graph(
            Arrays.asList("a", "b", "c", "d"),
            Arrays.asList(
                new NativeGraphTraversal.Edge("a", "b"),
                new NativeGraphTraversal.Edge("a", "c"),
                new NativeGraphTraversal.Edge("b", "d")
            ),
            true
        );
        NativeGraphTraversal.Graph.BfsResult r = g.bfs("a");
        assertEquals(Arrays.asList("a", "b", "c", "d"), r.visitOrder(), "BFS visit order");
        assertEquals(Integer.valueOf(0), r.depth().get("a"), "depth a");
        assertEquals(Integer.valueOf(1), r.depth().get("b"), "depth b");
        assertEquals(Integer.valueOf(1), r.depth().get("c"), "depth c");
        assertEquals(Integer.valueOf(2), r.depth().get("d"), "depth d");
    }

    static void testDisconnectedNodes() {
        NativeGraphTraversal.Graph g = new NativeGraphTraversal.Graph(
            Arrays.asList("a", "b", "c", "d"),
            Arrays.asList(
                new NativeGraphTraversal.Edge("a", "b"),
                new NativeGraphTraversal.Edge("c", "d")
            ),
            true
        );
        NativeGraphTraversal.Graph.BfsResult r = g.bfs("a");
        assertEquals(Arrays.asList("a", "b"), r.visitOrder(), "disconnected visit order");
        assertFalse(r.depth().containsKey("c"), "c not visited");
        assertFalse(r.depth().containsKey("d"), "d not visited");
    }

    static void testShortestPath() {
        NativeGraphTraversal.Graph g = new NativeGraphTraversal.Graph(
            Arrays.asList("a", "b", "c", "d", "e"),
            Arrays.asList(
                new NativeGraphTraversal.Edge("a", "b"),
                new NativeGraphTraversal.Edge("a", "c"),
                new NativeGraphTraversal.Edge("b", "d"),
                new NativeGraphTraversal.Edge("c", "d"),
                new NativeGraphTraversal.Edge("d", "e")
            ),
            false
        );
        NativeGraphTraversal.Graph.BfsResult r = g.bfs("a");
        List<String> path = r.shortestPath("e");
        // Accept any shortest path of length 3 (edges) = 4 nodes
        assertEquals(4, path.size(), "shortest path length");
        assertEquals("a", path.get(0), "path start");
        assertEquals("e", path.get(path.size()-1), "path end");
    }

    static void testShortestPathUnreachable() {
        NativeGraphTraversal.Graph g = new NativeGraphTraversal.Graph(
            Arrays.asList("a", "b", "c"),
            Arrays.asList(new NativeGraphTraversal.Edge("a", "b")),
            true
        );
        NativeGraphTraversal.Graph.BfsResult r = g.bfs("a");
        assertTrue(r.shortestPath("c").isEmpty(), "unreachable path empty");
    }

    static void testDfsOrderDeterministic() {
        NativeGraphTraversal.Graph g = new NativeGraphTraversal.Graph(
            Arrays.asList("x", "y", "z"),
            Arrays.asList(
                new NativeGraphTraversal.Edge("x", "y"),
                new NativeGraphTraversal.Edge("x", "z"),
                new NativeGraphTraversal.Edge("y", "z")
            ),
            true
        );
        NativeGraphTraversal.Graph.DfsResult r = g.dfs("x");
        assertEquals(Arrays.asList("x", "y", "z"), r.visitOrder(), "DFS order");
    }

    static void testCycleAndSelfLoop() {
        NativeGraphTraversal.Graph g = new NativeGraphTraversal.Graph(
            Arrays.asList("a", "b", "c"),
            Arrays.asList(
                new NativeGraphTraversal.Edge("a", "b"),
                new NativeGraphTraversal.Edge("b", "c"),
                new NativeGraphTraversal.Edge("c", "a"),
                new NativeGraphTraversal.Edge("a", "a")
            ),
            true
        );
        NativeGraphTraversal.Graph.BfsResult bfs = g.bfs("a");
        assertEquals(3, bfs.visitOrder().size(), "BFS cycle visit count");
        assertTrue(bfs.visitOrder().containsAll(Arrays.asList("a", "b", "c")), "BFS visited all");
        NativeGraphTraversal.Graph.DfsResult dfs = g.dfs("a");
        assertEquals(3, dfs.visitOrder().size(), "DFS cycle visit count");
        assertTrue(dfs.visitOrder().containsAll(Arrays.asList("a", "b", "c")), "DFS visited all");
    }

    static void testUndirectedBfs() {
        NativeGraphTraversal.Graph g = new NativeGraphTraversal.Graph(
            Arrays.asList("p", "q", "r"),
            Arrays.asList(
                new NativeGraphTraversal.Edge("p", "q"),
                new NativeGraphTraversal.Edge("q", "r")
            ),
            false
        );
        NativeGraphTraversal.Graph.BfsResult r = g.bfs("p");
        assertEquals(Arrays.asList("p", "q", "r"), r.visitOrder(), "undirected BFS order");
        assertEquals(Integer.valueOf(2), r.depth().get("r"), "depth r");
    }

    static void testDuplicateEdgeRejected() {
        assertThrows(IllegalArgumentException.class, () -> {
            new NativeGraphTraversal.Graph(
                Arrays.asList("a", "b"),
                Arrays.asList(
                    new NativeGraphTraversal.Edge("a", "b"),
                    new NativeGraphTraversal.Edge("a", "b")
                ),
                true
            );
        }, "duplicate directed edge");
    }

    static void testUndirectedDuplicateRejected() {
        assertThrows(IllegalArgumentException.class, () -> {
            new NativeGraphTraversal.Graph(
                Arrays.asList("a", "b"),
                Arrays.asList(
                    new NativeGraphTraversal.Edge("a", "b"),
                    new NativeGraphTraversal.Edge("b", "a")
                ),
                false
            );
        }, "undirected duplicate edge");
    }

    static void testNodeValidation() {
        assertThrows(IllegalArgumentException.class, () -> {
            new NativeGraphTraversal.Graph(
                Arrays.asList("a", "b"),
                Arrays.asList(new NativeGraphTraversal.Edge("a", "c")),
                true
            );
        }, "missing node");
    }

    static void testDuplicateNodesInList() {
        assertThrows(IllegalArgumentException.class, () -> {
            new NativeGraphTraversal.Graph(
                Arrays.asList("a", "a"),
                Arrays.asList(),
                true
            );
        }, "duplicate nodes in list");
    }

    public static void main(String[] args) {
        System.out.println("Running NativeGraphTraversalTest...");
        try { testDirectedBfsOrder(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testDisconnectedNodes(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testShortestPath(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testShortestPathUnreachable(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testDfsOrderDeterministic(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testCycleAndSelfLoop(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testUndirectedBfs(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testDuplicateEdgeRejected(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testUndirectedDuplicateRejected(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testNodeValidation(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        try { testDuplicateNodesInList(); } catch (RuntimeException e) { System.out.println(e.getMessage()); }
        System.out.println("Passed: " + passed + ", Failed: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }
}