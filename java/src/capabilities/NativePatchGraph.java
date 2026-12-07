package capabilities;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Typed patch graph executor using Flowtext's named port and ordered-contribution semantics.
 * <p>
 * Executes a directed acyclic graph of {@link NativeOperation.Operation} nodes,
 * validating port kinds, required inputs, and detecting cycles/recursion.
 * Produces a deterministic topological step trace with bounded counts and cancellation support.
 */
public final class NativePatchGraph {

    /** Maximum number of nodes allowed in a single graph execution. */
    public static final int MAX_NODES = 1000;
    /** Maximum number of edges allowed. */
    public static final int MAX_EDGES = 5000;
    /** Maximum number of values stored per node output (prevents unbounded accumulation). */
    public static final int MAX_VALUES_PER_NODE = 100;

    /** Graph definition: list of nodes and edges. */
    public record GraphDefinition(List<NodeDef> nodes, List<EdgeDef> edges) {
        public GraphDefinition {
            nodes = List.copyOf(nodes);
            edges = List.copyOf(edges);
        }
    }

    /** Node definition: unique id, operation name, and optional configuration. */
    public record NodeDef(String id, String operationName, Map<String, Object> config) {
        public NodeDef(String id, String operationName) {
            this(id, operationName, Map.of());
        }
        public NodeDef {
            id = Objects.requireNonNull(id);
            operationName = Objects.requireNonNull(operationName);
            config = config == null ? Map.of() : Map.copyOf(config);
        }
    }

    /** Edge definition: source node/port to target node/port. */
    public record EdgeDef(String sourceNodeId, String sourcePort, String targetNodeId, String targetPort) {
        public EdgeDef {
            sourceNodeId = Objects.requireNonNull(sourceNodeId);
            sourcePort = Objects.requireNonNull(sourcePort);
            targetNodeId = Objects.requireNonNull(targetNodeId);
            targetPort = Objects.requireNonNull(targetPort);
        }
    }

    /** Result of a single node execution step. */
    public record StepResult(String nodeId, Map<String, Object> inputs, Map<String, Object> outputs,
                             boolean success, String failureReason) {}

    /** Overall execution result: success flag, final outputs (from nodes with no outgoing edges), trace, and error. */
    public record ExecutionResult(boolean success, Map<String, Object> outputs, List<StepResult> trace,
                                  String errorMessage) {}

    /** Cancellation token. */
    public interface CancellationToken {
        boolean isCancelled();
    }

    /** Simple cancellation token backed by an AtomicBoolean. */
    public static class SimpleCancellationToken implements CancellationToken {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        public void cancel() { cancelled.set(true); }
        @Override public boolean isCancelled() { return cancelled.get(); }
    }

