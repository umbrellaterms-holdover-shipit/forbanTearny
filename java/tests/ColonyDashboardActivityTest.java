package toys;

import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * Regression tests for ColonyDashboardActivity.
 * Verifies active-ant panel, timeline deduplication/bounding, attention widget,
 * stalled detection, and select-job callback on clicks.
 * Also tests inference slot waiting vs work-slice turn transformation and
 * attention widget display of configured slot capacity and thinking slices.
 */
public class ColonyDashboardActivityTest {

    public static void main(String[] args) {
        Theme.install();
        try {
            onEDT(() -> {
                testActiveAntsDisplay();
                testTimelineBuilt();
                testTimelineDeduplication();
                testTimelineBounded();
                testAttentionWidgetCounts();
                testStalledDetection();
                testAntCardClick();
                testTimelineClick();
                testAutoFollowToggle();
                testNoStalledWhenActive();
                // New inference slot and attention widget tests
                testInferenceSlotEventTransformation();
                testInferenceSlotEventTurnExceedsTotal();
                testInferenceSlotEventNonInteger();
                testInferenceSlotEventNoDetail();
                testInferenceSlotEventPreservesSequenceAndJob();
                testAttentionWidgetInferenceSlots();
                testAttentionWidgetOccupiedSlotsPresent();
                testAttentionWidgetOccupiedSlotsAbsent();
                testAttentionWidgetInferenceSlotsWithDifferentLimit();
                System.out.println("All tests passed.");
            });
        } catch (Exception e) {
            System.err.println("FAIL: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void onEDT(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            try {
                SwingUtilities.invokeAndWait(r);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    // ── helpers ──

    static Map<String, Object> makeSnapshot(List<Map<String, Object>> active,
                                            List<Map<String, Object>> events,
                                            List<Map<String, Object>> jobs) {
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("limit", 4);
        snap.put("active", active);
        snap.put("events", events);
        snap.put("jobs", jobs);
        snap.put("budget", Map.of("confirmed", 1000, "estimated", 2000, "reserved", 500, "allowance", 3000));
        snap.put("admission", Map.of());
        return snap;
    }

    static Map<String, Object> ant(String id, String phase, int calls, long lastSeq) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("phase", phase);
        m.put("calls", calls);
        m.put("last_event_sequence", lastSeq);
        return m;
    }

    static Map<String, Object> event(String seq, String type, String job, String time) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sequence", seq);
        m.put("type", type);
        m.put("job", job);
        m.put("time", time);
        return m;
    }

    static Map<String, Object> eventWithDetail(String seq, String detail, String job, String time) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sequence", seq);
        m.put("detail", detail);
        m.put("job", job);
        m.put("time", time);
        return m;
    }

