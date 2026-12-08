package overtone;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.Locale;

/** Sample-clocked circular waveform snapshots. All UI state lives on the EDT. */
final class Sidewinder extends JPanel {
    static final Color TRACE=new Color(0xFFB454), GRID=new Color(0x303954);
    static final int BINS=2048, SLIDER_MAX=1000;
    final JSlider interval=new JSlider(JSlider.HORIZONTAL,0,SLIDER_MAX,0);
    final JSlider length=new JSlider(JSlider.VERTICAL,0,SLIDER_MAX,0);
    final JTextField intervalText=new JTextField(8), lengthText=new JTextField(9);
    final Scope scope=new Scope();
    AudioSources.Source source;
    double intervalSeconds=.1, lengthSeconds=.025;
    long explicitSamples=0, lastEnd=-1, wavStart=-1;
    int generation=-1, capturedLength;
    float configuredRate=48000;
    float[] capture, wavFrame;
    boolean updating;
    final CentroidTrail trail=new CentroidTrail();
    final JComboBox<CentroidTrail.Mass> massMode=new JComboBox<>(CentroidTrail.Mass.values());
    final JComboBox<String> viewMode=new JComboBox<>(new String[]{"Trajectory","Both","Waveform"});
    final JSpinner persistence=new JSpinner(new SpinnerNumberModel(10.0,.1,120.0,1.0));
    final JSpinner sensitivity=new JSpinner(new SpinnerNumberModel(2.0,.1,50.0,.5));
    final JSpinner inertia=new JSpinner(new SpinnerNumberModel(0.0,0.0,10.0,.05));
    final JCheckBox decay=new JCheckBox("Fade",true);
    long lastWaveEnd=-1;
    Sidewinder(){
        super(new BorderLayout(6,6));setBackground(Overtone.BG);setMinimumSize(new Dimension(0,0));
        JPanel west=new JPanel(new BorderLayout(2,2));west.setBackground(Overtone.PANEL);
        JPanel labels=new JPanel(new GridLayout(2,1));labels.setOpaque(false);
        labels.add(label("Capture length"));labels.add(label("25 s max"));
        west.add(labels,BorderLayout.NORTH);west.add(length,BorderLayout.CENTER);
        JPanel bottom=new JPanel(new GridLayout(2,1));bottom.setOpaque(false);bottom.add(label("1 sample min"));bottom.add(lengthText);west.add(bottom,BorderLayout.SOUTH);
        JPanel south=new JPanel(new BorderLayout(6,2));south.setBackground(Overtone.PANEL);
        JPanel range=new JPanel(new BorderLayout());range.setOpaque(false);range.add(label("0.01 s"),BorderLayout.WEST);range.add(label("25 s"),BorderLayout.EAST);
        JPanel track=new JPanel(new BorderLayout());track.setOpaque(false);track.add(interval,BorderLayout.CENTER);track.add(range,BorderLayout.SOUTH);
        south.add(label("Capture interval"),BorderLayout.WEST);south.add(track,BorderLayout.CENTER);south.add(intervalText,BorderLayout.EAST);
        for(JSlider s:new JSlider[]{interval,length}){s.setOpaque(false);s.setForeground(TRACE);}
        for(JTextField t:new JTextField[]{intervalText,lengthText}){t.setBackground(Overtone.BG);t.setForeground(Overtone.INK);t.setCaretColor(Overtone.INK);}
        interval.setToolTipText("Time between complete circular captures; audio sample rate is unchanged");
        length.setToolTipText("Contiguous audio wrapped around one revolution");
        lengthText.setToolTipText("Enter seconds (0.025 s) or an integer sample count (100 samples)");
        intervalText.setToolTipText("Seconds between capture starts");
        add(west,BorderLayout.WEST);add(scope,BorderLayout.CENTER);add(south,BorderLayout.SOUTH);
        interval.addChangeListener(e->{if(updating)return;intervalSeconds=fromLog(interval.getValue(),.01,25);changed();});
        length.addChangeListener(e->{if(updating)return;explicitSamples=Math.round(fromLog(length.getValue(),1,maxSamples(configuredRate)));changed();});
        bind(intervalText,()->{intervalSeconds=clamp(parseSeconds(intervalText.getText()),.01,25);changed();});
        bind(lengthText,()->{String t=lengthText.getText().trim().toLowerCase(Locale.ROOT);
            if(t.matches(".*\\s*samples?$")){double n=Double.parseDouble(t.replaceFirst("\\s*samples?$","").trim());if(!Double.isFinite(n)||n!=Math.rint(n))throw new IllegalArgumentException();explicitSamples=Math.max(1,Math.min(maxSamples(configuredRate),(long)n));}
            else{lengthSeconds=clamp(parseSeconds(t),1.0/configuredRate,25);explicitSamples=0;}changed();});
        JPanel tools=new JPanel(new GridLayout(2,1));tools.setBackground(Overtone.PANEL);
        JPanel first=new JPanel(new FlowLayout(FlowLayout.LEFT,5,2)),second=new JPanel(new FlowLayout(FlowLayout.LEFT,5,2));first.setOpaque(false);second.setOpaque(false);
        JButton clear=Overtone.button("Clear trace");clear.addActionListener(e->{resetTrace();refresh();});
        first.add(label("View"));first.add(viewMode);first.add(label("Mass"));first.add(massMode);first.add(clear);
        second.add(label("History (s)"));second.add(persistence);second.add(label("Gain"));second.add(sensitivity);second.add(label("Inertia (s)"));second.add(inertia);decay.setForeground(Overtone.INK);decay.setOpaque(false);second.add(decay);
        tools.add(first);tools.add(second);add(tools,BorderLayout.NORTH);
        massMode.addActionListener(e->{resetTrace();refresh();});inertia.addChangeListener(e->{resetTrace();refresh();});
        viewMode.addActionListener(e->refresh());persistence.addChangeListener(e->refresh());sensitivity.addChangeListener(e->scope.repaint());decay.addActionListener(e->scope.repaint());
        syncControls();
    }
    static JLabel label(String text){JLabel l=new JLabel(text,SwingConstants.CENTER);l.setForeground(Overtone.INK);return l;}
    void bind(JTextField field,Runnable action){
        field.addActionListener(e->commit(field,action));
        field.addFocusListener(new FocusAdapter(){public void focusLost(FocusEvent e){if(field.isEditable())commit(field,action);}});
    }
    void commit(JTextField field,Runnable action){if(updating)return;try{action.run();field.setBackground(Overtone.BG);}catch(RuntimeException e){field.setBackground(new Color(0x642B39));}}
    static double parseSeconds(String value){double v=Double.parseDouble(value.trim().toLowerCase(Locale.ROOT).replaceFirst("\\s*(seconds?|s)$","").trim());if(!Double.isFinite(v))throw new IllegalArgumentException();return v;}
    static double clamp(double x,double lo,double hi){return Math.max(lo,Math.min(hi,x));}
    static long maxSamples(float rate){return Math.max(1,Math.round(25.0*rate));}
    int sampleLength(){return (int)Math.max(1,Math.min(maxSamples(configuredRate),explicitSamples>0?explicitSamples:Math.round(lengthSeconds*configuredRate)));}
    static double fromLog(int pos,double lo,double hi){return lo*Math.pow(hi/lo,pos/(double)SLIDER_MAX);}
    static int toLog(double x,double lo,double hi){return (int)Math.round(SLIDER_MAX*Math.log(clamp(x,lo,hi)/lo)/Math.log(hi/lo));}
    void syncControls(){updating=true;try{
        interval.setValue(toLog(intervalSeconds,.01,25));length.setValue(toLog(sampleLength(),1,maxSamples(configuredRate)));
        intervalText.setText(String.format(Locale.ROOT,"%.6g s",intervalSeconds));
        lengthText.setText(explicitSamples>0?sampleLength()+" samples":String.format(Locale.ROOT,"%.6g s",sampleLength()/(double)configuredRate));
    }finally{updating=false;}}
    void resetTrace(){trail.clear();lastEnd=-1;lastWaveEnd=-1;capture=null;}
    double value(JSpinner spinner){return ((Number)spinner.getValue()).doubleValue();}
    void changed(){resetTrace();syncControls();refresh();scope.repaint();}
    void setSource(AudioSources.Source next){source=next;generation=-1;wavStart=-1;wavFrame=null;resetTrace();refresh();scope.repaint();}
    static long latestEnd(long available,int n,long hop){return available<n?-1:n+(available-n)/hop*hop;}
    static float[] peaks(float[] data,int start,int n,int bins){
        int k=Math.min(n,bins);float[] out=new float[2*k];
        for(int b=0;b<k;b++){int lo=(int)((long)b*n/k),hi=(int)((long)(b+1)*n/k);float min=1,max=-1;
            for(int i=lo;i<hi;i++){float v=data[(start+i)%data.length];min=Math.min(min,v);max=Math.max(max,v);}
            out[b*2]=min;out[b*2+1]=max;}
        return out;
    }
    void refresh(){
        if(source==null)return;
        if(generation!=source.generation||configuredRate!=source.rate||(!source.live&&wavFrame!=source.frame)){
            generation=source.generation;configuredRate=source.rate;wavFrame=source.live?null:source.frame;wavStart=-1;resetTrace();syncControls();
        }
        int n=sampleLength();long hop=Math.max(1,Math.round(intervalSeconds*configuredRate));
        long available=source.samplePosition(),end;
        if(source.live)end=latestEnd(available,n,hop);
        else{if(available>=n&&wavStart<0)wavStart=System.nanoTime();
            long elapsed=wavStart<0?0:(long)((System.nanoTime()-wavStart)*1e-9*configuredRate);
            end=available<n?-1:latestEnd(n+Math.min(available-n,elapsed),n,hop);}
        if(end>=n){
            long first=lastEnd<0?end:lastEnd+hop;
            long earliest=source.earliestSample()+n;
            if(first<earliest||end-first>=256*hop){trail.clear();first=Math.max(first,end-255*hop);if(first<earliest)first+=((earliest-first+hop-1)/hop)*hop;}
            for(long next=first;next<=end;next+=hop){if(!trail.capture(source,next,n,(CentroidTrail.Mass)massMode.getSelectedItem(),value(inertia),configuredRate)){trail.clear();lastEnd=-1;break;}lastEnd=next;}
            trail.prune(end,Math.round(value(persistence)*configuredRate));
            if(viewMode.getSelectedIndex()!=0&&end!=lastWaveEnd&&scope.isShowing()){float[] next=source.circularPeaks(end,n,BINS);if(next!=null){capture=next;capturedLength=n;lastWaveEnd=end;}}
        }
        if(scope.isShowing())scope.repaint();
    }
    final class Scope extends JPanel {
        Scope(){setBackground(Overtone.BG);setMinimumSize(new Dimension(0,0));}
        void point(Path2D p,double cx,double cy,double zero,double spread,double angle,float v,boolean move){
            double r=zero+spread*v,x=cx+Math.sin(angle)*r,y=cy-Math.cos(angle)*r;if(move)p.moveTo(x,y);else p.lineTo(x,y);
        }
        void drawTrail(Graphics2D g,double cx,double cy,double r){
            double gain=value(sensitivity),keep=value(persistence)*configuredRate;CentroidTrail.Point prev=null;
            Shape old=g.getClip();g.clip(new Ellipse2D.Double(cx-r,cy-r,2*r,2*r));g.setStroke(new BasicStroke(1.6f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            for(CentroidTrail.Point p:trail.points){if(prev!=null){double age=decay.isSelected()?Math.max(.08,1-(lastEnd-p.end())/keep):1;g.setColor(new Color(70,235,205,(int)(255*age)));g.draw(new Line2D.Double(cx+prev.x()*gain*r,cy+prev.y()*gain*r,cx+p.x()*gain*r,cy+p.y()*gain*r));}prev=p;}
            if(prev!=null){g.setColor(new Color(120,255,220));double x=cx+prev.x()*gain*r,y=cy+prev.y()*gain*r;g.fill(new Ellipse2D.Double(x-2.5,y-2.5,5,5));}g.setClip(old);
        }
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();g.setFont(new Font("Segoe UI",Font.PLAIN,11));g.setColor(Overtone.MUTED);
            g.drawString(source==null?"No source":source.status,8,16);
            int n=sampleLength();g.drawString(String.format(Locale.ROOT,"%d samples / %.5g s · interval %.5g s",n,n/(double)configuredRate,intervalSeconds),8,31);
            double cx=w/2.0,cy=(h+34)/2.0,r=Math.min(w-22,h-60)/2.0;if(r<8){g.dispose();return;}
            double zero=r*.66,spread=r*.33;
            for(int i=-2;i<=2;i++){double rad=zero+spread*i/2;g.setColor(i==0?Overtone.MUTED:GRID);g.draw(new Ellipse2D.Double(cx-rad,cy-rad,rad*2,rad*2));}
            g.setColor(GRID);for(int i=0;i<12;i++){double t=i*Math.PI/6;g.draw(new Line2D.Double(cx,cy,cx+Math.sin(t)*r,cy-Math.cos(t)*r));}
            g.setColor(Overtone.MUTED);g.drawString("0°",(float)cx+3,(float)(cy-r-3));g.drawString("0 amplitude",(float)(cx+4),(float)(cy-zero+12));
            if(viewMode.getSelectedIndex()!=2)drawTrail(g,cx,cy,r);
            if(viewMode.getSelectedIndex()==0){if(trail.points.isEmpty()){g.setColor(Overtone.INK);g.drawString("Waiting for a complete capture",8,h-8);}else{g.setColor(Overtone.MUTED);g.drawString(trail.points.size()+" captured vertices",8,h-8);}g.dispose();return;}
            float[] values=capture;if(values==null){g.setColor(Overtone.INK);String message=source!=null&&!source.live&&source.frame.length>0&&source.frame.length<n?"WAV shorter than capture length":"Waiting for a complete capture";g.drawString(message,(float)Math.max(2,cx-g.getFontMetrics().stringWidth(message)/2.0),(float)cy);g.dispose();return;}
            int k=values.length/2;g.setColor(TRACE);g.setStroke(new BasicStroke(1.2f));
            if(k==1){double rad=zero+spread*values[0];g.draw(new Ellipse2D.Double(cx-rad,cy-rad,2*rad,2*rad));}
            else{Path2D hi=new Path2D.Double(),lo=new Path2D.Double();boolean envelope=capturedLength>k;
                for(int i=0;i<k;i++){double t=2*Math.PI*i/k;point(hi,cx,cy,zero,spread,t,values[2*i+1],i==0);point(lo,cx,cy,zero,spread,t,values[2*i],i==0);}
                hi.closePath();lo.closePath();if(envelope){Path2D band=new Path2D.Double(Path2D.WIND_EVEN_ODD);band.append(hi,false);band.append(lo,false);g.setColor(new Color(255,180,84,80));g.fill(band);g.setColor(TRACE);g.draw(lo);}g.draw(hi);}
            g.setColor(Overtone.MUTED);g.drawString(String.format(Locale.ROOT,"Capture end %.5g s",lastEnd/(double)configuredRate),8,h-8);g.dispose();
        }
    }
}
