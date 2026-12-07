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

/** An Overtone-inspired multi-view workspace, with independently pinned lenses. */
public final class KeflexAtlas extends JPanel {
    private static final int MAX_BYTES=4*1024*1024,MAX_PANES=24;
    private final JFrame frame;
    private final JPanel workspace=new JPanel(new BorderLayout());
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
    private boolean changing,loading;
    private enum Side { TAB, LEFT, RIGHT, ABOVE, BELOW }
    public static void main(String[] args){SwingUtilities.invokeLater(KeflexAtlas::show);}
    public static void show(){
        Theme.install();JFrame f=new JFrame("Keflex Atlas");f.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        KeflexAtlas atlas=new KeflexAtlas(f);f.setContentPane(atlas);
        Theme.frame(f,"Keflex Atlas","One specimen. Many interpretations. Drag tabs to dock; pin a lens to compare.");
        f.setSize(1140,780);f.setMinimumSize(new Dimension(650,480));f.setLocationByPlatform(true);f.setVisible(true);
    }
    private KeflexAtlas(JFrame f){
        super(new BorderLayout(8,8));frame=f;
        JPanel top=new JPanel(new GridLayout(0,1));JPanel source=Theme.row(),controls=Theme.row();
        source.add(Theme.action("Open file",this::open));source.add(Theme.action("Sample",()->install(FileCreature.sample(),"Built-in specimen")));
        source.add(Theme.action("Rewind original",()->{material=original;setOffset(Math.min(offset.getValue(),material.length-1));refresh();}));
        source.add(new JLabel("Offset"));offset.setPreferredSize(new Dimension(155,26));source.add(offset);
        source.add(new JLabel("Draws"));source.add(count);
        controls.add(text);controls.add(Theme.action("Ingest",()->act("ingest",()->{
            material=KeflexBits.ingest(material,NativeKeflex.strand(text.getText()),offset.getValue());setOffset(offset.getValue());refresh();
        })));
        controls.add(Theme.action("Refresh",this::refresh));controls.add(catalogue);
        controls.add(Theme.action("Add lens",()->addLens(Side.TAB)));controls.add(Theme.action("Split right",()->addLens(Side.RIGHT)));
        controls.add(Theme.action("Split below",()->addLens(Side.BELOW)));
        top.add(source);top.add(controls);add(top,BorderLayout.NORTH);add(workspace,BorderLayout.CENTER);add(status,BorderLayout.SOUTH);
        setOffset(0);
        place(newPane(KeflexLenses.Lens.PLANES),null,Side.TAB);
        place(newPane(KeflexLenses.Lens.TURTLE),active,Side.RIGHT);
        place(newPane(KeflexLenses.Lens.VECTOR),active,Side.BELOW);
        place(newPane(KeflexLenses.Lens.ANATOMY),groups.get(0),Side.BELOW);
        offset.addChangeListener(e->{if(!changing&&!offset.getValueIsAdjusting())refresh();});
        count.addChangeListener(e->refresh());text.addActionListener(e->refresh());refresh();
    }
    private void act(String op,Runnable r){
        long start=System.nanoTime();boolean ok=false;
        try{r.run();ok=true;}catch(RuntimeException e){UsageTelemetry.reportFailure(frame,op,e);status.setText("Operation failed: "+e.getClass().getSimpleName());}
        finally{UsageTelemetry.nativeOperation(frame,op,false,ok,(System.nanoTime()-start)/1000000);}
    }
    private void setOffset(int value){changing=true;try{offset.setMaximum(material.length-1);offset.setValue(Math.max(0,Math.min(value,material.length-1)));}finally{changing=false;}}
    private void install(byte[] bytes,String label){original=bytes;material=bytes;name=label;setOffset(0);refresh();}
    private void open(){
        if(loading)return;JFileChooser chooser=new JFileChooser();if(chooser.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return;
        Path path=chooser.getSelectedFile().toPath();loading=true;status.setText("Reading specimen…");long start=System.nanoTime();
        new SwingWorker<byte[],Void>(){
            protected byte[] doInBackground()throws Exception{
                try(var in=Files.newInputStream(path)){byte[] bytes=in.readNBytes(MAX_BYTES+1);if(bytes.length==0||bytes.length>MAX_BYTES)throw new java.io.IOException("Choose a nonempty file up to 4 MiB");return bytes;}
            }
            protected void done(){loading=false;if(!frame.isDisplayable())return;boolean ok=false;
                try{install(get(),path.getFileName().toString());ok=true;}catch(Exception e){UsageTelemetry.reportBackgroundFailure(frame,"load",e);status.setText("Could not read specimen (limit 4 MiB).");}
                finally{UsageTelemetry.nativeOperation(frame,"load",true,ok,(System.nanoTime()-start)/1000000);}
            }
        }.execute();
    }
    private void refresh(){
        status.setText(name+"  |  "+material.length+" bytes  |  offset "+offset.getValue()+"  |  "+KeflexLenses.Lens.values().length+" lenses");
        for(Pane p:List.copyOf(panes))if(!p.pinned)p.refresh();
    }
    private Pane newPane(KeflexLenses.Lens lens){Pane p=new Pane(lens);panes.add(p);return p;}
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
            split.setBorder(null);split.setContinuousLayout(true);split.setResizeWeight(.5);split.setMinimumSize(new Dimension(0,0));
            replace(parent,first,split);split.setLeftComponent(before?fresh:target);split.setRightComponent(before?target:fresh);
            SwingUtilities.invokeLater(()->{if(split.getParent()!=null)split.setDividerLocation(.5);});target=fresh;
        }
        target.insert(pane);select(target);pane.refresh();workspace.revalidate();workspace.repaint();
    }
    private void close(Pane p){Group g=p.group;if(g!=null){g.remove(p);p.group=null;removeEmpty(g);}panes.remove(p);if(active!=null)select(active);workspace.revalidate();workspace.repaint();}
    private final class Group extends JTabbedPane{
        Group(){super(TOP,SCROLL_TAB_LAYOUT);groups.add(this);setMinimumSize(new Dimension(90,70));addChangeListener(e->select(this));}
        void insert(Pane p){
            addTab(p.lens.toString(),p);p.group=this;int index=indexOfComponent(p);JPanel tab=new JPanel(new FlowLayout(FlowLayout.LEFT,3,0));tab.setOpaque(false);
            JLabel grip=new JLabel(p.lens.toString());grip.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            MouseAdapter drag=new MouseAdapter(){Point start;
                @Override public void mousePressed(MouseEvent e){if(!SwingUtilities.isLeftMouseButton(e))return;start=e.getLocationOnScreen();select(Group.this);setSelectedComponent(p);}
                @Override public void mouseReleased(MouseEvent e){if(start==null)return;Point end=e.getLocationOnScreen();double distance=start.distance(end);start=null;if(distance<8)return;
                    for(Group g:List.copyOf(groups)){if(!g.isShowing())continue;Point local=new Point(end);SwingUtilities.convertPointFromScreen(local,g);if(!g.contains(local))continue;
                        double x=local.x/(double)Math.max(1,g.getWidth()),y=local.y/(double)Math.max(1,g.getHeight());
                        Side side=x<.23?Side.LEFT:x>.77?Side.RIGHT:y<.22?Side.ABOVE:y>.78?Side.BELOW:Side.TAB;
                        act("atlas-dock",()->place(p,g,side));break;}
                }};
            grip.addMouseListener(drag);tab.add(grip);JButton x=new JButton("×");x.setMargin(new Insets(0,4,0,4));x.addActionListener(e->act("atlas-close",()->close(p)));tab.add(x);
            setTabComponentAt(index,tab);setSelectedComponent(p);
        }
    }
    private final class Pane extends JPanel{
        final KeflexLenses.Lens lens;final Plot plot=new Plot();final JLabel caption=new JLabel();Group group;
        boolean pinned;byte[] pinnedBytes;int pinnedOffset,pinnedCount;String pinnedText;
        Pane(KeflexLenses.Lens lens){
            super(new BorderLayout(4,4));this.lens=lens;setMinimumSize(new Dimension(90,60));
            JPanel bar=Theme.row();JToggleButton pin=new JToggleButton("Pin specimen");bar.add(pin);bar.add(caption);add(bar,BorderLayout.NORTH);add(plot,BorderLayout.CENTER);
            pin.addActionListener(e->act("atlas-pin",()->{
                pinned=pin.isSelected();if(pinned){pinnedBytes=material;pinnedOffset=offset.getValue();pinnedCount=(int)count.getValue();pinnedText=text.getText();}else pinnedBytes=null;refresh();
            }));
            plot.addMouseListener(new MouseAdapter(){@Override public void mousePressed(MouseEvent e){if(group!=null)select(group);UsageTelemetry.nativeInput(frame);}});
        }
        void refresh(){
            try{plot.view=KeflexLenses.evaluate(lens,pinned?pinnedBytes:material,pinned?pinnedOffset:offset.getValue(),pinned?pinnedCount:(int)count.getValue(),pinned?pinnedText:text.getText());
                caption.setText((pinned?"Pinned · ":"")+plot.view.note());caption.setToolTipText(caption.getText());}
            catch(RuntimeException e){plot.view=null;caption.setText("Invalid interpretation");UsageTelemetry.reportFailure(frame,"render",e);}
            plot.repaint();
        }
    }
    private static final class Plot extends JPanel{
        KeflexLenses.View view;
        Plot(){setBackground(Theme.FIELD);setPreferredSize(new Dimension(220,150));}
        private static double min(double[] a){double v=Double.POSITIVE_INFINITY;for(double d:a)v=Math.min(v,d);return v;}
        private static double max(double[] a){double v=Double.NEGATIVE_INFINITY;for(double d:a)v=Math.max(v,d);return v;}
        private static double unit(double v,double lo,double hi){return hi==lo?.5:(v-lo)/(hi-lo);}
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);if(view==null||view.y().length==0)return;
            Graphics2D g=(Graphics2D)graphics.create();try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int left=12,top=12,w=Math.max(1,getWidth()-24),h=Math.max(1,getHeight()-24);
                double[] a=view.y(),x=view.x();double lo=min(a),hi=max(a);
                if(view.kind()==KeflexLenses.Kind.GRID||view.kind()==KeflexLenses.Kind.COLOR){
                    int cols=view.columns(),rows=(a.length+cols-1)/cols;
                    for(int i=0;i<a.length;i++){int col=i%cols,row=i/cols;
                        if(view.kind()==KeflexLenses.Kind.COLOR)g.setColor(new Color((int)a[i]));else{double u=unit(a[i],Math.min(0,lo),hi==0?1:hi);g.setColor(Color.getHSBColor((float)(.71-.29*u),.65f,(float)(.12+.87*u)));}
                        int x0=left+col*w/cols,y0=top+row*h/rows;
                        g.fillRect(x0,y0,Math.max(1,left+(col+1)*w/cols-x0),Math.max(1,top+(row+1)*h/rows-y0));
                    }return;
                }
                g.setColor(Theme.BORDER);for(int i=0;i<=4;i++){int y=top+i*h/4;g.drawLine(left,y,left+w,y);}
                if(view.kind()==KeflexLenses.Kind.BARS){
                    double ceiling=Math.max(1,hi);g.setColor(Theme.ACCENT);for(int i=0;i<a.length;i++){int x0=left+i*w/a.length,v=(int)(h*a[i]/ceiling);g.fillRect(x0,top+h-v,Math.max(1,w/a.length-1),v);}return;
                }
                int[] px=new int[a.length],py=new int[a.length];double xl=x.length==0?0:min(x),xh=x.length==0?Math.max(1,a.length-1):max(x);
                for(int i=0;i<a.length;i++){px[i]=left+(int)(w*unit(x.length==0?i:x[i],xl,xh));py[i]=top+(int)(h*(1-unit(a[i],lo,hi)));}
                if(view.kind()==KeflexLenses.Kind.TREE){
                    g.setColor(Theme.VIOLET);g.setStroke(new BasicStroke(2));for(int i=0;i<a.length;i++){int parent=view.parents()[i];if(parent>=0)g.drawLine(px[parent],py[parent],px[i],py[i]);}
                }else if(view.kind()!=KeflexLenses.Kind.POINTS){g.setColor(Theme.ACCENT);g.setStroke(new BasicStroke(1.5f));g.drawPolyline(px,py,a.length);}
                if(view.kind()!=KeflexLenses.Kind.LINE){g.setColor(Theme.VIOLET);for(int i=0;i<a.length;i++)g.fillOval(px[i]-2,py[i]-2,5,5);}
            }finally{g.dispose();}
        }
    }
}
