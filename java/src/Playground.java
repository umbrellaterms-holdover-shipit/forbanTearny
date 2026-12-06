import javax.swing.*;
import java.awt.*;
import toys.FileByteExplorer;
import toys.ResourceInspector;
import toys.IpcPlayground;
import toys.KeflexPlayground;

public final class Playground {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("forbanTearny Playground");
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            JPanel panel = new JPanel(new BorderLayout(8, 8));
            panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
            panel.add(new JLabel("Pick something to play with."), BorderLayout.NORTH);
            JButton bytes = new JButton("File Byte Explorer");
            bytes.addActionListener(e -> FileByteExplorer.show());
            JPanel toys = new JPanel(new GridLayout(0, 1, 4, 4));
            toys.add(bytes);
            JButton resources = new JButton("Resource Inspector");
            resources.addActionListener(e -> ResourceInspector.show()); toys.add(resources);
            JButton ipc = new JButton("FileChannel Playground");
            ipc.addActionListener(e -> IpcPlayground.show()); toys.add(ipc);
            JButton keflex = new JButton("Keflex Playground");
            keflex.addActionListener(e -> KeflexPlayground.show()); toys.add(keflex);
            panel.add(toys, BorderLayout.CENTER);
            frame.setContentPane(panel); frame.pack(); frame.setLocationByPlatform(true); frame.setVisible(true);
        });
    }
}
