package shared;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

// One panel per toy, same local worker and lifecycle as its other controls.
public final class MicrophonePanel extends JPanel {
    private final PythonToy toy;
    private final JComboBox<Device> devices=new JComboBox<>();
    private final JComboBox<Integer> rate=new JComboBox<>(new Integer[]{44100,48000,22050,16000});
    private final JComboBox<Integer> channels=new JComboBox<>(new Integer[]{1,2});
    private final JSpinner seconds=new JSpinner(new SpinnerNumberModel(2.0,.1,10.0,.1));
    private final JLabel label=Theme.caption("Mic off");
    private final JButton start,stop,scan;
    private final JCheckBox live=new JCheckBox("Live view",true);
    private final Timer poll;
    private boolean listening;
    private record Device(Object id,String name){@Override public String toString(){return name;}}
    private Supplier<Object[]> query;
    private Consumer<Map<?,?>> display;
    public MicrophonePanel(PythonToy toy){
        this.toy=toy;setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));setOpaque(false);
        devices.addItem(new Device("default","Configured default"));
        devices.setPrototypeDisplayValue(new Device(0,"00 · Long microphone name"));
        JPanel row=Theme.row();row.add(new JLabel("MIC"));row.add(devices);row.add(rate);row.add(channels);
        scan=Theme.action("Devices",this::scan);row.add(scan);
        start=Theme.action("Listen",this::start);stop=Theme.action("Stop mic",this::stop);
        row.add(start);row.add(stop);row.add(live);row.add(label);add(row);
        JPanel capture=Theme.row();capture.add(new JLabel("Capture seconds"));capture.add(seconds);
        add(capture);
        poll=new Timer(450,e->refresh());poll.start();
        toy.frame.addWindowListener(new WindowAdapter(){@Override public void windowClosed(WindowEvent e){poll.stop();}});
        query=()->new Object[]{"mic-preview",seconds()};
        display=m->{};
    }
    public JPanel captureBar(){return (JPanel)getComponent(1);}
    public void pauseView(){live.setSelected(false);}
    public double seconds(){return ((Number)seconds.getValue()).doubleValue();}
    public void liveView(Supplier<Object[]> query,Consumer<Map<?,?>> display){this.query=query;this.display=display;}
    public void button(String name,Runnable action){captureBar().add(Theme.action(name,action));}
    public void capture(String role,Consumer<Object> result){
        double duration=seconds();
        toy.use("Freezing microphone clip...",()->toy.worker().call("toy","mic-use",duration,role),v->{live.setSelected(false);result.accept(v);});
    }
    private void scan(){
        toy.use("Finding microphones...",()->toy.worker().call("toy","mic-devices"),r->{
            devices.removeAllItems();devices.addItem(new Device("default","Configured default"));
            for(Object o:(List<?>)r){Map<?,?> d=(Map<?,?>)o;devices.addItem(new Device(d.get("index"),d.get("index")+" · "+d.get("name")));}
        });
    }
    private void start(){
        if(!toy.ready()){toy.status.setText("Connect first");return;}
        Object d=((Device)devices.getSelectedItem()).id();Object r=rate.getSelectedItem(),c=channels.getSelectedItem();
        toy.use("Opening microphone...",()->toy.worker().call("toy","mic-start",d,r,c),v->{live.setSelected(true);update((Map<?,?>)v);});
    }
    private void stop(){
        toy.use("Stopping microphone...",()->toy.worker().call("toy","mic-stop"),v->update((Map<?,?>)v));
    }
    private void update(Map<?,?> m){
        listening=!"stopped".equals(m.get("status"));
        label.setText("Mic "+m.get("status")+" · "+String.format(java.util.Locale.ROOT,"%.1f s",((Number)m.get("seconds")).doubleValue())+
            (((Number)m.get("overflows")).longValue()>0?" · gaps "+m.get("overflows"):""));
        if(m.get("error")!=null)toy.status.setText("Mic error: "+m.get("error"));
        start.setEnabled(!listening);stop.setEnabled(listening);
        devices.setEnabled(!listening);rate.setEnabled(!listening);channels.setEnabled(!listening);scan.setEnabled(!listening);
    }
    private void refresh(){
        if(!toy.ready()){
            // A busy request is not a disconnect. Check the worker separately.
            try{toy.worker();}catch(IllegalStateException e){listening=false;label.setText("Mic off");start.setEnabled(true);stop.setEnabled(false);devices.setEnabled(true);rate.setEnabled(true);channels.setEnabled(true);scan.setEnabled(true);}
            return;
        }
        if(!listening)return;
        Object[] command=live.isSelected()?query.get():new Object[]{"mic-info"};
        String op=(String)command[0];Object[] args=java.util.Arrays.copyOfRange(command,1,command.length);
        toy.use("Reading microphone...",()->toy.worker().call("toy",op,args),v->{
            Map<?,?> m=(Map<?,?>)v;
            if(m.get("mic") instanceof Map<?,?> status){update(status);if(live.isSelected())display.accept(m);}
            else update(m);
        });
    }
}
