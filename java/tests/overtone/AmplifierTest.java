package overtone;

import javax.swing.*;
import java.io.File;
import java.util.concurrent.TimeUnit;
public final class AmplifierTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void near(float a,float b){if(Math.abs(a-b)>.001)throw new AssertionError(a+" != "+b);}
    public static void main(String[] args)throws Exception{
        SwingUtilities.invokeAndWait(()->{
            AudioSources s=new AudioSources();
            AmplifierPanel a=new AmplifierPanel(s,"Amp"),b=new AmplifierPanel(s,"Amp 2");
            a.clock.shutdownNow();b.clock.shutdownNow();
            AudioSources.Source wav=new AudioSources.Source("Synthetic",new File("unused"));wav.frame=new float[]{.25f,-.25f};
            check(a.setInput(wav));check(wav.users==1);a.setGain(20);a.render();a.render();
            near(a.outputPeak,2.5f);check(a.over);near(Math.abs(a.output.ring[a.output.write-1]),2.5f);
            a.bypass=true;a.render();a.render();near(Math.abs(a.output.ring[a.output.write-1]),.25f);
            check(b.setInput(a.output));check(!a.setInput(b.output));check(!a.setInput(a.output));
            MixerPanel m=new MixerPanel(s,"Mix");m.clock.shutdownNow();m.addChannel(b.output);check(!a.setInput(m.output));
            a.close();check(wav.users==0&&!s.available().contains(a.output));check(a.output.retired);m.close();b.close();s.close();
        });System.out.println("Amplifier gain, bypass, routing and cycle checks passed");System.exit(0);
    }
}
