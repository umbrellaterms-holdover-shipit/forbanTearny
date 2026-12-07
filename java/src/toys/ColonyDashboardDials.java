package toys;

import shared.Theme;

import javax.swing.*;
import javax.swing.border.LineBorder;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.util.*;
import java.util.List;

/**
 * Dashboard dials panel: KPI cards, radial gauges, budget stack, job-state donut.
 * Reads ColonyDashboardMetrics and renders read-only monitoring visuals.
 * Designed for headless rendering tests at small/large sizes.
 */
public final class ColonyDashboardDials extends JPanel {

    private ColonyDashboardMetrics metrics;
    private final JPanel cardsPanel;
    private final JPanel gaugesPanel;
    private final JPanel budgetPanel;
    private final JPanel donutPanel;

    // Color constants for accents
    private static final Color CYAN = Theme.ACCENT;
    private static final Color VIOLET = Theme.VIOLET;
    private static final Color GREEN = new Color(80, 200, 120);
    private static final Color AMBER = new Color(255, 193, 7);
    private static final Color DARK_NAVY = Theme.PANEL;
    private static final Color TEXT = Theme.TEXT;
    private static final Color MUTED = Theme.MUTED;
    private static final Color BORDER = Theme.BORDER;

    public ColonyDashboardDials() {
        setLayout(new BorderLayout(12, 12));
        setBackground(Theme.BG);
        setBorder(Theme.inset(8));

        // Top row: KPI cards
        cardsPanel = new JPanel(new GridLayout(1, 0, 8, 0));
        cardsPanel.setOpaque(false);
        add(cardsPanel, BorderLayout.NORTH);

        // Middle row: radial gauges
        gaugesPanel = new JPanel(new GridLayout(1, 0, 8, 0));
        gaugesPanel.setOpaque(false);
        add(gaugesPanel, BorderLayout.CENTER);

        // Bottom row: budget stack and donut
        JPanel bottomRow = new JPanel(new GridLayout(1, 0, 12, 0));
        bottomRow.setOpaque(false);
        budgetPanel = new JPanel(new BorderLayout());
        budgetPanel.setOpaque(false);
        donutPanel = new JPanel(new BorderLayout());
        donutPanel.setOpaque(false);
        bottomRow.add(budgetPanel);
        bottomRow.add(donutPanel);
        add(bottomRow, BorderLayout.SOUTH);

        // Initial empty state
        setMetrics(null);
    }

    /**
     * Update the dashboard with new metrics. Safe to call from any thread.
     */
    public void setMetrics(ColonyDashboardMetrics m) {
        metrics = m;
        SwingUtilities.invokeLater(this::rebuild);
    }

    private void rebuild() {
        removeAll();
        setLayout(new BorderLayout(12, 12));
        setBackground(Theme.BG);
        setBorder(Theme.inset(8));

        // Rebuild cards
        cardsPanel.removeAll();
        if (metrics != null) {
            cardsPanel.add(createKpiCard("State", "—", MUTED));
            cardsPanel.add(createKpiCard("Workers", String.valueOf(metrics.activeSlices()), CYAN));
            cardsPanel.add(createKpiCard("Inference Util", formatRatio(metrics.activeSlices(), metrics.inferenceSlots()), CYAN));
            cardsPanel.add(createKpiCard("Budget", formatMicrodollars(metrics.confirmed()), GREEN));
            cardsPanel.add(createKpiCard("Applied", String.valueOf(metrics.appliedCount()), AMBER));
            cardsPanel.add(createKpiCard("Candidates", String.valueOf(metrics.candidateCount()), AMBER));
            cardsPanel.add(createKpiCard("Ready/Waiting", metrics.readyCount() + "/" + metrics.waitingCount(), VIOLET));
        } else {
            for (int i = 0; i < 7; i++) {
                cardsPanel.add(createKpiCard("—", "—", MUTED));
            }
        }

        // Rebuild gauges
        gaugesPanel.removeAll();
        if (metrics != null) {
            gaugesPanel.add(new RadialGauge("Slots Used", metrics.activeSlices(), metrics.inferenceSlots(), CYAN));
            gaugesPanel.add(new RadialGauge("Budget Committed", metrics.confirmed(), metrics.allowance(), GREEN));
            gaugesPanel.add(new RadialGauge("Checkout Matching", metrics.matchingRatio(), VIOLET));
        } else {
            for (int i = 0; i < 3; i++) {
                gaugesPanel.add(new RadialGauge("—", 0L, 1L, MUTED));
            }
        }

        // Rebuild budget stack
        budgetPanel.removeAll();
        if (metrics != null) {
            budgetPanel.add(new BudgetStack(metrics), BorderLayout.CENTER);
        } else {
            budgetPanel.add(new JLabel("No budget data", SwingConstants.CENTER));
        }

        // Rebuild donut
        donutPanel.removeAll();
        if (metrics != null) {
            donutPanel.add(new DonutChart(metrics), BorderLayout.CENTER);
        } else {
            donutPanel.add(new JLabel("No job data", SwingConstants.CENTER));
        }

        revalidate();
        repaint();
    }

