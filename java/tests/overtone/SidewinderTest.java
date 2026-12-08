package overtone;

import java.io.File;
public class SidewinderTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        check(Sidewinder.latestEnd(9,10,3)==-1);
        check(Sidewinder.latestEnd(10,10,3)==10);
        check(Sidewinder.latestEnd(15,10,3)==13);
        check(Sidewinder.latestEnd(48000,4800,480)==48000);
        float[] p=Sidewinder.peaks(new float[]{.2f,.5f,-.8f,.9f},3,4,2);
        check(p[0]==.2f&&p[1]==.9f&&p[2]==-.8f&&p[3]==.5f);
        AudioSources.Source source=new AudioSources.Source("test",(javax.sound.sampled.Mixer.Info)null);
        source.ring=new float[4];source.append(new byte[]{0,0,0,32,0,64,0,96,0,-128},10);
        check(source.samplePosition()==5);
        check(source.circularPeaks(3,3,3)==null);
        p=source.circularPeaks(5,4,4);
        check(p[0]==.25f&&p[6]==-1f);
        AudioSources.Source wav=new AudioSources.Source("file",new File("unused.wav"));wav.frame=new float[]{0,.25f,.5f,.75f};
        check(wav.circularPeaks(4,2,2)[0]==.5f);
        CentroidTrail trail=new CentroidTrail();
        AudioSources.Source data=new AudioSources.Source("centroid",new File("unused.wav"));data.frame=new float[]{1,0,0,0,1,0,0,0,1};
        check(trail.capture(data,4,4,CentroidTrail.Mass.ABSOLUTE,0,1));check(Math.abs(trail.points.peekLast().y()+1)<1e-9);
        for(int i=5;i<=9;i++){check(trail.capture(data,i,4,CentroidTrail.Mass.ABSOLUTE,0,1));CentroidTrail direct=new CentroidTrail();check(direct.capture(data,i,4,CentroidTrail.Mass.ABSOLUTE,0,1));check(Math.abs(trail.points.peekLast().x()-direct.points.peekLast().x())<1e-9);check(Math.abs(trail.points.peekLast().y()-direct.points.peekLast().y())<1e-9);}
        check(trail.points.size()==6);trail.prune(9,2);check(trail.points.size()==3);trail.clear();check(trail.points.isEmpty());
        javax.swing.SwingUtilities.invokeAndWait(()->{Sidewinder s=new Sidewinder();check(s.interval.getOrientation()==javax.swing.JSlider.HORIZONTAL&&s.length.getOrientation()==javax.swing.JSlider.VERTICAL);check(s.interval.getMinimum()==0&&s.interval.getMaximum()==1000&&s.length.getMinimum()==0&&s.length.getMaximum()==1000);s.lengthText.setText("1 sample");s.lengthText.postActionEvent();check(s.sampleLength()==1);s.lengthText.setText("25 s");s.lengthText.postActionEvent();check(s.sampleLength()==1200000);s.intervalText.setText("0.01 s");s.intervalText.postActionEvent();check(s.intervalSeconds==.01);s.intervalText.setText("25 s");s.intervalText.postActionEvent();check(s.intervalSeconds==25);});
        System.out.println("Sidewinder capture timing, history, peaks and controls passed");
    }
}
