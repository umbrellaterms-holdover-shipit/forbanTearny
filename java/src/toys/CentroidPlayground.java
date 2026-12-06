package toys;
import javax.swing.SwingUtilities;
public final class CentroidPlayground {
    public static void main(String[] args){SwingUtilities.invokeLater(CentroidPlayground::show);}
    public static void show(){SignalLaboratory.show(SignalLaboratory.Mode.CENTROID);}
}
