package toys;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.*;
import shared.Theme;

/**
 * Grouped work graph showing jobs by lane with actual depends_on edges.
 * Supports selection callback, tooltips, and an accessible list fallback.
 * No continuous animation; static layout computed from job data.
 */
public class ColonyDashboardWorkGraph extends JPanel {

    private static final int NODE_W = 130;
    private static final int NODE_H = 28;
    private static final int HUB_W = 150;
    private static final int HUB_H = 40;
    private static final int H_GAP = 30;
    private static final int V_GAP = 8;
    private static final int LANE_GAP = 50;
    private static final int TOP_MARGIN = 70;
    private static final int LEFT_MARGIN = 20;

    private List<Map<String, Object>> jobs = List.of();
    private Map<String, List<Map<String, Object>>> grouped = Map.of();
    private Map<String, Rectangle> nodeBounds = Map.of();
    private Map<String, Rectangle> hubBounds = Map.of();
    private String selectedJobId;
    private final Consumer<String> selectionCallback;
    private final DefaultListModel<String> listModel = new DefaultListModel<>();
    private final JList<String> jobList;

    /**
     * @param selectionCallback called with job id when a node is clicked; may be null
     */
    public ColonyDashboardWorkGraph(Consumer<String> selectionCallback) {
        this.selectionCallback = selectionCallback;
        setLayout(new BorderLayout());
        setOpaque(false);

        // Accessible list fallback
        jobList = new JList<>(listModel);
        jobList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        jobList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value,
                                                          int index, boolean isSelected, boolean cellHasFocus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                l.setToolTipText(value.toString());
                return l;
            }
        });
        jobList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                String id = jobList.getSelectedValue();
                if (id != null) {
                    setSelectedJob(id);
                }
            }
        });
        JScrollPane listScroll = new JScrollPane(jobList);
        listScroll.setPreferredSize(new Dimension(200, 0));
        listScroll.setBorder(new LineBorder(Theme.BORDER, 1, true));
        add(listScroll, BorderLayout.EAST);

        // Graph panel
        JPanel graphPanel = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                drawGraph(g2);
                g2.dispose();
            }

            @Override
            public String getToolTipText(MouseEvent e) {
                return getToolTipForPoint(e.getPoint());
            }
        };
        graphPanel.setOpaque(false);
        graphPanel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                String id = getNodeAtPoint(e.getPoint());
                if (id != null) {
                    setSelectedJob(id);
                    if (selectionCallback != null) {
                        selectionCallback.accept(id);
                    }
                }
            }
        });
        graphPanel.setLayout(null);
        JScrollPane graphScroll = new JScrollPane(graphPanel);
        graphScroll.setBorder(null);
        add(graphScroll, BorderLayout.CENTER);
        ToolTipManager.sharedInstance().registerComponent(graphPanel);
    }

    /**
     * Supply job data and recompute layout.
     */
    public void setData(List<Map<String, Object>> jobs) {
        this.jobs = jobs;
        computeLayout();
        rebuildList();
        revalidate();
        repaint();
    }

    /**
     * Programmatically select a job by id.
     */
    public void setSelectedJob(String id) {
        this.selectedJobId = id;
        jobList.setSelectedValue(id, true);
        repaint();
    }

    // -----------------------------------------------------------------------
    // Layout
    // -----------------------------------------------------------------------

    private void computeLayout() {
        // Group by lane
        grouped = jobs.stream()
                .collect(Collectors.groupingBy(
                        j -> (String) j.getOrDefault("lane", "unknown"),
                        LinkedHashMap::new,
                        Collectors.toList()));

        // Topological order for within-lane sorting
        List<String> topo = topologicalOrder(jobs);
        Map<String, Integer> topoIndex = new HashMap<>();
        for (int i = 0; i < topo.size(); i++) {
            topoIndex.put(topo.get(i), i);
        }

        // Sort jobs within each lane by topological order
        for (List<Map<String, Object>> laneJobs : grouped.values()) {
            laneJobs.sort(Comparator.comparingInt(j -> topoIndex.getOrDefault(j.get("id"), Integer.MAX_VALUE)));
        }

        // Compute bounds
        Map<String, Rectangle> nBounds = new LinkedHashMap<>();
        Map<String, Rectangle> hBounds = new LinkedHashMap<>();
        int laneIdx = 0;
        int maxY = TOP_MARGIN + HUB_H + V_GAP;

        for (Map.Entry<String, List<Map<String, Object>>> entry : grouped.entrySet()) {
            String lane = entry.getKey();
            List<Map<String, Object>> laneJobs = entry.getValue();
            int x = LEFT_MARGIN + laneIdx * (HUB_W + LANE_GAP);
            int hubY = TOP_MARGIN;
            hBounds.put(lane, new Rectangle(x, hubY, HUB_W, HUB_H));

            int y = hubY + HUB_H + V_GAP;
            for (Map<String, Object> job : laneJobs) {
                String id = (String) job.get("id");
                nBounds.put(id, new Rectangle(x + (HUB_W - NODE_W) / 2, y, NODE_W, NODE_H));
                y += NODE_H + V_GAP;
            }
            maxY = Math.max(maxY, y);
            laneIdx++;
        }

        nodeBounds = nBounds;
        hubBounds = hBounds;

        // Preferred size for scroll pane
        int totalW = LEFT_MARGIN + laneIdx * (HUB_W + LANE_GAP) + 20;
        int totalH = maxY + 20;
        JPanel graphPanel = (JPanel) ((JScrollPane) getComponent(1)).getViewport().getView();
        graphPanel.setPreferredSize(new Dimension(totalW, totalH));
    }

    private List<String> topologicalOrder(List<Map<String, Object>> jobs) {
        Map<String, Integer> inDegree = new HashMap<>();
        Map<String, List<String>> adj = new HashMap<>();
        for (Map<String, Object> job : jobs) {
            String id = (String) job.get("id");
            inDegree.putIfAbsent(id, 0);
            adj.putIfAbsent(id, new ArrayList<>());
            List<String> deps = (List<String>) job.get("depends_on");
            if (deps != null) {
                for (String dep : deps) {
                    adj.computeIfAbsent(dep, k -> new ArrayList<>()).add(id);
                    inDegree.merge(id, 1, Integer::sum);
                }
            }
        }
        Queue<String> queue = new LinkedList<>();
        for (String id : inDegree.keySet()) {
            if (inDegree.get(id) == 0) queue.add(id);
        }
        List<String> order = new ArrayList<>();
        while (!queue.isEmpty()) {
            String id = queue.poll();
            order.add(id);
            for (String neighbor : adj.getOrDefault(id, Collections.emptyList())) {
                inDegree.merge(neighbor, -1, Integer::sum);
                if (inDegree.get(neighbor) == 0) queue.add(neighbor);
            }
        }
        // Add remaining (cyclic or missing deps) in arbitrary order
        for (String id : inDegree.keySet()) {
            if (inDegree.get(id) > 0 && !order.contains(id)) {
                order.add(id);
            }
        }
        return order;
    }

    // -----------------------------------------------------------------------
    // Painting
    // -----------------------------------------------------------------------

    private void drawGraph(Graphics2D g2) {
        // Edges
        g2.setStroke(new BasicStroke(1.5f));
        g2.setColor(Theme.MUTED);
        for (Map<String, Object> job : jobs) {
            String id = (String) job.get("id");
            Rectangle r = nodeBounds.get(id);
            if (r == null) continue;
            List<String> deps = (List<String>) job.get("depends_on");
            if (deps == null) continue;
            for (String dep : deps) {
                Rectangle depR = nodeBounds.get(dep);
                if (depR == null) continue;
                drawArrow(g2, depR, r);
            }
        }

        // Hubs
        for (Map.Entry<String, Rectangle> e : hubBounds.entrySet()) {
            String lane = e.getKey();
            Rectangle r = e.getValue();
            List<Map<String, Object>> laneJobs = grouped.get(lane);
            int count = laneJobs == null ? 0 : laneJobs.size();
            g2.setColor(Theme.PANEL);
            g2.fillRoundRect(r.x, r.y, r.width, r.height, 12, 12);
            g2.setColor(Theme.BORDER);
            g2.drawRoundRect(r.x, r.y, r.width, r.height, 12, 12);
            g2.setColor(Theme.TEXT);
            String label = lane + " (" + count + ")";
            FontMetrics fm = g2.getFontMetrics();
            int tx = r.x + (r.width - fm.stringWidth(label)) / 2;
            int ty = r.y + (r.height - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(label, tx, ty);
        }

        // Nodes
        for (Map<String, Object> job : jobs) {
            String id = (String) job.get("id");
            Rectangle r = nodeBounds.get(id);
            if (r == null) continue;
            boolean selected = id.equals(selectedJobId);
            g2.setColor(selected ? Theme.ACCENT : Theme.FIELD);
            g2.fillRoundRect(r.x, r.y, r.width, r.height, 8, 8);
            g2.setColor(selected ? Theme.ACCENT : Theme.BORDER);
            g2.drawRoundRect(r.x, r.y, r.width, r.height, 8, 8);
            g2.setColor(Theme.TEXT);
            String label = id;
            FontMetrics fm = g2.getFontMetrics();
            int tx = r.x + (r.width - fm.stringWidth(label)) / 2;
            int ty = r.y + (r.height - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(label, tx, ty);
        }
    }

    private void drawArrow(Graphics2D g2, Rectangle from, Rectangle to) {
        int x1 = from.x + from.width / 2;
        int y1 = from.y + from.height;
        int x2 = to.x + to.width / 2;
        int y2 = to.y;
        g2.drawLine(x1, y1, x2, y2);
        // Arrowhead
        int arrowSize = 6;
        double angle = Math.atan2(y2 - y1, x2 - x1);
        int ax = (int) (x2 - arrowSize * Math.cos(angle));
        int ay = (int) (y2 - arrowSize * Math.sin(angle));
        int[] xPoints = {x2, (int) (ax - arrowSize * Math.sin(angle)), (int) (ax + arrowSize * Math.sin(angle))};
        int[] yPoints = {y2, (int) (ay + arrowSize * Math.cos(angle)), (int) (ay - arrowSize * Math.cos(angle))};
        g2.fillPolygon(xPoints, yPoints, 3);
    }

    // -----------------------------------------------------------------------
    // Hit testing & tooltips
    // -----------------------------------------------------------------------

    private String getNodeAtPoint(Point p) {
        for (Map.Entry<String, Rectangle> e : nodeBounds.entrySet()) {
            if (e.getValue().contains(p)) return e.getKey();
        }
        return null;
    }

    private String getToolTipForPoint(Point p) {
        for (Map.Entry<String, Rectangle> e : nodeBounds.entrySet()) {
            if (e.getValue().contains(p)) {
                String id = e.getKey();
                for (Map<String, Object> job : jobs) {
                    if (id.equals(job.get("id"))) {
                        return buildJobTooltip(job);
                    }
                }
            }
        }
        for (Map.Entry<String, Rectangle> e : hubBounds.entrySet()) {
            if (e.getValue().contains(p)) {
                String lane = e.getKey();
                List<Map<String, Object>> laneJobs = grouped.get(lane);
                int count = laneJobs == null ? 0 : laneJobs.size();
                return lane + " (" + count + " jobs)";
            }
        }
        return null;
    }

    private String buildJobTooltip(Map<String, Object> job) {
        StringBuilder sb = new StringBuilder();
        sb.append("ID: ").append(job.get("id"));
        sb.append("\nKind: ").append(job.getOrDefault("kind", ""));
        sb.append("\nLane: ").append(job.getOrDefault("lane", ""));
        sb.append("\nStatus: ").append(job.getOrDefault("status", ""));
        sb.append("\nObjective: ").append(job.getOrDefault("objective", ""));
        List<String> deps = (List<String>) job.get("depends_on");
        if (deps != null && !deps.isEmpty()) {
            sb.append("\nDepends on: ").append(String.join(", ", deps));
        }
        return sb.toString();
    }

    // -----------------------------------------------------------------------
    // List model
    // -----------------------------------------------------------------------

    private void rebuildList() {
        listModel.clear();
        for (Map<String, Object> job : jobs) {
            String id = (String) job.get("id");
            String status = (String) job.getOrDefault("status", "");
            listModel.addElement(id + " [" + status + "]");
        }
    }
}
