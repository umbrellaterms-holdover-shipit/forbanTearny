package toys;
import javax.swing.SwingUtilities;
public final class SpectrumPitchLab {
    public static void main(String[] args){SwingUtilities.invokeLater(SpectrumPitchLab::show);}
    public static void show(){SignalLaboratory.show(SignalLaboratory.Mode.SPECTRUM);}
}
