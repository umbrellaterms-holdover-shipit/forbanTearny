package toys;

import shared.Theme;
import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.*;

/**
 * Dashboard panel showing active ant work slices, an activity timeline,
 * and an attention widget. Read-only monitoring; no side effects.
 * Uses actual job IDs, phases, and call counts from the colony snapshot.
 * Timeline is deduplicated and bounded; auto-follow toggle available.
 * Clicking an ant or timeline entry invokes the select-job callback.
 * Stalled ants are shown with explicit uncertainty.
 *
 * <p>New in stabilization: clarifies inference slot waiting vs work-slice turn
 * counters. Event detail strings matching the pattern
 * {@code Waiting for inference slot X/Y} are transformed to
 * {@code Waiting for inference slot · Work slice turn X of Y}.
 * Configured slot capacity and observed thinking slices are displayed in the
 * attention widget, with tooltips explaining the distinction.</p>
 */
public class ColonyDashboardActivity extends JPanel {

    private static final int MAX_EVENTS = 100;
    private static final int STALL_THRESHOLD = 10; // sequence gap to consider stalled

    // Pattern for inference slot waiting details: exact anchored match
    private static final Pattern INFERENCE_SLOT_PATTERN =
        Pattern.compile("^Waiting for inference slot (\\d+)/(\\d+)$");

    private final Consumer<String> selectJob;
    private final boolean[] autoFollow = {true};
    final LinkedHashMap<String, Map<String, Object>> timelineMap = new LinkedHashMap<>();
    final LinkedList<String> timelineOrder = new LinkedList<>();

    JPanel activePanel;
    JList<String> timelineList;
    DefaultListModel<String> timelineModel;
    JPanel attentionPanel;
    JToggleButton followToggle;
    private JLabel stalledLabel;

    private Map<String, Object> currentSnapshot;
    private long lastSequence;

