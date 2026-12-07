package capabilities;

import java.util.*;

public class AssertionSandbox {
    public static final int MAX_PROPOSITIONS = 3;
    public static final int MAX_ASSERTIONS = 10;
    public static final String[] PROPOSITIONS = {"p", "q", "r"};

    public static class Assertion {
        public final String operator;
        public final String left;
        public final String right;

        public Assertion(String operator, String left, String right) {
            this.operator = operator;
            this.left = left;
            this.right = right;
        }
    }

    public static class SolverResult {
        public final String status;
        public final List<String> unsatCore;
        public final String reason;

        public SolverResult(String status, List<String> unsatCore, String reason) {
            this.status = status;
            this.unsatCore = unsatCore;
            this.reason = reason;
        }

        public SolverResult(String status) {
            this(status, null, null);
        }

        public SolverResult(String status, List<String> unsatCore) {
            this(status, unsatCore, null);
        }

        public SolverResult(String status, String reason) {
            this(status, null, reason);
        }
    }

    private static boolean isValidProposition(String name) {
        for (String p : PROPOSITIONS) {
            if (p.equals(name)) return true;
        }
        return false;
    }

    private static boolean evaluateAssertion(Assertion a, boolean[] assignment) {
        int leftIdx = Arrays.asList(PROPOSITIONS).indexOf(a.left);
        int rightIdx = Arrays.asList(PROPOSITIONS).indexOf(a.right);
        if (leftIdx < 0 || rightIdx < 0) return false;
        boolean leftVal = assignment[leftIdx];
        boolean rightVal = assignment[rightIdx];
        switch (a.operator) {
            case "ALL": return !leftVal || rightVal;
            case "NONE": return !(leftVal && rightVal);
            case "SOME": return leftVal && rightVal;
            case "SOME_NOT": return leftVal && !rightVal;
            default: return false;
        }
    }

    private static boolean satisfiesAll(List<Assertion> assertions, boolean[] assignment) {
        for (Assertion a : assertions) {
            if (!evaluateAssertion(a, assignment)) return false;
        }
        return true;
    }

    private static boolean isSatisfiable(List<Assertion> assertions) {
        int n = PROPOSITIONS.length;
        int total = 1 << n;
        for (int mask = 0; mask < total; mask++) {
            boolean[] assignment = new boolean[n];
            for (int i = 0; i < n; i++) {
                assignment[i] = (mask & (1 << i)) != 0;
            }
            if (satisfiesAll(assertions, assignment)) return true;
        }
        return false;
    }

    private static List<String> computeUnsatCore(List<Assertion> assertions) {
        List<Assertion> remaining = new ArrayList<>(assertions);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 0; i < remaining.size(); i++) {
                List<Assertion> test = new ArrayList<>(remaining);
                test.remove(i);
                if (!isSatisfiable(test)) {
                    remaining.remove(i);
                    changed = true;
                    break;
                }
            }
        }
        List<String> coreIds = new ArrayList<>();
        for (Assertion a : remaining) {
            coreIds.add(String.valueOf(assertions.indexOf(a)));
        }
        return coreIds;
    }

    public static SolverResult checkConsistency(List<Assertion> assertions) {
        if (assertions.size() > MAX_ASSERTIONS) {
            return new SolverResult("UNKNOWN", "Too many assertions");
        }
        for (Assertion a : assertions) {
            if (!isValidProposition(a.left) || !isValidProposition(a.right)) {
                return new SolverResult("UNKNOWN", "Unsupported proposition");
            }
            if (!Arrays.asList("ALL","NONE","SOME","SOME_NOT").contains(a.operator)) {
                return new SolverResult("UNKNOWN", "Unsupported operator");
            }
        }
        if (isSatisfiable(assertions)) {
            return new SolverResult("CONSISTENT");
        } else {
            List<String> core = computeUnsatCore(assertions);
            return new SolverResult("CONTRADICTION", core);
        }
    }

    public static String testAssertion(List<Assertion> theory, Assertion assertion) {
        SolverResult base = checkConsistency(theory);
        if (base.status.equals("CONTRADICTION")) {
            return "INCONSISTENT_THEORY";
        }
        if (base.status.equals("UNKNOWN")) {
            return "UNKNOWN";
        }
        String negOp = negateOperator(assertion.operator);
        Assertion negated = new Assertion(negOp, assertion.left, assertion.right);
        List<Assertion> withNegated = new ArrayList<>(theory);
        withNegated.add(negated);
        SolverResult negative = checkConsistency(withNegated);
        if (negative.status.equals("CONTRADICTION")) {
            return "ENTAILED";
        }
        List<Assertion> withPositive = new ArrayList<>(theory);
        withPositive.add(assertion);
        SolverResult positive = checkConsistency(withPositive);
        if (positive.status.equals("CONTRADICTION")) {
            return "REFUTED";
        }
        if (negative.status.equals("UNKNOWN") || positive.status.equals("UNKNOWN")) {
            return "UNKNOWN";
        }
        return "UNDETERMINED";
    }

    private static String negateOperator(String op) {
        switch (op) {
            case "ALL": return "SOME_NOT";
            case "NONE": return "SOME";
            case "SOME": return "NONE";
            case "SOME_NOT": return "ALL";
            default: return "UNKNOWN";
        }
    }
}
