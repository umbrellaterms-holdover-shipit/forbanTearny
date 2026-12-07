package toys;

import shared.Theme;
import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.lang.reflect.*;
import java.util.*;
import java.util.List;
import java.util.stream.*;

/**
 * Standalone regression test for ColonyDashboardJobs.
 * Tests filtering, search, selection preservation, inspector fields,
 * missing fields, and receipt expand/collapse.
 * No JUnit dependency; runs via main() and prints pass/fail.
 *
 * NOTE: This test uses reflection to avoid compile-time dependency on
 * package-private inner types (JobTableModel, JobRow, InspectorPanel).
 * All interactions with model and sorter are via reflection.
 */
public class ColonyDashboardJobsTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                runTests();
            } catch (Exception e) {
                System.err.println("Test infrastructure error: " + e.getMessage());
                e.printStackTrace();
                failed++;
            }
            System.out.println("\n=== Results: " + passed + " passed, " + failed + " failed ===");
            if (failed > 0) {
                System.exit(1);
            }
        });
    }

    private static void runTests() throws Exception {
        Theme.install();

        // Build mock metrics with various jobs
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("limit", 4);

        List<Map<String, Object>> jobs = new ArrayList<>();

        // Job 1: applied, no deps, has receipt
        Map<String, Object> j1 = new LinkedHashMap<>();
        j1.put("id", "job-001");
        j1.put("title", "Fix login bug");
        j1.put("status", "applied");
        j1.put("kind", "code");
        j1.put("lane", "cultivation");
        j1.put("objective", "Fix login validation");
        j1.put("depends_on", List.of());
        Map<String, Object> r1 = new LinkedHashMap<>();
        r1.put("status", "applied");
        r1.put("latest_action", "Applied patch");
        Map<String, Object> d1 = new LinkedHashMap<>();
        d1.put("staged", 2);
        d1.put("matching_checkout", 2);
        d1.put("delivery", "Checkout matches");
        r1.put("delivery", d1);
        r1.put("test_output", "All tests passed");
        j1.put("receipt", r1);
        jobs.add(j1);

        // Job 2: queued, has deps, active phase "compiling"
        Map<String, Object> j2 = new LinkedHashMap<>();
        j2.put("id", "job-002");
        j2.put("title", "Add feature X");
        j2.put("status", "queued");
        j2.put("kind", "code");
        j2.put("lane", "cultivation");
        j2.put("objective", "Implement feature X");
        j2.put("depends_on", List.of("job-001"));
        Map<String, Object> r2 = new LinkedHashMap<>();
        r2.put("status", "candidate");
        r2.put("latest_action", "Compiling");
        Map<String, Object> d2 = new LinkedHashMap<>();
        d2.put("staged", 1);
        d2.put("matching_checkout", 0);
        d2.put("delivery", "Candidate not fully in checkout");
        r2.put("delivery", d2);
        j2.put("receipt", r2);
        jobs.add(j2);

        // Job 3: failed, no deps, has blocker
        Map<String, Object> j3 = new LinkedHashMap<>();
        j3.put("id", "job-003");
        j3.put("title", "Refactor module");
        j3.put("status", "failed");
        j3.put("kind", "code");
        j3.put("lane", "cultivation");
        j3.put("objective", "Refactor module Y");
        j3.put("depends_on", List.of());
        j3.put("blocker", "Compilation error");
        Map<String, Object> r3 = new LinkedHashMap<>();
        r3.put("status", "failed");
        r3.put("latest_action", "Build failed");
        Map<String, Object> d3 = new LinkedHashMap<>();
        d3.put("staged", 0);
        d3.put("matching_checkout", 0);
        d3.put("delivery", "No changed files");
        r3.put("delivery", d3);
        r3.put("test_output", "Compilation error: cannot find symbol");
        j3.put("receipt", r3);
        jobs.add(j3);

        // Job 4: passed, reviewed-test, has deps
        Map<String, Object> j4 = new LinkedHashMap<>();
        j4.put("id", "job-004");
        j4.put("title", "Test audit");
        j4.put("status", "passed");
        j4.put("kind", "reviewed-test");
        j4.put("lane", "cultivation");
        j4.put("objective", "Run test suite");
        j4.put("depends_on", List.of("job-001"));
        Map<String, Object> r4 = new LinkedHashMap<>();
        r4.put("status", "passed");
        r4.put("latest_action", "Tests passed");
        Map<String, Object> d4 = new LinkedHashMap<>();
        d4.put("staged", 0);
        d4.put("matching_checkout", 0);
        d4.put("delivery", "No changed files");
        r4.put("delivery", d4);
        r4.put("test_output", "All 42 tests passed");
        j4.put("receipt", r4);
        jobs.add(j4);

        // Job 5: missing fields (no receipt, no objective)
        Map<String, Object> j5 = new LinkedHashMap<>();
        j5.put("id", "job-005");
        j5.put("title", "Missing fields job");
        j5.put("status", "queued");
        j5.put("kind", "code");
        j5.put("lane", "cultivation");
        j5.put("depends_on", List.of());
        // no objective, no receipt
        jobs.add(j5);

        snapshot.put("jobs", jobs);

        List<Map<String, Object>> active = new ArrayList<>();
        Map<String, Object> a2 = new LinkedHashMap<>();
        a2.put("id", "job-002");
        a2.put("phase", "compiling");
        active.add(a2);
        snapshot.put("active", active);

        ColonyDashboardMetrics metrics = new ColonyDashboardMetrics(snapshot);
        ColonyDashboardJobs dashboard = new ColonyDashboardJobs(metrics);

        // Create a frame to host the dashboard (needed for rendering)
        JFrame frame = new JFrame("Test Frame");
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.add(dashboard);
        frame.setSize(900, 700);
        frame.setVisible(true);

        // Give Swing time to layout
        Thread.sleep(200);

        // Access private fields via reflection
        JTable table = getField(dashboard, "table");
        Object model = getField(dashboard, "model");
        Object sorter = getField(dashboard, "sorter");
        JComboBox<String> filterCombo = getField(dashboard, "filterCombo");
        JTextField searchField = getField(dashboard, "searchField");
        JPanel inspectorPanel = getField(dashboard, "inspector");

        // Helper to invoke private method applyFilter
        Method applyFilter = ColonyDashboardJobs.class.getDeclaredMethod("applyFilter");
        applyFilter.setAccessible(true);

        // Helper methods for model and sorter via reflection
        java.util.function.Function<Integer, Object> getRow = index -> {
            try {
                return model.getClass().getMethod("getRow", int.class).invoke(model, index);
            } catch (Exception e) { throw new RuntimeException(e); }
        };
        java.util.function.Supplier<Integer> getRowCount = () -> {
            try {
                return (Integer) model.getClass().getMethod("getRowCount").invoke(model);
            } catch (Exception e) { throw new RuntimeException(e); }
        };
        java.util.function.Supplier<List> getRows = () -> {
            try {
                return (List) model.getClass().getMethod("getRows").invoke(model);
            } catch (Exception e) { throw new RuntimeException(e); }
        };
        java.util.function.Supplier<Integer> getViewRowCount = () -> {
            try {
                return (Integer) sorter.getClass().getMethod("getViewRowCount").invoke(sorter);
            } catch (Exception e) { throw new RuntimeException(e); }
        };
        java.util.function.Function<Integer, Integer> convertRowIndexToView = modelRow -> {
            try {
                return (Integer) sorter.getClass().getMethod("convertRowIndexToView", int.class).invoke(sorter, modelRow);
            } catch (Exception e) { throw new RuntimeException(e); }
        };
        java.util.function.Function<Integer, Integer> convertRowIndexToModel = viewRow -> {
            try {
                return (Integer) sorter.getClass().getMethod("convertRowIndexToModel", int.class).invoke(sorter, viewRow);
            } catch (Exception e) { throw new RuntimeException(e); }
        };
        java.util.function.Function<Object, String> getRowId = row -> {
            try {
                return (String) row.getClass().getField("id").get(row);
            } catch (Exception e) { throw new RuntimeException(e); }
        };

        // ========== Test 1: Initial state ==========
        check("Initial row count", getRowCount.get() == 5);
        check("Initial filter is All", "All".equals(filterCombo.getSelectedItem()));
        check("Initial search empty", searchField.getText().isEmpty());

        // ========== Test 2: Filter "Ready" ==========
        filterCombo.setSelectedItem("Ready");
        applyFilter.invoke(dashboard);
        check("Ready filter: no rows (all have deps or not queued)", getViewRowCount.get() == 0);

        // ========== Test 3: Filter "Running" ==========
        filterCombo.setSelectedItem("Running");
        applyFilter.invoke(dashboard);
        check("Running filter: 1 row (job-002 active)", getViewRowCount.get() == 1);
        // job-002 is index 1 in model
        int viewRow = convertRowIndexToView.apply(1);
        check("Running filter shows job-002", viewRow >= 0);

        // ========== Test 4: Filter "Attention" ==========
        filterCombo.setSelectedItem("Attention");
        applyFilter.invoke(dashboard);
        check("Attention filter: 1 row (job-003 failed)", getViewRowCount.get() == 1);
        viewRow = convertRowIndexToView.apply(2); // job-003 index 2
        check("Attention filter shows job-003", viewRow >= 0);

        // ========== Test 5: Filter "Applied" ==========
        filterCombo.setSelectedItem("Applied");
        applyFilter.invoke(dashboard);
        check("Applied filter: 2 rows (job-001 applied, job-004 passed)", getViewRowCount.get() == 2);
        boolean found001 = false, found004 = false;
        for (int i = 0; i < getViewRowCount.get(); i++) {
            int modelRow = convertRowIndexToModel.apply(i);
            String id = getRowId.apply(getRow.apply(modelRow));
            if ("job-001".equals(id)) found001 = true;
            if ("job-004".equals(id)) found004 = true;
        }
        check("Applied filter includes job-001", found001);
        check("Applied filter includes job-004", found004);

        // ========== Test 6: Filter "Test" ==========
        filterCombo.setSelectedItem("Test");
        applyFilter.invoke(dashboard);
        check("Test filter: 1 row (job-004 reviewed-test)", getViewRowCount.get() == 1);
        viewRow = convertRowIndexToView.apply(3); // job-004 index 3
        check("Test filter shows job-004", viewRow >= 0);

        // ========== Test 7: Search ==========
        filterCombo.setSelectedItem("All");
        applyFilter.invoke(dashboard);
        searchField.setText("fix");
        // DocumentListener triggers applyFilter automatically
        Thread.sleep(100);
        check("Search 'fix' shows 1 row (job-001)", getViewRowCount.get() == 1);
        viewRow = convertRowIndexToView.apply(0); // job-001 index 0
        check("Search shows job-001", viewRow >= 0);

        // Clear search
        searchField.setText("");
        Thread.sleep(100);
        check("After clear search, all rows visible", getViewRowCount.get() == 5);

        // ========== Test 8: Selection preservation across filter ==========
        // Select job-001 (index 0 in model)
        int viewRow001 = convertRowIndexToView.apply(0);
        table.setRowSelectionInterval(viewRow001, viewRow001);
        // Verify inspector shows job-001
        checkInspectorFields(inspectorPanel, "Fix login validation", "", "None", "Applied patch", "Checkout matches", "All tests passed");

        // Change filter to "Running" (job-001 not visible)
        filterCombo.setSelectedItem("Running");
        applyFilter.invoke(dashboard);
        check("After filter to Running, selection cleared", table.getSelectedRowCount() == 0);
        // Change back to "All"
        filterCombo.setSelectedItem("All");
        applyFilter.invoke(dashboard);
        // Selection should be restored because job-001 is visible again
        check("After filter back to All, selection restored", table.getSelectedRowCount() == 1);
        int selectedViewRow = table.getSelectedRow();
        int selectedModelRow = convertRowIndexToModel.apply(selectedViewRow);
        check("Restored selection is job-001", getRowId.apply(getRow.apply(selectedModelRow)).equals("job-001"));

        // ========== Test 9: Selection preservation across refresh ==========
        // Select job-002
        int viewRow002 = convertRowIndexToView.apply(1);
        table.setRowSelectionInterval(viewRow002, viewRow002);
        // Refresh with same metrics (simulate refresh)
        dashboard.refresh(metrics);
        Thread.sleep(100);
        // Selection should be preserved
        check("After refresh, selection preserved", table.getSelectedRowCount() == 1);
        selectedViewRow = table.getSelectedRow();
        selectedModelRow = convertRowIndexToModel.apply(selectedViewRow);
        check("Preserved selection is job-002", getRowId.apply(getRow.apply(selectedModelRow)).equals("job-002"));

        // ========== Test 10: Inspector with missing fields ==========
        // Select job-005 (missing fields)
        int viewRow005 = convertRowIndexToView.apply(4);
        table.setRowSelectionInterval(viewRow005, viewRow005);
        checkInspectorFields(inspectorPanel, "", "", "None", "N/A", "N/A", "No test output");

        // ========== Test 11: Receipt expand/collapse ==========
        // Select job-001 again
        viewRow001 = convertRowIndexToView.apply(0);
        table.setRowSelectionInterval(viewRow001, viewRow001);
        // Get the expand button and receipt scroll pane from inspector
        JButton expandBtn = findExpandButton(inspectorPanel);
        JScrollPane receiptScroll = findReceiptScroll(inspectorPanel);
        check("Receipt scroll initially hidden", !receiptScroll.isVisible());
        // Click expand
        expandBtn.doClick();
        Thread.sleep(100);
        check("Receipt scroll visible after expand", receiptScroll.isVisible());
        check("Expand button text changed", "Hide Raw Receipt".equals(expandBtn.getText()));
        // Click again to collapse
        expandBtn.doClick();
        Thread.sleep(100);
        check("Receipt scroll hidden after collapse", !receiptScroll.isVisible());
        check("Expand button text restored", "Show Raw Receipt".equals(expandBtn.getText()));

        // ========== Test 12: Bounded receipt rendering ==========
        expandBtn.doClick();
        Thread.sleep(100);
        JTextArea receiptArea = findReceiptTextArea(inspectorPanel);
        String receiptText = receiptArea.getText();
        check("Receipt text contains 'applied'", receiptText.contains("applied"));
        check("Receipt text contains 'delivery'", receiptText.contains("delivery"));
        // Collapse again
        expandBtn.doClick();

        // ========== Test 13: Sort by column (click header) ==========
        // Click column header 0 (Job) to sort ascending
        JTableHeader header = table.getTableHeader();
        header.dispatchEvent(new MouseEvent(header, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, header.getX() + 10, header.getY() + 10, 1, false));
        Thread.sleep(100);
        // After sort, check that rows are sorted by display (alphabetically)
        int firstModelRow = convertRowIndexToModel.apply(0);
        String firstId = getRowId.apply(getRow.apply(firstModelRow));
        check("After sort ascending, first row is job-002", "job-002".equals(firstId));

        // Click again to sort descending
        header.dispatchEvent(new MouseEvent(header, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, header.getX() + 10, header.getY() + 10, 1, false));
        Thread.sleep(100);
        firstModelRow = convertRowIndexToModel.apply(0);
        firstId = getRowId.apply(getRow.apply(firstModelRow));
        check("After sort descending, first row is job-005", "job-005".equals(firstId));

        // ========== Cleanup ==========
        frame.dispose();

        System.out.println("\nAll tests completed.");
    }

    // ---- Helper methods ----

    @SuppressWarnings("unchecked")
    private static <T> T getField(Object obj, String name) throws Exception {
        Field f = obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(obj);
    }

    private static void check(String description, boolean condition) {
        if (condition) {
            System.out.println("PASS: " + description);
            passed++;
        } else {
            System.out.println("FAIL: " + description);
            failed++;
        }
    }

    private static void checkInspectorFields(JPanel inspector, String objective, String blocker,
                                             String deps, String latestAction, String delivery,
                                             String testOutput) throws Exception {
        // Access the labels and text area via reflection on the InspectorPanel class
        Class<?> inspectorClass = inspector.getClass();
        Field objField = inspectorClass.getDeclaredField("objectiveLabel");
        objField.setAccessible(true);
        JLabel objLabel = (JLabel) objField.get(inspector);
        check("Inspector objective: " + objective, objective.equals(objLabel.getText()));

        Field blockerField = inspectorClass.getDeclaredField("blockerLabel");
        blockerField.setAccessible(true);
        JLabel blkLabel = (JLabel) blockerField.get(inspector);
        check("Inspector blocker: " + blocker, blocker.equals(blkLabel.getText()));

        Field depField = inspectorClass.getDeclaredField("dependencyLabel");
        depField.setAccessible(true);
        JLabel depLabel = (JLabel) depField.get(inspector);
        check("Inspector dependencies: " + deps, deps.equals(depLabel.getText()));

        Field actionField = inspectorClass.getDeclaredField("latestActionLabel");
        actionField.setAccessible(true);
        JLabel actLabel = (JLabel) actionField.get(inspector);
        check("Inspector latest action: " + latestAction, latestAction.equals(actLabel.getText()));

        Field deliveryField = inspectorClass.getDeclaredField("deliveryLabel");
        deliveryField.setAccessible(true);
        JLabel delLabel = (JLabel) deliveryField.get(inspector);
        check("Inspector delivery: " + delivery, delivery.equals(delLabel.getText()));

        Field testField = inspectorClass.getDeclaredField("testOutputArea");
        testField.setAccessible(true);
        JTextArea testArea = (JTextArea) testField.get(inspector);
        check("Inspector test output: " + testOutput, testOutput.equals(testArea.getText()));
    }

    private static JButton findExpandButton(Container parent) {
        for (Component c : parent.getComponents()) {
            if (c instanceof JButton) {
                JButton btn = (JButton) c;
                if (btn.getText().contains("Receipt")) return btn;
            }
            if (c instanceof Container) {
                JButton found = findExpandButton((Container) c);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JScrollPane findReceiptScroll(Container parent) {
        for (Component c : parent.getComponents()) {
            if (c instanceof JScrollPane) {
                JScrollPane scroll = (JScrollPane) c;
                if (scroll.getViewport().getView() instanceof JTextArea) {
                    return scroll;
                }
            }
            if (c instanceof Container) {
                JScrollPane found = findReceiptScroll((Container) c);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JTextArea findReceiptTextArea(Container parent) {
        for (Component c : parent.getComponents()) {
            if (c instanceof JScrollPane) {
                JScrollPane scroll = (JScrollPane) c;
                Component view = scroll.getViewport().getView();
                if (view instanceof JTextArea) return (JTextArea) view;
            }
            if (c instanceof Container) {
                JTextArea found = findReceiptTextArea((Container) c);
                if (found != null) return found;
            }
        }
        return null;
    }
}