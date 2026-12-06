package toys;

import capabilities.FileCreature;
import capabilities.FilePond;
import shared.Theme;
import javax.swing.*;
import javax.sound.sampled.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.awt.geom.*;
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
    final ArrayList<FilePond.Swimmer> creatures=new ArrayList<>();
    final ArrayList<Ring> rings=new ArrayList<>();
    final Random random=new Random();
    final Pond canvas=new Pond();
    final Timer clock=new Timer(16,e->tick());
    final JCheckBox paused=new JCheckBox("Pause"),inspect=new JCheckBox("Genome");
    final JSlider current=new JSlider(0,100,45);
    final JPanel lab=Theme.card();
    final JTextArea details=new JTextArea(10,25);
    final JComboBox<String> field=new JComboBox<>(new String[]{"Branch / angle","Length / thickness","Muscle / rhythm","Conduct / decay"});
    final JButton[] bits=new JButton[8];
    FilePond.Swimmer selected,firstParent;int organ;boolean loading,closed,auditioning;
    long lastWake;double waterTime;Clip clip;
    record Ring(double x,double y,int age){}
    public static void main(String[] args){SwingUtilities.invokeLater(FileCreaturePlayground::show);}
    public static void show(){Theme.install();new FileCreaturePlayground().build();}
    double width(){return Math.max(300,canvas.getWidth());}
    double height(){return Math.max(200,canvas.getHeight());}
    void add(FilePond.Genome genome,double x,double y){
        if(creatures.size()>=CAP){status.setText("Pond full. Release a creature or clear the pond.");return;}
        var s=new FilePond.Swimmer(genome,Math.max(30,Math.min(width()-30,x)),Math.max(30,Math.min(height()-30,y)),random.nextDouble()*Math.PI*2);
        creatures.add(s);selected=s;organ=0;ripple(s.x,s.y,.35);refresh();canvas.repaint();
    }
    void starters(){
        creatures.clear();rings.clear();firstParent=null;selected=null;
        for(int i=0;i<4;i++)add(FilePond.sample(i),width()*(.27+(i%2)*.45),height()*(.28+(i/2)*.43));
        status.setText("Four pondlings. Stir the water, double-click to hatch a mutant.");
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
                }catch(Exception ex){errors.add(p.getFileName()+": "+ex.getMessage());}
                return result;
            }
            protected void done(){
                loading=false;if(closed)return;
                try{var genomes=get();for(var g:genomes)add(g,width()*(.25+random.nextDouble()*.5),height()*(.25+random.nextDouble()*.5));
                    status.setText(errors.isEmpty()?"Hatched "+genomes.size()+" creature(s)"+(paths.size()>requested.size()?"; pond capacity reached.":"."):String.join(" | ",errors));
                }catch(Exception e){status.setText("Load failed: "+e.getMessage());}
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
        add(FilePond.Genome.cross(a.genome,b.genome,random),(a.x+b.x)/2,(a.y+b.y)/2);
        if(selected!=b)status.setText("Hybrid hatched. Random bit mask selects between the two parent regions.");
    }
    void sibling(){
        if(selected==null)return;
        if(selected.genome.source()!=null)open(List.of(selected.genome.source()),null);
        else mutant();
    }
    void release(){
        if(selected!=null){if(firstParent==selected)firstParent=null;creatures.remove(selected);selected=creatures.isEmpty()?null:creatures.get(creatures.size()-1);organ=0;refresh();canvas.repaint();}
    }
    void ripple(double x,double y,double force){
        if(rings.size()>=48)rings.remove(0);rings.add(new Ring(x,y,0));
        for(var s:creatures)s.ripple(x,y,force);
    }
    void tick(){
        if(!paused.isSelected()){
            waterTime+=.016;
            for(var s:creatures)s.step(width(),height(),current.getValue()/100.0);
            for(int i=rings.size()-1;i>=0;i--){Ring r=rings.get(i);if(r.age>=38)rings.remove(i);else rings.set(i,new Ring(r.x,r.y,r.age+1));}
        }
        canvas.repaint();
    }
    void refresh(){
        summary.setText(creatures.size()+" / "+CAP+" creatures"+(selected==null?"":"   •   "+selected.genome.name()+"   •   "+selected.motion.energy.length+" organs"));
        if(selected==null){details.setText("No creature selected.");for(JButton b:bits)b.setEnabled(false);return;}
        var g=selected.genome;byte[] data=g.bytes();var o=selected.motion.body.organs().get(organ);
        int at=FileCreature.address(o,field.getSelectedIndex(),data.length),v=data[at]&255;
        for(int i=0;i<8;i++){bits[i].setEnabled(true);bits[i].setText(Integer.toString((v>>(7-i))&1));}
        details.setText(String.format(Locale.ROOT,"Source: %s%n%,d source bytes%nStart: %,d%nOrgan %d / depth %d%nByte: %,d = 0x%02X%nChildren %d / angle %d%nLength %d / thickness %d%nMuscle %d / rhythm %d%nConduct %d / decay %d%n%s",
            g.name(),g.size(),g.start(),organ,o.depth(),g.address(at),v,o.children(),o.angle(),o.length(),o.thickness(),o.contraction(),o.frequency(),o.conductivity(),o.decay(),selected.motion.body.truncated()?"Growth capped at 96 organs/depth 7":"Natural termination"));
        details.setCaretPosition(0);
    }
    void flip(int bit){
        if(selected==null)return;var s=selected;int at=FileCreature.address(s.motion.body.organs().get(organ),field.getSelectedIndex(),s.genome.bytes().length);
        add(s.genome.flip(at,bit),s.x+30,s.y+30);if(selected!=s)status.setText("One-bit mutant hatched; parent remains unchanged.");
    }
    void exact(){
        if(selected==null||selected.genome.source()==null){status.setText("Select a creature hatched from a real file.");return;}
        String input=JOptionPane.showInputDialog(frame,"Start byte (0 to "+(selected.genome.size()-1)+")",Long.toString(selected.genome.start()));
        if(input!=null)try{open(List.of(selected.genome.source()),Long.parseLong(input.trim()));}catch(NumberFormatException e){status.setText("Enter an integer byte offset.");}
    }
    void audition(){
        if(selected==null||auditioning)return;auditioning=true;var snapshot=selected.motion.copy();int index=organ;
        new SwingWorker<Clip,Void>(){
            protected Clip doInBackground()throws Exception{byte[] data=snapshot.audition(index);Clip c=AudioSystem.getClip();
                try{c.open(new AudioFormat(24000,16,1,true,false),data,0,data.length);return c;}catch(Exception e){c.close();throw e;}}
            protected void done(){auditioning=false;try{Clip c=get();if(closed){c.close();return;}if(clip!=null)clip.close();clip=c;c.start();
                Timer stop=new Timer(1500,e->{c.close();if(clip==c)clip=null;});stop.setRepeats(false);stop.start();
            }catch(Exception e){if(!closed)status.setText("Audio unavailable: "+e.getMessage());}}
        }.execute();
    }
    void build(){
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        JPanel row=Theme.row();
        row.add(Theme.action("Drop / open files",this::choose));row.add(Theme.action("Hatch mutant",this::mutant));
        row.add(Theme.action("New sibling",this::sibling));row.add(Theme.action("Cross",this::cross));
        row.add(Theme.action("Listen",this::audition));row.add(Theme.action("Release",this::release));top.add(row);
        JPanel second=Theme.row();second.add(new JLabel("Current"));current.setPreferredSize(new Dimension(120,26));second.add(current);
        second.add(paused);second.add(inspect);second.add(Theme.action("Starter pond",this::starters));
        second.add(Theme.action("Clear",()->{creatures.clear();rings.clear();selected=firstParent=null;refresh();}));
        second.add(summary);top.add(second);
        JPanel tools=new JPanel();tools.setLayout(new BoxLayout(tools,BoxLayout.Y_AXIS));
        tools.add(Theme.caption("Selected organ / hatch a one-bit variant"));tools.add(field);field.addActionListener(e->refresh());
        JPanel bitrow=new JPanel(new GridLayout(1,8,2,0));
        for(int i=0;i<8;i++){final int bit=7-i;bits[i]=new JButton("0");bits[i].setMargin(new Insets(4,2,4,2));bits[i].addActionListener(e->flip(bit));bitrow.add(bits[i]);}
        tools.add(bitrow);tools.add(Theme.action("Hatch at exact byte…",this::exact));
        lab.add(tools,BorderLayout.NORTH);details.setEditable(false);details.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));lab.add(new JScrollPane(details),BorderLayout.CENTER);
        lab.setPreferredSize(new Dimension(270,300));lab.setVisible(false);
        JPanel center=new JPanel(new BorderLayout(8,0));center.add(canvas,BorderLayout.CENTER);center.add(lab,BorderLayout.EAST);
        inspect.addActionListener(e->{lab.setVisible(inspect.isSelected());center.revalidate();center.repaint();});
        frame.add(top,BorderLayout.NORTH);frame.add(center,BorderLayout.CENTER);frame.add(status,BorderLayout.SOUTH);
        Theme.frame(frame,"File Creature / Pond","A little world made of files. Stir, hatch, cross, and see what happens.");
        frame.setSize(1150,730);frame.setMinimumSize(new Dimension(820,510));frame.setLocationByPlatform(true);
        frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){closed=true;clock.stop();if(clip!=null)clip.close();}});
        canvas.setTransferHandler(new TransferHandler(){
            public boolean canImport(TransferSupport s){return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);}
            public boolean importData(TransferSupport s){if(!canImport(s)||loading)return false;
                try{Object data=s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if(data instanceof List<?> files){ArrayList<Path> paths=new ArrayList<>();for(Object o:files)if(o instanceof File f&&f.isFile())paths.add(f.toPath());
                        if(!paths.isEmpty()){open(paths,null);return true;}}
                }catch(Exception e){status.setText("Drop failed: "+e.getMessage());}return false;
            }
        });
        frame.setVisible(true);starters();clock.start();
    }
    final class Pond extends JPanel{
        Pond(){
            setBackground(new Color(7,24,32));setMinimumSize(new Dimension(320,240));
            MouseAdapter mouse=new MouseAdapter(){
                public void mousePressed(MouseEvent e){
                    for(int i=creatures.size()-1;i>=0;i--){var s=creatures.get(i);int hit=s.hit(e.getX(),e.getY());
                        if(hit>=0){selected=s;organ=hit;s.motion.poke(hit);ripple(e.getX(),e.getY(),.65);refresh();if(e.getClickCount()==2)mutant();repaint();return;}}
                    ripple(e.getX(),e.getY(),2.5);repaint();
                }
                public void mouseDragged(MouseEvent e){long now=System.nanoTime();if(now-lastWake>55_000_000L){lastWake=now;ripple(e.getX(),e.getY(),1.3);repaint();}}
            };
            addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        protected void paintComponent(Graphics g){
            super.paintComponent(g);Graphics2D p=(Graphics2D)g.create();
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();if(w<1||h<1){p.dispose();return;}
            p.setPaint(new GradientPaint(0,0,new Color(10,37,47),w,h,new Color(5,18,29)));p.fillRect(0,0,w,h);
            for(int i=0;i<85;i++){double x=(i*137.13+Math.sin(waterTime*.25+i)*12)%w,y=(i*71.83+waterTime*(1+i%3))%h;
                p.setColor(new Color(87,157,160,25+i%4*9));p.fill(new Ellipse2D.Double(x,y,2+i%2,2+i%2));}
            for(Ring ring:rings){double r=ring.age*4+4;int alpha=Math.max(0,115-ring.age*3);
                p.setColor(new Color(94,220,209,alpha));p.setStroke(new BasicStroke(1.3f));p.draw(new Ellipse2D.Double(ring.x-r,ring.y-r,2*r,2*r));}
            for(var s:creatures)drawCreature(p,s);
            p.setColor(new Color(173,209,215));p.drawString("Drag through water to stir  ·  click to poke  ·  double-click to hatch a mutant",15,23);
            if(creatures.isEmpty()){p.setFont(p.getFont().deriveFont(Font.BOLD,23f));p.drawString("Drop a file into the water",Math.max(15,w/2-140),h/2);}
            p.dispose();
        }
        void drawCreature(Graphics2D p,FilePond.Swimmer s){
            var nodes=s.motion.body.organs();Color tone=Color.getHSBColor(s.hue,.46f,.95f);
            for(int i=1;i<nodes.size();i++){var o=nodes.get(i);int parent=o.parent();float thickness=(float)(2+o.thickness()*.26);
                double x=s.px(i),y=s.py(i),px=s.px(parent),py=s.py(parent);
                var line=new Line2D.Double(px,py,x,y);
                p.setColor(new Color(tone.getRed(),tone.getGreen(),tone.getBlue(),30));p.setStroke(new BasicStroke(thickness+7,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));p.draw(line);
                p.setColor(new Color(tone.getRed(),tone.getGreen(),tone.getBlue(),150+(int)(s.motion.energy[i]*100)));
                p.setStroke(new BasicStroke(thickness,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));p.draw(line);
            }
            for(int i=0;i<nodes.size();i++){
                double x=s.px(i),y=s.py(i),r=3+nodes.get(i).thickness()*.24+(i==0?4:0)+s.motion.energy[i]*3;
                if(s==selected&&i==organ){p.setColor(Theme.VIOLET);p.setStroke(new BasicStroke(1.5f));p.draw(new Ellipse2D.Double(x-r-4,y-r-4,2*r+8,2*r+8));}
                p.setColor(new Color(tone.getRed(),tone.getGreen(),tone.getBlue(),38));p.fill(new Ellipse2D.Double(x-r-5,y-r-5,2*r+10,2*r+10));
                p.setColor(tone);p.fill(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
                if(s.motion.energy[i]>.2){p.setColor(new Color(245,255,239,(int)(s.motion.energy[i]*190)));p.fill(new Ellipse2D.Double(x-r*.5,y-r*.5,r,r));}
            }
            if(s==selected||s==firstParent){p.setColor(s==firstParent?Theme.ACCENT:Theme.TEXT);String label=s.genome.name();if(label.length()>35)label=label.substring(0,32)+"…";p.drawString(label,(float)(s.x+12),(float)(s.y+18));}
        }
    }
}
