import javax.swing.JPanel;
import shared.UsageTelemetry;

public final class NativeApplicationTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        Runnable audioEntry=overtone.Overtone::openWindow;
        check(audioEntry!=null,"direct native entry point");
        java.util.function.Consumer<javax.swing.JFrame> worldEntry=maritime.MaritimeGPU::openWindow;
        check(worldEntry!=null,"native Maritime entry");
        ClassLoader loader=Playground.class.getClassLoader();
        check(maritime.MaritimeGPU.class.getClassLoader()==loader,"Maritime shares module classloader");
        check(overtone.Overtone.class.getClassLoader()==loader,"same module classloader");
        check(JPanel.class.isAssignableFrom(overtone.Overtone.class),"native Swing application");
        check(UsageTelemetry.isInstrumentId("overtone"),"stable telemetry IDs");
        System.out.println("NativeApplicationTest passed");
    }
}
