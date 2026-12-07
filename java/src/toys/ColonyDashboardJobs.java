package toys;

import shared.Theme;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.event.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.function.*;
import java.util.stream.*;

/**
 * Searchable, sortable job table with plain-language inspector.
 * Read-only monitoring; preserves selected ID across refresh/filter.
 * No guessed progress percentages.
 *
 * Package-private inner types JobTableModel and JobRow are accessible
 * from the test in the same package.
 */
public class ColonyDashboardJobs extends JPanel {

    private final JTable table;
    private final JobTableModel model;
    private final TableRowSorter<JobTableModel> sorter;
    private final JComboBox<String> filterCombo;
    private final JTextField searchField;
    private final InspectorPanel inspector;
    private final JScrollPane tableScroll;

    private java.util.List<java.util.Map<String, Object>> currentJobs;
    private java.util.List<java.util.Map<String, Object>> currentActive;
    private String selectedJobId;

    private static final String[] FILTER_OPTIONS = {
        "All", "Ready", "Running", "Attention", "Applied", "Test"
    };

    /**
     * Construct dashboard with empty data.
     */
    public ColonyDashboardJobs() {
        this(null, null);
    }

    /**
     * Construct dashboard from ColonyDashboardMetrics snapshot.
     * Uses reflection to extract jobs and active lists.
     * @param metrics metrics object containing jobs and active lists
     */
    public ColonyDashboardJobs(ColonyDashboardMetrics metrics) {
        this();
        if (metrics != null) {
            refresh(metrics);
        }
    }

    /**
     * Construct dashboard with initial snapshot.
     * @param jobs list of job maps
     * @param active list of active job maps
     */
    public ColonyDashboardJobs(java.util.List<java.util.Map<String, Object>> jobs,
                               java.util.List<java.util.Map<String, Object>> active) {
        super(new BorderLayout(8, 8));
        setOpaque(false);

        this.currentJobs = jobs != null ? jobs : new ArrayList<>();
        this.currentActive = active != null ? active : new ArrayList<>();
        this.model = new JobTableModel();
        this.table = new JTable(model);
        this.sorter = new TableRowSorter<>(model);
        table.setFillsViewportHeight(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        table.getTableHeader().setReorderingAllowed(false);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(this::onSelectionChanged);

        // Column widths
        table.getColumnModel().getColumn(0).setPreferredWidth(180);
        table.getColumnModel().getColumn(1).setPreferredWidth(80);
        table.getColumnModel().getColumn(2).setPreferredWidth(100);
        table.getColumnModel().getColumn(3).setPreferredWidth(120);
        table.getColumnModel().getColumn(4).setPreferredWidth(250);

        // Filter and search panel
        JPanel topPanel = new JPanel(new BorderLayout(8, 0));
        topPanel.setOpaque(false);

        JPanel filterPanel = Theme.row();
        filterPanel.add(new JLabel("Filter:"));
        filterCombo = new JComboBox<>(FILTER_OPTIONS);
        filterCombo.addActionListener(e -> applyFilter());
        filterPanel.add(filterCombo);

        filterPanel.add(new JLabel("Search:"));
        searchField = new JTextField(20);
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { applyFilter(); }
            public void removeUpdate(DocumentEvent e) { applyFilter(); }
            public void changedUpdate(DocumentEvent e) { applyFilter(); }
        });
        filterPanel.add(searchField);

        topPanel.add(filterPanel, BorderLayout.WEST);

        JButton refreshBtn = Theme.action("Refresh", this::refresh);
        topPanel.add(refreshBtn, BorderLayout.EAST);

        add(topPanel, BorderLayout.NORTH);

        // Table scroll
        tableScroll = new JScrollPane(table);
        add(tableScroll, BorderLayout.CENTER);

        // Inspector
        inspector = new InspectorPanel();
        add(inspector, BorderLayout.SOUTH);

