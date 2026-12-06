package toys;

import shared.PythonToy;
import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Map;

// Shared display for three independent instruments; actual processing stays in Python.
final class AudioInstrument {
    enum Mode { WAV, TRANSFORM, DEVICES }
    private final Mode mode;
    private final PythonToy toy;
    private final WavePanel before=new WavePanel("SOURCE"), after=new WavePanel("CURRENT");
    private final JTextArea details=new JTextArea(6,72);
    private final JComboBox<String> rates=new JComboBox<>(new String[]{"original","8000","16000","22050","24000","32000","44100","48000","88200","96000"});
    private final JCheckBox mono=new JCheckBox("Mix to mono");
    private final JSlider gain=new JSlider(0,400,100), volume=new JSlider(0,100,15);
    private final JSpinner start=new JSpinner(new SpinnerNumberModel(0.0,0.0,30.0,.1));
    private final JComboBox<String> span=new JComboBox<>(new String[]{"Whole file","0.01","0.05","0.1","0.5","1","5"});
    private final JLabel gainLabel=Theme.caption("Gain 1.00×"), volumeLabel=Theme.caption("Monitor 15%");
    private final JComboBox<Device> input=new JComboBox<>(), output=new JComboBox<>();
    private final JSpinner seconds=new JSpinner(new SpinnerNumberModel(3.0,.1,10.0,.1));
    private final JComboBox<Integer> recordRate=new JComboBox<>(new Integer[]{22050,44100,48000,16000});
    private final JComboBox<Integer> channels=new JComboBox<>(new Integer[]{1,2});
    private final JLabel summary=Theme.caption("Connect to inspect a synthetic stereo fixture.");