    /**
     * Execute a patch graph.
     *
     * @param graph      the graph definition
     * @param operations map of operation name to {@link NativeOperation.Operation}
     * @param inputs     initial inputs keyed by node id (for INPUT nodes) or global? We treat inputs as node-specific.
     *                   For simplicity, we expect inputs to be provided per node via a map from node id to input map.
     *                   Alternatively, we can have a global input map that feeds nodes with no incoming edges.
     *                   We'll use a global input map that is assigned to nodes that have no incoming edges for a given port.
     * @param token      cancellation token
     * @return execution result
     */
    public static ExecutionResult execute(GraphDefinition graph,
                                          Map<String, NativeOperation.Operation> operations,
                                          Map<String, Map<String, Object>> inputs,
                                          CancellationToken token) {
        // Validate bounds
        if (graph.nodes().size() > MAX_NODES) {
            return failure("Graph exceeds maximum node count: " + graph.nodes().size() + " > " + MAX_NODES);
        }
        if (graph.edges().size() > MAX_EDGES) {
            return failure("Graph exceeds maximum edge count: " + graph.edges().size() + " > " + MAX_EDGES);
        }

        // Build node map
        Map<String, NodeDef> nodeMap = new HashMap<>();
        for (NodeDef nd : graph.nodes()) {
            if (nodeMap.containsKey(nd.id())) {
                return failure("Duplicate node id: " + nd.id());
            }
            nodeMap.put(nd.id(), nd);
        }

        // Validate edges reference existing nodes and ports
        for (EdgeDef edge : graph.edges()) {
            NodeDef src = nodeMap.get(edge.sourceNodeId());
            NodeDef tgt = nodeMap.get(edge.targetNodeId());
            if (src == null) {
                return failure("Edge references unknown source node: " + edge.sourceNodeId());
            }
            if (tgt == null) {
                return failure("Edge references unknown target node: " + edge.targetNodeId());
            }
            NativeOperation.Operation srcOp = operations.get(src.operationName());
            NativeOperation.Operation tgtOp = operations.get(tgt.operationName());
            if (srcOp == null) {
                return failure("Unknown operation for source node " + src.id() + ": " + src.operationName());
            }
            if (tgtOp == null) {
                return failure("Unknown operation for target node " + tgt.id() + ": " + tgt.operationName());
            }
            // Validate source port exists and kind matches target port
            NativeOperation.Port srcPort = findPort(srcOp.descriptor().outputs(), edge.sourcePort());
            if (srcPort == null) {
                return failure("Source node " + src.id() + " has no output port: " + edge.sourcePort());
            }
            NativeOperation.Port tgtPort = findPort(tgtOp.descriptor().inputs(), edge.targetPort());
            if (tgtPort == null) {
                return failure("Target node " + tgt.id() + " has no input port: " + edge.targetPort());
            }
            if (srcPort.kind() != tgtPort.kind()) {
                return failure("Port kind mismatch: source " + src.id() + "." + edge.sourcePort() + " (" + srcPort.kind()
                        + ") vs target " + tgt.id() + "." + edge.targetPort() + " (" + tgtPort.kind() + ")");
            }
        }

        // Build adjacency and indegree
        Map<String, List<EdgeDef>> outgoing = new HashMap<>();
        Map<String, List<EdgeDef>> incoming = new HashMap<>();
        Map<String, Integer> indegree = new HashMap<>();
        for (NodeDef nd : graph.nodes()) {
            outgoing.put(nd.id(), new ArrayList<>());
            incoming.put(nd.id(), new ArrayList<>());
            indegree.put(nd.id(), 0);
        }
        for (EdgeDef edge : graph.edges()) {
            outgoing.get(edge.sourceNodeId()).add(edge);
            incoming.get(edge.targetNodeId()).add(edge);
            indegree.merge(edge.targetNodeId(), 1, Integer::sum);
        }

        // Topological sort (Kahn's algorithm)
        List<String> order = new ArrayList<>();
        Queue<String> queue = new LinkedList<>();
        for (Map.Entry<String, Integer> entry : indegree.entrySet()) {
            if (entry.getValue() == 0) {
                queue.add(entry.getKey());
            }
        }
        while (!queue.isEmpty()) {
            if (token.isCancelled()) {
                return failure("Execution cancelled");
            }
            String nodeId = queue.poll();
            order.add(nodeId);
            for (EdgeDef edge : outgoing.get(nodeId)) {
                int newDegree = indegree.get(edge.targetNodeId()) - 1;
                indegree.put(edge.targetNodeId(), newDegree);
                if (newDegree == 0) {
                    queue.add(edge.targetNodeId());
                }
            }
        }
        if (order.size() != graph.nodes().size()) {
            return failure("Graph contains a cycle");
        }

        // Execute nodes in topological order
        Map<String, Map<String, Object>> nodeOutputs = new HashMap<>();
        List<StepResult> trace = new ArrayList<>();
        Map<String, Object> finalOutputs = new HashMap<>();

        for (String nodeId : order) {
            if (token.isCancelled()) {
                return failure("Execution cancelled at node: " + nodeId);
            }
            NodeDef nd = nodeMap.get(nodeId);
            NativeOperation.Operation op = operations.get(nd.operationName());

            // Collect inputs from incoming edges
            Map<String, Object> nodeInputs = new HashMap<>();
            // First, apply any provided inputs for this node (e.g., from global inputs map)
            Map<String, Object> providedInputs = inputs.getOrDefault(nodeId, Map.of());
            nodeInputs.putAll(providedInputs);

            // Then, collect from edges
            Map<String, List<Map.Entry<String, Object>>> contributions = new HashMap<>();
            for (EdgeDef edge : incoming.get(nodeId)) {
                Map<String, Object> srcOutputs = nodeOutputs.get(edge.sourceNodeId());
                if (srcOutputs == null) {
                    return failure("Source node " + edge.sourceNodeId() + " has no outputs (should not happen)");
                }
                Object value = srcOutputs.get(edge.sourcePort());
                if (value == null) {
                    return failure("Source node " + edge.sourceNodeId() + " output port " + edge.sourcePort() + " produced null");
                }
                contributions.computeIfAbsent(edge.targetPort(), k -> new ArrayList<>())
                        .add(new AbstractMap.SimpleEntry<>(edge.sourceNodeId() + "." + edge.sourcePort(), value));
            }

            // Merge contributions per target port (ordered-contribution semantics)
            for (Map.Entry<String, List<Map.Entry<String, Object>>> entry : contributions.entrySet()) {
                String portName = entry.getKey();
                List<Map.Entry<String, Object>> contribs = entry.getValue();
                if (contribs.size() == 1) {
                    nodeInputs.put(portName, contribs.get(0).getValue());
                } else {
                    // Multiple contributions: concatenate with provenance
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < contribs.size(); i++) {
                        if (i > 0) sb.append("\n\n");
                        sb.append("[SOURCE: ").append(contribs.get(i).getKey()).append("]\n");
                        sb.append(contribs.get(i).getValue().toString());
                    }
                    nodeInputs.put(portName, sb.toString());
                }
            }

            // Validate required input ports
            for (NativeOperation.Port port : op.descriptor().inputs()) {
                if (port.required() && !nodeInputs.containsKey(port.name())) {
                    return failure("Required input port '" + port.name() + "' not provided for node " + nodeId);
                }
            }

            // Execute operation
            NativeOperation.Result result = op.execute(nodeInputs, nd.config());
            Map<String, Object> outputs = new HashMap<>();
            if (result.isSuccess()) {
                // The operation returns a single value; we need to map it to output ports.
                // For simplicity, assume the operation returns a map of port name to value, or a single value.
                // We'll handle both: if result.value() is a Map, use it; otherwise, assign to first output port.
                Object val = result.value();
                if (val instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> mapVal = (Map<String, Object>) val;
                    outputs.putAll(mapVal);
                } else {
                    // Assign to first output port
                    if (!op.descriptor().outputs().isEmpty()) {
                        outputs.put(op.descriptor().outputs().get(0).name(), val);
                    }
                }
                // Ensure all output ports have at least a null value
                for (NativeOperation.Port port : op.descriptor().outputs()) {
                    outputs.putIfAbsent(port.name(), null);
                }
            } else {
                // Failure: still record outputs as empty, but trace shows failure
                for (NativeOperation.Port port : op.descriptor().outputs()) {
                    outputs.put(port.name(), null);
                }
            }

            // Enforce value count bound
            if (outputs.size() > MAX_VALUES_PER_NODE) {
                return failure("Node " + nodeId + " produced too many output values: " + outputs.size());
            }

            nodeOutputs.put(nodeId, outputs);
            trace.add(new StepResult(nodeId, nodeInputs, outputs, result.isSuccess(), result.failureReason()));

            // If node has no outgoing edges, add its outputs to final outputs
            if (outgoing.get(nodeId).isEmpty()) {
                finalOutputs.putAll(outputs);
            }

            // If operation failed, stop execution
            if (result.isFailure()) {
                return new ExecutionResult(false, finalOutputs, trace, "Node " + nodeId + " failed: " + result.failureReason());
            }
        }

        return new ExecutionResult(true, finalOutputs, trace, null);
    }

    private static NativeOperation.Port findPort(List<NativeOperation.Port> ports, String name) {
        for (NativeOperation.Port p : ports) {
            if (p.name().equals(name)) return p;
        }
        return null;
    }

    private static ExecutionResult failure(String message) {
        return new ExecutionResult(false, Map.of(), List.of(), message);
    }

    // Private constructor to prevent instantiation
    private NativePatchGraph() {}
}