package toys;

import javax.swing.SwingUtilities;

public final class AudioTransformLab {
    public static void main(String[] args){SwingUtilities.invokeLater(AudioTransformLab::show);}
    public static void show(){AudioInstrument.show(AudioInstrument.Mode.TRANSFORM);}
}