        // Initial load
        refresh();
    }

    /**
     * Refresh from current data.
     */
    public void refresh() {
        refresh(currentJobs, currentActive);
    }

    /**
     * Refresh with new data.
     * @param jobs list of job maps
     * @param active list of active job maps
     */
    public void refresh(java.util.List<java.util.Map<String, Object>> jobs,
                        java.util.List<java.util.Map<String, Object>> active) {
        this.currentJobs = jobs != null ? jobs : new ArrayList<>();
        this.currentActive = active != null ? active : new ArrayList<>();

        // Build row data
        java.util.List<JobRow> rows = new ArrayList<>();
        Set<String> activeIds = currentActive.stream()
            .map(m -> String.valueOf(m.get("id")))
            .collect(Collectors.toSet());

        for (java.util.Map<String, Object> job : currentJobs) {
            String id = str(job.get("id"));
            String title = str(job.get("title"));
            String display = title.isEmpty() ? id : title;
            String status = str(job.get("status"));
            String kind = str(job.get("kind"));
            String lane = str(job.get("lane"));
            String objective = str(job.get("objective"));
            @SuppressWarnings("unchecked")
            java.util.List<String> deps = (java.util.List<String>) job.get("depends_on");
            if (deps == null) deps = java.util.List.of();

            // Active phase
            String phase = "";
            if (activeIds.contains(id)) {
                java.util.Map<String, Object> activeEntry = currentActive.stream()
                    .filter(a -> id.equals(str(a.get("id"))))
                    .findFirst().orElse(null);
                if (activeEntry != null) {
                    phase = str(activeEntry.get("phase"));
                }
            }

            // Checkout info from receipt
            String checkout = "";
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> receipt = (java.util.Map<String, Object>) job.get("receipt");
            if (receipt != null) {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> delivery = (java.util.Map<String, Object>) receipt.get("delivery");
                if (delivery != null) {
                    int staged = intOf(delivery.get("staged"));
                    int matching = intOf(delivery.get("matching_checkout"));
                    checkout = staged + "/" + matching;
                }
            }

            // Prerequisites / objective
            String prereq = deps.isEmpty() ? objective : String.join(", ", deps);

            rows.add(new JobRow(id, display, status, kind, lane, phase, checkout, prereq, job));
        }

        // Save selection
        String prevSelected = selectedJobId;

        model.setRows(rows);
        applyFilter();

        // Restore selection
        if (prevSelected != null) {
            for (int i = 0; i < model.getRowCount(); i++) {
                if (prevSelected.equals(model.getRow(i).id)) {
                    int viewRow = sorter.convertRowIndexToView(i);
                    if (viewRow >= 0) {
                        table.setRowSelectionInterval(viewRow, viewRow);
                    }
                    break;
                }
            }
        }

        // Update inspector if selection lost
        if (table.getSelectedRowCount() == 0) {
            inspector.clear();
        }
    }

    /**
     * Refresh from ColonyDashboardMetrics snapshot.
     * Uses reflection to extract jobs and active lists.
     * @param metrics metrics object containing jobs and active lists
     */
    public void refresh(ColonyDashboardMetrics metrics) {
        if (metrics == null) {
            refresh(null, null);
            return;
        }
        try {
            @SuppressWarnings("unchecked")
            java.util.List<java.util.Map<String, Object>> jobs =
                (java.util.List<java.util.Map<String, Object>>) getPrivateField(metrics, "jobs");
            @SuppressWarnings("unchecked")
            java.util.List<java.util.Map<String, Object>> active =
                (java.util.List<java.util.Map<String, Object>>) getPrivateField(metrics, "active");
            refresh(jobs, active);
        } catch (Exception e) {
            // Fallback: clear
            refresh(null, null);
        }
    }

    /** Reflection helper to access private fields of ColonyDashboardMetrics. */
    private static Object getPrivateField(Object obj, String name) {
        try {
            Field field = obj.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(obj);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void applyFilter() {
        String filter = (String) filterCombo.getSelectedItem();
        String search = searchField.getText().trim().toLowerCase();

        RowFilter<JobTableModel, Integer> combined = new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends JobTableModel, ? extends Integer> entry) {
                JobRow row = entry.getModel().getRow(entry.getIdentifier());
                // Status filter
                if (!"All".equals(filter)) {
                    boolean match = switch (filter) {
                        case "Ready" -> isReady(row);
                        case "Running" -> !row.phase.isEmpty();
                        case "Attention" -> "failed".equals(row.status) || "reviewed-fail".equals(row.status);
                        case "Applied" -> "applied".equals(row.status) || "passed".equals(row.status);
                        case "Test" -> "reviewed-test".equals(row.kind);
                        default -> true;
                    };
                    if (!match) return false;
                }
                // Search filter
                if (!search.isEmpty()) {
                    String display = row.display.toLowerCase();
                    String id = row.id.toLowerCase();
                    if (!display.contains(search) && !id.contains(search)) {
                        return false;
                    }
                }
                return true;
            }
        };
        sorter.setRowFilter(combined);
    }

    private boolean isReady(JobRow row) {
        // ready: queued/yielded/interrupted with empty deps
        String s = row.status;
        if ("queued".equals(s) || "yielded".equals(s) || "interrupted".equals(s)) {
            @SuppressWarnings("unchecked")
            java.util.List<String> deps = (java.util.List<String>) row.job.get("depends_on");
            return deps == null || deps.isEmpty();
        }
        return false;
    }

    private void onSelectionChanged(ListSelectionEvent e) {
        if (e.getValueIsAdjusting()) return;
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            inspector.clear();
            selectedJobId = null;
            return;
        }
        int modelRow = sorter.convertRowIndexToModel(viewRow);
        JobRow row = model.getRow(modelRow);
        selectedJobId = row.id;
        inspector.showJob(row.job);
    }

    // ---- Helper methods ----

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static int intOf(Object o) {
        if (o instanceof Number n) return n.intValue();
        return 0;
    }

    // ---- Data classes ----
    // Package-private for test access (same package)

    static class JobRow {
        final String id;
        final String display;
        final String status;
        final String kind;
        final String lane;
        final String phase;
        final String checkout;
        final String prereq;
        final java.util.Map<String, Object> job;

        JobRow(String id, String display, String status, String kind, String lane,
               String phase, String checkout, String prereq, java.util.Map<String, Object> job) {
            this.id = id;
            this.display = display;
            this.status = status;
            this.kind = kind;
            this.lane = lane;
            this.phase = phase;
            this.checkout = checkout;
            this.prereq = prereq;
            this.job = job;
        }
    }

    static class JobTableModel extends AbstractTableModel {
        private final String[] COLUMNS = {"Job", "State", "Active Phase", "Checkout", "Prerequisites/Objective"};
        private java.util.List<JobRow> rows = java.util.List.of();

        void setRows(java.util.List<JobRow> rows) {
            this.rows = new ArrayList<>(rows);
            fireTableDataChanged();
        }

        JobRow getRow(int index) {
            return rows.get(index);
        }

        java.util.List<JobRow> getRows() {
            return rows;
        }

        @Override
        public int getRowCount() { return rows.size(); }

        @Override
        public int getColumnCount() { return COLUMNS.length; }

        @Override
        public String getColumnName(int col) { return COLUMNS[col]; }

        @Override
        public Object getValueAt(int row, int col) {
            JobRow r = rows.get(row);
            return switch (col) {
                case 0 -> r.display;
                case 1 -> r.status;
                case 2 -> r.phase;
                case 3 -> r.checkout;
                case 4 -> r.prereq;
                default -> "";
            };
        }
    }

    // ---- Inspector Panel ----

    private static class InspectorPanel extends JPanel {
        private final JLabel objectiveLabel;
        private final JLabel blockerLabel;
        private final JLabel dependencyLabel;
        private final JLabel latestActionLabel;
        private final JLabel deliveryLabel;
        private final JTextArea testOutputArea;
        private final JButton expandReceiptBtn;
        private final JTextArea receiptArea;
        private final JScrollPane receiptScroll;
        private boolean receiptExpanded = false;
        private java.util.Map<String, Object> currentJob;

        InspectorPanel() {
            super(new BorderLayout(8, 8));
            setOpaque(false);
            setBorder(BorderFactory.createTitledBorder("Inspector"));

            JPanel details = new JPanel(new GridBagLayout());
            details.setOpaque(false);
            GridBagConstraints gbc = new GridBagConstraints();
            gbc.anchor = GridBagConstraints.WEST;
            gbc.insets = new Insets(2, 4, 2, 4);

            gbc.gridx = 0; gbc.gridy = 0;
            details.add(new JLabel("Objective:"), gbc);
            gbc.gridx = 1; gbc.weightx = 1; gbc.fill = GridBagConstraints.HORIZONTAL;
            objectiveLabel = new JLabel();
            objectiveLabel.setForeground(Theme.TEXT);
            details.add(objectiveLabel, gbc);

            gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0;
            details.add(new JLabel("Blocker:"), gbc);
            gbc.gridx = 1; gbc.weightx = 1;
            blockerLabel = new JLabel();
            blockerLabel.setForeground(Theme.TEXT);
            details.add(blockerLabel, gbc);

            gbc.gridx = 0; gbc.gridy = 2;
            details.add(new JLabel("Dependencies:"), gbc);
            gbc.gridx = 1;
            dependencyLabel = new JLabel();
            dependencyLabel.setForeground(Theme.TEXT);
            details.add(dependencyLabel, gbc);

            gbc.gridx = 0; gbc.gridy = 3;
            details.add(new JLabel("Latest Action:"), gbc);
            gbc.gridx = 1;
            latestActionLabel = new JLabel();
            latestActionLabel.setForeground(Theme.TEXT);
            details.add(latestActionLabel, gbc);

            gbc.gridx = 0; gbc.gridy = 4;
            details.add(new JLabel("Delivery:"), gbc);
            gbc.gridx = 1;
            deliveryLabel = new JLabel();
            deliveryLabel.setForeground(Theme.TEXT);
            details.add(deliveryLabel, gbc);

            gbc.gridx = 0; gbc.gridy = 5;
            details.add(new JLabel("Test Output:"), gbc);
            gbc.gridx = 1; gbc.weighty = 1; gbc.fill = GridBagConstraints.BOTH;
            testOutputArea = new JTextArea(4, 40);
            testOutputArea.setEditable(false);
            testOutputArea.setLineWrap(true);
            testOutputArea.setWrapStyleWord(true);
            testOutputArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            JScrollPane testScroll = new JScrollPane(testOutputArea);
            testScroll.setPreferredSize(new Dimension(400, 80));
            details.add(testScroll, gbc);

            add(details, BorderLayout.CENTER);

            // Receipt section
            JPanel receiptPanel = new JPanel(new BorderLayout(4, 4));
            receiptPanel.setOpaque(false);
            expandReceiptBtn = new JButton("Show Raw Receipt");
            expandReceiptBtn.addActionListener(e -> toggleReceipt());
            receiptPanel.add(expandReceiptBtn, BorderLayout.NORTH);

            receiptArea = new JTextArea(10, 50);
            receiptArea.setEditable(false);
            receiptArea.setLineWrap(true);
            receiptArea.setWrapStyleWord(true);
            receiptArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            receiptScroll = new JScrollPane(receiptArea);
            receiptScroll.setVisible(false);
            receiptPanel.add(receiptScroll, BorderLayout.CENTER);

            add(receiptPanel, BorderLayout.SOUTH);

            clear();
        }

        void showJob(java.util.Map<String, Object> job) {
            this.currentJob = job;
            if (job == null) {
                clear();
                return;
            }

            objectiveLabel.setText(str(job.get("objective")));
            blockerLabel.setText(str(job.get("blocker")));
            @SuppressWarnings("unchecked")
            java.util.List<String> deps = (java.util.List<String>) job.get("depends_on");
            dependencyLabel.setText(deps == null || deps.isEmpty() ? "None" : String.join(", ", deps));

            // Latest action from receipt
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> receipt = (java.util.Map<String, Object>) job.get("receipt");
            String latestAction = "";
            if (receipt != null) {
                latestAction = str(receipt.get("latest_action"));
                if (latestAction.isEmpty()) latestAction = str(receipt.get("action"));
            }
            latestActionLabel.setText(latestAction.isEmpty() ? "N/A" : latestAction);

            // Delivery explanation
            String delivery = "";
            if (receipt != null) {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> deliveryMap = (java.util.Map<String, Object>) receipt.get("delivery");
                if (deliveryMap != null) {
                    delivery = str(deliveryMap.get("delivery"));
                }
            }
            deliveryLabel.setText(delivery.isEmpty() ? "N/A" : delivery);

            // Test output
            String testOutput = "";
            if (receipt != null) {
                testOutput = str(receipt.get("test_output"));
                if (testOutput.isEmpty()) testOutput = str(receipt.get("benchmark_output"));
            }
            testOutputArea.setText(testOutput.isEmpty() ? "No test output" : testOutput);

            // Receipt text
            if (receipt != null) {
                String receiptText = formatReceipt(receipt);
                receiptArea.setText(receiptText);
            } else {
                receiptArea.setText("No receipt available");
            }

            // Collapse receipt by default
            if (receiptExpanded) {
                toggleReceipt();
            }
        }

        void clear() {
            currentJob = null;
            objectiveLabel.setText("");
            blockerLabel.setText("");
            dependencyLabel.setText("");
            latestActionLabel.setText("");
            deliveryLabel.setText("");
            testOutputArea.setText("");
            receiptArea.setText("");
            if (receiptExpanded) toggleReceipt();
        }

        private void toggleReceipt() {
            receiptExpanded = !receiptExpanded;
            receiptScroll.setVisible(receiptExpanded);
            expandReceiptBtn.setText(receiptExpanded ? "Hide Raw Receipt" : "Show Raw Receipt");
            revalidate();
            repaint();
        }

        private String formatReceipt(java.util.Map<String, Object> receipt) {
            // Bounded rendering: limit to 10000 chars
            String json = receipt.toString(); // simple representation
            if (json.length() > 10000) {
                json = json.substring(0, 10000) + "\n... [truncated]";
            }
            return json;
        }
    }

    // ---- Standalone main for regression testing ----

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            Theme.install();
            JFrame frame = new JFrame("Colony Dashboard Jobs Test");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

            // Create mock data
            java.util.List<java.util.Map<String, Object>> jobs = new ArrayList<>();
            // Job 1: applied
            java.util.Map<String, Object> j1 = new LinkedHashMap<>();
            j1.put("id", "job-001");
            j1.put("title", "Fix login bug");
            j1.put("status", "applied");
            j1.put("kind", "code");
            j1.put("lane", "cultivation");
            j1.put("objective", "Fix login validation");
            j1.put("depends_on", java.util.List.of());
            java.util.Map<String, Object> r1 = new LinkedHashMap<>();
            r1.put("status", "applied");
            r1.put("latest_action", "Applied patch");
            java.util.Map<String, Object> d1 = new LinkedHashMap<>();
            d1.put("staged", 2);
            d1.put("matching_checkout", 2);
            d1.put("delivery", "Checkout matches");
            r1.put("delivery", d1);
            r1.put("test_output", "All tests passed");
            j1.put("receipt", r1);
            jobs.add(j1);

            // Job 2: running
            java.util.Map<String, Object> j2 = new LinkedHashMap<>();
            j2.put("id", "job-002");
            j2.put("title", "Add feature X");
            j2.put("status", "queued");
            j2.put("kind", "code");
            j2.put("lane", "cultivation");
            j2.put("objective", "Implement feature X");
            j2.put("depends_on", java.util.List.of("job-001"));
            java.util.Map<String, Object> r2 = new LinkedHashMap<>();
            r2.put("status", "candidate");
            r2.put("latest_action", "Compiling");
            java.util.Map<String, Object> d2 = new LinkedHashMap<>();
            d2.put("staged", 1);
            d2.put("matching_checkout", 0);
            d2.put("delivery", "Candidate not fully in checkout");
            r2.put("delivery", d2);
            j2.put("receipt", r2);
            jobs.add(j2);

            // Job 3: failed
            java.util.Map<String, Object> j3 = new LinkedHashMap<>();
            j3.put("id", "job-003");
            j3.put("title", "Refactor module");
            j3.put("status", "failed");
            j3.put("kind", "code");
            j3.put("lane", "cultivation");
            j3.put("objective", "Refactor module Y");
            j3.put("depends_on", java.util.List.of());
            j3.put("blocker", "Compilation error");
            java.util.Map<String, Object> r3 = new LinkedHashMap<>();
            r3.put("status", "failed");
            r3.put("latest_action", "Build failed");
            java.util.Map<String, Object> d3 = new LinkedHashMap<>();
            d3.put("staged", 0);
            d3.put("matching_checkout", 0);
            d3.put("delivery", "No changed files");
            r3.put("delivery", d3);
            r3.put("test_output", "Compilation error: cannot find symbol");
            j3.put("receipt", r3);
            jobs.add(j3);

            // Job 4: reviewed-test
            java.util.Map<String, Object> j4 = new LinkedHashMap<>();
            j4.put("id", "job-004");
            j4.put("title", "Test audit");
            j4.put("status", "passed");
            j4.put("kind", "reviewed-test");
            j4.put("lane", "cultivation");
            j4.put("objective", "Run test suite");
            j4.put("depends_on", java.util.List.of("job-001"));
            java.util.Map<String, Object> r4 = new LinkedHashMap<>();
            r4.put("status", "passed");
            r4.put("latest_action", "Tests passed");
            java.util.Map<String, Object> d4 = new LinkedHashMap<>();
            d4.put("staged", 0);
            d4.put("matching_checkout", 0);
            d4.put("delivery", "No changed files");
            r4.put("delivery", d4);
            r4.put("test_output", "All 42 tests passed");
            j4.put("receipt", r4);
            jobs.add(j4);

            java.util.List<java.util.Map<String, Object>> active = new ArrayList<>();
            java.util.Map<String, Object> a2 = new LinkedHashMap<>();
            a2.put("id", "job-002");
            a2.put("phase", "compiling");
            active.add(a2);

            ColonyDashboardJobs dashboard = new ColonyDashboardJobs(jobs, active);

            frame.add(dashboard);
            frame.setSize(900, 700);
            frame.setVisible(true);
        });
    }
}