package toys;

import capabilities.Genefall;
import capabilities.FilePond;
import java.util.Random;
import java.util.concurrent.ArrayBlockingQueue;
import genefallnative.GenefallNative.UiCommand;
import genefallnative.GenefallNative.InventoryView;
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
    final JLabel status=Theme.caption(""),help=Theme.caption("WASD walk · Shift sprint · Space jump · Tab flight · F plant · H harvest · G scatter · E inventory · Q cycle seed · F1 release mouse · Esc close");
    final AtomicBoolean stop=new AtomicBoolean();
    static final AtomicBoolean runtimeBusy=new AtomicBoolean();
    byte[] seed=Genefall.starter();
    boolean running,closed,seedLoading,restartRequested;
    Path randomFolder;
    final ArrayBlockingQueue<UiCommand> commands=new ArrayBlockingQueue<>(32);
    JDialog inventoryDialog;JPanel seedsPanel,materials;CardLayout inventoryCards;JPanel inventoryBody;JTextArea managementInfo;
    final Random fileChoice=new Random();
    public interface Events {void event(String id,boolean background,boolean ok,long millis);}
    public static void main(String[] args){SwingUtilities.invokeLater(GenefallPlayground::show);}
    public static void show(){Theme.install();new GenefallPlayground().build();}
    void event(String id,boolean bg,boolean ok,long ms){if(id.equals("native-focus")){UsageTelemetry.nativeFocus(frame,ok);return;}if(!bg)UsageTelemetry.nativeInput(frame);UsageTelemetry.nativeOperation(frame,id,bg,ok,ms);}
    void build(){
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel content=new JPanel(new BorderLayout(8,8));JPanel tools=Theme.row();
        tools.add(Theme.action("Explore Genefall",this::launch));tools.add(Theme.action("World seed…",this::chooseSeed));
        tools.add(Theme.action("Random file",this::randomSeed));tools.add(Theme.action("Random folder…",this::pickRandomFolder));
        tools.add(Theme.action("Close world",()->{restartRequested=false;stop.set(true);}));
        content.add(tools,BorderLayout.NORTH);JPanel panel=Theme.card();panel.add(help,BorderLayout.NORTH);
        JTextArea info=new JTextArea("A living world, beginning with one Keflex.\n\nLeft click dig · Right click build · Wheel select material · M brush\nE inventory / Creature Management · F1 release mouse · - / = sensitivity\nB grow creature · V follow · T train · Y replay · U pause · I step · O reset\nJ set goal · 1 normal · 2 accelerated · 3 maximum training · K save · L load\n\nHarvest fallen fruit to collect new genetic material. Plant it anywhere dry. New regions inherit from the growing gene pool.\n\nRandom file starts a new session-only world from an eligible file in a chosen folder.\n\nUses the LWJGL/JOML/Jolt runtime in forbanTearny/lib. No external checkout or downloads. This first world is session-only.");
        info.setEditable(false);info.setLineWrap(true);info.setWrapStyleWord(true);panel.add(info,BorderLayout.CENTER);
        inspector.setEditable(false);inspector.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));inspector.setRows(12);JPanel center=new JPanel(new BorderLayout(6,6));center.add(panel,BorderLayout.NORTH);center.add(new JScrollPane(inspector),BorderLayout.CENTER);content.add(center,BorderLayout.CENTER);content.add(status,BorderLayout.SOUTH);
        frame.setContentPane(content);Theme.frame(frame,"Genefall","Build 3 · Homestead");
        frame.setSize(860,650);frame.setLocationByPlatform(true);
        frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){closed=true;stop.set(true);}});
        frame.setVisible(true);
        SwingUtilities.invokeLater(this::launch);
    }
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
    void send(String action,int value){if(!commands.offer(new UiCommand(action,value)))status.setText("Inventory command queue busy.");}
    void inventory(InventoryView view){
        if(closed||view==null){if(inventoryDialog!=null){JDialog d=inventoryDialog;inventoryDialog=null;d.dispose();}return;}
        if(inventoryDialog==null){
            JDialog dialog=new JDialog(frame,"Genefall · Inventory",false);inventoryDialog=dialog;
            dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            dialog.addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){send("resume",0);}});
            for(int key:new int[]{KeyEvent.VK_E,KeyEvent.VK_ESCAPE}){
                String action="resume-"+key;
                dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key,0),action);
                dialog.getRootPane().getActionMap().put(action,new AbstractAction(){public void actionPerformed(ActionEvent e){send("resume",0);}});
            }
            JPanel main=new JPanel(new BorderLayout(10,10));main.setBorder(BorderFactory.createEmptyBorder(16,16,16,16));
            JPanel top=Theme.row();top.add(Theme.title("Inventory"));top.add(Theme.action("Creature Management",()->{inventoryCards.show(inventoryBody,"creature");send("management",0);}));
            top.add(Theme.action("Return to world",()->send("resume",0)));main.add(top,BorderLayout.NORTH);
            inventoryCards=new CardLayout();inventoryBody=new JPanel(inventoryCards);
            JPanel bag=new JPanel(new BorderLayout(8,8));
            JPanel toolRow=Theme.row();toolRow.add(Theme.caption("Shovel · Left dig / Right build"));
            for(int i=0;i<3;i++){int mode=i;toolRow.add(Theme.action("Brush "+new int[]{1,8,32}[i],()->send("brush",mode)));}
            bag.add(toolRow,BorderLayout.NORTH);
            materials=new JPanel(new GridLayout(0,4,6,6));JPanel matWrap=new JPanel(new BorderLayout());matWrap.add(materials,BorderLayout.NORTH);
            JScrollPane matScroll=new JScrollPane(matWrap);matScroll.setBorder(BorderFactory.createTitledBorder("Materials · 512 per stack"));bag.add(matScroll,BorderLayout.CENTER);
            seedsPanel=new JPanel(new GridLayout(0,4,6,6));JPanel seedWrap=new JPanel(new BorderLayout());seedWrap.add(seedsPanel,BorderLayout.NORTH);
            JScrollPane seedScroll=new JScrollPane(seedWrap);seedScroll.setBorder(BorderFactory.createTitledBorder("Seed library"));seedScroll.setPreferredSize(new Dimension(500,150));bag.add(seedScroll,BorderLayout.SOUTH);
            JPanel creature=new JPanel(new BorderLayout(8,8));JPanel actions=new JPanel(new GridLayout(0,4,5,5));
            String[][] buttons={{"Back to inventory","back"},{"Grow selected seed","grow"},{"Follow creature","follow"},{"Release into world","release-creature"},{"Recall inhabitant","recall-creature"},{"Train here","train-here"},{"Train creature","train"},{"Replay best","replay"},{"Pause creature","trial-pause"},{"Single step","step"},{"Reset trial","trial-reset"},{"Goal from view","goal"},{"Normal training","1"},{"Fast training","4"},{"Max training","16"},{"Save champion","save"},{"Load champion","load"}};
            for(String[] b:buttons){String action=b[1];actions.add(Theme.action(b[0],()->{if(action.equals("back")){inventoryCards.show(inventoryBody,"bag");event("genefall-inventory-back",false,true,0);}else if(action.matches("[0-9]+"))send("speed",Integer.parseInt(action));else send(action,0);}));}
            creature.add(actions,BorderLayout.NORTH);managementInfo=new JTextArea(inspector.getText());managementInfo.setEditable(false);managementInfo.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));creature.add(new JScrollPane(managementInfo),BorderLayout.CENTER);
            inventoryBody.add(bag,"bag");inventoryBody.add(creature,"creature");main.add(inventoryBody,BorderLayout.CENTER);
            dialog.setContentPane(main);dialog.setSize(850,590);dialog.setLocationRelativeTo(frame);dialog.setVisible(true);dialog.toFront();
        }
        materials.removeAll();for(var stack:view.materials()){int id=stack.gene();materials.add(Theme.action((id==view.material()?"Selected: ":"")+"Keflex "+id+" × "+stack.count(),()->send("material",id)));}
        if(view.materials().isEmpty())materials.add(Theme.caption("Dig to collect material."));materials.revalidate();materials.repaint();
        seedsPanel.removeAll();for(var stack:view.seeds()){int id=stack.gene();seedsPanel.add(Theme.action((id==view.selected()?"Selected: ":"")+"Seed "+id+" × "+stack.count(),()->send("seed",id)));}
        seedsPanel.revalidate();seedsPanel.repaint();
    }
    void launch(){
        if(running||closed||seedLoading)return;
        if(!runtimeBusy.compareAndSet(false,true)){status.setText("Another Genefall world is open. Close it first.");return;}
        running=true;commands.clear();stop.set(false);status.setText("Opening Genefall…");
        byte[] data=seed.clone();
        Thread thread=new Thread(()->{
            long start=System.nanoTime();
            try{
                if(stop.get())return;
                GenefallNative.run(data,stop::get,message->SwingUtilities.invokeLater(()->{
                    if(!closed){if(message.startsWith("INSPECTOR\n")){int pos=inspector.getCaretPosition();inspector.setText(message.substring(10));inspector.setCaretPosition(Math.min(pos,inspector.getDocument().getLength()));if(inventoryDialog!=null&&managementInfo!=null)managementInfo.setText(inspector.getText());}else status.setText(message);}
                }),this::event,commands,view->SwingUtilities.invokeLater(()->inventory(view)));
                event("genefall-launch",false,true,(System.nanoTime()-start)/1_000_000);
            }catch(RuntimeException|LinkageError e){
                event("genefall-launch",false,false,(System.nanoTime()-start)/1_000_000);
                UsageTelemetry.reportFailure(frame,"genefall-launch",e);
                SwingUtilities.invokeLater(()->{if(!closed)status.setText("Genefall failed: "+e.getMessage());});
                e.printStackTrace();
            }finally{
                UsageTelemetry.nativeFocus(frame,false);runtimeBusy.set(false);
                SwingUtilities.invokeLater(()->{inventory(null);running=false;if(restartRequested&&!closed){restartRequested=false;launch();}});
            }
        },"genefall-native");
        thread.setDaemon(false);thread.start();
    }
}
