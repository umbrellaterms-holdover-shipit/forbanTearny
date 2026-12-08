package toys;

import capabilities.*;
import shared.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.Timer;
import java.nio.charset.StandardCharsets;

/** A small expressed genome: change one material, every view changes with it. */
public final class GermariumPlayground {
    private static final int WINDOW=65536;
    private final NativeToy toy=new NativeToy("Germarium");
    private byte[] a="Chop wood, carry water.\n".repeat(8).getBytes(StandardCharsets.UTF_8),
        b="Grow roots, follow rivers.\n".repeat(8).getBytes(StandardCharsets.UTF_8),child=a.clone();
    private String an="Water",bn="Roots";
    private final JTextField words=new JTextField("water ocean river lake root tree leaf fire flame",32);
    private final JSlider blend=new JSlider(0,100,50);
    private final JSpinner seed=new JSpinner(new SpinnerNumberModel(42,0,Integer.MAX_VALUE,1));
    private final JLabel parentA=Theme.caption("A / Water"),parentB=Theme.caption("B / Roots"),summary=Theme.caption(" ");
    private final Canvas canvas=new Canvas();
    private GermariumLibrary library;
    private final JLabel selected=Theme.caption("Click a byte to mutate it; click a word to search your library.");
    private final JLabel mixture=Theme.caption("50% A");
    private final Timer debounce=new Timer(150,e->breed());
    private record View(byte[] a,byte[] b,byte[] child,Map<String,Object> geometry,List<Double> draws,List<Double> baseline,String hash){}
    public static void main(String[] args){SwingUtilities.invokeLater(GermariumPlayground::show);}
    public static void show(){Theme.install();new GermariumPlayground().build();}
    private static double n(Object o){return ((Number)o).doubleValue();}
    private static byte[] readWindow(Path p)throws IOException{
        long size=Files.size(p);if(size<1||size>NativeKeflex.MAX_GENOME)throw new IOException("Genome must be 1 byte–256 MiB");
        try(InputStream in=Files.newInputStream(p)){byte[] bytes=in.readNBytes((int)Math.min(WINDOW,size));if(bytes.length==0)throw new IOException("Source changed while reading");return bytes;}
    }
    private String wordLines(){return words.getText().strip().replaceAll("[\\s,]+","\n");}
    private static View calculate(byte[] a,byte[] b,byte[] child,String wordLines,int seed){
        NativeKeflex stream=new NativeKeflex();stream.install(child,"Expressed genome",0);
        Map<String,Object> geometry=NativeEmbeddings.map(stream,wordLines.isBlank()?"water\nroot\nfire":wordLines,128,0,"euclidean");
        Random reference=new Random(seed);List<Double> values=new ArrayList<>(),baseline=new ArrayList<>();
        for(int i=0;i<512;i++){values.add(stream.random());baseline.add(reference.nextDouble());}
        return new View(a,b,child,geometry,values,baseline,NativeKeflex.hash(child));
    }
    private void display(View v){
        canvas.data=v;canvas.selectedWord=-1;canvas.repaint();
        summary.setText(v.child.length+" expressed bytes   /   "+v.hash.substring(0,12)+"   /   "+((List<?>)v.geometry.get("words")).size()+" words");
    }
    private void recompute(){
        if(!toy.ready())return;byte[] aa=a,bb=b,cc=child;String text=wordLines();int s=(Integer)seed.getValue();
        toy.use("Growing the geometry…",()->calculate(aa,bb,cc,text,s),this::display);
    }
    private void breed(){
        if(!toy.ready()){debounce.restart();return;}
        byte[] aa=a,bb=b;int share=blend.getValue(),s=(Integer)seed.getValue();String text=wordLines();
        toy.use("Crossing the two parents…",()->{
            SplittableRandom rng=new SplittableRandom(s);
            byte[] next=GenomeMaskBlend.blendGenerated(aa,bb,i->{
                int mask=0;for(int bit=0;bit<8;bit++)if(rng.nextInt(100)<share)mask|=1<<bit;
                return mask;
            });
            return calculate(aa,bb,next,text,s);
        },v->{child=v.child;display(v);});
    }
    private void choose(boolean first){
        if(!toy.ready())return;JFileChooser c=new JFileChooser();
        if(c.showOpenDialog(toy.frame)!=JFileChooser.APPROVE_OPTION)return;Path p=c.getSelectedFile().toPath();
        toy.use("Reading a genome window…",()->readWindow(p),bytes->{
            if(first){a=bytes;an=p.getFileName().toString();parentA.setText("A / "+an);parentA.setToolTipText(p.toString());}
            else{b=bytes;bn=p.getFileName().toString();parentB.setText("B / "+bn);parentB.setToolTipText(p.toString());}breed();
        });
    }
    private void mutate(){
        if(!toy.ready())return;byte[] next=child.clone();SplittableRandom random=new SplittableRandom();
        for(int i=0;i<Math.min(16,next.length);i++){int index=random.nextInt(next.length);FileCreature.flip(next,index,random.nextInt(8));}
        child=next;recompute();
    }
    private void flip(int byteIndex){
        if(!toy.ready()||byteIndex<0||byteIndex>=child.length)return;byte[] next=child.clone();FileCreature.flip(next,byteIndex,0);child=next;selected.setText("Flipped bit 0 of byte "+byteIndex);recompute();
    }
    private void ingest(){
        if(!toy.ready())return;String text=JOptionPane.showInputDialog(toy.frame,"Feed the expressed genome some text.","water");if(text!=null)feed(text);
    }
    private boolean gardenReady(){
        if(toy.ready())return true;
        toy.status.setText("Garden is growing; try that action again when ready.");return false;
    }
    private void feed(String text){
        if(!gardenReady())return;debounce.stop();
        String input=CorpusExploration.feedText(text);
        byte[] before=child,aa=a,bb=b;String lines=wordLines();int s=(Integer)seed.getValue();
        toy.use("Feeding the genome…",()->{
            byte[] strand=NativeKeflex.strand(input),next=new byte[Math.max(before.length,strand.length)];
            for(int i=0;i<next.length;i++)next[i]=(byte)(NativeKeflex.at(before,i)^NativeKeflex.at(strand,i));
            return calculate(aa,bb,next,lines,s);
        },v->{child=v.child;display(v);});
    }
    private void growPassage(GermariumLibrary.Passage passage){
        if(!gardenReady())return;
        List<String> terms=CorpusExploration.passageWords(passage.body(),24);
        if(terms.isEmpty()){toy.status.setText("No usable words in this passage.");return;}
        debounce.stop();words.setText(String.join(" ",terms));recompute();
    }
    private void passageParent(boolean first,GermariumLibrary.Passage passage){
        if(!gardenReady())return;
        byte[] bytes=passage.body().getBytes(StandardCharsets.UTF_8);
        if(bytes.length==0){toy.status.setText("Empty passage.");return;}
        bytes=Arrays.copyOf(bytes,Math.min(WINDOW,bytes.length));
        String name=passage.title();if(name.length()>36)name=name.substring(0,35)+"…";
        debounce.stop();
        if(first){a=bytes;an=name;parentA.setText("A / "+an);parentA.setToolTipText(passage.source()+" | "+passage.locator());}
        else{b=bytes;bn=name;parentB.setText("B / "+bn);parentB.setToolTipText(passage.source()+" | "+passage.locator());}
        breed();
    }
    private void save(){
        if(!toy.ready())return;JFileChooser c=new JFileChooser();c.setSelectedFile(new File("germarium-offspring.bin"));
        if(c.showSaveDialog(toy.frame)!=JFileChooser.APPROVE_OPTION)return;Path path=c.getSelectedFile().toPath();byte[] bytes=child;
        toy.use("Saving expressed genome…",()->{if(!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bin"))throw new IOException("Choose a new .bin file");Files.write(path,bytes,StandardOpenOption.CREATE_NEW);return path;},v->toy.status.setText("Saved "+v));
    }
    private void build(){
        debounce.setRepeats(false);
        JPanel top=new JPanel();top.setOpaque(false);top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        JPanel parents=Theme.row();parents.add(Theme.action("Parent A…",()->choose(true)));parents.add(parentA);parents.add(Theme.action("Parent B…",()->choose(false)));parents.add(parentB);parents.add(new JLabel("Seed"));parents.add(seed);
        blend.setPreferredSize(new Dimension(160,26));parents.add(mixture);parents.add(blend);
        blend.addChangeListener(e->{mixture.setText(blend.getValue()+"% A");debounce.restart();});seed.addChangeListener(e->debounce.restart());top.add(parents);
        JPanel actions=Theme.row();actions.add(Theme.action("Breed",this::breed));actions.add(Theme.action("Mutate",this::mutate));actions.add(Theme.action("Feed text",this::ingest));actions.add(Theme.action("Save offspring…",this::save));actions.add(Theme.action("Reset",()->{if(toy.ready()){debounce.stop();child=a.clone();recompute();}}));top.add(actions);
        JPanel language=Theme.row();language.add(new JLabel("Words"));language.add(words);words.addActionListener(e->recompute());language.add(Theme.action("Grow word field",this::recompute));top.add(language);
        JPanel center=Theme.card();center.add(summary,BorderLayout.NORTH);center.add(canvas,BorderLayout.CENTER);center.add(selected,BorderLayout.SOUTH);
        library=new GermariumLibrary(toy.frame,this::growPassage,p->feed(p.body()),p->passageParent(true,p),p->passageParent(false,p));
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,center,library);
        split.setResizeWeight(.68);split.setContinuousLayout(true);
        library.setMinimumSize(new Dimension(315,280));center.setMinimumSize(new Dimension(500,300));
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(split,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){debounce.stop();library.close();}});
        Theme.frame(toy.frame,"Germarium / inherited geometry","Breed material, search your own words, and grow new material from the passages you discover. First 64 KiB expressed per file.");
        toy.frame.setSize(1460,840);toy.frame.setMinimumSize(new Dimension(1040,640));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);SwingUtilities.invokeLater(()->split.setDividerLocation(.68));breed();
    }
    private final class Canvas extends JPanel {
        private View data;private int selectedWord=-1;
        private final List<Point2D.Double> locations=new ArrayList<>();
        private int matrixX,matrixY,cell,columns,visible;
        Canvas(){
            setBackground(new Color(15,22,27));setPreferredSize(new Dimension(900,480));
            addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){
                UsageTelemetry.nativeInput(toy.frame);
                if(data==null)return;
                if(e.getX()>=matrixX&&e.getY()>=matrixY&&e.getX()<matrixX+cell*columns&&e.getY()<matrixY+cell*((visible+columns-1)/columns)){
                    int index=(e.getY()-matrixY)/cell*columns+(e.getX()-matrixX)/cell;if(index<visible)flip(index);return;
                }
                int best=-1;double distance=22;
                for(int i=0;i<locations.size();i++){double d=locations.get(i).distance(e.getPoint());if(d<distance){distance=d;best=i;}}
                if(best>=0){selectedWord=best;List<?> labels=(List<?>)data.geometry.get("words");List<?> ds=(List<?>)((List<?>)data.geometry.get("distances")).get(best);int near=-1;
                    for(int i=0;i<ds.size();i++)if(i!=best&&(near<0||n(ds.get(i))<n(ds.get(near))))near=i;
                    selected.setText(labels.get(best)+(near<0?"":"   /   Nearest: "+labels.get(near)+"   ·   "+String.format(Locale.ROOT,"%.4f",n(ds.get(near)))));repaint();
                    final int anchor=best;List<Integer> order=new ArrayList<>();for(int i=0;i<ds.size();i++)if(i!=anchor)order.add(i);
                    order.sort(Comparator.comparingDouble(i->n(ds.get(i))));
                    List<String> neighborhood=new ArrayList<>();neighborhood.add(String.valueOf(labels.get(anchor)));
                    for(int i:order){if(!neighborhood.contains(String.valueOf(labels.get(i))))neighborhood.add(String.valueOf(labels.get(i)));if(neighborhood.size()==3)break;}
                    library.selectWord(String.valueOf(labels.get(anchor)),neighborhood);
                }
            }});
        }
        private void heading(Graphics2D g,String s,int x,int y){g.setColor(Theme.MUTED);g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,12));g.drawString(s,x,y);}
        private Color color(int v){return Color.getHSBColor(.46f+.40f*(v/255f),.65f,.30f+.62f*(v/255f));}
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);if(data==null)return;
            Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight(),left=24,middle=(int)(w*.44);
            heading(g,"01   /   PARENT MATERIAL",left,22);
            int tw=middle-left-18;
            for(int row=0;row<2;row++){byte[] bytes=row==0?data.a:data.b;int y=35+row*20;
                for(int i=0;i<Math.min(bytes.length,128);i++){int x=left+i*tw/128,end=left+(i+1)*tw/128;g.setColor(color(bytes[i]&255));g.fillRect(x,y,Math.max(1,end-x),14);}
            }
            heading(g,"02   /   EXPRESSED GENOME  •  CLICK TO ALTER",left,94);
            matrixX=left;matrixY=105;columns=32;cell=Math.max(3,Math.min(12,tw/columns));visible=Math.min(data.child.length,Math.min(512,columns*Math.max(1,(h/2-105)/cell)));
            for(int i=0;i<visible;i++){g.setColor(color(data.child[i]&255));g.fillRoundRect(matrixX+i%columns*cell,matrixY+i/columns*cell,cell-1,cell-1,2,2);}
            int by=Math.max(h/2+25,matrixY+((visible+columns-1)/columns)*cell+26);
            heading(g,"03   /   FILE STREAM vs JAVA RANDOM",left,by);
            int chartH=Math.max(1,h-by-20),chartY=by+10;g.setColor(new Color(40,58,63));
            for(int i=0;i<4;i++)g.drawLine(left,chartY+i*chartH/3,left+tw,chartY+i*chartH/3);
            List<List<Double>> traces=List.of(data.draws,data.baseline);
            for(int k=0;k<2;k++){g.setColor(k==0?new Color(117,225,182):new Color(208,159,244,110));List<Double> values=traces.get(k);for(int i=1;i<Math.min(128,values.size());i++)g.drawLine(left+(i-1)*tw/127,chartY+chartH-(int)(values.get(i-1)*chartH),left+i*tw/127,chartY+chartH-(int)(values.get(i)*chartH));}
            int rx=middle+18,rw=w-rx-26,ry=50,rh=h-85;heading(g,"04   /   THE WORD CONSTELLATION",rx,22);
            List<?> pts=(List<?>)data.geometry.get("points"),labels=(List<?>)data.geometry.get("words"),ds=(List<?>)data.geometry.get("distances");
            double minX=Double.POSITIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY,minY=minX,maxY=maxX;
            for(Object item:pts){List<?> p=(List<?>)item;double x=n(p.get(0)),y=n(p.get(1));minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);}
            double scale=Math.min((rw-50)/Math.max(.0001,maxX-minX),(rh-30)/Math.max(.0001,maxY-minY));
            locations.clear();for(Object item:pts){List<?> p=(List<?>)item;locations.add(new Point2D.Double(rx+rw/2.+(n(p.get(0))-(minX+maxX)/2)*scale,ry+rh/2.+(n(p.get(1))-(minY+maxY)/2)*scale));}
            for(int i=0;i<pts.size();i++){
                List<?> row=(List<?>)ds.get(i);int near=-1;
                for(int j=0;j<row.size();j++)if(i!=j&&(near<0||n(row.get(j))<n(row.get(near))))near=j;
                if(near>=0){g.setColor(new Color(91,156,153,70));g.draw(new Line2D.Double(locations.get(i),locations.get(near)));}
            }
            for(int i=0;i<locations.size();i++){Point2D p=locations.get(i);boolean chosen=i==selectedWord;g.setColor(chosen?new Color(248,198,125):new Color(112,215,185));
                g.fill(new Ellipse2D.Double(p.getX()-4,p.getY()-4,8,8));g.setFont(new Font(Font.SANS_SERIF,chosen?Font.BOLD:Font.PLAIN,13));g.drawString(String.valueOf(labels.get(i)),(int)p.getX()+8,(int)p.getY()-5);}
            g.dispose();
        }
    }
}
