package toys;

import javax.swing.SwingUtilities;

public final class AudioDeviceLab {
    public static void main(String[] args){SwingUtilities.invokeLater(AudioDeviceLab::show);}
    public static void show(){AudioInstrument.show(AudioInstrument.Mode.DEVICES);}
}