    private JPanel createKpiCard(String label, String value, Color accent) {
        JPanel card = Theme.card();
        card.setLayout(new BorderLayout(4, 4));
        card.setBackground(DARK_NAVY);
        card.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(accent.darker(), 1, true),
                Theme.inset(10)));

        JLabel titleLabel = Theme.caption(label);
        titleLabel.setForeground(MUTED);
        titleLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        card.add(titleLabel, BorderLayout.NORTH);

        JLabel valueLabel = new JLabel(value);
        valueLabel.setForeground(TEXT);
        valueLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        valueLabel.setHorizontalAlignment(SwingConstants.LEFT);
        card.add(valueLabel, BorderLayout.CENTER);

        // Tooltip
        card.setToolTipText(label + ": " + value);

        // Accessible
        card.getAccessibleContext().setAccessibleName(label + " " + value);

        return card;
    }

    private static String formatRatio(int numerator, int denominator) {
        if (denominator <= 0) return "N/A";
        if (numerator > denominator) return "Over-cap";
        return String.format("%.0f%%", 100.0 * numerator / denominator);
    }

    private static String formatRatio(long numerator, long denominator) {
        if (denominator <= 0) return "N/A";
        if (numerator > denominator) return "Over-cap";
        return String.format("%.0f%%", 100.0 * numerator / denominator);
    }

    private static String formatMicrodollars(long microdollars) {
        if (microdollars < 0) return "N/A";
        double dollars = microdollars / 1_000_000.0;
        return String.format("$%.2f", dollars);
    }

    // ---- Radial Gauge ----
    private static class RadialGauge extends JPanel {
        private final String label;
        private final long value;
        private final long max;
        private final Color color;
        private final String displayText;

        RadialGauge(String label, long value, long max, Color color) {
            this.label = label;
            this.value = value;
            this.max = max;
            this.color = color;
            this.displayText = formatRatio(value, max);
            setPreferredSize(new Dimension(120, 140));
            setMinimumSize(new Dimension(80, 100));
            setOpaque(false);
            setToolTipText(label + ": " + displayText);
            getAccessibleContext().setAccessibleName(label + " " + displayText);
        }

        RadialGauge(String label, String ratioText, Color color) {
            this.label = label;
            this.value = 0;
            this.max = 1;
            this.color = color;
            this.displayText = ratioText;
            setPreferredSize(new Dimension(120, 140));
            setMinimumSize(new Dimension(80, 100));
            setOpaque(false);
            setToolTipText(label + ": " + displayText);
            getAccessibleContext().setAccessibleName(label + " " + displayText);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            int diameter = Math.min(w, h) - 20;
            int x = (w - diameter) / 2;
            int y = 10;

            // Background arc (full circle)
            g2.setColor(new Color(53, 68, 84));
            g2.setStroke(new BasicStroke(8, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g2.draw(new Arc2D.Double(x, y, diameter, diameter, 0, 360, Arc2D.OPEN));

            // Foreground arc
            double fraction = 0.0;
            if (max > 0 && value >= 0) {
                fraction = Math.min(1.0, (double) value / max);
            }
            int startAngle = 90;
            int arcAngle = (int) Math.round(fraction * 360);
            g2.setColor(color);
            g2.setStroke(new BasicStroke(8, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g2.draw(new Arc2D.Double(x, y, diameter, diameter, startAngle, -arcAngle, Arc2D.OPEN));

            // Center text
            g2.setColor(TEXT);
            g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            FontMetrics fm = g2.getFontMetrics();
            String text = displayText;
            int textWidth = fm.stringWidth(text);
            int textX = x + (diameter - textWidth) / 2;
            int textY = y + diameter / 2 + fm.getAscent() / 2;
            g2.drawString(text, textX, textY);

            // Label below
            g2.setColor(MUTED);
            g2.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            fm = g2.getFontMetrics();
            textWidth = fm.stringWidth(label);
            textX = (w - textWidth) / 2;
            textY = y + diameter + 20;
            g2.drawString(label, textX, textY);

            g2.dispose();
        }
    }

    // ---- Budget Stack ----
    private static class BudgetStack extends JPanel {
        private final ColonyDashboardMetrics m;

        BudgetStack(ColonyDashboardMetrics m) {
            this.m = m;
            setOpaque(false);
            setToolTipText("Budget breakdown");
            getAccessibleContext().setAccessibleName("Budget stack");
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            int barHeight = 20;
            int gap = 4;
            int startY = 10;

            // Define segments: confirmed, estimated, reserved, allowance, estimatedRemaining, historicalUnresolved, newUnpriced
            long[] amounts = {
                m.confirmed(),
                m.estimated(),
                m.reserved(),
                m.allowance(),
                m.estimatedRemaining(),
                m.historicalUnresolved(),
                m.newUnpriced()
            };
            String[] labels = {
                "Confirmed", "Estimated", "Reserved", "Allowance",
                "Est. Remaining", "Hist. Unresolved", "New Unpriced"
            };
            Color[] colors = {
                CYAN, VIOLET, GREEN, AMBER,
                new Color(200, 150, 100), new Color(150, 100, 200), new Color(100, 200, 150)
            };

            long maxAmount = 0;
            for (long a : amounts) maxAmount = Math.max(maxAmount, a);
            if (maxAmount <= 0) maxAmount = 1;

            int x = 10;
            int barWidth = w - 20;

            for (int i = 0; i < amounts.length; i++) {
                int y = startY + i * (barHeight + gap);
                int width = (int) Math.round(barWidth * (double) amounts[i] / maxAmount);
                if (amounts[i] > 0 && width < 2) width = 2;

                g2.setColor(colors[i]);
                g2.fillRoundRect(x, y, width, barHeight, 4, 4);

                g2.setColor(TEXT);
                g2.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 10));
                String text = labels[i] + ": " + formatMicrodollars(amounts[i]);
                g2.drawString(text, x + 4, y + barHeight - 4);
            }

            g2.dispose();
        }
    }

    // ---- Donut Chart ----
    private static class DonutChart extends JPanel {
        private final ColonyDashboardMetrics m;

        DonutChart(ColonyDashboardMetrics m) {
            this.m = m;
            setOpaque(false);
            setToolTipText("Job receipt states");
            getAccessibleContext().setAccessibleName("Job state donut");
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            int diameter = Math.min(w, h) - 20;
            int x = (w - diameter) / 2;
            int y = (h - diameter) / 2;

            // Collect mutually exclusive receipt states
            Map<String, Integer> slices = new LinkedHashMap<>();
            slices.put("Applied", m.appliedCount());
            slices.put("Candidate", m.candidateCount());
            slices.put("Sleeping", m.sleepingCount());
            slices.put("Failed", m.failedCount());
            slices.put("Reviewed Pass", m.reviewedPassCount());
            slices.put("Reviewed Fail", m.reviewedFailCount());
            slices.put("Ready", m.readyCount());
            slices.put("Waiting", m.waitingCount());

            int total = slices.values().stream().mapToInt(Integer::intValue).sum();
            if (total <= 0) {
                g2.setColor(MUTED);
                g2.drawString("No jobs", x + diameter / 2 - 20, y + diameter / 2);
                g2.dispose();
                return;
            }

            Color[] sliceColors = {
                CYAN, VIOLET, GREEN, AMBER,
                new Color(200, 150, 100), new Color(150, 100, 200),
                new Color(100, 200, 150), new Color(200, 100, 100)
            };

            double startAngle = 90.0;
            int i = 0;
            for (Map.Entry<String, Integer> entry : slices.entrySet()) {
                int count = entry.getValue();
                if (count <= 0) continue;
                double arcAngle = 360.0 * count / total;
                g2.setColor(sliceColors[i % sliceColors.length]);
                g2.fill(new Arc2D.Double(x, y, diameter, diameter, startAngle, -arcAngle, Arc2D.PIE));
                startAngle -= arcAngle;
                i++;
            }

            // Draw inner circle for donut effect
            int innerDiameter = (int) (diameter * 0.55);
            int innerX = x + (diameter - innerDiameter) / 2;
            int innerY = y + (diameter - innerDiameter) / 2;
            g2.setColor(getBackground());
            g2.fill(new Ellipse2D.Double(innerX, innerY, innerDiameter, innerDiameter));

            // Center text: total jobs
            g2.setColor(TEXT);
            g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            FontMetrics fm = g2.getFontMetrics();
            String totalStr = String.valueOf(total);
            int textWidth = fm.stringWidth(totalStr);
            g2.drawString(totalStr, innerX + (innerDiameter - textWidth) / 2, innerY + innerDiameter / 2 + fm.getAscent() / 2);

            g2.dispose();
        }
    }
}