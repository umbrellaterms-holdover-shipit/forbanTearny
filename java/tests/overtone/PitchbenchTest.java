package overtone;

import javax.swing.*;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;

public final class PitchbenchTest {
    static void check(boolean b,String reason){if(!b)throw new AssertionError(reason);}
    public static void main(String[] args)throws Exception{
        int n=4096,rate=40960;float[] pcm=new float[n];
        for(int i=0;i<n;i++){double a=2*Math.PI*40*i/n;pcm[i]=(float)(.6*Math.sin(a)+.2*Math.sin(2*a));}
        var f=PitchbenchAnalysis.measure(pcm,rate,.1);
        check(Math.abs(f.pitch()-400)<1e-9,"dominant bin");
        check(Math.abs(f.rms()-Math.sqrt(.2))<1e-5,"RMS");
        check(Math.abs(f.harmonics()[1]/f.harmonics()[0]-1./3)<.002,"harmonic ratio");
        check(!Double.isFinite(PitchbenchAnalysis.measure(new float[n],rate,0).pitch()),"silence");
        check(PitchbenchAnalysis.variability(new ArrayDeque<>(),PitchbenchAnalysis.Metric.RMS,f)==0,"variability");
        // Missing fundamental: two adjacent upper harmonics still repeat at 200 Hz.
        float[] missing=new float[n];
        for(int i=0;i<n;i++){double phase=2*Math.PI*20*i/n;missing[i]=(float)(.6*Math.sin(2*phase)+.4*Math.sin(3*phase));}
        var mf=PitchbenchAnalysis.measure(missing,rate,.1,true);
        check(mf.radial()!=null&&Math.abs(mf.radial().f0()-200)<2,"missing fundamental");
        check(mf.radial().contour().length==121,"interharmonic grid");
        check(mf.radial().harmonic(0)<.03&&mf.radial().harmonic(1)>.9,"spectral amplitudes at actual f0 multiples");
        var quiet=PitchbenchAnalysis.measure(new float[n],rate,0,true,200).radial();
        check(quiet!=null&&!quiet.signal()&&quiet.f0()==200&&quiet.confidence()==0,"quiet reference not a pitch claim");
        var recent=new ArrayDeque<PitchbenchAnalysis.Frame>();recent.add(mf);
        double[][] heat=PitchbenchAnalysis.heat(recent,1);
        check(heat.length==6&&heat[1][63]>.9&&heat[0][0]>.6,"six historical distributions");
        recent.add(PitchbenchAnalysis.measure(new float[n],rate,.2,true));
        check(PitchbenchAnalysis.heat(recent,2)[1][63]<heat[1][63],"history fades without new pitch");
        check(PitchbenchView.catchUp(1000,0,1800,100,100)==1500,"bounded catch-up");
        check(PitchbenchView.catchUp(1000,1300,1800,100,100)==1500,"overwritten source samples");
        check(PitchbenchView.catchUp(1000,0,1100,100,100)==1000,"normal sample clock");
        SwingUtilities.invokeAndWait(()->{
            Overtone app=new Overtone();app.timer.stop();
            try{
                var xy=app.addProcessor(Overtone.Side.CENTER,Overtone.Kind.XY_TRAJECTORY);
                var radial=app.addProcessor(Overtone.Side.RIGHT,Overtone.Kind.HARMONIC_BALANCE);
                var s=new AudioSources.Source("fixture",new File("unused"));s.frame=pcm;s.rate=rate;
                xy.setSource(s);radial.setSource(s);xy.refresh();radial.refresh();
                check(xy.pitchbench.frames.size()==1&&radial.pitchbench.frames.size()==1,"offline frames");
                xy.refresh();check(xy.pitchbench.frames.size()==1,"no duplicate frame");
                // Drive a synthetic live ring through more than two full history windows,
                // then jump the sample clock as if the UI had missed several ticks.
                var live=new AudioSources.Source("live fixture",(javax.sound.sampled.Mixer.Info)null);
                live.derived=true;live.rate=rate;live.ring=new float[n*20];
                xy.setSource(live);xy.pitchbench.history.setValue(10);
                for(int i=0;i<25;i++){live.appendMix(pcm,pcm);xy.refresh();}
                check(xy.pitchbench.frames.size()==10,"rolling history after saturation");
                double before=xy.pitchbench.frames.getLast().time();
                for(int i=0;i<10;i++)live.appendMix(pcm,pcm);
                xy.refresh();
                check(xy.pitchbench.frames.size()==10,"catch-up preserves earlier frames");
                check(xy.pitchbench.frames.getFirst().time()<before&&xy.pitchbench.frames.getLast().time()>before,"old and new observations coexist");
                double latest=xy.pitchbench.frames.getLast().time();xy.refresh();
                check(xy.pitchbench.frames.getLast().time()==latest,"no duplicate live frame");
                xy.setSource(s);
                xy.pitchbench.restore("CENTROID","H2",200);
                radial.pitchbench.restore("PITCH","RMS",250);
                var props=WorkspaceState.snapshot(app);
                check(props.getProperty("p.1.x").equals("CENTROID")&&props.getProperty("p.1.y").equals("H2")&&props.getProperty("p.1.trajectoryHistory").equals("200"),"saved config");
                var file=Files.createTempFile("pitchbench-test",".xml");
                try{WorkspaceState.write(props,file);WorkspaceState.restore(app,file);
                    var restored=app.panes.get(1).pitchbench;
                    check(restored.x.getSelectedItem()==PitchbenchAnalysis.Metric.CENTROID&&restored.y.getSelectedItem()==PitchbenchAnalysis.Metric.H2&&restored.historyLength()==200,"restore");
                    check(app.panes.get(2).pitchbench.radial&&app.panes.get(2).pitchbench.historyLength()==250,"radial restore");
                }finally{Files.deleteIfExists(file);}
            }catch(Exception e){throw new RuntimeException(e);}finally{app.disposeWorkspace();}
        });
        System.out.println("Pitchbench processors passed");
    }
}
