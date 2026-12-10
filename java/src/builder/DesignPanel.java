package builder;

import shared.Theme;
import shared.UsageTelemetry;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.*;

/** Initial visual design editor. Only the compiled child executes computation. */
final class DesignPanel extends JPanel {
    private final JFrame owner;
    private final Consumer<BuilderProject> changed;
    private final Consumer<String> inspect;
    private final Consumer<String> status;
    private final Consumer<String> experiment;
    private ProjectHistory history=new ProjectHistory(BuilderProject.sample());
    private BuilderProject saved;
    private String selected,wireFrom;
    private final LinkedHashSet<String> selectionIds=new LinkedHashSet<>();
    private Path folder;
    Path folder(){return folder;}
    private Path path;
    private boolean locked,updating;
    private final JList<BuilderProject.Kind> palette=new JList<>(BuilderProject.Kind.values());
    private final JTextField search=new JTextField();
    private final JTextArea card=new JTextArea(7,18);
    private final JTextField title=new JTextField(18);
    private final JSpinner value=new JSpinner(new SpinnerNumberModel(0,0,12000,1));
    private final JLabel detail=new JLabel("Select a component");
    private final Canvas canvas=new Canvas();
    private final Wiring wiring=new Wiring();
    private final JComboBox<WiringLayers.Layer> layer=new JComboBox<>(WiringLayers.Layer.values());
    private final JSlider persistence=new JSlider(100,3000,300);
    private final JTabbedPane views=new JTabbedPane();
    private final ModulePanel modules=new ModulePanel();
    private final List<AbstractButton> actions=new ArrayList<>();
    private JButton undo,redo;
    private Map<String,TraceModel.Reading> snapshot=Map.of();
    private long snapshotNanos;
    DesignPanel(JFrame owner,Consumer<BuilderProject> changed,Consumer<String> inspect,Consumer<String> status,Consumer<String> experiment){
        super(new BorderLayout(5,5));this.owner=owner;this.changed=changed;this.inspect=inspect;this.status=status;this.experiment=experiment;
        JPanel toolbar=Theme.row();
        button(toolbar,"New design",this::newDesign);
        button(toolbar,"3D example",this::graphicsExample);button(toolbar,"Open design",this::open);
        button(toolbar,"Rename project",()->{String name=JOptionPane.showInputDialog(owner,"Application title",project().title());if(name!=null)change(project().rename(name),"builder-rename");});
        button(toolbar,"Save design",this::save);undo=button(toolbar,"Undo design",()->{history.undo();update("builder-undo");});
        redo=button(toolbar,"Redo design",()->{history.redo();update("builder-redo");});
        button(toolbar,"Delete selection",()->{if(!selectionIds.isEmpty())change(project().removeAll(selectionIds),"builder-delete");});
        JPanel more=Theme.row();
        button(more,"Duplicate",()->insert(project().fragment(selectionIds,"Selection")));
        button(more,"Group selection",()->{String name=JOptionPane.showInputDialog(owner,"Module name","Module");if(name!=null)change(project().group(selectionIds,name),"builder-group");});
        button(more,"Save fragment",this::saveFragment);button(more,"Insert fragment",this::insertFragment);
        button(more,"Save project folder",this::saveFolder);button(more,"Open project folder",this::openFolder);
        JPanel tools=new JPanel(new GridLayout(0,1));tools.add(toolbar);tools.add(more);
        add(tools,BorderLayout.NORTH);
        palette.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        palette.setSelectedIndex(0);palette.setDragEnabled(true);
        palette.setTransferHandler(new TransferHandler(){
            protected Transferable createTransferable(JComponent c){
                var kind=palette.getSelectedValue();return kind==null?null:new StringSelection(kind.name());
            }
            public int getSourceActions(JComponent c){return COPY;}
        });
        palette.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){
            if(!locked&&e.getClickCount()==2)addSelected(30+project().nodes().size()*18,40+project().nodes().size()*16);
        }});
        JPanel left=new JPanel(new BorderLayout(4,4));
        JPanel searchBox=new JPanel(new BorderLayout(2,2));searchBox.add(Theme.caption("Palette · drag to layout"),BorderLayout.NORTH);searchBox.add(search,BorderLayout.SOUTH);left.add(searchBox,BorderLayout.NORTH);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){public void insertUpdate(javax.swing.event.DocumentEvent e){filterPalette();}public void removeUpdate(javax.swing.event.DocumentEvent e){filterPalette();}public void changedUpdate(javax.swing.event.DocumentEvent e){filterPalette();}});
        card.setEditable(false);card.setLineWrap(true);card.setWrapStyleWord(true);card.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));palette.addListSelectionListener(e->showCard());showCard();
        left.add(new JScrollPane(palette),BorderLayout.CENTER);
        JPanel paletteBottom=new JPanel(new BorderLayout());paletteBottom.add(new JScrollPane(card),BorderLayout.CENTER);
        JPanel paletteActions=new JPanel(new GridLayout(0,1));button(paletteActions,"Add component",()->addSelected(30+project().nodes().size()*18,40+project().nodes().size()*16));
        button(paletteActions,"Experiment",()->{var kind=palette.getSelectedValue();experiment.accept(kind==null?null:ExperimentCatalog.forKind(kind));});paletteBottom.add(paletteActions,BorderLayout.SOUTH);left.add(paletteBottom,BorderLayout.SOUTH);
        left.setPreferredSize(new Dimension(205,200));
        views.addTab("Layout",new JScrollPane(canvas));JPanel wiringView=new JPanel(new BorderLayout());JPanel lenses=Theme.row();lenses.add(new JLabel("Layer"));lenses.add(layer);lenses.add(new JLabel("Afterglow (ms)"));persistence.setPreferredSize(new Dimension(110,25));lenses.add(persistence);wiringView.add(lenses,BorderLayout.NORTH);wiringView.add(new JScrollPane(wiring),BorderLayout.CENTER);
        layer.addActionListener(e->{wiring.repaint();UsageTelemetry.nativeOperation(owner,"builder-layer",false,true,0);});persistence.addChangeListener(e->{wiring.repaint();if(!persistence.getValueIsAdjusting())UsageTelemetry.nativeOperation(owner,"builder-afterglow",false,true,0);});
        views.addTab("Wiring",wiringView);views.addTab("Modules",modules);
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,views);split.setDividerLocation(205);add(split,BorderLayout.CENTER);
        JPanel props=Theme.row();props.add(detail);props.add(new JLabel("Name"));props.add(title);props.add(new JLabel("Value"));props.add(value);
        button(props,"Apply properties",this::applyProperties);add(props,BorderLayout.SOUTH);
        bind("DELETE","delete",()->{if(!selectionIds.isEmpty())change(project().removeAll(selectionIds),"builder-delete");});
        bind("control Z","undo",()->{history.undo();update("builder-undo");});
        bind("control Y","redo",()->{history.redo();update("builder-redo");});
        bind("control D","duplicate",()->{if(!selectionIds.isEmpty())insert(project().fragment(selectionIds,"Selection"));});
        refreshSelection();modules.refreshGroups();
    }
    private void bind(String key,String name,Runnable task){
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key),name);
        getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){
            if(locked||KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof javax.swing.text.JTextComponent)return;
            try{task.run();}catch(Exception ex){status.accept(ex.getMessage());}
        }});
    }
    private void filterPalette(){
        String query=search.getText().toLowerCase(Locale.ROOT);
        palette.setListData(Arrays.stream(BuilderProject.Kind.values()).filter(k->(k.description+" "+CapabilityRegistry.card(k)).toLowerCase(Locale.ROOT).contains(query)).toArray(BuilderProject.Kind[]::new));
        if(palette.getModel().getSize()>0)palette.setSelectedIndex(0);else showCard();
    }
    private void showCard(){
        var kind=palette.getSelectedValue();
        if(kind==null){card.setText("");return;}
        var c=CapabilityRegistry.card(kind);
        card.setText(c.category()+" · "+c.symbol()+"\n"+c.summary()+"\n"+c.timing()+"\n"+c.configuration()+"\nOutput: "+c.output());card.setCaretPosition(0);
    }
    void showWiring(){views.setSelectedIndex(1);}
    BuilderProject project(){return history.current();}
    boolean dirty(){return saved==null?!project().equals(BuilderProject.sample()):!saved.equals(project());}
    boolean confirmDiscard(){
        return !dirty()||JOptionPane.showConfirmDialog(owner,"Discard unsaved design changes?","Unsaved design",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION;
    }
    void setLocked(boolean locked){this.locked=locked;palette.setEnabled(!locked);palette.setDragEnabled(!locked);refreshSelection();modules.refreshGroups();}
    void setSnapshot(Map<String,TraceModel.Reading> values,long now){snapshot=values;snapshotNanos=now;wiring.repaint();if(views.getSelectedIndex()==2)modules.refreshPorts();}
    private JButton button(JPanel p,String label,Runnable r){return button(p,label,r,null);}
    private JButton button(JPanel p,String label,Runnable r,String constraint){
        JButton b=Theme.action(label,()->{if(!locked)try{r.run();}catch(Exception e){status.accept(e.getMessage());}});
        actions.add(b);if(constraint==null)p.add(b);else p.add(b,constraint);return b;
    }
    private void addSelected(int x,int y){var kind=palette.getSelectedValue();if(kind!=null)add(kind,x,y);}
    private void add(BuilderProject.Kind kind,int x,int y){
        if(locked)return;
        BuilderProject next=project().add(kind,x,y);selected=next.nodes().get(next.nodes().size()-1).id();selectionIds.clear();selectionIds.add(selected);
        change(next,"builder-add");views.setSelectedIndex(kind.visible?0:1);
    }
    private void select(String id){select(id,false);}
    private void select(String id,boolean toggle){
        if(!toggle)selectionIds.clear();
        if(id!=null){if(toggle&&selectionIds.contains(id))selectionIds.remove(id);else selectionIds.add(id);}
        selected=selectionIds.size()==1?selectionIds.iterator().next():null;
        UsageTelemetry.nativeOperation(owner,"builder-select",false,true,0);refreshSelection();canvas.repaint();wiring.repaint();
    }
    private void selectRegion(Rectangle box,boolean append){
        if(!append)selectionIds.clear();
        for(var n:project().nodes())if(n.kind().visible&&box.intersects(new Rectangle(n.x(),n.y(),n.width(),n.height())))selectionIds.add(n.id());
        selected=selectionIds.size()==1?selectionIds.iterator().next():null;
        refreshSelection();canvas.repaint();wiring.repaint();UsageTelemetry.nativeOperation(owner,"builder-select",false,true,0);
    }
    private void insert(BuilderProject fragment){
        var result=project().insert(fragment,20,20);selectionIds.clear();selectionIds.addAll(result.ids());
        selected=selectionIds.size()==1?selectionIds.iterator().next():null;change(result.project(),"builder-insert");
    }
    private void saveFragment(){
        if(selectionIds.isEmpty())return;
        JFileChooser chooser=new JFileChooser();chooser.setSelectedFile(new java.io.File("fragment.builder.json"));
        if(chooser.showSaveDialog(owner)!=JFileChooser.APPROVE_OPTION)return;
        Path p=chooser.getSelectedFile().toPath();
        if(java.nio.file.Files.exists(p)&&JOptionPane.showConfirmDialog(owner,"Replace selected file?","Save fragment",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        try{ProjectIO.save(p,project().fragment(selectionIds,"Reusable fragment"));status.accept("Fragment saved; only internal wires included.");UsageTelemetry.nativeOperation(owner,"builder-fragment-save",false,true,0);}
        catch(Exception ex){status.accept(ex.getMessage());UsageTelemetry.reportFailure(owner,"builder-fragment-save",ex);}
    }
    private void insertFragment(){
        JFileChooser chooser=new JFileChooser();if(chooser.showOpenDialog(owner)!=JFileChooser.APPROVE_OPTION)return;
        try{insert(ProjectIO.load(chooser.getSelectedFile().toPath()));}catch(Exception ex){status.accept(ex.getMessage());UsageTelemetry.reportFailure(owner,"builder-insert",ex);}
    }
    private Path chooseFolder(){
        JFileChooser chooser=new JFileChooser();chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        return chooser.showDialog(owner,"Choose folder")==JFileChooser.APPROVE_OPTION?chooser.getSelectedFile().toPath():null;
    }
    private void saveFolder(){
        Path chosen=folder==null?chooseFolder():folder;if(chosen==null)return;
        try{
            Path root=ProjectFolder.initialize(chosen);
            if(folder==null&&java.nio.file.Files.exists(root.resolve(ProjectFolder.DESIGN)))throw new java.io.IOException("Open existing Builder project instead of overwriting it.");
            ProjectFolder.save(root,project());folder=root;path=null;saved=project();changed.accept(project());
            status.accept("Project saved. Java is generated on Build; handwritten code belongs in src.");
            UsageTelemetry.nativeOperation(owner,"builder-folder-save",false,true,0);
        }catch(Exception ex){status.accept(ex.getMessage());UsageTelemetry.reportFailure(owner,"builder-folder-save",ex);}
    }
    private void openFolder(){
        if(!confirmDiscard())return;
        Path chosen=chooseFolder();if(chosen==null)return;
        try{
            Path root=ProjectFolder.open(chosen);BuilderProject p=ProjectFolder.load(root);
            history=new ProjectHistory(p);folder=root;saved=p;path=null;selected=null;selectionIds.clear();update("builder-folder-open");
            status.accept("Project opened; only build/run trusted handwritten code.");
        }catch(Exception ex){status.accept(ex.getMessage());UsageTelemetry.reportFailure(owner,"builder-folder-open",ex);}
    }
    private BuilderProject.Node selection(){return project().nodes().stream().filter(n->n.id().equals(selected)).findFirst().orElse(null);}
    private void refreshSelection(){
        var n=selection();updating=true;
        title.setText(n==null?"":n.title());
        value.setValue(n==null?0:n.value());
        title.setEnabled(!locked&&n!=null);
        value.setEnabled(!locked&&n!=null&&switch(n.kind()){case SLIDER,GAIN,BUTTON,CONSTANT,CLOCK,OFFSET,DELAY->true;default->false;});
        detail.setText(n==null?(selectionIds.isEmpty()?"Select a component":selectionIds.size()+" selected"):n.kind().description);
        for(var b:actions)b.setEnabled(!locked);
        if(undo!=null)undo.setEnabled(!locked&&history.canUndo());
        if(redo!=null)redo.setEnabled(!locked&&history.canRedo());
        updating=false;
    }
    private void applyProperties(){
        var n=selection();if(n==null||updating)return;
        try{value.commitEdit();}catch(java.text.ParseException e){throw new IllegalArgumentException("Enter an integer value.");}
        change(project().replace(n.properties(title.getText(),((Number)value.getValue()).intValue())),"builder-properties");
    }
    private void change(BuilderProject next,String op){history.change(next);update(op);}
    private void update(String op){
        wireFrom=null;snapshot=Map.of();selectionIds.removeIf(id->project().nodes().stream().noneMatch(n->n.id().equals(id)));selected=selectionIds.size()==1?selectionIds.iterator().next():null;
        refreshSelection();canvas.repaint();wiring.revalidate();wiring.repaint();modules.refreshGroups();changed.accept(project());
        UsageTelemetry.nativeOperation(owner,op,false,true,0);
    }
    private void graphicsExample(){
        if(!confirmDiscard())return;
        history=new ProjectHistory(BuilderProject.graphicsSample());saved=null;path=null;folder=null;selected=null;selectionIds.clear();
        update("builder-graphics-example");views.setSelectedIndex(1);
        status.accept("Native cube example. Build and run opens a separate GLFW window with Swing controls.");
    }
    private void newDesign(){
        if(!confirmDiscard())return;
        history=new ProjectHistory(BuilderProject.empty());saved=project();path=null;folder=null;selected=null;selectionIds.clear();update("builder-new");
    }
    private void open(){
        if(!confirmDiscard())return;
        JFileChooser chooser=new JFileChooser();if(chooser.showOpenDialog(owner)!=JFileChooser.APPROVE_OPTION)return;
        try{
            Path chosen=chooser.getSelectedFile().toPath();BuilderProject p=ProjectIO.load(chosen);
            history=new ProjectHistory(p);saved=p;path=chosen;folder=null;selected=null;selectionIds.clear();update("builder-open");status.accept("Design opened. Build explicitly to run.");
        }catch(Exception e){status.accept("Open failed: "+e.getMessage());UsageTelemetry.reportFailure(owner,"builder-open",e);}
    }
    private void save(){
        if(folder!=null){saveFolder();return;}
        Path target=path;
        if(target==null){
            JFileChooser chooser=new JFileChooser();chooser.setSelectedFile(new java.io.File("application.builder.json"));
            if(chooser.showSaveDialog(owner)!=JFileChooser.APPROVE_OPTION)return;
            target=chooser.getSelectedFile().toPath();
            if(java.nio.file.Files.exists(target)&&JOptionPane.showConfirmDialog(owner,"Replace the selected file?","Save design",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        }
        try{ProjectIO.save(target,project());path=target;saved=project();status.accept("Design saved.");UsageTelemetry.nativeOperation(owner,"builder-save",false,true,0);}
        catch(Exception e){status.accept("Save failed: "+e.getMessage());UsageTelemetry.reportFailure(owner,"builder-save",e);}
    }
    private final class Canvas extends JPanel {
        final CellRendererPane renderer=new CellRendererPane();
        BuilderProject.Node dragging,preview;
        BuilderProject groupPreview;
        int ox,oy;boolean resizing;
        Point regionStart;Rectangle region;boolean appendRegion;
        Canvas(){
            setPreferredSize(new Dimension(BuilderProject.WIDTH,BuilderProject.HEIGHT));setBackground(Theme.BG);add(renderer);
            setTransferHandler(new TransferHandler(){
                public boolean canImport(TransferSupport s){return !locked&&s.isDrop()&&s.isDataFlavorSupported(DataFlavor.stringFlavor);}
                public boolean importData(TransferSupport s){
                    if(!canImport(s))return false;
                    try{
                        var kind=BuilderProject.Kind.valueOf((String)s.getTransferable().getTransferData(DataFlavor.stringFlavor));
                        Point p=s.getDropLocation().getDropPoint();DesignPanel.this.add(kind,p.x,p.y);return true;
                    }catch(Exception e){status.accept("Cannot add component: "+e.getMessage());return false;}
                }
            });
            MouseAdapter mouse=new MouseAdapter(){
                public void mousePressed(MouseEvent e){
                    if(locked)return;dragging=null;preview=null;groupPreview=null;regionStart=null;region=null;
                    List<BuilderProject.Node> nodes=project().nodes();
                    for(int i=nodes.size()-1;i>=0;i--){
                        var n=nodes.get(i);if(!n.kind().visible)continue;
                        if(new Rectangle(n.x(),n.y(),n.width(),n.height()).contains(e.getPoint())){
                            if(e.isShiftDown()){select(n.id(),true);return;}
                            if(!selectionIds.contains(n.id()))select(n.id());
                            dragging=n;ox=e.getX()-n.x();oy=e.getY()-n.y();
                            resizing=selectionIds.size()==1&&e.getX()>=n.x()+n.width()-13&&e.getY()>=n.y()+n.height()-13;return;
                        }
                    }regionStart=e.getPoint();appendRegion=e.isShiftDown();if(!appendRegion)select(null);
                }
                public void mouseDragged(MouseEvent e){
                    if(locked)return;
                    if(regionStart!=null){region=new Rectangle(Math.min(regionStart.x,e.getX()),Math.min(regionStart.y,e.getY()),Math.abs(e.getX()-regionStart.x),Math.abs(e.getY()-regionStart.y));repaint();return;}
                    if(dragging==null)return;
                    if(selectionIds.size()>1)groupPreview=project().moveAll(selectionIds,e.getX()-ox-dragging.x(),e.getY()-oy-dragging.y());
                    else preview=resizing?dragging.resize(e.getX()-dragging.x()+1,e.getY()-dragging.y()+1):dragging.move(e.getX()-ox,e.getY()-oy);repaint();
                }
                public void mouseReleased(MouseEvent e){
                    if(region!=null&&!locked)selectRegion(region,appendRegion);
                    region=null;regionStart=null;var next=preview;dragging=null;preview=null;
                    BuilderProject moved=groupPreview;groupPreview=null;
                    if(!locked&&moved!=null)change(moved,"builder-move");
                    else if(!locked&&next!=null)change(project().replace(next),resizing?"builder-resize":"builder-move");
                    repaint();
                }
            };addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
            g.setColor(Theme.BORDER);for(int x=0;x<BuilderProject.WIDTH;x+=20)for(int y=0;y<BuilderProject.HEIGHT;y+=20)g.fillOval(x,y,1,1);
            for(var original:(groupPreview==null?project():groupPreview).nodes()){
                var n=preview!=null&&preview.id().equals(original.id())?preview:original;
                if(!n.kind().visible)continue;
                JComponent component=switch(n.kind()){
                    case SLIDER->new JSlider(20,12000,n.value());
                    case BUTTON->new JButton(n.title());
                    case NUMBER->new JLabel("—");
                    case WAVEFORM->new JPanel();
                    default->throw new IllegalStateException();
                };
                component.setBorder(BorderFactory.createTitledBorder(n.title()));
                renderer.paintComponent(g,component,this,n.x(),n.y(),n.width(),n.height(),true);
                if(n.kind()==BuilderProject.Kind.WAVEFORM){
                    g.setColor(Theme.MUTED);g.drawString("Waveform appears after compilation",n.x()+12,n.y()+34);
                }
                if(selectionIds.contains(n.id())){
                    g.setColor(Theme.ACCENT);g.drawRect(n.x(),n.y(),n.width()-1,n.height()-1);
                    if(selectionIds.size()==1)g.fillRect(n.x()+n.width()-10,n.y()+n.height()-10,9,9);
                }
            }
            if(region!=null){g.setColor(new Color(100,220,196,35));g.fill(region);g.setColor(Theme.ACCENT);g.draw(region);}
            g.dispose();
        }
    }
    private final class ModulePanel extends JPanel {
        final DefaultListModel<BuilderProject.Group> listModel=new DefaultListModel<>();
        final JList<BuilderProject.Group> list=new JList<>(listModel);
        final BoundaryView boundaryView=new BoundaryView();
        final JButton ungroup=Theme.action("Ungroup",()->{
            var g=list.getSelectedValue();if(!locked&&g!=null)change(project().ungroup(g.id()),"builder-ungroup");
        });
        ModulePanel(){
            super(new BorderLayout(5,5));
            list.setCellRenderer(new DefaultListCellRenderer(){
                public Component getListCellRendererComponent(JList<?> l,Object value,int index,boolean selected,boolean focused){
                    super.getListCellRendererComponent(l,value,index,selected,focused);
                    if(value instanceof BuilderProject.Group g)setText(g.title()+" · "+g.members().size()+" members");
                    return this;
                }
            });
            list.addListSelectionListener(e->refreshPorts());
            add(new JScrollPane(list),BorderLayout.WEST);add(new JScrollPane(boundaryView),BorderLayout.CENTER);
            JPanel bar=Theme.row();bar.add(Theme.action("Inspect members",()->{
                var g=list.getSelectedValue();if(g==null)return;
                if(!locked){selectionIds.clear();selectionIds.addAll(project().descendants(g.id()));selected=selectionIds.size()==1?selectionIds.iterator().next():null;refreshSelection();}
                views.setSelectedIndex(1);wiring.repaint();UsageTelemetry.nativeOperation(owner,"builder-module-inspect",false,true,0);
            }));bar.add(ungroup);add(bar,BorderLayout.SOUTH);
        }
        void refreshGroups(){
            var selected=list.getSelectedValue();listModel.clear();for(var g:project().groups())listModel.addElement(g);
            if(selected!=null)for(int i=0;i<listModel.size();i++)if(listModel.get(i).id().equals(selected.id())){list.setSelectedIndex(i);break;}
            if(list.getSelectedIndex()<0&&!listModel.isEmpty())list.setSelectedIndex(listModel.size()-1);
            ungroup.setEnabled(!locked&&!listModel.isEmpty());refreshPorts();
        }
        void refreshPorts(){boundaryView.revalidate();boundaryView.repaint();}
        final class BoundaryView extends JPanel{
            BoundaryView(){setBackground(Theme.FIELD);addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){
                var rows=boundaries();int i=(e.getY()-64)/32;if(e.getY()>=64&&i>=0&&i<rows.size())inspect.accept(rows.get(i).port());
            }});}
            List<BuilderProject.Boundary> boundaries(){
                var g=list.getSelectedValue();if(g==null)return List.of();
                return project().boundaries().stream().filter(b->b.groupId().equals(g.id())).toList();
            }
            public Dimension getPreferredSize(){return new Dimension(340,Math.max(180,80+32*boundaries().size()));}
            protected void paintComponent(Graphics graphics){
                super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                var group=list.getSelectedValue();g.setColor(Theme.TEXT);g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,15));
                g.drawString(group==null?"Group components to create a module":group.title(),15,28);
                g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));g.setColor(Theme.MUTED);g.drawString("Observed boundary nodepoints · click to inspect",15,48);
                int y=80;for(var b:boundaries()){
                    var reading=snapshot.get(b.port());double glow=reading==null||reading.count()==0?0:Math.exp(-Math.max(0,snapshotNanos-reading.receivedNanos())/(persistence.getValue()*1_000_000.0));
                    Color c=Theme.ACCENT;if(glow>.02){int radius=(int)(7+12*glow);g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),(int)(100*glow)));g.fillOval(22-radius,y-radius,radius*2,radius*2);}
                    g.setColor(glow>.1?c:Theme.MUTED);g.fillOval(17,y-5,10,10);
                    var wire=project().wires().stream().filter(w->w.id().equals(b.wireId())).findFirst().orElseThrow();
                    String label=(b.input()?"IN  ":"OUT  ")+b.type()+" · "+project().node(b.input()?wire.to():wire.from()).title()+" · "+(reading==null?"—":reading.count());
                    g.drawString(label,40,y+4);y+=32;
                }g.dispose();
            }
        }
    }
    private final class Wiring extends JPanel {
        private static final int W=180,H=192,GAP=75;
        Wiring(){
            setBackground(Theme.FIELD);
            addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){handle(e);}});
        }
        @Override public Dimension getPreferredSize(){return new Dimension(3*(W+GAP)+25,Math.max(340,((project().nodes().size()+2)/3)*244+65));}
        Rectangle bounds(int i){return new Rectangle(25+(i%3)*(W+GAP),50+(i/3)*244,W,H);}
        Point in(int i){Rectangle r=bounds(i);return new Point(r.x,r.y+48);}
        Point out(int i){Rectangle r=bounds(i);return new Point(r.x+r.width,r.y+48);}
        Point failure(int i){Rectangle r=bounds(i);return new Point(r.x+r.width,r.y+78);}
        int index(String id){for(int i=0;i<project().nodes().size();i++)if(project().nodes().get(i).id().equals(id))return i;return -1;}
        void handle(MouseEvent e){
            for(int i=0;i<project().nodes().size();i++){
                var n=project().nodes().get(i);
                if(n.kind().output!=null&&out(i).distance(e.getPoint())<14){
                    if(locked){inspect.accept(n.out());return;}
                    wireFrom=n.id();status.accept("Choose a compatible input port.");repaint();return;
                }
                if(n.kind().input!=null&&in(i).distance(e.getPoint())<14){
                    if(locked||wireFrom==null){inspect.accept(n.in());return;}
                    try{change(project().connect(wireFrom,n.id()),"builder-wire");}
                    catch(Exception ex){status.accept(ex.getMessage());}
                    return;
                }
                if(failure(i).distance(e.getPoint())<13){inspect.accept(n.fail());return;}
                Rectangle r=bounds(i);if(new Point(r.x,r.y+78).distance(e.getPoint())<13){inspect.accept(n.id()+".completed");return;}
                if(n.kind()==BuilderProject.Kind.GL_VIEWPORT){
                    if(new Point(r.x,r.y+108).distance(e.getPoint())<13){inspect.accept(n.id()+".update");return;}
                    if(new Point(r.x+r.width,r.y+108).distance(e.getPoint())<13){inspect.accept(n.id()+".draw");return;}
                    if(new Point(r.x,r.y+137).distance(e.getPoint())<13){inspect.accept(n.id()+".swap");return;}
                }
                if(ExecutionPolicy.queued(n.kind())){
                    if(new Point(r.x,r.y+108).distance(e.getPoint())<13){inspect.accept(n.id()+".queued");return;}
                    if(new Point(r.x+r.width,r.y+108).distance(e.getPoint())<13){inspect.accept(n.id()+".dropped");return;}
                    if(new Point(r.x,r.y+137).distance(e.getPoint())<13){inspect.accept(n.id()+".queueWait");return;}
                }
                if(bounds(i).contains(e.getPoint())){if(!locked)select(n.id(),e.isShiftDown());return;}
            }
            Set<String> shown=WiringLayers.edges(project(),(WiringLayers.Layer)layer.getSelectedItem());
            for(var w:project().wires()){
                if(!shown.contains(w.id()))continue;
                int a=index(w.from()),b=index(w.to());
                if(a<0||b<0)continue;
                Point p=out(a),q=in(b);
                if(Point2D.distance(e.getX(),e.getY(),(p.x+q.x)/2.0,(p.y+q.y)/2.0)<18){
                    if(locked||!SwingUtilities.isRightMouseButton(e))inspect.accept(w.port());
                    else change(project().remove(w.id()),"builder-unwire");
                    return;
                }
            }
            wireFrom=null;if(!locked)select(null);repaint();
        }
        double glow(String id){
            var r=snapshot.get(id);return r==null||r.count()==0?0:Math.exp(-Math.max(0,snapshotNanos-r.receivedNanos())/(persistence.getValue()*1_000_000.0));
        }
        void port(Graphics2D g,Point p,String id,boolean pending,boolean error){
            double a=glow(id);Color c=error?new Color(255,126,115):Theme.ACCENT;
            if(a>.02){int radius=(int)(7+13*a);g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),(int)(105*a)));g.fillOval(p.x-radius,p.y-radius,2*radius,2*radius);}
            g.setColor(a>.12||pending?c:Theme.MUTED);g.fillOval(p.x-5,p.y-5,10,10);
        }
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Theme.MUTED);g.drawString(locked?"Live graph · click ports to inspect":"Click output → input to connect · right-click wire midpoint to remove",15,23);
            Set<String> shown=WiringLayers.edges(project(),(WiringLayers.Layer)layer.getSelectedItem());
            for(var w:project().wires()){
                if(!shown.contains(w.id()))continue;
                Point a=out(index(w.from())),b=in(index(w.to()));double light=glow(w.port());
                g.setColor(light>.1?Theme.ACCENT:Theme.BORDER);g.setStroke(new BasicStroke((float)(1.5+2*light)));
                g.draw(new CubicCurve2D.Double(a.x,a.y,(a.x+b.x)/2.0,a.y,(a.x+b.x)/2.0,b.y,b.x,b.y));
                g.fillOval((a.x+b.x)/2-3,(a.y+b.y)/2-3,6,6);
            }
            for(int i=0;i<project().nodes().size();i++){
                var n=project().nodes().get(i);Rectangle r=bounds(i);
                g.setStroke(new BasicStroke(1));g.setColor(Theme.PANEL);g.fillRoundRect(r.x,r.y,r.width,r.height,12,12);
                g.setColor(selectionIds.contains(n.id())?Theme.ACCENT:Theme.BORDER);g.drawRoundRect(r.x,r.y,r.width,r.height,12,12);
                g.setColor(Theme.TEXT);g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,12));
                String name=n.title();while(name.length()>1&&g.getFontMetrics().stringWidth(name)>r.width-18)name=name.substring(0,name.length()-1);
                g.drawString(name,r.x+9,r.y+21);
                g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,11));g.setColor(Theme.MUTED);
                if(n.kind().input!=null){g.drawString(n.kind().input.name(),r.x+10,r.y+43);port(g,in(i),n.in(),false,false);}
                if(n.kind().output!=null){String t=n.kind().output.name();g.drawString(t,r.x+r.width-10-g.getFontMetrics().stringWidth(t),r.y+62);port(g,out(i),n.out(),n.id().equals(wireFrom),false);}
                g.setColor(Theme.MUTED);g.drawString("failure",r.x+r.width-49,r.y+82);port(g,failure(i),n.fail(),false,true);
                port(g,new Point(r.x,r.y+78),n.id()+".completed",false,false);g.setColor(Theme.MUTED);g.drawString("done",r.x+10,r.y+82);
                if(ExecutionPolicy.queued(n.kind())){
                    port(g,new Point(r.x,r.y+108),n.id()+".queued",false,false);g.setColor(Theme.MUTED);g.drawString("queued",r.x+10,r.y+112);
                    port(g,new Point(r.x+r.width,r.y+108),n.id()+".dropped",false,true);g.setColor(Theme.MUTED);g.drawString("drop",r.x+r.width-35,r.y+112);
                    port(g,new Point(r.x,r.y+137),n.id()+".queueWait",false,false);g.setColor(Theme.MUTED);g.drawString("wait · "+ExecutionPolicy.description(n.kind()),r.x+10,r.y+141);
                }else if(n.kind()==BuilderProject.Kind.GL_VIEWPORT){
                    port(g,new Point(r.x,r.y+108),n.id()+".update",false,false);g.setColor(Theme.MUTED);g.drawString("update",r.x+10,r.y+112);
                    port(g,new Point(r.x+r.width,r.y+108),n.id()+".draw",false,false);g.setColor(Theme.MUTED);g.drawString("draw",r.x+r.width-36,r.y+112);
                    port(g,new Point(r.x,r.y+137),n.id()+".swap",false,false);g.setColor(Theme.MUTED);g.drawString("swap · GLFW main thread",r.x+10,r.y+141);
                }else{g.setColor(Theme.MUTED);g.drawString(ExecutionPolicy.description(n.kind()),r.x+10,r.y+141);}
            }g.dispose();
        }
    }
}
