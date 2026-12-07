package tests;

import toys.ColonyDashboardDials;
import toys.ColonyDashboardMetrics;
import shared.Theme;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

/**
 * Headless rendering tests for ColonyDashboardDials at small and large sizes.
 * Standalone main regression fixture; no JUnit dependency.
 */
public final class ColonyDashboardDialsTest {

    public static void main(String[] args) {
        Theme.install();
        boolean pass = runTests();
        if (pass) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL");
            System.exit(1);
        }
    }

    private static boolean runTests() {
        final boolean[] allOk = {true};

        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    // Test 1: render with sample metrics at small size
                    System.out.print("Test small render... ");
                    ColonyDashboardDials dials = new ColonyDashboardDials();
                    dials.setMetrics(createSampleMetrics());
                    dials.setBounds(0, 0, 400, 300);
                    dials.validate();
                    BufferedImage smallImg = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D gSmall = smallImg.createGraphics();
                    dials.paint(gSmall);
                    gSmall.dispose();
                    if (isAllColor(smallImg, Theme.BG)) {
                        System.out.println("FAIL – image is all background");
                        allOk[0] = false;
                    } else {
                        System.out.println("OK");
                    }

                    // Test 2: render with sample metrics at large size
                    System.out.print("Test large render... ");
                    dials.setBounds(0, 0, 800, 600);
                    dials.validate();
                    BufferedImage largeImg = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D gLarge = largeImg.createGraphics();
                    dials.paint(gLarge);
                    gLarge.dispose();
                    if (isAllColor(largeImg, Theme.BG)) {
                        System.out.println("FAIL – image is all background");
                        allOk[0] = false;
                    } else {
                        System.out.println("OK");
                    }

                    // Test 3: render with null metrics (empty state)
                    System.out.print("Test null metrics render... ");
                    ColonyDashboardDials emptyDials = new ColonyDashboardDials();
                    emptyDials.setMetrics(null);
                    emptyDials.setBounds(0, 0, 400, 300);
                    emptyDials.validate();
                    BufferedImage emptyImg = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D gEmpty = emptyImg.createGraphics();
                    emptyDials.paint(gEmpty);
                    gEmpty.dispose();
                    // Should not throw; image may be mostly background but not necessarily all
                    System.out.println("OK (no exception)");

                } catch (Exception e) {
                    System.out.println("FAIL – exception: " + e.getMessage());
                    e.printStackTrace();
                    allOk[0] = false;
                }
            });
        } catch (Exception e) {
            System.out.println("FAIL – EDT error: " + e.getMessage());
            e.printStackTrace();
            allOk[0] = false;
        }

        return allOk[0];
    }

    /** Returns true if every pixel in the image equals the given colour. */
    private static boolean isAllColor(BufferedImage img, Color color) {
        int target = color.getRGB();
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (img.getRGB(x, y) != target) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Build a realistic metrics snapshot for testing. */
    private static ColonyDashboardMetrics createSampleMetrics() {
        Map<String, Object> snapshot = new LinkedHashMap<>();

        snapshot.put("summaryState", "Running");

        // Jobs covering all receipt states
        List<Map<String, Object>> jobs = new ArrayList<>();
        jobs.add(job("applied", ""));
        jobs.add(job("candidate", ""));
        jobs.add(job("sleeping", ""));
        jobs.add(job("failed", ""));
        jobs.add(job("passed", "reviewed-test"));
        jobs.add(job("failed", "reviewed-test"));
        jobs.add(job("queued", ""));               // ready (no deps)
        jobs.add(job("queued", "", List.of("dep1"))); // waiting
        snapshot.put("jobs", jobs);

        // Active work slices
        List<Map<String, Object>> active = new ArrayList<>();
        active.add(new LinkedHashMap<>());
        active.add(new LinkedHashMap<>());
        active.add(new LinkedHashMap<>());
        snapshot.put("active", active);

        snapshot.put("limit", 5);

        // Budget fields (microdollars)
        Map<String, Object> budget = new LinkedHashMap<>();
        budget.put("confirmed", 1_000_000L);
        budget.put("estimated", 500_000L);
        budget.put("reserved", 200_000L);
        budget.put("allowance", 2_000_000L);
        budget.put("estimatedRemaining", 300_000L);
        budget.put("historicalUnresolved", 100_000L);
        budget.put("newUnpriced", 50_000L);
        snapshot.put("budget", budget);

        // Admission fields
        Map<String, Object> admission = new LinkedHashMap<>();
        admission.put("matchingRatio", "75%");
        admission.put("deliveryRate", "80%");
        snapshot.put("admission", admission);

        // Additional fields used by metrics accessors
        snapshot.put("attentionCount", 3);

        return new ColonyDashboardMetrics(snapshot);
    }

    private static Map<String, Object> job(String status, String kind) {
        return job(status, kind, Collections.emptyList());
    }

    private static Map<String, Object> job(String status, String kind, List<String> deps) {
        Map<String, Object> j = new LinkedHashMap<>();
        j.put("status", status);
        j.put("kind", kind);
        j.put("depends_on", deps);
        return j;
    }
}