    /**
     * Constructs the activity panel from a colony snapshot.
     * @param snapshot the Map returned by AntColony.snapshot()
     * @param selectJob callback invoked with job ID when an ant or event is clicked
     */
    public ColonyDashboardActivity(Map<String, Object> snapshot, Consumer<String> selectJob) {
        this.selectJob = selectJob;
        setLayout(new BorderLayout(8, 8));
        setBackground(Theme.BG);
        setBorder(Theme.inset(12));

        // ── Header ──
        JPanel header = Theme.row();
        header.add(new JLabel("Activity"));
        followToggle = new JToggleButton("Auto-follow");
        followToggle.setSelected(true);
        followToggle.addActionListener(e -> autoFollow[0] = followToggle.isSelected());
        header.add(followToggle);
        add(header, BorderLayout.NORTH);

        // ── Center: split active ants / timeline ──
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        split.setBackground(Theme.PANEL);
        split.setBorder(new LineBorder(Theme.BORDER, 1, true));
        split.setDividerSize(4);

        // Active ants (left)
        activePanel = new JPanel();
        activePanel.setLayout(new BoxLayout(activePanel, BoxLayout.Y_AXIS));
        activePanel.setBackground(Theme.PANEL);
        JScrollPane activeScroll = new JScrollPane(activePanel);
        activeScroll.setBorder(null);
        activeScroll.setBackground(Theme.BG);
        activeScroll.getVerticalScrollBar().setUnitIncrement(16);
        split.setLeftComponent(activeScroll);

        // Timeline (right)
        timelineModel = new DefaultListModel<>();
        timelineList = new JList<>(timelineModel);
        timelineList.setBackground(Theme.FIELD);
        timelineList.setForeground(Theme.TEXT);
        timelineList.setSelectionBackground(Theme.ACCENT);
        timelineList.setCellRenderer(new TimelineCellRenderer());
        timelineList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int idx = timelineList.locationToIndex(e.getPoint());
                if (idx >= 0) {
                    String key = timelineOrder.get(idx);
                    Map<String, Object> evt = timelineMap.get(key);
                    if (evt != null) {
                        String job = strOf(evt.get("job"), "");
                        if (!job.isEmpty()) selectJob.accept(job);
                    }
                }
            }
        });
        JScrollPane timelineScroll = new JScrollPane(timelineList);
        timelineScroll.setBorder(null);
        timelineScroll.setBackground(Theme.BG);
        timelineScroll.getVerticalScrollBar().setUnitIncrement(16);
        split.setRightComponent(timelineScroll);

        add(split, BorderLayout.CENTER);

        // ── Attention widget (south) ──
        attentionPanel = Theme.card();
        attentionPanel.setLayout(new GridLayout(0, 5, 6, 4));
        add(attentionPanel, BorderLayout.SOUTH);

        // Initial data
        refresh(snapshot);
    }

    /**
     * Updates the panel with a new colony snapshot.
     * Must be called on the EDT.
     */
    public void refresh(Map<String, Object> snapshot) {
        this.currentSnapshot = snapshot;
        updateActivePanel();
        updateTimeline();
        updateAttention();
    }

    // ── Active ants ──

    private void updateActivePanel() {
        activePanel.removeAll();
        List<Map<String, Object>> activeList = listOfMaps(currentSnapshot.get("active"));
        if (activeList.isEmpty()) {
            JLabel empty = new JLabel("No active ants");
            empty.setForeground(Theme.MUTED);
            activePanel.add(empty);
        } else {
            long currentSeq = lastSequence;
            for (Map<String, Object> ant : activeList) {
                activePanel.add(createAntCard(ant, currentSeq));
            }
        }
        activePanel.revalidate();
        activePanel.repaint();
    }

    private JPanel createAntCard(Map<String, Object> ant, long currentSeq) {
        JPanel card = Theme.card();
        card.setLayout(new BorderLayout(4, 4));

        String id = strOf(ant.get("id"), "?");
        String phase = strOf(ant.get("phase"), "?");
        int calls = intOf(ant.get("calls"), 0);
        long lastSeq = longOf(ant.get("last_event_sequence"), 0L);
        boolean stalled = (currentSeq - lastSeq) > STALL_THRESHOLD && lastSeq > 0;

        // Title line
        String title = id + " [" + phase + "]";
        if (stalled) title += " (stalled?)";
        JLabel titleLabel = new JLabel(title);
        titleLabel.setForeground(stalled ? Theme.VIOLET : Theme.TEXT);
        titleLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        card.add(titleLabel, BorderLayout.NORTH);

        // Info line
        JPanel info = Theme.row();
        info.add(new JLabel("Calls: " + calls));
        if (stalled) {
            JLabel stallWarn = new JLabel("⚠");
            stallWarn.setForeground(Theme.ACCENT);
            stallWarn.setToolTipText("No recent activity – may be stalled");
            info.add(stallWarn);
        }
        card.add(info, BorderLayout.CENTER);

        // Click to select job
        card.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                selectJob.accept(id);
            }
        });

        return card;
    }

    // ── Timeline ──

    private void updateTimeline() {
        List<Map<String, Object>> events = listOfMaps(currentSnapshot.get("events"));
        long maxSeq = lastSequence;

        for (Map<String, Object> evt : events) {
            String key = eventKey(evt);
            if (key == null) continue;
            if (!timelineMap.containsKey(key)) {
                timelineMap.put(key, evt);
                timelineOrder.addLast(key);
                if (timelineOrder.size() > MAX_EVENTS) {
                    String removed = timelineOrder.removeFirst();
                    timelineMap.remove(removed);
                }
            }
            long seq = longOf(evt.get("sequence"), 0L);
            if (seq > maxSeq) maxSeq = seq;
        }
        lastSequence = maxSeq;

        // Rebuild list model in order
        timelineModel.clear();
        for (String key : timelineOrder) {
            Map<String, Object> evt = timelineMap.get(key);
            if (evt != null) {
                timelineModel.addElement(formatEvent(evt));
            }
        }

        // Auto-follow
        if (autoFollow[0] && timelineModel.size() > 0) {
            timelineList.ensureIndexIsVisible(timelineModel.size() - 1);
        }
    }

    private String eventKey(Map<String, Object> evt) {
        String seq = strOf(evt.get("sequence"), "");
        if (!seq.isEmpty()) return seq;
        String type = strOf(evt.get("type"), "");
        String job = strOf(evt.get("job"), "");
        String time = strOf(evt.get("time"), "");
        String detail = strOf(evt.get("detail"), "");
        if (type.isEmpty() && job.isEmpty() && detail.isEmpty()) return null;
        return type + "|" + job + "|" + time + "|" + detail;
    }

    /**
     * Formats a timeline event for display. If the event has a "detail" field
     * matching the inference slot waiting pattern, it is transformed to
     * "Waiting for inference slot · Work slice turn X of Y".
     * Otherwise the type is used.
     */
    private String formatEvent(Map<String, Object> evt) {
        String seq = strOf(evt.get("sequence"), "");
        String type = strOf(evt.get("type"), "?");
        String detail = strOf(evt.get("detail"), null); // optional
        String job = strOf(evt.get("job"), "");
        String time = strOf(evt.get("time"), "");
        StringBuilder sb = new StringBuilder();
        if (!seq.isEmpty()) sb.append(seq).append(" ");
        if (detail != null) {
            // Transform known inference slot pattern
            sb.append(transformInferenceSlot(detail));
        } else {
            sb.append(type);
        }
        if (!job.isEmpty()) sb.append(" ").append(job);
        if (!time.isEmpty()) sb.append(" @").append(time);
        return sb.toString();
    }

    /**
     * Transforms a known inference slot waiting detail string.
     * Returns the transformed string if the pattern matches and
     * turn is a positive integer ≤ total; otherwise returns the original detail.
     */
    private static String transformInferenceSlot(String detail) {
        Matcher m = INFERENCE_SLOT_PATTERN.matcher(detail);
        if (m.matches()) {
            int turn = Integer.parseInt(m.group(1));
            int total = Integer.parseInt(m.group(2));
            if (turn > 0 && total > 0 && turn <= total) {
                return "Waiting for inference slot · Work slice turn " + turn + " of " + total;
            }
        }
        return detail; // fallback: keep raw detail
    }

    // ── Attention widget ──

    private void updateAttention() {
        attentionPanel.removeAll();

        // Classify jobs from snapshot
        List<Map<String, Object>> jobs = listOfMaps(currentSnapshot.get("jobs"));
        int waiting = 0, failed = 0, sleeping = 0, interrupted = 0, candidate = 0, blockers = 0;
        for (Map<String, Object> job : jobs) {
            String status = strOf(job.get("status"), "");
            String kind = strOf(job.get("kind"), "");
            switch (status) {
                case "waiting" -> waiting++;
                case "failed" -> failed++;
                case "sleeping" -> sleeping++;
                case "interrupted" -> interrupted++;
                case "candidate" -> candidate++;
            }
            // blockers: jobs that are waiting because of unmet dependencies
            if ("waiting".equals(status)) {
                Object deps = job.get("depends_on");
                if (deps instanceof List && !((List<?>) deps).isEmpty()) blockers++;
            }
        }

        // Build attention grid
        addAttentionItem("Waiting", waiting, "Job is waiting for a free slot or dependencies");
        addAttentionItem("Failed", failed, "Job has failed and needs review");
        addAttentionItem("Sleeping", sleeping, "Job is paused (sleeping)");
        addAttentionItem("Interrupted", interrupted, "Job was interrupted mid-slice");
        addAttentionItem("Candidate", candidate, "Job is ready but not yet applied");
        addAttentionItem("Blockers", blockers, "Waiting jobs with unmet dependencies");

        // Inference slot capacity and thinking slices
        int limit = intOf(currentSnapshot.get("limit"), 1);
        List<Map<String, Object>> activeList = listOfMaps(currentSnapshot.get("active"));
        int activeSlices = activeList.size();
        addAttentionItem("Inference slots", limit,
            "Configured concurrency limit (maximum number of simultaneous inference slots)");
        addAttentionItem("Thinking", activeSlices,
            "Actual observed thinking work slices (not exact inference slot occupancy)");

        // Occupied slots if snapshot provides a measured counter
        Object occupiedObj = currentSnapshot.get("occupied_slots");
        if (occupiedObj instanceof Number) {
            int occupied = ((Number) occupiedObj).intValue();
            addAttentionItem("Occupied", occupied, "Measured occupied inference slots");
        }

        // Stalled indicator (from active ants)
        long currentSeq = lastSequence;
        int stalledCount = (int) activeList.stream()
            .filter(a -> (currentSeq - longOf(a.get("last_event_sequence"), 0L)) > STALL_THRESHOLD
                         && longOf(a.get("last_event_sequence"), 0L) > 0)
            .count();
        if (stalledCount > 0) {
            addAttentionItem("Stalled?", stalledCount, "Active ant with no recent activity – uncertain");
        }

        attentionPanel.revalidate();
        attentionPanel.repaint();
    }

    private void addAttentionItem(String label, int count, String tooltip) {
        JPanel item = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        item.setOpaque(false);
        JLabel lbl = new JLabel(label + ": " + count);
        lbl.setForeground(Theme.TEXT);
        lbl.setToolTipText(tooltip);
        item.add(lbl);
        attentionPanel.add(item);
    }

    // ── Helpers ──

    private static List<Map<String, Object>> listOfMaps(Object o) {
        if (o instanceof List) {
            List<?> list = (List<?>) o;
            return list.stream()
                .filter(item -> item instanceof Map)
                .map(item -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) item;
                    return m;
                })
                .collect(Collectors.toList());
        }
        return Collections.emptyList();
    }

    private static String strOf(Object o, String def) {
        return o instanceof String ? (String) o : def;
    }

    private static int intOf(Object o, int def) {
        if (o instanceof Number) return ((Number) o).intValue();
        return def;
    }

    private static long longOf(Object o, long def) {
        if (o instanceof Number) return ((Number) o).longValue();
        return def;
    }

    // ── Timeline cell renderer ──

    private static class TimelineCellRenderer extends JLabel implements ListCellRenderer<String> {
        TimelineCellRenderer() {
            setOpaque(true);
            setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends String> list,
                                                       String value, int index,
                                                       boolean isSelected, boolean cellHasFocus) {
            setText(value);
            setBackground(isSelected ? Theme.ACCENT : Theme.FIELD);
            setForeground(isSelected ? Theme.BG : Theme.TEXT);
            setBorder(Theme.inset(4));
            return this;
        }
    }

    // ── Standalone regression fixture ──

    public static void main(String[] args) {
        Theme.install();

        // Build a realistic sample snapshot with inference slot detail
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("limit", 4);
        snapshot.put("active", List.of(
            Map.of("id", "job-1", "phase", "applying", "calls", 3, "last_event_sequence", 5L),
            Map.of("id", "job-2", "phase", "reviewing", "calls", 1, "last_event_sequence", 2L)
        ));
        snapshot.put("events", List.of(
            Map.of("sequence", "1", "type", "start", "job", "job-1", "time", "12:00"),
            Map.of("sequence", "2", "type", "tool", "job", "job-1", "time", "12:01"),
            Map.of("sequence", "3", "type", "finish", "job", "job-2", "time", "12:02"),
            Map.of("sequence", "4", "type", "tool", "job", "job-1", "time", "12:03"),
            // Example with detail field
            Map.of("sequence", "5", "detail", "Waiting for inference slot 2/4", "job", "job-1", "time", "12:05")
        ));
        snapshot.put("jobs", List.of(
            Map.of("id", "job-1", "status", "applied", "kind", "code"),
            Map.of("id", "job-2", "status", "passed", "kind", "reviewed-test"),
            Map.of("id", "job-3", "status", "waiting", "kind", "code", "depends_on", List.of("job-1")),
            Map.of("id", "job-4", "status", "candidate", "kind", "code"),
            Map.of("id", "job-5", "status", "failed", "kind", "code"),
            Map.of("id", "job-6", "status", "sleeping", "kind", "code")
        ));
        snapshot.put("budget", Map.of("confirmed", 1000, "estimated", 2000, "reserved", 500, "allowance", 3000));
        snapshot.put("admission", Map.of());
        // Optional occupied_slots for testing
        snapshot.put("occupied_slots", 3);

        ColonyDashboardActivity panel = new ColonyDashboardActivity(
            snapshot,
            jobId -> System.out.println("Selected job: " + jobId)
        );

        JFrame frame = new JFrame("Colony Activity Dashboard – Regression Test");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setContentPane(panel);
        frame.pack();
        frame.setSize(900, 600);
        frame.setVisible(true);
    }
}