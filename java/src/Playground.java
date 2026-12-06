import javax.swing.*;
import java.awt.*;
import toys.FileByteExplorer;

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
            panel.add(bytes, BorderLayout.CENTER);
            frame.setContentPane(panel); frame.pack(); frame.setLocationByPlatform(true); frame.setVisible(true);
        });
    }
}