    static Map<String, Object> job(String id, String status, String kind, List<String> deps) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("status", status);
        m.put("kind", kind);
        if (deps != null && !deps.isEmpty()) m.put("depends_on", deps);
        return m;
    }

    static boolean containsWarningLabel(Container container) {
        for (Component c : container.getComponents()) {
            if (c instanceof JLabel && "\u26A0".equals(((JLabel) c).getText())) return true;
            if (c instanceof Container && containsWarningLabel((Container) c)) return true;
        }
        return false;
    }

    // ── tests ──

    static void testActiveAntsDisplay() {
        System.out.print("testActiveAntsDisplay... ");
        List<Map<String, Object>> active = List.of(
                ant("job-1", "applying", 3, 5L),
                ant("job-2", "reviewing", 1, 2L)
        );
        List<Map<String, Object>> events = List.of(
                event("1", "start", "job-1", "12:00"),
                event("2", "tool", "job-1", "12:01"),
                event("3", "finish", "job-2", "12:02"),
                event("4", "tool", "job-1", "12:03"),
                event("5", "tool", "job-1", "12:04")
        );
        List<Map<String, Object>> jobs = List.of(
                job("job-1", "applied", "code", null),
                job("job-2", "passed", "reviewed-test", null)
        );
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        int cardCount = panel.activePanel.getComponentCount();
        if (cardCount != 2) throw new AssertionError("Expected 2 active cards, got " + cardCount);

        JPanel firstCard = (JPanel) panel.activePanel.getComponent(0);
        boolean found = false;
        for (Component c : firstCard.getComponents()) {
            if (c instanceof JLabel) {
                String text = ((JLabel) c).getText();
                if (text.contains("job-1") && text.contains("applying")) {
                    found = true;
                    break;
                }
            }
        }
        if (!found) throw new AssertionError("First card should contain job-1 and applying");
        System.out.println("PASS");
    }

    static void testTimelineBuilt() {
        System.out.print("testTimelineBuilt... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                event("1", "start", "job-1", "12:00"),
                event("2", "tool", "job-1", "12:01"),
                event("3", "finish", "job-2", "12:02")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        if (panel.timelineModel.size() != 3)
            throw new AssertionError("Expected 3 timeline entries, got " + panel.timelineModel.size());
        if (!panel.timelineModel.get(0).contains("1 start job-1 @12:00"))
            throw new AssertionError("First entry mismatch: " + panel.timelineModel.get(0));
        if (!panel.timelineModel.get(1).contains("2 tool job-1 @12:01"))
            throw new AssertionError("Second entry mismatch: " + panel.timelineModel.get(1));
        if (!panel.timelineModel.get(2).contains("3 finish job-2 @12:02"))
            throw new AssertionError("Third entry mismatch: " + panel.timelineModel.get(2));

        if (panel.timelineOrder.size() != 3)
            throw new AssertionError("Expected 3 timeline order entries, got " + panel.timelineOrder.size());
        if (!panel.timelineOrder.get(0).equals("1"))
            throw new AssertionError("First order key should be 1, got " + panel.timelineOrder.get(0));
        if (!panel.timelineMap.containsKey("1"))
            throw new AssertionError("Timeline map should contain key 1");
        System.out.println("PASS");
    }

    static void testTimelineDeduplication() {
        System.out.print("testTimelineDeduplication... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                event("1", "start", "job-1", "12:00"),
                event("2", "tool", "job-1", "12:01")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);
        panel.refresh(snap); // same events again

        if (panel.timelineModel.size() != 2)
            throw new AssertionError("Expected 2 timeline entries after dedup, got " + panel.timelineModel.size());
        if (panel.timelineOrder.size() != 2)
            throw new AssertionError("Expected 2 timeline order entries, got " + panel.timelineOrder.size());
        System.out.println("PASS");
    }

    static void testTimelineBounded() {
        System.out.print("testTimelineBounded... ");
        List<Map<String, Object>> events = new ArrayList<>();
        for (int i = 1; i <= 101; i++) {
            events.add(event(String.valueOf(i), "type", "job-1", "12:00"));
        }
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        if (panel.timelineModel.size() != 100)
            throw new AssertionError("Expected 100 timeline entries, got " + panel.timelineModel.size());
        if (!panel.timelineModel.get(0).startsWith("2 "))
            throw new AssertionError("First entry should be sequence 2, got: " + panel.timelineModel.get(0));
        if (!panel.timelineModel.get(99).startsWith("101 "))
            throw new AssertionError("Last entry should be sequence 101, got: " + panel.timelineModel.get(99));
        if (!panel.timelineOrder.get(0).equals("2"))
            throw new AssertionError("First order key should be 2, got " + panel.timelineOrder.get(0));
        if (panel.timelineMap.containsKey("1"))
            throw new AssertionError("Timeline map should not contain key 1");
        System.out.println("PASS");
    }

    static void testAttentionWidgetCounts() {
        System.out.print("testAttentionWidgetCounts... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of();
        List<Map<String, Object>> jobs = List.of(
                job("j1", "waiting", "code", List.of("dep1")),
                job("j2", "failed", "code", null),
                job("j3", "sleeping", "code", null),
                job("j4", "interrupted", "code", null),
                job("j5", "candidate", "code", null),
                job("j6", "waiting", "code", List.of())
        );
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < panel.attentionPanel.getComponentCount(); i++) {
            Component comp = panel.attentionPanel.getComponent(i);
            if (comp instanceof JPanel) {
                JPanel item = (JPanel) comp;
                for (Component c : item.getComponents()) {
                    if (c instanceof JLabel) {
                        String text = ((JLabel) c).getText();
                        String[] parts = text.split(": ");
                        if (parts.length == 2) {
                            counts.put(parts[0], Integer.parseInt(parts[1]));
                        }
                    }
                }
            }
        }

        if (counts.getOrDefault("Waiting", 0) != 2)
            throw new AssertionError("Expected Waiting:2, got " + counts.get("Waiting"));
        if (counts.getOrDefault("Failed", 0) != 1)
            throw new AssertionError("Expected Failed:1, got " + counts.get("Failed"));
        if (counts.getOrDefault("Sleeping", 0) != 1)
            throw new AssertionError("Expected Sleeping:1, got " + counts.get("Sleeping"));
        if (counts.getOrDefault("Interrupted", 0) != 1)
            throw new AssertionError("Expected Interrupted:1, got " + counts.get("Interrupted"));
        if (counts.getOrDefault("Candidate", 0) != 1)
            throw new AssertionError("Expected Candidate:1, got " + counts.get("Candidate"));
        if (counts.getOrDefault("Blockers", 0) != 1)
            throw new AssertionError("Expected Blockers:1, got " + counts.get("Blockers"));
        if (counts.containsKey("Stalled?"))
            throw new AssertionError("Did not expect Stalled?");
        System.out.println("PASS");
    }

    static void testStalledDetection() {
        System.out.print("testStalledDetection... ");
        // Ant with last_event_sequence far behind current sequence
        List<Map<String, Object>> active = List.of(
                ant("job-stalled", "applying", 3, 1L)
        );
        // Provide events up to sequence 20 so currentSeq becomes 20
        List<Map<String, Object>> events = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            events.add(event(String.valueOf(i), "type", "job-other", "12:00"));
        }
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        // Check that stalled indicator appears in attention widget
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < panel.attentionPanel.getComponentCount(); i++) {
            Component comp = panel.attentionPanel.getComponent(i);
            if (comp instanceof JPanel) {
                JPanel item = (JPanel) comp;
                for (Component c : item.getComponents()) {
                    if (c instanceof JLabel) {
                        String text = ((JLabel) c).getText();
                        String[] parts = text.split(": ");
                        if (parts.length == 2) {
                            counts.put(parts[0], Integer.parseInt(parts[1]));
                        }
                    }
                }
            }
        }
        if (!counts.containsKey("Stalled?"))
            throw new AssertionError("Expected Stalled? in attention widget, but not found");
        if (counts.get("Stalled?") != 1)
            throw new AssertionError("Expected Stalled?:1, got " + counts.get("Stalled?"));

        // Also check that the ant card shows stalled indicator
        JPanel firstCard = (JPanel) panel.activePanel.getComponent(0);
        boolean hasStalledLabel = false;
        for (Component c : firstCard.getComponents()) {
            if (c instanceof JLabel) {
                String text = ((JLabel) c).getText();
                if (text.contains("stalled?")) {
                    hasStalledLabel = true;
                    break;
                }
            }
        }
        if (!hasStalledLabel)
            throw new AssertionError("Ant card should contain 'stalled?' indicator");
        System.out.println("PASS");
    }

    static void testAntCardClick() {
        System.out.print("testAntCardClick... ");
        List<Map<String, Object>> active = List.of(
                ant("click-job", "applying", 2, 3L)
        );
        List<Map<String, Object>> events = List.of(
                event("1", "start", "click-job", "12:00"),
                event("2", "tool", "click-job", "12:01"),
                event("3", "tool", "click-job", "12:02")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        JPanel firstCard = (JPanel) panel.activePanel.getComponent(0);
        // Simulate click
        MouseEvent me = new MouseEvent(firstCard, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, 5, 5, 0, false);
        for (MouseListener ml : firstCard.getMouseListeners()) {
            ml.mouseClicked(me);
        }
        if (selected.size() != 1 || !selected.get(0).equals("click-job"))
            throw new AssertionError("Expected selected job 'click-job', got " + selected);
        System.out.println("PASS");
    }

    static void testTimelineClick() {
        System.out.print("testTimelineClick... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                event("1", "start", "timeline-job", "12:00")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        // Simulate click on first timeline entry
        // We need to trigger the mouse listener on the timeline list
        MouseEvent me = new MouseEvent(panel.timelineList, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, 5, 5, 0, false);
        for (MouseListener ml : panel.timelineList.getMouseListeners()) {
            ml.mouseClicked(me);
        }
        if (selected.size() != 1 || !selected.get(0).equals("timeline-job"))
            throw new AssertionError("Expected selected job 'timeline-job', got " + selected);
        System.out.println("PASS");
    }

    static void testAutoFollowToggle() {
        System.out.print("testAutoFollowToggle... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                event("1", "start", "job-1", "12:00")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        // Initially auto-follow should be true
        if (!panel.followToggle.isSelected())
            throw new AssertionError("Auto-follow toggle should be initially selected");
        // Toggle off
        panel.followToggle.doClick();
        if (panel.followToggle.isSelected())
            throw new AssertionError("Auto-follow toggle should be deselected after click");
        System.out.println("PASS");
    }

    static void testNoStalledWhenActive() {
        System.out.print("testNoStalledWhenActive... ");
        // Ant with recent activity (gap <= threshold)
        List<Map<String, Object>> active = List.of(
                ant("active-job", "applying", 5, 20L)
        );
        List<Map<String, Object>> events = new ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            events.add(event(String.valueOf(i), "type", "active-job", "12:00"));
        }
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        // Check no stalled indicator in attention widget
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < panel.attentionPanel.getComponentCount(); i++) {
            Component comp = panel.attentionPanel.getComponent(i);
            if (comp instanceof JPanel) {
                JPanel item = (JPanel) comp;
                for (Component c : item.getComponents()) {
                    if (c instanceof JLabel) {
                        String text = ((JLabel) c).getText();
                        String[] parts = text.split(": ");
                        if (parts.length == 2) {
                            counts.put(parts[0], Integer.parseInt(parts[1]));
                        }
                    }
                }
            }
        }
        if (counts.containsKey("Stalled?"))
            throw new AssertionError("Did not expect Stalled? for active ant");
        // Also check ant card does not contain stalled label
        JPanel firstCard = (JPanel) panel.activePanel.getComponent(0);
        for (Component c : firstCard.getComponents()) {
            if (c instanceof JLabel) {
                String text = ((JLabel) c).getText();
                if (text.contains("stalled?"))
                    throw new AssertionError("Ant card should not contain 'stalled?' for active ant");
            }
        }
        System.out.println("PASS");
    }

    // ── New tests for inference slot transformation and attention widget ──

    static void testInferenceSlotEventTransformation() {
        System.out.print("testInferenceSlotEventTransformation... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                eventWithDetail("1", "Waiting for inference slot 2/4", "job-1", "12:00")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        if (panel.timelineModel.size() != 1)
            throw new AssertionError("Expected 1 timeline entry, got " + panel.timelineModel.size());
        String entry = panel.timelineModel.get(0);
        if (!entry.contains("Waiting for inference slot · Work slice turn 2 of 4"))
            throw new AssertionError("Timeline entry should contain transformed text, got: " + entry);
        // Also check that sequence and job are preserved
        if (!entry.startsWith("1 "))
            throw new AssertionError("Entry should start with sequence 1, got: " + entry);
        if (!entry.contains("job-1"))
            throw new AssertionError("Entry should contain job-1, got: " + entry);
        if (!entry.contains("@12:00"))
            throw new AssertionError("Entry should contain @12:00, got: " + entry);
        System.out.println("PASS");
    }

    static void testInferenceSlotEventTurnExceedsTotal() {
        System.out.print("testInferenceSlotEventTurnExceedsTotal... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                eventWithDetail("1", "Waiting for inference slot 5/4", "job-1", "12:00")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        if (panel.timelineModel.size() != 1)
            throw new AssertionError("Expected 1 timeline entry, got " + panel.timelineModel.size());
        String entry = panel.timelineModel.get(0);
        // Should fallback to raw detail because turn > total
        if (!entry.contains("Waiting for inference slot 5/4"))
            throw new AssertionError("Entry should contain raw detail, got: " + entry);
        if (entry.contains("Work slice turn"))
            throw new AssertionError("Entry should not contain transformed text, got: " + entry);
        System.out.println("PASS");
    }

    static void testInferenceSlotEventNonInteger() {
        System.out.print("testInferenceSlotEventNonInteger... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                eventWithDetail("1", "Waiting for inference slot a/b", "job-1", "12:00")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        if (panel.timelineModel.size() != 1)
            throw new AssertionError("Expected 1 timeline entry, got " + panel.timelineModel.size());
        String entry = panel.timelineModel.get(0);
        // Should fallback to raw detail because non-integer
        if (!entry.contains("Waiting for inference slot a/b"))
            throw new AssertionError("Entry should contain raw detail, got: " + entry);
        if (entry.contains("Work slice turn"))
            throw new AssertionError("Entry should not contain transformed text, got: " + entry);
        System.out.println("PASS");
    }

    static void testInferenceSlotEventNoDetail() {
        System.out.print("testInferenceSlotEventNoDetail... ");
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                event("1", "start", "job-1", "12:00")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        if (panel.timelineModel.size() != 1)
            throw new AssertionError("Expected 1 timeline entry, got " + panel.timelineModel.size());
        String entry = panel.timelineModel.get(0);
        if (!entry.contains("start"))
            throw new AssertionError("Entry should contain type 'start', got: " + entry);
        System.out.println("PASS");
    }

    static void testInferenceSlotEventPreservesSequenceAndJob() {
        System.out.print("testInferenceSlotEventPreservesSequenceAndJob... ");
        // Multiple events to ensure ordering and content
        List<Map<String, Object>> active = List.of();
        List<Map<String, Object>> events = List.of(
                eventWithDetail("1", "Waiting for inference slot 2/4", "job-A", "12:00"),
                eventWithDetail("2", "Waiting for inference slot 1/4", "job-B", "12:01"),
                event("3", "tool", "job-A", "12:02")
        );
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        if (panel.timelineModel.size() != 3)
            throw new AssertionError("Expected 3 timeline entries, got " + panel.timelineModel.size());
        // Check first entry
        String e1 = panel.timelineModel.get(0);
        if (!e1.startsWith("1 ") || !e1.contains("job-A") || !e1.contains("Work slice turn 2 of 4"))
            throw new AssertionError("First entry malformed: " + e1);
        // Check second entry
        String e2 = panel.timelineModel.get(1);
        if (!e2.startsWith("2 ") || !e2.contains("job-B") || !e2.contains("Work slice turn 1 of 4"))
            throw new AssertionError("Second entry malformed: " + e2);
        // Check third entry (no detail)
        String e3 = panel.timelineModel.get(2);
        if (!e3.startsWith("3 ") || !e3.contains("tool") || !e3.contains("job-A"))
            throw new AssertionError("Third entry malformed: " + e3);
        System.out.println("PASS");
    }

    static void testAttentionWidgetInferenceSlots() {
        System.out.print("testAttentionWidgetInferenceSlots... ");
        List<Map<String, Object>> active = List.of(
                ant("job-1", "applying", 3, 5L),
                ant("job-2", "reviewing", 1, 2L)
        );
        List<Map<String, Object>> events = List.of();
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        // Override limit to 4 (default from makeSnapshot)
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < panel.attentionPanel.getComponentCount(); i++) {
            Component comp = panel.attentionPanel.getComponent(i);
            if (comp instanceof JPanel) {
                JPanel item = (JPanel) comp;
                for (Component c : item.getComponents()) {
                    if (c instanceof JLabel) {
                        String text = ((JLabel) c).getText();
                        String[] parts = text.split(": ");
                        if (parts.length == 2) {
                            counts.put(parts[0], Integer.parseInt(parts[1]));
                        }
                    }
                }
            }
        }
        if (counts.getOrDefault("Inference slots", 0) != 4)
            throw new AssertionError("Expected Inference slots:4, got " + counts.get("Inference slots"));
        if (counts.getOrDefault("Thinking", 0) != 2)
            throw new AssertionError("Expected Thinking:2, got " + counts.get("Thinking"));
        // Should not have Occupied because snapshot lacks occupied_slots
        if (counts.containsKey("Occupied"))
            throw new AssertionError("Did not expect Occupied without occupied_slots");
        System.out.println("PASS");
    }

    static void testAttentionWidgetOccupiedSlotsPresent() {
        System.out.print("testAttentionWidgetOccupiedSlotsPresent... ");
        List<Map<String, Object>> active = List.of(
                ant("job-1", "applying", 3, 5L)
        );
        List<Map<String, Object>> events = List.of();
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        snap.put("occupied_slots", 3);
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < panel.attentionPanel.getComponentCount(); i++) {
            Component comp = panel.attentionPanel.getComponent(i);
            if (comp instanceof JPanel) {
                JPanel item = (JPanel) comp;
                for (Component c : item.getComponents()) {
                    if (c instanceof JLabel) {
                        String text = ((JLabel) c).getText();
                        String[] parts = text.split(": ");
                        if (parts.length == 2) {
                            counts.put(parts[0], Integer.parseInt(parts[1]));
                        }
                    }
                }
            }
        }
        if (counts.getOrDefault("Occupied", 0) != 3)
            throw new AssertionError("Expected Occupied:3, got " + counts.get("Occupied"));
        System.out.println("PASS");
    }

    static void testAttentionWidgetOccupiedSlotsAbsent() {
        System.out.print("testAttentionWidgetOccupiedSlotsAbsent... ");
        List<Map<String, Object>> active = List.of(
                ant("job-1", "applying", 3, 5L)
        );
        List<Map<String, Object>> events = List.of();
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        // No occupied_slots key
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < panel.attentionPanel.getComponentCount(); i++) {
            Component comp = panel.attentionPanel.getComponent(i);
            if (comp instanceof JPanel) {
                JPanel item = (JPanel) comp;
                for (Component c : item.getComponents()) {
                    if (c instanceof JLabel) {
                        String text = ((JLabel) c).getText();
                        String[] parts = text.split(": ");
                        if (parts.length == 2) {
                            counts.put(parts[0], Integer.parseInt(parts[1]));
                        }
                    }
                }
            }
        }
        if (counts.containsKey("Occupied"))
            throw new AssertionError("Did not expect Occupied when occupied_slots is absent");
        System.out.println("PASS");
    }

    static void testAttentionWidgetInferenceSlotsWithDifferentLimit() {
        System.out.print("testAttentionWidgetInferenceSlotsWithDifferentLimit... ");
        List<Map<String, Object>> active = List.of(
                ant("job-1", "applying", 3, 5L)
        );
        List<Map<String, Object>> events = List.of();
        List<Map<String, Object>> jobs = List.of();
        Map<String, Object> snap = makeSnapshot(active, events, jobs);
        snap.put("limit", 16); // override limit
        List<String> selected = new ArrayList<>();
        ColonyDashboardActivity panel = new ColonyDashboardActivity(snap, selected::add);

        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < panel.attentionPanel.getComponentCount(); i++) {
            Component comp = panel.attentionPanel.getComponent(i);
            if (comp instanceof JPanel) {
                JPanel item = (JPanel) comp;
                for (Component c : item.getComponents()) {
                    if (c instanceof JLabel) {
                        String text = ((JLabel) c).getText();
                        String[] parts = text.split(": ");
                        if (parts.length == 2) {
                            counts.put(parts[0], Integer.parseInt(parts[1]));
                        }
                    }
                }
            }
        }
        if (counts.getOrDefault("Inference slots", 0) != 16)
            throw new AssertionError("Expected Inference slots:16, got " + counts.get("Inference slots"));
        if (counts.getOrDefault("Thinking", 0) != 1)
            throw new AssertionError("Expected Thinking:1, got " + counts.get("Thinking"));
        System.out.println("PASS");
    }
}
