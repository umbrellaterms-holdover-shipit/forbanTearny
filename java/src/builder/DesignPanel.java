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
    private final JTextArea portDetail=new JTextArea(5,18);
    private String inspectedPort;
    private JButton connectButton;
    private final Canvas canvas=new Canvas();
    final Wiring wiring=new Wiring();
    String selectedPortText(){return portDetail.getText();}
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
        JPanel toolbar=new JPanel(new FlowLayout(FlowLayout.LEFT,5,4));toolbar.setOpaque(false);
        JButton projectMenu=BuilderChrome.button("Project ▾",()->{});
        JPopupMenu projectPopup=new JPopupMenu();
        menu(projectPopup,"New design",this::newDesign);menu(projectPopup,"Open design",this::open);
        menu(projectPopup,"Save design",this::save);menu(projectPopup,"Rename project",()->{String name=JOptionPane.showInputDialog(owner,"Application title",project().title());if(name!=null)change(project().rename(name),"builder-rename");});
        menu(projectPopup,"Save project folder",this::saveFolder);menu(projectPopup,"Open project folder",this::openFolder);
        menu(projectPopup,"3D example",this::graphicsExample);
        projectMenu.addActionListener(e->projectPopup.show(projectMenu,0,projectMenu.getHeight()));toolbar.add(projectMenu);
        JButton editMenu=BuilderChrome.button("Edit ▾",()->{});JPopupMenu editPopup=new JPopupMenu();
        menu(editPopup,"Duplicate selection",()->insert(project().fragment(selectionIds,"Selection")));
        menu(editPopup,"Group selection",()->{String name=JOptionPane.showInputDialog(owner,"Module name","Module");if(name!=null)change(project().group(selectionIds,name),"builder-group");});
        menu(editPopup,"Save fragment",this::saveFragment);menu(editPopup,"Insert fragment",this::insertFragment);
        menu(editPopup,"Delete selection",()->{if(!selectionIds.isEmpty())change(project().removeAll(selectionIds),"builder-delete");});
        editMenu.addActionListener(e->editPopup.show(editMenu,0,editMenu.getHeight()));toolbar.add(editMenu);
        undo=button(toolbar,"Undo",()->{history.undo();update("builder-undo");});
        redo=button(toolbar,"Redo",()->{history.redo();update("builder-redo");});
        toolbar.add(BuilderChrome.button("Fit graph",()->{showWiring();wiring.fit();UsageTelemetry.nativeOperation(owner,"builder-graph-fit",false,true,0);}));
        toolbar.add(Theme.caption("Drag output to input · wheel zoom · drag empty space to pan"));
        add(toolbar,BorderLayout.NORTH);
        palette.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        palette.setSelectedIndex(0);palette.setDragEnabled(!GraphicsEnvironment.isHeadless());
        palette.setFixedCellHeight(26);palette.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
        palette.setTransferHandler(new TransferHandler(){
            protected Transferable createTransferable(JComponent c){
                var kind=palette.getSelectedValue();return kind==null?null:new StringSelection(kind.name());
            }
            public int getSourceActions(JComponent c){return COPY;}
        });
        palette.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){
            if(!locked&&e.getClickCount()==2)addSelected(30+project().nodes().size()*18,40+project().nodes().size()*16);
        }});
        JPanel left=new JPanel(new BorderLayout(4,4));left.setBorder(Theme.inset(6));left.setBackground(Theme.PANEL);
        JPanel searchBox=new JPanel(new BorderLayout(2,2));searchBox.add(Theme.caption("CAPABILITIES · drag to canvas"),BorderLayout.NORTH);searchBox.add(search,BorderLayout.SOUTH);left.add(searchBox,BorderLayout.NORTH);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){public void insertUpdate(javax.swing.event.DocumentEvent e){filterPalette();}public void removeUpdate(javax.swing.event.DocumentEvent e){filterPalette();}public void changedUpdate(javax.swing.event.DocumentEvent e){filterPalette();}});
        card.setRows(4);card.setEditable(false);card.setLineWrap(true);card.setWrapStyleWord(true);card.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));palette.addListSelectionListener(e->showCard());showCard();
        left.add(new JScrollPane(palette),BorderLayout.CENTER);
        JPanel paletteBottom=new JPanel(new BorderLayout());paletteBottom.add(new JScrollPane(card),BorderLayout.CENTER);
        JPanel paletteActions=new JPanel(new GridLayout(0,1));button(paletteActions,"Add component",()->addSelected(30+project().nodes().size()*18,40+project().nodes().size()*16));
        button(paletteActions,"Experiment",()->{var kind=palette.getSelectedValue();experiment.accept(kind==null?null:ExperimentCatalog.forKind(kind));});paletteBottom.add(paletteActions,BorderLayout.SOUTH);left.add(paletteBottom,BorderLayout.SOUTH);
        left.setPreferredSize(new Dimension(212,200));left.setMinimumSize(new Dimension(140,100));
        views.addTab("Layout",new JScrollPane(canvas));JPanel wiringView=new JPanel(new BorderLayout());JPanel lenses=Theme.row();lenses.add(new JLabel("Layer"));lenses.add(layer);lenses.add(new JLabel("Afterglow (ms)"));persistence.setPreferredSize(new Dimension(110,25));lenses.add(persistence);wiringView.add(lenses,BorderLayout.NORTH);wiringView.add(wiring,BorderLayout.CENTER);
        layer.addActionListener(e->{wiring.repaint();UsageTelemetry.nativeOperation(owner,"builder-layer",false,true,0);});persistence.addChangeListener(e->{wiring.repaint();if(!persistence.getValueIsAdjusting())UsageTelemetry.nativeOperation(owner,"builder-afterglow",false,true,0);});
        views.addTab("Wiring",wiringView);views.addTab("Modules",modules);BuilderChrome.tabs(views);views.setSelectedIndex(1);
        JPanel props=new JPanel();props.setLayout(new BoxLayout(props,BoxLayout.Y_AXIS));props.setBorder(Theme.inset(9));props.setBackground(Theme.PANEL);
        detail.setFont(new Font(Font.SANS_SERIF,Font.BOLD,12));
        detail.setAlignmentX(LEFT_ALIGNMENT);props.add(detail);props.add(Box.createVerticalStrut(10));
        props.add(Theme.caption("Name"));title.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));props.add(title);
        props.add(Box.createVerticalStrut(8));props.add(Theme.caption("Value"));value.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));props.add(value);
        props.add(Box.createVerticalStrut(5));button(props,"Apply",this::applyProperties);
        props.add(Box.createVerticalStrut(16));props.add(Theme.caption("NODEPOINT"));
        portDetail.setEditable(false);portDetail.setLineWrap(true);portDetail.setWrapStyleWord(true);
        portDetail.setBackground(Theme.FIELD);portDetail.setForeground(Theme.TEXT);portDetail.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));portDetail.setText("Select a port or connection to see its purpose and activity.");
        JScrollPane portScroll=BuilderChrome.scroll(portDetail);portScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE,160));props.add(portScroll);
        connectButton=BuilderChrome.button("Connect from this port",()->wiring.beginFromInspected());connectButton.setEnabled(false);props.add(connectButton);
        props.add(BuilderChrome.button("Runtime details",()->{if(inspectedPort!=null)inspect.accept(inspectedPort);}));
        props.add(Box.createVerticalGlue());
        JScrollPane inspector=BuilderChrome.scroll(props);inspector.setPreferredSize(new Dimension(205,200));inspector.setMinimumSize(new Dimension(130,100));
        JSplitPane center=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,views,inspector);BuilderChrome.split(center);center.setResizeWeight(1);center.setDividerLocation(790);
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,center);BuilderChrome.split(split);split.setDividerLocation(212);add(split,BorderLayout.CENTER);
        SwingUtilities.invokeLater(()->{center.setDividerLocation(Math.max(150,center.getWidth()-205));wiring.fit();});
        bind("DELETE","delete",()->{if(!selectionIds.isEmpty())change(project().removeAll(selectionIds),"builder-delete");});
        bind("control Z","undo",()->{history.undo();update("builder-undo");});
        bind("control Y","redo",()->{history.redo();update("builder-redo");});
        bind("control D","duplicate",()->{if(!selectionIds.isEmpty())insert(project().fragment(selectionIds,"Selection"));});
        refreshSelection();modules.refreshGroups();
    }
    private void menu(JPopupMenu popup,String label,Runnable task){
        JMenuItem item=new JMenuItem(label);item.addActionListener(e->{if(!locked)try{task.run();}catch(Exception ex){status.accept(ex.getMessage());}else status.accept("Stop the running application before editing.");});popup.add(item);
    }
    private void inspectPort(String id,String label){
        for(var n:project().nodes())if(id.startsWith(n.id()+".")){if(!selectionIds.contains(n.id())||selectionIds.size()!=1)select(n.id());break;}
        inspectedPort=id;wiring.repaint();refreshPort();
        status.accept(label+" · "+(snapshot.containsKey(id)?"runtime observation available":"not observed yet")+(wireFrom!=null?" · choose input or Esc to cancel":""));
        UsageTelemetry.nativeOperation(owner,"builder-inspect",false,true,0);
    }
    private void refreshPort(){
        if(inspectedPort==null)return;
        String label=inspectedPort;String meaning="Connection transmission count";
        for(var n:project().nodes())if(inspectedPort.startsWith(n.id()+".")){
            String suffix=inspectedPort.substring(n.id().length()+1);label=n.title()+" / "+suffix;
            meaning=switch(suffix){
                case "in"->"Accepted input · "+n.kind().input;
                case "out"->"Produced output · "+n.kind().output;
                case "failed"->"Failed operation attempts";
                case "completed"->"Completed attempts (includes downstream inline calls)";
                case "queued"->"Work admitted to mailbox";
                case "dropped"->"Work discarded by mailbox";
                case "queueWait"->"Measured time waiting for processing";
                case "update"->"Scene update duration";
                case "draw"->"CPU draw submission duration";
                case "swap"->"Buffer swap duration";
                default->suffix;
            };break;
        }
        var reading=snapshot.get(inspectedPort);
        String text=label+"\n"+meaning+"\n\n"+(reading==null?"Not observed. Build & Run to watch activity.":reading.kind()+" · "+reading.count()+" events\n"+(reading.count()==0?"Idle (registered)":"Last activity "+String.format(Locale.ROOT,"%.2f ms",reading.nanos()/1e6)+" into run"));
        if(!portDetail.getText().equals(text))portDetail.setText(text);
        if(connectButton!=null)connectButton.setEnabled(!locked&&project().nodes().stream().anyMatch(n->n.kind().output!=null&&n.out().equals(inspectedPort)));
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
    void setLocked(boolean locked){this.locked=locked;palette.setEnabled(!locked);palette.setDragEnabled(!locked&&!GraphicsEnvironment.isHeadless());refreshSelection();modules.refreshGroups();refreshPort();}
    void setSnapshot(Map<String,TraceModel.Reading> values,long now){snapshot=values;snapshotNanos=now;wiring.repaint();refreshPort();if(views.getSelectedIndex()==2)modules.refreshPorts();}
    private JButton button(JPanel p,String label,Runnable r){return button(p,label,r,null);}
    private JButton button(JPanel p,String label,Runnable r,String constraint){
        JButton b=BuilderChrome.button(label,()->{if(!locked)try{r.run();}catch(Exception e){status.accept(e.getMessage());}});
        actions.add(b);if(constraint==null)p.add(b);else p.add(b,constraint);return b;
    }
    private void addSelected(int x,int y){var kind=palette.getSelectedValue();if(kind!=null){if(views.getSelectedIndex()==1){wiring.ensurePositions();wiring.addAt(kind,wiring.world(new Point(wiring.getWidth()/2,wiring.getHeight()/2)));}else add(kind,x,y);}}
    private void add(BuilderProject.Kind kind,int x,int y){
        if(locked)return;
        BuilderProject next=project().add(kind,x,y);selected=next.nodes().get(next.nodes().size()-1).id();selectionIds.clear();selectionIds.add(selected);
        change(next,"builder-add");wiring.ensurePositions();if(views.getSelectedIndex()==1){wiring.fit();}else views.setSelectedIndex(kind.visible?0:1);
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
            history=new ProjectHistory(p);folder=root;saved=p;path=null;selected=null;selectionIds.clear();update("builder-folder-open");wiring.resetLayout();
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
        wireFrom=null;inspectedPort=null;portDetail.setText("Select a port or connection to see its purpose and activity.");if(connectButton!=null)connectButton.setEnabled(false);snapshot=Map.of();selectionIds.removeIf(id->project().nodes().stream().noneMatch(n->n.id().equals(id)));selected=selectionIds.size()==1?selectionIds.iterator().next():null;
        refreshSelection();canvas.repaint();wiring.ensurePositions();wiring.revalidate();wiring.repaint();modules.refreshGroups();changed.accept(project());
        UsageTelemetry.nativeOperation(owner,op,false,true,0);
    }
    private void graphicsExample(){
        if(!confirmDiscard())return;
        history=new ProjectHistory(BuilderProject.graphicsSample());saved=null;path=null;folder=null;selected=null;selectionIds.clear();
        update("builder-graphics-example");views.setSelectedIndex(1);
        wiring.resetLayout();status.accept("Native cube example. Build and run opens a separate GLFW window with Swing controls.");
    }
    private void newDesign(){
        if(!confirmDiscard())return;
        history=new ProjectHistory(BuilderProject.empty());saved=project();path=null;folder=null;selected=null;selectionIds.clear();update("builder-new");wiring.resetLayout();
    }
    private void open(){
        if(!confirmDiscard())return;
        JFileChooser chooser=new JFileChooser();if(chooser.showOpenDialog(owner)!=JFileChooser.APPROVE_OPTION)return;
        try{
            Path chosen=chooser.getSelectedFile().toPath();BuilderProject p=ProjectIO.load(chosen);
            history=new ProjectHistory(p);saved=p;path=chosen;folder=null;selected=null;selectionIds.clear();update("builder-open");wiring.resetLayout();status.accept("Design opened. Build explicitly to run.");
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
    /** Independent graph view coordinates; UI layout positions remain untouched. */
    final class Wiring extends JPanel {
        static final int W=190, H=112, GAP=96;
        final Map<String,Point2D.Double> positions=new LinkedHashMap<>();
        double zoom=1,ox=0,oy=0;
        boolean fitted,panning,marquee,moving,dragged,autoFit=true;
        Point press,last,pointer;
        Map<String,Point2D.Double> origins=Map.of();
        Set<String> regionBase=Set.of();
        record Jack(String node,String id,String label,Point2D.Double at,boolean input,boolean output,boolean error){}
        Wiring(){
            setBackground(Theme.FIELD);setMinimumSize(new Dimension(100,100));setFocusable(true);
            ToolTipManager.sharedInstance().registerComponent(this);
            addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){if(autoFit)fit();}});
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ESCAPE"),"cancelWire");
            getActionMap().put("cancelWire",new AbstractAction(){public void actionPerformed(ActionEvent e){wireFrom=null;pointer=null;status.accept("Connection cancelled.");repaint();}});
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("F2"),"fit");
            getActionMap().put("fit",new AbstractAction(){public void actionPerformed(ActionEvent e){fit();UsageTelemetry.nativeOperation(owner,"builder-graph-fit",false,true,0);}});
            MouseAdapter m=new MouseAdapter(){
                public void mousePressed(MouseEvent e){down(e);}
                public void mouseDragged(MouseEvent e){drag(e);}
                public void mouseReleased(MouseEvent e){up(e);}
                public void mouseMoved(MouseEvent e){pointer=e.getPoint();setCursor(Cursor.getPredefinedCursor(hitJack(world(pointer))!=null||hitWire(world(pointer))!=null?Cursor.HAND_CURSOR:Cursor.DEFAULT_CURSOR));if(wireFrom!=null)repaint();}
                public void mouseWheelMoved(MouseWheelEvent e){
                    Point2D p=world(e.getPoint());zoom=Math.max(.08,Math.min(2.5,zoom*Math.pow(1.12,-e.getPreciseWheelRotation())));
                    ox=e.getX()-p.getX()*zoom;oy=e.getY()-p.getY()*zoom;fitted=true;autoFit=false;repaint();UsageTelemetry.nativeOperation(owner,"builder-graph-zoom",false,true,0);
                }
            };addMouseListener(m);addMouseMotionListener(m);addMouseWheelListener(m);
            setTransferHandler(new TransferHandler(){
                public boolean canImport(TransferSupport s){return !locked&&s.isDrop()&&s.isDataFlavorSupported(DataFlavor.stringFlavor);}
                public boolean importData(TransferSupport s){if(!canImport(s))return false;try{
                    var kind=BuilderProject.Kind.valueOf((String)s.getTransferable().getTransferData(DataFlavor.stringFlavor));Point2D p=world(s.getDropLocation().getDropPoint());
                    addAt(kind,p);return true;
                }catch(Exception e){status.accept(e.getMessage());return false;}}
            });
        }
        void addAt(BuilderProject.Kind kind,Point2D p){
            var next=project().add(kind,30,30);var n=next.nodes().get(next.nodes().size()-1);
            positions.put(n.id(),new Point2D.Double(p.getX()-W/2.0,p.getY()-H/2.0));autoFit=false;
            selectionIds.clear();selectionIds.add(n.id());selected=n.id();change(next,"builder-add");views.setSelectedIndex(1);
        }
        void ensurePositions(){
            var nodes=project().nodes();Set<String> ids=new HashSet<>();for(var n:nodes)ids.add(n.id());positions.keySet().retainAll(ids);
            Map<String,Integer> depth=new HashMap<>();for(var n:nodes)depth.put(n.id(),0);
            for(int pass=0;pass<nodes.size();pass++)for(var w:project().wires())depth.put(w.to(),Math.max(depth.get(w.to()),depth.get(w.from())+1));
            Map<Integer,Integer> row=new HashMap<>();
            for(var n:nodes){int col=depth.get(n.id()),r=row.merge(col,1,Integer::sum)-1;
                positions.computeIfAbsent(n.id(),id->new Point2D.Double(40+col*(W+GAP),45+r*170));}
        }
        void resetLayout(){positions.clear();fitted=false;ensurePositions();fit();}
        int height(BuilderProject.Node n){return ExecutionPolicy.queued(n.kind())||n.kind()==BuilderProject.Kind.GL_VIEWPORT?142:H;}
        Rectangle2D.Double bounds(BuilderProject.Node n){var p=positions.get(n.id());return new Rectangle2D.Double(p.x,p.y,W,height(n));}
        Point2D.Double jackAt(BuilderProject.Node n,boolean input,int y){var p=positions.get(n.id());return new Point2D.Double(p.x+(input?0:W),p.y+y);}
        List<Jack> jacks(BuilderProject.Node n){
            ArrayList<Jack> list=new ArrayList<>();
            if(n.kind().input!=null)list.add(new Jack(n.id(),n.in(),"IN "+n.kind().input,jackAt(n,true,52),true,false,false));
            if(n.kind().output!=null)list.add(new Jack(n.id(),n.out(),"OUT "+n.kind().output,jackAt(n,false,52),false,true,false));
            list.add(new Jack(n.id(),n.id()+".completed","done",jackAt(n,true,82),false,false,false));
            list.add(new Jack(n.id(),n.fail(),"failure",jackAt(n,false,82),false,false,true));
            if(ExecutionPolicy.queued(n.kind())){
                list.add(new Jack(n.id(),n.id()+".queued","queued",jackAt(n,true,106),false,false,false));
                list.add(new Jack(n.id(),n.id()+".dropped","drop",jackAt(n,false,106),false,false,true));
                list.add(new Jack(n.id(),n.id()+".queueWait","wait",jackAt(n,true,128),false,false,false));
            }else if(n.kind()==BuilderProject.Kind.GL_VIEWPORT){
                list.add(new Jack(n.id(),n.id()+".update","update",jackAt(n,true,106),false,false,false));
                list.add(new Jack(n.id(),n.id()+".draw","draw",jackAt(n,false,106),false,false,false));
                list.add(new Jack(n.id(),n.id()+".swap","swap",jackAt(n,true,128),false,false,false));
            }
            return list;
        }
        Point2D world(Point p){return new Point2D.Double((p.x-ox)/zoom,(p.y-oy)/zoom);}
        Point screen(Point2D p){return new Point((int)Math.round(ox+p.getX()*zoom),(int)Math.round(oy+p.getY()*zoom));}
        Jack hitJack(Point2D p){
            if(zoom<.24)return null;
            Jack best=null;double distance=Math.max(9,10/zoom);
            for(var n:project().nodes())for(var j:jacks(n)){double v=j.at.distance(p);if(v<distance){distance=v;best=j;}}
            return best;
        }
        BuilderProject.Node hitNode(Point2D p){
            var ns=project().nodes();for(int i=ns.size()-1;i>=0;i--)if(bounds(ns.get(i)).contains(p))return ns.get(i);return null;
        }
        CubicCurve2D.Double curve(BuilderProject.Wire w){
            var a=jackAt(project().node(w.from()),false,52);var b=jackAt(project().node(w.to()),true,52);
            double bend=Math.max(45,Math.abs(a.x-b.x)*.48);
            return new CubicCurve2D.Double(a.x,a.y,a.x+bend,a.y,b.x-bend,b.y,b.x,b.y);
        }
        BuilderProject.Wire hitWire(Point2D p){
            var shown=WiringLayers.edges(project(),(WiringLayers.Layer)layer.getSelectedItem());
            double best=8/zoom;BuilderProject.Wire result=null;
            for(var w:project().wires())if(shown.contains(w.id())){
                var it=curve(w).getPathIterator(null,Math.max(.5,2/zoom));double[] xy=new double[6];double x=0,y=0;
                while(!it.isDone()){int type=it.currentSegment(xy);if(type==PathIterator.SEG_LINETO){double dist=Line2D.ptSegDist(x,y,xy[0],xy[1],p.getX(),p.getY());if(dist<best){best=dist;result=w;}}x=xy[0];y=xy[1];it.next();}
            }return result;
        }
        @Override public String getToolTipText(MouseEvent e){
            ensurePositions();Jack j=hitJack(world(e.getPoint()));if(j!=null)return j.label+(j.output?" · drag to input":" · click to inspect");
            var w=hitWire(world(e.getPoint()));return w==null?null:"Connection · click to inspect / right-click to remove";
        }
        void fit(){
            autoFit=true;ensurePositions();if(getWidth()<2||getHeight()<2){fitted=false;return;}
            if(positions.isEmpty()){zoom=1;ox=oy=0;fitted=true;repaint();return;}
            double left=Double.POSITIVE_INFINITY,top=left,right=Double.NEGATIVE_INFINITY,bottom=right;
            for(var n:project().nodes()){var r=bounds(n);left=Math.min(left,r.x);top=Math.min(top,r.y);right=Math.max(right,r.getMaxX());bottom=Math.max(bottom,r.getMaxY());}
            zoom=Math.max(.08,Math.min(1.2,Math.min((getWidth()-48.0)/Math.max(1,right-left),(getHeight()-65.0)/Math.max(1,bottom-top))));
            ox=(getWidth()-(right-left)*zoom)/2-left*zoom;oy=(getHeight()-(bottom-top)*zoom)/2-top*zoom-9;fitted=true;repaint();
        }
        void beginFromInspected(){
            if(locked||inspectedPort==null)return;
            for(var n:project().nodes())if(n.out().equals(inspectedPort)&&n.kind().output!=null){wireFrom=n.id();status.accept("Select a compatible input. Esc cancels.");repaint();return;}
        }
        void connectTo(Jack j){
            if(locked||wireFrom==null||j==null||!j.input)return;
            String from=wireFrom;
            try{
                change(project().connect(from,j.node),"builder-wire");wireFrom=null;inspectPort(j.id,j.label);status.accept("Connected "+project().node(from).title()+" → "+project().node(j.node).title());
            }catch(Exception ex){wireFrom=from;status.accept(ex.getMessage()+" · select another input or Esc");inspectPort(j.id,j.label);status.accept(ex.getMessage()+" · select another input or Esc");}
        }
        void down(MouseEvent e){
            ensurePositions();requestFocusInWindow();press=last=pointer=e.getPoint();dragged=false;panning=moving=marquee=false;origins=Map.of();
            if(SwingUtilities.isMiddleMouseButton(e)){panning=true;return;}
            Point2D p=world(press);Jack j=hitJack(p);var n=hitNode(p);var w=hitWire(p);
            if(SwingUtilities.isRightMouseButton(e)){
                wireFrom=null;JPopupMenu menu=new JPopupMenu();
                if(j!=null){inspectPort(j.id,j.label);menu.add(item("Inspect runtime details",()->inspect.accept(j.id),true));if(j.output)menu.add(item("Connect output",this::beginFromInspected,!locked));}
                else if(w!=null&&n==null){inspectPort(w.port(),"Connection");menu.add(item("Remove connection",()->change(project().remove(w.id()),"builder-unwire"),!locked));}
                else if(n!=null){select(n.id());menu.add(item("Remove component",()->change(project().remove(n.id()),"builder-delete"),!locked));}
                else{Map<String,JMenu> categories=new LinkedHashMap<>();for(var kind:BuilderProject.Kind.values()){
                    String category=CapabilityRegistry.card(kind).category();JMenu sub=categories.computeIfAbsent(category,k->{JMenu x=new JMenu(k);menu.add(x);return x;});sub.add(item(kind.description,()->addAt(kind,p),!locked));}}
                menu.show(this,e.getX(),e.getY());repaint();return;
            }
            if(!SwingUtilities.isLeftMouseButton(e))return;
            if(e.isShiftDown()&&!locked){marquee=true;regionBase=new LinkedHashSet<>(selectionIds);wireFrom=null;return;}
            if(j!=null){
                if(!locked&&j.input&&wireFrom!=null){connectTo(j);return;}
                if(j.output&&!locked){wireFrom=j.node;inspectPort(j.id,j.label);status.accept("Drag or click a compatible input to connect. Esc cancels.");}
                else{wireFrom=null;inspectPort(j.id,j.label);}
                return;
            }
            wireFrom=null;
            if(n!=null){if(!selectionIds.contains(n.id()))select(n.id());moving=true;var map=new LinkedHashMap<String,Point2D.Double>();for(String id:selectionIds){var pos=positions.get(id);if(pos!=null)map.put(id,(Point2D.Double)pos.clone());}origins=map;}
            else if(w!=null){inspectPort(w.port(),"Connection");}
            else panning=true;
            repaint();
        }
        JMenuItem item(String label,Runnable action,boolean enabled){JMenuItem i=new JMenuItem(label);i.setEnabled(enabled);i.addActionListener(e->{try{action.run();}catch(Exception ex){status.accept(ex.getMessage());}});return i;}
        void drag(MouseEvent e){
            if(press==null||last==null)return;pointer=e.getPoint();if(press.distance(pointer)>3)dragged=true;
            if(panning){autoFit=false;ox+=pointer.x-last.x;oy+=pointer.y-last.y;}
            else if(moving){autoFit=false;double dx=(pointer.x-press.x)/zoom,dy=(pointer.y-press.y)/zoom;origins.forEach((id,pos)->positions.put(id,new Point2D.Double(pos.x+dx,pos.y+dy)));}
            last=pointer;repaint();
        }
        void up(MouseEvent e){
            if(press==null)return;
            if(SwingUtilities.isLeftMouseButton(e)){
                if(marquee){if(dragged){Point2D a=world(press),b=world(e.getPoint());Rectangle2D rect=new Rectangle2D.Double(Math.min(a.getX(),b.getX()),Math.min(a.getY(),b.getY()),Math.abs(a.getX()-b.getX()),Math.abs(a.getY()-b.getY()));
                    selectionIds.clear();selectionIds.addAll(regionBase);for(var n:project().nodes())if(rect.intersects(bounds(n)))selectionIds.add(n.id());selected=selectionIds.size()==1?selectionIds.iterator().next():null;refreshSelection();canvas.repaint();
                    UsageTelemetry.nativeOperation(owner,"builder-select",false,true,0);
                }else{var n=hitNode(world(e.getPoint()));if(n!=null)select(n.id(),true);}}
                else if(wireFrom!=null&&dragged){Jack j=hitJack(world(e.getPoint()));if(j!=null&&j.input)connectTo(j);else status.accept("Choose an input port or press Esc.");}
                else if(panning&&!dragged){select(null);inspectedPort=null;portDetail.setText("Select a port or connection.");if(connectButton!=null)connectButton.setEnabled(false);}
            }
            if(dragged&&panning)UsageTelemetry.nativeOperation(owner,"builder-graph-pan",false,true,0);
            if(dragged&&moving)UsageTelemetry.nativeOperation(owner,"builder-graph-move",false,true,0);
            press=last=null;panning=marquee=moving=false;origins=Map.of();repaint();
        }
        double glow(String id){var r=snapshot.get(id);return r==null||r.count()==0?0:Math.exp(-Math.max(0,snapshotNanos-r.receivedNanos())/(persistence.getValue()*1_000_000.0));}
        Color color(BuilderProject.Kind kind){return switch(CapabilityRegistry.card(kind).category()){
            case "Audio"->new Color(118,190,236);case "Time"->new Color(230,187,108);case "Genetics"->new Color(185,151,242);case "Visualization","Graphics"->new Color(105,212,181);case "Controls"->new Color(101,174,232);default->new Color(151,173,202);};}
        void port(Graphics2D g,Jack j,Color accent){
            double a=glow(j.id);Color c=j.error?new Color(255,120,112):accent;
            boolean pending=j.output&&j.node.equals(wireFrom),chosen=j.id.equals(inspectedPort);
            double radius=Math.max(4.5,5/zoom);
            if(a>.02){for(int i=3;i>=1;i--){double r=radius+i*4*a;g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),(int)(45*a)));g.fill(new Ellipse2D.Double(j.at.x-r,j.at.y-r,r*2,r*2));}}
            g.setColor(chosen||pending||a>.1?c:new Color(134,155,172));g.fill(new Ellipse2D.Double(j.at.x-radius,j.at.y-radius,radius*2,radius*2));
            if(chosen||pending){g.setColor(Theme.TEXT);g.setStroke(new BasicStroke((float)(1.4/zoom)));g.draw(new Ellipse2D.Double(j.at.x-radius-3/zoom,j.at.y-radius-3/zoom,2*radius+6/zoom,2*radius+6/zoom));}
            if(zoom>=.45){g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,10));g.setColor(chosen||pending?Theme.TEXT:Theme.MUTED);
                boolean left=j.at.x==positions.get(j.node).x;float x=(float)(left?j.at.x+10:j.at.x-10-g.getFontMetrics().stringWidth(j.label));g.drawString(j.label,x,(float)j.at.y+3);}
        }
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);ensurePositions();if(!fitted)fit();
            Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(ox,oy);g.scale(zoom,zoom);
            if(zoom>=.25){int spacing=20*Math.max(1,(int)Math.ceil(10/(20*zoom)));g.setColor(new Color(42,54,69));double sx=Math.floor(-ox/zoom/spacing)*spacing,sy=Math.floor(-oy/zoom/spacing)*spacing;
                for(double x=sx;x<(-ox+getWidth())/zoom;x+=spacing)for(double y=sy;y<(-oy+getHeight())/zoom;y+=spacing)g.fill(new Rectangle2D.Double(x,y,1.5/zoom,1.5/zoom));}
            var shown=WiringLayers.edges(project(),(WiringLayers.Layer)layer.getSelectedItem());
            for(var w:project().wires())if(shown.contains(w.id())){
                Color c=color(project().node(w.from()).kind());double a=glow(w.port());
                if(a>.03){g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),(int)(80*a)));g.setStroke(new BasicStroke((float)(6/zoom),BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(curve(w));}
                g.setColor(w.port().equals(inspectedPort)?Theme.TEXT:new Color(c.getRed(),c.getGreen(),c.getBlue(),(int)(145+110*a)));
                g.setStroke(new BasicStroke((float)(2/zoom),BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(curve(w));
            }
            if(wireFrom!=null&&pointer!=null&&positions.containsKey(wireFrom)){
                var a=jackAt(project().node(wireFrom),false,52);var b=world(pointer);double bend=Math.max(45,Math.abs(a.x-b.getX())*.45);
                g.setColor(Theme.ACCENT);g.setStroke(new BasicStroke((float)(2/zoom)));g.draw(new CubicCurve2D.Double(a.x,a.y,a.x+bend,a.y,b.getX()-bend,b.getY(),b.getX(),b.getY()));
            }
            for(var n:project().nodes()){
                var r=bounds(n);Color c=color(n.kind());boolean selected=selectionIds.contains(n.id());
                g.setColor(new Color(24,34,46));g.fill(new RoundRectangle2D.Double(r.x,r.y,r.width,r.height,12,12));
                g.setColor(selected?c:Theme.BORDER);g.setStroke(new BasicStroke((float)((selected?2:1)/zoom)));g.draw(new RoundRectangle2D.Double(r.x,r.y,r.width,r.height,12,12));
                g.setColor(c);g.fill(new RoundRectangle2D.Double(r.x+1,r.y+1,r.width-2,4,4,4));
                if(zoom<.35)continue;
                g.setColor(Theme.TEXT);g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,13));String name=n.title();while(name.length()>1&&g.getFontMetrics().stringWidth(name)>W-20)name=name.substring(0,name.length()-1);g.drawString(name,(float)r.x+10,(float)r.y+23);
                g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,10));g.setColor(Theme.MUTED);g.drawString(n.kind()==BuilderProject.Kind.GL_VIEWPORT?"GLFW render thread":ExecutionPolicy.description(n.kind()),(float)r.x+10,(float)r.y+37);
                for(Jack j:jacks(n))port(g,j,c);
            }g.dispose();
            Graphics2D hud=(Graphics2D)graphics.create();
            if(marquee&&press!=null&&pointer!=null){int x=Math.min(press.x,pointer.x),y=Math.min(press.y,pointer.y),w=Math.abs(press.x-pointer.x),h=Math.abs(press.y-pointer.y);hud.setColor(new Color(100,180,220,45));hud.fillRect(x,y,w,h);hud.setColor(Theme.ACCENT);hud.drawRect(x,y,w,h);}
            hud.setColor(Theme.MUTED);hud.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,11));hud.drawString(String.format(Locale.ROOT,"%.0f%%  ·  wheel zoom  ·  Shift select  ·  F2 fit  ·  right-click menu",zoom*100),12,getHeight()-12);
            if(project().nodes().isEmpty()){hud.setColor(Theme.TEXT);hud.drawString("Drag a capability here, or right-click to add one.",20,30);}
            hud.dispose();
        }
    }
}
