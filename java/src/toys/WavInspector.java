package toys;

import javax.swing.SwingUtilities;

public final class WavInspector {
    public static void main(String[] args){SwingUtilities.invokeLater(WavInspector::show);}
    public static void show(){AudioInstrument.show(AudioInstrument.Mode.WAV);}
}
