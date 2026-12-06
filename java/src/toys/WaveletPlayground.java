package toys;
import javax.swing.SwingUtilities;
public final class WaveletPlayground {
    public static void main(String[] args){SwingUtilities.invokeLater(WaveletPlayground::show);}
    public static void show(){SignalLaboratory.show(SignalLaboratory.Mode.WAVELETS);}
}
