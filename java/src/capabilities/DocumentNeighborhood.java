package capabilities;

import java.io.IOException;
import java.util.*;
import java.util.regex.*;

/**
 * Builds graph neighborhoods of actual linked document references and lexical search results.
 * Separates explicit Markdown links from lexical associations, provides exact provenance per edge,
 * bounded selected passage graph, marks unresolved links, and supports traversal using BFS/DFS.
 */
public final class DocumentNeighborhood {
    private DocumentNeighborhood() {}

    /** Provenance-bearing edge information. */
    public static final class EdgeInfo {
        public final String from;
        public final String to;
        public final String type; // "link" or "lexical"
        public final String provenance;

        public EdgeInfo(String from, String to, String type, String provenance) {
            this.from = from;
            this.to = to;
            this.type = type;
            this.provenance = provenance;
        }

        @Override
        public String toString() {
            return from + " --[" + type + ": " + provenance + "]--> " + to;
        }
    }

    /** Result containing a directed graph, edge details, and unresolved link set. */
    public static final class NeighborhoodResult {
        public final NativeGraphTraversal.Graph graph;
        public final List<EdgeInfo> edges;
        public final Set<String> unresolved;

        public NeighborhoodResult(NativeGraphTraversal.Graph graph, List<EdgeInfo> edges, Set<String> unresolved) {
            this.graph = graph;
            this.edges = Collections.unmodifiableList(edges);
            this.unresolved = Collections.unmodifiableSet(unresolved);
        }
    }

    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\(([^)]+)\\)");

    /**
     * Extracts explicit Markdown links [text](url) from the given body.
     * Returns edges with type "link" and provenance set to the link text.
     */
    public static List<EdgeInfo> extractMarkdownLinks(String body, String sourceId) {
        List<EdgeInfo> links = new ArrayList<>();
        Matcher m = LINK.matcher(body);
        while (m.find()) {
            String text = m.group(1);
            String url = m.group(2);
            links.add(new EdgeInfo(sourceId, url, "link", text));
        }
        return links;
    }

    /**
     * Creates lexical association edges from search results.
     * Each hit yields an edge with type "lexical" and provenance set to the matched terms.
     */
    public static List<EdgeInfo> lexicalAssociations(String sourceId, List<String> terms,
                                                       List<Map<String, Object>> searchResults) {
        List<EdgeInfo> edges = new ArrayList<>();
        for (Map<String, Object> hit : searchResults) {
            String targetId = String.valueOf(hit.get("id"));
            String matched = hit.containsKey("matched") ? (String) hit.get("matched") : "";
            edges.add(new EdgeInfo(sourceId, targetId, "lexical", matched));
        }
        return edges;
    }

    /**
     * Builds a complete neighborhood graph from a document body and a corpus.
     * Extracts Markdown links, derives lexical terms via CorpusExploration.passageWords,
     * searches the corpus for those terms, and assembles a directed graph.
     * External URLs (http, https, #, mailto) are marked as unresolved.
     * The graph is bounded by the given limit.
     */
    public static NeighborhoodResult buildNeighborhood(String body, String sourceId,
                                                       NativeCorpus corpus, int limit) throws IOException {
        List<EdgeInfo> edges = new ArrayList<>();
        Set<String> unresolved = new LinkedHashSet<>();

        // Explicit Markdown links
        List<EdgeInfo> linkEdges = extractMarkdownLinks(body, sourceId);
        for (EdgeInfo e : linkEdges) {
            if (e.to.startsWith("http://") || e.to.startsWith("https://") ||
                e.to.startsWith("#") || e.to.startsWith("mailto:")) {
                unresolved.add(e.to);
            }
            edges.add(e);
        }

        // Lexical associations via passage words and corpus search
        List<String> words = CorpusExploration.passageWords(body, 8);
        List<String> terms = new ArrayList<>();
        for (String w : words) {
            if (!w.isBlank()) terms.add(w);
        }
        if (!terms.isEmpty()) {
            List<Map<String, Object>> searchResults = CorpusExploration.neighborhood(corpus, terms, limit);
            edges.addAll(lexicalAssociations(sourceId, terms, searchResults));
        }

        // Build directed graph, deduplicating edges by endpoint pair
        Set<String> nodeSet = new LinkedHashSet<>();
        nodeSet.add(sourceId);
        List<NativeGraphTraversal.Edge> graphEdges = new ArrayList<>();
        Set<String> seenEdges = new HashSet<>();
        for (EdgeInfo e : edges) {
            nodeSet.add(e.from);
            nodeSet.add(e.to);
            String key = e.from + "->" + e.to;
            if (seenEdges.add(key)) {
                graphEdges.add(new NativeGraphTraversal.Edge(e.from, e.to));
            }
        }
        List<String> nodes = new ArrayList<>(nodeSet);
        NativeGraphTraversal.Graph graph = new NativeGraphTraversal.Graph(nodes, graphEdges, true);
        return new NeighborhoodResult(graph, edges, unresolved);
    }
}
