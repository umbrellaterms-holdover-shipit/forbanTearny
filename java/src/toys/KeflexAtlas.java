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
    private byte[] material=FileCreature.sample(),original=material;
    private String name="Built-in specimen";
    private AtlasCabinet cabinet=new AtlasCabinet();private boolean cabinetWritable=true;
    private String ancestorId,materialRecipe="Imported material";
    private final CardLayout experiences=new CardLayout();private final JPanel experienceDeck=new JPanel(experiences);
    private JPanel labTools,cabinetPanel;private Prism prism;private Expedition expedition;private boolean inPrism=true;
    private final DefaultListModel<AtlasCabinet.Specimen> cabinetModel=new DefaultListModel<>();
    private final JList<AtlasCabinet.Specimen> cabinetList=new JList<>(cabinetModel);
    private Group active;
    private JComponent root;
    private boolean changing,loading,restoring;
    private int nextId=1;
    private byte[] bankB="The moon is a borrowed lantern.".getBytes(java.nio.charset.StandardCharsets.UTF_8),bankC=new byte[]{0,1,3,7,15,31,63,127,(byte)255};
    private long generation;
    private final java.util.Random discoveryRandom=new java.util.Random();
    private Path discoveryFolder;
    private final PondAudio creatureAudio=new PondAudio(this::audioStatus);
    private final Timer creatureClock=new Timer(33,e->{for(Pane p:panes)if(p.creature!=null)p.creature.tick();if(prism!=null)prism.creature.tick();});
    private final Timer clock=new Timer(250,e->tickFeedback());
    private int sweepStride=1;
    private final Timer sweep=new Timer(200,e->moveOffset(sweepStride));
    private enum Side { TAB, LEFT, RIGHT, ABOVE, BELOW }
    public static void main(String[] args){SwingUtilities.invokeLater(KeflexAtlas::openWindow);}
    public static void openWindow(){
        Theme.install();JFrame f=new JFrame("Keflex Atlas");f.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        KeflexAtlas atlas=new KeflexAtlas(f);f.setContentPane(atlas);
        UsageTelemetry.register(f);
        f.addWindowListener(new WindowAdapter(){@Override public void windowClosing(WindowEvent e){atlas.sweep.stop();atlas.clock.stop();atlas.creatureClock.stop();atlas.expedition.stop();atlas.saveLayout();}@Override public void windowClosed(WindowEvent e){atlas.sweep.stop();atlas.clock.stop();atlas.creatureClock.stop();atlas.expedition.stop();atlas.creatureAudio.close();}});
        f.setSize(1240,820);f.setMinimumSize(new Dimension(650,480));f.setLocationByPlatform(true);f.setVisible(true);atlas.creatureClock.start();
    }
    private KeflexAtlas(JFrame f){
        super(new BorderLayout(0,8));frame=f;setBackground(AtlasChrome.BG);setBorder(BorderFactory.createEmptyBorder(10,12,10,12));workspace.setBackground(AtlasChrome.BG);
        JPanel top=new JPanel(new BorderLayout(0,6));top.setOpaque(false);
        JPanel head=new JPanel(new BorderLayout());head.setOpaque(false);
        JLabel title=new JLabel("Keflex Atlas",new AtlasChrome.Mark(),SwingConstants.LEFT);title.setFont(new Font(Font.SERIF,Font.PLAIN,29));title.setForeground(AtlasChrome.INK);
        JLabel subtitle=new JLabel("INTERPRETATION STUDIO");subtitle.setFont(new Font(Font.SANS_SERIF,Font.BOLD,10));subtitle.setForeground(AtlasChrome.MUTED);
        JPanel identity=new JPanel(new BorderLayout(9,0));identity.setOpaque(false);identity.add(title);identity.add(subtitle,BorderLayout.SOUTH);head.add(identity,BorderLayout.WEST);
        JPanel headActions=AtlasChrome.row();headActions.add(AtlasChrome.button("Save layout",()->act("atlas-layout-save",()->{if(!saveLayout())throw new IllegalStateException("Layout save failed");})));
        headActions.add(AtlasChrome.button("Cabinet",()->act("atlas-cabinet-toggle",()->{cabinetPanel.setVisible(!cabinetPanel.isVisible());revalidate();})));
        headActions.add(AtlasChrome.button("Prism",()->act("atlas-prism",()->switchExperience(true))));headActions.add(AtlasChrome.button("Expedition",()->act("atlas-expedition",this::showExpedition)));headActions.add(AtlasChrome.button("Laboratory",()->act("atlas-lab",()->switchExperience(false))));
        JButton shelfButton=AtlasChrome.button("Shelf ▾",()->{});shelfButton.addActionListener(e->shelfMenu(shelfButton));headActions.add(shelfButton);
        headActions.add(AtlasChrome.button("Settings",()->shared.PlaygroundSettings.show(frame)));head.add(headActions,BorderLayout.EAST);
        JPanel dock=AtlasChrome.row();
        dock.add(AtlasChrome.section("MATERIAL",AtlasChrome.button("Open A",()->open(0)),AtlasChrome.button("B",()->open(1)),AtlasChrome.button("C",()->open(2)),
            AtlasChrome.button("Sample",()->install(FileCreature.sample(),"Built-in specimen")),AtlasChrome.button("Discover",this::discoverFile),AtlasChrome.button("Rewind",()->act("rewind",()->{material=original;materialRecipe="Rewind";setOffset(0);refresh();}))));
        offset.setPreferredSize(new Dimension(112,24));offset.setOpaque(false);
        JToggleButton play=new JToggleButton("Sweep");AtlasChrome.style(play);play.addActionListener(e->act("atlas-sweep",()->{if(play.isSelected())sweep.start();else sweep.stop();}));
        dock.add(AtlasChrome.section("CURSOR",AtlasChrome.button("−",()->act("atlas-offset",()->moveOffset(-1))),offset,AtlasChrome.button("+",()->act("atlas-offset",()->moveOffset(1))),play,count));
        text.setPreferredSize(new Dimension(165,26));dock.add(AtlasChrome.section("CONDITION",text,AtlasChrome.button("Ingest",()->act("ingest",()->{
            material=KeflexBits.ingest(material,NativeKeflex.strand(text.getText()),offset.getValue());materialRecipe="Text ingestion";setOffset(offset.getValue());refresh();
        })),AtlasChrome.button("Apply",()->act("render",this::refresh))));
        JToggleButton runClock=new JToggleButton("Run");AtlasChrome.style(runClock);runClock.addActionListener(e->act("atlas-feedback-run",()->{if(runClock.isSelected())clock.start();else clock.stop();}));
        dock.add(AtlasChrome.section("FEEDBACK",AtlasChrome.button("Step",()->act("atlas-feedback-step",this::tickFeedback)),runClock,AtlasChrome.button("Reset",()->act("atlas-feedback-reset",this::resetFeedback)),AtlasChrome.button("Timing",this::timing)));
        JPanel palette=AtlasChrome.row();JButton all=AtlasChrome.button("+ Lens",()->{});all.addActionListener(e->lensMenu(all));palette.add(all);
        for(var lens:List.of(KeflexLenses.Lens.ANATOMY,KeflexLenses.Lens.TURTLE,KeflexLenses.Lens.PLANES,KeflexLenses.Lens.UNIFORM,KeflexLenses.Lens.RGB,KeflexLenses.Lens.SPECTRUM,KeflexLenses.Lens.SPACE_WALK,KeflexLenses.Lens.HEIGHT_FIELD,KeflexLenses.Lens.VOXEL_FIELD)){
            JLabel tile=AtlasChrome.grip(lens.toString());tile.setToolTipText("Click to add a tab; drag to any pane edge to split.");bindDrag(tile,null,lens);palette.add(tile);
        }
        JPanel strips=new JPanel(new BorderLayout(0,0));strips.setOpaque(false);strips.add(AtlasChrome.strip(dock),BorderLayout.NORTH);strips.add(AtlasChrome.strip(palette),BorderLayout.SOUTH);
        top.add(head,BorderLayout.NORTH);top.add(strips,BorderLayout.CENTER);labTools=strips;
        status.setForeground(AtlasChrome.MUTED);status.setFont(AtlasChrome.SMALL);add(top,BorderLayout.NORTH);
        loadCabinet();cabinetPanel=buildCabinet();add(cabinetPanel,BorderLayout.WEST);
        prism=new Prism();expedition=new Expedition();experienceDeck.add(prism,"prism");experienceDeck.add(expedition,"expedition");experienceDeck.add(workspace,"lab");add(experienceDeck,BorderLayout.CENTER);add(status,BorderLayout.SOUTH);
        labTools.setVisible(false);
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
    private void shelfMenu(JComponent anchor){
        JPopupMenu m=new JPopupMenu();
        JMenuItem publish=new JMenuItem("Place current material on shelf");publish.addActionListener(e->act("material-shelf-publish",()->publishShelf(name,material,offset.getValue())));m.add(publish);
        JMenuItem collect=new JMenuItem("Place selected Cabinet specimen on shelf");collect.addActionListener(e->act("material-shelf-publish",()->{
            var s=cabinetList.getSelectedValue();if(s==null)throw new IllegalStateException("No specimen selected");publishShelf(s.name(),s.bytes(),s.offset());
        }));m.add(collect);
        JMenuItem receive=new JMenuItem("Open shelf material in Prism");receive.addActionListener(e->act("material-shelf-read",this::receiveShelf));m.add(receive);
        m.show(anchor,0,anchor.getHeight());
    }
    private void publishShelf(String label,byte[] bytes,int at){
        try{MaterialShelf.publish(new MaterialShelf.Material(MaterialShelf.label(label),"Keflex Atlas",bytes,at));status.setText("Material placed on shared shelf.");}
        catch(java.io.IOException e){throw new IllegalStateException("Shelf write failed",e);}
    }
    private void receiveShelf(){
        try{
            var item=MaterialShelf.read();byte[] bytes=item.bytes();install(bytes,item.name());setOffset(item.offset());materialRecipe="Shelf from "+item.origin();
            for(var s:cabinet.all())if(s.offset()==item.offset()&&s.size()==bytes.length&&java.util.Arrays.equals(s.bytes(),bytes)){ancestorId=s.id();break;}
            switchExperience(true);status.setText("Shelf material opened from "+item.origin());
        }catch(java.io.IOException e){throw new IllegalStateException("Shelf unavailable",e);}
    }
    private static Path cabinetPath(){return Path.of(System.getProperty("user.home"),".forbantearny","atlas-cabinet.bin");}
    private void loadCabinet(){
        try{cabinet=AtlasCabinet.load(cabinetPath());}
        catch(Exception ex){cabinetWritable=false;UsageTelemetry.reportFailure(frame,"atlas-cabinet-load",ex);}
    }
    private void switchExperience(boolean usePrism){
        if(expedition!=null)expedition.stop();inPrism=usePrism;labTools.setVisible(!usePrism);experiences.show(experienceDeck,usePrism?"prism":"lab");
        refresh();revalidate();repaint();
    }
    private void showExpedition(){
        inPrism=false;labTools.setVisible(false);experiences.show(experienceDeck,"expedition");
        revalidate();repaint();if(!expedition.hasDiscoveries())expedition.request(false);
    }
    private void rebuildCabinet(){
        cabinetModel.clear();for(var s:cabinet.all())cabinetModel.addElement(s);
        if(cabinetModel.size()>0)cabinetList.setSelectedIndex(cabinetModel.size()-1);
    }
    private JPanel buildCabinet(){
        JPanel p=new JPanel(new BorderLayout(0,8));p.setPreferredSize(new Dimension(218,300));p.setBackground(AtlasChrome.PANEL);p.setBorder(BorderFactory.createEmptyBorder(12,10,10,10));
        JLabel title=new JLabel("The Cabinet");title.setFont(new Font(Font.SERIF,Font.PLAIN,23));title.setForeground(AtlasChrome.INK);
        JLabel hint=new JLabel(cabinetWritable?"A collection of forms":"Cabinet unreadable · read-only");hint.setForeground(AtlasChrome.MUTED);hint.setFont(AtlasChrome.SMALL);
        JPanel head=new JPanel(new GridLayout(0,1,0,4));head.setOpaque(false);head.add(title);head.add(hint);p.add(head,BorderLayout.NORTH);
        cabinetList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);cabinetList.setBackground(AtlasChrome.BG);cabinetList.setForeground(AtlasChrome.INK);cabinetList.setFixedCellHeight(66);
        cabinetList.setCellRenderer((list,s,index,selected,focus)->{
            JPanel card=new JPanel(new BorderLayout(8,2));card.setBorder(BorderFactory.createEmptyBorder(6,5,6,5));card.setBackground(selected?new Color(33,64,69):AtlasChrome.BG);
            JLabel emblem=new JLabel(new SpecimenIcon(s.id()));card.add(emblem,BorderLayout.WEST);
            JPanel labels=new JPanel(new GridLayout(0,1));labels.setOpaque(false);JLabel label=new JLabel(s.name());label.setForeground(AtlasChrome.INK);label.setFont(new Font(Font.SERIF,Font.PLAIN,16));labels.add(label);
            JLabel meta=new JLabel(s.size()+" B · byte "+s.offset());meta.setForeground(AtlasChrome.MUTED);meta.setFont(AtlasChrome.SMALL);labels.add(meta);
            JLabel family=new JLabel(s.parents().isEmpty()?"Origin":s.parents().size()==1?"Descendant":"Hybrid");family.setForeground(AtlasChrome.ACCENT);family.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,10));labels.add(family);
            card.add(labels);card.setToolTipText(s.recipe());return card;
        });
        cabinetList.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()==2)act("atlas-cabinet-open",()->openCabinet(cabinetList.getSelectedValue()));}});
        cabinetList.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"open");cabinetList.getActionMap().put("open",new AbstractAction(){public void actionPerformed(ActionEvent e){act("atlas-cabinet-open",()->openCabinet(cabinetList.getSelectedValue()));}});
        JScrollPane scroll=new JScrollPane(cabinetList);scroll.setBorder(null);p.add(scroll);
        JPanel buttons=new JPanel(new GridLayout(0,1,3,3));buttons.setOpaque(false);
        buttons.add(AtlasChrome.button("Keep current material",()->act("atlas-cabinet-keep",()->keepCurrent())));
        buttons.add(AtlasChrome.button("Open in Prism",()->act("atlas-cabinet-open",()->openCabinet(cabinetList.getSelectedValue()))));
        buttons.add(AtlasChrome.button("Family",()->act("atlas-cabinet-family",this::family)));
        buttons.add(AtlasChrome.button("Export material…",()->act("atlas-cabinet-export",this::exportCabinet)));
        buttons.add(AtlasChrome.button("Remove leaf…",()->act("atlas-cabinet-remove",this::removeCabinet)));
        p.add(buttons,BorderLayout.SOUTH);rebuildCabinet();return p;
    }
    private static final class SpecimenIcon implements Icon{
        final int seed;SpecimenIcon(String id){seed=id.hashCode();}
        public int getIconWidth(){return 42;}public int getIconHeight(){return 42;}
        public void paintIcon(Component c,Graphics graphics,int x,int y){
            Graphics2D g=(Graphics2D)graphics.create();g.translate(x,y);g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            Color col=Color.getHSBColor((seed&65535)/65536f,.46f,.88f);g.setColor(new Color(col.getRed(),col.getGreen(),col.getBlue(),30));g.fillOval(1,1,40,40);g.setColor(col);
            g.setStroke(new BasicStroke(1.25f));java.util.Random random=new java.util.Random(seed);for(int i=0;i<7;i++){
                double a=i*2*Math.PI/7,r=9+random.nextInt(9);Path2D path=new Path2D.Double();path.moveTo(21,21);path.quadTo(21+Math.cos(a+.5)*r/2,21+Math.sin(a+.5)*r/2,21+Math.cos(a)*r,21+Math.sin(a)*r);g.draw(path);
            }g.fillOval(18,18,6,6);g.dispose();
        }
    }
    private void keepCurrent(){keepBytes(material,offset.getValue(),name,materialRecipe,ancestorId==null?List.of():List.of(ancestorId));}
    private void keepBytes(byte[] bytes,int at,String suggested,String recipe,List<String> parents){
        if(!cabinetWritable){status.setText("Cabinet is read-only; existing file preserved.");return;}
        String title=JOptionPane.showInputDialog(frame,"Name this specimen",suggested.length()>160?suggested.substring(0,160):suggested);
        if(title==null||title.isBlank())return;title=title.strip();
        persistSpecimen(title,bytes,at,parents,recipe);
    }
    private void persistSpecimen(String title,byte[] bytes,int at,List<String> parents,String recipe){
        if(!cabinetWritable)throw new IllegalStateException("Cabinet is read-only");
        AtlasCabinet.Specimen s=cabinet.keep(title,bytes,at,parents,recipe);
        try{cabinet.save(cabinetPath());}
        catch(java.io.IOException e){cabinet.remove(s.id());UsageTelemetry.reportFailure(frame,"atlas-cabinet-save",e);throw new IllegalStateException("Cabinet write failed",e);}
        rebuildCabinet();cabinetList.setSelectedValue(s,true);status.setText("Kept "+s.name()+" in the Cabinet.");
    }
    private void openCabinet(AtlasCabinet.Specimen s){
        if(s==null)return;
        original=s.bytes();material=original;name=s.name();ancestorId=s.id();materialRecipe="Reopened specimen";
        setOffset(s.offset());switchExperience(true);
    }
    private void family(){
        var s=cabinetList.getSelectedValue();if(s==null)return;
        StringBuilder out=new StringBuilder(s.name()).append("\n").append(s.recipe()).append("\n\nParents:\n");
        for(String id:s.parents()){var parent=cabinet.get(id);if(parent!=null)out.append("  ").append(parent.name()).append("\n");}
        if(s.parents().isEmpty())out.append("  (origin)\n");
        out.append("\nChildren:\n");for(var child:cabinet.all())if(child.parents().contains(s.id()))out.append("  ").append(child.name()).append("\n");
        JTextArea area=new JTextArea(out.toString(),12,28);area.setEditable(false);JOptionPane.showMessageDialog(frame,new JScrollPane(area),"Specimen family",JOptionPane.PLAIN_MESSAGE);
    }
    private void exportCabinet(){
        var s=cabinetList.getSelectedValue();if(s==null)return;JFileChooser chooser=new JFileChooser();chooser.setSelectedFile(new java.io.File("atlas-specimen.bin"));
        if(chooser.showSaveDialog(frame)!=JFileChooser.APPROVE_OPTION)return;
        try{Files.write(chooser.getSelectedFile().toPath(),s.bytes(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);}
        catch(java.io.IOException e){UsageTelemetry.reportFailure(frame,"atlas-cabinet-export",e);throw new IllegalStateException("Export failed",e);}
    }
    private void removeCabinet(){
        var s=cabinetList.getSelectedValue();if(s==null||!cabinetWritable)return;
        if(JOptionPane.showConfirmDialog(frame,"Remove "+s.name()+"? Its exported files are not affected.","Remove specimen",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        if(!cabinet.remove(s.id())){status.setText("Keep parents of existing specimens.");return;}
        try{cabinet.save(cabinetPath());}
        catch(java.io.IOException e){loadCabinet();rebuildCabinet();UsageTelemetry.reportFailure(frame,"atlas-cabinet-save",e);throw new IllegalStateException("Cabinet write failed",e);}
        if(s.id().equals(ancestorId))ancestorId=null;rebuildCabinet();
    }
    private final class Expedition extends JPanel{
        final JLabel message=new JLabel("Look around. Keep what catches your eye.");
        final JComboBox<String> sourceChoice=new JComboBox<>(new String[]{"Current material","Selected Cabinet specimen","Chosen local folder"});
        final JCheckBox mutation=new JCheckBox("Small mutations",true);
        final JToggleButton wander=new JToggleButton("Wander");
        final DiscoveryCard[] cards=new DiscoveryCard[AtlasExpedition.CARDS];
        final Timer timer=new Timer(5000,e->request(true));
        SwingWorker<List<Encounter>,Void> worker;
        Path folder;
        long epoch;
        final KeflexLenses.Lens[] forms={KeflexLenses.Lens.TURTLE,KeflexLenses.Lens.RGB,KeflexLenses.Lens.SPACE_WALK,
            KeflexLenses.Lens.AUTOMATON,KeflexLenses.Lens.HEIGHT_FIELD,KeflexLenses.Lens.SPECTRUM};
        record Encounter(AtlasExpedition.Discovery region,String source,String parent,long origin,KeflexLenses.Lens lens,KeflexLenses.View view){}
        Expedition(){
            super(new BorderLayout(0,8));setBackground(AtlasChrome.BG);setBorder(BorderFactory.createEmptyBorder(3,10,3,3));
            JPanel header=new JPanel(new BorderLayout(0,5));header.setOpaque(false);
            JLabel title=new JLabel("The Expedition");title.setFont(new Font(Font.SERIF,Font.PLAIN,28));title.setForeground(AtlasChrome.INK);header.add(title,BorderLayout.NORTH);
            JPanel controls=AtlasChrome.row();controls.add(sourceChoice);controls.add(AtlasChrome.button("Folder…",this::chooseFolder));mutation.setOpaque(false);controls.add(mutation);
            controls.add(AtlasChrome.button("Explore",()->request(false)));AtlasChrome.style(wander);wander.addActionListener(e->act("atlas-expedition-wander",()->{
                if(wander.isSelected()){request(false);timer.start();}else timer.stop();
            }));controls.add(wander);header.add(AtlasChrome.strip(controls),BorderLayout.CENTER);message.setForeground(AtlasChrome.MUTED);header.add(message,BorderLayout.SOUTH);add(header,BorderLayout.NORTH);
            JPanel gallery=new JPanel(new GridLayout(2,3,8,8));gallery.setOpaque(false);
            for(int i=0;i<cards.length;i++){cards[i]=new DiscoveryCard(forms[i]);gallery.add(cards[i]);}
            add(gallery,BorderLayout.CENTER);
            JLabel foot=new JLabel("Hold preserves a discovery while wandering. Open in Prism to touch it; Keep saves its exact material.");
            foot.setForeground(AtlasChrome.MUTED);foot.setFont(AtlasChrome.SMALL);add(foot,BorderLayout.SOUTH);
            sourceChoice.addActionListener(e->{if(sourceChoice.getSelectedIndex()==2&&folder==null)chooseFolder();});
        }
        boolean hasDiscoveries(){for(var card:cards)if(card.encounter!=null)return true;return false;}
        void stop(){timer.stop();wander.setSelected(false);epoch++;if(worker!=null){worker.cancel(true);worker=null;}}
        void chooseFolder(){
            JFileChooser chooser=new JFileChooser();chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);if(folder!=null)chooser.setCurrentDirectory(folder.toFile());
            if(chooser.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION){folder=chooser.getSelectedFile().toPath();if(sourceChoice.getSelectedIndex()!=2)sourceChoice.setSelectedIndex(2);act("atlas-expedition-folder",()->{});}
            else if(folder==null)sourceChoice.setSelectedIndex(0);
        }
        void request(boolean background){
            if(worker!=null)return;
            boolean any=false;boolean[] replace=new boolean[cards.length];for(int i=0;i<cards.length;i++){replace[i]=!cards[i].hold.isSelected();any|=replace[i];}if(!any){message.setText("All discoveries are held.");return;}
            int choice=sourceChoice.getSelectedIndex();
            AtlasCabinet.Specimen selected=choice==1?cabinetList.getSelectedValue():null;
            if(choice==1&&selected==null){message.setText("Select a specimen in the Cabinet.");return;}
            if(choice==2&&folder==null){message.setText("Choose a local folder first.");return;}
            final byte[] bytes=choice==1?selected.bytes():material;
            final int at=choice==1?selected.offset():offset.getValue();
            final String label=choice==1?selected.name():name;
            final String parent=choice==1?selected.id():ancestorId;
            final Path selectedFolder=folder;final boolean mutate=mutation.isSelected();final long seed=discoveryRandom.nextLong(),ticket=++epoch,start=System.nanoTime();
            message.setText("Unfolding six possible forms…");
            worker=new SwingWorker<List<Encounter>,Void>(){
                protected List<Encounter> doInBackground()throws Exception{
                    byte[] data=bytes;int pos=at;String title=label,pid=parent;long base=0;
                    if(choice==2){java.util.Random rng=new java.util.Random(seed);Path path=FilePond.randomFile(selectedFolder,rng);
                        var g=FilePond.read(path,rng.nextLong(Files.size(path)));data=g.bytes();pos=0;title=g.name();pid=null;base=g.start();}
                    var regions=AtlasExpedition.sample(data,pos,mutate,seed);
                    List<Encounter> found=new ArrayList<>();
                    for(int i=0;i<regions.size();i++){if(isCancelled())break;var d=regions.get(i);var lens=forms[i];var v=KeflexLenses.evaluate(lens,d.bytes(),0,128,"");found.add(new Encounter(d,title,pid,base,lens,v));}
                    return found;
                }
                protected void done(){
                    if(ticket!=epoch)return;worker=null;if(isCancelled()||!frame.isDisplayable())return;boolean ok=false;
                    try{var results=get();for(int i=0;i<results.size();i++)if(replace[i]&&!cards[i].hold.isSelected())cards[i].set(results.get(i));
                        message.setText("Six windows into material · hold what interests you");ok=true;}
                    catch(Exception ex){UsageTelemetry.reportBackgroundFailure(frame,"atlas-expedition-sample",ex);message.setText("Could not explore this source.");}
                    finally{UsageTelemetry.nativeOperation(frame,"atlas-expedition-sample",background,ok,(System.nanoTime()-start)/1000000);}
                }
            };worker.execute();
        }
        final class DiscoveryCard extends JPanel{
            Encounter encounter;
            final JToggleButton hold=new JToggleButton("Hold");
            final JLabel title=new JLabel(),meta=new JLabel("Waiting for a discovery");
            final Plot plot=new Plot();final AtlasSpaceCanvas space;
            DiscoveryCard(KeflexLenses.Lens lens){
                super(new BorderLayout(0,5));setBackground(AtlasChrome.PANEL);setBorder(BorderFactory.createEmptyBorder(7,7,6,7));
                title.setText(lens.toString());title.setForeground(AtlasChrome.INK);title.setFont(new Font(Font.SERIF,Font.PLAIN,17));meta.setForeground(AtlasChrome.MUTED);meta.setFont(AtlasChrome.SMALL);
                JPanel header=new JPanel(new GridLayout(0,1));header.setOpaque(false);header.add(title);header.add(meta);add(header,BorderLayout.NORTH);
                space=lens==KeflexLenses.Lens.SPACE_WALK?new AtlasSpaceCanvas(AtlasSpatial.Shape.WALK,()->UsageTelemetry.nativeInput(frame),()->{}):
                    lens==KeflexLenses.Lens.HEIGHT_FIELD?new AtlasSpaceCanvas(AtlasSpatial.Shape.TERRAIN,()->UsageTelemetry.nativeInput(frame),()->{}):null;
                add(space==null?plot:space,BorderLayout.CENTER);
                plot.addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){UsageTelemetry.nativeInput(frame);}});
                JPanel tools=AtlasChrome.row();AtlasChrome.style(hold);hold.addActionListener(e->act("atlas-expedition-hold",()->{}));tools.add(hold);
                tools.add(AtlasChrome.button("Open",()->act("atlas-expedition-open",this::open)));
                tools.add(AtlasChrome.button("Keep",()->act("atlas-expedition-keep",this::keep)));tools.add(AtlasChrome.button("Shelf",()->act("material-shelf-publish",()->{if(encounter!=null)publishShelf(suggested(),encounter.region().bytes(),0);})));add(AtlasChrome.strip(tools),BorderLayout.SOUTH);
            }
            void set(Encounter e){
                encounter=e;var d=e.region();
                title.setText(e.lens().toString());title.setToolTipText(e.source());
                meta.setText(d.distinct()+" byte values · "+String.format(Locale.ROOT,"%.2f",d.entropy())+" bits");
                meta.setToolTipText(e.source()+" · region start "+d.sourceOffset()+(d.changedBit()>=0?" · bit "+d.changedBit()+" changed":""));
                plot.view=e.view();plot.repaint();if(space!=null)space.install(e.view());
            }
            String suggested(){return encounter.lens()+" · "+encounter.source();}
            String recipe(){return "Expedition region "+encounter.region().sourceOffset()+(encounter.region().changedBit()>=0?" · bit "+encounter.region().changedBit()+" flipped":"");}
            void open(){
                if(encounter==null)return;
                var e=encounter;install(e.region().bytes(),suggested());ancestorId=e.parent()!=null&&cabinet.get(e.parent())!=null?e.parent():null;materialRecipe=recipe();switchExperience(true);
            }
            void keep(){
                if(encounter==null)return;var e=encounter;String n=suggested();if(n.length()>160)n=n.substring(0,160);
                List<String> parents=e.parent()!=null&&cabinet.get(e.parent())!=null?List.of(e.parent()):List.of();
                persistSpecimen(n,e.region().bytes(),0,parents,recipe());hold.setSelected(true);message.setText("Discovery kept in the Cabinet.");
            }
        }
    }
    private final class Prism extends JPanel{
        final AtlasCreatureCanvas creature=new AtlasCreatureCanvas(index->{
            UsageTelemetry.nativeInput(frame);act("atlas-prism-organ",()->{
                if(prism.creature.organ()!=null){prism.inspectAt=prism.creature.organ().address();prism.updateBits();}
            });
        });
        final AtlasSpaceCanvas geometry=new AtlasSpaceCanvas(AtlasSpatial.Shape.WALK,()->UsageTelemetry.nativeInput(frame),()->{});
        final Plot pattern=new Plot(),waveform=new Plot();
        final JLabel title=new JLabel(),summary=new JLabel();
        final JButton[] bits=new JButton[8];
        final JSpinner byteAt=new JSpinner(new SpinnerNumberModel(0,0,0,1));
        boolean syncing;int inspectAt=-1,lastStart=-1;byte[] lastMaterial;
        Prism(){
            super(new BorderLayout(0,8));setBackground(AtlasChrome.BG);setBorder(BorderFactory.createEmptyBorder(3,10,3,3));
            JPanel header=new JPanel(new BorderLayout(6,6));header.setOpaque(false);
            JPanel identity=new JPanel(new GridLayout(0,1));identity.setOpaque(false);title.setForeground(AtlasChrome.INK);title.setFont(new Font(Font.SERIF,Font.PLAIN,25));summary.setForeground(AtlasChrome.MUTED);summary.setFont(AtlasChrome.SMALL);identity.add(title);identity.add(summary);header.add(identity,BorderLayout.NORTH);
            JPanel controls=AtlasChrome.row();controls.add(AtlasChrome.button("Discover",KeflexAtlas.this::discoverFile));controls.add(AtlasChrome.button("Open file",()->open(0)));controls.add(AtlasChrome.button("Sample",()->install(FileCreature.sample(),"Built-in specimen")));controls.add(AtlasChrome.button("Keep",()->act("atlas-cabinet-keep",KeflexAtlas.this::keepCurrent)));
            controls.add(AtlasChrome.button("←",()->act("atlas-offset",()->moveOffset(-1))));controls.add(byteAt);controls.add(AtlasChrome.button("→",()->act("atlas-offset",()->moveOffset(1))));
            byteAt.addChangeListener(e->{if(!syncing){setOffset((int)byteAt.getValue());refresh();}});
            header.add(AtlasChrome.strip(controls),BorderLayout.CENTER);
            JPanel bitRow=AtlasChrome.row();JLabel label=new JLabel("BYTE   ·   touch to transform");label.setForeground(AtlasChrome.MUTED);bitRow.add(label);
            for(int i=0;i<8;i++){int bit=7-i;bits[i]=AtlasChrome.button("0",()->act("atlas-prism-bit",()->{
                byte[] next=material.clone();FileCreature.flip(next,inspectAt>=0?inspectAt:offset.getValue(),bit);material=next;lastMaterial=next;materialRecipe="Bit mutation";refresh();
            }));bitRow.add(bits[i]);}header.add(AtlasChrome.strip(bitRow),BorderLayout.SOUTH);add(header,BorderLayout.NORTH);
            JPanel grid=new JPanel(new GridLayout(2,2,7,7));grid.setOpaque(false);grid.add(manifest("LIVING FORM",creature));grid.add(manifest("SPATIAL FORM",geometry));grid.add(manifest("COLOR FORM",pattern));grid.add(manifest("SIGNAL FORM",waveform));add(grid);
            JPanel bottom=AtlasChrome.row();bottom.add(AtlasChrome.button("Sound",()->act("atlas-creature-sound",()->{if(creature.motion()!=null&&!creatureAudio.emit(creature.motion(),creature.selected(),500,500))throw new IllegalStateException("Audio unavailable");})));
            bottom.add(AtlasChrome.button("Rewind",()->act("rewind",()->{material=original;materialRecipe="Rewind";refresh();})));bottom.add(AtlasChrome.button("Fit geometry",()->act("atlas-fit",geometry::fit)));add(bottom,BorderLayout.SOUTH);
        }
        JPanel manifest(String caption,JComponent view){
            JPanel card=new JPanel(new BorderLayout(0,4));card.setBackground(AtlasChrome.PANEL);card.setBorder(BorderFactory.createEmptyBorder(5,6,6,6));
            JLabel label=new JLabel(caption);label.setForeground(AtlasChrome.MUTED);label.setFont(new Font(Font.SANS_SERIF,Font.BOLD,10));card.add(label,BorderLayout.NORTH);card.add(view);return card;
        }
        void updateBits(){int at=inspectAt>=0?inspectAt:offset.getValue();summary.setText("One material · four manifestations · editing byte "+at+" / "+material.length);for(int i=0;i<8;i++){boolean on=((material[at]>>>(7-i))&1)!=0;bits[i].setText(on?"1":"0");bits[i].setSelected(on);}}
        void update(){
            int at=offset.getValue();title.setText(name);summary.setText("One material · four manifestations · "+material.length+" bytes");
            syncing=true;try{((SpinnerNumberModel)byteAt.getModel()).setMaximum(material.length-1);byteAt.setValue(at);}finally{syncing=false;}
            if(lastStart!=at||lastMaterial!=material){inspectAt=-1;lastStart=at;lastMaterial=material;}updateBits();
            creature.install(material,at);
            geometry.install(KeflexLenses.evaluate(KeflexLenses.Lens.SPACE_WALK,material,at,128,""));
            pattern.view=KeflexLenses.evaluate(KeflexLenses.Lens.RGB,material,at,144,"");pattern.repaint();
            waveform.view=KeflexLenses.evaluate(KeflexLenses.Lens.BYTES,material,at,128,"");waveform.repaint();
        }
    }
    private void audioStatus(boolean ok){SwingUtilities.invokeLater(()->{if(frame.isDisplayable()){UsageTelemetry.nativeOperation(frame,"atlas-creature-audio",true,ok,0);if(!ok)status.setText("Audio device unavailable.");}});}
    private void act(String op,Runnable r){
        long start=System.nanoTime();boolean ok=false;
        try{r.run();ok=true;}catch(RuntimeException e){UsageTelemetry.reportFailure(frame,op,e);status.setText("Operation failed: "+e.getClass().getSimpleName());}
        finally{UsageTelemetry.nativeOperation(frame,op,false,ok,(System.nanoTime()-start)/1000000);}
    }
    private void timing(){
        JSpinner speed=new JSpinner(new SpinnerNumberModel(sweep.getDelay(),40,5000,10));
        JSpinner stride=new JSpinner(new SpinnerNumberModel(sweepStride,1,65536,1));
        JSpinner feedback=new JSpinner(new SpinnerNumberModel(clock.getDelay(),40,5000,10));
        JPanel p=new JPanel(new GridLayout(0,1,4,4));p.add(Theme.caption("Offset sweep interval (ms)"));p.add(speed);p.add(Theme.caption("Bytes per sweep step"));p.add(stride);p.add(Theme.caption("Feedback interval (ms)"));p.add(feedback);
        if(JOptionPane.showConfirmDialog(frame,p,"Atlas timing",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)
            act("atlas-timing",()->{sweep.setDelay((int)speed.getValue());sweep.setInitialDelay(sweep.getDelay());sweepStride=(int)stride.getValue();clock.setDelay((int)feedback.getValue());clock.setInitialDelay(clock.getDelay());});
    }
    private void moveOffset(int delta){if(!loading){setOffset(Math.floorMod(offset.getValue()+delta,material.length));refresh();}}
    private void setOffset(int value){changing=true;try{offset.setMaximum(material.length-1);offset.setValue(Math.max(0,Math.min(value,material.length-1)));}finally{changing=false;}}
    private void install(byte[] bytes,String label){ancestorId=null;materialRecipe="Imported material";original=bytes;material=bytes;name=label;setOffset(0);refresh();}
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
    private void discoverFile(){
        if(loading)return;
        JFileChooser chooser=new JFileChooser();chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(discoveryFolder!=null)chooser.setCurrentDirectory(discoveryFolder.toFile());
        if(chooser.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return;
        discoveryFolder=chooser.getSelectedFile().toPath();Path folder=discoveryFolder;
        loading=true;status.setText("Choosing a file and a byte region…");long start=System.nanoTime();
        new SwingWorker<FilePond.Genome,Void>(){
            protected FilePond.Genome doInBackground()throws Exception{
                Path p=FilePond.randomFile(folder,discoveryRandom);
                return FilePond.read(p,discoveryRandom.nextLong(Files.size(p)));
            }
            protected void done(){
                loading=false;if(!frame.isDisplayable())return;boolean ok=false;
                try{var g=get();install(g.bytes(),g.name()+" / byte "+g.start()+" (region)");ok=true;}
                catch(Exception e){UsageTelemetry.reportBackgroundFailure(frame,"atlas-discover",e);status.setText("Could not discover an eligible file.");}
                finally{UsageTelemetry.nativeOperation(frame,"atlas-discover",true,ok,(System.nanoTime()-start)/1000000);}
            }
        }.execute();
    }
    private void refresh(){
        if(inPrism&&prism!=null)prism.update();
        status.setText(name+"  |  "+material.length+" bytes  |  offset "+offset.getValue()+"  |  B "+bankB.length+" B  /  C "+bankC.length+" B  |  clock "+generation+"  |  "+KeflexLenses.Lens.values().length+" lenses");
        Set<Pane> done=new HashSet<>();
        for(Pane p:List.copyOf(panes))evaluate(p,done);
        for(Pane p:panes)p.refreshOutputPreview();
    }
    private void evaluate(Pane p,Set<Pane> done){
        if(!done.add(p))return;
        if(!p.pinned&&!p.editing){if(p.source!=null&&!p.delayed)evaluate(p.source,done);if(p.mixMode!=AtlasMix.Mode.SINGLE&&p.second!=null)evaluate(p.second,done);}
        if(!p.editing&&(!p.pinned||p.plot.view==null))p.refresh();
    }
    private boolean cycle(Pane target,Pane source){
        return AtlasMix.reaches(source,target,p->{List<Pane> deps=new ArrayList<>();if(p.source!=null&&!p.delayed)deps.add(p.source);if(p.second!=null&&p.mixMode!=AtlasMix.Mode.SINGLE)deps.add(p.second);return deps;});
    }
    private byte[] bank(int bank){return bank==1?bankB:bank==2?bankC:material;}
    private byte[] primary(Pane p){
        if(p.source==null)return bank(p.bank);
        if(p.delayed)return p.memory==null?bank(p.bank):p.memory;
        return output(p.source);
    }
    private KeflexLenses.View outputView(Pane p){if(p.plot.view==null)throw new IllegalStateException("Upstream unavailable");return p.history.output(p.plot.view,p.outputMode);}
    private byte[] output(Pane p){return AtlasMaterial.encode(outputView(p),p.encoding);}
    private byte[] input(Pane p){
        byte[] a=primary(p);
        if(p.mixMode==AtlasMix.Mode.SINGLE&&p.gain==1)return a;
        byte[] b=p.mixMode==AtlasMix.Mode.SINGLE?null:p.second==null?bank(p.secondBank):output(p.second);
        return AtlasMix.process(a,b,p.mixMode,p.mixLength,p.mixWeight,p.gain);
    }
    private void configureMix(Pane p,AtlasMix.Mode mode,Pane second,int bank,int length,double weight,double gain){
        if(mode!=AtlasMix.Mode.SINGLE&&cycle(p,second))throw new IllegalArgumentException("Immediate mixer cycle");
        p.plot.trace.clear();p.history.clear();p.mixMode=mode;p.second=second;p.secondBank=bank;p.mixLength=length;p.mixWeight=weight;p.gain=gain;
        p.endEdit();p.pinned=false;p.pin.setSelected(false);p.pinnedBytes=null;refresh();
    }
    private void route(Pane target,Pane source,boolean delayed,int bank){
        if(!delayed&&cycle(target,source))throw new IllegalArgumentException("Immediate cycle");
        target.source=source;target.delayed=source!=null&&delayed;target.bank=bank;
        target.memory=target.delayed?bank(bank):null;target.plot.trace.clear();target.history.clear();target.endEdit();target.pinned=false;target.pin.setSelected(false);target.pinnedBytes=null;refresh();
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
        Map<Pane,byte[]> next=AtlasFeedback.capture(targets,p->output(p.source),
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
        try{Files.write(chooser.getSelectedFile().toPath(),output(p),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);ok=true;status.setText("New specimen exported.");}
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
            tabs.add(Map.ofEntries(Map.entry("id",p.id),Map.entry("lens",p.lens.name()),Map.entry("source",p.source==null?0:p.source.id),Map.entry("encoding",p.encoding.name()),Map.entry("bank",p.bank),Map.entry("delay",p.delayed),Map.entry("localOffset",p.localOffset),Map.entry("localCount",p.localCount),Map.entry("mixMode",p.mixMode.name()),Map.entry("second",p.second==null?0:p.second.id),Map.entry("secondBank",p.secondBank),Map.entry("mixLength",p.mixLength),Map.entry("mixWeight",p.mixWeight),Map.entry("gain",p.gain),Map.entry("trace",p.plot.trace.limit()),Map.entry("traceDecay",p.plot.decay),Map.entry("sensitivity",p.plot.sensitivity),Map.entry("fit",p.plot.fit),Map.entry("palette",p.plot.palette.name()),Map.entry("trailMode",p.plot.trailMode.name()),Map.entry("outputMode",p.outputMode.name()),Map.entry("historyLength",p.history.limit()),Map.entry("space",p.space==null?Map.of():Map.of("yaw",p.space.yaw,"pitch",p.space.pitch,"zoom",p.space.zoom,"panX",p.space.panX,"panY",p.space.panY,"threshold",p.space.threshold,"slice",p.space.slice,"wire",p.space.wire))));
        }
        return Map.of("tabs",tabs,"selected",Math.max(0,g.getSelectedIndex()));
    }
    private boolean saveLayout(){
        Path tmp=null;
        try{
            Map<String,Object> state=new LinkedHashMap<>();state.put("version",1);state.put("count",count.getValue());state.put("sweepDelay",sweep.getDelay());state.put("sweepStride",sweepStride);state.put("feedbackDelay",clock.getDelay());state.put("tree",describe(root));
            Path path=layoutPath();Files.createDirectories(path.getParent());tmp=Files.createTempFile(path.getParent(),"atlas-",".tmp");
            Files.writeString(tmp,Json.write(state));
            try{Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
            status.setText("Layout saved locally (specimen and text not saved).");return true;
        }catch(Exception e){UsageTelemetry.reportFailure(frame,"atlas-layout-save",e);status.setText("Could not save layout.");return false;}
        finally{if(tmp!=null)try{Files.deleteIfExists(tmp);}catch(java.io.IOException ignored){}}
    }
    private static int number(Object x){return Math.toIntExact(((Number)x).longValue());}
    private JComponent restoreNode(Object value,int depth,Map<Integer,Pane> ids,Map<Pane,Integer> links,Map<Pane,Integer> seconds){
        if(depth>24||!(value instanceof Map<?,?> m))throw new IllegalArgumentException("Bad layout");
        if(m.containsKey("split")){
            int orientation=number(m.get("split"));
            if(orientation!=JSplitPane.HORIZONTAL_SPLIT&&orientation!=JSplitPane.VERTICAL_SPLIT)throw new IllegalArgumentException("Bad split");
            JComponent a=restoreNode(m.get("first"),depth+1,ids,links,seconds),b=restoreNode(m.get("second"),depth+1,ids,links,seconds);
            JSplitPane split=new JSplitPane(orientation,a,b);split.setUI(new AtlasChrome.Split());split.setBorder(null);split.setDividerSize(7);split.setContinuousLayout(true);split.setResizeWeight(.5);split.setMinimumSize(new Dimension(0,0));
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
            p.outputMode=t.containsKey("outputMode")?AtlasHistory.Mode.valueOf((String)t.get("outputMode")):AtlasHistory.Mode.CURRENT;
            p.history.limit(t.containsKey("historyLength")?number(t.get("historyLength")):16);
            if(p.space!=null&&t.get("space") instanceof Map<?,?> s&&!s.isEmpty()){
                p.space.yaw=((Number)s.get("yaw")).doubleValue();p.space.pitch=Math.max(-1.55,Math.min(1.55,((Number)s.get("pitch")).doubleValue()));
                p.space.zoom=Math.max(.15,Math.min(12,((Number)s.get("zoom")).doubleValue()));p.space.panX=((Number)s.get("panX")).doubleValue();p.space.panY=((Number)s.get("panY")).doubleValue();
                p.space.threshold=Math.max(0,Math.min(1,((Number)s.get("threshold")).doubleValue()));p.space.slice=Math.max(-1,number(s.get("slice")));p.space.wire=Boolean.TRUE.equals(s.get("wire"));
            }
            p.plot.trace.limit(t.containsKey("trace")?number(t.get("trace")):0);
            p.plot.decay=t.containsKey("traceDecay")?((Number)t.get("traceDecay")).doubleValue():.13;
            p.plot.sensitivity=t.containsKey("sensitivity")?((Number)t.get("sensitivity")).doubleValue():1;
            p.plot.fit=!Boolean.FALSE.equals(t.get("fit"));p.plot.palette=t.containsKey("palette")?Plot.Palette.valueOf((String)t.get("palette")):Plot.Palette.LAGOON;
            p.plot.trailMode=t.containsKey("trailMode")?Plot.TrailMode.valueOf((String)t.get("trailMode")):Plot.TrailMode.FRAMES;
            if(p.plot.decay<0||p.plot.decay>1||p.plot.sensitivity<.1||p.plot.sensitivity>8)throw new IllegalArgumentException("Bad visual settings");
            p.mixMode=t.containsKey("mixMode")?AtlasMix.Mode.valueOf((String)t.get("mixMode")):AtlasMix.Mode.SINGLE;
            p.secondBank=t.containsKey("secondBank")?number(t.get("secondBank")):1;p.mixLength=t.containsKey("mixLength")?number(t.get("mixLength")):1024;
            p.mixWeight=t.containsKey("mixWeight")?((Number)t.get("mixWeight")).doubleValue():.5;p.gain=t.containsKey("gain")?((Number)t.get("gain")).doubleValue():1;
            if(p.secondBank<0||p.secondBank>2||p.mixLength<1||p.mixLength>AtlasMix.MAX_OUTPUT||p.mixWeight<0||p.mixWeight>1||p.gain<0||p.gain>4)throw new IllegalArgumentException("Invalid mixer");
            panes.add(p);ids.put(id,p);links.put(p,number(t.get("source")));seconds.put(p,t.containsKey("second")?number(t.get("second")):0);g.insert(p);nextId=Math.max(nextId,id+1);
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
            int sd=m.containsKey("sweepDelay")?number(m.get("sweepDelay")):200,fd=m.containsKey("feedbackDelay")?number(m.get("feedbackDelay")):250;
            sweepStride=m.containsKey("sweepStride")?number(m.get("sweepStride")):1;
            if(sd<40||sd>5000||fd<40||fd>5000||sweepStride<1||sweepStride>65536)throw new IllegalArgumentException("Bad timing");
            sweep.setDelay(sd);sweep.setInitialDelay(sd);clock.setDelay(fd);clock.setInitialDelay(fd);
            if(m.get("tree")==null){setRoot(null);return true;}
            Map<Integer,Pane> ids=new LinkedHashMap<>();Map<Pane,Integer> links=new LinkedHashMap<>(),seconds=new LinkedHashMap<>();
            JComponent node=restoreNode(m.get("tree"),0,ids,links,seconds);
            for(var link:links.entrySet()){
                if(link.getValue()==0){link.getKey().delayed=false;continue;}Pane p=link.getKey(),source=ids.get(link.getValue());
                if(source==null||!p.delayed&&cycle(p,source))throw new IllegalArgumentException("Invalid route");
                p.source=source;if(p.delayed)p.memory=bank(p.bank);
            }
            for(var link:seconds.entrySet()){if(link.getValue()==0)continue;Pane p=link.getKey(),s=ids.get(link.getValue());if(s==null||p.mixMode!=AtlasMix.Mode.SINGLE&&cycle(p,s))throw new IllegalArgumentException("Invalid mixer route");p.second=s;}
            setRoot(node);if(!groups.isEmpty())select(groups.get(0));return true;
        }catch(Exception e){UsageTelemetry.reportFailure(frame,"atlas-layout-restore",e);return false;}
        finally{restoring=false;}
    }
    private Pane newPane(KeflexLenses.Lens lens){Pane p=new Pane(lens,nextId++);panes.add(p);return p;}
    private void lensMenu(JComponent anchor){
        JPopupMenu popup=new JPopupMenu();JTextField filter=new JTextField(19);DefaultListModel<KeflexLenses.Lens> model=new DefaultListModel<>();
        JList<KeflexLenses.Lens> list=new JList<>(model);list.setVisibleRowCount(10);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        Runnable update=()->{model.clear();String q=filter.getText().toLowerCase(Locale.ROOT);for(var l:KeflexLenses.Lens.values())if(l.toString().toLowerCase(Locale.ROOT).contains(q))model.addElement(l);if(!model.isEmpty())list.setSelectedIndex(0);};
        filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){public void insertUpdate(javax.swing.event.DocumentEvent e){update.run();}public void removeUpdate(javax.swing.event.DocumentEvent e){update.run();}public void changedUpdate(javax.swing.event.DocumentEvent e){update.run();}});
        Runnable choose=()->{var lens=list.getSelectedValue();if(lens!=null){popup.setVisible(false);addLens(lens,active,Side.TAB,Integer.MAX_VALUE);}};
        list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()==2)choose.run();}});filter.addActionListener(e->choose.run());
        list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"choose");list.getActionMap().put("choose",new AbstractAction(){public void actionPerformed(ActionEvent e){choose.run();}});
        JPanel panel=new JPanel(new BorderLayout(5,5));panel.setBorder(Theme.inset(8));panel.add(filter,BorderLayout.NORTH);panel.add(new JScrollPane(list));panel.add(AtlasChrome.button("Add selected lens",choose),BorderLayout.SOUTH);popup.add(panel);
        update.run();popup.show(anchor,0,anchor.getHeight());SwingUtilities.invokeLater(filter::requestFocusInWindow);
    }
    private void addLens(KeflexLenses.Lens lens,Group target,Side side,int index){
        if(panes.size()>=MAX_PANES){status.setText("Workspace limit: "+MAX_PANES+" lenses");return;}
        act("atlas-add",()->place(newPane(lens),target,side,index));
    }
    private void select(Group g){active=g;for(Group h:groups)h.setBorder(BorderFactory.createLineBorder(h==g?AtlasChrome.ACCENT:AtlasChrome.EDGE));}
    private void setRoot(JComponent next){root=next;workspace.removeAll();if(next!=null)workspace.add(next);else workspace.add(new JLabel("Drag a lens here, or choose + Lens",SwingConstants.CENTER));workspace.revalidate();workspace.repaint();}
    private void replace(Container parent,boolean first,JComponent node){if(parent instanceof JSplitPane s){if(first)s.setLeftComponent(node);else s.setRightComponent(node);}else setRoot(node);}
    private void removeEmpty(Group g){
        if(g.getTabCount()!=0)return;groups.remove(g);Container parent=g.getParent();
        if(parent instanceof JSplitPane s){JComponent sibling=(JComponent)(s.getLeftComponent()==g?s.getRightComponent():s.getLeftComponent());
            Container grand=s.getParent();boolean first=grand instanceof JSplitPane q&&q.getLeftComponent()==s;
            s.remove(g);s.remove(sibling);replace(grand,first,sibling);
        }else if(root==g)setRoot(null);
        if(active==g)active=groups.isEmpty()?null:groups.get(0);
    }
    private void place(Pane pane,Group target,Side side){place(pane,target,side,Integer.MAX_VALUE);}
    private void place(Pane pane,Group target,Side side,int index){
        Group from=pane.group;if(from==target&&from!=null&&side!=Side.TAB&&from.getTabCount()==1)return;
        if(from!=null){if(from==target&&side==Side.TAB&&from.indexOfComponent(pane)<index&&index!=Integer.MAX_VALUE)index--;from.remove(pane);pane.group=null;if(from!=target)removeEmpty(from);}
        if(target==null){target=new Group();setRoot(target);}
        else if(side!=Side.TAB){
            Group fresh=new Group();Container parent=target.getParent();boolean first=parent instanceof JSplitPane s&&s.getLeftComponent()==target;
            boolean horizontal=side==Side.LEFT||side==Side.RIGHT,before=side==Side.LEFT||side==Side.ABOVE;
            JSplitPane split=new JSplitPane(horizontal?JSplitPane.HORIZONTAL_SPLIT:JSplitPane.VERTICAL_SPLIT);
            split.setUI(new AtlasChrome.Split());split.setBorder(null);split.setDividerSize(7);split.setContinuousLayout(true);split.setResizeWeight(.5);split.setMinimumSize(new Dimension(0,0));
            replace(parent,first,split);split.setLeftComponent(before?fresh:target);split.setRightComponent(before?target:fresh);
            SwingUtilities.invokeLater(()->{if(split.getParent()!=null)split.setDividerLocation(.5);});target=fresh;
        }
        target.insert(pane,index);select(target);refresh();workspace.revalidate();workspace.repaint();
    }
    private void close(Pane p){if(p.outputDialog!=null)p.outputDialog.dispose();Group g=p.group;if(g!=null){g.remove(p);p.group=null;removeEmpty(g);}panes.remove(p);for(Pane other:panes){if(other.source==p){other.source=null;other.delayed=false;other.memory=null;}if(other.second==p)other.second=null;}if(active!=null)select(active);refresh();workspace.revalidate();workspace.repaint();}
    private record Drop(Group group,Side side,int index,Rectangle bounds){}
    private Drop drop(Point screen){
        if(!workspace.isShowing())return null;Point p=new Point(screen);SwingUtilities.convertPointFromScreen(p,workspace);if(!workspace.contains(p))return null;
        if(root==null)return new Drop(null,Side.TAB,0,new Rectangle(0,0,workspace.getWidth(),workspace.getHeight()));
        for(Group g:groups){
            if(!g.isShowing())continue;Point local=SwingUtilities.convertPoint(workspace,p,g);if(!g.contains(local))continue;
            Rectangle r=SwingUtilities.convertRectangle(g,new Rectangle(0,0,g.getWidth(),g.getHeight()),workspace);
            int bar=0;for(int k=0;k<g.getTabCount();k++){
                Rectangle t=g.getBoundsAt(k);if(t==null)continue;bar=Math.max(bar,t.y+t.height);
                if(t.contains(local)){int index=local.x<t.x+t.width/2?k:k+1;int x=index==k?t.x:t.x+t.width;return new Drop(g,Side.TAB,index,new Rectangle(r.x+x-2,r.y+t.y,5,t.height));}
            }
            if(local.y<=bar)return new Drop(g,Side.TAB,g.getTabCount(),new Rectangle(r.x,r.y,r.width,Math.max(5,bar)));
            double x=local.x/(double)Math.max(1,g.getWidth()),y=(local.y-bar)/(double)Math.max(1,g.getHeight()-bar);
            double nearest=Math.min(Math.min(x,1-x),Math.min(y,1-y));Side side=nearest>.24?Side.TAB:nearest==x?Side.LEFT:nearest==1-x?Side.RIGHT:nearest==y?Side.ABOVE:Side.BELOW;
            r.y+=bar;r.height=Math.max(1,r.height-bar);
            switch(side){case LEFT->r.width/=2;case RIGHT->{r.x+=r.width/2;r.width-=r.width/2;}case ABOVE->r.height/=2;case BELOW->{r.y+=r.height/2;r.height-=r.height/2;}case TAB->r.grow(-5,-5);}
            return new Drop(g,side,g.getTabCount(),r);
        }return null;
    }
    private void bindDrag(JComponent grip,Pane pane,KeflexLenses.Lens lens){
        MouseAdapter listener=new MouseAdapter(){Point start;boolean dragging;
            public void mousePressed(MouseEvent e){if(!SwingUtilities.isLeftMouseButton(e))return;start=e.getLocationOnScreen();dragging=false;if(pane!=null&&pane.group!=null){select(pane.group);pane.group.setSelectedComponent(pane);}}
            public void mouseDragged(MouseEvent e){if(start==null)return;Point now=e.getLocationOnScreen();if(start.distance(now)>7)dragging=true;if(dragging){Drop d=drop(now);preview=d==null?null:d.bounds;workspace.repaint();}}
            public void mouseReleased(MouseEvent e){if(start==null)return;Drop d=dragging?drop(e.getLocationOnScreen()):null;start=null;preview=null;workspace.repaint();
                if(d!=null){if(pane==null)addLens(lens,d.group,d.side,d.index);else act("atlas-dock",()->place(pane,d.group,d.side,d.index));}
                else if(!dragging&&pane==null)addLens(lens,active,Side.TAB,Integer.MAX_VALUE);dragging=false;
            }
        };grip.addMouseListener(listener);grip.addMouseMotionListener(listener);
    }
    private final class Group extends JTabbedPane{
        Group(){super(TOP,SCROLL_TAB_LAYOUT);setUI(new AtlasChrome.Tabs());setBackground(AtlasChrome.PANEL);setForeground(AtlasChrome.INK);groups.add(this);setMinimumSize(new Dimension(90,70));addChangeListener(e->{if(!restoring&&groups.contains(this))select(this);});}
        void insert(Pane p){insert(p,Integer.MAX_VALUE);}
        void insert(Pane p,int index){
            index=Math.max(0,Math.min(index,getTabCount()));insertTab(p.lens.toString(),null,p,null,index);p.group=this;
            JPanel tab=AtlasChrome.row();JLabel grip=new JLabel(p.id+" · "+p.lens);grip.setFont(AtlasChrome.SMALL);grip.setForeground(AtlasChrome.INK);grip.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));grip.setToolTipText("Drag to move, reorder or split");
            bindDrag(grip,p,p.lens);tab.add(grip);JButton x=AtlasChrome.button("×",()->act("atlas-close",()->close(p)));x.setBorder(BorderFactory.createEmptyBorder(1,5,1,5));tab.add(x);
            setTabComponentAt(index,tab);setSelectedComponent(p);
        }
    }
    private final class Pane extends JPanel{
        final int id;final KeflexLenses.Lens lens;final Plot plot=new Plot();final JLabel caption=new JLabel();
        final AtlasCreatureCanvas creature;final AtlasSpaceCanvas space;
        final AtlasHistory history=new AtlasHistory();AtlasHistory.Mode outputMode=AtlasHistory.Mode.CURRENT;
        JDialog outputDialog;Plot outputPreview;JLabel outputInfo;
        final JButton sourceButton=new JButton("Source");final JToggleButton pin=new JToggleButton("Pin"),draw=new JToggleButton("Draw");
        boolean editing;double brushLow,brushHigh,previousValue;int previousIndex=-1;
        Group group;Pane source;AtlasMaterial.Encoding encoding=AtlasMaterial.Encoding.FLOAT64_LE;
        int bank,localOffset=-1,localCount;String localText;boolean delayed;byte[] memory;
        AtlasMix.Mode mixMode=AtlasMix.Mode.SINGLE;Pane second;int secondBank=1,mixLength=1024;double mixWeight=.5,gain=1;
        boolean pinned;byte[] pinnedBytes;int pinnedOffset,pinnedCount;String pinnedText;
        Pane(KeflexLenses.Lens lens,int id){
            super(new BorderLayout(4,4));this.lens=lens;this.id=id;creature=lens==KeflexLenses.Lens.ANATOMY?new AtlasCreatureCanvas(index->{if(group!=null)select(group);UsageTelemetry.nativeInput(frame);act("atlas-creature-poke",()->status.setText("Organ "+index+" pulsed"));}):null;
            AtlasSpatial.Shape shape=switch(lens){case SPACE_WALK->AtlasSpatial.Shape.WALK;case SPACE_CLOUD->AtlasSpatial.Shape.CLOUD;case HEIGHT_FIELD->AtlasSpatial.Shape.TERRAIN;case VOXEL_FIELD->AtlasSpatial.Shape.VOLUME;default->null;};
            space=shape==null?null:new AtlasSpaceCanvas(shape,()->{if(group!=null)select(group);UsageTelemetry.nativeInput(frame);},this::spatialEdited);
            setMinimumSize(new Dimension(90,60));setBackground(AtlasChrome.PANEL);
            JPanel bar=AtlasChrome.row();AtlasChrome.style(sourceButton);AtlasChrome.style(pin);AtlasChrome.style(draw);bar.add(sourceButton);bar.add(pin);JButton mixButton=AtlasChrome.button("Mix",this::editMix);mixButton.setToolTipText("Combine a second live source, mask or amplify bytes");bar.add(mixButton);JButton out=new JButton("Output ▾");bar.add(out);JButton params=new JButton("Lens ⚙");AtlasChrome.style(out);AtlasChrome.style(params);bar.add(params);if(creature==null&&space==null){bar.add(draw);bar.add(AtlasChrome.button("View ▾",this::visualMenu));}
            if(space!=null){bar.add(AtlasChrome.button("Fit",()->act("atlas-fit",space::fit)));bar.add(AtlasChrome.button("Space ▾",this::spaceMenu));draw.setText("Sculpt");bar.add(draw);bar.add(AtlasChrome.button("Undo",()->act("atlas-sculpt-undo",space::undo)));bar.add(AtlasChrome.button("Redo",()->act("atlas-sculpt-redo",space::redo)));}
            if(creature!=null){
                JToggleButton living=new JToggleButton("Alive",true);AtlasChrome.style(living);living.addActionListener(e->act("atlas-creature-alive",()->creature.animate(living.isSelected())));bar.add(living);
                bar.add(AtlasChrome.button("Fit",()->act("atlas-fit",creature::fit)));
                bar.add(AtlasChrome.button("Genome",this::inspectOrgan));JButton variants=AtlasChrome.button("Variants ▾",()->{});variants.addActionListener(e->variantMenu(variants));bar.add(variants);bar.add(AtlasChrome.button("Sound",()->act("atlas-creature-sound",()->{if(creature.motion()==null||!creatureAudio.emit(creature.motion(),creature.selected(),500,500))throw new IllegalStateException("Sound unavailable");})));
                bar.add(AtlasChrome.button("Pose → output",()->act("atlas-creature-pose",this::publishPose)));bar.add(AtlasChrome.button("Live input",()->act("atlas-creature-resume",()->{endEdit();refresh();KeflexAtlas.this.refresh();})));
                creature.addMouseWheelListener(e->UsageTelemetry.nativeInput(frame));
            }
            draw.setToolTipText(space==null?"Freeze and draw on a line or grid; right button erases grid cells. Turn off to restore live interpretation.":"Freeze the geometry and sculpt it. Alt-drag rotates, Shift-drag pans. Turn off to restore live interpretation.");
            draw.addActionListener(e->act("atlas-draw-mode",()->{if(draw.isSelected()){if(space!=null)beginSpatialEdit();else beginEdit();}else{endEdit();pinned=false;pin.setSelected(false);pinnedBytes=null;KeflexAtlas.this.refresh();}}));
            params.addActionListener(e->editParameters());
            add(AtlasChrome.strip(bar),BorderLayout.NORTH);add(creature!=null?creature:space!=null?space:plot,BorderLayout.CENTER);caption.setBorder(Theme.inset(5));caption.setForeground(Theme.MUTED);add(caption,BorderLayout.SOUTH);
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
                JMenu temporal=new JMenu("Output interpretation");
                for(AtlasHistory.Mode mode:AtlasHistory.Mode.values()){
                    JRadioButtonMenuItem item=new JRadioButtonMenuItem(mode.toString(),outputMode==mode);
                    item.addActionListener(a->act("atlas-history-mode",()->{outputMode=mode;recordHistory();repairEncoding();KeflexAtlas.this.refresh();}));temporal.add(item);
                }m.add(temporal);
                JMenuItem historySettings=new JMenuItem("History length / reset");historySettings.addActionListener(a->editHistory());m.add(historySettings);
                JMenuItem preview=new JMenuItem("Inspect actual output");preview.addActionListener(a->inspectOutput());m.add(preview);m.addSeparator();
                for(AtlasMaterial.Encoding en:AtlasMaterial.Encoding.values()){
                    JCheckBoxMenuItem item=new JCheckBoxMenuItem(en.toString(),encoding==en);
                    item.setEnabled(plot.view!=null&&AtlasMaterial.supports(outputView(this),en));
                    item.addActionListener(a->act("atlas-encoding",()->{encoding=en;KeflexAtlas.this.refresh();}));m.add(item);
                }
                m.addSeparator();JMenuItem share=new JMenuItem("Place output on shelf");share.addActionListener(a->act("material-shelf-publish",()->publishShelf(lens+" output",output(this),0)));m.add(share);JMenuItem keep=new JMenuItem("Keep output in Cabinet…");keep.addActionListener(a->act("atlas-cabinet-keep-output",()->keepBytes(output(this),0,lens+" output",lens+" / "+outputMode,List.of())));m.add(keep);
                JMenuItem use=new JMenuItem("Use as shared specimen");use.addActionListener(a->act("atlas-promote",()->{
                    if(plot.view==null)throw new IllegalStateException("No output");
                    install(output(this),"Lens "+id+" output");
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
                @Override public void mouseReleased(MouseEvent e){if(stroke){stroke=false;previousIndex=-1;plot.capture();recordHistory();act("atlas-draw-stroke",KeflexAtlas.this::refresh);}}
            };plot.addMouseListener(painter);plot.addMouseMotionListener(painter);
        }
        private void hatch(byte[] genome,int at){
            if(panes.size()>=MAX_PANES){status.setText("Workspace lens limit reached");return;}
            Pane child=newPane(KeflexLenses.Lens.ANATOMY);child.pinned=true;child.pin.setSelected(true);
            child.pinnedBytes=genome;child.pinnedOffset=Math.floorMod(at,genome.length);
            child.pinnedCount=drawCount(this);child.pinnedText=drawText(this);
            place(child,group,Side.RIGHT);status.setText("Variant hatched; parent unchanged.");
        }
        private byte[] creatureRegion(Pane p){
            if(p.creature==null||p.creature.genome()==null)throw new IllegalStateException("Creature unavailable");
            return AtlasVariants.region(p.creature.genome(),p.creature.offset(),FilePond.WINDOW_BYTES);
        }
        private void variantMenu(JComponent anchor){
            if(creature.motion()==null)return;
            JPopupMenu menu=new JPopupMenu();
            JMenuItem sibling=new JMenuItem("Sibling / different byte");sibling.addActionListener(e->act("atlas-creature-sibling",()->{
                byte[] bytes=creature.genome();int old=creature.offset();
                int at=bytes.length==1?old:(int)((old+1L+discoveryRandom.nextInt(bytes.length-1))%bytes.length);
                hatch(bytes,at);
            }));menu.add(sibling);
            JMenuItem exact=new JMenuItem("Hatch at exact byte…");exact.addActionListener(e->{
                String s=JOptionPane.showInputDialog(frame,"Byte offset (0 to "+(creature.genome().length-1)+")",Integer.toString(creature.offset()));
                if(s!=null)act("atlas-creature-sibling",()->{int at=Integer.parseInt(s.strip());if(at<0||at>=creature.genome().length)throw new IllegalArgumentException("Byte offset");hatch(creature.genome(),at);});
            });menu.add(exact);
            JMenuItem mutant=new JMenuItem("Mutate expressed material");mutant.addActionListener(e->act("atlas-creature-mutate",()->{
                byte[] region=creatureRegion(this);hatch(AtlasVariants.mutate(region,Math.min(region.length,creature.motion().body.organs().size()*4),discoveryRandom),0);
            }));menu.add(mutant);
            JMenu eat=new JMenu("Feed and hatch");
            for(int k=0;k<3;k++){int n=k;JMenuItem item=new JMenuItem("Specimen "+(char)('A'+k));item.addActionListener(e->act("atlas-creature-feed",()->{
                byte[] region=creatureRegion(this),food=AtlasVariants.region(bank(n),0,FilePond.WINDOW_BYTES);
                hatch(KeflexBits.ingest(region,food,Math.floorMod(creature.motion().body.nextByte()-creature.offset(),region.length)),0);
            }));eat.add(item);}
            for(Pane p:List.copyOf(panes))if(p.plot.view!=null){
                JMenuItem item=new JMenuItem(p.id+" · "+p.lens);item.addActionListener(e->act("atlas-creature-feed",()->{
                    byte[] region=creatureRegion(this),food=AtlasVariants.region(output(p),0,FilePond.WINDOW_BYTES);
                    hatch(KeflexBits.ingest(region,food,Math.floorMod(creature.motion().body.nextByte()-creature.offset(),region.length)),0);
                }));eat.add(item);
            }menu.add(eat);
            JMenu cross=new JMenu("Crossbreed with");
            for(Pane p:List.copyOf(panes))if(p!=this&&p.creature!=null&&p.creature.motion()!=null){
                JMenuItem item=new JMenuItem(p.id+" · Anatomy");item.addActionListener(e->act("atlas-creature-cross",()->{
                    hatch(GenomeMaskBlend.blendGenerated(creatureRegion(this),creatureRegion(p),i->discoveryRandom.nextInt(256)),0);
                }));cross.add(item);
            }cross.setEnabled(cross.getItemCount()>0);menu.add(cross);
            JMenu send=new JMenu("Use creature material as");
            for(int k=0;k<3;k++){int n=k;JMenuItem item=new JMenuItem("Specimen "+(char)('A'+k));item.addActionListener(e->act("atlas-creature-material",()->{
                byte[] bytes=creatureRegion(this);if(n==0)install(bytes,"Creature "+id+" material");else{if(n==1)bankB=bytes;else bankC=bytes;KeflexAtlas.this.refresh();}
            }));send.add(item);}menu.add(send);
            menu.show(anchor,0,anchor.getHeight());
        }
        void publishPose(){
            if(creature==null||creature.motion()==null)return;
            var m=creature.motion();int[] parents=new int[m.body.organs().size()];
            for(int i=0;i<parents.length;i++)parents[i]=m.body.organs().get(i).parent();
            plot.view=new KeflexLenses.View(KeflexLenses.Kind.TREE,m.y.clone(),m.x.clone(),0,parents,"Captured living pose");
            // Freeze the output only; the anatomy canvas continues its local motion.
            editing=true;recordHistory();caption.setText("Captured pose · downstream output frozen");
            KeflexAtlas.this.refresh();
        }
        void inspectOrgan(){
            if(creature==null||creature.organ()==null)return;
            var o=creature.organ();byte[] bytes=creature.genome();int inspectedOffset=creature.offset();
            JPanel panel=new JPanel(new BorderLayout(6,6));
            JTextArea info=new JTextArea("Organ "+creature.selected()+"  ·  depth "+o.depth()+"\nChildren "+o.children()+"   Angle "+o.angle()+"\nLength "+o.length()+"   Thickness "+o.thickness()+"\nContraction "+o.contraction()+"   Frequency "+o.frequency()+"\nConductivity "+o.conductivity()+"   Decay "+o.decay());
            info.setEditable(false);panel.add(info,BorderLayout.NORTH);
            JComboBox<String> field=new JComboBox<>(new String[]{"Children / angle","Length / thickness","Contraction / frequency","Conductivity / decay"});
            JPanel bits=new JPanel(new GridLayout(1,8,3,0));JButton[] buttons=new JButton[8];
            JDialog dialog=new JDialog(frame,"Selected organ / hatch variant",false);
            Runnable labels=()->{int address=FileCreature.address(o,field.getSelectedIndex(),bytes.length);int v=bytes[address]&255;for(int i=0;i<8;i++)buttons[i].setText(Integer.toString((v>>>(7-i))&1));field.setToolTipText("Genome byte "+address);};
            for(int i=0;i<8;i++){int bit=7-i;buttons[i]=AtlasChrome.button("0",()->act("atlas-creature-bit",()->{
                if(panes.size()>=MAX_PANES){status.setText("Workspace lens limit reached");return;}
                byte[] mutant=bytes.clone();FileCreature.flip(mutant,FileCreature.address(o,field.getSelectedIndex(),bytes.length),bit);
                hatch(mutant,inspectedOffset);dialog.dispose();
            }));bits.add(buttons[i]);}
            field.addActionListener(e->labels.run());labels.run();
            JPanel edit=new JPanel(new BorderLayout(4,4));edit.add(field,BorderLayout.NORTH);edit.add(bits,BorderLayout.CENTER);edit.add(Theme.caption("Click a bit to hatch a pinned sibling. Parent unchanged."),BorderLayout.SOUTH);
            panel.add(edit,BorderLayout.CENTER);panel.setBorder(Theme.inset(12));dialog.setContentPane(panel);dialog.pack();dialog.setLocationRelativeTo(frame);dialog.setVisible(true);
            act("atlas-creature-inspect",()->{});
        }
        void beginSpatialEdit(){
            if(plot.view==null){draw.setSelected(false);return;}
            space.beginSculpt();editing=true;pinned=false;pin.setSelected(false);pinnedBytes=null;
            plot.view=space.editedView();caption.setText("Sculpted material · turn Sculpt off to reconnect");caption.setForeground(new Color(244,186,116));sourceButton.setText("Sculpted ▾");
        }
        void spatialEdited(){
            if(!editing||space==null||!space.isEditing())return;
            act("atlas-sculpt-stroke",()->{plot.view=space.editedView();recordHistory();repairEncoding();KeflexAtlas.this.refresh();});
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
            if(space!=null)space.endSculpt();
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
        void spaceMenu(){
            if(space==null)return;
            JPanel body=new JPanel(new GridLayout(0,1,4,4));
            JCheckBox wire=new JCheckBox("Wireframe",space.wire);wire.setEnabled(space.shape==AtlasSpatial.Shape.TERRAIN||space.shape==AtlasSpatial.Shape.VOLUME);body.add(wire);
            JSlider threshold=new JSlider(0,100,(int)Math.round(space.threshold*100));threshold.setMajorTickSpacing(25);threshold.setPaintLabels(true);
            JSpinner slice=new JSpinner(new SpinnerNumberModel(Math.max(-1,Math.min(space.slice,space.side()-1)),-1,Math.max(0,space.side()-1),1));
            if(space.shape==AtlasSpatial.Shape.VOLUME){body.add(Theme.caption("Minimum density (%) · display only"));body.add(threshold);body.add(Theme.caption("Depth slice (-1 shows all)"));body.add(slice);
                JSpinner editLayer=new JSpinner(new SpinnerNumberModel(space.editSlice(),0,Math.max(0,space.side()-1),1));
                JSlider density=new JSlider(0,100,100);
                editLayer.addChangeListener(e->space.editSlice((int)editLayer.getValue()));density.addChangeListener(e->space.paintDensity(density.getValue()/100.0));
                body.add(Theme.caption("Sculpt slice (zero-based)"));body.add(editLayer);body.add(Theme.caption("Paint density (%)"));body.add(density);
            }
            if(space.shape==AtlasSpatial.Shape.TERRAIN){
                JSpinner radius=new JSpinner(new SpinnerNumberModel(1,0,8,1));JSlider amount=new JSlider(1,100,15);
                radius.addChangeListener(e->space.brushRadius((int)radius.getValue()));amount.addChangeListener(e->space.brushAmount(amount.getValue()/100.0));
                body.add(Theme.caption("Sculpt radius (cells)"));body.add(radius);body.add(Theme.caption("Raise / lower strength (%)"));body.add(amount);
            }
            if(space.shape==AtlasSpatial.Shape.TERRAIN||space.shape==AtlasSpatial.Shape.VOLUME)body.add(AtlasChrome.button("Clear field (Sculpt mode)",()->act("atlas-sculpt-clear",space::clearField)));
            Runnable apply=()->{space.wire=wire.isSelected();space.threshold=threshold.getValue()/100.0;space.slice=(int)slice.getValue();space.repaint();};
            wire.addActionListener(e->apply.run());threshold.addChangeListener(e->apply.run());slice.addChangeListener(e->apply.run());
            JDialog d=new JDialog(frame,"Lens "+id+" / spatial display",false);d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            body.add(AtlasChrome.button("Reset camera",()->act("atlas-fit",space::fit)));body.setBorder(Theme.inset(10));d.setContentPane(body);d.pack();d.setLocationRelativeTo(this);
            d.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){act("atlas-space-settings",()->{});}});d.setVisible(true);
        }
        void recordHistory(){
            if(plot.view!=null)history.capture(plot.view);
        }
        void repairEncoding(){
            if(plot.view!=null&&!AtlasMaterial.supports(outputView(this),encoding))encoding=AtlasMaterial.Encoding.FLOAT64_LE;
        }
        void editHistory(){
            JSpinner n=new JSpinner(new SpinnerNumberModel(history.limit(),2,AtlasHistory.MAX_FRAMES,1));
            JPanel body=new JPanel(new GridLayout(0,1,4,4));body.add(Theme.caption("Distinct compatible frames retained (not elapsed seconds)"));body.add(n);
            JCheckBox clear=new JCheckBox("Reset recorded history");body.add(clear);
            if(JOptionPane.showConfirmDialog(frame,body,"Lens "+id+" computational history",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)
                act("atlas-history-settings",()->{history.limit((int)n.getValue());if(clear.isSelected())history.clear();recordHistory();repairEncoding();KeflexAtlas.this.refresh();});
        }
        void inspectOutput(){
            if(outputDialog!=null){outputDialog.toFront();return;}
            JDialog d=new JDialog(frame,"Lens "+id+" / actual output",false);outputDialog=d;
            d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);outputPreview=new Plot();outputInfo=new JLabel();
            JPanel body=new JPanel(new BorderLayout(4,4));body.setBackground(AtlasChrome.BG);body.add(outputPreview);outputInfo.setForeground(AtlasChrome.MUTED);outputInfo.setBorder(Theme.inset(8));body.add(outputInfo,BorderLayout.SOUTH);
            d.setContentPane(body);d.setSize(510,350);d.setLocationRelativeTo(this);
            d.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){if(outputDialog==d){outputDialog=null;outputPreview=null;outputInfo=null;}}});
            refreshOutputPreview();act("atlas-output-inspect",()->{});d.setVisible(true);
        }
        void refreshOutputPreview(){
            if(outputPreview==null)return;
            try{var v=outputView(this);outputPreview.view=v;int bytes=output(this).length;
                outputInfo.setText(history.size()+" recorded frames · "+encoding+" · "+bytes+" output bytes");
                outputInfo.setToolTipText(v.note());}
            catch(RuntimeException ex){outputPreview.view=null;outputInfo.setText("Output unavailable");}
            outputPreview.repaint();
        }
        void visualMenu(){
            var p=plot;
            JComboBox<Plot.Palette> palette=new JComboBox<>(Plot.Palette.values());palette.setSelectedItem(p.palette);
            JComboBox<Plot.TrailMode> trail=new JComboBox<>(Plot.TrailMode.values());trail.setSelectedItem(p.trailMode);
            JSlider length=new JSlider(0,AtlasTrace.MAX_FRAMES,p.trace.limit());length.setMajorTickSpacing(16);length.setPaintLabels(true);
            JSlider decay=new JSlider(0,100,(int)Math.round(p.decay*100));decay.setMajorTickSpacing(25);decay.setPaintLabels(true);
            JSlider sensitivity=new JSlider(10,800,(int)Math.round(p.sensitivity*100));sensitivity.setMajorTickSpacing(200);sensitivity.setPaintLabels(true);
            JCheckBox fit=new JCheckBox("Auto fit (off locks current range)",p.fit);
            JPanel body=new JPanel(new GridLayout(0,1,3,3));body.add(Theme.caption("Color atmosphere"));body.add(palette);body.add(Theme.caption("History style"));body.add(trail);body.add(Theme.caption("Distinct frames retained · 0 disables"));body.add(length);body.add(Theme.caption("Per-frame decay (%)"));body.add(decay);body.add(Theme.caption("Visual sensitivity (%) · does not change data"));body.add(sensitivity);body.add(fit);
            body.add(AtlasChrome.button("Clear trail",()->act("atlas-trail-clear",()->{p.trace.clear();p.repaint();})));
            body.add(AtlasChrome.button("Reset camera",()->act("atlas-fit",p::resetCamera)));
            // Preview settings while the dialog is open. Closing preserves what is visible.
            Runnable apply=()->{
                p.palette=(Plot.Palette)palette.getSelectedItem();p.trailMode=(Plot.TrailMode)trail.getSelectedItem();p.trace.limit(length.getValue());
                p.decay=decay.getValue()/100.0;p.sensitivity=sensitivity.getValue()/100.0;p.setFit(fit.isSelected());p.capture();p.repaint();
            };
            palette.addActionListener(e->apply.run());trail.addActionListener(e->apply.run());fit.addActionListener(e->apply.run());
            length.addChangeListener(e->apply.run());decay.addChangeListener(e->apply.run());sensitivity.addChangeListener(e->apply.run());
            JDialog dialog=new JDialog(frame,"Lens "+id+" / visual instrument",false);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);body.setBorder(Theme.inset(10));dialog.setContentPane(body);dialog.pack();dialog.setLocationRelativeTo(this);
            dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){act("atlas-view-settings",()->{});}});dialog.setVisible(true);
        }
        void editMix(){
            JComboBox<AtlasMix.Mode> modes=new JComboBox<>(AtlasMix.Mode.values());modes.setSelectedItem(mixMode);
            List<Pane> choices=new ArrayList<>();choices.add(null);choices.add(null);choices.add(null);
            JComboBox<String> sources=new JComboBox<>(new String[]{"Specimen A","Specimen B","Specimen C"});
            for(Pane p:panes)if(!cycle(this,p)){choices.add(p);sources.addItem(p.id+" · "+p.lens);}
            int index=second==null?secondBank:choices.indexOf(second);sources.setSelectedIndex(Math.max(0,index));
            JSlider weight=new JSlider(0,100,(int)Math.round(mixWeight*100));weight.setMajorTickSpacing(25);weight.setPaintLabels(true);
            JSlider level=new JSlider(0,400,(int)Math.round(gain*100));level.setMajorTickSpacing(100);level.setPaintLabels(true);
            JSpinner length=new JSpinner(new SpinnerNumberModel(mixLength,1,AtlasMix.MAX_OUTPUT,128));
            JPanel body=new JPanel(new GridLayout(0,1,4,4));body.add(Theme.caption("Processor applied before the interpretation"));body.add(modes);body.add(Theme.caption("Second input (live)"));body.add(sources);body.add(Theme.caption("Mix / mask threshold (%)"));body.add(weight);body.add(Theme.caption("Byte gain (%) · saturating"));body.add(level);body.add(Theme.caption("Output byte count · inputs wrap"));body.add(length);
            if(JOptionPane.showConfirmDialog(frame,body,"Lens "+id+" mixer",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
            int s=sources.getSelectedIndex();act("atlas-mix",()->configureMix(this,(AtlasMix.Mode)modes.getSelectedItem(),choices.get(s),s<3?s:secondBank,(int)length.getValue(),weight.getValue()/100.0,level.getValue()/100.0));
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
                if(creature==null)plot.capture();
                recordHistory();
                if(creature!=null)creature.install(bytes,at);
                if(space!=null)space.install(plot.view);
                caption.setText((pinned?"Pinned · ":"")+(mixMode!=AtlasMix.Mode.SINGLE||gain!=1?mixMode+" · "+bytes.length+" B · ":"")+plot.view.note());caption.setToolTipText(caption.getText());
                if(outputMode!=AtlasHistory.Mode.CURRENT)caption.setText(caption.getText()+" · OUT: "+outputMode+" ["+history.size()+"]");
                sourceButton.setText(pinned?"Pinned":source==null?"Specimen "+(char)('A'+bank)+" ▾":(delayed?"◷ ":"")+ "Lens "+source.id+" ▾");
                sourceButton.setForeground(delayed&&!pinned?new Color(244,186,116):Theme.TEXT);
            }catch(RuntimeException e){plot.view=null;if(creature!=null)creature.clear();if(space!=null)space.install(null);caption.setText("Input unavailable or invalid");UsageTelemetry.reportFailure(frame,"render",e);}
            plot.repaint();
        }
    }
    private static final class Plot extends JPanel{
        KeflexLenses.View view;Point hover,panStart;double zoom=1,panX,panY,sensitivity=1,decay=.13;
        boolean editing,fit=true,locked;double editLow,editHigh,lockLow,lockHigh,lockXLow,lockXHigh;
        enum Palette { LAGOON, AMETHYST, EMBER, MOONLIGHT }
        enum TrailMode { FRAMES, CENTERS }
        Palette palette=Palette.LAGOON;TrailMode trailMode=TrailMode.FRAMES;
        final AtlasTrace trace=new AtlasTrace();
        Color bright(){return switch(palette){case LAGOON->TEAL;case AMETHYST->new Color(211,165,255);case EMBER->new Color(255,199,124);case MOONLIGHT->new Color(220,235,255);};}
        Color dim(){return switch(palette){case LAGOON->PURPLE;case AMETHYST->new Color(99,102,232);case EMBER->new Color(184,70,86);case MOONLIGHT->new Color(84,128,182);};}
        void capture(){
            if(view==null)return;
            if(view.kind()==KeflexLenses.Kind.LINE||view.kind()==KeflexLenses.Kind.PATH||view.kind()==KeflexLenses.Kind.POINTS){
                trace.capture(view.x(),view.y());
            }
            if(!fit&&!locked)lock();
        }
        void lock(){
            if(view==null||view.y().length==0)return;
            lockLow=min(view.y());lockHigh=max(view.y());
            lockXLow=view.x().length==0?0:min(view.x());lockXHigh=view.x().length==0?Math.max(1,view.y().length-1):max(view.x());locked=true;
        }
        void setFit(boolean value){if(fit!=value){fit=value;locked=false;if(!fit)lock();}}
        void resetCamera(){zoom=1;panX=panY=0;locked=false;if(!fit)lock();repaint();}
        static final Color DEEP=new Color(9,15,25),TEAL=new Color(98,225,199),PURPLE=new Color(176,148,250),GOLD=new Color(244,186,116);
        Plot(){
            trace.limit(0);setBackground(DEEP);setPreferredSize(new Dimension(250,180));setToolTipText("Hover to inspect; wheel zooms geometric views; double-click resets zoom.");
            MouseAdapter m=new MouseAdapter(){
                public void mouseMoved(MouseEvent e){hover=e.getPoint();repaint();}
                public void mouseExited(MouseEvent e){hover=null;repaint();}
                public void mouseClicked(MouseEvent e){if(e.getClickCount()==2)resetCamera();}
                public void mousePressed(MouseEvent e){if(!editing&&(SwingUtilities.isMiddleMouseButton(e)||e.isShiftDown()))panStart=e.getPoint();}
                public void mouseDragged(MouseEvent e){if(panStart!=null){panX+=e.getX()-panStart.x;panY+=e.getY()-panStart.y;panStart=e.getPoint();repaint();}}
                public void mouseReleased(MouseEvent e){panStart=null;}
                public void mouseWheelMoved(MouseWheelEvent e){zoom=Math.max(.2,Math.min(12,zoom*Math.pow(1.15,-e.getPreciseWheelRotation())));repaint();}
            };addMouseListener(m);addMouseMotionListener(m);addMouseWheelListener(m);
        }
        private static int pixel(double v){return (int)Math.max(-1000000,Math.min(1000000,v));}
        private void paintTrail(Graphics2D g,int left,int top,int w,int h,boolean xy,double xl,double xh,double lo,double hi,double scale,Color bright,Color dim){
            var frames=trace.frames();int size=frames.size();if(size<2)return;
            int prevX=0,prevY=0;
            for(int j=0;j<size;j++){
                var f=frames.get(j);double[] a=f.y(),x=f.x();if(xy!=(x.length>0))continue;
                double opacity=AtlasTrace.opacity(j,size,decay);Color c=blend(dim,bright,j/(double)Math.max(1,size-1));
                int alpha=Math.max(0,Math.min(200,(int)(150*opacity)));
                if(trailMode==TrailMode.CENTERS){
                    int cx=xy?pixel(left+w/2.0+panX+(AtlasTrace.center(x)-(xl/2+xh/2))*scale):left+(int)(w*j/(double)(size-1));
                    int cy=xy?pixel(top+h/2.0+panY-(AtlasTrace.center(a)-(lo/2+hi/2))*scale):pixel(top+h*(.5-(unit(AtlasTrace.center(a),lo,hi)-.5)*sensitivity));
                    g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),alpha));g.setStroke(new BasicStroke(2));if(j>0)g.drawLine(prevX,prevY,cx,cy);g.fillOval(cx-3,cy-3,6,6);prevX=cx;prevY=cy;continue;
                }
                if(j==size-1)continue; // current frame is rendered separately
                g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),Math.min(120,alpha)));g.setStroke(new BasicStroke(1));
                int lastX=0,lastY=0;for(int i=0;i<a.length;i++){
                    int px=xy?pixel(left+w/2.0+panX+(x[i]-(xl/2+xh/2))*scale):left+(int)(w*i/(double)Math.max(1,a.length-1));
                    int py=xy?pixel(top+h/2.0+panY-(a[i]-(lo/2+hi/2))*scale):pixel(top+h*(.5-(unit(a[i],lo,hi)-.5)*sensitivity));
                    if(view.kind()==KeflexLenses.Kind.POINTS)g.fillOval(px-1,py-1,3,3);else if(i>0)g.drawLine(lastX,lastY,px,py);lastX=px;lastY=py;
                }
            }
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
                double[] a=view.y(),x=view.x();double lo=editing?editLow:!fit&&locked?lockLow:min(a),hi=editing?editHigh:!fit&&locked?lockHigh:max(a);
                Color bright=bright(),dim=dim();
                if(view.kind()==KeflexLenses.Kind.GRID||view.kind()==KeflexLenses.Kind.COLOR){
                    left=12;top=12;w=Math.max(1,getWidth()-24);h=Math.max(1,getHeight()-36);
                    int cols=view.columns(),rows=(a.length+cols-1)/cols;
                    java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(cols,rows,java.awt.image.BufferedImage.TYPE_INT_RGB);
                    for(int i=0;i<a.length;i++){
                        Color c;if(view.kind()==KeflexLenses.Kind.COLOR)c=new Color((int)a[i]);
                        else{double u=hi==lo?(hi==0?0:1):unit(a[i],lo,hi);u=Math.max(0,Math.min(1,u*sensitivity));c=u<.55?blend(DEEP,dim,u/.55):blend(dim,bright,(u-.55)/.45);}
                        image.setRGB(i%cols,i/cols,c.getRGB());
                    }
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);g.drawImage(image,left,top,w,h,null);
                    g.setColor(Theme.MUTED);g.drawString(cols+" × "+rows+"  |  "+fmt(lo)+" … "+fmt(hi),left,top+h+17);
                    if(hover!=null&&hover.x>=left&&hover.x<left+w&&hover.y>=top&&hover.y<top+h){int c=(hover.x-left)*cols/w,r=(hover.y-top)*rows/h,i=r*cols+c;if(i<a.length)tip(g,"["+r+", "+c+"] "+(view.kind()==KeflexLenses.Kind.COLOR?String.format("#%06X",(int)a[i]):fmt(a[i])));}
                    return;
                }
                boolean bars=view.kind()==KeflexLenses.Kind.BARS,xy=x.length>0;
                double xl=xy?(!fit&&locked?lockXLow:min(x)):0,xh=xy?(!fit&&locked?lockXHigh:max(x)):Math.max(1,a.length-1);
                if(fit&&!editing&&trace.limit()>0&&trace.frames().size()>1){for(var f:trace.frames()){lo=Math.min(lo,min(f.y()));hi=Math.max(hi,max(f.y()));if(xy&&f.x().length>0){xl=Math.min(xl,min(f.x()));xh=Math.max(xh,max(f.x()));}}}
                double bottom=bars?0:lo,ceiling=bars?Math.max(1,hi):hi;
                for(int i=0;i<=4;i++){int y=top+i*h/4;g.setColor(new Color(54,69,87,120));g.drawLine(left,y,left+w,y);
                    if(!xy){g.setColor(Theme.MUTED);String s=fmt(ceiling*(1-i/4.0)+bottom*(i/4.0));g.drawString(s,Math.max(2,left-6-g.getFontMetrics().stringWidth(s)),y+4);}}
                g.setColor(Theme.MUTED);g.drawString(xy?"x: "+fmt(xl)+" … "+fmt(xh)+"   y: "+fmt(lo)+" … "+fmt(hi):"0  …  "+(a.length-1),left,top+h+16);
                if(bars){
                    g.setPaint(new GradientPaint(0,top,bright,0,top+h,dim));
                    for(int i=0;i<a.length;i++){int x0=left+i*w/a.length,v=(int)(h*Math.max(0,Math.min(1,a[i]/ceiling*sensitivity)));if(v>0)g.fillRoundRect(x0,top+h-v,Math.max(1,w/a.length-1),v,3,3);}
                    if(hover!=null&&hover.x>=left&&hover.x<left+w){int i=Math.min(a.length-1,(hover.x-left)*a.length/w);tip(g,"["+i+"] "+fmt(a[i]));}return;
                }
                int[] px=new int[a.length],py=new int[a.length];
                
                double scale=xy?Math.min(w/Math.max(1e-12,xh-xl),h/Math.max(1e-12,hi-lo))*.92*zoom*sensitivity:1;
                for(int i=0;i<a.length;i++){px[i]=xy?pixel(left+w/2.0+panX+(x[i]-(xl/2+xh/2))*scale):left+(int)(w*unit(i,xl,xh));py[i]=xy?pixel(top+h/2.0+panY-(a[i]-(lo/2+hi/2))*scale):pixel(top+h*(.5-(unit(a[i],lo,hi)-.5)*(editing?1:sensitivity)));}
                Shape clip=g.getClip();g.clipRect(left,top,w+1,h+1);
                if(!editing)paintTrail(g,left,top,w,h,xy,xl,xh,lo,hi,scale,bright,dim);
                if(view.kind()==KeflexLenses.Kind.TREE){
                    for(int i=0;i<a.length;i++){int p=view.parents()[i];if(p>=0){g.setColor(new Color(123,103,225,35));g.setStroke(new BasicStroke(9,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.drawLine(px[p],py[p],px[i],py[i]);g.setColor(blend(PURPLE,TEAL,i/(double)Math.max(1,a.length-1)));g.setStroke(new BasicStroke(2.4f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.drawLine(px[p],py[p],px[i],py[i]);}}
                }else if(view.kind()==KeflexLenses.Kind.LINE){
                    Path2D area=new Path2D.Double();area.moveTo(px[0],top+h);for(int i=0;i<a.length;i++)area.lineTo(px[i],py[i]);area.lineTo(px[a.length-1],top+h);area.closePath();
                    g.setPaint(new GradientPaint(0,top,new Color(98,225,199,85),0,top+h,new Color(98,225,199,0)));g.fill(area);
                    g.setPaint(new GradientPaint(left,top,bright,left+w,top,dim));g.setStroke(new BasicStroke(1.6f));g.drawPolyline(px,py,a.length);
                }else if(view.kind()==KeflexLenses.Kind.PATH){
                    for(int i=1;i<a.length;i++){Color c=blend(dim,bright,i/(double)a.length);g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),38));g.setStroke(new BasicStroke(6));g.drawLine(px[i-1],py[i-1],px[i],py[i]);g.setColor(c);g.setStroke(new BasicStroke(1.6f));g.drawLine(px[i-1],py[i-1],px[i],py[i]);}
                }
                if(view.kind()!=KeflexLenses.Kind.LINE)for(int i=0;i<a.length;i++){Color c=blend(dim,bright,i/(double)Math.max(1,a.length-1));g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),45));g.fillOval(px[i]-6,py[i]-6,12,12);g.setColor(c);g.fillOval(px[i]-2,py[i]-2,5,5);}
                if(view.kind()==KeflexLenses.Kind.PATH){g.setColor(GOLD);g.fillOval(px[0]-4,py[0]-4,8,8);}g.setClip(clip);
                if(hover!=null&&hover.x>=left&&hover.x<=left+w&&hover.y>=top&&hover.y<=top+h){
                    int best=0;double d=Double.POSITIVE_INFINITY;for(int i=0;i<a.length;i++){double dd=xy?Math.hypot(hover.x-px[i],hover.y-py[i]):Math.abs(hover.x-px[i]);if(dd<d){d=dd;best=i;}}
                    if(px[best]>=left&&px[best]<=left+w&&py[best]>=top&&py[best]<=top+h){g.setColor(new Color(160,185,202,120));g.drawLine(px[best],top,px[best],top+h);g.drawLine(left,py[best],left+w,py[best]);g.setColor(GOLD);g.fillOval(px[best]-4,py[best]-4,8,8);tip(g,"["+best+"] "+(xy?fmt(x[best])+", ":"")+fmt(a[best]));}
                }
            }finally{g.dispose();}
        }
    }
}
