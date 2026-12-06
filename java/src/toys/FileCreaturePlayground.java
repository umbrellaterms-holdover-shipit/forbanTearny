package toys;

import capabilities.ByteMaterial;
import capabilities.FileCreature;
import shared.Theme;
import javax.swing.*;
import javax.sound.sampled.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.io.File;
import java.util.List;
import java.util.Locale;

public final class FileCreaturePlayground {
    final JFrame frame=new JFrame("File Creature");
    final JLabel status=Theme.caption(""),summary=Theme.caption("");
    final JTextArea details=new JTextArea(8,24);
    final JSpinner offset=new JSpinner(new SpinnerNumberModel(0,0,0,1));
    final JSpinner limit=new JSpinner(new SpinnerNumberModel(64,1,FileCreature.MAX_NODES,1));
    final JComboBox<String> field=new JComboBox<>(new String[]{"Branch / angle","Length / thickness","Muscle / rhythm","Conduct / decay"});
    final JButton[] bitButtons=new JButton[8];
    final Canvas canvas=new Canvas();
    final Timer clock=new Timer(1000/60,e->tick());
    final JCheckBox paused=new JCheckBox("Pause");
    byte[] original,genome;String source;FileCreature.Motion motion;
    int selected=0,mutations=0;boolean updating,loading,auditioning,closed;
    Clip clip;
    public static void main(String[] args){SwingUtilities.invokeLater(FileCreaturePlayground::show);}
    public static void show(){Theme.install();new FileCreaturePlayground().build();}
    void install(byte[] bytes,String name){
        if(bytes.length==0)throw new IllegalArgumentException("Empty files cannot grow a Keflex creature");
        original=bytes;genome=bytes.clone();source=name;mutations=0;
        updating=true;offset.setModel(new SpinnerNumberModel(0,0,bytes.length-1,1));updating=false;
        selected=0;regrow();status.setText("Genome loaded. Click an organ to send a pulse.");
    }
    void regrow(){
        if(updating||genome==null)return;
        motion=new FileCreature.Motion(FileCreature.grow(genome,(Integer)offset.getValue(),(Integer)limit.getValue()));
        selected=Math.min(selected,motion.energy.length-1);canvas.fit();refresh();canvas.repaint();
    }
    void open(File file){
        if(loading)return;loading=true;status.setText("Reading "+file.getName()+"…");
        new SwingWorker<byte[],Void>(){
            protected byte[] doInBackground()throws Exception{return ByteMaterial.read(file.toPath());}
            protected void done(){loading=false;if(closed)return;try{install(get(),file.getName());}
                catch(Exception ex){Throwable c=ex.getCause()==null?ex:ex.getCause();status.setText("Error: "+c.getMessage());}}
        }.execute();
    }
    int selectedAddress(){return FileCreature.address(motion.body.organs().get(selected),field.getSelectedIndex(),genome.length);}
    void mutate(int bit){
        if(motion==null)return;
        int at=selectedAddress();FileCreature.flip(genome,at,bit);mutations++;regrow();
        status.setText("Flipped bit "+bit+" at byte "+at+"; original file untouched.");
    }
    void refresh(){
        if(motion==null)return;
        var o=motion.body.organs().get(selected);
        int at=selectedAddress(),v=genome[at]&255;
        for(int i=0;i<8;i++)bitButtons[i].setText(Integer.toString((v>>(7-i))&1));
        summary.setText(String.format(Locale.ROOT,"%s  |  %,d bytes  |  %d organs%s  |  next byte %,d  |  %d flips",
            source,genome.length,motion.energy.length,motion.body.truncated()?" (capped)":"",motion.body.nextByte(),mutations));
        details.setText(String.format(Locale.ROOT,
            "Organ %d   /   depth %d%nParent %s%nGenome start: %d%nChildren %d   angle %d/63%nLength %d   thickness %d%nMuscle %d   rhythm %d%nConduct %d   decay %d%nSelected byte %d: 0x%02X",
            selected,o.depth(),o.parent()<0?"root":Integer.toString(o.parent()),o.address(),o.children(),o.angle(),
            o.length(),o.thickness(),o.contraction(),o.frequency(),o.conductivity(),o.decay(),at,v));
        details.setCaretPosition(0);
    }
    void tick(){if(motion!=null&&!paused.isSelected()){motion.step();canvas.repaint();}}
    void audition(){
        if(motion==null||auditioning)return;
        auditioning=true;int organ=selected;var snapshot=motion.copy();status.setText("Preparing one-second pulse audition…");
        new SwingWorker<Clip,Void>(){
            protected Clip doInBackground()throws Exception{
                byte[] data=snapshot.audition(organ);Clip c=AudioSystem.getClip();
                try{c.open(new AudioFormat(24000,16,1,true,false),data,0,data.length);return c;}
                catch(Exception e){c.close();throw e;}
            }
            protected void done(){
                auditioning=false;try{Clip c=get();if(closed){c.close();return;}if(clip!=null)clip.close();clip=c;
                    c.start();status.setText("Audition: organ "+organ+" (synthetic pulse sonification).");
                    Timer close=new Timer(1500,e->{c.close();if(clip==c)clip=null;});close.setRepeats(false);close.start();
                }catch(Exception e){if(!closed)status.setText("Audio unavailable: "+(e.getCause()==null?e.getMessage():e.getCause().getMessage()));}
            }
        }.execute();
    }
    void build(){
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        JPanel row=Theme.row();
        row.add(Theme.action("Open file…",()->{JFileChooser c=new JFileChooser();if(c.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION)open(c.getSelectedFile());}));
        row.add(Theme.action("Sample",()->install(FileCreature.sample(),"synthetic sample")));
        row.add(Theme.action("Reset genome",()->{if(original!=null){genome=original.clone();mutations=0;regrow();status.setText("Original genome restored.");}}));
        row.add(new JLabel("Start byte"));row.add(offset);row.add(new JLabel("Organ cap"));row.add(limit);
        row.add(paused);top.add(row);top.add(summary);
        offset.addChangeListener(e->regrow());limit.addChangeListener(e->regrow());
        JPanel side=Theme.card();JPanel controls=new JPanel();controls.setLayout(new BoxLayout(controls,BoxLayout.Y_AXIS));
        controls.add(Theme.caption("Click an organ to inspect and excite it."));
        controls.add(field);field.addActionListener(e->refresh());
        JPanel bits=new JPanel(new GridLayout(1,8,2,0));
        for(int i=0;i<8;i++){final int bit=7-i;bitButtons[i]=new JButton("0");bitButtons[i].setMargin(new Insets(5,2,5,2));
            bitButtons[i].setToolTipText("Flip bit "+bit);bitButtons[i].addActionListener(e->mutate(bit));bits.add(bitButtons[i]);}
        controls.add(bits);controls.add(Theme.caption("MSB 7  •  click to flip  •  LSB 0"));
        controls.add(Theme.action("Poke selected",()->{if(motion!=null){motion.poke(selected);canvas.repaint();}}));
        controls.add(Theme.action("Audition pulse",this::audition));
        side.add(controls,BorderLayout.NORTH);details.setEditable(false);details.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        side.add(new JScrollPane(details),BorderLayout.CENTER);
        side.add(Theme.caption("4 bytes per organ • little-endian fields"),BorderLayout.SOUTH);
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,canvas,side);split.setResizeWeight(.73);
        frame.add(top,BorderLayout.NORTH);frame.add(split,BorderLayout.CENTER);frame.add(status,BorderLayout.SOUTH);
        Theme.frame(frame,"File Creature","Anatomy grows from actual file bits. Poke, mutate, listen, repeat.");
        frame.setSize(1080,690);frame.setMinimumSize(new Dimension(770,480));frame.setLocationByPlatform(true);
        frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){closed=true;clock.stop();if(clip!=null)clip.close();}});
        canvas.setTransferHandler(new TransferHandler(){
            public boolean canImport(TransferSupport s){return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);}
            public boolean importData(TransferSupport s){
                if(!canImport(s)||loading)return false;
                try{Object data=s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if(data instanceof List<?> files&&files.size()==1&&files.get(0) instanceof File file&&file.isFile()){open(file);return true;}
                }catch(Exception e){status.setText("Drop failed: "+e.getMessage());}return false;
            }
        });
        install(FileCreature.sample(),"synthetic sample");frame.setVisible(true);clock.start();
    }
    final class Canvas extends JPanel{
        double minX,maxX,minY,maxY;
        Canvas(){setBackground(Theme.FIELD);setMinimumSize(new Dimension(250,200));setToolTipText("Drop one file or click an organ");
            addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){if(motion==null)return;
                int best=-1;double d=22;
                for(int i=0;i<motion.energy.length;i++){double dist=Math.hypot(e.getX()-sx(i),e.getY()-sy(i));if(dist<d){d=dist;best=i;}}
                if(best>=0){selected=best;motion.poke(best);refresh();repaint();}
            }});}
        void fit(){
            minX=maxX=minY=maxY=0;
            for(int i=0;i<motion.energy.length;i++){minX=Math.min(minX,motion.x[i]);maxX=Math.max(maxX,motion.x[i]);minY=Math.min(minY,motion.y[i]);maxY=Math.max(maxY,motion.y[i]);}
        }
        double scale(){return Math.max(.1,Math.min(3,Math.min((getWidth()-80)/Math.max(75,(maxX-minX)*1.5),(getHeight()-80)/Math.max(75,(maxY-minY)*1.5))));}
        double sx(int i){return getWidth()/2.0+(motion.x[i]-(minX+maxX)/2)*scale();}
        double sy(int i){return getHeight()/2.0+(motion.y[i]-(minY+maxY)/2)*scale();}
        protected void paintComponent(Graphics g){
            super.paintComponent(g);if(motion==null)return;Graphics2D p=(Graphics2D)g.create();
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            var nodes=motion.body.organs();
            for(int i=1;i<nodes.size();i++){
                var o=nodes.get(i);int parent=o.parent();
                p.setStroke(new BasicStroke(1+o.thickness()*.45f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                p.setColor(new Color(55+(int)(motion.energy[i]*90),105+(int)(motion.energy[i]*100),115+(int)(motion.energy[i]*80)));
                p.drawLine((int)sx(parent),(int)sy(parent),(int)sx(i),(int)sy(i));
            }
            for(int i=0;i<nodes.size();i++){
                int x=(int)sx(i),y=(int)sy(i),r=5+nodes.get(i).thickness()/3;
                if(i==selected){p.setColor(Theme.VIOLET);p.setStroke(new BasicStroke(2));p.drawOval(x-r-5,y-r-5,2*r+10,2*r+10);}
                p.setColor(new Color(100+(int)(motion.energy[i]*145),185+(int)(motion.energy[i]*65),164+(int)(motion.energy[i]*75)));
                p.fillOval(x-r,y-r,2*r,2*r);
            }
            p.setColor(Theme.MUTED);p.drawString("Drop a file here  •  click an organ to send a pulse",14,22);
            p.drawString(String.format(Locale.ROOT,"Selected excitation: %.3f",motion.energy[selected]),14,getHeight()-13);p.dispose();
        }
    }
}
