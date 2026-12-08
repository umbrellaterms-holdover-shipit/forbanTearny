package toys;

import capabilities.Genefall;
import capabilities.FilePond;
import java.util.Random;
import shared.Theme;
import shared.UsageTelemetry;
import genefallnative.GenefallNative;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Ordinary IDEA application using the copied renderer and the project's local lib directory. */
public final class GenefallPlayground{
    final JFrame frame=new JFrame("Genefall");
    final JTextArea inspector=new JTextArea();
    final JLabel status=Theme.caption(""),help=Theme.caption("WASD walk · Shift sprint · Space jump · Tab flight · F plant · H harvest · G scatter · E inventory · Q cycle seed · F1 release mouse · Esc menu");
    final AtomicBoolean stop=new AtomicBoolean();
    static final AtomicBoolean runtimeBusy=new AtomicBoolean();
    byte[] seed=Genefall.starter();
    boolean running,closed,seedLoading,restartRequested;
    Path randomFolder;
    final Random fileChoice=new Random();
    public interface Events {void event(String id,boolean background,boolean ok,long millis);}
    public static void main(String[] args){SwingUtilities.invokeLater(GenefallPlayground::show);}
    public static void show(){Theme.install();new GenefallPlayground().build();}
    void event(String id,boolean bg,boolean ok,long ms){if(id.equals("native-focus")){UsageTelemetry.nativeFocus(frame,ok);return;}if(!bg)UsageTelemetry.nativeInput(frame);UsageTelemetry.nativeOperation(frame,id,bg,ok,ms);}
    void build(){
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel content=new JPanel(new BorderLayout(8,8));JPanel tools=Theme.row();
        tools.add(Theme.action("Explore Genefall",this::launch));tools.add(Theme.action("World seed…",this::chooseSeed));
        tools.add(Theme.action("Random file",this::randomSeed));tools.add(Theme.action("Random folder…",this::pickRandomFolder));
        tools.add(Theme.action("Close world",()->{if(confirmDiscard()){restartRequested=false;stop.set(true);}}));
        content.add(tools,BorderLayout.NORTH);JPanel panel=Theme.card();panel.add(help,BorderLayout.NORTH);
        JTextArea info=new JTextArea("A living world, beginning with one Keflex.\n\nLeft click dig · Right click build · Wheel select material · M brush\nE inventory / Creature Management · F1 release mouse · - / = sensitivity\n1 Shovel · 2 Pitchfork · Ctrl+wheel tools · Wheel supplies\nCreature Management is inside the inventory; J directs, V follows.\n\nHarvest fallen fruit to collect new genetic material. Plant it anywhere dry. New regions inherit from the growing gene pool.\n\nRandom file starts a new session-only world from an eligible file in a chosen folder.\n\nUses the LWJGL/JOML/Jolt runtime in forbanTearny/lib. No external checkout or downloads. This first world is session-only.");
        info.setEditable(false);info.setLineWrap(true);info.setWrapStyleWord(true);panel.add(info,BorderLayout.CENTER);
        inspector.setEditable(false);inspector.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));inspector.setRows(12);JPanel center=new JPanel(new BorderLayout(6,6));center.add(panel,BorderLayout.NORTH);center.add(new JScrollPane(inspector),BorderLayout.CENTER);content.add(center,BorderLayout.CENTER);content.add(status,BorderLayout.SOUTH);
        frame.setContentPane(content);Theme.frame(frame,"Genefall","Build 3 · Homestead");
        frame.setSize(860,650);frame.setLocationByPlatform(true);
        frame.addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){if(confirmDiscard()){closed=true;stop.set(true);frame.dispose();}}});
        frame.setVisible(true);
        SwingUtilities.invokeLater(this::launch);
    }
    boolean confirmDiscard(){return !running||JOptionPane.showConfirmDialog(frame,"This world is not saved. Discard all current progress?","Leave world",JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE)==JOptionPane.YES_OPTION;}
    void chooseSeed(){
        if(running||seedLoading){status.setText("Close the current world first.");return;}
        JFileChooser c=new JFileChooser();if(c.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return;Path p=c.getSelectedFile().toPath();
        running=true;new SwingWorker<byte[],Void>(){
            protected byte[] doInBackground()throws Exception{return Genefall.seed(p);}
            protected void done(){running=false;if(closed)return;try{seed=get();status.setText("World seed loaded. Explore Genefall to begin.");event("genefall-seed",false,true,0);}
                catch(Exception ex){status.setText("Could not load seed.");event("genefall-seed",false,false,0);UsageTelemetry.reportFailure(frame,"genefall-seed",ex);}}
        }.execute();
    }
    boolean pickRandomFolder(){
        if(seedLoading)return false;
        JFileChooser chooser=new JFileChooser(randomFolder==null?null:randomFolder.toFile());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(chooser.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return false;
        randomFolder=chooser.getSelectedFile().toPath();
        event("genefall-random-folder",false,true,0);return true;
    }
    void randomSeed(){
        if(seedLoading||closed)return;
        if(running&&!confirmDiscard())return;
        if(randomFolder==null&&!pickRandomFolder())return;
        seedLoading=true;Path folder=randomFolder;status.setText("Choosing a new world seed…");
        new SwingWorker<byte[],Void>(){
            protected byte[] doInBackground()throws Exception{return Genefall.seed(FilePond.randomFile(folder,fileChoice));}
            protected void done(){
                seedLoading=false;if(closed)return;
                try{
                    seed=get();event("genefall-random-file",false,true,0);
                    if(running){restartRequested=true;stop.set(true);}else launch();
                }catch(Exception ex){status.setText("No readable eligible file in that folder.");event("genefall-random-file",false,false,0);UsageTelemetry.reportFailure(frame,"genefall-random-file",ex);}
            }
        }.execute();
    }
    void launch(){
        if(running||closed||seedLoading)return;
        if(!runtimeBusy.compareAndSet(false,true)){status.setText("Another Genefall world is open. Close it first.");return;}
        if(!shared.NativeGraphics.acquire("genefall")){runtimeBusy.set(false);status.setText("Close Maritime Age before opening Genefall.");return;}
        running=true;stop.set(false);status.setText("Opening Genefall…");
        byte[] data=seed.clone();
        Thread thread=new Thread(()->{
            long start=System.nanoTime();
            try{
                if(stop.get())return;
                GenefallNative.run(data,stop::get,message->SwingUtilities.invokeLater(()->{
                    if(!closed){if(message.startsWith("INSPECTOR\n")){int pos=inspector.getCaretPosition();inspector.setText(message.substring(10));inspector.setCaretPosition(Math.min(pos,inspector.getDocument().getLength()));}else status.setText(message);}
                }),this::event);
                event("genefall-launch",false,true,(System.nanoTime()-start)/1_000_000);
            }catch(RuntimeException|LinkageError e){
                event("genefall-launch",false,false,(System.nanoTime()-start)/1_000_000);
                UsageTelemetry.reportFailure(frame,"genefall-launch",e);
                SwingUtilities.invokeLater(()->{if(!closed)status.setText("Genefall failed: "+e.getMessage());});
                e.printStackTrace();
            }finally{
                UsageTelemetry.nativeFocus(frame,false);shared.NativeGraphics.release("genefall");runtimeBusy.set(false);
                SwingUtilities.invokeLater(()->{running=false;if(restartRequested&&!closed){restartRequested=false;launch();}});
            }
        },"genefall-native");
        thread.setDaemon(false);thread.start();
    }
}
