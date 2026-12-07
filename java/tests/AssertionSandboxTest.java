package capabilities;

public class AssertionSandboxTest {
    public static void main(String[] args) {
        // Test 1: satisfiable theory
        java.util.List<AssertionSandbox.Assertion> theory = new java.util.ArrayList<>();
        theory.add(new AssertionSandbox.Assertion("ALL", "p", "q"));
        theory.add(new AssertionSandbox.Assertion("ALL", "q", "r"));
        AssertionSandbox.SolverResult result = AssertionSandbox.checkConsistency(theory);
        if (!result.status.equals("CONSISTENT")) {
            throw new AssertionError("Expected CONSISTENT, got " + result.status);
        }
        System.out.println("Test 1 passed: consistent theory");

        // Test 2: contradictory theory (p ALL q, p SOME_NOT q)
        java.util.List<AssertionSandbox.Assertion> theory2 = new java.util.ArrayList<>();
        theory2.add(new AssertionSandbox.Assertion("ALL", "p", "q"));
        theory2.add(new AssertionSandbox.Assertion("SOME_NOT", "p", "q"));
        result = AssertionSandbox.checkConsistency(theory2);
        if (!result.status.equals("CONTRADICTION")) {
            throw new AssertionError("Expected CONTRADICTION, got " + result.status);
        }
        if (result.unsatCore == null || result.unsatCore.isEmpty()) {
            throw new AssertionError("Expected non-empty unsat core");
        }
        System.out.println("Test 2 passed: contradiction with core");

        // Test 3: unknown due to unsupported proposition
        java.util.List<AssertionSandbox.Assertion> theory3 = new java.util.ArrayList<>();
        theory3.add(new AssertionSandbox.Assertion("ALL", "x", "y"));
        result = AssertionSandbox.checkConsistency(theory3);
        if (!result.status.equals("UNKNOWN")) {
            throw new AssertionError("Expected UNKNOWN, got " + result.status);
        }
        System.out.println("Test 3 passed: unknown for unsupported proposition");

        // Test 4: testAssertion entailment
        java.util.List<AssertionSandbox.Assertion> theory4 = new java.util.ArrayList<>();
        theory4.add(new AssertionSandbox.Assertion("ALL", "p", "q"));
        theory4.add(new AssertionSandbox.Assertion("ALL", "q", "r"));
        String ent = AssertionSandbox.testAssertion(theory4, new AssertionSandbox.Assertion("ALL", "p", "r"));
        if (!ent.equals("ENTAILED")) {
            throw new AssertionError("Expected ENTAILED, got " + ent);
        }
        System.out.println("Test 4 passed: entailment");

        // Test 5: testAssertion refutation
        java.util.List<AssertionSandbox.Assertion> theory5 = new java.util.ArrayList<>();
        theory5.add(new AssertionSandbox.Assertion("ALL", "p", "q"));
        String ref = AssertionSandbox.testAssertion(theory5, new AssertionSandbox.Assertion("SOME_NOT", "p", "q"));
        if (!ref.equals("REFUTED")) {
            throw new AssertionError("Expected REFUTED, got " + ref);
        }
        System.out.println("Test 5 passed: refutation");

        // Test 6: testAssertion undetermined
        java.util.List<AssertionSandbox.Assertion> theory6 = new java.util.ArrayList<>();
        theory6.add(new AssertionSandbox.Assertion("ALL", "p", "q"));
        String und = AssertionSandbox.testAssertion(theory6, new AssertionSandbox.Assertion("ALL", "r", "p"));
        if (!und.equals("UNDETERMINED")) {
            throw new AssertionError("Expected UNDETERMINED, got " + und);
        }
        System.out.println("Test 6 passed: undetermined");

        // Test 7: inconsistent theory
        java.util.List<AssertionSandbox.Assertion> theory7 = new java.util.ArrayList<>();
        theory7.add(new AssertionSandbox.Assertion("ALL", "p", "q"));
        theory7.add(new AssertionSandbox.Assertion("SOME_NOT", "p", "q"));
        String inc = AssertionSandbox.testAssertion(theory7, new AssertionSandbox.Assertion("ALL", "p", "r"));
        if (!inc.equals("INCONSISTENT_THEORY")) {
            throw new AssertionError("Expected INCONSISTENT_THEORY, got " + inc);
        }
        System.out.println("Test 7 passed: inconsistent theory");

        System.out.println("All tests passed.");
    }
}
