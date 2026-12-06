import javax.swing.*;
import java.awt.*;
import shared.Theme;
import toys.*;

public final class Playground {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            Theme.install();
            JFrame frame=new JFrame("forbanTearny / Playground");
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            JPanel content=new JPanel(new BorderLayout(12,12));
            JPanel grid=new JPanel(new GridLayout(0,2,12,12));
            grid.add(tile("01 / MATERIAL","File Byte Explorer","Look inside files, byte by byte.",FileByteExplorer::show));
            grid.add(tile("02 / ENVIRONMENT","Resource Inspector","Discover the machinery already installed.",ResourceInspector::show));
            grid.add(tile("03 / TRANSPORT","FileChannel Playground","Follow a message through its lifecycle.",IpcPlayground::show));
            grid.add(tile("04 / RANDOMNESS","Keflex Playground","Turn file material into a living bitstream.",KeflexPlayground::show));
            grid.add(tile("05 / INHERITANCE","Genetics Playground","Breed files and inspect the offspring.",GeneticsPlayground::show));
            grid.add(tile("06 / DISTRIBUTIONS","Randomness Laboratory","Compare distributions and temporal patterns.",RandomnessLaboratory::show));
            grid.add(tile("07 / MORPHOGENESIS","File Creature","Stir a living pond of file-derived creatures.",FileCreaturePlayground::show));
            grid.add(tile("08 / AUDIO","WAV Inspector","Inspect sound as sample material.",WavInspector::show));
            grid.add(tile("09 / TRANSFORM","Audio Transform Lab","Gain, channels and resampling.",AudioTransformLab::show));
            grid.add(tile("10 / DEVICES","Audio Device Lab","Record and monitor local devices.",AudioDeviceLab::show));
            grid.add(tile("11 / GEOMETRY","Keflex Embedding Lab","Give words a file-derived geometry.",KeflexEmbeddingLab::show));
            grid.add(tile("12 / OSCILLATORS","Oscillator Playground","Sine waves, panning and phase.",OscillatorPlayground::show));
            grid.add(tile("13 / MIXING","Tone Mixer","Layer tones and tune them live.",ToneMixerPlayground::show));
            grid.add(tile("14 / SPECTRUM","Spectrum and Pitch","Find frequency and periodicity.",SpectrumPitchLab::show));
            grid.add(tile("15 / WAVELETS","Wavelet Laboratory","See sound change across time and scale.",WaveletPlayground::show));
            grid.add(tile("16 / CENTROID","Centroid Trail","Follow the angular center of sound.",CentroidPlayground::show));
            grid.add(tile("17 / COMPOSITION","Sample Composition","Blend two clips into one.",CompositionPlayground::show));
            grid.add(tile("18 / CORPUS","Text Repository","Discover and search your local text collection.",CorpusPlayground::show));
            JScrollPane scroll=new JScrollPane(grid);
            scroll.setBorder(null);scroll.getVerticalScrollBar().setUnitIncrement(20);
            content.add(scroll,BorderLayout.CENTER);
            content.add(Theme.caption("18 instruments  /  Local-first  /  Independent applications"),BorderLayout.SOUTH);
            frame.setContentPane(content);
            Theme.frame(frame,"forbanTearny","A cabinet of computational curiosities.");
            frame.setSize(800,660);frame.setMinimumSize(new Dimension(610,440));frame.setLocationByPlatform(true);frame.setVisible(true);
        });
    }
    static JPanel tile(String category,String title,String detail,Runnable launch){
        JPanel tile=Theme.card();JLabel tag=Theme.caption(category);tag.setForeground(Theme.ACCENT);
        JPanel labels=new JPanel(new GridLayout(0,1,0,5));labels.setOpaque(false);
        labels.add(tag);JLabel name=new JLabel(title);name.setFont(name.getFont().deriveFont(Font.BOLD,17f));labels.add(name);
        labels.add(Theme.caption(detail));tile.add(labels,BorderLayout.CENTER);
        tile.add(Theme.action("Open instrument",launch),BorderLayout.SOUTH);return tile;
    }
}
