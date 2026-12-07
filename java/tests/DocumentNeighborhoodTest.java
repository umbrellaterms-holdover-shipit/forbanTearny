package tests;

import capabilities.DocumentNeighborhood;
import capabilities.NativeGraphTraversal;
import java.util.*;

/**
 * Deterministic fixture for DocumentNeighborhood.
 * Tests extraction of Markdown links, lexical associations, graph construction,
 * unresolved link marking, and BFS traversal on the resulting graph.
 * Does not depend on a real NativeCorpus (no filesystem access).
 */
public final class DocumentNeighborhoodTest {
    public static void main(String[] args) {
        // ----- Test extractMarkdownLinks -----
        String body = "Hello [world](http://example.com) and [internal](doc://passage123) " +
                      "and [anchor](#section) and [mail](mailto:user@example.com)";
        List<DocumentNeighborhood.EdgeInfo> links = DocumentNeighborhood.extractMarkdownLinks(body, "source1");
        assert links.size() == 4 : "Expected 4 links, got " + links.size();
        assert links.get(0).type.equals("link") : "Expected type link";
        assert links.get(0).to.equals("http://example.com") : "Expected http://example.com";
        assert links.get(0).provenance.equals("world") : "Expected provenance 'world'";
        assert links.get(1).to.equals("doc://passage123") : "Expected doc://passage123";
        assert links.get(2).to.equals("#section") : "Expected #section";
        assert links.get(3).to.equals("mailto:user@example.com") : "Expected mailto:user@example.com";

        // ----- Test unresolved link detection -----
        Set<String> unresolved = new LinkedHashSet<>();
        for (DocumentNeighborhood.EdgeInfo e : links) {
            if (e.to.startsWith("http://") || e.to.startsWith("https://") ||
                e.to.startsWith("#") || e.to.startsWith("mailto:")) {
                unresolved.add(e.to);
            }
        }
        assert unresolved.size() == 3 : "Expected 3 unresolved, got " + unresolved.size();
        assert unresolved.contains("http://example.com") : "Missing http://example.com";
        assert unresolved.contains("#section") : "Missing #section";
        assert unresolved.contains("mailto:user@example.com") : "Missing mailto:user@example.com";
        assert !unresolved.contains("doc://passage123") : "doc://passage123 should be resolved";

        // ----- Test lexicalAssociations -----
        List<Map<String, Object>> searchResults = new ArrayList<>();
        Map<String, Object> hit1 = new LinkedHashMap<>();
        hit1.put("id", "passage456");
        hit1.put("matched", "term1 · term2");
        searchResults.add(hit1);
        Map<String, Object> hit2 = new LinkedHashMap<>();
        hit2.put("id", "passage789");
        hit2.put("matched", "term3");
        searchResults.add(hit2);

        List<DocumentNeighborhood.EdgeInfo> lexicalEdges =
            DocumentNeighborhood.lexicalAssociations("source1", List.of("term1", "term3"), searchResults);
        assert lexicalEdges.size() == 2 : "Expected 2 lexical edges, got " + lexicalEdges.size();
        assert lexicalEdges.get(0).type.equals("lexical") : "Expected type lexical";
        assert lexicalEdges.get(0).to.equals("passage456") : "Expected passage456";
        assert lexicalEdges.get(0).provenance.equals("term1 · term2") : "Expected provenance 'term1 · term2'";
        assert lexicalEdges.get(1).to.equals("passage789") : "Expected passage789";

        // ----- Build graph from both edge sets and run BFS -----
        List<NativeGraphTraversal.Edge> graphEdges = new ArrayList<>();
        // Use the 4 link edges + 2 lexical edges (only the first two links + all lexical)
        // To keep graph small, use links[0] and links[1] (the first two)
        graphEdges.add(new NativeGraphTraversal.Edge(links.get(0).from, links.get(0).to));
        graphEdges.add(new NativeGraphTraversal.Edge(links.get(1).from, links.get(1).to));
        for (DocumentNeighborhood.EdgeInfo e : lexicalEdges) {
            graphEdges.add(new NativeGraphTraversal.Edge(e.from, e.to));
        }

        List<String> nodeList = new ArrayList<>(Set.of("source1", "http://example.com",
            "doc://passage123", "passage456", "passage789"));
        NativeGraphTraversal.Graph graph = new NativeGraphTraversal.Graph(nodeList, graphEdges, true);

        // Run BFS from source1
        NativeGraphTraversal.Graph.BfsResult bfs = graph.bfs("source1");
        List<String> visitOrder = bfs.visitOrder();
        assert visitOrder.get(0).equals("source1") : "First BFS visit should be source1, got " + visitOrder.get(0);
        // Neighbors in adjacency order: http://example.com, doc://passage123, passage456, passage789
        assert visitOrder.get(1).equals("http://example.com") : "Second BFS visit should be http://example.com, got " + visitOrder.get(1);
        assert visitOrder.get(2).equals("doc://passage123") : "Third BFS visit should be doc://passage123, got " + visitOrder.get(2);
        assert visitOrder.get(3).equals("passage456") : "Fourth BFS visit should be passage456, got " + visitOrder.get(3);
        assert visitOrder.get(4).equals("passage789") : "Fifth BFS visit should be passage789, got " + visitOrder.get(4);

        // Verify depth
        assert bfs.depth().get("source1") == 0 : "Depth of source1 should be 0";
        assert bfs.depth().get("http://example.com") == 1 : "Depth of http://example.com should be 1";
        assert bfs.depth().get("passage456") == 1 : "Depth of passage456 should be 1";

        // Run DFS
        NativeGraphTraversal.Graph.DfsResult dfs = graph.dfs("source1");
        List<String> dfsOrder = dfs.visitOrder();
        // DFS order depends on stack (reverse adjacency insertion)
        assert dfsOrder.get(0).equals("source1") : "First DFS visit should be source1";
        // Should visit one neighbor chain; due to reverse push, first neighbor is passage789
        assert dfsOrder.get(1).equals("passage789") : "Second DFS visit should be passage789, got " + dfsOrder.get(1);
        // No further neighbors from passage789, then passage456, doc://passage123, http://example.com
        assert dfsOrder.get(2).equals("passage456") : "Third DFS visit should be passage456, got " + dfsOrder.get(2);
        assert dfsOrder.get(3).equals("doc://passage123") : "Fourth DFS visit should be doc://passage123, got " + dfsOrder.get(3);
        assert dfsOrder.get(4).equals("http://example.com") : "Fifth DFS visit should be http://example.com, got " + dfsOrder.get(4);

        System.out.println("All DocumentNeighborhoodTest assertions passed.");
    }
}