    AudioInstrument(Mode mode){
        this.mode=mode;
        toy=new PythonToy(switch(mode){case WAV->"WAV Inspector";case TRANSFORM->"Audio Transform Lab";case DEVICES->"Audio Device Lab";},"audio");
        input.addItem(new Device("default","Configured default"));
        output.addItem(new Device("default","Configured default"));
    }
    static void show(Mode m){Theme.install();new AudioInstrument(m).build();}
    private record Device(Object id,String label){@Override public String toString(){return label;}}
    private Object id(JComboBox<Device> box){return ((Device)box.getSelectedItem()).id();}
    private Object[] region(){String s=(String)span.getSelectedItem();return "Whole file".equals(s)?new Object[]{start.getValue()}:new Object[]{start.getValue(),Double.parseDouble(s)};}
    private void action(String op,Object... args){
        Object[] region=region();
        toy.use("Audio: "+op+"...",()->{
            var p=toy.worker();p.call("toy",op,args);return p.call("toy","info",region);
        },result->display((Map<?,?>)result));
    }
    private void inspect(){
        Object[] region=region();
        toy.use("Inspecting audio...",()->toy.worker().call("toy","info",region),v->display((Map<?,?>)v));
    }
    private void display(Map<?,?> v){
        Map<?,?> a=(Map<?,?>)v.get("original"),b=(Map<?,?>)v.get("current");
        before.set(a);after.set(b);
        summary.setText(String.format(java.util.Locale.ROOT,"%s   |   %s Hz   |   %s ch   |   %.3f sec",
                v.get("source"),b.get("rate"),b.get("channels"),((Number)b.get("seconds")).doubleValue()));
        details.setText("SOURCE  "+format(a)+"\nCURRENT "+format(b)+"\n"
            +"PCM16 first frames: "+b.get("first_pcm16")+"\n"
            +"Over-range samples before output quantization: "+b.get("over_range_samples"));
        details.setCaretPosition(0);
    }
    private String format(Map<?,?> m){
        return m.get("frames")+" frames  ·  "+m.get("rate")+" Hz  ·  peak "+rounded((List<?>)m.get("peak"))+"  ·  RMS "+rounded((List<?>)m.get("rms"));
    }
    private String rounded(List<?> items){
        return items.stream().map(x->String.format(java.util.Locale.ROOT,"%.3f",((Number)x).doubleValue())).toList().toString();
    }
    private void open(){
        if(!toy.ready()){toy.status.setText("Connect first");return;}
        JFileChooser c=new JFileChooser();
        c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PCM16 WAV","wav"));
        if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION)action("load",c.getSelectedFile().getAbsolutePath());
    }
    private void save(){
        if(!toy.ready()){toy.status.setText("Connect first");return;}
        JFileChooser c=new JFileChooser();c.setSelectedFile(new java.io.File("audio-output.wav"));
        if(c.showSaveDialog(toy.frame)==JFileChooser.APPROVE_OPTION){
            String path=c.getSelectedFile().getAbsolutePath();
            toy.use("Writing a new WAV...",()->toy.worker().call("toy","save",path),r->toy.status.setText("Saved "+((Map<?,?>)r).get("saved")));
        }
    }
    private void scan(){
        toy.use("Querying local audio devices...",()->toy.worker().call("toy","devices"),r->{
            input.removeAllItems();output.removeAllItems();
            input.addItem(new Device("default","Configured default"));output.addItem(new Device("default","Configured default"));
            for(Object item:(List<?>)r){
                Map<?,?> d=(Map<?,?>)item;
                Device x=new Device(d.get("index"),d.get("index")+" · "+d.get("name"));
                if(((Number)d.get("inputs")).intValue()>0)input.addItem(x);
                if(((Number)d.get("outputs")).intValue()>0)output.addItem(x);
            }
            toy.status.setText("Device list refreshed; no recording started.");
        });
    }
    private void build(){
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));top.add(toy.connectionBar());
        shared.MicrophonePanel mic=new shared.MicrophonePanel(toy);
        mic.liveView(()->new Object[]{"mic-analyze","audio",mode==Mode.TRANSFORM?gain.getValue()/100.0:1.0,mode==Mode.TRANSFORM&&mono.isSelected()?"mono":"keep",mode==Mode.TRANSFORM?rates.getSelectedItem():"original",mic.seconds()},
            v->{if(v.get("view") instanceof Map<?,?> m)display(m);});
        mic.button("Use mic clip",()->mic.capture("a",v->{start.setValue(0.0);display((Map<?,?>)v);}));
        top.add(mic);
        JPanel files=Theme.row();files.add(Theme.action("Sample",()->action("sample")));
        files.add(Theme.action("Open WAV…",this::open));files.add(Theme.action("Save new WAV…",this::save));
        files.add(new JLabel("Start (s)"));files.add(start);files.add(new JLabel("Window (s)"));files.add(span);
        files.add(Theme.action("Inspect",this::inspect));top.add(files);
        if(mode==Mode.TRANSFORM){
            JPanel controls=Theme.row();gain.setPreferredSize(new Dimension(150,28));controls.add(gainLabel);controls.add(gain);
            gain.addChangeListener(e->gainLabel.setText(String.format(java.util.Locale.ROOT,"Gain %.2f×",gain.getValue()/100.0)));
            controls.add(mono);controls.add(new JLabel("Rate"));controls.add(rates);
            controls.add(Theme.action("Apply from source",()->action("transform",gain.getValue()/100.0,mono.isSelected()?"mono":"keep",rates.getSelectedItem())));
            controls.add(Theme.action("Restore",()->{gain.setValue(100);mono.setSelected(false);rates.setSelectedIndex(0);action("transform",1,"keep","original");}));
            top.add(controls);
        }
        if(mode==Mode.DEVICES){
            JPanel devices=Theme.row();devices.add(Theme.action("Scan devices",this::scan));
            input.setPrototypeDisplayValue(new Device(0,"00 · Long device name"));output.setPrototypeDisplayValue(new Device(0,"00 · Long device name"));
            devices.add(new JLabel("Input"));devices.add(input);devices.add(seconds);devices.add(recordRate);devices.add(channels);
            devices.add(Theme.action("Record",()->action("record",seconds.getValue(),recordRate.getSelectedItem(),channels.getSelectedItem(),id(input))));
            top.add(devices);
        }
        JPanel monitor=Theme.row();
        monitor.add(new JLabel("Output"));monitor.add(output);monitor.add(volumeLabel);
        volume.setPreferredSize(new Dimension(120,28));monitor.add(volume);
        volume.addChangeListener(e->volumeLabel.setText("Monitor "+volume.getValue()+"%"));
        monitor.add(Theme.action("Play ≤10 s",()->{
            Object d=id(output), at=start.getValue();double vol=volume.getValue()/100.0;
            toy.use("Playing preview. Disconnect to stop.",()->toy.worker().call("toy","play",d,vol,at),r->toy.status.setText("Playback complete: "+((Map<?,?>)r).get("played_seconds")+" s"));
        }));
        top.add(monitor);
        JPanel plots=new JPanel(new GridLayout(mode==Mode.TRANSFORM?2:1,1,8,8));
        if(mode==Mode.TRANSFORM)plots.add(before);plots.add(after);
        JPanel view=Theme.card();view.add(summary,BorderLayout.NORTH);view.add(plots,BorderLayout.CENTER);
        details.setEditable(false);details.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));details.setLineWrap(true);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,view,new JScrollPane(details));split.setResizeWeight(.78);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(split,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.onConnected(this::inspect);
        Theme.frame(toy.frame,switch(mode){case WAV->"Audio / WAV inspector";case TRANSFORM->"Audio / transform lab";case DEVICES->"Audio / device lab";},
            switch(mode){case WAV->"Inspect PCM16 samples, channel levels and waveforms.";case TRANSFORM->"Change gain, channels and sample rate without changing the original.";case DEVICES->"Choose real devices, record a bounded clip, and monitor it.";});
        toy.frame.setSize(1120,790);toy.frame.setMinimumSize(new Dimension(850,550));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);
    }
    private static final class WavePanel extends JPanel{
        private final String title;private Map<?,?> data=Map.of();
        WavePanel(String title){this.title=title;setBackground(Theme.FIELD);}
        void set(Map<?,?> m){data=m;repaint();}
        @Override protected void paintComponent(Graphics g){
            super.paintComponent(g);Graphics2D p=(Graphics2D)g.create();
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();p.setColor(Theme.MUTED);p.drawString(title,12,19);
            if(data.get("envelope") instanceof List<?> channels&&!channels.isEmpty()){
                int width=Math.max(1,w-90),height=Math.max(1,(h-48)/channels.size());
                for(int c=0;c<channels.size();c++){
                    int middle=27+c*height+height/2,amp=Math.max(1,height/2-6);
                    p.setColor(Theme.BORDER);p.drawLine(46,middle,w-12,middle);
                    p.drawLine(46,middle-amp,w-12,middle-amp);p.drawLine(46,middle+amp,w-12,middle+amp);
                    p.setColor(Theme.MUTED);p.drawString("CH "+(c+1),8,middle);
                    List<?> points=(List<?>)channels.get(c);p.setColor(c==0?Theme.ACCENT:Theme.VIOLET);
                    for(int i=0;i<points.size();i++){
                        List<?> pair=(List<?>)points.get(i);double lo=((Number)pair.get(0)).doubleValue(),hi=((Number)pair.get(1)).doubleValue();
                        int x=46+i*width/Math.max(1,points.size()-1);
                        int y1=middle-(int)(Math.max(-1,Math.min(1,hi))*amp),y2=middle-(int)(Math.max(-1,Math.min(1,lo))*amp);
                        p.drawLine(x,y1,x,y2);
                        if(lo< -1||hi>1){p.setColor(new Color(246,197,112));p.fillOval(x-1,lo< -1?middle+amp-3:middle-amp,3,3);p.setColor(c==0?Theme.ACCENT:Theme.VIOLET);}
                    }
                }
                p.setColor(Theme.MUTED);p.drawString(String.format(java.util.Locale.ROOT,"%.3f – %.3f s  |  nominal ±1 amplitude",((Number)data.get("preview_start")).doubleValue(),((Number)data.get("preview_end")).doubleValue()),12,h-8);
            }else p.drawString("Connect to view audio",12,44);
            p.dispose();
        }
    }
}
