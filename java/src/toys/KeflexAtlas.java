package toys;

import capabilities.*;
import shared.Theme;
import shared.UsageTelemetry;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import shared.Json;
import java.awt.geom.Path2D;

/** An Overtone-inspired multi-view workspace, with independently pinned lenses. */
public final class KeflexAtlas extends JPanel {
    private static final int MAX_BYTES=4*1024*1024,MAX_PANES=24;
    private final JFrame frame;
    private Rectangle preview;
    private final JPanel workspace=new JPanel(new BorderLayout()){
        @Override protected void paintChildren(Graphics graphics){
            super.paintChildren(graphics);if(preview==null)return;
            Graphics2D g=(Graphics2D)graphics.create();g.setColor(new Color(91,214,193,42));g.fillRoundRect(preview.x,preview.y,preview.width,preview.height,14,14);
            g.setColor(Theme.ACCENT);g.setStroke(new BasicStroke(2));g.drawRoundRect(preview.x,preview.y,Math.max(1,preview.width-1),Math.max(1,preview.height-1),14,14);g.dispose();
        }
    };
    private final List<Group> groups=new ArrayList<>();
    private final List<Pane> panes=new ArrayList<>();
    private final JLabel status=new JLabel();
    private final JSlider offset=new JSlider(0,1,0);
    private final JSpinner count=new JSpinner(new SpinnerNumberModel(128,16,512,16));
    private final JTextField text=new JTextField("wood water sky stone light",23);
    private final JComboBox<KeflexLenses.Lens> catalogue=new JComboBox<>(KeflexLenses.Lens.values());
    private byte[] material=FileCreature.sample(),original=material;
    private String name="Built-in specimen";
    private Group active;
    private JComponent root;
    private boolean changing,loading,restoring;
    private int nextId=1;
    private byte[] bankB="The moon is a borrowed lantern.".getBytes(java.nio.charset.StandardCharsets.UTF_8),bankC=new byte[]{0,1,3,7,15,31,63,127,(byte)255};
    private long generation;
    private final Timer clock=new Timer(250,e->tickFeedback());
    private final Timer sweep=new Timer(200,e->moveOffset(1));
    private enum Side { TAB, LEFT, RIGHT, ABOVE, BELOW }
    public static void main(String[] args){SwingUtilities.invokeLater(KeflexAtlas::openWindow);}
    public static void openWindow(){
        Theme.install();JFrame f=new JFrame("Keflex Atlas");f.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        KeflexAtlas atlas=new KeflexAtlas(f);f.setContentPane(atlas);
        Theme.frame(f,"Keflex Atlas","One specimen. Many interpretations. Drag tabs to dock; pin a lens to compare.");
        f.addWindowListener(new WindowAdapter(){@Override public void windowClosing(WindowEvent e){atlas.sweep.stop();atlas.clock.stop();atlas.saveLayout();}@Override public void windowClosed(WindowEvent e){atlas.sweep.stop();atlas.clock.stop();}});
        f.setSize(1240,820);f.setMinimumSize(new Dimension(650,480));f.setLocationByPlatform(true);f.setVisible(true);
    }
    private KeflexAtlas(JFrame f){
        super(new BorderLayout(8,8));frame=f;
        JPanel top=new JPanel(new GridLayout(0,1));JPanel source=Theme.row(),controls=Theme.row(),patch=Theme.row();
        source.add(Theme.action("Open file",()->open(0)));source.add(Theme.action("Sample",()->install(FileCreature.sample(),"Built-in specimen")));
        source.add(Theme.action("Rewind original",()->{material=original;setOffset(Math.min(offset.getValue(),material.length-1));refresh();}));
        source.add(new JLabel("Offset"));offset.setPreferredSize(new Dimension(155,26));source.add(offset);
        source.add(Theme.action("− byte",()->act("atlas-offset",()->moveOffset(-1))));
        source.add(Theme.action("+ byte",()->act("atlas-offset",()->moveOffset(1))));
        JToggleButton play=new JToggleButton("Sweep");play.addActionListener(e->act("atlas-sweep",()->{if(play.isSelected())sweep.start();else sweep.stop();}));source.add(play);
        source.add(new JLabel("Draws"));source.add(count);
        controls.add(text);controls.add(Theme.action("Ingest",()->act("ingest",()->{
            material=KeflexBits.ingest(material,NativeKeflex.strand(text.getText()),offset.getValue());setOffset(offset.getValue());refresh();
        })));
        controls.add(Theme.action("Refresh",this::refresh));controls.add(catalogue);
        controls.add(Theme.action("Save layout",()->act("atlas-layout-save",()->{if(!saveLayout())throw new IllegalStateException("Layout save failed");})));
        controls.add(Theme.action("Add lens",()->addLens(Side.TAB)));controls.add(Theme.action("Split right",()->addLens(Side.RIGHT)));
        controls.add(Theme.action("Split below",()->addLens(Side.BELOW)));
        patch.add(Theme.action("Load B",()->open(1)));patch.add(Theme.action("Load C",()->open(2)));
        patch.add(Theme.action("Step feedback",()->act("atlas-feedback-step",this::tickFeedback)));
        JToggleButton runClock=new JToggleButton("Run feedback");runClock.addActionListener(e->act("atlas-feedback-run",()->{if(runClock.isSelected())clock.start();else clock.stop();}));patch.add(runClock);
        patch.add(Theme.action("Reset feedback",()->act("atlas-feedback-reset",this::resetFeedback)));
        patch.add(Theme.caption("A / B / C are independent specimens. Gold clock links use the previous step."));
        top.add(source);top.add(controls);top.add(patch);add(top,BorderLayout.NORTH);add(workspace,BorderLayout.CENTER);add(status,BorderLayout.SOUTH);
        setOffset(0);
        if(!restoreLayout()){
            groups.clear();panes.clear();active=null;setRoot(null);nextId=1;
            place(newPane(KeflexLenses.Lens.PLANES),null,Side.TAB);
            place(newPane(KeflexLenses.Lens.TURTLE),active,Side.RIGHT);
            place(newPane(KeflexLenses.Lens.VECTOR),active,Side.BELOW);
            place(newPane(KeflexLenses.Lens.ANATOMY),groups.get(0),Side.BELOW);
        }
        offset.addChangeListener(e->{if(!changing&&!offset.getValueIsAdjusting())refresh();});
        count.addChangeListener(e->refresh());text.addActionListener(e->refresh());refresh();
    }
    private void act(String op,Runnable r){
        long start=System.nanoTime();boolean ok=false;
        try{r.run();ok=true;}catch(RuntimeException e){UsageTelemetry.reportFailure(frame,op,e);status.setText("Operation failed: "+e.getClass().getSimpleName());}
        finally{UsageTelemetry.nativeOperation(frame,op,false,ok,(System.nanoTime()-start)/1000000);}
    }
    private void moveOffset(int delta){if(!loading){setOffset(Math.floorMod(offset.getValue()+delta,material.length));refresh();}}
    private void setOffset(int value){changing=true;try{offset.setMaximum(material.length-1);offset.setValue(Math.max(0,Math.min(value,material.length-1)));}finally{changing=false;}}
    private void install(byte[] bytes,String label){original=bytes;material=bytes;name=label;setOffset(0);refresh();}
    private void open(int bank){
        if(loading)return;JFileChooser chooser=new JFileChooser();if(chooser.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return;
        Path path=chooser.getSelectedFile().toPath();loading=true;status.setText("Reading specimen…");long start=System.nanoTime();
        new SwingWorker<byte[],Void>(){
            protected byte[] doInBackground()throws Exception{
                try(var in=Files.newInputStream(path)){byte[] bytes=in.readNBytes(MAX_BYTES+1);if(bytes.length==0||bytes.length>MAX_BYTES)throw new java.io.IOException("Choose a nonempty file up to 4 MiB");return bytes;}
            }
            protected void done(){loading=false;if(!frame.isDisplayable())return;boolean ok=false;
                try{byte[] bytes=get();if(bank==0)install(bytes,path.getFileName().toString());else{if(bank==1)bankB=bytes;else bankC=bytes;refresh();}ok=true;}catch(Exception e){UsageTelemetry.reportBackgroundFailure(frame,"load",e);status.setText("Could not read specimen (limit 4 MiB).");}
                finally{UsageTelemetry.nativeOperation(frame,"load",true,ok,(System.nanoTime()-start)/1000000);}
            }
        }.execute();
    }
    private void refresh(){
        status.setText(name+"  |  "+material.length+" bytes  |  offset "+offset.getValue()+"  |  B "+bankB.length+" B  /  C "+bankC.length+" B  |  clock "+generation+"  |  "+KeflexLenses.Lens.values().length+" lenses");
        Set<Pane> done=new HashSet<>();
        for(Pane p:List.copyOf(panes))evaluate(p,done);
    }
    private void evaluate(Pane p,Set<Pane> done){
        if(!done.add(p))return;
        if(p.source!=null&&!p.pinned&&!p.delayed&&!p.editing)evaluate(p.source,done);
        if(!p.editing&&(!p.pinned||p.plot.view==null))p.refresh();
    }
    private boolean cycle(Pane target,Pane source){
        Set<Pane> visited=new HashSet<>();
        for(Pane p=source;p!=null; p=p.delayed?null:p.source)if(p==target||!visited.add(p))return true;
        return false;
    }
    private byte[] bank(int bank){return bank==1?bankB:bank==2?bankC:material;}
    private byte[] input(Pane p){
        if(p.source==null)return bank(p.bank);
        if(p.delayed)return p.memory==null?bank(p.bank):p.memory;
        if(p.source.plot.view==null)throw new IllegalStateException("Upstream unavailable");
        return AtlasMaterial.encode(p.source.plot.view,p.source.encoding);
    }
    private void route(Pane target,Pane source,boolean delayed,int bank){
        if(!delayed&&cycle(target,source))throw new IllegalArgumentException("Immediate cycle");
        target.source=source;target.delayed=source!=null&&delayed;target.bank=bank;
        target.memory=target.delayed?bank(bank):null;target.endEdit();target.pinned=false;target.pin.setSelected(false);target.pinnedBytes=null;refresh();
    }
    private void resetFeedback(){
        for(Pane p:panes)if(p.delayed)p.memory=bank(p.bank);
        generation=0;refresh();
    }
    private void tickFeedback(){
        // All old outputs are read before any delay is changed. Repaints, file loads
        // and parameter changes do not advance this clock.
        int[] failed={0};
        var targets=panes.stream().filter(p->p.delayed&&p.source!=null&&!p.pinned&&!p.editing).toList();
        Map<Pane,byte[]> next=AtlasFeedback.capture(targets,p->AtlasMaterial.encode(p.source.plot.view,p.source.encoding),
            (p,ex)->{failed[0]++;UsageTelemetry.reportFailure(frame,"atlas-feedback-step",ex);});
        for(var e:next.entrySet())e.getKey().memory=e.getValue();
        if(!next.isEmpty())generation++;
        refresh();
        if(failed[0]>0)status.setText("Clock "+generation+" · "+failed[0]+" delay input(s) unavailable; previous values retained.");
    }
    private int drawCount(Pane p){return p.localCount==0?(int)count.getValue():p.localCount;}
    private int drawOffset(Pane p,byte[] bytes){return Math.floorMod(p.localOffset<0?offset.getValue():p.localOffset,bytes.length);}
    private String drawText(Pane p){return p.localText==null?text.getText():p.localText;}
    private void export(Pane p){
        if(p.plot.view==null)return;
        JFileChooser chooser=new JFileChooser();chooser.setSelectedFile(new java.io.File("atlas-lens-"+p.id+".bin"));
        if(chooser.showSaveDialog(frame)!=JFileChooser.APPROVE_OPTION)return;
        long start=System.nanoTime();boolean ok=false;
        try{Files.write(chooser.getSelectedFile().toPath(),AtlasMaterial.encode(p.plot.view,p.encoding),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);ok=true;status.setText("New specimen exported.");}
        catch(Exception e){UsageTelemetry.reportFailure(frame,"atlas-export",e);status.setText("Export failed; choose a new filename.");}
        finally{UsageTelemetry.nativeOperation(frame,"atlas-export",false,ok,(System.nanoTime()-start)/1000000);}
    }
    private static Path layoutPath(){return Path.of(System.getProperty("user.home"),".forbantearny","atlas-layout.json");}
    private Object describe(JComponent node){
        if(node==null)return null;
        if(node instanceof JSplitPane s){
            int size=s.getOrientation()==JSplitPane.HORIZONTAL_SPLIT?s.getWidth():s.getHeight();
            double ratio=size>0?Math.max(.05,Math.min(.95,s.getDividerLocation()/(double)size)):.5;
            return Map.of("split",s.getOrientation(),"ratio",ratio,"first",describe((JComponent)s.getLeftComponent()),"second",describe((JComponent)s.getRightComponent()));
        }
        Group g=(Group)node;List<Object> tabs=new ArrayList<>();
        for(int i=0;i<g.getTabCount();i++){Pane p=(Pane)g.getComponentAt(i);
            tabs.add(Map.of("id",p.id,"lens",p.lens.name(),"source",p.source==null?0:p.source.id,"encoding",p.encoding.name(),"bank",p.bank,"delay",p.delayed,"localOffset",p.localOffset,"localCount",p.localCount));
        }
        return Map.of("tabs",tabs,"selected",Math.max(0,g.getSelectedIndex()));
    }
    private boolean saveLayout(){
        Path tmp=null;
        try{
            Map<String,Object> state=new LinkedHashMap<>();state.put("version",1);state.put("count",count.getValue());state.put("tree",describe(root));
            Path path=layoutPath();Files.createDirectories(path.getParent());tmp=Files.createTempFile(path.getParent(),"atlas-",".tmp");
            Files.writeString(tmp,Json.write(state));
            try{Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
            status.setText("Layout saved locally (specimen and text not saved).");return true;
        }catch(Exception e){UsageTelemetry.reportFailure(frame,"atlas-layout-save",e);status.setText("Could not save layout.");return false;}
        finally{if(tmp!=null)try{Files.deleteIfExists(tmp);}catch(java.io.IOException ignored){}}
    }
    private static int number(Object x){return Math.toIntExact(((Number)x).longValue());}
    private JComponent restoreNode(Object value,int depth,Map<Integer,Pane> ids,Map<Pane,Integer> links){
        if(depth>24||!(value instanceof Map<?,?> m))throw new IllegalArgumentException("Bad layout");
        if(m.containsKey("split")){
            int orientation=number(m.get("split"));
            if(orientation!=JSplitPane.HORIZONTAL_SPLIT&&orientation!=JSplitPane.VERTICAL_SPLIT)throw new IllegalArgumentException("Bad split");
            JComponent a=restoreNode(m.get("first"),depth+1,ids,links),b=restoreNode(m.get("second"),depth+1,ids,links);
            JSplitPane split=new JSplitPane(orientation,a,b);split.setBorder(null);split.setDividerSize(8);split.setContinuousLayout(true);split.setResizeWeight(.5);split.setMinimumSize(new Dimension(0,0));
            double ratio=Math.max(.05,Math.min(.95,((Number)m.get("ratio")).doubleValue()));
            SwingUtilities.invokeLater(()->{if(split.getParent()!=null)split.setDividerLocation(ratio);});return split;
        }
        if(!(m.get("tabs") instanceof List<?> tabs)||tabs.isEmpty())throw new IllegalArgumentException("Bad tabs");
        Group g=new Group();
        for(Object o:tabs){
            if(panes.size()>=MAX_PANES||!(o instanceof Map<?,?> t))throw new IllegalArgumentException("Too many panes");
            int id=number(t.get("id"));if(id<1||id>1000000||ids.containsKey(id))throw new IllegalArgumentException("Bad ID");
            Pane p=new Pane(KeflexLenses.Lens.valueOf((String)t.get("lens")),id);
            p.encoding=AtlasMaterial.Encoding.valueOf((String)t.get("encoding"));
            p.bank=t.containsKey("bank")?number(t.get("bank")):0;p.delayed=Boolean.TRUE.equals(t.get("delay"));
            p.localOffset=t.containsKey("localOffset")?number(t.get("localOffset")):-1;p.localCount=t.containsKey("localCount")?number(t.get("localCount")):0;
            if(p.bank<0||p.bank>2||p.localOffset< -1||p.localCount!=0&&(p.localCount<16||p.localCount>512))throw new IllegalArgumentException("Bad lens controls");
            panes.add(p);ids.put(id,p);links.put(p,number(t.get("source")));g.insert(p);nextId=Math.max(nextId,id+1);
        }
        g.setSelectedIndex(Math.min(g.getTabCount()-1,Math.max(0,number(m.get("selected")))));return g;
    }
    private boolean restoreLayout(){
        restoring=true;
        try{
            Path path=layoutPath();if(!Files.isRegularFile(path))return false;
            if(Files.size(path)>65536)throw new java.io.IOException("Layout too large");
            if(!(Json.read(Files.readString(path)) instanceof Map<?,?> m)||number(m.get("version"))!=1)throw new java.io.IOException("Invalid layout");
            int n=number(m.get("count"));if(n>=16&&n<=512)count.setValue(n);
            if(m.get("tree")==null){setRoot(null);return true;}
            Map<Integer,Pane> ids=new LinkedHashMap<>();Map<Pane,Integer> links=new LinkedHashMap<>();
            JComponent node=restoreNode(m.get("tree"),0,ids,links);
            for(var link:links.entrySet()){
                if(link.getValue()==0){link.getKey().delayed=false;continue;}Pane p=link.getKey(),source=ids.get(link.getValue());
                if(source==null||!p.delayed&&cycle(p,source))throw new IllegalArgumentException("Invalid route");
                p.source=source;if(p.delayed)p.memory=bank(p.bank);
            }
            setRoot(node);if(!groups.isEmpty())select(groups.get(0));return true;
        }catch(Exception e){UsageTelemetry.reportFailure(frame,"atlas-layout-restore",e);return false;}
        finally{restoring=false;}
    }
    private Pane newPane(KeflexLenses.Lens lens){Pane p=new Pane(lens,nextId++);panes.add(p);return p;}
    private void addLens(Side side){if(panes.size()>=MAX_PANES){status.setText("Workspace limit: "+MAX_PANES+" lenses");return;}act("atlas-add",()->place(newPane((KeflexLenses.Lens)catalogue.getSelectedItem()),active,side));}
    private void select(Group g){active=g;for(Group h:groups)h.setBorder(BorderFactory.createLineBorder(h==g?Theme.ACCENT:Theme.BORDER));}
    private void setRoot(JComponent next){root=next;workspace.removeAll();if(next!=null)workspace.add(next);else workspace.add(new JLabel("Add a lens to begin",SwingConstants.CENTER));workspace.revalidate();workspace.repaint();}
    private void replace(Container parent,boolean first,JComponent node){if(parent instanceof JSplitPane s){if(first)s.setLeftComponent(node);else s.setRightComponent(node);}else setRoot(node);}
    private void removeEmpty(Group g){
        if(g.getTabCount()!=0)return;groups.remove(g);Container parent=g.getParent();
        if(parent instanceof JSplitPane s){JComponent sibling=(JComponent)(s.getLeftComponent()==g?s.getRightComponent():s.getLeftComponent());
            Container grand=s.getParent();boolean first=grand instanceof JSplitPane q&&q.getLeftComponent()==s;
            s.remove(g);s.remove(sibling);replace(grand,first,sibling);
        }else if(root==g)setRoot(null);
        if(active==g)active=groups.isEmpty()?null:groups.get(0);
    }
    private void place(Pane pane,Group target,Side side){
        Group from=pane.group;if(from==target&&from!=null&&side!=Side.TAB&&from.getTabCount()==1)return;
        if(from!=null){from.remove(pane);pane.group=null;if(from!=target)removeEmpty(from);}
        if(target==null){target=new Group();setRoot(target);}
        else if(side!=Side.TAB){
            Group fresh=new Group();Container parent=target.getParent();boolean first=parent instanceof JSplitPane s&&s.getLeftComponent()==target;
            boolean horizontal=side==Side.LEFT||side==Side.RIGHT,before=side==Side.LEFT||side==Side.ABOVE;
            JSplitPane split=new JSplitPane(horizontal?JSplitPane.HORIZONTAL_SPLIT:JSplitPane.VERTICAL_SPLIT);
            split.setBorder(null);split.setDividerSize(8);split.setContinuousLayout(true);split.setResizeWeight(.5);split.setMinimumSize(new Dimension(0,0));
            replace(parent,first,split);split.setLeftComponent(before?fresh:target);split.setRightComponent(before?target:fresh);
            SwingUtilities.invokeLater(()->{if(split.getParent()!=null)split.setDividerLocation(.5);});target=fresh;
        }
        target.insert(pane);select(target);refresh();workspace.revalidate();workspace.repaint();
    }
    private void close(Pane p){Group g=p.group;if(g!=null){g.remove(p);p.group=null;removeEmpty(g);}panes.remove(p);for(Pane other:panes)if(other.source==p){other.source=null;other.delayed=false;other.memory=null;}if(active!=null)select(active);refresh();workspace.revalidate();workspace.repaint();}
    private final class Group extends JTabbedPane{
        Group(){super(TOP,SCROLL_TAB_LAYOUT);groups.add(this);setMinimumSize(new Dimension(90,70));addChangeListener(e->{if(!restoring)select(this);});}
        void insert(Pane p){
            addTab(p.lens.toString(),p);p.group=this;int index=indexOfComponent(p);JPanel tab=new JPanel(new FlowLayout(FlowLayout.LEFT,3,0));tab.setOpaque(false);
            JLabel grip=new JLabel(p.id+" · "+p.lens.toString());grip.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            MouseAdapter drag=new MouseAdapter(){Point start;
                @Override public void mouseDragged(MouseEvent e){
                    if(start==null||start.distance(e.getLocationOnScreen())<8)return;
                    preview=null;
                    for(Group g:List.copyOf(groups)){
                        if(!g.isShowing())continue;Point local=e.getLocationOnScreen();SwingUtilities.convertPointFromScreen(local,g);if(!g.contains(local))continue;
                        Rectangle r=SwingUtilities.convertRectangle(g,new Rectangle(0,0,g.getWidth(),g.getHeight()),workspace);
                        double x=local.x/(double)Math.max(1,g.getWidth()),y=local.y/(double)Math.max(1,g.getHeight());
                        if(x<.23)r.width/=2;else if(x>.77){r.x+=r.width/2;r.width-=r.width/2;}
                        else if(y<.22)r.height/=2;else if(y>.78){r.y+=r.height/2;r.height-=r.height/2;}else r.grow(-8,-8);
                        preview=r;break;
                    }workspace.repaint();
                }
                @Override public void mousePressed(MouseEvent e){if(!SwingUtilities.isLeftMouseButton(e))return;start=e.getLocationOnScreen();select(Group.this);setSelectedComponent(p);}
                @Override public void mouseReleased(MouseEvent e){if(start==null)return;Point end=e.getLocationOnScreen();double distance=start.distance(end);start=null;preview=null;workspace.repaint();if(distance<8)return;
                    for(Group g:List.copyOf(groups)){if(!g.isShowing())continue;Point local=new Point(end);SwingUtilities.convertPointFromScreen(local,g);if(!g.contains(local))continue;
                        double x=local.x/(double)Math.max(1,g.getWidth()),y=local.y/(double)Math.max(1,g.getHeight());
                        Side side=x<.23?Side.LEFT:x>.77?Side.RIGHT:y<.22?Side.ABOVE:y>.78?Side.BELOW:Side.TAB;
                        act("atlas-dock",()->place(p,g,side));break;}
                }};
            grip.addMouseListener(drag);grip.addMouseMotionListener(drag);tab.add(grip);JButton x=new JButton("×");x.setMargin(new Insets(0,4,0,4));x.addActionListener(e->act("atlas-close",()->close(p)));tab.add(x);
            setTabComponentAt(index,tab);setSelectedComponent(p);
        }
    }
    private final class Pane extends JPanel{
        final int id;final KeflexLenses.Lens lens;final Plot plot=new Plot();final JLabel caption=new JLabel();
        final JButton sourceButton=new JButton("Source");final JToggleButton pin=new JToggleButton("Pin"),draw=new JToggleButton("Draw");
        boolean editing;double brushLow,brushHigh,previousValue;int previousIndex=-1;
        Group group;Pane source;AtlasMaterial.Encoding encoding=AtlasMaterial.Encoding.FLOAT64_LE;
        int bank,localOffset=-1,localCount;String localText;boolean delayed;byte[] memory;
        boolean pinned;byte[] pinnedBytes;int pinnedOffset,pinnedCount;String pinnedText;
        Pane(KeflexLenses.Lens lens,int id){
            super(new BorderLayout(4,4));this.lens=lens;this.id=id;setMinimumSize(new Dimension(90,60));setBackground(Theme.PANEL);
            JPanel bar=Theme.row();bar.add(sourceButton);bar.add(pin);JButton out=new JButton("Output ▾");bar.add(out);JButton params=new JButton("Lens ⚙");bar.add(params);bar.add(draw);
            draw.setToolTipText("Freeze and draw on a line or grid; right button erases grid cells. Turn off to restore live interpretation.");
            draw.addActionListener(e->act("atlas-draw-mode",()->{if(draw.isSelected())beginEdit();else{endEdit();KeflexAtlas.this.refresh();}}));
            params.addActionListener(e->editParameters());
            add(bar,BorderLayout.NORTH);add(plot,BorderLayout.CENTER);caption.setBorder(Theme.inset(5));caption.setForeground(Theme.MUTED);add(caption,BorderLayout.SOUTH);
            sourceButton.addActionListener(e->{
                JPopupMenu m=new JPopupMenu();
                for(int k=0;k<3;k++){final int b=k;JMenuItem item=new JMenuItem("Specimen "+(char)('A'+k));item.addActionListener(a->act("atlas-route",()->route(this,null,false,b)));m.add(item);}
                JMenu live=new JMenu("Live lens output"),delay=new JMenu("Clocked output / previous step");
                for(Pane other:List.copyOf(panes)){
                    String label=other.id+" · "+other.lens;
                    if(!cycle(this,other)){JMenuItem item=new JMenuItem(label);item.addActionListener(a->act("atlas-route",()->route(this,other,false,bank)));live.add(item);}
                    JMenuItem item=new JMenuItem(label+(other==this?" (self)":""));item.addActionListener(a->act("atlas-delay-route",()->route(this,other,true,bank)));delay.add(item);
                }m.add(live);m.add(delay);m.show(sourceButton,0,sourceButton.getHeight());
            });
            out.addActionListener(e->{
                JPopupMenu m=new JPopupMenu();
                for(AtlasMaterial.Encoding en:AtlasMaterial.Encoding.values()){
                    JCheckBoxMenuItem item=new JCheckBoxMenuItem(en.toString(),encoding==en);
                    item.setEnabled(plot.view!=null&&AtlasMaterial.supports(plot.view,en));
                    item.addActionListener(a->act("atlas-encoding",()->{encoding=en;KeflexAtlas.this.refresh();}));m.add(item);
                }
                m.addSeparator();JMenuItem use=new JMenuItem("Use as shared specimen");use.addActionListener(a->act("atlas-promote",()->{
                    if(plot.view==null)throw new IllegalStateException("No output");
                    install(AtlasMaterial.encode(plot.view,encoding),"Lens "+id+" output");
                }));m.add(use);
                JMenuItem save=new JMenuItem("Export new .bin");save.addActionListener(a->export(this));m.add(save);m.show(out,0,out.getHeight());
            });
            pin.addActionListener(e->act("atlas-pin",()->{
                if(pin.isSelected()){
                    endEdit();
                    try{pinnedBytes=input(this);pinnedOffset=drawOffset(this,pinnedBytes);pinnedCount=drawCount(this);pinnedText=drawText(this);pinned=true;}
                    catch(RuntimeException ex){pin.setSelected(false);throw ex;}
                }else{pinned=false;pinnedBytes=null;}
                refresh();KeflexAtlas.this.refresh();
            }));
            plot.addMouseListener(new MouseAdapter(){@Override public void mousePressed(MouseEvent e){if(group!=null)select(group);UsageTelemetry.nativeInput(frame);}});
            plot.addMouseWheelListener(e->UsageTelemetry.nativeInput(frame));
            MouseAdapter painter=new MouseAdapter(){
                boolean stroke,erase;
                @Override public void mousePressed(MouseEvent e){if(!editing)return;stroke=SwingUtilities.isLeftMouseButton(e)||SwingUtilities.isRightMouseButton(e);erase=SwingUtilities.isRightMouseButton(e);previousIndex=-1;if(stroke)paintValue(e.getPoint(),erase);}
                @Override public void mouseDragged(MouseEvent e){if(stroke&&editing)paintValue(e.getPoint(),erase);}
                @Override public void mouseReleased(MouseEvent e){if(stroke){stroke=false;previousIndex=-1;act("atlas-draw-stroke",KeflexAtlas.this::refresh);}}
            };plot.addMouseListener(painter);plot.addMouseMotionListener(painter);
        }
        void beginEdit(){
            var v=plot.view;
            if(v==null||v.kind()!=KeflexLenses.Kind.LINE&&v.kind()!=KeflexLenses.Kind.GRID){draw.setSelected(false);status.setText("Drawing is available for line and scalar grid lenses.");return;}
            brushLow=Plot.min(v.y());brushHigh=Plot.max(v.y());
            if(brushLow==brushHigh){if(brushLow==0)brushHigh=1;else if(brushLow>0)brushLow=0;else brushHigh=0;}
            editing=true;pinned=false;pin.setSelected(false);pinnedBytes=null;previousIndex=-1;
            plot.view=new KeflexLenses.View(v.kind(),v.y().clone(),v.x().clone(),v.columns(),v.parents().clone(),"Hand-edited output");
            plot.editLow=brushLow;plot.editHigh=brushHigh;plot.editing=true;
            caption.setText("✎ Edited material · turn Draw off to reconnect");caption.setForeground(new Color(244,186,116));sourceButton.setText("Edited ▾");plot.repaint();
        }
        void endEdit(){
            editing=false;draw.setSelected(false);plot.editing=false;caption.setForeground(Theme.MUTED);previousIndex=-1;
        }
        void paintValue(Point point,boolean erase){
            var v=plot.view;if(v==null)return;
            boolean grid=v.kind()==KeflexLenses.Kind.GRID;
            int left=grid?12:48,top=grid?12:18,w=Math.max(1,plot.getWidth()-left-(grid?12:14)),h=Math.max(1,plot.getHeight()-top-(grid?24:30));
            int idx;double value;
            if(grid){
                int cols=v.columns(),rows=(v.y().length+cols-1)/cols;
                int col=Math.max(0,Math.min(cols-1,(point.x-left)*cols/w)),row=Math.max(0,Math.min(rows-1,(point.y-top)*rows/h));
                idx=row*cols+col;if(idx>=v.y().length)return;value=erase?brushLow:brushHigh;
                AtlasDrawing.grid(v.y(),cols,previousIndex<0?idx:previousIndex,idx,value);
            }else{
                idx=Math.max(0,Math.min(v.y().length-1,(int)Math.round((point.x-left)*(v.y().length-1)/(double)w)));
                value=AtlasDrawing.value(brushLow,brushHigh,1-(point.y-top)/(double)h);
                AtlasDrawing.stroke(v.y(),previousIndex<0?idx:previousIndex,previousIndex<0?value:previousValue,idx,value);
            }
            previousIndex=idx;previousValue=value;plot.repaint();
        }
        void editParameters(){
            JCheckBox ownOffset=new JCheckBox("Independent byte offset",localOffset>=0),ownCount=new JCheckBox("Independent draw count",localCount!=0),ownText=new JCheckBox("Independent text input",localText!=null);
            JSpinner at=new JSpinner(new SpinnerNumberModel(localOffset<0?offset.getValue():localOffset,0,Integer.MAX_VALUE,1));
            JSpinner n=new JSpinner(new SpinnerNumberModel(drawCount(this),16,512,16));
            JTextField t=new JTextField(drawText(this),20);
            JPanel body=new JPanel(new GridLayout(0,1,4,4));body.add(ownOffset);body.add(at);body.add(ownCount);body.add(n);body.add(ownText);body.add(t);
            if(JOptionPane.showConfirmDialog(frame,body,"Lens "+id+" parameters",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
            act("atlas-parameters",()->{localOffset=ownOffset.isSelected()?(int)at.getValue():-1;localCount=ownCount.isSelected()?(int)n.getValue():0;localText=ownText.isSelected()?t.getText():null;
                endEdit();pinned=false;pin.setSelected(false);pinnedBytes=null;KeflexAtlas.this.refresh();});
        }
        void refresh(){
            try{
                byte[] bytes=pinned?pinnedBytes:input(this);int at=pinned?pinnedOffset:drawOffset(this,bytes);
                plot.view=KeflexLenses.evaluate(lens,bytes,at,pinned?pinnedCount:drawCount(this),pinned?pinnedText:drawText(this));
                caption.setText((pinned?"Pinned · ":"")+plot.view.note());caption.setToolTipText(caption.getText());
                sourceButton.setText(pinned?"Pinned":source==null?"Specimen "+(char)('A'+bank)+" ▾":(delayed?"◷ ":"")+ "Lens "+source.id+" ▾");
                sourceButton.setForeground(delayed&&!pinned?new Color(244,186,116):Theme.TEXT);
            }catch(RuntimeException e){plot.view=null;caption.setText("Input unavailable or invalid");UsageTelemetry.reportFailure(frame,"render",e);}
            plot.repaint();
        }
    }
    private static final class Plot extends JPanel{
        KeflexLenses.View view;Point hover;double zoom=1;boolean editing;double editLow,editHigh;
        static final Color DEEP=new Color(9,15,25),TEAL=new Color(98,225,199),PURPLE=new Color(176,148,250),GOLD=new Color(244,186,116);
        Plot(){
            setBackground(DEEP);setPreferredSize(new Dimension(250,180));setToolTipText("Hover to inspect; wheel zooms geometric views; double-click resets zoom.");
            MouseAdapter m=new MouseAdapter(){
                public void mouseMoved(MouseEvent e){hover=e.getPoint();repaint();}
                public void mouseExited(MouseEvent e){hover=null;repaint();}
                public void mouseClicked(MouseEvent e){if(e.getClickCount()==2){zoom=1;repaint();}}
                public void mouseWheelMoved(MouseWheelEvent e){zoom=Math.max(1,Math.min(12,zoom*Math.pow(1.15,-e.getPreciseWheelRotation())));repaint();}
            };addMouseListener(m);addMouseMotionListener(m);addMouseWheelListener(m);
        }
        private static double min(double[] a){double v=Double.POSITIVE_INFINITY;for(double d:a)v=Math.min(v,d);return v;}
        private static double max(double[] a){double v=Double.NEGATIVE_INFINITY;for(double d:a)v=Math.max(v,d);return v;}
        private static double unit(double v,double lo,double hi){if(hi==lo)return .5;double range=hi/2-lo/2;return range==0?(v-lo)/(hi-lo):(v/2-lo/2)/range;}
        private static String fmt(double v){return String.format(Locale.ROOT,"%.4g",v);}
        private static Color blend(Color a,Color b,double t){t=Math.max(0,Math.min(1,t));return new Color((int)(a.getRed()+(b.getRed()-a.getRed())*t),(int)(a.getGreen()+(b.getGreen()-a.getGreen())*t),(int)(a.getBlue()+(b.getBlue()-a.getBlue())*t));}
        private void tip(Graphics2D g,String text){
            if(hover==null)return;int width=g.getFontMetrics().stringWidth(text)+16,tx=Math.max(2,Math.min(getWidth()-width-2,hover.x+10)),ty=Math.max(20,Math.min(getHeight()-4,hover.y-9));
            g.setColor(new Color(23,36,52,240));g.fillRoundRect(tx,ty-18,width,22,9,9);g.setColor(TEAL);g.drawRoundRect(tx,ty-18,width,22,9,9);g.setColor(Theme.TEXT);g.drawString(text,tx+8,ty-3);
        }
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);if(view==null||view.y().length==0)return;
            Graphics2D g=(Graphics2D)graphics.create();try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,11));
                g.setPaint(new GradientPaint(0,0,new Color(18,27,43),Math.max(1,getWidth()),Math.max(1,getHeight()),DEEP));g.fillRect(0,0,getWidth(),getHeight());
                int left=48,top=18,w=Math.max(1,getWidth()-left-14),h=Math.max(1,getHeight()-top-30);
                double[] a=view.y(),x=view.x();double lo=editing?editLow:min(a),hi=editing?editHigh:max(a);
                if(view.kind()==KeflexLenses.Kind.GRID||view.kind()==KeflexLenses.Kind.COLOR){
                    left=12;top=12;w=Math.max(1,getWidth()-24);h=Math.max(1,getHeight()-36);
                    int cols=view.columns(),rows=(a.length+cols-1)/cols;
                    java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(cols,rows,java.awt.image.BufferedImage.TYPE_INT_RGB);
                    for(int i=0;i<a.length;i++){
                        Color c;if(view.kind()==KeflexLenses.Kind.COLOR)c=new Color((int)a[i]);
                        else{double u=hi==lo?(hi==0?0:1):unit(a[i],lo,hi);c=u<.55?blend(DEEP,PURPLE,u/.55):blend(PURPLE,TEAL,(u-.55)/.45);}
                        image.setRGB(i%cols,i/cols,c.getRGB());
                    }
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);g.drawImage(image,left,top,w,h,null);
                    g.setColor(Theme.MUTED);g.drawString(cols+" × "+rows+"  |  "+fmt(lo)+" … "+fmt(hi),left,top+h+17);
                    if(hover!=null&&hover.x>=left&&hover.x<left+w&&hover.y>=top&&hover.y<top+h){int c=(hover.x-left)*cols/w,r=(hover.y-top)*rows/h,i=r*cols+c;if(i<a.length)tip(g,"["+r+", "+c+"] "+(view.kind()==KeflexLenses.Kind.COLOR?String.format("#%06X",(int)a[i]):fmt(a[i])));}
                    return;
                }
                boolean bars=view.kind()==KeflexLenses.Kind.BARS,xy=x.length>0;double bottom=bars?0:lo,ceiling=bars?Math.max(1,hi):hi;
                for(int i=0;i<=4;i++){int y=top+i*h/4;g.setColor(new Color(54,69,87,120));g.drawLine(left,y,left+w,y);
                    if(!xy){g.setColor(Theme.MUTED);String s=fmt(ceiling*(1-i/4.0)+bottom*(i/4.0));g.drawString(s,Math.max(2,left-6-g.getFontMetrics().stringWidth(s)),y+4);}}
                g.setColor(Theme.MUTED);g.drawString(xy?"x: "+fmt(min(x))+" … "+fmt(max(x))+"   y: "+fmt(lo)+" … "+fmt(hi):"0  …  "+(a.length-1),left,top+h+16);
                if(bars){
                    g.setPaint(new GradientPaint(0,top,TEAL,0,top+h,new Color(44,83,121)));
                    for(int i=0;i<a.length;i++){int x0=left+i*w/a.length,v=(int)(h*a[i]/ceiling);if(v>0)g.fillRoundRect(x0,top+h-v,Math.max(1,w/a.length-1),v,3,3);}
                    if(hover!=null&&hover.x>=left&&hover.x<left+w){int i=Math.min(a.length-1,(hover.x-left)*a.length/w);tip(g,"["+i+"] "+fmt(a[i]));}return;
                }
                int[] px=new int[a.length],py=new int[a.length];double xl=xy?min(x):0,xh=xy?max(x):Math.max(1,a.length-1);
                double scale=xy?Math.min(w/Math.max(1e-12,xh-xl),h/Math.max(1e-12,hi-lo))*.92*zoom:1;
                for(int i=0;i<a.length;i++){px[i]=xy?left+w/2+(int)((x[i]-(xl+xh)/2)*scale):left+(int)(w*unit(i,xl,xh));py[i]=xy?top+h/2-(int)((a[i]-(lo+hi)/2)*scale):top+(int)(h*(1-unit(a[i],lo,hi)));}
                Shape clip=g.getClip();g.clipRect(left,top,w+1,h+1);
                if(view.kind()==KeflexLenses.Kind.TREE){
                    for(int i=0;i<a.length;i++){int p=view.parents()[i];if(p>=0){g.setColor(new Color(123,103,225,35));g.setStroke(new BasicStroke(9,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.drawLine(px[p],py[p],px[i],py[i]);g.setColor(blend(PURPLE,TEAL,i/(double)Math.max(1,a.length-1)));g.setStroke(new BasicStroke(2.4f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.drawLine(px[p],py[p],px[i],py[i]);}}
                }else if(view.kind()==KeflexLenses.Kind.LINE){
                    Path2D area=new Path2D.Double();area.moveTo(px[0],top+h);for(int i=0;i<a.length;i++)area.lineTo(px[i],py[i]);area.lineTo(px[a.length-1],top+h);area.closePath();
                    g.setPaint(new GradientPaint(0,top,new Color(98,225,199,85),0,top+h,new Color(98,225,199,0)));g.fill(area);
                    g.setColor(TEAL);g.setStroke(new BasicStroke(1.6f));g.drawPolyline(px,py,a.length);
                }else if(view.kind()==KeflexLenses.Kind.PATH){
                    for(int i=1;i<a.length;i++){Color c=blend(PURPLE,TEAL,i/(double)a.length);g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),38));g.setStroke(new BasicStroke(6));g.drawLine(px[i-1],py[i-1],px[i],py[i]);g.setColor(c);g.setStroke(new BasicStroke(1.6f));g.drawLine(px[i-1],py[i-1],px[i],py[i]);}
                }
                if(view.kind()!=KeflexLenses.Kind.LINE)for(int i=0;i<a.length;i++){Color c=blend(PURPLE,TEAL,i/(double)Math.max(1,a.length-1));g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),45));g.fillOval(px[i]-6,py[i]-6,12,12);g.setColor(c);g.fillOval(px[i]-2,py[i]-2,5,5);}
                if(view.kind()==KeflexLenses.Kind.PATH){g.setColor(GOLD);g.fillOval(px[0]-4,py[0]-4,8,8);}g.setClip(clip);
                if(hover!=null&&hover.x>=left&&hover.x<=left+w&&hover.y>=top&&hover.y<=top+h){
                    int best=0;double d=Double.POSITIVE_INFINITY;for(int i=0;i<a.length;i++){double dd=xy?Math.hypot(hover.x-px[i],hover.y-py[i]):Math.abs(hover.x-px[i]);if(dd<d){d=dd;best=i;}}
                    if(px[best]>=left&&px[best]<=left+w&&py[best]>=top&&py[best]<=top+h){g.setColor(new Color(160,185,202,120));g.drawLine(px[best],top,px[best],top+h);g.drawLine(left,py[best],left+w,py[best]);g.setColor(GOLD);g.fillOval(px[best]-4,py[best]-4,8,8);tip(g,"["+best+"] "+(xy?fmt(x[best])+", ":"")+fmt(a[best]));}
                }
            }finally{g.dispose();}
        }
    }
}
