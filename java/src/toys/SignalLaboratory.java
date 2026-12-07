package toys;

import shared.NativeToy;
import shared.NativeMicrophonePanel;
import capabilities.NativeSignal;
import java.nio.file.Path;
import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;
import java.util.List;
import java.util.Map;
import java.util.Locale;

final class SignalLaboratory {
    enum Mode { SPECTRUM, WAVELETS, CENTROID }
    private final Mode mode;
    private final NativeToy toy;
    private final NativeSignal signal=new NativeSignal();
    private final JLabel readout=Theme.caption("Synthetic tone");
    private final JComboBox<String> sample=new JComboBox<>(new String[]{"tone","chirp","pulse","silence"});
    private final JComboBox<String> channel=new JComboBox<>(new String[]{"mono","left","right"});
    private final JSpinner start=new JSpinner(new SpinnerNumberModel(0.,0.,30.,.05));
    private final JSpinner frames;
    private final JSpinner maxHz=new JSpinner(new SpinnerNumberModel(2000,21,20000,100));
    private final JSpinner minHz=new JSpinner(new SpinnerNumberModel(40,20,10000,10));
    private final JSpinner hop=new JSpinner(new SpinnerNumberModel(128,1,8192,16));
    private final JSpinner count=new JSpinner(new SpinnerNumberModel(100,1,256,1));
    private final JComboBox<String> mass=new JComboBox<>(new String[]{"absolute","energy","signed"});
    private final JSpinner inertia=new JSpinner(new SpinnerNumberModel(0.,0.,10.,.05));
    private final JSlider gain=new JSlider(1,20,4);
    private final Plot plot=new Plot();
    SignalLaboratory(Mode mode){
        this.mode=mode;
        toy=new NativeToy(switch(mode){case SPECTRUM->"Spectrum & Pitch";case WAVELETS->"Wavelet Laboratory";case CENTROID->"Centroid Trail";});
        frames=new JSpinner(new SpinnerNumberModel(mode==Mode.SPECTRUM?8192:mode==Mode.WAVELETS?4096:512,16,mode==Mode.SPECTRUM?32768:8192,16));
    }
    static void show(Mode mode){Theme.install();new SignalLaboratory(mode).build();}
    private Object[] args(){
        return switch(mode){
            case SPECTRUM->new Object[]{start.getValue(),frames.getValue(),channel.getSelectedItem(),maxHz.getValue()};
            case WAVELETS->new Object[]{start.getValue(),frames.getValue(),channel.getSelectedItem(),minHz.getValue(),maxHz.getValue()};
            case CENTROID->new Object[]{start.getValue(),frames.getValue(),hop.getValue(),count.getValue(),mass.getSelectedItem(),inertia.getValue(),channel.getSelectedItem()};
        };
    }
    private String op(){return switch(mode){case SPECTRUM->"spectrum";case WAVELETS->"wavelets";case CENTROID->"centroid";};}
    private void analyze(String change,Object... params){
        Object[] values=args();
        toy.use("Analyzing "+op()+"...",()->{
            if("sample".equals(change))signal.sample(String.valueOf(params[0]));
            else if("load".equals(change))signal.load(Path.of((String)params[0]));
            return signal.analyze(op(),values);
        },v->display((Map<?,?>)v));
    }
    private String fmt(Object x){return x instanceof Number n?String.format(Locale.ROOT,"%.2f",n.doubleValue()):"undefined";}
    private void display(Map<?,?> m){
        plot.data=m;plot.repaint();
        Map<?,?> source=(Map<?,?>)m.get("source");
        String prefix=source.get("name")+"  /  "+source.get("rate")+" Hz   |   ";
        readout.setText(prefix+switch(mode){
            case SPECTRUM->"FFT peak "+fmt(m.get("fft_peak_hz"))+" Hz   /   Pitch "+fmt(m.get("pitch_hz"))+" Hz   /   Periodicity "+fmt(m.get("periodicity"))+"   /   Bin "+fmt(m.get("bin_hz"))+" Hz";
            case WAVELETS->m.get("wavelet")+"   /   "+fmt(m.get("seconds"))+" s   /   relative magnitude";
            case CENTROID->m.get("count")+" windows   /   "+m.get("mass")+" mass";
        });
    }
    private void add(JPanel p,String name,JComponent field){p.add(new JLabel(name));p.add(field);}
    private void build(){
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        NativeMicrophonePanel mic=new NativeMicrophonePanel(toy,clip->{
            start.setValue(0.0);Object[] values=args();
            toy.use("Freezing microphone clip…",()->{signal.capture(clip);return signal.analyze(op(),values);},this::display);
        });
        mic.liveView(clip->{
            Object[] values=args();values[0]=0.0;
            toy.use("Analyzing live microphone…",()->NativeSignal.analyze(new NativeSignal.Named(clip,"Live microphone"),op(),values),this::display);
        });
        top.add(mic);
        JPanel source=Theme.row();source.add(sample);source.add(Theme.action("Use sample",()->analyze("sample",sample.getSelectedItem())));
        source.add(Theme.action("Open WAV…",()->{if(!toy.ready())return;JFileChooser c=new JFileChooser();if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION)analyze("load",c.getSelectedFile().getAbsolutePath());}));
        add(source,"Channel",channel);add(source,"Start s",start);add(source,"Frames",frames);top.add(source);
        JPanel controls=Theme.row();
        if(mode==Mode.CENTROID){add(controls,"Hop",hop);add(controls,"Windows",count);add(controls,"Mass",mass);add(controls,"Inertia s",inertia);gain.setPreferredSize(new Dimension(100,25));add(controls,"Display gain",gain);gain.addChangeListener(e->plot.repaint());}
        else{if(mode==Mode.WAVELETS)add(controls,"Min Hz",minHz);add(controls,"Max Hz",maxHz);}
        controls.add(Theme.action("Analyze",()->analyze(null)));top.add(controls);
        JPanel card=Theme.card();card.add(readout,BorderLayout.NORTH);card.add(plot,BorderLayout.CENTER);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(card,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);

