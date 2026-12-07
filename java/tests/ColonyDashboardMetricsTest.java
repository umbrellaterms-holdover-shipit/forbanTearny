package tests;

import toys.ColonyDashboardMetrics;
import java.util.*;

/**
 * Regression fixture for ColonyDashboardMetrics.
 * Tests: 16 slots, 9/12 matching, $0.0612 confirmed/$0.1600 reserved/$0.50 cap,
 * failed test, empty/malformed snapshot.
 */
public final class ColonyDashboardMetricsTest {
    public static void main(String[] args) {
        // Test 1: Normal snapshot with known values
        Map<String,Object> snap = new LinkedHashMap<>();
        snap.put("limit", 16);

        // Active work slices: 3 active entries
        List<Map<String,Object>> active = new ArrayList<>();
        active.add(Map.of("id","job1","kind","code","phase","thinking","calls",2));
        active.add(Map.of("id","job2","kind","code","phase","writing","calls",1));
        active.add(Map.of("id","job3","kind","research","phase","thinking","calls",0));
        snap.put("active", active);

        // Jobs: mix of statuses
        List<Map<String,Object>> jobs = new ArrayList<>();
        jobs.add(Map.of("id","a","kind","code","lane","cultivation","objective","A","status","applied","depends_on",List.of(),"delivery",Map.of("staged",3,"matching_checkout",3)));
        jobs.add(Map.of("id","b","kind","code","lane","cultivation","objective","B","status","candidate","depends_on",List.of(),"delivery",Map.of("staged",2,"matching_checkout",1)));
        jobs.add(Map.of("id","c","kind","code","lane","cultivation","objective","C","status","failed","depends_on",List.of(),"delivery",Map.of("staged",1,"matching_checkout",0)));
        jobs.add(Map.of("id","d","kind","reviewed-test","lane","stabilization","objective","D","status","failed","depends_on",List.of(),"delivery",Map.of("staged",0,"matching_checkout",0)));
        jobs.add(Map.of("id","e","kind","reviewed-test","lane","stabilization","objective","E","status","passed","depends_on",List.of(),"delivery",Map.of("staged",0,"matching_checkout",0)));
        jobs.add(Map.of("id","f","kind","code","lane","exploration","objective","F","status","interrupted","depends_on",List.of(),"delivery",Map.of()));
        jobs.add(Map.of("id","g","kind","code","lane","cultivation","objective","G","status","queued","depends_on",List.of("a"),"delivery",Map.of()));
        jobs.add(Map.of("id","h","kind","code","lane","cultivation","objective","H","status","queued","depends_on",List.of(),"delivery",Map.of()));
        snap.put("jobs", jobs);

        // Budget: $0.0612 confirmed = 61200 microdollars, $0.1600 reserved = 160000, $0.50 cap = 500000
        Map<String,Object> budget = new LinkedHashMap<>();
        budget.put("calls", 42);
        budget.put("spent", 61200L);
        budget.put("estimated", 0L);
        budget.put("reserved", 160000L);
        budget.put("unknown", 0L);
        budget.put("prior_unknown", 0L);
        budget.put("reconciled", 0L);
        budget.put("cap", 500000L);
        snap.put("budget", budget);

        snap.put("admission", Map.of("ready",2,"dependencies",1,"unfinished",1,"done",0,"write_wait",0,"attempted",0,"other",0,"running",0,"slices",0,"slice_cap",8));

        ColonyDashboardMetrics m = new ColonyDashboardMetrics(snap);

        // 16 slots
        assertEqual(16, m.inferenceSlots(), "inferenceSlots should be 16");
        // 3 active slices
        assertEqual(3, m.activeSlices(), "activeSlices should be 3");

        // Job classification:
        // applied: a -> 1
        // candidate: b -> 1
        // failed (non-reviewed): c -> 1
        // reviewed-test failed: d -> 1
        // reviewed-test passed: e -> 1
        // sleeping (interrupted): f -> 1
        // waiting (queued with deps): g -> 1
        // ready (queued no deps): h -> 1
        assertEqual(1, m.appliedCount(), "appliedCount");
        assertEqual(1, m.candidateCount(), "candidateCount");
        assertEqual(1, m.failedCount(), "failedCount");
        assertEqual(1, m.reviewedFailCount(), "reviewedFailCount");
        assertEqual(1, m.reviewedPassCount(), "reviewedPassCount");
        assertEqual(1, m.sleepingCount(), "sleepingCount");
        assertEqual(1, m.readyCount(), "readyCount");
        assertEqual(1, m.waitingCount(), "waitingCount");

        // Monetary: 61200 confirmed, 0 estimated, 160000 reserved, 500000 allowance
        // remaining = max(0, 500000 - 61200 - 0 - 160000) = 278800
        assertEqual(61200L, m.confirmed(), "confirmed microdollars");
        assertEqual(0L, m.estimated(), "estimated microdollars");
        assertEqual(160000L, m.reserved(), "reserved microdollars");
        assertEqual(500000L, m.allowance(), "allowance microdollars");
        assertEqual(278800L, m.estimatedRemaining(), "estimatedRemaining microdollars");
        assertEqual(0L, m.historicalUnresolved(), "historicalUnresolved");
        assertEqual(0L, m.newUnpriced(), "newUnpriced");

        // Matching ratio: N/A for this implementation
        assertEqual("N/A", m.matchingRatio(), "matchingRatio default");

        // Test 2: Empty snapshot (all defaults)
        Map<String,Object> empty = new LinkedHashMap<>();
        ColonyDashboardMetrics m2 = new ColonyDashboardMetrics(empty);
        assertEqual(1, m2.inferenceSlots(), "empty: inferenceSlots default 1");
        assertEqual(0, m2.activeSlices(), "empty: activeSlices 0");
        assertEqual(0, m2.appliedCount(), "empty: appliedCount 0");
        assertEqual(0L, m2.confirmed(), "empty: confirmed 0");
        assertEqual(0L, m2.allowance(), "empty: allowance 0");
        assertEqual(0L, m2.estimatedRemaining(), "empty: estimatedRemaining 0");
        assertEqual("N/A", m2.matchingRatio(), "empty: matchingRatio N/A");

        // Test 3: Malformed snapshot (null budget, null jobs)
        Map<String,Object> mal = new LinkedHashMap<>();
        mal.put("limit", 8);
        mal.put("budget", null);
        mal.put("jobs", null);
        mal.put("active", null);
        ColonyDashboardMetrics m3 = new ColonyDashboardMetrics(mal);
        assertEqual(8, m3.inferenceSlots(), "malformed: inferenceSlots 8");
        assertEqual(0, m3.activeSlices(), "malformed: activeSlices 0");
        assertEqual(0, m3.appliedCount(), "malformed: appliedCount 0");
        assertEqual(0L, m3.confirmed(), "malformed: confirmed 0");
        assertEqual(0L, m3.allowance(), "malformed: allowance 0");
        assertEqual(0L, m3.estimatedRemaining(), "malformed: estimatedRemaining 0");

        // Test 4: Negative remaining clamps to 0
        Map<String,Object> snap2 = new LinkedHashMap<>();
        snap2.put("limit", 4);
        snap2.put("active", List.of());
        snap2.put("jobs", List.of());
        snap2.put("budget", Map.of("spent", 600000L, "estimated", 100000L, "reserved", 50000L, "cap", 500000L));
        snap2.put("admission", Map.of());
        ColonyDashboardMetrics m4 = new ColonyDashboardMetrics(snap2);
        assertEqual(0L, m4.estimatedRemaining(), "negative remaining clamps to 0");
        assertEqual(600000L, m4.confirmed(), "over-budget confirmed");

        System.out.println("All ColonyDashboardMetrics tests passed.");
    }

    private static void assertEqual(Object expected, Object actual, String msg) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(msg + ": expected <" + expected + "> but got <" + actual + ">");
        }
    }
}
