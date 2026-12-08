import javax.swing.JPanel;
import shared.UsageTelemetry;

public final class NativeApplicationTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        Runnable audioEntry=overtone.Overtone::openWindow;
        Runnable neuralEntry=ganglion.Ganglion::openWindow;
        check(audioEntry!=null&&neuralEntry!=null,"direct native entry points");
        java.util.function.Consumer<javax.swing.JFrame> worldEntry=maritime.MaritimeGPU::openWindow;
        check(worldEntry!=null,"native Maritime entry");
        ClassLoader loader=Playground.class.getClassLoader();
        check(maritime.MaritimeGPU.class.getClassLoader()==loader,"Maritime shares module classloader");
        check(overtone.Overtone.class.getClassLoader()==loader&&ganglion.Ganglion.class.getClassLoader()==loader,"same module classloader");
        check(JPanel.class.isAssignableFrom(overtone.Overtone.class)&&JPanel.class.isAssignableFrom(ganglion.Ganglion.class),"native Swing applications");
        check(UsageTelemetry.isInstrumentId("overtone")&&UsageTelemetry.isInstrumentId("ganglion"),"stable telemetry IDs");
        System.out.println("NativeApplicationTest passed");
    }
}
