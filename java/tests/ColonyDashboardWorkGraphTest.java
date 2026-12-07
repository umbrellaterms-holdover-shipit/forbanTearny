import java.util.*;
import java.awt.Component;
import java.awt.BorderLayout;
import java.awt.Dimension;
import javax.swing.*;
import java.util.function.Consumer;
import toys.ColonyDashboardWorkGraph;

/**
 * Regression fixture for ColonyDashboardWorkGraph.
 * Tests synthetic 63-job DAG, missing dependency, narrow width and totals.
 */
public class ColonyDashboardWorkGraphTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        shared.Theme.install();

        testSynthetic63JobDAG();
        testMissingDependency();
        testNarrowWidth();
        testTotals();
        testSelectionCallback();

        System.out.println("\n=== Results: " + passed + " passed, " + failed + " failed ===");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void assertTrue(String msg, boolean condition) {
        if (condition) {
            passed++;
        } else {
            failed++;
            System.err.println("FAIL: " + msg);
        }
    }

    // -----------------------------------------------------------------------
    // Helper: create synthetic job map
    // -----------------------------------------------------------------------

    private static Map<String, Object> job(String id, String kind, String lane,
                                           String objective, String status,
                                           List<String> dependsOn) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("kind", kind);
        m.put("lane", lane);
        m.put("objective", objective);
        m.put("status", status);
        if (dependsOn != null && !dependsOn.isEmpty()) {
            m.put("depends_on", dependsOn);
        }
        return m;
    }

    // -----------------------------------------------------------------------
    // Build synthetic 63-job DAG
    // -----------------------------------------------------------------------

    private static List<Map<String, Object>> build63JobDAG() {
        List<Map<String, Object>> jobs = new ArrayList<>();
        String[] lanes = {"spec", "dev", "review", "test", "deploy"};
        int jobsPerLane = 13; // 5*13 = 65, we'll drop 2 to get 63
        int counter = 0;

        for (String lane : lanes) {
            String prevId = null;
            for (int i = 0; i < jobsPerLane && counter < 63; i++) {
                String id = "job-" + (counter + 1);
                List<String> deps = new ArrayList<>();
                if (prevId != null) {
                    deps.add(prevId);
                }
                // Add cross-lane dependency for some jobs (e.g., every 5th job depends on first job of previous lane)
                if (counter > 0 && counter % 5 == 0 && !lane.equals("spec")) {
                    String crossId = "job-" + (counter - 4); // depends on job from earlier lane
                    deps.add(crossId);
                }
                jobs.add(job(id, "work", lane, "Objective " + id, "active", deps));
                prevId = id;
                counter++;
            }
        }

        // Ensure exactly 63 jobs
        while (jobs.size() > 63) {
            jobs.remove(jobs.size() - 1);
        }
        return jobs;
    }

    // -----------------------------------------------------------------------
    // Tests
    // -----------------------------------------------------------------------

    private static void testSynthetic63JobDAG() {
        System.out.print("testSynthetic63JobDAG ... ");
        try {
            List<Map<String, Object>> jobs = build63JobDAG();
            ColonyDashboardWorkGraph graph = new ColonyDashboardWorkGraph(null);
            graph.setData(jobs);

            JList<?> list = findList(graph);
            assertTrue("list model size should be 63", list != null && list.getModel().getSize() == 63);
            System.out.println("PASS");
        } catch (Exception e) {
            failed++;
            System.err.println("FAIL: exception " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void testMissingDependency() {
        System.out.print("testMissingDependency ... ");
        try {
            List<Map<String, Object>> jobs = build63JobDAG();
            Map<String, Object> missingDepJob = job("missing-dep-job", "work", "dev",
                    "Missing dep test", "active", List.of("nonexistent-99"));
            jobs.add(missingDepJob);

            ColonyDashboardWorkGraph graph = new ColonyDashboardWorkGraph(null);
            graph.setData(jobs);

            JList<?> list = findList(graph);
            assertTrue("list model should include missing-dep-job",
                    list != null && containsId(list, "missing-dep-job"));
            System.out.println("PASS");
        } catch (Exception e) {
            failed++;
            System.err.println("FAIL: exception " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void testNarrowWidth() {
        System.out.print("testNarrowWidth ... ");
        try {
            List<Map<String, Object>> jobs = build63JobDAG();
            ColonyDashboardWorkGraph graph = new ColonyDashboardWorkGraph(null);
            JScrollPane scroll = (JScrollPane) graph.getComponent(1);
            scroll.setPreferredSize(new Dimension(100, 400));
            graph.setData(jobs);

            Component view = scroll.getViewport().getView();
            assertTrue("graph panel preferred width > 0", view.getPreferredSize().width > 0);
            System.out.println("PASS");
        } catch (Exception e) {
            failed++;
            System.err.println("FAIL: exception " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void testTotals() {
        System.out.print("testTotals ... ");
        try {
            List<Map<String, Object>> jobs = build63JobDAG();
            ColonyDashboardWorkGraph graph = new ColonyDashboardWorkGraph(null);
            graph.setData(jobs);

            JList<?> list = findList(graph);
            int count = list.getModel().getSize();
            assertTrue("total jobs in list should be 63", count == 63);
            System.out.println("PASS");
        } catch (Exception e) {
            failed++;
            System.err.println("FAIL: exception " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void testSelectionCallback() {
        System.out.print("testSelectionCallback ... ");
        final String[] selected = {null};
        Consumer<String> callback = id -> selected[0] = id;
        List<Map<String, Object>> jobs = build63JobDAG();
        ColonyDashboardWorkGraph graph = new ColonyDashboardWorkGraph(callback);
        graph.setData(jobs);

        // Programmatically select a job
        graph.setSelectedJob("job-1");
        // Verify list selection updated (list stores "id [status]")
        JList<?> list = findList(graph);
        if (list != null) {
            int selIndex = list.getSelectedIndex();
            boolean match = false;
            if (selIndex >= 0) {
                String selValue = (String) list.getModel().getElementAt(selIndex);
                match = selValue != null && selValue.startsWith("job-1");
            }
            assertTrue("list selection should reflect setSelectedJob", match);
        } else {
            assertTrue("could not find list for selection test", false);
        }
        System.out.println("PASS");
    }

    // -----------------------------------------------------------------------
    // Helper: find the JList inside the graph panel's scroll pane
    // -----------------------------------------------------------------------

    private static JList<?> findList(ColonyDashboardWorkGraph graph) {
        Component east = ((BorderLayout) graph.getLayout()).getLayoutComponent(BorderLayout.EAST);
        if (east instanceof JScrollPane) {
            Component view = ((JScrollPane) east).getViewport().getView();
            if (view instanceof JList) {
                return (JList<?>) view;
            }
        }
        return null;
    }

    private static boolean containsId(JList<?> list, String id) {
        ListModel<?> model = list.getModel();
        for (int i = 0; i < model.getSize(); i++) {
            String entry = (String) model.getElementAt(i);
            if (entry.startsWith(id + " [")) {
                return true;
            }
        }
        return false;
    }
}