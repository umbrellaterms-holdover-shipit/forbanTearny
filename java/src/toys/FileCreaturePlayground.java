package toys;

import capabilities.FileCreature;
import capabilities.FilePond;
import capabilities.PondAudio;
import capabilities.MaterialShelf;
import capabilities.AtlasVariants;
import shared.UsageTelemetry;
import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.IdentityHashMap;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Locale;

public final class FileCreaturePlayground {
    static final int CAP=24;
    final JFrame frame=new JFrame("File Creature / Pond");
    final JLabel status=Theme.caption(""),summary=Theme.caption("");
    static final Color INK=new Color(224,242,235), SOFT=new Color(136,177,180), GOLD=new Color(255,212,141);
    static final Color DEEP=new Color(8,27,34), SURFACE=new Color(15,39,46);
    final ArrayList<FilePond.Swimmer> creatures=new ArrayList<>();
    final ArrayList<Ring> rings=new ArrayList<>();
    final ArrayList<FilePond.Food> food=new ArrayList<>();
    Path randomFolder;
    double cameraX=500,cameraY=500,zoom=1;
    FilePond.Swimmer grabbed;
    static final double WORLD=FilePond.WORLD;
    final Random random=new Random();
    final Pond canvas=new Pond();
    final Timer clock=new Timer(16,e->tick());
    final JCheckBox paused=new JCheckBox("Pause"),inspect=new JCheckBox("Genome"),autonomous=new JCheckBox("Autonomous",true),sound=new JCheckBox("Sound",true);
    final PondAudio audio=new PondAudio(this::audioStatus);
    void audioStatus(boolean ok){
        SwingUtilities.invokeLater(()->{
            if(closed)return;
            event("pond-audio",true,ok);
            if(!ok){sound.setSelected(false);audio.enabled(false);status.setText("Spatial audio device unavailable.");}
        });
    }
    void event(String id,boolean background,boolean ok){UsageTelemetry.nativeOperation(frame,id,background,ok,0);}
    final JSlider current=new JSlider(0,100,45);
    final JPanel lab=Theme.card();
    final JTextArea details=new JTextArea(10,25);
    final JComboBox<String> field=new JComboBox<>(new String[]{"Branch / angle","Length / thickness","Muscle / rhythm","Conduct / decay"});
    final JButton[] bits=new JButton[8];
    FilePond.Swimmer selected,firstParent;int organ;boolean loading,closed;
    long lastWake;double waterTime;
    record Ring(double x,double y,int age,float hue,double power){}
    void wave(double x,double y,float hue,double power){if(rings.size()>=64)rings.remove(0);rings.add(new Ring(wrap(x),wrap(y),0,hue,power));}
    public static void main(String[] args){SwingUtilities.invokeLater(FileCreaturePlayground::show);}
    public static void show(){Theme.install();new FileCreaturePlayground().build();}
    double width(){return WORLD;}
    double height(){return WORLD;}
    double wrap(double v){return FilePond.wrap(v,WORLD);}
    double delta(double a,double b){return FilePond.delta(a,b,WORLD);}
    double scale(){return Math.max(.15,Math.max(canvas.getWidth(),canvas.getHeight())/WORLD*zoom);}
    double worldX(double x){return wrap(cameraX+(x-canvas.getWidth()/2.0)/scale());}
    double worldY(double y){return wrap(cameraY+(y-canvas.getHeight()/2.0)/scale());}
    void add(FilePond.Genome genome,double x,double y){
        if(creatures.size()>=CAP){status.setText("Pond full. Release a creature or clear the pond.");return;}
        var s=new FilePond.Swimmer(genome,wrap(x),wrap(y),random.nextDouble()*Math.PI*2);
        creatures.add(s);selected=s;organ=0;ripple(s.x,s.y,.35);refresh();canvas.repaint();
    }
    void publishShelf(){
        if(selected==null){status.setText("Select a creature first.");return;}
        try{var genome=selected.genome;MaterialShelf.publish(new MaterialShelf.Material(MaterialShelf.label(genome.name()),"File Creature",genome.bytes(),0));
            event("material-shelf-publish",false,true);status.setText("Selected creature's genome placed on shared shelf.");}
        catch(Exception ex){UsageTelemetry.reportFailure(frame,"material-shelf-publish",ex);event("material-shelf-publish",false,false);status.setText("Could not publish material.");}
    }
    void hatchShelf(){
        if(creatures.size()>=CAP){status.setText("Pond full.");return;}
        try{var item=MaterialShelf.read();byte[] bytes=AtlasVariants.region(item.bytes(),item.offset(),FilePond.WINDOW_BYTES);
            var genome=new FilePond.Genome(item.name(),null,bytes.length,0,bytes);
            add(genome,cameraX,cameraY);event("material-shelf-read",false,true);
            status.setText("Hatched shelf material from "+item.origin()+" · "+bytes.length+" byte region.");}
        catch(Exception ex){UsageTelemetry.reportFailure(frame,"material-shelf-read",ex);event("material-shelf-read",false,false);status.setText("No readable shared material.");}
    }
    void starters(){
        creatures.clear();rings.clear();food.clear();grabbed=null;firstParent=null;selected=null;cameraX=cameraY=500;zoom=1;
        for(int i=0;i<4;i++)add(FilePond.sample(i),width()*(.27+(i%2)*.45),height()*(.28+(i/2)*.43));
        for(int i=0;i<8;i++)food.add(new FilePond.Food(150+random.nextDouble()*700,150+random.nextDouble()*700));
        status.setText("Four pondlings. Drag a creature, right-click to place food, or middle-drag to explore.");
    }
    void open(List<Path> paths,Long exact){
        if(loading||paths.isEmpty())return;int room=CAP-creatures.size();
        if(room<=0){status.setText("Pond full. Release a creature first.");return;}
        loading=true;status.setText("Reading genome regions (up to 256 MiB source files)…");
        var requested=List.copyOf(paths.subList(0,Math.min(room,paths.size())));
        new SwingWorker<List<FilePond.Genome>,Void>(){
            final ArrayList<String> errors=new ArrayList<>();
            protected List<FilePond.Genome> doInBackground(){
                ArrayList<FilePond.Genome> result=new ArrayList<>();
                for(Path p:requested)try{
                    long size=Files.size(p);
                    if(size<1||size>FilePond.MAX_FILE_BYTES)throw new java.io.IOException("File must contain 1 byte to 256 MiB");
                    long offset=exact==null?random.nextLong(size):exact;
                    result.add(FilePond.read(p,offset));
                }catch(Exception ex){UsageTelemetry.reportFailure(frame,"pond-hatch-file",ex);errors.add(p.getFileName()+": "+ex.getMessage());}
                return result;
            }
            protected void done(){
                loading=false;if(closed)return;
                try{var genomes=get();event("pond-hatch-file",false,!genomes.isEmpty());for(var g:genomes)add(g,cameraX+(random.nextDouble()-.5)*220,cameraY+(random.nextDouble()-.5)*220);
                    status.setText(errors.isEmpty()?"Hatched "+genomes.size()+" creature(s)"+(paths.size()>requested.size()?"; pond capacity reached.":"."):String.join(" | ",errors));
                }catch(Exception e){UsageTelemetry.reportFailure(frame,"pond-hatch-file",e);event("pond-hatch-file",false,false);status.setText("Load failed: "+e.getMessage());}
            }
        }.execute();
    }
    void choose(){
        JFileChooser chooser=new JFileChooser();chooser.setMultiSelectionEnabled(true);
        if(chooser.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION){
            var files=chooser.getSelectedFiles();ArrayList<Path> paths=new ArrayList<>();
            for(File file:files)paths.add(file.toPath());if(paths.isEmpty()&&chooser.getSelectedFile()!=null)paths.add(chooser.getSelectedFile().toPath());open(paths,null);
        }
    }
    void chooseRandomFolder(){
        JFileChooser chooser=new JFileChooser();chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(randomFolder!=null)chooser.setCurrentDirectory(randomFolder.toFile());
        if(chooser.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION){randomFolder=chooser.getSelectedFile().toPath();randomFile();}
    }
    void randomFile(){
        if(randomFolder==null){chooseRandomFolder();return;}
        if(loading)return;if(creatures.size()>=CAP){status.setText("Pond full. Release a creature first.");return;}
        Path folder=randomFolder;loading=true;status.setText("Choosing a random file in "+folder.getFileName()+"…");
        new SwingWorker<FilePond.Genome,Void>(){
            protected FilePond.Genome doInBackground()throws Exception{Path path=FilePond.randomFile(folder,random);return FilePond.read(path,random.nextLong(Files.size(path)));}
            protected void done(){loading=false;if(closed)return;try{var g=get();event("pond-random-file",false,true);add(g,cameraX+(random.nextDouble()-.5)*180,cameraY+(random.nextDouble()-.5)*180);status.setText("Hatched random file: "+g.name());}
                catch(Exception e){UsageTelemetry.reportFailure(frame,"pond-random-file",e);event("pond-random-file",false,false);status.setText("Random file: "+(e.getCause()==null?e.getMessage():e.getCause().getMessage()));}}
        }.execute();
    }
    void placeFood(double x,double y){if(food.size()>=128)food.remove(0);byte[] bytes=new byte[4];random.nextBytes(bytes);food.add(new FilePond.Food(x,y,bytes));event("pond-food",false,true);canvas.repaint();}
    void eat(){
        if(selected==null)return;selected.bite();event("pond-bite",false,true);
        status.setText("Bite! Bring its mouth into contact with food or another creature.");
        tryBite(selected,false);canvas.repaint();
    }
    void tryBite(FilePond.Swimmer s,boolean background){
        if(s.biteTicks<=0)return;
        for(int i=food.size()-1;i>=0;i--){var f=food.get(i);if(s.reaches(f)){
            food.remove(i);s.ingest(f.material());afterMeal(s,f.x,f.y,background);return;}}
        for(int i=creatures.size()-1;i>=0;i--){var prey=creatures.get(i);
            if(s.canEat(prey)){
                // One contact bite consumes the prey's expressed genome, not the original file.
                creatures.remove(i);if(firstParent==prey)firstParent=null;
                if(selected==prey){selected=s;organ=0;}
                s.ingest(prey.genome.bytes());afterMeal(s,prey.x,prey.y,background);
                event("pond-predation",background,true);return;
            }
        }
    }
    void afterMeal(FilePond.Swimmer s,double x,double y,boolean background){
        wave(x,y,s.hue,1.6);event("pond-ingest",background,true);
        canvas.colors.remove(s);if(s==selected){organ=0;status.setText("Ingested material. Anatomy regenerated.");}
        refresh();
    }
    void mutant(){
        if(selected==null)return;
        var s=selected;add(s.genome.mutate(random,s.motion.energy.length*4),s.x+35,s.y-30);
        if(selected!=s)status.setText("A mutant hatched beside its parent.");
    }
    void cross(){
        if(selected==null)return;
        if(firstParent==null){firstParent=selected;status.setText("Choose a second creature, then press Cross again.");canvas.repaint();return;}
        if(firstParent==selected){status.setText("Choose a different creature.");return;}
        var a=firstParent;var b=selected;firstParent=null;
        add(FilePond.Genome.cross(a.genome,b.genome,random),wrap(a.x+delta(a.x,b.x)/2),wrap(a.y+delta(a.y,b.y)/2));
        if(selected!=b)status.setText("Hybrid hatched. Random bit mask selects between the two parent regions.");
    }
    void sibling(){
        if(selected==null)return;
        if(selected.genome.source()!=null)open(List.of(selected.genome.source()),null);
        else mutant();
    }
    void release(){
        if(selected!=null){if(firstParent==selected)firstParent=null;if(grabbed==selected){grabbed.release();grabbed=null;}creatures.remove(selected);selected=creatures.isEmpty()?null:creatures.get(creatures.size()-1);organ=0;refresh();canvas.repaint();}
    }
    void ripple(double x,double y,double force){
        wave(x,y,(float)((waterTime*.08+.48)%1),Math.min(1.6,force*.65));
        for(var s:creatures)s.ripple(x,y,force);
    }
    void tick(){
        audio.listener(cameraX,cameraY);
        if(!paused.isSelected()){
            waterTime+=.016;
            // Snapshot permits an eater to remove prey without invalidating the iteration.
            for(var s:new ArrayList<>(creatures)){
                if(!creatures.contains(s))continue;
                s.step(WORLD,WORLD,current.getValue()/100.0);
                if(autonomous.isSelected()&&!s.held){
                    if(s.age>=s.nextBite){s.bite();s.nextBite=s.age+2.5+s.hue*5;event("pond-bite",true,true);}
                    if(s.age>=s.nextCall){s.nextCall=s.age+5+s.hue*8;makeSound(s,0,true);}
                }
                tryBite(s,true);
                if(s.age>=s.nextWake&&!s.held){
                    s.nextWake=s.age+.85+s.hue*.5;
                    double power=.22+Math.min(.7,Math.hypot(s.vx,s.vy)*.14);
                    wave(s.x,s.y,s.hue,power);
                }
            }
            for(int i=rings.size()-1;i>=0;i--){
                Ring r=rings.get(i);if(r.age>=85){rings.remove(i);continue;}
                // Propagating front transfers a small impulse once when it crosses a body.
                double inner=r.age*3.1,outer=(r.age+1)*3.1;
                for(var s:creatures){double d=FilePond.distance(r.x,r.y,s.x,s.y);
                    if(d>inner&&d<=outer&&!s.held){double strength=r.power*(1-r.age/86.0);
                        double dx=delta(r.x,s.x),dy=delta(r.y,s.y);s.vx+=strength*.22*dx/Math.max(1,d);s.vy+=strength*.22*dy/Math.max(1,d);
                        s.motion.energy[0]=Math.max(s.motion.energy[0],strength*.12);}}
                rings.set(i,new Ring(r.x,r.y,r.age+1,r.hue,r.power));
            }
        }
        canvas.repaint();
    }
    void refresh(){
        summary.setText(creatures.size()+" / "+CAP+" creatures"+(selected==null?"":"   •   "+selected.genome.name()+"   •   "+selected.motion.energy.length+" organs   •   "+selected.meals+" meals"));
        if(selected==null){details.setText("No creature selected.");for(JButton b:bits)b.setEnabled(false);return;}
        var g=selected.genome;byte[] data=g.bytes();var o=selected.motion.body.organs().get(organ);
        int at=FileCreature.address(o,field.getSelectedIndex(),data.length),v=data[at]&255;
        for(int i=0;i<8;i++){bits[i].setEnabled(true);bits[i].setText(Integer.toString((v>>(7-i))&1));}
        details.setText(String.format(Locale.ROOT,"Source: %s%n%,d source bytes%nStart: %,d%nOrgan %d / depth %d%nByte: %,d = 0x%02X%nChildren %d / angle %d%nLength %d / thickness %d%nMuscle %d / rhythm %d%nConduct %d / decay %d%n%s",
            g.name(),g.size(),g.start(),organ,o.depth(),g.address(at),v,o.children(),o.angle(),o.length(),o.thickness(),o.contraction(),o.frequency(),o.conductivity(),o.decay(),selected.motion.body.truncated()?"Growth capped at 96 organs/depth 7":"Natural termination"));
        details.setCaretPosition(0);
    }
    void flip(int bit){
        if(selected==null)return;event("pond-bit-flip",false,true);var s=selected;int at=FileCreature.address(s.motion.body.organs().get(organ),field.getSelectedIndex(),s.genome.bytes().length);
        add(s.genome.flip(at,bit),s.x+30,s.y+30);if(selected!=s)status.setText("One-bit mutant hatched; parent remains unchanged.");
    }
    void exact(){
        if(selected==null||selected.genome.source()==null){status.setText("Select a creature hatched from a real file.");return;}
        String input=JOptionPane.showInputDialog(frame,"Start byte (0 to "+(selected.genome.size()-1)+")",Long.toString(selected.genome.start()));
        if(input!=null)try{event("pond-exact-offset",false,true);open(List.of(selected.genome.source()),Long.parseLong(input.trim()));}catch(NumberFormatException e){UsageTelemetry.reportFailure(frame,"pond-exact-offset",e);status.setText("Enter an integer byte offset.");}
    }
    void audition(){if(selected!=null)makeSound(selected,organ,false);}
    void makeSound(FilePond.Swimmer caller,int index,boolean background){
        caller.call();wave(caller.px(0),caller.py(0),(caller.hue+.2f)%1,1.25);
        event("pond-call",background,true);
        if(sound.isSelected()){boolean queued=audio.emit(caller.motion,index,caller.px(0),caller.py(0));event("pond-audio-queue",background,queued);}
    }
    JButton tool(String text,Runnable action,boolean primary){
        JButton b=new JButton(text){
            protected void paintComponent(Graphics g){Graphics2D p=(Graphics2D)g.create();
                p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                boolean hot=getModel().isRollover(),down=getModel().isPressed();
                Color c=primary?(down?new Color(49,112,99):hot?new Color(66,127,109):new Color(38,86,78)):(hot?new Color(37,68,75):new Color(19,43,50));
                p.setColor(c);p.fillRoundRect(0,0,getWidth()-1,getHeight()-1,15,15);
                p.setColor(isFocusOwner()?Theme.ACCENT:primary?new Color(82,153,131):new Color(40,76,83));p.drawRoundRect(0,0,getWidth()-1,getHeight()-1,15,15);p.dispose();super.paintComponent(g);
            }
        };b.setOpaque(false);b.setContentAreaFilled(false);b.setBorderPainted(false);b.setRolloverEnabled(true);
        b.setForeground(INK);b.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,13));b.setBorder(BorderFactory.createEmptyBorder(8,12,8,12));b.addActionListener(e->action.run());return b;
    }
    JPanel group(String name,Component... controls){
        JPanel section=new JPanel(new BorderLayout(0,3));section.setOpaque(false);
        JLabel label=new JLabel(name);label.setForeground(SOFT);label.setFont(new Font(Font.SANS_SERIF,Font.BOLD,10));section.add(label,BorderLayout.NORTH);
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.LEFT,5,0));buttons.setOpaque(false);for(Component control:controls)buttons.add(control);
        section.add(buttons,BorderLayout.CENTER);return section;
    }
    void build(){
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel top=new JPanel(new BorderLayout(8,8));top.setOpaque(false);
        JPanel titleRow=new JPanel(new BorderLayout());titleRow.setOpaque(false);
        JPanel title=new JPanel(new GridLayout(0,1,0,2));title.setOpaque(false);
        JLabel eyebrow=new JLabel("F O R B A N T E A R N Y   /   L I V I N G   M A T E R I A L");eyebrow.setForeground(SOFT);eyebrow.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,10));
        JLabel heading=new JLabel("File Creature");heading.setForeground(INK);heading.setFont(new Font(Font.SERIF,Font.PLAIN,30));
        title.add(eyebrow);title.add(heading);titleRow.add(title,BorderLayout.WEST);
        JPanel env=new JPanel(new FlowLayout(FlowLayout.RIGHT,9,6));env.setOpaque(false);
        JLabel flow=new JLabel("Current");flow.setForeground(SOFT);env.add(flow);current.setPreferredSize(new Dimension(105,25));current.setOpaque(false);env.add(current);
        paused.setOpaque(false);inspect.setOpaque(false);autonomous.setOpaque(false);sound.setOpaque(false);env.add(paused);env.add(autonomous);env.add(sound);env.add(inspect);
        sound.addActionListener(e->audio.enabled(sound.isSelected()));titleRow.add(env,BorderLayout.EAST);top.add(titleRow,BorderLayout.NORTH);
        JPanel dock=new JPanel(new FlowLayout(FlowLayout.LEFT,14,4));dock.setOpaque(false);
        dock.add(group("HATCH",tool("Add random file",this::randomFile,true),tool("Open files",this::choose,false),tool("Folder…",this::chooseRandomFolder,false)));
        dock.add(group("CREATURE",tool("Eat",this::eat,true),tool("Make sound",this::audition,true),tool("Mutate",this::mutant,false),tool("Sibling",this::sibling,false),tool("Cross",this::cross,false),tool("Release",this::release,false)));
        dock.add(group("MATERIAL SHELF",tool("Hatch shelf",this::hatchShelf,true),tool("Share creature",this::publishShelf,false)));
        dock.add(group("POND",tool("Start over",this::starters,false),tool("Clear",()->{creatures.clear();rings.clear();food.clear();grabbed=null;selected=firstParent=null;refresh();},false)));
        // A scrollable command dock stays reachable on narrow windows.
        JScrollPane dockScroll=new JScrollPane(dock,ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        dockScroll.setOpaque(false);dockScroll.getViewport().setOpaque(false);dockScroll.setBorder(null);dockScroll.getHorizontalScrollBar().setUnitIncrement(20);
        top.add(dockScroll,BorderLayout.CENTER);
        JPanel tools=new JPanel();tools.setLayout(new BoxLayout(tools,BoxLayout.Y_AXIS));
        tools.add(Theme.caption("Selected organ / hatch a one-bit variant"));tools.add(field);field.addActionListener(e->refresh());
        JPanel bitrow=new JPanel(new GridLayout(1,8,2,0));
        for(int i=0;i<8;i++){final int bit=7-i;bits[i]=new JButton("0");bits[i].setMargin(new Insets(4,2,4,2));bits[i].addActionListener(e->flip(bit));bitrow.add(bits[i]);}
        tools.add(bitrow);tools.add(Theme.action("Hatch at exact byte…",this::exact));
        lab.add(tools,BorderLayout.NORTH);details.setEditable(false);details.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));lab.add(new JScrollPane(details),BorderLayout.CENTER);
        lab.setPreferredSize(new Dimension(270,300));lab.setVisible(false);
        JPanel center=new JPanel(new BorderLayout(8,0));center.add(canvas,BorderLayout.CENTER);center.add(lab,BorderLayout.EAST);
        inspect.addActionListener(e->{lab.setVisible(inspect.isSelected());center.revalidate();center.repaint();});
        JPanel footer=new JPanel(new BorderLayout(12,0));footer.setOpaque(false);status.setForeground(SOFT);summary.setForeground(INK);footer.add(status,BorderLayout.CENTER);footer.add(summary,BorderLayout.EAST);
        JPanel root=new JPanel(new BorderLayout(0,10));root.setBackground(DEEP);root.setBorder(BorderFactory.createEmptyBorder(13,16,12,16));
        center.setOpaque(false);root.add(top,BorderLayout.NORTH);root.add(center,BorderLayout.CENTER);root.add(footer,BorderLayout.SOUTH);frame.setContentPane(root);
        frame.setSize(1150,730);frame.setMinimumSize(new Dimension(820,510));frame.setLocationByPlatform(true);
        frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){closed=true;clock.stop();audio.close();}});
        canvas.setTransferHandler(new TransferHandler(){
            public boolean canImport(TransferSupport s){return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);}
            public boolean importData(TransferSupport s){if(!canImport(s)||loading)return false;
                try{Object data=s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if(data instanceof List<?> files){ArrayList<Path> paths=new ArrayList<>();for(Object o:files)if(o instanceof File f&&f.isFile())paths.add(f.toPath());
                        if(!paths.isEmpty()){open(paths,null);return true;}}
                }catch(Exception e){UsageTelemetry.reportFailure(frame,"pond-drop",e);status.setText("Drop failed: "+e.getMessage());}return false;
            }
        });
        UsageTelemetry.register(frame);frame.setVisible(true);starters();clock.start();
    }
    final class Pond extends JPanel{
        final BufferedImage waterTile=makeWaterTile();
        final IdentityHashMap<FilePond.Swimmer,Color[]> colors=new IdentityHashMap<>();
        Pond(){
            setBackground(new Color(7,24,32));setMinimumSize(new Dimension(320,240));
            MouseAdapter mouse=new MouseAdapter(){
                double grabDX,grabDY;int lastX,lastY,downX,downY;boolean panning,dragged;
                public void mousePressed(MouseEvent e){
                    lastX=downX=e.getX();lastY=downY=e.getY();dragged=false;
                    double x=worldX(e.getX()),y=worldY(e.getY());
                    if(SwingUtilities.isMiddleMouseButton(e)||e.isShiftDown()){panning=true;return;}
                    if(SwingUtilities.isRightMouseButton(e)){placeFood(x,y);return;}
                    if(!SwingUtilities.isLeftMouseButton(e))return;
                    for(int i=creatures.size()-1;i>=0;i--){var s=creatures.get(i);int hit=s.hit(x,y);
                        if(hit>=0){selected=s;organ=hit;s.motion.poke(hit);event("pond-poke",false,true);grabbed=s;s.grab();
                            grabDX=delta(x,s.x);grabDY=delta(y,s.y);refresh();repaint();return;}}
                    ripple(x,y,2.5);event("pond-stir",false,true);repaint();
                }
                public void mouseDragged(MouseEvent e){
                    if(Math.hypot(e.getX()-downX,e.getY()-downY)>3)dragged=true;
                    if(panning){cameraX=wrap(cameraX-(e.getX()-lastX)/scale());cameraY=wrap(cameraY-(e.getY()-lastY)/scale());}
                    else if(grabbed!=null){grabbed.drag(worldX(e.getX())+grabDX,worldY(e.getY())+grabDY);}
                    else if((e.getModifiersEx()&MouseEvent.BUTTON1_DOWN_MASK)!=0){long now=System.nanoTime();if(now-lastWake>55_000_000L){lastWake=now;ripple(worldX(e.getX()),worldY(e.getY()),1.3);event("pond-stir",false,true);}}
                    lastX=e.getX();lastY=e.getY();repaint();
                }
                public void mouseReleased(MouseEvent e){
                    if(grabbed!=null){var s=grabbed;s.release();grabbed=null;
                        if(dragged)event("pond-drag",false,true);if(!dragged&&e.getClickCount()==2)mutant();}
                    if(panning&&dragged)event("pond-pan",false,true);panning=false;repaint();
                }
                public void mouseWheelMoved(MouseWheelEvent e){
                    double amount=e.getPreciseWheelRotation();
                    if(e.isControlDown()){double x=worldX(e.getX()),y=worldY(e.getY());zoom=Math.max(1,Math.min(6,zoom*Math.pow(1.15,-amount)));
                        cameraX=wrap(x-(e.getX()-getWidth()/2.0)/scale());cameraY=wrap(y-(e.getY()-getHeight()/2.0)/scale());event("pond-zoom",false,true);}
                    else {if(e.isShiftDown())cameraX=wrap(cameraX+amount*45/scale());else cameraY=wrap(cameraY+amount*45/scale());event("pond-pan",false,true);}
                    repaint();
                }
            };
            addMouseListener(mouse);addMouseMotionListener(mouse);addMouseWheelListener(mouse);
            String[] keys={"LEFT","RIGHT","UP","DOWN"};int[] dx={-1,1,0,0},dy={0,0,-1,1};
            for(int i=0;i<keys.length;i++){final int k=i;String key="pond-pan-"+keys[i];getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(keys[i]),key);
                getActionMap().put(key,new AbstractAction(){public void actionPerformed(ActionEvent e){cameraX=wrap(cameraX+dx[k]*45/scale());cameraY=wrap(cameraY+dy[k]*45/scale());event("pond-pan",false,true);repaint();}});}
        }
        static Color alpha(Color c,int a){return new Color(c.getRed(),c.getGreen(),c.getBlue(),Math.max(0,Math.min(255,a)));}
        static Color mix(Color a,Color b,double t){return new Color((int)(a.getRed()*(1-t)+b.getRed()*t),(int)(a.getGreen()*(1-t)+b.getGreen()*t),(int)(a.getBlue()*(1-t)+b.getBlue()*t));}
        // One small periodic texture, built once. The simulation and visual scale remain separate.
        BufferedImage makeWaterTile(){
            int n=256;BufferedImage img=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);
            for(int y=0;y<n;y++)for(int x=0;x<n;x++){
                double u=x*2*Math.PI/n,v=y*2*Math.PI/n;
                double a=.5+.5*Math.sin(u+1.4*Math.sin(v)+.5*Math.cos(2*u-v));
                double b=.5+.5*Math.cos(2*v-u+.6*Math.sin(2*u));
                double c=Math.pow(.5+.5*Math.sin(3*u+2*v+Math.sin(u-v)),10);
                double light=.48*a+.26*b+.08*c;
                int r=(int)(5+13*light),g=(int)(27+43*light),bl=(int)(37+48*light);
                img.setRGB(x,y,(r<<16)|(g<<8)|bl);
            }
            return img;
        }
        void halo(Graphics2D p,double x,double y,double r,Color color,int opacity){
            if(r<=0)return;
            p.setPaint(new RadialGradientPaint(new Point2D.Double(x,y),(float)r,new float[]{0,.42f,1},
                new Color[]{alpha(color,opacity),alpha(color,opacity/3),alpha(color,0)}));
            p.fill(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
        }
        boolean visible(Rectangle clip,double x,double y,double margin){
            return clip==null||clip.intersects(x-margin,y-margin,2*margin,2*margin);
        }
        protected void paintComponent(Graphics g){
            super.paintComponent(g);Graphics2D p=(Graphics2D)g.create();
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            p.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            int w=getWidth(),h=getHeight();if(w<1||h<1){p.dispose();return;}
            colors.keySet().removeIf(s->!creatures.contains(s));
            p.setColor(new Color(5,24,32));p.fillRect(0,0,w,h);
            Graphics2D world=(Graphics2D)p.create();
            world.translate(w/2.0,h/2.0);world.scale(scale(),scale());world.translate(-cameraX,-cameraY);
            Rectangle view=world.getClipBounds();
            // All backgrounds first, so a neighboring tile never paints over a crossing wave.
            for(int tx=-1;tx<=1;tx++)for(int ty=-1;ty<=1;ty++)world.drawImage(waterTile,(int)(tx*WORLD),(int)(ty*WORLD),(int)WORLD,(int)WORLD,null);
            for(int tx=-1;tx<=1;tx++)for(int ty=-1;ty<=1;ty++){
                double dx=tx*WORLD,dy=ty*WORLD;
                if(view!=null&&!view.intersects(dx-200,dy-200,WORLD+400,WORLD+400))continue;
                Graphics2D tile=(Graphics2D)world.create();tile.translate(dx,dy);
                Rectangle clip=tile.getClipBounds();
                drawWater(tile,clip);
                for(var f:food)if(visible(clip,f.x,f.y,22))drawFood(tile,f);
                for(Ring ring:rings)if(visible(clip,ring.x,ring.y,285))drawRipple(tile,ring);
                for(var s:creatures)if(visible(clip,s.x,s.y,200))drawCreature(tile,s);
                tile.dispose();
            }
            world.dispose();
            // Soft screen-space light and a thin aquarium frame.
            p.setPaint(new RadialGradientPaint(new Point2D.Double(w*.48,h*.43),(float)Math.max(w,h)*.72f,
                new float[]{0,.62f,1},new Color[]{new Color(2,15,25,0),new Color(2,15,25,7),new Color(1,12,19,132)}));
            p.fillRect(0,0,w,h);
            p.setColor(new Color(68,126,133,155));p.drawRoundRect(0,0,w-1,h-1,14,14);
            drawHud(p,w,h);p.dispose();
        }
        void drawWater(Graphics2D p,Rectangle clip){
            // Sparse, translucent suspended plankton. Positions repeat with the world.
            for(int i=0;i<125;i++){
                double x=wrap(i*137.13+Math.sin(waterTime*.19+i)*12),y=wrap(i*71.83+waterTime*(.65+i%3));
                if(!visible(clip,x,y,8))continue;
                int a=18+i%5*9;double r=.7+i%3*.5;
                p.setColor(new Color(151,220,211,a));p.fill(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
                if(i%13==0){p.setColor(new Color(161,231,219,12));p.draw(new Ellipse2D.Double(x-4,y-4,8,8));}
            }
            p.setStroke(new BasicStroke(.8f));
            for(int i=0;i<12;i++){
                double x=wrap(i*83.17+waterTime*1.5),y=wrap(i*163.6);
                if(!visible(clip,x,y,40))continue;
                p.setColor(new Color(124,197,195,13));
                p.draw(new Arc2D.Double(x-25,y-13,50,26,25+i*18,105,Arc2D.OPEN));
            }
        }
        void drawFood(Graphics2D p,FilePond.Food f){
            double r=4+.7*Math.sin(waterTime*2+f.x);
            halo(p,f.x,f.y,19,GOLD,68);
            p.setColor(new Color(247,186,101,175));p.fill(new Ellipse2D.Double(f.x-r,f.y-r,2*r,2*r));
            p.setColor(new Color(255,239,179));p.fill(new Ellipse2D.Double(f.x-r*.5,f.y-r*.65,r,r));
            p.setColor(new Color(255,217,141,72));p.setStroke(new BasicStroke(.8f));p.draw(new Ellipse2D.Double(f.x-r-3,f.y-r-3,2*r+6,2*r+6));
        }
        void drawRipple(Graphics2D p,Ring ring){
            double radius=ring.age*3.1+5,fade=Math.max(0,1-ring.age/86.0);
            int a=(int)(Math.min(1,ring.power)*fade*190);
            if(a<2)return;
            // Iridescent displaced ridges: bright upper lip, deep colored trough and translucent crest.
            for(int band=0;band<3;band++){
                double q=radius-band*13;if(q<3)continue;
                double depth=(5+ring.power*8)*fade/(band+1);
                Color c=Color.getHSBColor((ring.hue+band*.13f+ring.age*.003f)%1,.78f,1);
                Color d=Color.getHSBColor((ring.hue+band*.13f+.38f)%1,.87f,.68f);
                Shape crest=new Ellipse2D.Double(ring.x-q,ring.y-q-depth,2*q,2*q);
                Shape trough=new Ellipse2D.Double(ring.x-q,ring.y-q+depth*.55,2*q,2*q);
                p.setStroke(new BasicStroke((float)(depth*2+2),BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                p.setColor(alpha(d,a/(4+band)));p.draw(trough);
                p.setStroke(new BasicStroke((float)(depth+1)));p.setColor(alpha(c,a/(3+band)));p.draw(crest);
                p.setStroke(new BasicStroke(1.5f));p.setColor(alpha(c,a/(band+1)));p.draw(crest);
                p.setColor(alpha(mix(c,Color.WHITE,.62),a/(2+band)));
                p.draw(new Arc2D.Double(ring.x-q,ring.y-q-depth-1,2*q,2*q,25,145,Arc2D.OPEN));
            }
        }
        Color[] palette(FilePond.Swimmer s){
            return colors.computeIfAbsent(s,k->{
                Color body=Color.getHSBColor(k.hue,.54f,.87f);
                return new Color[]{body,mix(body,new Color(239,255,232),.60),mix(body,new Color(5,36,47),.64),Color.getHSBColor((k.hue+.13f)%1,.46f,.96f)};
            });
        }
        // Tapered, subtly curved living tissue instead of a collection of graph edges.
        Shape tissue(double ax,double ay,double bx,double by,double root,double tip,double bend){
            double dx=bx-ax,dy=by-ay,d=Math.max(.001,Math.hypot(dx,dy)),nx=-dy/d,ny=dx/d;
            double mx=(ax+bx)/2+nx*bend,my=(ay+by)/2+ny*bend;
            Path2D q=new Path2D.Double();
            q.moveTo(ax+nx*root,ay+ny*root);
            q.quadTo(mx+nx*(root+tip)*.5,my+ny*(root+tip)*.5,bx+nx*tip,by+ny*tip);
            q.quadTo(bx+dx/d*tip,by+dy/d*tip,bx-nx*tip,by-ny*tip);
            q.quadTo(mx-nx*(root+tip)*.5,my-ny*(root+tip)*.5,ax-nx*root,ay-ny*root);q.closePath();return q;
        }
        void drawCreature(Graphics2D p,FilePond.Swimmer s){
            var nodes=s.motion.body.organs();Color[] c=palette(s);Color body=c[0],pearl=c[1],shadow=c[2],accent=c[3];
            double rx=s.px(0),ry=s.py(0);
            halo(p,rx,ry,35,body,45+(int)(s.motion.energy[0]*30));
            if(s.biteTicks>0){double r=14+4*Math.sin(s.biteTicks*.25);p.setColor(alpha(GOLD,190));p.setStroke(new BasicStroke(2));p.draw(new Arc2D.Double(rx-r,ry-r,2*r,2*r,40,280,Arc2D.OPEN));}
            if(s.nourishment>0)halo(p,rx,ry,31,GOLD,(int)(s.nourishment*115));
            if(s.callGlow>0){
                double r=15+95*(1-s.callGlow);for(int k=0;k<3;k++){double q=r-k*10;if(q<1)continue;
                    p.setColor(new Color(196,177,255,(int)(s.callGlow*170/(k+1))));p.setStroke(new BasicStroke(k==0?1.7f:.9f));p.draw(new Ellipse2D.Double(rx-q,ry-q,q*2,q*2));}
            }
            for(int i=1;i<nodes.size();i++){
                var o=nodes.get(i);int parent=o.parent();double ax=s.px(parent),ay=s.py(parent),bx=s.px(i),by=s.py(i);
                double len=Math.hypot(bx-ax,by-ay);if(len<.01)continue;
                double r=(2+o.thickness()*.29)*Math.max(.5,s.scale),tip=r*.48;
                double bend=Math.sin(s.motion.time*1.4+i*.77)*Math.min(6,len*.09);
                Shape shape=tissue(ax,ay,bx,by,r,tip,bend);
                p.setColor(alpha(body,27));p.setStroke(new BasicStroke(8,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));p.draw(shape);
                p.setPaint(new GradientPaint((float)ax,(float)ay,alpha(shadow,225),(float)bx,(float)by,alpha(body,235)));
                p.fill(shape);p.setColor(alpha(pearl,90));p.setStroke(new BasicStroke(.7f));p.draw(shape);
                double energy=s.motion.energy[i];if(energy>.04){
                    double t=.5+.38*Math.sin(s.motion.time*3.3-i*.4);double x=ax+(bx-ax)*t,y=ay+(by-ay)*t;
                    p.setColor(alpha(pearl,(int)(energy*230)));p.fill(new Ellipse2D.Double(x-1.5,y-1.5,3,3));}
            }
            for(int i=nodes.size()-1;i>=0;i--){
                var o=nodes.get(i);double x=s.px(i),y=s.py(i),e=s.motion.energy[i];
                double r=(i==0?8.5:2.1)+o.thickness()*.24+e*2;
                if(i!=0)r*=Math.max(.58,s.scale);
                if(i==0||o.children()==0||e>.25)halo(p,x,y,r*2.5,body,25+(int)(e*60));
                p.setPaint(new RadialGradientPaint(new Point2D.Double(x-r*.3,y-r*.35),(float)(r*1.4),
                    new float[]{0,.48f,1},new Color[]{alpha(mix(pearl,accent,.18),242),alpha(body,240),alpha(shadow,238)}));
                p.fill(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
                p.setColor(alpha(pearl,i==0?190:105));p.setStroke(new BasicStroke(.8f));p.draw(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
                if(i==0){
                    double k=r*.28;p.setColor(alpha(shadow,240));p.fill(new Ellipse2D.Double(x-k,y-k,k*2,k*2));
                    p.setColor(alpha(pearl,225));p.fill(new Ellipse2D.Double(x-k*.7,y-k*.9,k*.8,k*.8));
                }
                if(e>.16){p.setColor(alpha(new Color(245,255,232),(int)(e*215)));p.fill(new Ellipse2D.Double(x-r*.3,y-r*.3,r*.6,r*.6));}
                if(s==selected&&i==organ){
                    p.setColor(alpha(pearl,175));p.setStroke(new BasicStroke(1.1f));
                    p.draw(new Arc2D.Double(x-r-5,y-r-5,2*r+10,2*r+10,24,130,Arc2D.OPEN));
                    p.draw(new Arc2D.Double(x-r-5,y-r-5,2*r+10,2*r+10,204,130,Arc2D.OPEN));
                }
            }
            if(s==firstParent){p.setColor(alpha(Theme.ACCENT,175));p.setStroke(new BasicStroke(1.4f));p.draw(new Ellipse2D.Double(rx-19,ry-19,38,38));}
        }
        void pill(Graphics2D p,int x,int y,int w,int h){
            p.setColor(new Color(6,24,31,221));p.fillRoundRect(x,y,w,h,16,16);
            p.setColor(new Color(67,123,129,155));p.drawRoundRect(x,y,w,h,16,16);
        }
        void drawHud(Graphics2D p,int w,int h){
            p.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
            String hint="Drag to hold  ·  Right-click food  ·  Scroll / Shift-scroll to roam  ·  Ctrl-scroll zoom";
            int hw=Math.min(w-24,p.getFontMetrics().stringWidth(hint)+24);
            if(hw>0){pill(p,12,12,hw,31);Shape old=p.getClip();p.clipRect(23,12,Math.max(0,hw-20),31);p.setColor(INK);p.drawString(hint,24,32);p.setClip(old);}
            if(creatures.isEmpty()){
                p.setFont(new Font(Font.SERIF,Font.PLAIN,27));String text="An empty little ocean";p.setColor(INK);p.drawString(text,(w-p.getFontMetrics().stringWidth(text))/2,h/2);
                p.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,13));text="Drop in a file and see what lives inside.";p.setColor(SOFT);p.drawString(text,(w-p.getFontMetrics().stringWidth(text))/2,h/2+25);
            }
            if(selected!=null&&h>155){
                int boxW=Math.min(260,w-24);pill(p,12,h-83,boxW,69);
                Color[] c=palette(selected);p.setColor(c[0]);p.fillOval(24,h-66,11,11);
                p.setFont(new Font(Font.SANS_SERIF,Font.BOLD,13));p.setColor(INK);
                String name=selected.genome.name();while(name.length()>1&&p.getFontMetrics().stringWidth(name)>boxW-43)name=name.substring(0,name.length()-1);
                if(!name.equals(selected.genome.name())&&name.length()>2)name=name.substring(0,name.length()-1)+"…";p.drawString(name,43,h-55);
                p.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,11));p.setColor(SOFT);
                p.drawString(selected.motion.energy.length+" organs  /  "+selected.meals+" meals"+(selected.biteTicks>0?"  /  BITING":""),24,h-36);
                int barW=Math.max(1,boxW-25);p.setColor(new Color(34,64,68));p.fillRoundRect(24,h-26,barW,4,4,4);
                p.setColor(c[1]);p.fillRoundRect(24,h-26,(int)(barW*selected.motion.energy[organ]),4,4,4);
            }
            if(w>510&&h>220)drawMap(p,w,h);
        }
        void drawMap(Graphics2D p,int w,int h){
            int size=102,x=w-size-24,y=h-size-42;
            pill(p,x-10,y-10,size+20,size+34);
            p.setColor(new Color(10,38,48));p.fillRoundRect(x,y,size,size,9,9);
            Shape old=p.getClip();p.clip(new RoundRectangle2D.Double(x,y,size,size,9,9));
            p.setColor(new Color(100,168,169,42));p.drawLine(x+size/2,y,x+size/2,y+size);p.drawLine(x,y+size/2,x+size,y+size/2);
            for(var f:food){p.setColor(alpha(GOLD,165));p.fillOval(x+(int)(f.x/WORLD*size),y+(int)(f.y/WORLD*size),2,2);}
            for(var s:creatures){p.setColor(palette(s)[1]);int d=s==selected?6:4;p.fillOval(x+(int)(s.x/WORLD*size)-d/2,y+(int)(s.y/WORLD*size)-d/2,d,d);}
            p.setColor(new Color(204,235,226,130));p.setStroke(new BasicStroke(1));
            double vw=w/scale()/WORLD*size,vh=h/scale()/WORLD*size;
            for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++)p.draw(new Rectangle2D.Double(x+cameraX/WORLD*size-vw/2+i*size,y+cameraY/WORLD*size-vh/2+j*size,vw,vh));
            p.setClip(old);p.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,10));p.setColor(SOFT);p.drawString(String.format(Locale.ROOT,"1 km loop  ·  %.1f×",zoom),x,y+size+15);
        }
    }
}
