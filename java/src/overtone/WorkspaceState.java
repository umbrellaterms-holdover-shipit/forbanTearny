package overtone;

import javax.swing.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Versioned local workspace metadata. Called on the Swing event thread. */
final class WorkspaceState {
    static Path path(){return Path.of(System.getProperty("user.home"),".overtone","workspace.xml");}
    /** Restore the existing user workspace. Never overwrite an unreadable original without preserving it. */
    static boolean restoreDefault(Overtone o,JFrame frame){
        Path file=path();
        if(!Files.exists(file))return true;
        try{restore(o,file);return true;}catch(Exception e){
            shared.UsageTelemetry.reportFailure(frame,"overtone-workspace-restore",e);
            System.err.println("Could not restore workspace: "+e);
            boolean preserved=false;
            try{Path backup=Files.createTempFile(file.getParent(),"workspace-recovery-",".xml");Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING);preserved=true;}
            catch(Exception backupError){shared.UsageTelemetry.reportFailure(frame,"overtone-workspace-save",backupError);}
            reset(o);o.addProcessor(Overtone.Side.CENTER);
            JOptionPane.showMessageDialog(frame,preserved?"Could not restore workspace. The original was backed up beside workspace.xml; a fresh workspace was opened.":"Could not restore workspace or back it up. Saving is disabled for this run to protect the original.","Overtone",JOptionPane.WARNING_MESSAGE);
            return preserved;
        }
    }
    /** Checkpoints are compared by configuration, not XML serialization timestamps.
     * All Swing reads happen on the EDT; only a changed, small metadata file is written. */
    static final class Checkpoint {
        private final Path file;
        private Properties saved;
        Checkpoint(Path file){this.file=file;}
        boolean saveIfChanged(Overtone o)throws IOException{
            Properties next=snapshot(o);
            if(next.equals(saved)&&Files.isRegularFile(file))return false;
            write(next,file);saved=next;return true;
        }
    }
    static final class Autosave {
        private final Overtone view;
        private final JFrame frame;
        private final Checkpoint checkpoint;
        private final javax.swing.Timer timer;
        private boolean failed;
        Autosave(Overtone view,JFrame frame,Path file){
            this.view=view;this.frame=frame;checkpoint=new Checkpoint(file);
            timer=new javax.swing.Timer(1500,e->checkpoint(false));timer.setCoalesce(true);
        }
        void start(){if(frame.isDisplayable()){checkpoint(false);timer.start();}}
        void finish(){timer.stop();checkpoint(true);}
        void stop(){timer.stop();}
        private void checkpoint(boolean closing){
            try{checkpoint.saveIfChanged(view);failed=false;}
            catch(Exception e){
                if(!failed||closing){
                    if(closing)shared.UsageTelemetry.reportFailure(frame,"overtone-workspace-save",e);
                    else shared.UsageTelemetry.reportBackgroundFailure(frame,"overtone-workspace-save",e);
                    System.err.println("Could not save workspace: "+e);
                }
                failed=true;
                if(closing)JOptionPane.showMessageDialog(frame,"Could not save workspace. The previous saved file was retained.","Overtone",JOptionPane.WARNING_MESSAGE);
            }
        }
    }
    static void put(Properties p,String key,Object v){p.setProperty(key,String.valueOf(v));}
    static int integer(Properties p,String key,int fallback){return Integer.parseInt(p.getProperty(key,""+fallback));}
    static double number(Properties p,String key,double fallback){double n=Double.parseDouble(p.getProperty(key,""+fallback));if(!Double.isFinite(n))throw new IllegalArgumentException(key);return n;}
    static boolean flag(Properties p,String key,boolean fallback){return Boolean.parseBoolean(p.getProperty(key,""+fallback));}
    static String sourceKey(Overtone o,AudioSources.Source source){
        if(source==null)return "";
        for(var e:o.sources.entries.entrySet())if(e.getValue()==source)return e.getKey();
        return "";
    }
    static AudioSources.Source source(Overtone o,String key){
        if(key==null||key.isEmpty())return null;
        AudioSources.Source existing=o.sources.entries.get(key);if(existing!=null)return existing;
        if(key.startsWith("wav:"))return o.sources.wav(new File(key.substring(4)));
        AudioSources.Source missing=new AudioSources.Source("Missing: "+key,new File("unused"));
        missing.status="Source unavailable · reselect a connected device";o.sources.entries.put(key,missing);return missing;
    }
    static void save(Overtone o,Path file)throws IOException{write(snapshot(o),file);}
    static Properties snapshot(Overtone o){
        Properties p=new Properties();put(p,"version",1);put(p,"active",o.active==null?-1:o.active.id);put(p,"nextId",o.nextId);
        writeNode(o.root,p,"root");
        put(p,"count",o.panes.size());
        for(int i=0;i<o.panes.size();i++){
            Overtone.ProcessorPane pane=o.panes.get(i);String k="p."+i+".";
            put(p,k+"id",pane.id);put(p,k+"kind",pane.kind);put(p,k+"source",sourceKey(o,pane.source));
            if(pane.graph!=null)put(p,k+"fit",pane.graph.fit);
            if(pane.pitchbench!=null&&pane.pitchbench.radial)put(p,k+"harmonicHistory",pane.pitchbench.historyLength());
            if(pane.pitchbench!=null&&!pane.pitchbench.radial){PitchbenchView v=pane.pitchbench;put(p,k+"x",v.x.getSelectedItem() instanceof PitchbenchAnalysis.Metric m?m.name():"PITCH");put(p,k+"y",v.y.getSelectedItem() instanceof PitchbenchAnalysis.Metric m?m.name():"RMS");put(p,k+"trajectoryHistory",v.historyLength());}
            if(pane.seeker!=null){Sidewinder v=pane.seeker;put(p,k+"interval",v.intervalSeconds);put(p,k+"length",v.lengthSeconds);put(p,k+"samples",v.explicitSamples);put(p,k+"view",v.viewMode.getSelectedIndex());put(p,k+"mass",v.massMode.getSelectedIndex());put(p,k+"history",v.persistence.getValue());put(p,k+"gain",v.sensitivity.getValue());put(p,k+"inertia",v.inertia.getValue());put(p,k+"fade",v.decay.isSelected());}
            if(pane.amplifier!=null){put(p,k+"gain",pane.amplifier.db);put(p,k+"bypass",pane.amplifier.bypass);}
            if(pane.mixer!=null){MixerPanel m=pane.mixer;put(p,k+"master",m.masterDb);put(p,k+"device",m.selectedMonitorKey);put(p,k+"channels",m.channels.size());for(int j=0;j<m.channels.size();j++){MixerPanel.Channel ch=m.channels.get(j);String x=k+"ch."+j+".";put(p,x+"source",sourceKey(o,ch.source));put(p,x+"db",ch.db);put(p,x+"pan",ch.pan);put(p,x+"mute",ch.mute);put(p,x+"solo",ch.solo);}}
        }
        return p;
    }
    static void write(Properties p,Path file)throws IOException{
        Path parent=file.toAbsolutePath().getParent();Files.createDirectories(parent);Path tmp=Files.createTempFile(parent,"workspace-",".tmp");
        try{try(OutputStream out=Files.newOutputStream(tmp)){p.storeToXML(out,"Overtone workspace");}try{Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(tmp);}
    }
    static void writeNode(JComponent node,Properties p,String k){
        if(node instanceof Overtone.Group g){put(p,k+".type","group");put(p,k+".count",g.getTabCount());put(p,k+".selected",g.getSelectedIndex());for(int i=0;i<g.getTabCount();i++)put(p,k+"."+i,((Overtone.ProcessorPane)g.getComponentAt(i)).id);}
        else if(node instanceof JSplitPane sp){put(p,k+".type","split");put(p,k+".orientation",sp.getOrientation());int size=(sp.getOrientation()==JSplitPane.HORIZONTAL_SPLIT?sp.getWidth():sp.getHeight())-sp.getDividerSize();put(p,k+".ratio",sp.getClientProperty("workspace.ratio") instanceof Double pending?pending:size>0?Math.max(0,Math.min(1,sp.getDividerLocation()/(double)size)):.5);writeNode((JComponent)sp.getLeftComponent(),p,k+".left");writeNode((JComponent)sp.getRightComponent(),p,k+".right");}
        else put(p,k+".type","empty");
    }
    static void reset(Overtone o){for(Overtone.ProcessorPane pane:new ArrayList<>(o.panes))pane.disposeProcessor();o.panes.clear();o.groups.clear();o.active=null;o.nextId=1;o.setRoot(null);}
    static void restore(Overtone o,Path file)throws IOException{
        Properties p=new Properties();try(InputStream in=Files.newInputStream(file)){p.loadFromXML(in);}
        if(integer(p,"version",0)!=1)throw new IOException("Unsupported workspace version");
        int count=integer(p,"count",0);if(count<0||count>256)throw new IOException("Invalid processor count");
        reset(o);Map<Integer,Overtone.ProcessorPane> map=new LinkedHashMap<>();
        o.mutating=true;
        try{
            // Instantiate every processor before resolving any saved output routes.
            for(int i=0;i<count;i++){String k="p."+i+".";int id=integer(p,k+"id",-1);if(id<1||map.containsKey(id))throw new IOException("Invalid processor ID");Overtone.ProcessorPane pane=o.new ProcessorPane(id,Overtone.Kind.valueOf(p.getProperty(k+"kind")));o.panes.add(pane);map.put(id,pane);o.nextId=Math.max(o.nextId,id+1);}
            o.nextId=Math.max(o.nextId,integer(p,"nextId",1));
            for(int i=0;i<count;i++){
                Overtone.ProcessorPane pane=o.panes.get(i);String k="p."+i+".";
                if(pane.mixer==null)pane.setSource(source(o,p.getProperty(k+"source","default")));
                if(pane.graph!=null){pane.graph.fit=flag(p,k+"fit",true);pane.fitButton.setSelected(pane.graph.fit);}
                if(pane.pitchbench!=null&&pane.pitchbench.radial)pane.pitchbench.restore("PITCH","RMS",integer(p,k+"harmonicHistory",100));
                if(pane.pitchbench!=null&&!pane.pitchbench.radial)pane.pitchbench.restore(p.getProperty(k+"x","PITCH"),p.getProperty(k+"y","RMS"),integer(p,k+"trajectoryHistory",100));
                if(pane.seeker!=null){Sidewinder v=pane.seeker;v.intervalSeconds=number(p,k+"interval",.1);v.lengthSeconds=number(p,k+"length",.025);v.explicitSamples=Long.parseLong(p.getProperty(k+"samples","0"));v.viewMode.setSelectedIndex(integer(p,k+"view",0));v.massMode.setSelectedIndex(integer(p,k+"mass",0));v.persistence.setValue(number(p,k+"history",10));v.sensitivity.setValue(number(p,k+"gain",2));v.inertia.setValue(number(p,k+"inertia",0));v.decay.setSelected(flag(p,k+"fade",true));v.changed();}
                if(pane.amplifier!=null){AmplifierPanel a=pane.amplifier;a.setGain((float)number(p,k+"gain",0));a.bypass=flag(p,k+"bypass",false);a.bypassButton.setSelected(a.bypass);a.refresh();}
                if(pane.mixer!=null){MixerPanel m=pane.mixer;for(MixerPanel.Channel ch:new ArrayList<>(m.channels))m.remove(ch);m.masterDb=(float)number(p,k+"master",0);m.selectMonitorDevice(p.getProperty(k+"device","default"));int channels=integer(p,k+"channels",0);if(channels<0||channels>256)throw new IOException("Invalid channel count");for(int j=0;j<channels;j++){String x=k+"ch."+j+".";AudioSources.Source src=source(o,p.getProperty(x+"source","default"));if(src==null||!AudioSources.canRoute(m.output,src))continue;m.addChannel(src);m.channels.get(m.channels.size()-1).restoreControls((float)number(p,x+"db",0),(float)number(p,x+"pan",0),flag(p,x+"mute",false),flag(p,x+"solo",false));}}
            }
            Set<Integer> placed=new HashSet<>();JComponent root=readNode(o,p,"root",map,placed,0);if(placed.size()!=map.size())throw new IOException("Unplaced processor");o.setRoot(root);
        }finally{o.mutating=false;}
        o.select(map.get(integer(p,"active",-1)));if(o.active==null&&!o.groups.isEmpty())o.select((Overtone.ProcessorPane)o.groups.get(0).getSelectedComponent());
        SwingUtilities.invokeLater(()->restoreDividers(o.root));
    }
    static JComponent readNode(Overtone o,Properties p,String k,Map<Integer,Overtone.ProcessorPane> map,Set<Integer> placed,int depth)throws IOException{
        if(depth>256)throw new IOException("Workspace nesting too deep");
        switch(p.getProperty(k+".type","empty")){
            case "empty":return null;
            case "group":{Overtone.Group g=o.new Group();int n=integer(p,k+".count",0);if(n<1||n>256)throw new IOException("Invalid tab group");for(int i=0;i<n;i++){int id=integer(p,k+"."+i,-1);Overtone.ProcessorPane pane=map.get(id);if(pane==null||!placed.add(id))throw new IOException("Invalid tab reference");g.insert(pane,i);}g.setSelectedIndex(Math.max(0,Math.min(n-1,integer(p,k+".selected",0))));return g;}
            case "split":{int orientation=integer(p,k+".orientation",JSplitPane.HORIZONTAL_SPLIT);JComponent a=readNode(o,p,k+".left",map,placed,depth+1),b=readNode(o,p,k+".right",map,placed,depth+1);if(a==null||b==null)throw new IOException("Empty split");JSplitPane sp=new JSplitPane(orientation,a,b);sp.setBorder(null);sp.setBackground(Overtone.BG);sp.setDividerSize(7);sp.setContinuousLayout(true);sp.setResizeWeight(.5);sp.setMinimumSize(new java.awt.Dimension(0,0));sp.setUI(new Chrome.Split());sp.putClientProperty("workspace.ratio",Math.max(0,Math.min(1,number(p,k+".ratio",.5))));return sp;}
            default:throw new IOException("Unknown layout node");
        }
    }
    static void restoreDividers(JComponent node){if(node instanceof JSplitPane sp){Object r=sp.getClientProperty("workspace.ratio");if(r instanceof Double ratio){int size=(sp.getOrientation()==JSplitPane.HORIZONTAL_SPLIT?sp.getWidth():sp.getHeight())-sp.getDividerSize();if(size>0){sp.setDividerLocation((int)Math.round(size*ratio));sp.doLayout();sp.putClientProperty("workspace.ratio",null);}}restoreDividers((JComponent)sp.getLeftComponent());restoreDividers((JComponent)sp.getRightComponent());}}
}
