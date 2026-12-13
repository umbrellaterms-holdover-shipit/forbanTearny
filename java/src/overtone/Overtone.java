package overtone;

import javax.swing.*;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class Overtone extends JPanel {
    static final Color BG=new Color(0x080B17), PANEL=new Color(0x12182A), INK=new Color(0xDAE3F7), MUTED=new Color(0x8997B4), EDGE=new Color(0x303954), ACTIVE=new Color(0x9464E8);
    final AudioSources sources=new AudioSources();
    final List<ProcessorPane> panes=new ArrayList<>();
    final List<Group> groups=new ArrayList<>();
    final Timer timer=new Timer(33,e->tick());
    final JPanel workspace=new JPanel(new BorderLayout()){
        @Override protected void paintChildren(Graphics graphics){super.paintChildren(graphics);if(preview==null)return;Graphics2D g=(Graphics2D)graphics.create();Rectangle r=preview.bounds;g.setColor(new Color(148,100,232,65));g.fill(r);g.setColor(ACTIVE);g.setStroke(new BasicStroke(2));g.drawRect(r.x+1,r.y+1,Math.max(0,r.width-3),Math.max(0,r.height-3));g.dispose();}
    };
    ProcessorPane active;
    JComponent root;
    Drop preview;
    int nextId=1;
    final JLabel workspaceStatus=new JLabel("Workspace: loading…");
    WorkspaceState.Autosave autosave;
    boolean layoutRecovered;
    void workspaceStatus(String message){workspaceStatus.setText(message);workspaceStatus.setToolTipText(WorkspaceState.path().toString());}
    enum Side { LEFT, RIGHT, ABOVE, BELOW, CENTER }
    enum Kind { AMPLITUDE, SIDEWINDER, MIXER, AMPLIFIER, XY_TRAJECTORY, HARMONIC_BALANCE, SPECTROGRAM }
    record Drop(Group group,Side side,int index,Rectangle bounds){}
    Overtone(){
        super(new BorderLayout());setBackground(BG);workspace.setBackground(BG);
        JPanel toolbar=new JPanel(new BorderLayout());toolbar.setBackground(PANEL);toolbar.setBorder(BorderFactory.createEmptyBorder(10,15,10,15));
        JLabel title=new JLabel("Overtone", new Chrome.WaveIcon(), SwingConstants.LEFT);title.setFont(new Font("Segoe UI",Font.PLAIN,24));title.setForeground(INK);JPanel identity=new JPanel(new BorderLayout(0,2));identity.setOpaque(false);identity.add(title,BorderLayout.NORTH);workspaceStatus.setForeground(MUTED);workspaceStatus.setFont(new Font("Dialog",Font.PLAIN,11));identity.add(workspaceStatus,BorderLayout.SOUTH);toolbar.add(identity,BorderLayout.WEST);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));actions.setOpaque(false);
        JButton add=button("+ Processor");add.addActionListener(e->{JPopupMenu menu=new JPopupMenu();item(menu,"Amplitude graph",()->addProcessor(Side.CENTER));item(menu,"Sidewinder",()->addProcessor(Side.CENTER,Kind.SIDEWINDER));item(menu,"Mixer",()->addProcessor(Side.CENTER,Kind.MIXER));item(menu,"Amplifier",()->addProcessor(Side.CENTER,Kind.AMPLIFIER));item(menu,"XY Trajectory",()->addProcessor(Side.CENTER,Kind.XY_TRAJECTORY));item(menu,"Harmonic Balance",()->addProcessor(Side.CENTER,Kind.HARMONIC_BALANCE));item(menu,"Spectrogram",()->addProcessor(Side.CENTER,Kind.SPECTROGRAM));menu.show(add,0,add.getHeight());});
        JLabel tile=new JLabel("⠿  Amplitude graph");tile.setForeground(INK);tile.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EDGE),BorderFactory.createEmptyBorder(6,10,6,10)));tile.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));tile.setToolTipText("Drag into the workspace, or click to add a tab");bindDrag(tile,null);
        JLabel seeker=new JLabel("⠿  Sidewinder");seeker.setForeground(INK);seeker.setBorder(tile.getBorder());seeker.setCursor(tile.getCursor());seeker.setToolTipText(tile.getToolTipText());bindDrag(seeker,null,Kind.SIDEWINDER);
        JLabel mixTile=new JLabel("⠿  Mixer");mixTile.setForeground(INK);mixTile.setBorder(tile.getBorder());mixTile.setCursor(tile.getCursor());mixTile.setToolTipText(tile.getToolTipText());bindDrag(mixTile,null,Kind.MIXER);
        JLabel ampTile=new JLabel("⠿  Amplifier");ampTile.setForeground(INK);ampTile.setBorder(tile.getBorder());ampTile.setCursor(tile.getCursor());ampTile.setToolTipText(tile.getToolTipText());bindDrag(ampTile,null,Kind.AMPLIFIER);
        actions.add(add);actions.add(tile);actions.add(seeker);actions.add(mixTile);actions.add(ampTile);toolbar.add(actions,BorderLayout.EAST);add(toolbar,BorderLayout.NORTH);add(workspace,BorderLayout.CENTER);
        addProcessor(Side.CENTER);timer.start();
    }
    static JButton button(String text){JButton b=new JButton(text);b.setForeground(INK);b.setBackground(PANEL);b.setFocusPainted(false);b.setContentAreaFilled(false);b.setOpaque(true);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EDGE),BorderFactory.createEmptyBorder(6,10,6,10)));return b;}
    static void item(JPopupMenu menu,String text,Runnable action){JMenuItem i=new JMenuItem(text);i.addActionListener(e->action.run());menu.add(i);}
    void usage(String operation){if(SwingUtilities.getWindowAncestor(this) instanceof JFrame frame)shared.UsageTelemetry.nativeOperation(frame,operation,false,true,0);if(autosave!=null&&!mutating)autosave.changed();}
    void tick(){sources.refresh();for(ProcessorPane p:panes)if(p.isShowing()||p.seeker!=null||p.spectrogram!=null)p.refresh();}
    void select(ProcessorPane p){active=p;if(p!=null&&p.group!=null&&p.group.getSelectedComponent()!=p)p.group.setSelectedComponent(p);for(Group g:groups)g.setBorder(BorderFactory.createLineBorder(p!=null&&g==p.group?ACTIVE:EDGE));}
    final class Group extends JTabbedPane {
        Group(){super(TOP,SCROLL_TAB_LAYOUT);setUI(new Chrome.Tabs());setBackground(PANEL);setForeground(INK);setMinimumSize(new Dimension(100,90));groups.add(this);addChangeListener(e->{if(!mutating&&getSelectedComponent() instanceof ProcessorPane p)select(p);});}
        void insert(ProcessorPane p,int i){i=Math.max(0,Math.min(i,getTabCount()));insertTab(p.name,null,p,null,i);p.group=this;JPanel head=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));head.setOpaque(false);JLabel grip=new JLabel(p.name);grip.setForeground(INK);grip.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));grip.setToolTipText("Drag to move, reorder or split");bindDrag(grip,p);bindDrag(head,p);JButton x=button("×");x.setOpaque(false);x.setBorder(BorderFactory.createEmptyBorder(1,4,1,4));x.addActionListener(e->close(p));head.add(grip);head.add(x);setTabComponentAt(i,head);setSelectedComponent(p);}
    }
    boolean mutating;
    ProcessorPane newProcessor(){return newProcessor(Kind.AMPLITUDE);}
    ProcessorPane newProcessor(Kind kind){ProcessorPane p=new ProcessorPane(nextId++,kind);panes.add(p);usage("overtone-add");return p;}
    ProcessorPane addProcessor(Side side){return addProcessor(side,Kind.AMPLITUDE);}
    ProcessorPane addProcessor(Side side,Kind kind){ProcessorPane p=newProcessor(kind);Group target=active==null?null:active.group;place(p,target,side,target==null?0:target.getTabCount());return p;}
    void setRoot(JComponent node){workspace.removeAll();root=node;if(node!=null)workspace.add(node,BorderLayout.CENTER);else{JLabel empty=new JLabel("Drag a processor here",SwingConstants.CENTER);empty.setForeground(MUTED);workspace.add(empty,BorderLayout.CENTER);}workspace.revalidate();workspace.repaint();}
    void install(Container parent,boolean first,JComponent node){if(parent instanceof JSplitPane s){if(first)s.setLeftComponent(node);else s.setRightComponent(node);}else setRoot(node);}
    void split(Group target,Group fresh,Side side){Container parent=target.getParent();boolean first=parent instanceof JSplitPane s&&s.getLeftComponent()==target;int old=parent instanceof JSplitPane s?s.getDividerLocation():0;boolean horizontal=side==Side.LEFT||side==Side.RIGHT,before=side==Side.LEFT||side==Side.ABOVE;JSplitPane split=new JSplitPane(horizontal?JSplitPane.HORIZONTAL_SPLIT:JSplitPane.VERTICAL_SPLIT);split.setBorder(null);split.setBackground(BG);split.setDividerSize(7);split.setContinuousLayout(true);split.setResizeWeight(.5);split.setMinimumSize(new Dimension(0,0));split.setUI(new Chrome.Split());install(parent,first,split);split.setLeftComponent(before?fresh:target);split.setRightComponent(before?target:fresh);split.putClientProperty("workspace.ratio",.5);if(parent instanceof JSplitPane s)s.setDividerLocation(old);SwingUtilities.invokeLater(()->{if(split.getParent()!=null){WorkspaceState.restoreDividers(split);if(autosave!=null)autosave.changed();}});}
    void removeEmpty(Group g){if(g.getTabCount()!=0)return;groups.remove(g);Container parent=g.getParent();if(parent instanceof JSplitPane s){JComponent sibling=(JComponent)(s.getLeftComponent()==g?s.getRightComponent():s.getLeftComponent());Container grand=s.getParent();boolean first=grand instanceof JSplitPane sp&&sp.getLeftComponent()==s;int divider=grand instanceof JSplitPane sp?sp.getDividerLocation():0;s.remove(g);s.remove(sibling);install(grand,first,sibling);if(grand instanceof JSplitPane sp)sp.setDividerLocation(divider);}else if(root==g)setRoot(null);}
    void place(ProcessorPane p,Group target,Side side,int index){Group from=p.group;if(from==target&&from!=null&&side!=Side.CENTER&&from.getTabCount()==1)return;mutating=true;try{if(from!=null){int old=from.indexOfComponent(p);if(from==target&&side==Side.CENTER&&old<index)index--;from.remove(p);p.group=null;if(from!=target)removeEmpty(from);}if(target==null){target=new Group();setRoot(target);target.insert(p,0);}else if(side==Side.CENTER){target.insert(p,index);}else{Group fresh=new Group();split(target,fresh,side);fresh.insert(p,0);} }finally{mutating=false;}select(p);workspace.revalidate();workspace.repaint();usage("overtone-dock");}
    void close(ProcessorPane p){mutating=true;try{Group g=p.group;if(g!=null){g.remove(p);p.group=null;removeEmpty(g);}panes.remove(p);p.disposeProcessor();}finally{mutating=false;}if(active==p)select(groups.isEmpty()?null:(ProcessorPane)groups.get(0).getSelectedComponent());workspace.revalidate();workspace.repaint();usage("overtone-close");}
    Drop target(Point screen){if(!workspace.isShowing())return null;Point pt=new Point(screen);SwingUtilities.convertPointFromScreen(pt,workspace);if(!workspace.contains(pt))return null;if(root==null)return new Drop(null,Side.CENTER,0,new Rectangle(0,0,workspace.getWidth(),workspace.getHeight()));for(Group g:groups){if(!g.isShowing())continue;Point local=SwingUtilities.convertPoint(workspace,pt,g);if(!g.contains(local))continue;Rectangle r=SwingUtilities.convertRectangle(g,new Rectangle(0,0,g.getWidth(),g.getHeight()),workspace);int tabs=g.getTabCount(),bar=0;for(int i=0;i<tabs;i++){Rectangle t=g.getBoundsAt(i);bar=Math.max(bar,t.y+t.height);if(t.contains(local)){int index=local.x<t.x+t.width/2?i:i+1;int x=index==i?t.x:t.x+t.width;return new Drop(g,Side.CENTER,index,new Rectangle(r.x+x-2,r.y+t.y,5,t.height));}}
        if(local.y<=bar)return new Drop(g,Side.CENTER,tabs,new Rectangle(r.x,r.y,r.width,Math.max(4,bar)));
        double x=local.x/(double)Math.max(1,g.getWidth()),y=(local.y-bar)/(double)Math.max(1,g.getHeight()-bar);double m=Math.min(Math.min(x,1-x),Math.min(y,1-y));Side side=m>.26?Side.CENTER:m==x?Side.LEFT:m==1-x?Side.RIGHT:m==y?Side.ABOVE:Side.BELOW;
        r.y+=bar;r.height-=bar;switch(side){case LEFT->r.width/=2;case RIGHT->{r.x+=r.width/2;r.width-=r.width/2;}case ABOVE->r.height/=2;case BELOW->{r.y+=r.height/2;r.height-=r.height/2;}default->{r.grow(-8,-8);}}return new Drop(g,side,tabs,r);}return null;}
    void bindDrag(JComponent grip,ProcessorPane p){bindDrag(grip,p,Kind.AMPLITUDE);}
    void bindDrag(JComponent grip,ProcessorPane p,Kind kind){MouseAdapter listener=new MouseAdapter(){Point start;boolean dragging;public void mousePressed(MouseEvent e){if(!SwingUtilities.isLeftMouseButton(e))return;start=e.getLocationOnScreen();dragging=false;if(p!=null)select(p);}public void mouseDragged(MouseEvent e){if(start==null)return;Point now=e.getLocationOnScreen();if(start.distance(now)>7)dragging=true;if(dragging){preview=target(now);workspace.repaint();}}public void mouseReleased(MouseEvent e){if(start==null)return;Drop d=dragging?target(e.getLocationOnScreen()):null;preview=null;workspace.repaint();if(d!=null){if(p==null)place(newProcessor(kind),d.group,d.side,d.index);else place(p,d.group,d.side,d.index);}else if(!dragging&&p==null)addProcessor(Side.CENTER,kind);start=null;dragging=false;}};grip.addMouseListener(listener);grip.addMouseMotionListener(listener);}
    void disposeWorkspace(){timer.stop();for(ProcessorPane p:new ArrayList<>(panes))p.disposeProcessor();sources.close();}
    final class ProcessorPane extends JPanel {
        final String name;final int id;final Kind kind;Group group;final AmplitudeGraph graph;final Sidewinder seeker;final MixerPanel mixer;final AmplifierPanel amplifier;final PitchbenchView pitchbench;final SpectrogramView spectrogram;final JButton sourceButton=button("Source");final JToggleButton fitButton=new JToggleButton("Fit",true);AudioSources.Source source;
        ProcessorPane(int id,Kind kind){super(new BorderLayout());this.id=id;this.kind=kind;graph=kind==Kind.AMPLITUDE?new AmplitudeGraph():null;seeker=kind==Kind.SIDEWINDER?new Sidewinder():null;name=(switch(kind){case AMPLITUDE->"Amplitude ";case SIDEWINDER->"Sidewinder ";case MIXER->"Mixer ";case AMPLIFIER->"Amplifier ";case XY_TRAJECTORY->"XY Trajectory ";case HARMONIC_BALANCE->"Harmonic Balance ";case SPECTROGRAM->"Spectrogram ";})+id;pitchbench=kind==Kind.XY_TRAJECTORY||kind==Kind.HARMONIC_BALANCE?new PitchbenchView(kind==Kind.HARMONIC_BALANCE,Overtone.this::usage):null;spectrogram=kind==Kind.SPECTROGRAM?new SpectrogramView(Overtone.this::usage):null;setBackground(BG);setMinimumSize(new Dimension(0,0));mixer=kind==Kind.MIXER?new MixerPanel(sources,name):null;amplifier=kind==Kind.AMPLIFIER?new AmplifierPanel(sources,name):null;if(mixer!=null){add(mixer,BorderLayout.CENTER);return;}JComponent view=graph!=null?graph:seeker!=null?seeker:pitchbench!=null?pitchbench:spectrogram!=null?spectrogram:amplifier;JPanel bar=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,2));bar.setBackground(PANEL);if(graph!=null){JToggleButton fit=fitButton;Chrome.style(fit);fit.addActionListener(e->{graph.fit=fit.isSelected();graph.repaint();});bar.add(fit);}bar.add(sourceButton);add(bar,BorderLayout.NORTH);add(view,BorderLayout.CENTER);sourceButton.addActionListener(e->{select(this);sourceMenu();});view.addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){select(ProcessorPane.this);}});setSource(sources.defaultMic());}
        void setSource(AudioSources.Source next){if(source==next)return;if(amplifier!=null){if(!amplifier.setInput(next))return;usage("overtone-source");source=next;if(next!=null){sourceButton.setText(shortName(next.name));sourceButton.setToolTipText(next.name);}else{sourceButton.setText("Source");sourceButton.setToolTipText(null);}return;}if(source!=null)source.release();usage("overtone-source");source=next;if(next!=null){next.retain();sourceButton.setText(shortName(next.name));sourceButton.setToolTipText(next.name);}else{sourceButton.setText("Source");sourceButton.setToolTipText(null);}if(graph!=null){graph.source=next;graph.repaint();}else if(seeker!=null)seeker.setSource(next);else if(pitchbench!=null)pitchbench.setSource(next);else if(spectrogram!=null)spectrogram.setSource(next);}
        String shortName(String name){return name.length()>22?name.substring(0,19)+"…":name;}
        void disposeProcessor(){if(mixer!=null)mixer.close();else if(amplifier!=null){amplifier.close();source=null;}else setSource(null);}
        void refresh(){if(amplifier!=null){amplifier.refresh();return;}if(mixer!=null){mixer.refresh();return;}if(seeker!=null){seeker.refresh();return;}if(pitchbench!=null){pitchbench.refresh();return;}if(spectrogram!=null){spectrogram.refresh();return;}if(source!=null&&(source.live||graph.lastFrame!=source.frame||!graph.lastStatus.equals(source.status)))graph.repaint();}
        void sourceMenu(){JPopupMenu menu=new JPopupMenu();for(AudioSources.Source s:sources.available()){if(amplifier!=null&&!AudioSources.canRoute(amplifier.output,s))continue;JRadioButtonMenuItem i=new JRadioButtonMenuItem(s.name,s==source);i.addActionListener(e->setSource(s));menu.add(i);}menu.addSeparator();item(menu,"Open WAV…",()->{JFileChooser chooser=new JFileChooser();chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("WAV audio","wav","wave"));if(chooser.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){File f=chooser.getSelectedFile();setSource(sources.wav(f));}});item(menu,"Open material shelf…",()->ShelfAudio.open(this,sources,s->{if(panes.contains(this))setSource(s);}));item(menu,"Share selected audio as WAV…",()->ShelfAudio.share(this,source));item(menu,"Refresh microphones",()->{sources.discover();sourceMenu();});if(source!=null&&source.live&&!source.derived)item(menu,"Reconnect selected microphone",()->source.restart());menu.show(sourceButton,0,sourceButton.getHeight());}
    }
    private static JFrame window;
    public static void main(String[] args){SwingUtilities.invokeLater(Overtone::openWindow);}
    public static void openWindow(){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(Overtone::openWindow);return;}
        if(window!=null&&window.isDisplayable()){window.setExtendedState(window.getExtendedState()&~Frame.ICONIFIED);window.toFront();return;}
        shared.Theme.install();
        Overtone view=new Overtone();
        JFrame f=new JFrame("Overtone"){
            @Override public void dispose(){
                if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(this::dispose);return;}
                if(view.autosave!=null)view.autosave.finish();
                super.dispose();
            }
        };
        window=f;
            f.setContentPane(view);f.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            f.setMinimumSize(new Dimension(650,400));f.setSize(1280,780);f.setLocationRelativeTo(null);
            shared.UsageTelemetry.register(f);
            boolean writable=WorkspaceState.restoreDefault(view,f);
            view.autosave=writable?new WorkspaceState.Autosave(view,f,WorkspaceState.path()):null;
        f.addWindowListener(new WindowAdapter(){
            public void windowClosed(WindowEvent e){if(view.autosave!=null)view.autosave.stop();view.autosave=null;try{view.disposeWorkspace();}finally{if(window==f)window=null;}}
        });
        f.setVisible(true);
        f.validate();WorkspaceState.restoreDividers(view.root);
        if(view.autosave!=null)view.autosave.start();
        else view.workspaceStatus("Workspace: saving disabled");
    }
}
