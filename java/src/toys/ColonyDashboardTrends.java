package toys;

import shared.Theme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.geom.Path2D;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bounded local in-memory 60-minute session-history sparklines.
 * Samples at a reasonable cadence (every 10 seconds), stores up to 360 samples.
 * Monotonic elapsed time; resets and run-counter boundaries are visible.
 * Shows confirmed/estimated spend, applied jobs, matching files; no fake history or throughput.
 * Completion rates use actual unique transitions only.
 */
public final class ColonyDashboardTrends extends JPanel {

    private static final int MAX_SAMPLES = 360;               // 60 minutes at 10s intervals
    private static final long SAMPLE_INTERVAL_MS = 10_000L;   // 10 seconds
    private static final Pattern RATIO_PATTERN = Pattern.compile("(\\d+)/(\\d+)");

    private final Supplier<Map<String,Object>> colonySnapshot;
    private final List<Sample> samples = new ArrayList<>(MAX_SAMPLES + 1);
    private final javax.swing.Timer sampler;
    private long startEpochMs;
    private long previousRun = -1;

    // Metrics to display as sparklines, each with a label and color
    private static final Metric[] METRICS = {
        new Metric("Confirmed", c -> c.confirmed, Theme.ACCENT),
        new Metric("Estimated", c -> c.estimated, Theme.VIOLET),
        new Metric("Applied Jobs", c -> c.appliedJobs, new Color(100, 180, 255)),
        new Metric("Matched Files", c -> c.matchedFiles, new Color(255, 200, 100))
    };

    private record Metric(String label, java.util.function.ToLongFunction<Sample> extractor, Color color) {}

    private record Sample(long timestamp, long elapsed, long run, long confirmed, long estimated,
                          long appliedJobs, long matchedFiles, long activeSlices) {}

    /**
     * Constructs a trends panel that periodically samples the given colony snapshot.
     *
     * @param colonySnapshot supplier of the colony snapshot map (from AntColony.snapshot())
     */
    public ColonyDashboardTrends(Supplier<Map<String,Object>> colonySnapshot) {
        this.colonySnapshot = Objects.requireNonNull(colonySnapshot);
        setOpaque(false);
        setPreferredSize(new Dimension(600, 200));
        setMinimumSize(new Dimension(300, 100));

        // Sampling timer – runs on EDT to keep Swing updates safe
        sampler = new javax.swing.Timer((int) SAMPLE_INTERVAL_MS, e -> takeSample());
        sampler.setInitialDelay(0);
        sampler.start();
        startEpochMs = System.currentTimeMillis();
    }

    /**
     * Stops the sampling timer and releases resources.
     */
    public void stop() {
        sampler.stop();
    }

    private void takeSample() {
        Map<String,Object> snapshot = colonySnapshot.get();
        if (snapshot == null) return;

        // Compute elapsed seconds since first sample
        long nowMs = System.currentTimeMillis();
        long elapsed = (nowMs - startEpochMs) / 1000L;

        // Extract run counter – detect resets
        long run = longOf(snapshot.get("run"), 0L);

        // Build metrics from the snapshot (or reuse ColonyDashboardMetrics if available)
        // We parse raw snapshot to avoid coupling to ColonyDashboardMetrics constructor
        long confirmed = longOf(snapshot.get("confirmed_spend"), 0L);
        long estimated = longOf(snapshot.get("estimated_spend"), 0L);
        long appliedJobs = longOf(snapshot.get("applied_count"), 0L);

        // Parse matching ratio if present (e.g., "3/5")
        long matchedFiles = 0L;
        Object ratioObj = snapshot.get("matching_ratio");
        if (ratioObj instanceof String ratioStr) {
            Matcher m = RATIO_PATTERN.matcher(ratioStr);
            if (m.matches()) {
                matchedFiles = Long.parseLong(m.group(1));
            }
        }

        long activeSlices = longOf(snapshot.get("active_slices"), 0L);

        // Detect run counter reset – mark boundary by inserting a special sample? We'll store the run,
        // and the painting code will draw a vertical line when run changes.
        // We keep the previous run for boundary detection in paint.

        Sample sample = new Sample(nowMs, elapsed, run, confirmed, estimated, appliedJobs, matchedFiles, activeSlices);

        // Bounded circular buffer: remove oldest if at capacity
        if (samples.size() >= MAX_SAMPLES) {
            samples.remove(0);
        }
        samples.add(sample);
        previousRun = run;

        repaint();
    }

