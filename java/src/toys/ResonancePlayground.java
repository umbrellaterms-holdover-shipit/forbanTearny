package toys;

import capabilities.*;
import shared.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.nio.file.Path;
import java.util.Map;
import java.util.List;
import java.util.Locale;

/** One sound, many simultaneous interpretations. No automatic audio output. */
public final class ResonancePlayground {
    private final NativeToy toy=new NativeToy("Resonance");
    private final NativeAudio player=new NativeAudio();
    private final NativeTones.Oscillator oscillator=new NativeTones.Oscillator();
    private NativeSignal.Named material=NativeSignal.fixture("chirp");
    private NativeAudio.Clip pinned;
    private String pinnedName="";
    private final JLabel source=Theme.caption("Synthetic chirp"), pin=Theme.caption("No second clip pinned");
    private final JLabel metrics=Theme.caption(" ");
    private final JSlider left=new JSlider(65,1500,220),right=new JSlider(65,1500,330),gain=new JSlider(0,200,100);
    private final JSlider position=new JSlider(0,1000,0);
    private final JLabel toneLabel=Theme.caption("220 + 330 Hz");
    private final Canvas canvas=new Canvas();
    private final Timer debounce=new Timer(180,e->renderTone());
    private boolean toneMode=false;
    private record View(Map<String,Object> wave,Map<String,Object> spectrum,Map<String,Object> scalogram,Map<String,Object> centroid,String name){}
    public static void main(String[] args){SwingUtilities.invokeLater(ResonancePlayground::show);}
    public static void show(){Theme.install();new ResonancePlayground().build();}
    private static double num(Object x){return x instanceof Number n?n.doubleValue():0;}
    private static List<?> items(Object o){return o instanceof List<?> l?l:List.of();}
    private static String fmt(Object v){return v instanceof Number n?String.format(Locale.ROOT,"%.1f",n.doubleValue()):"unresolved";}
    private static View analyze(NativeSignal.Named named,int position,double gain){
        NativeAudio.Clip raw=named.clip();
        if(raw.frames()<16)throw new IllegalArgumentException("Sound needs at least 16 frames");
        NativeAudio.Clip clip=NativeAudio.transform(raw,gain,false,raw.rate());
        NativeSignal.Named n=new NativeSignal.Named(clip,named.name());
        int frame=Math.min(Math.max(0,clip.frames()-4096),(int)((clip.frames()-16)*position/1000.0));
        double start=frame/(double)clip.rate();
        Map<String,Object> spec=NativeSignal.analyze(n,"spectrum",new Object[]{start,8192,"mono",5000});
        Map<String,Object> scal=NativeSignal.analyze(n,"wavelets",new Object[]{start,4096,"mono",65,5000});
        Map<String,Object> centroid=NativeSignal.analyze(n,"centroid",new Object[]{start,Math.min(512,clip.frames()-frame),64,80,"signed",.05,"mono"});
        return new View(NativeAudio.metrics(clip,start,.06),spec,scal,centroid,named.name());
    }
    private void display(View v){
        canvas.view=v;canvas.repaint();
        metrics.setText("Pitch "+fmt(v.spectrum.get("pitch_hz"))+" Hz    /    Peak "+fmt(v.spectrum.get("fft_peak_hz"))+" Hz    /    "+fmt(v.wave.get("seconds"))+" s");
        source.setText(v.name.equals("Live microphone")?"Live preview / Use mic clip to capture":v.name);
    }
    private void inspect(){
        if(!toy.ready())return;
        NativeSignal.Named n=material;int at=position.getValue();double g=gain.getValue()/100.;
        toy.use("Reading the sound field…",()->analyze(n,at,g),this::display);
    }
    private void choose(){
        if(!toy.ready())return;JFileChooser c=new JFileChooser();c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("WAV audio","wav"));
        if(c.showOpenDialog(toy.frame)!=JFileChooser.APPROVE_OPTION)return;
        Path path=c.getSelectedFile().toPath();debounce.stop();toneMode=false;
        toy.use("Opening sound…",()->new NativeSignal.Named(NativeAudio.read(path),path.getFileName().toString()),this::setMaterial);
    }
    private void setMaterial(NativeSignal.Named next){
        material=next;position.setValue(0);inspect();
    }
    private void sample(String name){if(!toy.ready())return;debounce.stop();toneMode=false;setMaterial(NativeSignal.fixture(name));}
    private void renderTone(){
        if(!toy.ready()){if(toneMode)debounce.restart();return;}
        toneMode=true;int l=left.getValue(),r=right.getValue();
        toy.use("Growing a stereo tone…",()->{
            oscillator.render(l,r,.5,.35,1,true);
            return new NativeSignal.Named(oscillator.rendered(),"Stereo tones / "+l+" + "+r+" Hz");
        },this::setMaterial);
    }
    private void tune(){
        toneLabel.setText(left.getValue()+" + "+right.getValue()+" Hz");toneMode=true;debounce.restart();
    }
    private void splice(){
        if(pinned==null){toy.status.setText("Pin a sound first, then choose another.");return;}
        if(!toy.ready())return;
        NativeAudio.Clip a=pinned,b=material.clip();String name=pinnedName+" + "+material.name();
        toy.use("Blending the two sounds…",()->{
            var x=NativeAudio.transform(a,1,true,a.rate());var y=NativeAudio.transform(b,1,true,a.rate());
            return new NativeSignal.Named(NativeComposition.crossfade(x,y,180),name);
        },n->{toneMode=false;setMaterial(n);});
    }
    private void audition(){
        NativeSignal.Named n=material;double g=gain.getValue()/100.;
        toy.use("Listening at 12%…",()->{
            player.install(NativeAudio.transform(n.clip(),g,false,n.clip().rate()),n.name());
            return player.play("default",.12,0);
        },v->toy.status.setText("Listened for "+fmt(v)+" seconds"));
    }
    private void save(){
        if(!toy.ready())return;JFileChooser c=new JFileChooser();c.setSelectedFile(new java.io.File("resonance.wav"));
        if(c.showSaveDialog(toy.frame)!=JFileChooser.APPROVE_OPTION)return;
        Path path=c.getSelectedFile().toPath();NativeSignal.Named n=material;double g=gain.getValue()/100.;
        toy.use("Saving sound…",()->{player.install(NativeAudio.transform(n.clip(),g,false,n.clip().rate()),n.name());return player.save(path);},v->toy.status.setText("Saved "+v));
    }
    private void build(){
        debounce.setRepeats(false);
        JPanel top=new JPanel();top.setOpaque(false);top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        JPanel sources=Theme.row();sources.add(Theme.action("Chirp",()->sample("chirp")));sources.add(Theme.action("Pulse",()->sample("pulse")));sources.add(Theme.action("Open WAV…",this::choose));sources.add(Theme.action("Stereo tones",this::renderTone));sources.add(source);top.add(sources);
        JPanel controls=Theme.row();left.setPreferredSize(new Dimension(145,24));right.setPreferredSize(new Dimension(145,24));gain.setPreferredSize(new Dimension(100,24));position.setPreferredSize(new Dimension(120,24));
        controls.add(toneLabel);controls.add(left);controls.add(right);controls.add(new JLabel("Gain"));controls.add(gain);controls.add(new JLabel("Explore time"));controls.add(position);
        left.addChangeListener(e->tune());right.addChangeListener(e->tune());gain.addChangeListener(e->{if(!gain.getValueIsAdjusting())inspect();});position.addChangeListener(e->{if(!position.getValueIsAdjusting())inspect();});top.add(controls);
        NativeMicrophonePanel mic=new NativeMicrophonePanel(toy,clip->{debounce.stop();toneMode=false;setMaterial(new NativeSignal.Named(clip,"Captured microphone"));});
        mic.liveView(clip->{
            if(clip.frames()<16)return;int at=position.getValue();double g=gain.getValue()/100.;
            toy.use("Reading live sound…",()->analyze(new NativeSignal.Named(clip,"Live microphone"),at,g),this::display);
        });
        JPanel micCard=Theme.card();micCard.add(mic,BorderLayout.CENTER);top.add(micCard);
        JPanel actions=Theme.row();actions.add(Theme.action("Audition at 12%",this::audition));actions.add(Theme.action("Stop playback",player::stopPlayback));actions.add(Theme.action("Pin sound",()->{pinned=material.clip();pinnedName=material.name();pin.setText("Pinned: "+pinnedName);}));
        actions.add(Theme.action("Crossfade",this::splice));actions.add(Theme.action("Save WAV…",this::save));actions.add(pin);top.add(actions);
        JPanel center=Theme.card();center.add(metrics,BorderLayout.NORTH);center.add(canvas,BorderLayout.CENTER);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(center,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){debounce.stop();player.close();oscillator.close();}});
        Theme.frame(toy.frame,"Resonance / sound garden","Grow a sound, listen to it, and watch its spectrum, waves and center of mass unfold together.");
        toy.frame.setSize(1240,870);toy.frame.setMinimumSize(new Dimension(950,680));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);inspect();
    }
    private static final class Canvas extends JPanel{
        private View view;
        private static final Color GOLD=new Color(236,191,127),TEAL=new Color(102,220,196),PURPLE=new Color(187,151,242);
        Canvas(){setBackground(new Color(12,19,28));setPreferredSize(new Dimension(900,460));}
        private static void title(Graphics2D g,String t,int x,int y){g.setColor(Theme.MUTED);g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,12));g.drawString(t,x,y);}
        private static void grid(Graphics2D g,int x,int y,int w,int h){
            g.setColor(new Color(36,49,63));for(int i=0;i<=4;i++)g.drawLine(x,y+i*h/4,x+w,y+i*h/4);
        }
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);if(view==null)return;
            Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight(),x=24,y=34,split=(int)(w*.65),ww=split-x-18,hh=(h-85)/2;
            if(ww<100||hh<35){g.dispose();return;}
            title(g,"01   /   WAVEFORM",x,19);grid(g,x,y,ww,hh);
            List<?> channels=items(view.wave.get("envelope"));
            for(int c=0;c<channels.size();c++){
                List<?> env=items(channels.get(c));g.setColor(c==0?TEAL:PURPLE);int lane=hh/Math.max(1,channels.size()),mid=y+c*lane+lane/2;
                for(int i=0;i<env.size();i++){List<?> p=items(env.get(i));int xx=x+i*ww/Math.max(1,env.size()-1);g.drawLine(xx,mid-(int)(Math.max(-1,Math.min(1,num(p.get(1))))*lane*.48),xx,mid-(int)(Math.max(-1,Math.min(1,num(p.get(0))))*lane*.48));}
            }
            int sy=y+hh+42;title(g,"02   /   FREQUENCIES IN TIME",x,sy-10);
            List<?> rows=items(view.scalogram.get("relative_db"));int rh=Math.max(1,h-sy-14);
            for(int i=0;i<rows.size();i++){List<?> row=items(rows.get(i));int a=sy+rh-(i+1)*rh/rows.size(),b=sy+rh-i*rh/rows.size();
                for(int j=0;j<row.size();j++){double t=Math.max(0,Math.min(1,1+num(row.get(j))/60));g.setColor(new Color((int)(16+205*t*t),(int)(23+161*t),(int)(42+126*t)));int xx=x+j*ww/row.size(),end=x+(j+1)*ww/row.size();g.fillRect(xx,a,Math.max(1,end-xx),Math.max(1,b-a));}}
            int rx=split+14,rw=w-rx-20;title(g,"03   /   SPECTRAL RIDGE",rx,19);grid(g,rx,y,rw,hh);
            Path2D path=new Path2D.Double();boolean first=true;double max=num(view.spectrum.get("max_hz"));
            for(Object item:items(view.spectrum.get("spectrum"))){List<?> p=items(item);double xx=rx+rw*num(p.get(0))/max,yy=y+hh*Math.max(0,Math.min(1,-num(p.get(1))/120));if(first){path.moveTo(xx,yy);first=false;}else path.lineTo(xx,yy);}
            g.setColor(GOLD);g.setStroke(new BasicStroke(1.8f));g.draw(path);
            title(g,"04   /   ORBITAL MASS",rx,sy-10);
            double cx=rx+rw/2.,cy=sy+rh/2.,r=Math.max(1,Math.min(rw,rh)*.43);
            g.setStroke(new BasicStroke(1));g.setColor(new Color(49,65,78));
            for(double q:new double[]{.25,.5,.75,1})g.draw(new Ellipse2D.Double(cx-r*q,cy-r*q,2*r*q,2*r*q));
            List<?> wave=items(view.centroid.get("wave"));Path2D outline=new Path2D.Double();
            for(int i=0;i<wave.size();i++){double a=2*Math.PI*i/wave.size(),rad=r*(.66+.3*Math.max(-1,Math.min(1,num(wave.get(i))))),xx=cx+rad*Math.sin(a),yy=cy-rad*Math.cos(a);if(i==0)outline.moveTo(xx,yy);else outline.lineTo(xx,yy);}
            if(!wave.isEmpty()){outline.closePath();g.setColor(PURPLE);g.draw(outline);}
            List<?> pts=items(view.centroid.get("points"));double px=cx,py=cy;
            for(int i=0;i<pts.size();i++){List<?> p=items(pts.get(i));double xx=cx+r*num(p.get(0)),yy=cy+r*num(p.get(1));g.setColor(new Color(102,220,196,40+210*(i+1)/pts.size()));if(i>0)g.draw(new Line2D.Double(px,py,xx,yy));px=xx;py=yy;}
            g.setColor(TEAL);g.fill(new Ellipse2D.Double(px-4,py-4,8,8));g.dispose();
        }
    }
}
