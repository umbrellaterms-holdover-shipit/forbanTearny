package toys;

import shared.NativeToy;
import capabilities.NativeKeflex;
import java.nio.file.Path;
import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Map;

public final class KeflexPlayground {
    private final NativeToy toy = new NativeToy("Keflex Playground");
    private final NativeKeflex keflex = new NativeKeflex();
    private final JCheckBox clock = new JCheckBox("Clock offset");
    private final JSpinner offset = new JSpinner(new SpinnerNumberModel(0, 0, 268435455, 1));
    private final JSpinner count = new JSpinner(new SpinnerNumberModel(128, 1, 2048, 1));
    private final JSpinner bitCount = new JSpinner(new SpinnerNumberModel(8, 1, 256, 1));
    private final JTextField input = new JTextField("water", 26);
    private final JTextArea state = new JTextArea(8, 70);
    private final JTextArea output = new JTextArea(7, 70);
    private final Bars bytes = new Bars("Genome bytes (16 bins: 00–0F ... F0–FF)");
    private final Bars draws = new Bars("Last random() batch (20 bins: 0–1)");

    public static void main(String[] args) { SwingUtilities.invokeLater(KeflexPlayground::show); }
    public static void show() { shared.Theme.install(); new KeflexPlayground().build(); }

    private Object startOffset() { return clock.isSelected() ? "clock" : offset.getValue(); }

    private JButton button(String title, Runnable action) {
        JButton b = new JButton(title); b.addActionListener(e -> action.run()); return b;
    }

    private void change(String op, Object... args) {
        toy.use("Keflex: " + op + "...", () -> switch(op) {
            case "sample" -> keflex.sample(args[0]);
            case "load" -> keflex.load(Path.of((String)args[0]),args[1]);
            case "rewind" -> keflex.rewind();
            case "ingest" -> keflex.ingest((String)args[0]);
            default -> keflex.info();
        }, result -> {
            display((Map<?, ?>) result);
            if (!op.equals("info")) {
                draws.set(List.of());
                output.setText(op.equals("ingest") ? "Ingested text through the fixed protocol-4 text serialization and XOR." : "Genome ready.");
            }
        });
    }

    private void display(Map<?, ?> m) {
        state.setText("Source: " + m.get("source") + "  |  " + m.get("bytes") + " bytes (original " + m.get("original_bytes") + ")\n"
            + "Start: " + m.get("start_offset") + " (" + m.get("offset_mode") + ")   Next byte: " + m.get("next_byte")
            + "   Buffered bits: " + m.get("buffered_bits") + " (" + m.get("bit_buffer") + ")\n"
            + "Consumed bits: " + m.get("consumed_bits") + "   Ingestions: " + m.get("ingestions") + "\n"
            + "SHA-256: " + m.get("sha256") + "\nFirst bytes: " + m.get("prefix"));
        state.setCaretPosition(0);
        bytes.set((List<?>) m.get("byte_bins"));
    }

    private void build() {
        JPanel top = new JPanel(); top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT));
        row.add(button("Sample", () -> change("sample", startOffset())));
        row.add(button("Open file...", () -> {
            if (!toy.ready()) return;
            JFileChooser chooser = new JFileChooser();
            if (chooser.showOpenDialog(toy.frame) == JFileChooser.APPROVE_OPTION)
                change("load", chooser.getSelectedFile().getAbsolutePath(), startOffset());
        }));
        row.add(clock); row.add(new JLabel("Start byte")); row.add(offset);
        clock.addActionListener(e -> offset.setEnabled(!clock.isSelected()));
        row.add(button("Rewind original", () -> change("rewind")));
        top.add(row);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
        controls.add(input); controls.add(button("Ingest", () -> change("ingest", input.getText())));
        controls.add(count); controls.add(button("Draw randoms", () -> {
            int n = (Integer) count.getValue();
            toy.use("Drawing from Keflex...", () -> keflex.draw(n), result -> {
                Map<?, ?> m = (Map<?, ?>) result; display((Map<?, ?>) m.get("state"));
                draws.set((List<?>) m.get("bins"));
                StringBuilder text = new StringBuilder();
                int i = 0;
                for (Object value : (List<?>) m.get("values")) {
                    text.append(String.format(java.util.Locale.ROOT, "%.8f  ", ((Number) value).doubleValue()));
                    if (++i % 6 == 0) text.append('\n');
                }
                output.setText(text.toString()); output.setCaretPosition(0);
            });
        }));
        controls.add(bitCount); controls.add(button("Draw bits", () -> {
            int n = (Integer) bitCount.getValue();
            toy.use("Reading stream bits...", () -> keflex.drawBits(n), result -> {
                Map<?, ?> m = (Map<?, ?>) result; display((Map<?, ?>) m.get("state"));
                draws.set(List.of()); output.setText(m.get("hex") + "\n" + m.get("binary"));
            });
        }));
        top.add(controls);
        state.setEditable(false); output.setEditable(false);
        state.setLineWrap(true); output.setLineWrap(true);
        state.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        output.setFont(state.getFont());
        JPanel plots = new JPanel(new GridLayout(1, 2, 6, 6)); plots.add(bytes); plots.add(draws);
        JPanel detail = new JPanel(new GridLayout(2, 1, 4, 4)); detail.add(new JScrollPane(state)); detail.add(new JScrollPane(output));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, plots, detail); split.setResizeWeight(.52);
        toy.frame.add(top, BorderLayout.NORTH); toy.frame.add(split, BorderLayout.CENTER); toy.frame.add(toy.status, BorderLayout.SOUTH);

        shared.Theme.frame(toy.frame,"Keflex / byte stream","Ingest text, inspect the genome, and draw from its evolving stream.");
        toy.frame.setSize(1050, 650); toy.frame.setMinimumSize(new Dimension(770, 460)); toy.frame.setLocationByPlatform(true); toy.frame.setVisible(true);change("info");
    }

    private static final class Bars extends JPanel {
        private final String caption;
        private List<?> counts = List.of();
        Bars(String caption) { this.caption = caption; setBackground(new Color(24, 30, 39)); }
        void set(List<?> values) { counts = values; repaint(); }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int w = getWidth(), h = getHeight();
            g.setColor(new Color(215, 225, 236)); g.drawString(caption, 8, 18);
            if (counts.isEmpty()) { g.drawString("No samples yet", 8, 42); return; }
            long peak = 1;
            for (Object value : counts) peak = Math.max(peak, ((Number) value).longValue());
            int plotW = Math.max(1, w - 16), plotH = Math.max(1, h - 55), bottom = h - 20;
            g.setColor(new Color(74, 172, 191));
            for (int i = 0; i < counts.size(); i++) {
                int x = 8 + i * plotW / counts.size();
                int next = 8 + (i + 1) * plotW / counts.size();
                int bar = (int) (((Number) counts.get(i)).doubleValue() / peak * plotH);
                g.fillRect(x, bottom - bar, Math.max(1, next - x - 2), bar);
            }
            g.setColor(new Color(215, 225, 236)); g.drawString("Peak count: " + peak, 8, h - 5);
        }
    }
}
