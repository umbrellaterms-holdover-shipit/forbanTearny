package overtone;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Path2D;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.function.Consumer;
import overtone.PitchbenchAnalysis.Metric;

/** Native processor views over bounded PCM analysis. Radial analysis includes shared
 * periodicity estimation; per-tick work is capped and source reads are copied under lock. */
final class PitchbenchView extends JPanel {
    final boolean radial;
    final JCheckBox showContour=new JCheckBox("Live contour",true);
    final JComboBox<Metric> x=new JComboBox<>(Metric.values()),y=new JComboBox<>(Metric.values());
    final JSpinner history=new JSpinner(new SpinnerNumberModel(100,10,AnalyzerHistory.MAX_FRAMES,1));
    final ArrayDeque<PitchbenchAnalysis.Frame> frames=new ArrayDeque<>();
    final AnalyzerHistory.Variance pitchVariance=new AnalyzerHistory.Variance(),rmsVariance=new AnalyzerHistory.Variance();
    final AnalyzerHistory.Heat heat=new AnalyzerHistory.Heat();
    long lastPaintRequest;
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
        history.setToolTipText("Rolling observations, up to 32,768 frames; type a value directly");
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
        }else{
            JPanel controls=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2));controls.setBackground(Overtone.PANEL);
            controls.add(label("History (frames)"));controls.add(history);
            showContour.setForeground(Overtone.INK);showContour.setOpaque(false);
            showContour.setToolTipText("Show the instantaneous spectral line and harmonic markers over the heatmaps");
            controls.add(showContour);add(controls,BorderLayout.NORTH);
            showContour.addActionListener(e->{if(!restoring)usage.accept("overtone-harmonic-contour");canvas.repaint();});
            history.addChangeListener(e->{if(!restoring)usage.accept("overtone-harmonic-history");trim();if(source!=null&&!source.live)reset();canvas.repaint();});
        }
    }
    static JLabel label(String text){JLabel l=new JLabel(text);l.setForeground(Overtone.INK);return l;}
    int historyLength(){return (Integer)history.getValue();}
    void restore(String xm,String ym,int length){
        restoring=true;
        try{x.setSelectedItem(metric(xm,Metric.PITCH));y.setSelectedItem(metric(ym,Metric.RMS));history.setValue(Math.max(10,Math.min(AnalyzerHistory.MAX_FRAMES,length)));}
        finally{restoring=false;}
    }
    static Metric metric(String name,Metric fallback){try{return Metric.valueOf(name);}catch(IllegalArgumentException e){return fallback;}}
    void setSource(AudioSources.Source next){source=next;reset();canvas.repaint();}
    void clearFrames(){frames.clear();pitchVariance.clear();rmsVariance.clear();heat.clear();lastPaintRequest=0;}
    void reset(){clearFrames();nextEnd=-1;generation=-1;offlineFrame=null;offlineIndex=0;}
    void evict(){var oldest=frames.removeFirst();pitchVariance.remove(oldest.pitch());rmsVariance.remove(oldest.rms());if(radial)heat.remove(oldest);}
    void trim(){while(frames.size()>historyLength())evict();}
    void append(float[] pcm,long end){
        if(pcm==null||pcm.length<2)return;
        double time=end/(double)rate,prior=Double.NaN;
        if(radial&&!frames.isEmpty()){
            var it=frames.descendingIterator();
            // Prefer recent evidence over an uncertain noise-derived estimate.
            // A reference survives unvoiced frames without becoming confident.
            while(it.hasNext()){
                var previous=it.next();
                if(time<=previous.time()||time-previous.time()>.5)break;
                if(previous.radial()==null)continue;
                if(!Double.isFinite(prior))prior=previous.radial().f0();
                if(previous.radial().confidence()>=.55){prior=previous.radial().f0();break;}
            }
        }
        var frame=PitchbenchAnalysis.measure(pcm,rate,time,radial,prior);
        remember(frame);
    }
    void remember(PitchbenchAnalysis.Frame frame){
        while(frames.size()>=historyLength())evict();
        pitchVariance.add(frame.pitch());rmsVariance.add(frame.rms());if(radial)heat.add(frame);
        frames.addLast(frame.variability(pitchVariance.deviation(),rmsVariance.deviation()));
    }
    /** Keep the sample clock on its original grid; skip only unavailable or excess
     * work, never discard observations already in the rolling history. */
    static long catchUp(long next,long earliest,long end,int window,int hop){
        if(next<0)return end;
        long minimum=Math.max(earliest+window,end-3L*hop);
        if(next<minimum)next+=((minimum-next+hop-1)/hop)*hop;
        return next;
    }
    void refresh(){
        var s=source;if(s==null)return;
        if(generation!=s.generation||rate!=s.rate){reset();generation=s.generation;rate=s.rate;}
        if(!Float.isFinite(rate)||rate<=0)return;
        int window=PitchbenchAnalysis.WINDOW,hop=Math.max(1,Math.round(rate/30));
        if(s.live){
            long end=s.samplePosition(),earliest=s.earliestSample();
            if(end-earliest<window)return;
            nextEnd=catchUp(nextEnd,earliest,end,window,hop);
            for(int i=0;i<4&&nextEnd<=end;i++,nextEnd+=hop)append(s.copyRange(nextEnd-window,window),nextEnd);
        }else{
            float[] data=s.frame;if(data.length<2)return;
            if(offlineFrame!=data){clearFrames();offlineFrame=data;offlineIndex=0;}
            int size=Math.min(window,data.length),span=data.length-size;
            int count=(int)Math.min(historyLength(),1L+((long)span+hop-1)/hop);
            for(int i=0;i<4&&offlineIndex<count;i++,offlineIndex++){
                long end=count==1?data.length:size+Math.round((double)span*offlineIndex/(count-1));
                append(s.copyRange(end-size,size),end);
            }
        }
        // Large XY trajectories retain every observation, but need not redraw
        // tens of thousands of segments at the audio analysis rate.
        long now=System.nanoTime();
        if(radial||frames.size()<=4096||now-lastPaintRequest>=100_000_000L){
            lastPaintRequest=now;canvas.repaint();
        }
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
        final int anchors=PitchbenchAnalysis.RADIAL_HARMONICS,bins=PitchbenchAnalysis.HEAT_BINS;
        int r=Math.min(w-64,h-80)/2;if(r<12)return;
        int cx=w/2,cy=(h+8)/2;
        var f=frames.getLast();var spectrum=f.radial();
        double[][] density=heat.snapshot();double hottest=0,activity=heat.activity();
        for(double[] row:density)for(double value:row)hottest=Math.max(hottest,value);
        g.setStroke(new BasicStroke(1));
        g.setColor(Overtone.EDGE);for(int i=1;i<=4;i++){int d=r*i/4;g.drawOval(cx-d,cy-d,2*d,2*d);}
        // Six narrow radial heat bars, each centered exactly on its harmonic axis.
        int width=Math.max(6,Math.min(24,r/9));
        for(int i=0;i<anchors;i++){
            double angle=2*Math.PI*i/anchors-Math.PI/2,co=Math.cos(angle),si=Math.sin(angle);
            Graphics2D bar=(Graphics2D)g.create();
            bar.translate(cx,cy);bar.rotate(angle);
            bar.setColor(new Color(0x19263A));bar.fillRect(0,-width/2,r,width);
            for(int b=0;b<bins;b++){
                double strength=hottest>0?density[i][b]/hottest:0;
                if(strength<=0)continue;
                int x0=Math.round((float)r*b/bins),x1=Math.round((float)r*(b+1)/bins);
                bar.setColor(heatColor(strength,activity));bar.fillRect(x0,-width/2,Math.max(1,x1-x0),width);
            }
            bar.dispose();
            String label="H"+(i+1);g.setColor(Overtone.INK);
            g.drawString(label,cx+(int)Math.round((r+18)*co)-g.getFontMetrics().stringWidth(label)/2,cy+(int)Math.round((r+18)*si)+4);
        }
        if(spectrum!=null&&showContour.isSelected()){
            // 121 actual spectral samples from f0 through 6*f0. The wrap from H6
            // back to H1 has no increasing-frequency interpretation, so leave it open.
            double[] a=spectrum.contour();int px=0,py=0;boolean prev=false;
            g.setColor(new Color(0x83E9FF));g.setStroke(new BasicStroke(2,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            for(int i=0;i<a.length;i++){
                if(!Double.isFinite(a[i])){prev=false;continue;}
                double angle=2*Math.PI*i/(anchors*PitchbenchAnalysis.INTERVAL_STEPS)-Math.PI/2;
                int nx=cx+(int)Math.round(r*a[i]*Math.cos(angle)),ny=cy+(int)Math.round(r*a[i]*Math.sin(angle));
                if(prev)g.drawLine(px,py,nx,ny);px=nx;py=ny;prev=true;
                if(i%PitchbenchAnalysis.INTERVAL_STEPS==0){g.setColor(new Color(0xF4FAFF));g.fillOval(nx-4,ny-4,8,8);g.setColor(new Color(0x83E9FF));}
            }
        }
        g.setColor(Overtone.MUTED);g.setStroke(new BasicStroke(1));
        String status=spectrum==null?"Waiting for valid audio":String.format(Locale.ROOT,
            !spectrum.signal()?"Reference %.1f Hz · quiet · quality %.0f%%":spectrum.confidence()<.55?"F0 estimate %.1f Hz · weak evidence %.0f%%":"F0 %.1f Hz · pitch quality %.0f%%",
            spectrum.f0(),100*spectrum.confidence());
        g.drawString(status,10,h-9);
    }
    static Color heatColor(double x,double activity){
        x=Math.max(0,Math.min(1,x));activity=Math.max(0,Math.min(1,activity));
        // Inverted visible spectrum: purple, blue, cyan, green, yellow, orange, red.
        // Compare all six bars on one scale; quiet periods fade overall brightness.
        float hue=(float)(.78*(1-x));
        float brightness=(float)((.28+.72*Math.pow(x,.85))*Math.sqrt(activity));
        return Color.getHSBColor(hue,1,brightness);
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
        boolean previous=false;double lastTime=Double.NaN;int px=0,py=0,i=0;g.clipRect(l,t,r-l+1,b-t+1);
        // Batch adjacent segments into a small set of chronological color paths.
        // Every point remains in the trajectory; no synthetic bridges over gaps.
        final int bands=32;Path2D.Float[] paths=new Path2D.Float[bands];int previousBand=-1;
        boolean latestValid=false;
        for(var f:frames){
            i++;double a=f.value(xm),z=f.value(ym);
            if(!Double.isFinite(a)||!Double.isFinite(z)){previous=false;latestValid=false;continue;}
            if(source!=null&&source.live&&f.time()-lastTime>.075)previous=false;
            lastTime=f.time();
            int nx=l+(int)Math.round((a-xmin)/(xmax-xmin)*(r-l)),ny=b-(int)Math.round((z-ymin)/(ymax-ymin)*(b-t));
            int band=Math.min(bands-1,(i-1)*bands/frames.size());
            Path2D.Float path=paths[band];if(path==null)paths[band]=path=new Path2D.Float();
            if(previous){if(previousBand!=band)path.moveTo(px,py);path.lineTo(nx,ny);}
            else{path.moveTo(nx,ny);path.lineTo(nx+.25f,ny);}
            px=nx;py=ny;previous=true;previousBand=band;latestValid=true;
        }
        for(int band=0;band<bands;band++)if(paths[band]!=null){
            g.setColor(new Color(0,Math.round(255f*(band+1)/bands),255));g.draw(paths[band]);
        }
        if(latestValid){g.setColor(Color.CYAN);g.fillOval(px-3,py-3,6,6);}
    }
}
