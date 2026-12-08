package toys;

import capabilities.ByteMaterial;
import capabilities.MaterialShelf;
import shared.UsageTelemetry;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;

public final class FileByteExplorer {
    private byte[] data = ByteMaterial.sample();
    private long[] total = ByteMaterial.histogram(data, 0, data.length);
    private long[] visible = total;
    private final JFrame frame = new JFrame("File Byte Explorer");
    private final JLabel status = new JLabel(), selection = new JLabel("Move over the histogram to inspect a byte.");
    private final JSlider offset = new JSlider();
    private final JComboBox<Integer> window = new JComboBox<>(new Integer[]{64, 128, 256, 512, 1024, 4096});
    private final JCheckBox local = new JCheckBox("Window histogram");
    private final JButton open = new JButton("Open file"), reset = new JButton("Sample");
    private final JTextArea hex = new JTextArea(14, 76);
    private String name = "Built-in sample";
    private boolean installing;
    private int renderedFrom = -1, renderedTo = -1;
    private final Timer dragRefresh = new Timer(60, e -> refresh());
    // Construct the file and its full histogram together, off the EDT for disk loads.
    record Snapshot(byte[] bytes, long[] histogram) {
        static Snapshot of(byte[] bytes) {
            return new Snapshot(bytes, ByteMaterial.histogram(bytes, 0, bytes.length));
        }
        static Snapshot read(Path path) throws java.io.IOException {
            return of(ByteMaterial.read(path));
        }
    }
    private final JPanel plot = new JPanel() {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int w = getWidth(), h = getHeight();
            long peak = 1;
            for (long n : visible) peak = Math.max(peak, n);
            g.setColor(new Color(48, 142, 174));
            for (int i = 0; i < 256; i++) {
                int x = i * w / 256, end = (i + 1) * w / 256;
                int bar = (int) (visible[i] * (h - 4.0) / peak);
                g.fillRect(x, h - bar, Math.max(1, end - x - 1), bar);
            }
        }
    };

    public static void main(String[] args) { SwingUtilities.invokeLater(FileByteExplorer::show); }
    public static void show() { shared.Theme.install(); new FileByteExplorer().build(); }

    private void build() {
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
        controls.add(open); controls.add(reset); JButton take=new JButton("Open shelf"),share=new JButton("Share window"); controls.add(take);controls.add(share);take.addActionListener(e->readShelf());share.addActionListener(e->shareWindow()); controls.add(new JLabel("Window bytes")); controls.add(window); controls.add(local);
        JPanel top = new JPanel(new BorderLayout()); top.add(controls, BorderLayout.NORTH); top.add(status, BorderLayout.SOUTH);
        plot.setPreferredSize(new Dimension(768, 190));
        plot.setBackground(new Color(29, 34, 42));
        plot.addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                int value = Math.min(255, Math.max(0, e.getX() * 256 / Math.max(1, plot.getWidth())));
                selection.setText(String.format("Byte %02X (%d): %,d occurrences", value, value, visible[value]));
            }
        });
        hex.setEditable(false); hex.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JPanel chart = new JPanel(new BorderLayout()); chart.add(plot, BorderLayout.CENTER); chart.add(selection, BorderLayout.SOUTH);
        JPanel bottom = new JPanel(new BorderLayout()); bottom.add(offset, BorderLayout.NORTH); bottom.add(new JScrollPane(hex), BorderLayout.CENTER);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, chart, bottom); split.setResizeWeight(.45);
        frame.add(top, BorderLayout.NORTH); frame.add(split, BorderLayout.CENTER);
        dragRefresh.setRepeats(false);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { dragRefresh.stop(); }
        });
        open.addActionListener(e -> choose());
        reset.addActionListener(e -> install(Snapshot.of(ByteMaterial.sample()), "Built-in sample"));
        offset.addChangeListener(e -> {
            if (installing) return;
            if (offset.getValueIsAdjusting()) {
                // At most one queued refresh per interval, even during a long drag.
                if (!dragRefresh.isRunning()) dragRefresh.start();
            } else {
                dragRefresh.stop();
                refresh();
            }
        });
        window.addActionListener(e -> refresh());
        local.addActionListener(e -> refresh());
        window.setSelectedItem(256);
        install(new Snapshot(data, total), name);
        shared.Theme.frame(frame,"File / byte explorer","Inspect byte distributions and hexadecimal regions."); frame.pack(); frame.setMinimumSize(new Dimension(640, 400)); frame.setLocationByPlatform(true); frame.setVisible(true);
    }

    private void readShelf(){
        try{var m=MaterialShelf.read();install(Snapshot.of(m.bytes()),m.name());offset.setValue(m.offset());UsageTelemetry.nativeOperation(frame,"material-shelf-read",false,true,0);}
        catch(Exception e){UsageTelemetry.reportFailure(frame,"material-shelf-read",e);UsageTelemetry.nativeOperation(frame,"material-shelf-read",false,false,0);status.setText("No readable shared material.");}
    }
    private void shareWindow(){
        try{int from=Math.min(offset.getValue(),data.length),to=Math.min(data.length,from+(Integer)window.getSelectedItem());
            byte[] slice=java.util.Arrays.copyOfRange(data,from,to);
            MaterialShelf.publish(new MaterialShelf.Material(MaterialShelf.label(name+" / byte "+from),"File Byte Explorer",slice,0));
            UsageTelemetry.nativeOperation(frame,"material-shelf-publish",false,true,0);status.setText("Visible byte window placed on shared shelf.");}
        catch(Exception e){UsageTelemetry.reportFailure(frame,"material-shelf-publish",e);UsageTelemetry.nativeOperation(frame,"material-shelf-publish",false,false,0);status.setText("Could not publish material.");}
    }
    private void choose() {
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path path = chooser.getSelectedFile().toPath();
        open.setEnabled(false); reset.setEnabled(false); status.setText("Reading " + path.getFileName() + "...");
        new SwingWorker<Snapshot, Void>() {
            @Override protected Snapshot doInBackground() throws Exception { return Snapshot.read(path); }
            @Override protected void done() {
                if (!frame.isDisplayable()) return;
                try { install(get(), path.getFileName().toString()); }
                catch (Exception ex) { shared.UsageTelemetry.reportFailure(frame,"file-read",ex); refresh(); JOptionPane.showMessageDialog(frame, ex.getCause() == null ? ex.toString() : ex.getCause().toString(), "Cannot read file", JOptionPane.ERROR_MESSAGE); }
                finally { open.setEnabled(true); reset.setEnabled(true); }
            }
        }.execute();
    }

    private void install(Snapshot snapshot, String label) {
        dragRefresh.stop();
        installing = true;
        try {
            data = snapshot.bytes(); name = label; total = snapshot.histogram();
            renderedFrom = renderedTo = -1;
            offset.setMinimum(0);
            offset.setMaximum(Math.max(0, data.length - 1));
            offset.setValue(0);
        } finally {
            installing = false;
        }
        refresh();
    }

    private void refresh() {
        if (installing) return;
        int from = Math.min(offset.getValue(), data.length);
        int to = Math.min(data.length, from + (Integer) window.getSelectedItem());
        visible = local.isSelected() ? ByteMaterial.histogram(data, from, to) : total;
        plot.repaint(); selection.setText("Move over the histogram to inspect a byte.");
        status.setText(String.format("%s  |  %,d bytes  |  range [%,d, %,d)  |  %s", name, data.length, from, to, local.isSelected() ? "window" : "whole file"));
        if (from != renderedFrom || to != renderedTo) {
            hex.setText(ByteMaterial.hex(data, from, to));
            hex.setCaretPosition(0);
            renderedFrom = from;
            renderedTo = to;
        }
    }
}
