package shared;

import capabilities.NativeAudio;
import capabilities.NativeMicrophone;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.Map;
import java.util.List;
import java.util.function.Consumer;

public final class NativeMicrophonePanel extends JPanel{
    private record Device(Object id,String name){public String toString(){return name;}}
    private final NativeToy toy;
    private final NativeMicrophone mic=new NativeMicrophone();
    private final JComboBox<Device> devices=new JComboBox<>();
    private final JComboBox<Integer> rate=new JComboBox<>(new Integer[]{44100,48000,22050,16000}),channels=new JComboBox<>(new Integer[]{1,2});
    private final JSpinner seconds=new JSpinner(new SpinnerNumberModel(2.0,.1,10.0,.1));
    private final JLabel status=Theme.caption("Mic off");
    private final JCheckBox live=new JCheckBox("Live view",true);
    private final JButton listen,stop,scan;
    private final Timer timer;
    private Consumer<NativeAudio.Clip> view=c->{};
    private final JPanel captureBar;
    public NativeMicrophonePanel(NativeToy toy,Consumer<NativeAudio.Clip> use){
        this.toy=toy;setOpaque(false);setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));
        devices.addItem(new Device("default","System default"));
        devices.setPrototypeDisplayValue(new Device(0,"00 · Long microphone name"));
        JPanel row=Theme.row();row.add(new JLabel("MIC"));row.add(devices);row.add(rate);row.add(channels);
        scan=Theme.action("Devices",this::scan);listen=Theme.action("Listen",this::start);
        stop=Theme.action("Stop mic",mic::stop);row.add(scan);row.add(listen);row.add(stop);row.add(live);row.add(status);add(row);
        captureBar=Theme.row();captureBar.add(new JLabel("Capture seconds"));captureBar.add(seconds);
        if(use!=null)captureButton("Use mic clip",use);add(captureBar);
        timer=new Timer(450,e->refresh());timer.start();
        toy.frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){timer.stop();mic.close();}});
    }
    public void captureButton(String label,Consumer<NativeAudio.Clip> use){
        captureBar.add(Theme.action(label,()->{
            if(!toy.ready())return;
            try{NativeAudio.Clip clip=mic.snapshot(duration());live.setSelected(false);use.accept(clip);}
            catch(Exception e){toy.status.setText("Mic: "+e.getMessage());}
        }));
    }
    public void liveView(Consumer<NativeAudio.Clip> view){this.view=view;}
    public JPanel captureBar(){return captureBar;}
    public void pauseView(){live.setSelected(false);}
    public double duration(){return ((Number)seconds.getValue()).doubleValue();}
    private void scan(){
        toy.use("Finding microphones…",NativeAudio::devices,rows->{
            devices.removeAllItems();devices.addItem(new Device("default","System default"));
            for(Map<String,Object> m:rows)if(((Number)m.get("inputs")).intValue()>0)devices.addItem(new Device(m.get("index"),m.get("name").toString()));
        });
    }
    private void start(){
        Object id=((Device)devices.getSelectedItem()).id();int r=(Integer)rate.getSelectedItem(),c=(Integer)channels.getSelectedItem();
        toy.use("Opening microphone…",()->{mic.start(id,r,c);return true;},ok->{live.setSelected(true);refresh();});
    }
    private void refresh(){
        boolean active=mic.running();double captured=mic.seconds();
        status.setText("Mic "+(active?"listening":"off")+" · "+String.format(java.util.Locale.ROOT,"%.1f s",captured));
        if(mic.error()!=null)status.setToolTipText(mic.error());
        listen.setEnabled(!active);stop.setEnabled(active);scan.setEnabled(!active);rate.setEnabled(!active);channels.setEnabled(!active);devices.setEnabled(!active);
        if(active&&live.isSelected()&&captured>0&&toy.ready()){
            try{view.accept(mic.snapshot(duration()));}catch(Exception e){toy.status.setText("Mic: "+e.getMessage());}
        }
    }
}
