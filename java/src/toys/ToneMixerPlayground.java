package toys;

import shared.PythonToy;
import shared.Theme;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ToneMixerPlayground {
    private final PythonToy toy=new PythonToy("Tone Mixer","tone-mixer");
    private final DefaultTableModel voices=new DefaultTableModel(new Object[]{"Voice","Frequency Hz","Pan 0–1","Amplitude 0–1"},0);
    private final JTable table=new JTable(voices);
    private final ToneScope scope=new ToneScope();
    private final JLabel meters=Theme.caption("Live monitor stopped");
    private final JSlider volume=new JSlider(0,50,12);
    private final JLabel level=Theme.caption("Monitor 12%");
    private final JSpinner duration=new JSpinner(new SpinnerNumberModel(50,5,500,5));
    private final Timer poll=new Timer(650,e->refresh());
    private boolean live=false;
    private int next=1;
    public static void main(String[] args){SwingUtilities.invokeLater(ToneMixerPlayground::show);}
    public static void show(){Theme.install();new ToneMixerPlayground().build();}
    private List<Object> targets(){
        if(table.isEditing()&&!table.getCellEditor().stopCellEditing())throw new IllegalArgumentException("Finish editing the current cell");
        List<Object> rows=new ArrayList<>();
        for(int i=0;i<voices.getRowCount();i++)rows.add(List.of(String.valueOf(voices.getValueAt(i,0)),
            Double.parseDouble(String.valueOf(voices.getValueAt(i,1))),Double.parseDouble(String.valueOf(voices.getValueAt(i,2))),
            Double.parseDouble(String.valueOf(voices.getValueAt(i,3)))));
        return rows;
    }
    private void send(String op,Object... args){
        if(!toy.ready())return;
        try{
            List<Object> rows=targets();
            toy.use("Mixer: "+op+"...",()->{
                var worker=toy.worker();worker.call("toy","replace",rows);return worker.call("toy",op,args);
            },v->{if(v instanceof Map<?,?> m){if(m.containsKey("live"))display(m);else toy.status.setText("Preview finished.");}});
        }catch(RuntimeException ex){toy.status.setText("Invalid voice: "+ex.getMessage());}
    }
    private void refresh(){
        if(toy.ready()&&live)toy.use("Reading live meter...",()->toy.worker().call("toy","info"),v->display((Map<?,?>)v));
    }
    private void display(Map<?,?> m){
        live=!"stopped".equals(m.get("live"));
        meters.setText("MONITOR "+m.get("live")+"   |   Peak "+m.get("live_peak")+"   |   Blocks "+m.get("blocks"));
        scope.data(m.get("audio"));
        if(m.get("error")!=null)toy.status.setText("Audio error: "+m.get("error"));
    }
    private void build(){
        table.putClientProperty("terminateEditOnFocusLost",Boolean.TRUE);
        voices.addRow(new Object[]{"a",220,.25,.25});voices.addRow(new Object[]{"b",330,.75,.20});
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));top.add(toy.connectionBar());
        JPanel edits=Theme.row();edits.add(Theme.action("Add voice",()->{if(voices.getRowCount()<12)voices.addRow(new Object[]{"voice"+next++,440,.5,.15});}));
        edits.add(Theme.action("Remove selected",()->{int i=table.getSelectedRow();if(i>=0)voices.removeRow(i);}));
        edits.add(Theme.action("Apply targets",()->send("info")));
        edits.add(new JLabel("Block ms"));edits.add(duration);edits.add(Theme.action("Step",()->send("step",duration.getValue())));
        edits.add(Theme.action("Reset offline phase",()->send("reset-phase")));top.add(edits);
        JPanel controls=Theme.row();volume.setPreferredSize(new Dimension(130,28));controls.add(level);controls.add(volume);
        volume.addChangeListener(e->level.setText("Monitor "+volume.getValue()+"%"));
        controls.add(Theme.action("Start live / 60 s max",()->send("start","default",volume.getValue()/100.0)));
        controls.add(Theme.action("Apply volume",()->{
            double v=volume.getValue()/100.;
            toy.use("Setting monitor level...",()->toy.worker().call("toy","monitor",v),r->display((Map<?,?>)r));
        }));
        controls.add(Theme.action("Stop",()->toy.use("Stopping live audio...",()->toy.worker().call("toy","stop"),v->display((Map<?,?>)v))));
        controls.add(Theme.action("Audition 1 s",()->send("preview",1,"default",volume.getValue()/100.0)));
        top.add(controls);
        JPanel card=Theme.card();card.add(meters,BorderLayout.NORTH);card.add(scope,BorderLayout.CENTER);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(table),card);split.setResizeWeight(.38);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(split,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.onConnected(()->send("step",duration.getValue()));
        toy.frame.addWindowListener(new WindowAdapter(){@Override public void windowClosed(WindowEvent e){poll.stop();}});
        poll.start();
        Theme.frame(toy.frame,"Tone mixer / layers","Independent oscillators with phase continuity, amplitude ramps and stereo panning.");
        toy.frame.setSize(1120,670);toy.frame.setMinimumSize(new Dimension(920,520));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);
    }
}
