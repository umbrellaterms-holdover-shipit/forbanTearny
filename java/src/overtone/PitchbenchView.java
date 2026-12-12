package overtone;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.function.Consumer;
import overtone.PitchbenchAnalysis.Metric;

/** Two native processor views over timestamped, bounded PCM analysis.
 * EDT: at most four FFT windows per refresh; source reads are copied under the source lock. */
final class PitchbenchView extends JPanel {
    final boolean radial;
    final JComboBox<Metric> x=new JComboBox<>(Metric.values()),y=new JComboBox<>(Metric.values());
    final JSpinner history=new JSpinner(new SpinnerNumberModel(100,10,500,10));
    final ArrayDeque<PitchbenchAnalysis.Frame> frames=new ArrayDeque<>();
    final Consumer<String> usage;
    final JPanel canvas;
    AudioSources.Source source;
    long nextEnd=-1;
    int generation=-1,offlineIndex;
    float rate;
    float[] offlineFrame;
    boolean restoring;
    PitchbenchView(boolean radial,Consumer<String> usage){
        super(new BorderLayout());this.radial=radial;this.usage=usage;
        setBackground(Overtone.BG);setMinimumSize(new Dimension(0,0));
        x.setSelectedItem(Metric.PITCH);y.setSelectedItem(Metric.RMS);
        canvas=new JPanel(){
            @Override protected void paintComponent(Graphics graphics){super.paintComponent(graphics);draw(graphics,getWidth(),getHeight());}
        };
        canvas.setBackground(Overtone.BG);canvas.setMinimumSize(new Dimension(0,0));add(canvas,BorderLayout.CENTER);
        if(!radial){
            JPanel controls=new JPanel(new GridLayout(0,2,4,3));controls.setBackground(Overtone.PANEL);
            controls.add(label("X axis"));controls.add(x);controls.add(label("Y axis"));controls.add(y);
            controls.add(label("History (frames)"));controls.add(history);add(controls,BorderLayout.NORTH);
            x.addActionListener(e->{if(!restoring)usage.accept("overtone-xy-axis");canvas.repaint();});
            y.addActionListener(e->{if(!restoring)usage.accept("overtone-xy-axis");canvas.repaint();});
            history.addChangeListener(e->{if(!restoring)usage.accept("overtone-xy-history");trim();if(source!=null&&!source.live)reset();canvas.repaint();});
        }
    }
    static JLabel label(String text){JLabel l=new JLabel(text);l.setForeground(Overtone.INK);return l;}
    int historyLength(){return radial?32:(Integer)history.getValue();}
    void restore(String xm,String ym,int length){
        restoring=true;
        try{x.setSelectedItem(metric(xm,Metric.PITCH));y.setSelectedItem(metric(ym,Metric.RMS));history.setValue(Math.max(10,Math.min(500,length)));}
        finally{restoring=false;}
    }
    static Metric metric(String name,Metric fallback){try{return Metric.valueOf(name);}catch(IllegalArgumentException e){return fallback;}}
    void setSource(AudioSources.Source next){source=next;reset();canvas.repaint();}
    void reset(){frames.clear();nextEnd=-1;generation=-1;offlineFrame=null;offlineIndex=0;}
    void trim(){while(frames.size()>historyLength())frames.removeFirst();}
    void append(float[] pcm,long end){
        if(pcm==null||pcm.length<2)return;
        var frame=PitchbenchAnalysis.measure(pcm,rate,end/(double)rate);
        if(frames.size()>=historyLength())frames.removeFirst();
        frames.addLast(frame.variability(PitchbenchAnalysis.variability(frames,Metric.PITCH,frame),
            PitchbenchAnalysis.variability(frames,Metric.RMS,frame)));
    }
    void refresh(){
        var s=source;if(s==null)return;
        if(generation!=s.generation||rate!=s.rate){reset();generation=s.generation;rate=s.rate;}
        if(!Float.isFinite(rate)||rate<=0)return;
        int window=PitchbenchAnalysis.WINDOW,hop=Math.max(1,Math.round(rate/30));
        if(s.live){
            long end=s.samplePosition(),earliest=s.earliestSample();
            if(end-earliest<window){if(!frames.isEmpty()){frames.clear();canvas.repaint();}return;}
            if(nextEnd<0||nextEnd<earliest+window||end-nextEnd>4L*hop){frames.clear();nextEnd=end;}
            for(int i=0;i<4&&nextEnd<=end;i++,nextEnd+=hop)append(s.copyRange(nextEnd-window,window),nextEnd);
        }else{
            float[] data=s.frame;if(data.length<2)return;
            if(offlineFrame!=data){frames.clear();offlineFrame=data;offlineIndex=0;}
            int size=Math.min(window,data.length),span=data.length-size;
            int count=radial?1:Math.min(historyLength(),1+(span+hop-1)/hop);
            for(int i=0;i<4&&offlineIndex<count;i++,offlineIndex++){
                long end=radial||count==1?data.length:size+Math.round(span*offlineIndex/(double)(count-1));
                append(s.copyRange(end-size,size),end);
            }
        }
        canvas.repaint();
    }
    void draw(Graphics graphics,int w,int h){
        Graphics2D g=(Graphics2D)graphics.create();
        try{
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setFont(new Font("Segoe UI",Font.PLAIN,11));
            g.setColor(Overtone.MUTED);g.drawString(source==null?"No source":source.status,10,16);
            if(frames.isEmpty()){g.drawString("Waiting for audio",10,34);return;}
            if(radial)drawRadial(g,w,h);else drawXY(g,w,h);
        }finally{g.dispose();}
    }
    void drawRadial(Graphics2D g,int w,int h){
        int r=Math.min(w-60,h-66)/2;if(r<10)return;
        int cx=w/2,cy=(h+16)/2;
        var f=frames.getLast();double[] a=f.harmonics();double max=0;
        for(double v:a)max=Math.max(max,v);
        g.setColor(Overtone.EDGE);for(int i=1;i<=4;i++){int d=r*i/4;g.drawOval(cx-d,cy-d,2*d,2*d);}
        for(int i=0;i<8;i++){
            double angle=i*Math.PI/4-Math.PI/2,co=Math.cos(angle),si=Math.sin(angle);
            int ex=cx+(int)Math.round(r*co),ey=cy+(int)Math.round(r*si);
            g.setStroke(new BasicStroke(1));g.setColor(Overtone.EDGE);g.drawLine(cx,cy,ex,ey);
            g.setColor(Overtone.INK);String label="H"+(i+1);
            g.drawString(label,cx+(int)Math.round((r+15)*co)-g.getFontMetrics().stringWidth(label)/2,cy+(int)Math.round((r+15)*si)+4);
            if(max>0){double length=r*a[i]/max;g.setColor(new Color(0xFFC864));g.setStroke(new BasicStroke(3,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.drawLine(cx,cy,cx+(int)Math.round(length*co),cy+(int)Math.round(length*si));}
        }
        g.setColor(Overtone.MUTED);g.drawString(Double.isFinite(f.pitch())?String.format(Locale.ROOT,"FFT peak %.1f Hz  ·  relative magnitudes",f.pitch()):"No spectral peak",10,h-9);
    }
    static String number(double v){return String.format(Locale.ROOT,"%.3g",v);}
    void drawXY(Graphics2D g,int w,int h){
        int l=62,t=27,r=w-12,b=h-42;if(r-l<25||b-t<25)return;
        Metric xm=(Metric)x.getSelectedItem(),ym=(Metric)y.getSelectedItem();
        double xmin=Double.POSITIVE_INFINITY,xmax=Double.NEGATIVE_INFINITY,ymin=xmin,ymax=xmax;
        for(var f:frames){double a=f.value(xm),z=f.value(ym);if(!Double.isFinite(a)||!Double.isFinite(z))continue;xmin=Math.min(xmin,a);xmax=Math.max(xmax,a);ymin=Math.min(ymin,z);ymax=Math.max(ymax,z);}
        if(!Double.isFinite(xmin)){g.setColor(Overtone.MUTED);g.drawString("No valid paired measurements",l,t+16);return;}
        if(xmax==xmin){double d=Math.max(1e-6,Math.abs(xmin)*.01);xmin-=d;xmax+=d;}
        if(ymax==ymin){double d=Math.max(1e-6,Math.abs(ymin)*.01);ymin-=d;ymax+=d;}
        for(int i=0;i<=4;i++){int px=l+(r-l)*i/4,py=b-(b-t)*i/4;g.setColor(Overtone.EDGE);g.drawLine(px,t,px,b);g.drawLine(l,py,r,py);g.setColor(Overtone.MUTED);String sx=number(xmin+(xmax-xmin)*i/4),sy=number(ymin+(ymax-ymin)*i/4);g.drawString(sx,Math.max(0,Math.min(w-g.getFontMetrics().stringWidth(sx),px-g.getFontMetrics().stringWidth(sx)/2)),b+14);g.drawString(sy,l-6-g.getFontMetrics().stringWidth(sy),py+4);}
        g.setColor(Overtone.INK);g.drawString(xm.toString(),l,b+30);
        Graphics2D yg=(Graphics2D)g.create();yg.rotate(-Math.PI/2);yg.drawString(ym.toString(),-b,12);yg.dispose();
        g.setStroke(new BasicStroke(2,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        boolean previous=false;int px=0,py=0,i=0;g.clipRect(l,t,r-l+1,b-t+1);
        for(var f:frames){
            i++;double a=f.value(xm),z=f.value(ym);
            if(!Double.isFinite(a)||!Double.isFinite(z)){previous=false;continue;}
            int nx=l+(int)Math.round((a-xmin)/(xmax-xmin)*(r-l)),ny=b-(int)Math.round((z-ymin)/(ymax-ymin)*(b-t));
            g.setColor(new Color(0,Math.round(255f*i/frames.size()),255));
            if(previous)g.drawLine(px,py,nx,ny);else g.fillOval(nx-2,ny-2,4,4);
            if(i==frames.size())g.fillOval(nx-3,ny-3,6,6);px=nx;py=ny;previous=true;
        }
    }
}