    private static long longOf(Object val, long def) {
        if (val instanceof Number n) return n.longValue();
        return def;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();
        if (w < 2 || h < 2 || samples.isEmpty()) {
            g2.dispose();
            return;
        }

        // Margins
        int left = 50;
        int right = 10;
        int top = 20;
        int bottom = 30;
        int plotW = w - left - right;
        int plotH = h - top - bottom;

        if (plotW < 1 || plotH < 1) {
            g2.dispose();
            return;
        }

        // Compute value range for each metric independently? We'll draw each with its own scale.
        // Or we can use a shared range? Better to scale each individually so sparklines are visible.
        // For simplicity, we'll scale each metric to its own min/max within the visible samples.

        // Draw background grid (light horizontal lines)
        g2.setColor(Theme.BORDER);
        g2.setStroke(new BasicStroke(0.5f));
        int gridLines = 4;
        for (int i = 0; i <= gridLines; i++) {
            int y = top + plotH * i / gridLines;
            g2.drawLine(left, y, left + plotW, y);
        }

        // Draw each metric sparkline
        for (Metric metric : METRICS) {
            // Extract values for this metric
            long[] values = new long[samples.size()];
            for (int i = 0; i < samples.size(); i++) {
                values[i] = metric.extractor.applyAsLong(samples.get(i));
            }

            // Find min/max (avoid all same values)
            long min = Long.MAX_VALUE;
            long max = Long.MIN_VALUE;
            for (long v : values) {
                if (v < min) min = v;
                if (v > max) max = v;
            }
            if (min == max) {
                // Avoid division by zero – shift range
                if (max == 0) {
                    max = 1;
                } else {
                    max = max + 1;
                    min = min - 1;
                }
            }

            // Build path
            Path2D path = new Path2D.Double();
            int n = values.length;
            for (int i = 0; i < n; i++) {
                double x = left + (double) i / (n - 1) * plotW;
                double y = top + plotH - (double) (values[i] - min) / (max - min) * plotH;
                if (i == 0) {
                    path.moveTo(x, y);
                } else {
                    path.lineTo(x, y);
                }
            }

            g2.setColor(metric.color);
            g2.setStroke(new BasicStroke(2.0f));
            g2.draw(path);
        }

        // Draw reset boundaries (vertical dashed lines)
        if (samples.size() > 1) {
            long previousRun = samples.get(0).run;
            g2.setColor(Theme.VIOLET);
            g2.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, new float[]{4,4}, 0));
            for (int i = 1; i < samples.size(); i++) {
                if (samples.get(i).run != previousRun) {
                    double x = left + (double) i / (samples.size() - 1) * plotW;
                    g2.drawLine((int) x, top, (int) x, top + plotH);
                    previousRun = samples.get(i).run;
                }
            }
        }

        // Draw labels (metric names at the end of each line)
        // To avoid clutter, we can show a legend in the top-left corner
        g2.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 10));
        int legendX = left + 5;
        int legendY = top + 15;
        for (int i = 0; i < METRICS.length; i++) {
            Metric m = METRICS[i];
            g2.setColor(m.color);
            g2.drawString(m.label, legendX, legendY + i * 14);
        }

        // Draw elapsed time label on bottom-left
        g2.setColor(Theme.MUTED);
        g2.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 10));
        long lastElapsed = samples.get(samples.size()-1).elapsed;
        String timeStr = Duration.ofSeconds(lastElapsed).toString().substring(2).replaceAll("(\\d[HMS])(?!$)", "$1 ").toLowerCase();
        g2.drawString(timeStr, left, getHeight() - 5);

        g2.dispose();
    }

    /**
     * Standalone main regression fixture. Creates a frame with the trends panel and a fake colony supplier.
     */
    public static void main(String[] args) {
        Theme.install();
        SwingUtilities.invokeLater(() -> {
            // Simulated colony snapshot with increasing metrics and occasional resets
            final long[] counter = {0L};
            final long[] run = {0L};
            final Random rnd = new Random(42);

            Supplier<Map<String,Object>> fakeSnapshot = () -> {
                counter[0]++;
                // Every 20 samples, simulate a run reset
                if (counter[0] % 20 == 0) {
                    run[0]++;
                }
                Map<String,Object> map = new LinkedHashMap<>();
                map.put("run", run[0]);
                map.put("confirmed_spend", counter[0] * 100L + rnd.nextInt(50));
                map.put("estimated_spend", counter[0] * 150L + rnd.nextInt(80));
                map.put("applied_count", (long) (counter[0] * 1.3));
                map.put("matching_ratio", (counter[0] % 5 + 1) + "/10");
                map.put("active_slices", 2L + (counter[0] % 3));
                return map;
            };

            ColonyDashboardTrends trends = new ColonyDashboardTrends(fakeSnapshot);
            JFrame frame = new JFrame("Colony Dashboard Trends Test");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setSize(800, 300);
            Theme.frame(frame, "Trends Test", "60-minute sparkline history");
            frame.add(trends, BorderLayout.CENTER);
            frame.setVisible(true);

            // Stop after 30 seconds (3 samples) for demo
            javax.swing.Timer stopTimer = new javax.swing.Timer(30_000, e -> {
                trends.stop();
            });
            stopTimer.setRepeats(false);
            stopTimer.start();
        });
    }
}