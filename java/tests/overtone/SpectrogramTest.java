package overtone;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

public final class SpectrogramTest {
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static byte[] slice(int value){byte[] a=new byte[SpectrogramAnalysis.BANDS];Arrays.fill(a,(byte)value);return a;}
    public static void main(String[] args)throws Exception{
        int rate=40960,n=4096;float[] tone=new float[n];
        for(int i=0;i<n;i++)tone[i]=(float)Math.sin(2*Math.PI*1000*i/rate);
        byte[] bands=SpectrogramAnalysis.measure(tone,rate);
        int best=0;for(int i=1;i<bands.length;i++)if(Byte.toUnsignedInt(bands[i])>Byte.toUnsignedInt(bands[best]))best=i;
        double hz=SpectrogramAnalysis.frequency(rate,(best+.5)/bands.length);
        check(Math.abs(hz/1000-1)<.05,"tone position "+hz);
        check(Byte.toUnsignedInt(bands[best])>=250,"full-scale tone");
        check(Arrays.equals(SpectrogramAnalysis.measure(new float[n],rate),slice(0)),"silence");
        check(SpectrogramAnalysis.intensity(1)==255&&SpectrogramAnalysis.intensity(.001)>0,"dB scale");
        var ring=new SpectrogramHistory(3);
        for(int i=1;i<=5;i++)ring.append(slice(i));
        check(ring.size==3&&ring.value(0,0)==3&&ring.value(2,511)==5,"rolling");
        ring.resize(5);check(ring.size==3&&ring.value(0,0)==3,"grow preserves");
        ring.gap(1);ring.append(slice(6));ring.resize(3);
        check(ring.value(0,0)==5&&ring.value(1,0)==0&&ring.value(2,0)==6,"gap and shrink");
        ring.resize(AnalyzerHistory.MAX_FRAMES);
        check(ring.capacity==32768&&ring.pixels.length==32768*512,"32k bounded indexed buffer");
        ring.resize(3);
        BufferedImage image=new BufferedImage(3,512,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();ring.draw(g,3,512);g.dispose();
        check(image.getRGB(0,0)==SpectrogramHistory.PALETTE.getRGB(5)&&image.getRGB(2,511)==SpectrogramHistory.PALETTE.getRGB(6),"ring raster order");
        SwingUtilities.invokeAndWait(()->{
            Overtone app=new Overtone();app.timer.stop();
            try{
                var pane=app.addProcessor(Overtone.Side.RIGHT,Overtone.Kind.SPECTROGRAM);
                var view=pane.spectrogram;
                var source=new AudioSources.Source("fixture",new File("unused"));source.frame=tone;source.rate=rate;
                pane.setSource(source);pane.refresh();
                check(view.spectra.size==1,"WAV analysis");
                pane.refresh();check(view.spectra.size==1,"no duplicate frame");
                view.axis.setSelectedItem(SpectrogramView.Axis.VERTICAL);
                check(view.spectra.size==1,"orientation preserves history");
                var render=new BufferedImage(400,300,BufferedImage.TYPE_INT_RGB);
                Graphics2D paint=render.createGraphics();view.draw(paint,400,300);paint.dispose();
                view.history.setValue(32768);
                var file=Files.createTempFile("spectrogram-workspace",".xml");
                try{
                    WorkspaceState.save(app,file);WorkspaceState.restore(app,file);
                    var restored=app.panes.get(1).spectrogram;
                    check(restored!=null&&restored.timeAxis()==SpectrogramView.Axis.VERTICAL&&restored.historyLength()==32768,"workspace restore");
                }finally{Files.deleteIfExists(file);}
            }catch(Exception e){throw new RuntimeException(e);}finally{app.disposeWorkspace();}
        });
        System.out.println("Spectrogram fixtures passed");
    }
}
