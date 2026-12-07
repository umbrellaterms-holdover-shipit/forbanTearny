package tests;

import capabilities.NativeOperation;
import capabilities.NativePatchGraph;
import capabilities.NativePatchGraph.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Standalone test fixture for {@link NativePatchGraph}.
 * <p>Each test method exercises a specific acceptance criterion.
 * All tests are run from {@link #main(String[])} and results are printed to stdout.
 */
public final class NativePatchGraphTest {

    // -----------------------------------------------------------------------
    // Custom assertion error (no JUnit dependency)
    // -----------------------------------------------------------------------
    static final class AssertionError extends RuntimeException {
        AssertionError(String message) { super(message); }
    }

    // -----------------------------------------------------------------------
    // Helper operations
    // -----------------------------------------------------------------------
    private static final NativeOperation.Operation PASSTHROUGH = new NativeOperation.Operation(
        new NativeOperation.Descriptor("passthrough", "Pass input to output",
            List.of(new NativeOperation.Port("input", NativeOperation.ValueKind.TEXT, true, "Input")),
            List.of(new NativeOperation.Port("output", NativeOperation.ValueKind.TEXT, true, "Output"))
        )
    ) {
        @Override
        public NativeOperation.Result execute(Map<String, Object> inputs, Map<String, Object> config) {
            Object val = inputs.get("input");
            return new NativeOperation.Result(true, val, null);
        }
    };

    private static final NativeOperation.Operation FAILING_OP = new NativeOperation.Operation(
        new NativeOperation.Descriptor("fail", "Always fails",
            List.of(new NativeOperation.Port("input", NativeOperation.ValueKind.TEXT, false, "")),
            List.of(new NativeOperation.Port("output", NativeOperation.ValueKind.TEXT, false, ""))
        )
    ) {
        @Override
        public NativeOperation.Result execute(Map<String, Object> inputs, Map<String, Object> config) {
            return new NativeOperation.Result(false, null, "Intentional failure");
        }
    };

    /** Creates an operation with {@code numOutputs} output ports and {@code numInputs} input ports. */
    private static NativeOperation.Operation createManyPortsOp(int numOutputs, int numInputs) {
        List<NativeOperation.Port> outputs = new ArrayList<>();
        for (int i = 0; i < numOutputs; i++) {
            outputs.add(new NativeOperation.Port("out" + i, NativeOperation.ValueKind.TEXT, false, ""));
        }
        List<NativeOperation.Port> inputs = new ArrayList<>();
        for (int i = 0; i < numInputs; i++) {
            inputs.add(new NativeOperation.Port("in" + i, NativeOperation.ValueKind.TEXT, false, ""));
        }
        return new NativeOperation.Operation(
            new NativeOperation.Descriptor("manyports", "", inputs, outputs)
        ) {
            @Override
            public NativeOperation.Result execute(Map<String, Object> inputs, Map<String, Object> config) {
                Map<String, Object> result = new HashMap<>();
                for (int i = 0; i < numOutputs; i++) {
                    result.put("out" + i, inputs.getOrDefault("in" + i, "default"));
                }
                return new NativeOperation.Result(true, result, null);
            }
        };
    }

    // -----------------------------------------------------------------------
    // Execution helper
    // -----------------------------------------------------------------------
    private static ExecutionResult executeGraph(GraphDefinition graph,
                                                Map<String, NativeOperation.Operation> operations,
                                                Map<String, Map<String, Object>> inputs) {
        return NativePatchGraph.execute(graph, operations, inputs, new SimpleCancellationToken());
    }

    // -----------------------------------------------------------------------
    // Assertion helpers
    // -----------------------------------------------------------------------
    private static void assertTrue(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + " expected: " + expected + " but got: " + actual);
        }
    }

    private static void assertNotNull(Object obj, String message) {
        if (obj == null) throw new AssertionError(message);
    }

    // -----------------------------------------------------------------------
    // Test cases
    // -----------------------------------------------------------------------

    /** Edge references a node that does not exist. */
    public static void testMissingNode() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "passthrough")),
            List.of(new EdgeDef("a", "output", "b", "input"))
        );
        ExecutionResult result = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), Map.of());
        assertTrue(!result.success(), "Expected failure for missing node");
        assertTrue(result.errorMessage().contains("unknown target node"),
                   "Error message should mention unknown node");
    }

    /** Edge references a port that does not exist on the source node. */
    public static void testInvalidPort() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "passthrough"), new NodeDef("b", "passthrough")),
            List.of(new EdgeDef("a", "nonexistent", "b", "input"))
        );
        ExecutionResult result = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), Map.of());
        assertTrue(!result.success(), "Expected failure for invalid port");
        assertTrue(result.errorMessage().contains("no output port"),
                   "Error message should mention missing output port");
    }

    /** Port kind mismatch between source output and target input. */
    public static void testPortKindMismatch() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "genome_to_tone"), new NodeDef("b", "passage_to_genome")),
            List.of(new EdgeDef("a", "tone", "b", "passage"))
        );
        Map<String, NativeOperation.Operation> ops = Map.of(
            "genome_to_tone", NativeOperation.GENOME_TO_TONE,
            "passage_to_genome", NativeOperation.PASSAGE_TO_GENOME
        );
        ExecutionResult result = executeGraph(graph, ops, Map.of());
        assertTrue(!result.success(), "Expected failure for port kind mismatch");
        assertTrue(result.errorMessage().contains("Port kind mismatch"),
                   "Error message should mention port kind mismatch");
    }

    /** Graph contains a directed cycle. */
    public static void testCycle() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "passthrough"), new NodeDef("b", "passthrough")),
            List.of(
                new EdgeDef("a", "output", "b", "input"),
                new EdgeDef("b", "output", "a", "input")
            )
        );
        ExecutionResult result = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), Map.of());
        assertTrue(!result.success(), "Expected failure for cycle");
        assertTrue(result.errorMessage().contains("cycle"),
                   "Error message should mention cycle");
    }

    /** Graph exceeds maximum node count. */
    public static void testBoundedNodeCount() {
        List<NodeDef> nodes = new ArrayList<>();
        for (int i = 0; i < NativePatchGraph.MAX_NODES + 1; i++) {
            nodes.add(new NodeDef("n" + i, "passthrough"));
        }
        GraphDefinition graph = new GraphDefinition(nodes, List.of());
        ExecutionResult result = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), Map.of());
        assertTrue(!result.success(), "Expected failure for exceeding node count");
        assertTrue(result.errorMessage().contains("exceeds maximum node count"),
                   "Error message should mention node count");
    }

    /** Graph exceeds maximum edge count. */
    public static void testBoundedEdgeCount() {
        int numEdges = NativePatchGraph.MAX_EDGES + 1;
        NativeOperation.Operation srcOp = createManyPortsOp(numEdges, 0);
        NativeOperation.Operation tgtOp = createManyPortsOp(0, numEdges);
        List<EdgeDef> edges = new ArrayList<>();
        for (int i = 0; i < numEdges; i++) {
            edges.add(new EdgeDef("src", "out" + i, "tgt", "in" + i));
        }
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("src", "srcOp"), new NodeDef("tgt", "tgtOp")),
            edges
        );
        ExecutionResult result = executeGraph(graph,
            Map.of("srcOp", srcOp, "tgtOp", tgtOp), Map.of());
        assertTrue(!result.success(), "Expected failure for exceeding edge count");
        assertTrue(result.errorMessage().contains("exceeds maximum edge count"),
                   "Error message should mention edge count");
    }

    /** Node produces more values than MAX_VALUES_PER_NODE. */
    public static void testBoundedValueCount() {
        int numOutputs = NativePatchGraph.MAX_VALUES_PER_NODE + 1;
        NativeOperation.Operation op = createManyPortsOp(numOutputs, 0);
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "op")),
            List.of()
        );
        ExecutionResult result = executeGraph(graph, Map.of("op", op), Map.of());
        assertTrue(!result.success(), "Expected failure for exceeding value count");
        assertTrue(result.errorMessage().contains("too many output values"),
                   "Error message should mention too many output values");
    }

    /** Cancellation before execution prevents any work. */
    public static void testCancellation() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "passthrough")),
            List.of()
        );
        SimpleCancellationToken token = new SimpleCancellationToken();
        token.cancel();
        ExecutionResult result = NativePatchGraph.execute(graph,
            Map.of("passthrough", PASSTHROUGH), Map.of(), token);
        assertTrue(!result.success(), "Expected failure due to cancellation");
        assertTrue(result.errorMessage().contains("cancelled"),
                   "Error message should mention cancellation");
    }

    /** Multiple edges to the same target port are concatenated with provenance. */
    public static void testBranchedInputs() {
        GraphDefinition graph = new GraphDefinition(
            List.of(
                new NodeDef("src1", "passthrough"),
                new NodeDef("src2", "passthrough"),
                new NodeDef("tgt", "passthrough")
            ),
            List.of(
                new EdgeDef("src1", "output", "tgt", "input"),
                new EdgeDef("src2", "output", "tgt", "input")
            )
        );
        Map<String, Map<String, Object>> inputs = Map.of(
            "src1", Map.of("input", "Hello"),
            "src2", Map.of("input", "World")
        );
        ExecutionResult result = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), inputs);
        assertTrue(result.success(), "Expected success");
        StepResult tgtStep = result.trace().stream()
            .filter(s -> s.nodeId().equals("tgt"))
            .findFirst().orElse(null);
        assertNotNull(tgtStep, "Trace should include tgt node");
        Object inputValue = tgtStep.inputs().get("input");
        assertNotNull(inputValue, "Input should be present");
        String expected = "[SOURCE: src1.output]\nHello\n\n[SOURCE: src2.output]\nWorld";
        assertEquals(expected, inputValue.toString(), "Branched inputs should be concatenated with provenance");
    }

    /** Required input port not provided leads to failure. */
    public static void testRequiredInputMissing() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "passthrough")),
            List.of()
        );
        ExecutionResult result = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), Map.of());
        assertTrue(!result.success(), "Expected failure for missing required input");
        assertTrue(result.errorMessage().contains("Required input port"),
                   "Error message should mention required input");
    }

    /** Operation that fails stops execution and records the failure. */
    public static void testOperationFailure() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "fail")),
            List.of()
        );
        ExecutionResult result = executeGraph(graph, Map.of("fail", FAILING_OP), Map.of());
        assertTrue(!result.success(), "Expected failure");
        assertTrue(result.errorMessage().contains("failed"),
                   "Error message should mention failure");
        StepResult step = result.trace().get(0);
        assertTrue(!step.success(), "Step should indicate failure");
        assertEquals("Intentional failure", step.failureReason(), "Failure reason should match");
    }

    /** Execution trace is deterministic for the same graph and inputs. */
    public static void testDeterministicTrace() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "passthrough"), new NodeDef("b", "passthrough")),
            List.of(new EdgeDef("a", "output", "b", "input"))
        );
        Map<String, Map<String, Object>> inputs = Map.of("a", Map.of("input", "test"));
        ExecutionResult result1 = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), inputs);
        ExecutionResult result2 = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), inputs);
        assertTrue(result1.success() && result2.success(), "Both should succeed");
        List<StepResult> trace1 = result1.trace();
        List<StepResult> trace2 = result2.trace();
        assertEquals(trace1.size(), trace2.size(), "Trace sizes should match");
        for (int i = 0; i < trace1.size(); i++) {
            StepResult s1 = trace1.get(i);
            StepResult s2 = trace2.get(i);
            assertEquals(s1.nodeId(), s2.nodeId(), "Node id should match");
            assertEquals(s1.inputs(), s2.inputs(), "Inputs should match");
            assertEquals(s1.outputs(), s2.outputs(), "Outputs should match");
            assertEquals(s1.success(), s2.success(), "Success should match");
        }
    }

    /** Simple linear graph executes successfully and produces correct outputs. */
    public static void testSimpleGraph() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "passthrough"), new NodeDef("b", "passthrough")),
            List.of(new EdgeDef("a", "output", "b", "input"))
        );
        Map<String, Map<String, Object>> inputs = Map.of("a", Map.of("input", "value"));
        ExecutionResult result = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), inputs);
        assertTrue(result.success(), "Expected success");
        Map<String, Object> finalOutputs = result.outputs();
        assertEquals("value", finalOutputs.get("output"), "Final output should be 'value'");
        assertEquals(2, result.trace().size(), "Trace should have 2 steps");
    }

    /** Same operation can be reused in multiple nodes. */
    public static void testReusedOperation() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "passthrough"), new NodeDef("b", "passthrough")),
            List.of()
        );
        Map<String, Map<String, Object>> inputs = Map.of(
            "a", Map.of("input", "first"),
            "b", Map.of("input", "second")
        );
        ExecutionResult result = executeGraph(graph, Map.of("passthrough", PASSTHROUGH), inputs);
        assertTrue(result.success(), "Expected success");
        assertEquals(2, result.trace().size(), "Trace should have 2 steps");
    }

    /** Referencing an operation that is not in the operations map fails. */
    public static void testUnknownOperation() {
        GraphDefinition graph = new GraphDefinition(
            List.of(new NodeDef("a", "nonexistent")),
            List.of()
        );
        ExecutionResult result = executeGraph(graph, Map.of(), Map.of());
        assertTrue(!result.success(), "Expected failure for unknown operation");
        assertTrue(result.errorMessage().contains("Unknown operation"),
                   "Error message should mention unknown operation");
    }

    // -----------------------------------------------------------------------
    // Test runner
    // -----------------------------------------------------------------------
    record TestCase(String name, Runnable test) {}

    public static void main(String[] args) {
        List<TestCase> tests = List.of(
            new TestCase("testMissingNode", NativePatchGraphTest::testMissingNode),
            new TestCase("testInvalidPort", NativePatchGraphTest::testInvalidPort),
            new TestCase("testPortKindMismatch", NativePatchGraphTest::testPortKindMismatch),
            new TestCase("testCycle", NativePatchGraphTest::testCycle),
            new TestCase("testBoundedNodeCount", NativePatchGraphTest::testBoundedNodeCount),
            new TestCase("testBoundedEdgeCount", NativePatchGraphTest::testBoundedEdgeCount),
            new TestCase("testBoundedValueCount", NativePatchGraphTest::testBoundedValueCount),
            new TestCase("testCancellation", NativePatchGraphTest::testCancellation),
            new TestCase("testBranchedInputs", NativePatchGraphTest::testBranchedInputs),
            new TestCase("testRequiredInputMissing", NativePatchGraphTest::testRequiredInputMissing),
            new TestCase("testOperationFailure", NativePatchGraphTest::testOperationFailure),
            new TestCase("testDeterministicTrace", NativePatchGraphTest::testDeterministicTrace),
            new TestCase("testSimpleGraph", NativePatchGraphTest::testSimpleGraph),
            new TestCase("testReusedOperation", NativePatchGraphTest::testReusedOperation),
            new TestCase("testUnknownOperation", NativePatchGraphTest::testUnknownOperation)
        );

        int passed = 0;
        int failed = 0;
        for (TestCase tc : tests) {
            try {
                tc.test().run();
                System.out.println("PASS: " + tc.name());
                passed++;
            } catch (AssertionError e) {
                System.out.println("FAIL: " + tc.name() + " - " + e.getMessage());
                failed++;
            } catch (Exception e) {
                System.out.println("FAIL: " + tc.name() + " threw " + e);
                failed++;
            }
        }
        System.out.println("Results: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // Private constructor to prevent instantiation
    private NativePatchGraphTest() {}
}
