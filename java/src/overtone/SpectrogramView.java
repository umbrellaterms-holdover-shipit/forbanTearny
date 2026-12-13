package overtone;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.util.Locale;
import java.util.function.Consumer;

/** A sample-clocked waterfall with interchangeable time/frequency axes.
 * Only the projection rotates; the stored spectra remain in chronological order. */
final class SpectrogramView extends JPanel {
    static final int DEFAULT_HISTORY=300;
    enum Axis {
        HORIZONTAL("X · horizontal"),VERTICAL("Y · vertical");
        final String label;
        Axis(String label){this.label=label;}
        @Override public String toString(){return label;}
    }
    final JComboBox<Axis> axis=new JComboBox<>(Axis.values());
    final JSpinner history=new JSpinner(new SpinnerNumberModel(DEFAULT_HISTORY,10,AnalyzerHistory.MAX_FRAMES,1));
    final SpectrogramHistory spectra=new SpectrogramHistory(DEFAULT_HISTORY);
    final JPanel canvas;
    AudioSources.Source source;
    float rate;
    int generation=-1,offlineIndex;
    float[] offlineFrame;
    long nextEnd=-1;
    boolean restoring;
    String lastStatus="";
    SpectrogramView(Consumer<String> usage){
        super(new BorderLayout());setBackground(Overtone.BG);setMinimumSize(new Dimension(0,0));
        JPanel controls=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2));controls.setBackground(Overtone.PANEL);
        controls.add(PitchbenchView.label("Time axis"));controls.add(axis);
        controls.add(PitchbenchView.label("History (frames)"));controls.add(history);
        history.setToolTipText("Rolling history, up to 32,768 frames");
        axis.setToolTipText("Horizontal: newest on right. Vertical: newest at top.");
        add(controls,BorderLayout.NORTH);
        canvas=new JPanel(){@Override protected void paintComponent(Graphics g){super.paintComponent(g);draw(g,getWidth(),getHeight());}};
        canvas.setBackground(Overtone.BG);canvas.setMinimumSize(new Dimension(0,0));add(canvas,BorderLayout.CENTER);
        axis.addActionListener(e->{if(!restoring)usage.accept("overtone-spectrogram-axis");canvas.repaint();});
        history.addChangeListener(e->{
            if(!restoring)usage.accept("overtone-spectrogram-history");
            spectra.resize(historyLength());
            if(source!=null&&!source.live){spectra.clear();offlineFrame=null;offlineIndex=0;}
            canvas.repaint();
        });
    }
    Axis timeAxis(){return (Axis)axis.getSelectedItem();}
    int historyLength(){return (Integer)history.getValue();}
    void restore(String name,int length){
        restoring=true;
        try{
            try{axis.setSelectedItem(Axis.valueOf(name));}catch(IllegalArgumentException e){axis.setSelectedItem(Axis.HORIZONTAL);}
            history.setValue(Math.max(10,Math.min(AnalyzerHistory.MAX_FRAMES,length)));
        }finally{restoring=false;}
    }
    void setSource(AudioSources.Source next){source=next;reset();canvas.repaint();}
    void reset(){spectra.clear();nextEnd=-1;generation=-1;offlineFrame=null;offlineIndex=0;lastStatus="";}
    int hop(){return Math.max(1,Math.round(rate/30));}
    void append(float[] pcm){
        if(pcm==null||pcm.length<2)spectra.gap(1);
        else spectra.append(SpectrogramAnalysis.measure(pcm,rate));
    }
    void refresh(){
        var s=source;if(s==null)return;
        if(generation!=s.generation||rate!=s.rate){reset();generation=s.generation;rate=s.rate;}
        if(!Float.isFinite(rate)||rate<=0)return;
        int window=SpectrogramAnalysis.WINDOW,hop=hop();boolean changed=false;
        if(s.live){
            long end=s.samplePosition(),earliest=s.earliestSample();
            if(end-earliest>=window){
                long target=PitchbenchView.catchUp(nextEnd,earliest,end,window,hop);
                if(nextEnd>=0&&target>nextEnd){spectra.gap((target-nextEnd)/hop);changed=true;}
                nextEnd=target;
                for(int i=0;i<4&&nextEnd<=end;i++,nextEnd+=hop){
                    append(s.copyRange(nextEnd-window,window));changed=true;
                }
            }
        }else{
            float[] data=s.frame;
            if(offlineFrame!=data){spectra.clear();offlineFrame=data;offlineIndex=0;changed=true;}
            if(data.length>=2){
                int size=Math.min(window,data.length),count=Math.min(historyLength(),1+(data.length-size)/hop);
                long first=data.length-(long)(count-1)*hop;
                for(int i=0;i<4&&offlineIndex<count;i++,offlineIndex++){
                    long end=first+(long)offlineIndex*hop;append(s.copyRange(end-size,size));changed=true;
                }
            }
        }
        String status=s.status;
        if(changed||!java.util.Objects.equals(lastStatus,status)){lastStatus=status;if(canvas.isShowing())canvas.repaint();}
    }
    static String hz(double f){return f>=1000?String.format(Locale.ROOT,"%.2gk",f/1000):String.format(Locale.ROOT,"%.0f",f);}
    static String seconds(double t){return t>=60?String.format(Locale.ROOT,"%.1fm",t/60):String.format(Locale.ROOT,"%.1fs",t);}
    void draw(Graphics graphics,int width,int height){
        Graphics2D g=(Graphics2D)graphics.create();
        try{
            g.setFont(new Font("Dialog",Font.PLAIN,11));g.setColor(Overtone.MUTED);
            g.drawString(source==null?"No source":source.status,8,15);
            int l=60,t=25,w=width-l-12,h=height-t-50;
            if(w<25||h<25)return;
            if(rate<=0||!Float.isFinite(rate)){g.drawString("Waiting for audio",l,t+15);return;}
            boolean horizontal=timeAxis()==Axis.HORIZONTAL;
            Graphics2D plot=(Graphics2D)g.create();
            try{
                plot.clipRect(l,t,w,h);
                if(horizontal){plot.translate(l,t);spectra.draw(plot,w,h);}
                else{
                    // x=time,y=high-to-low frequency -> screen x=low-to-high,
                    // screen y=newest-to-oldest, without rotating the labels.
                    plot.transform(new AffineTransform(0,-1,-1,0,l+w,t+h));
                    spectra.draw(plot,h,w);
                }
            }finally{plot.dispose();}
            g.setColor(Overtone.EDGE);g.drawRect(l,t,w,h);g.setColor(Overtone.MUTED);
            double span=(historyLength()-1)*hop()/(double)rate;
            FontMetrics fm=g.getFontMetrics();
            for(int i=0;i<=4;i++){
                double f=i/4.;String frequency=hz(SpectrogramAnalysis.frequency(rate,f));
                String time=i==4?"Latest":"-"+seconds(span*(1-f));
                if(horizontal){
                    int y=t+h-(int)Math.round(f*h),x=l+(int)Math.round(f*w);
                    g.drawString(frequency,l-5-fm.stringWidth(frequency),y+4);
                    g.drawString(time,Math.max(0,Math.min(width-fm.stringWidth(time),x-fm.stringWidth(time)/2)),t+h+15);
                }else{
                    int x=l+(int)Math.round(f*w),y=t+h-(int)Math.round(f*h);
                    g.drawString(time,l-5-fm.stringWidth(time),y+4);
                    g.drawString(frequency,Math.max(0,Math.min(width-fm.stringWidth(frequency),x-fm.stringWidth(frequency)/2)),t+h+15);
                }
            }
            int barWidth=Math.min(150,Math.max(30,w/3)),by=height-14,bx=l;
            for(int i=0;i<barWidth;i++){
                g.setColor(PitchbenchView.heatColor(i/(double)Math.max(1,barWidth-1),1));
                g.drawLine(bx+i,by-6,bx+i,by);
            }
            g.setColor(Overtone.MUTED);
            g.drawString("-90 dBFS",bx,by+11);g.drawString("0",bx+barWidth-5,by+11);
            String axes=horizontal?"Time → · frequency (Hz) ↑":"Frequency (Hz) → · time ↑";
            if(bx+barWidth+12+fm.stringWidth(axes)<width)g.drawString(axes,bx+barWidth+12,by);
        }finally{g.dispose();}
    }
}
