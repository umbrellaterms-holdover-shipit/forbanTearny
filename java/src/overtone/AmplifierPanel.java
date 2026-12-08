package overtone;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;
import java.util.concurrent.*;

/** A mono float gain stage. Audio runs even when its tab is hidden. */
final class AmplifierPanel extends JPanel {
    static final int RATE=48000, BLOCK=480;
    final AudioSources sources;
    final AudioSources.Source output;
    final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"amplifier-clock");t.setDaemon(true);return t;});
    final JToggleButton bypassButton=new JToggleButton("Bypass");
    final JSlider slider=new JSlider(-600,600,0);
    final JSpinner number=new JSpinner(new SpinnerNumberModel(0.0,-60.0,60.0,0.1));
    final JLabel gainLabel=new JLabel("1.00×",SwingConstants.CENTER);
    final JLabel stateLabel=new JLabel("Unity gain",SwingConstants.CENTER);
    final Levels meters=new Levels();
    final float[] block=new float[BLOCK];
    AudioSources.Source input;
    double cursor=-1;
    int generation=-1;
    float applied=1;
    volatile float db,inputPeak,outputPeak,inputRms,outputRms;
    volatile boolean bypass,over,closed;
    boolean updating;
    AmplifierPanel(AudioSources sources,String name){
        super(new BorderLayout(10,10));this.sources=sources;
        output=sources.processorOutput(name+" output","amplified mono");
        setBackground(Overtone.BG);setBorder(BorderFactory.createEmptyBorder(16,18,16,18));
        JPanel controls=new JPanel();controls.setOpaque(false);controls.setLayout(new BoxLayout(controls,BoxLayout.Y_AXIS));
        JLabel title=new JLabel("GAIN",SwingConstants.CENTER);title.setForeground(Overtone.MUTED);title.setAlignmentX(.5f);controls.add(title);
        gainLabel.setFont(new Font("Dialog",Font.BOLD,32));gainLabel.setForeground(new Color(0xC4A6FF));gainLabel.setAlignmentX(.5f);controls.add(gainLabel);
        slider.setOpaque(false);slider.setForeground(Overtone.ACTIVE);slider.setToolTipText("Gain in decibels, −60 to +60");controls.add(slider);
        JPanel row=new JPanel(new FlowLayout(FlowLayout.CENTER,6,0));row.setOpaque(false);
        number.setPreferredSize(new Dimension(86,28));JComponent editor=number.getEditor();if(editor instanceof JSpinner.DefaultEditor e){e.getTextField().setBackground(Overtone.PANEL);e.getTextField().setForeground(Overtone.INK);e.getTextField().setCaretColor(Overtone.INK);}
        row.add(number);JLabel unit=new JLabel("dB");unit.setForeground(Overtone.MUTED);row.add(unit);
        JButton reset=Overtone.button("0 dB");reset.addActionListener(e->setGain(0));row.add(reset);
        JToggleButton bp=bypassButton;Chrome.style(bp);bp.addActionListener(e->{bypass=bp.isSelected();refresh();});row.add(bp);
        controls.add(row);add(controls,BorderLayout.NORTH);
        slider.addChangeListener(e->{if(!updating)setGain(slider.getValue()/10f);});
        number.addChangeListener(e->{if(!updating)setGain(((Number)number.getValue()).floatValue());});
        add(meters,BorderLayout.CENTER);
        JPanel foot=new JPanel(new BorderLayout(6,0));foot.setOpaque(false);stateLabel.setForeground(Overtone.MUTED);foot.add(stateLabel,BorderLayout.CENTER);JButton clear=Overtone.button("Clear peak");clear.addActionListener(e->{over=false;refresh();});foot.add(clear,BorderLayout.EAST);add(foot,BorderLayout.SOUTH);
        clock.scheduleAtFixedRate(this::render,0,10,TimeUnit.MILLISECONDS);
    }
    static float gain(float db){return (float)Math.pow(10,db/20.0);}
    void setGain(float value){db=Math.max(-60,Math.min(60,value));updating=true;try{slider.setValue(Math.round(db*10));number.setValue((double)db);}finally{updating=false;}refresh();}
    synchronized boolean setInput(AudioSources.Source next){
        if(closed||!AudioSources.canRoute(output,next))return false;
        if(input==next)return true;
        if(input!=null)input.release();input=next;output.dependencies.clear();
        if(next!=null){next.retain();output.dependencies.add(next);}
        cursor=-1;generation=-1;output.clearHistory();inputPeak=outputPeak=inputRms=outputRms=0;over=false;return true;
    }
    void read(){
        java.util.Arrays.fill(block,0);AudioSources.Source s=input;if(s==null||s.retired)return;double step=s.rate/RATE;
        if(s.live){synchronized(s){
            if(s.count<2||s.ring.length==0)return;
            long oldest=s.totalSamples-s.count;
            if(generation!=s.generation||cursor<oldest||cursor<s.totalSamples-s.rate*.25){generation=s.generation;cursor=Math.max(oldest,s.totalSamples-s.rate*.06);}
            for(int i=0;i<BLOCK;i++){long pos=(long)cursor;if(pos+1>=s.totalSamples)break;int idx=(int)Math.floorMod((long)s.write-(s.totalSamples-pos),s.ring.length);double f=cursor-pos;block[i]=(float)(s.ring[idx]*(1-f)+s.ring[(idx+1)%s.ring.length]*f);cursor+=step;}
        }}else{
            float[] data=s.frame;if(data.length==0)return;if(cursor<0||cursor>=data.length)cursor=0;
            for(int i=0;i<BLOCK;i++){int pos=(int)cursor;double f=cursor-pos;block[i]=(float)(data[pos]*(1-f)+data[(pos+1)%data.length]*f);cursor=(cursor+step)%data.length;}
        }
    }
    synchronized void render(){
        if(closed)return;read();float target=bypass?1:gain(db),a=0,b=0;double sumIn=0,sumOut=0;
        for(int i=0;i<BLOCK;i++){float v=block[i];a=Math.max(a,Math.abs(v));sumIn+=(double)v*v;float g=applied+(target-applied)*(i+1)/BLOCK;v*=g;block[i]=v;b=Math.max(b,Math.abs(v));sumOut+=(double)v*v;}
        applied=target;inputPeak=Math.max(a,inputPeak*.94f);outputPeak=Math.max(b,outputPeak*.94f);inputRms=(float)Math.sqrt(sumIn/BLOCK);outputRms=(float)Math.sqrt(sumOut/BLOCK);if(b>1)over=true;
        output.appendMix(block,block);
    }
    void refresh(){gainLabel.setText(String.format(Locale.ROOT,"%.3g×",bypass?1:gain(db)));stateLabel.setText(over?"Above full scale · float headroom retained":bypass?"Bypassed":db==0?"Unity gain":String.format(Locale.ROOT,"%+.1f dB gain",db));stateLabel.setForeground(over?new Color(0xF2AD75):Overtone.MUTED);meters.repaint();}
    synchronized void close(){if(closed)return;closed=true;clock.shutdownNow();if(input!=null){input.release();input=null;}sources.removeMix(output);}
    static float levelDb(float v){return (float)(20*Math.log10(Math.max(1e-6,v)));}
    final class Levels extends JComponent {
        Levels(){setMinimumSize(new Dimension(80,65));}
        @Override protected void paintComponent(Graphics graphics){
            Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();if(w<85||h<65){g.dispose();return;}
            int left=14,right=w-14,width=right-left;int bar=Math.min(22,Math.max(8,(h-64)/2));int top=Math.max(4,(h-(2*bar+64))/2);
            g.setFont(new Font("Dialog",Font.PLAIN,11));
            drawMeter(g,left,top,width,bar,"INPUT",inputPeak,inputRms,new Color(0x36DFFF));
            drawMeter(g,left,top+bar+30,width,bar,"OUTPUT",outputPeak,outputRms,new Color(0xA15AFF));
            int y=top+2*bar+51;g.setColor(Overtone.MUTED);g.setFont(new Font("Dialog",Font.PLAIN,10));
            for(int d:new int[]{-60,-40,-20,0,20,40,60}){if(width<210&&d!=0&&Math.abs(d)!=60)continue;int x=left+(d+60)*width/120;String s=d>0?"+"+d:Integer.toString(d);g.drawString(s,Math.max(0,Math.min(w-g.getFontMetrics().stringWidth(s),x-g.getFontMetrics().stringWidth(s)/2)),y);}
            g.dispose();
        }
        void drawMeter(Graphics2D g,int x,int y,int w,int h,String title,float peak,float rms,Color c){
            g.setColor(Overtone.INK);g.drawString(title,x,y+11);
            String read=String.format(Locale.ROOT,"%+.1f dBFS",levelDb(peak));g.setColor(peak>1?new Color(0xF2AD75):Overtone.MUTED);g.drawString(read,x+w-g.getFontMetrics().stringWidth(read),y+11);
            y+=16;g.setColor(new Color(0x222A40));g.fillRoundRect(x,y,w,h,5,5);
            int pw=Math.round(w*Math.max(0,Math.min(1,(levelDb(peak)+60)/120))),rw=Math.round(w*Math.max(0,Math.min(1,(levelDb(rms)+60)/120)));
            if(pw>0){g.setPaint(new GradientPaint(x,y,c.darker(),x+w,y,c));g.fillRoundRect(x,y,pw,h,5,5);}
            if(rw>0){g.setColor(new Color(255,255,255,110));g.fillRect(x+rw-1,y,2,h);}
            g.setColor(new Color(0xE9B66E));g.drawLine(x+w/2,y,x+w/2,y+h);
        }
    }
}
