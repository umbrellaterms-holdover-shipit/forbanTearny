package overtone;

import capabilities.MaterialShelf;
import capabilities.MaterialAudio;
import javax.swing.*;
import java.awt.Component;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Deliberate exchange actions. Read/conversion/write run off Swing's event thread. */
final class ShelfAudio {
    private ShelfAudio(){}
    static void open(Component owner,AudioSources sources,Consumer<AudioSources.Source> select){
        Object[] options={"Raw bytes · 8 kHz","Raw bytes · 24 kHz","Raw bytes · 48 kHz","Existing WAV"};
        int choice=JOptionPane.showOptionDialog(owner,"Interpret shelf material as mono audio, or load a genuine WAV at its original format.\nRaw bytes start at the saved offset and use at most 480,000 samples.","Open material shelf",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,options,options[1]);
        if(choice<0)return;
        long start=System.nanoTime();
        new SwingWorker<Path,Void>(){
            protected Path doInBackground()throws Exception{
                var material=MaterialShelf.read();byte[] wav=choice==3?MaterialAudio.exactWav(material):MaterialAudio.sonify(material,new int[]{8000,24000,48000}[choice]);
                return MaterialAudio.retain(Path.of(System.getProperty("user.home"),".overtone","shelf-audio"),wav);
            }
            protected void done(){
                if(!owner.isDisplayable())return;
                try{select.accept(sources.wav(get().toFile()));report(owner,"material-shelf-read",start,null);}
                catch(Exception e){report(owner,"material-shelf-read",start,e);JOptionPane.showMessageDialog(owner,"No compatible material on the shelf.","Overtone",JOptionPane.WARNING_MESSAGE);}
            }
        }.execute();
    }
    static void share(Component owner,AudioSources.Source source){
        if(source==null||source.retired){JOptionPane.showMessageDialog(owner,"Select an available audio source.");return;}
        if(JOptionPane.showConfirmDialog(owner,"Replace the shared shelf with up to 480,000 recent mono samples as PCM16 WAV?","Share audio",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        long start=System.nanoTime();
        new SwingWorker<Void,Void>(){
            protected Void doInBackground()throws Exception{
                float[] samples;int rate;
                synchronized(source){
                    rate=Math.round(source.rate);long end=source.samplePosition(),first=source.earliestSample();int count=(int)Math.min(MaterialAudio.MAX_FRAMES,end-first);
                    samples=count>0?source.copyRange(end-count,count):null;
                }
                if(samples==null||samples.length==0)throw new java.io.IOException("No audio samples");
                byte[] wav=MaterialAudio.wav(samples,rate);
                MaterialShelf.publish(new MaterialShelf.Material(MaterialShelf.label(source.name+" / mono WAV"),"Overtone PCM16 WAV",wav,0));return null;
            }
            protected void done(){
                if(!owner.isDisplayable())return;
                try{get();report(owner,"material-shelf-publish",start,null);JOptionPane.showMessageDialog(owner,"Audio placed on the shelf.");}
                catch(Exception e){report(owner,"material-shelf-publish",start,e);JOptionPane.showMessageDialog(owner,"Could not share audio.","Overtone",JOptionPane.WARNING_MESSAGE);}
            }
        }.execute();
    }
    static void report(Component owner,String id,long start,Exception failure){
        if(SwingUtilities.getWindowAncestor(owner) instanceof JFrame frame){
            if(failure!=null)shared.UsageTelemetry.reportFailure(frame,id,failure);
            shared.UsageTelemetry.nativeOperation(frame,id,false,failure==null,(System.nanoTime()-start)/1000000);
        }
    }
}