        Theme.frame(toy.frame,switch(mode){case SPECTRUM->"Spectrum / pitch";case WAVELETS->"Wavelet / time and frequency";case CENTROID->"Sidewinder / angular moment";},
            switch(mode){case SPECTRUM->"Hann FFT and normalized autocorrelation, not the same measurement.";case WAVELETS->"Explore a Morlet scalogram. Brightness is relative to this capture.";case CENTROID->"Wrap sound around a circle and follow its center of mass.";});
        toy.frame.setSize(1100,780);toy.frame.setMinimumSize(new Dimension(870,490));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);analyze(null);
    }
    private final class Plot extends JPanel{
        Map<?,?> data=Map.of();
        Plot(){setBackground(Theme.FIELD);}
        double num(Object o){return ((Number)o).doubleValue();}
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();if(w<100||h<100){g.dispose();return;}
            if(data.isEmpty()){g.setColor(Theme.MUTED);g.drawString("No capture yet",16,30);g.dispose();return;}
            if(mode==Mode.SPECTRUM){
                int l=55,t=20,r=w-22,b=h-42;
                for(int i=0;i<=6;i++){int y=t+(b-t)*i/6;g.setColor(Theme.BORDER);g.drawLine(l,y,r,y);g.setColor(Theme.MUTED);g.drawString(""+(-20*i),8,y+4);}
                double max=num(data.get("max_hz"));
                for(int i=0;i<=5;i++){int x=l+(r-l)*i/5;g.setColor(Theme.BORDER);g.drawLine(x,t,x,b);g.setColor(Theme.MUTED);g.drawString(String.format(Locale.ROOT,"%.0f",max*i/5),x-10,b+18);}
                Path2D p=new Path2D.Double();boolean first=true;
                for(Object o:(List<?>)data.get("spectrum")){
                    List<?> a=(List<?>)o;double x=l+(r-l)*num(a.get(0))/max,y=t+(b-t)*Math.max(0,Math.min(1,-num(a.get(1))/120));
                    if(first){p.moveTo(x,y);first=false;}else p.lineTo(x,y);
                }
                g.setColor(Theme.ACCENT);g.setStroke(new BasicStroke(1.8f));g.draw(p);g.setColor(Theme.MUTED);g.drawString("Hz",r-10,h-8);g.drawString("dBFS",7,12);
            }else if(mode==Mode.WAVELETS){
                List<?> rows=(List<?>)data.get("relative_db"), freqs=(List<?>)data.get("frequencies");
                int l=65,t=20,r=w-20,b=h-44;
                for(int i=0;i<rows.size();i++){List<?> row=(List<?>)rows.get(i);int y=b-(i+1)*(b-t)/rows.size(),yy=b-i*(b-t)/rows.size();
                    for(int j=0;j<row.size();j++){double a=Math.max(0,Math.min(1,1+num(row.get(j))/60));
                        g.setColor(new Color((int)(13+87*a),(int)(20+200*a),(int)(29+167*a)));
                        int x=l+j*(r-l)/row.size(),xx=l+(j+1)*(r-l)/row.size();g.fillRect(x,y,Math.max(1,xx-x),Math.max(1,yy-y));}
                }
                g.setColor(Theme.MUTED);
                for(int i=0;i<freqs.size();i+=8)g.drawString(String.format(Locale.ROOT,"%.0f Hz",num(freqs.get(i))),5,b-i*(b-t)/freqs.size());
                g.drawString(fmt(data.get("start"))+" s",l,b+20);g.drawString(fmt(num(data.get("start"))+num(data.get("seconds")))+" s",r-55,b+20);
                g.drawString("Relative dB: dark -60 / teal 0",l,h-6);
            }else{
                double cx=w/2.,cy=h/2.,radius=Math.min(w,h)*.43,scale=gain.getValue()/2.;
                g.setColor(Theme.BORDER);
                for(double k:new double[]{.25,.5,.75,1})g.draw(new Ellipse2D.Double(cx-radius*k,cy-radius*k,2*radius*k,2*radius*k));
                for(int i=0;i<12;i++){double a=i*Math.PI/6;g.draw(new Line2D.Double(cx,cy,cx+radius*Math.sin(a),cy-radius*Math.cos(a)));}
                Shape clip=g.getClip();g.clip(new Ellipse2D.Double(cx-radius,cy-radius,radius*2,radius*2));
                List<?> wave=(List<?>)data.get("wave");Path2D outline=new Path2D.Double();
                for(int i=0;i<wave.size();i++){double a=i*2*Math.PI/wave.size(),rr=radius*(.66+.30*num(wave.get(i))),x=cx+rr*Math.sin(a),y=cy-rr*Math.cos(a);if(i==0)outline.moveTo(x,y);else outline.lineTo(x,y);}
                outline.closePath();g.setColor(Theme.VIOLET);g.draw(outline);
                List<?> points=(List<?>)data.get("points");List<?> prev=null;
                for(int i=0;i<points.size();i++){List<?> p=(List<?>)points.get(i);double x=cx+radius*scale*num(p.get(0)),y=cy+radius*scale*num(p.get(1));
                    g.setColor(new Color(100,220,196,40+200*(i+1)/points.size()));
                    if(prev!=null)g.draw(new Line2D.Double(cx+radius*scale*num(prev.get(0)),cy+radius*scale*num(prev.get(1)),x,y));
                    if(i==points.size()-1)g.fill(new Ellipse2D.Double(x-3,y-3,6,6));prev=p;}
                g.setClip(clip);g.setColor(Theme.MUTED);g.drawString("Violet: final circular waveform   /   Teal: centroid trajectory",12,h-12);
            }
            g.dispose();
        }
    }
}
