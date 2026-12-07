import toys.ColonyDashboardTrends;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.util.*;
import java.util.List;

/**
 * Regression fixture for ColonyDashboardTrends.
 * Verifies bounded history, sampling cadence, run‑reset boundaries,
 * empty/warmup state, and stop lifecycle.
 */
public class ColonyDashboardTrendsTest {

    private static final int MAX_SAMPLES = 360;

    public static void main(String[] args) throws Exception {
        // Must be on EDT for Swing components
        SwingUtilities.invokeAndWait(() -> {
            try {
                testEmptyState();
                testSampling();
                testBoundedHistory();
                testRunResetDetection();
                testStop();
                System.out.println("All ColonyDashboardTrends tests passed.");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    // -----------------------------------------------------------------
    // Helpers to access private internals via reflection
    // -----------------------------------------------------------------
    private static Field samplesField() throws Exception {
        Field f = ColonyDashboardTrends.class.getDeclaredField("samples");
        f.setAccessible(true);
        return f;
    }

    private static Field samplerField() throws Exception {
        Field f = ColonyDashboardTrends.class.getDeclaredField("sampler");
        f.setAccessible(true);
        return f;
    }

    private static Method takeSampleMethod() throws Exception {
        Method m = ColonyDashboardTrends.class.getDeclaredMethod("takeSample");
        m.setAccessible(true);
        return m;
    }

    @SuppressWarnings("unchecked")
    private static List<?> getSamples(ColonyDashboardTrends panel) throws Exception {
        return (List<?>) samplesField().get(panel);
    }

    private static javax.swing.Timer getSampler(ColonyDashboardTrends panel) throws Exception {
        return (javax.swing.Timer) samplerField().get(panel);
    }

    private static void takeSample(ColonyDashboardTrends panel) throws Exception {
        takeSampleMethod().invoke(panel);
    }

    // -----------------------------------------------------------------
    // Tests
    // -----------------------------------------------------------------

    private static void testEmptyState() throws Exception {
        // Create panel with a supplier that returns null to simulate no data yet
        ColonyDashboardTrends panel = new ColonyDashboardTrends(() -> null);
        List<?> samples = getSamples(panel);
        if (!samples.isEmpty()) throw new AssertionError("expected empty samples for null supplier");
        panel.stop();

        // Verify paintComponent does not throw with empty samples
        BufferedImage img = new BufferedImage(100, 50, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        panel.paint(g);
        g.dispose();
        System.out.println("  PASS testEmptyState");
    }

    private static void testSampling() throws Exception {
        final long[] counter = {0L};
        ColonyDashboardTrends panel = new ColonyDashboardTrends(() -> {
            counter[0]++;
            Map<String,Object> m = new LinkedHashMap<>();
            m.put("run", 0L);
            m.put("confirmed_spend", counter[0] * 100L);
            m.put("estimated_spend", counter[0] * 150L);
            m.put("applied_count", counter[0] * 2L);
            m.put("matching_ratio", (counter[0] % 5 + 1) + "/10");
            m.put("active_slices", 2L);
            return m;
        });

        // Take 5 samples
        for (int i = 0; i < 5; i++) {
            takeSample(panel);
        }

        List<?> samples = getSamples(panel);
        if (samples.size() != 5) throw new AssertionError("expected 5 samples, got " + samples.size());

        // Verify monotonic elapsed and increasing values
        long lastElapsed = -1;
        long lastConfirmed = -1;
        for (Object s : samples) {
            // Sample is a record; access fields via reflection
            long elapsed = (Long) s.getClass().getDeclaredMethod("elapsed").invoke(s);
            long confirmed = (Long) s.getClass().getDeclaredMethod("confirmed").invoke(s);
            if (elapsed <= lastElapsed) throw new AssertionError("elapsed not monotonic");
            if (confirmed <= lastConfirmed) throw new AssertionError("confirmed not increasing");
            lastElapsed = elapsed;
            lastConfirmed = confirmed;
        }

        panel.stop();
        System.out.println("  PASS testSampling");
    }

    private static void testBoundedHistory() throws Exception {
        final long[] counter = {0L};
        ColonyDashboardTrends panel = new ColonyDashboardTrends(() -> {
            counter[0]++;
            Map<String,Object> m = new LinkedHashMap<>();
            m.put("run", 0L);
            m.put("confirmed_spend", counter[0] * 100L);
            m.put("estimated_spend", counter[0] * 150L);
            m.put("applied_count", counter[0] * 2L);
            m.put("matching_ratio", "3/10");
            m.put("active_slices", 2L);
            return m;
        });

        // Take MAX_SAMPLES + 10 samples
        int extra = 10;
        for (int i = 0; i < MAX_SAMPLES + extra; i++) {
            takeSample(panel);
        }

        List<?> samples = getSamples(panel);
        if (samples.size() != MAX_SAMPLES) throw new AssertionError("expected " + MAX_SAMPLES + " samples, got " + samples.size());

        // Verify the oldest sample has been removed (counter should reflect only last MAX_SAMPLES)
        long firstConfirmed = (Long) samples.get(0).getClass().getDeclaredMethod("confirmed").invoke(samples.get(0));
        // The first sample after trimming should correspond to counter value = extra + 1 (since counter started at 1)
        long expectedFirst = (extra + 1) * 100L;
        if (firstConfirmed != expectedFirst) throw new AssertionError("expected first confirmed " + expectedFirst + ", got " + firstConfirmed);

        panel.stop();
        System.out.println("  PASS testBoundedHistory");
    }

    private static void testRunResetDetection() throws Exception {
        final long[] run = {0L};
        final long[] tick = {0L};
        ColonyDashboardTrends panel = new ColonyDashboardTrends(() -> {
            tick[0]++;
            // Simulate run reset every 4 samples
            if (tick[0] % 4 == 0) {
                run[0]++;
            }
            Map<String,Object> m = new LinkedHashMap<>();
            m.put("run", run[0]);
            m.put("confirmed_spend", tick[0] * 100L);
            m.put("estimated_spend", tick[0] * 150L);
            m.put("applied_count", tick[0] * 2L);
            m.put("matching_ratio", "5/10");
            m.put("active_slices", 2L);
            return m;
        });

        // Take 10 samples to get a few resets
        for (int i = 0; i < 10; i++) {
            takeSample(panel);
        }

        List<?> samples = getSamples(panel);
        if (samples.size() != 10) throw new AssertionError("expected 10 samples");

        // Count run changes
        int resetCount = 0;
        long prevRun = (Long) samples.get(0).getClass().getDeclaredMethod("run").invoke(samples.get(0));
        for (int i = 1; i < samples.size(); i++) {
            long curRun = (Long) samples.get(i).getClass().getDeclaredMethod("run").invoke(samples.get(i));
            if (curRun != prevRun) {
                resetCount++;
                prevRun = curRun;
            }
        }
        if (resetCount == 0) throw new AssertionError("expected at least one run reset");

        panel.stop();
        System.out.println("  PASS testRunResetDetection");
    }

    private static void testStop() throws Exception {
        ColonyDashboardTrends panel = new ColonyDashboardTrends(() -> {
            Map<String,Object> m = new LinkedHashMap<>();
            m.put("run", 0L);
            m.put("confirmed_spend", 100L);
            m.put("estimated_spend", 150L);
            m.put("applied_count", 2L);
            m.put("matching_ratio", "3/10");
            m.put("active_slices", 1L);
            return m;
        });

        javax.swing.Timer sampler = getSampler(panel);
        if (!sampler.isRunning()) throw new AssertionError("timer should be running after construction");

        panel.stop();
        if (sampler.isRunning()) throw new AssertionError("timer should be stopped after stop()");

        // Stopping again should be harmless
        panel.stop();
        if (sampler.isRunning()) throw new AssertionError("timer should remain stopped");

        System.out.println("  PASS testStop");
    }
}