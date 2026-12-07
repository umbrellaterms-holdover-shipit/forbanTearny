package toys;

import shared.NativeToy;
import shared.NativeMicrophonePanel;
import capabilities.NativeTones;
import shared.Theme;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ToneMixerPlayground {
    private final NativeToy toy=new NativeToy("Tone Mixer");
    private final NativeTones.Mixer mixer=new NativeTones.Mixer();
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
                mixer.replace(rows);
                return switch(op){
                    case "info" -> mixer.info();
                    case "step" -> mixer.step(((Number)args[0]).intValue());
                    case "reset-phase" -> mixer.reset();
                    case "start" -> mixer.start(((Number)args[1]).doubleValue());
                    case "preview" -> mixer.preview(((Number)args[0]).doubleValue(),((Number)args[2]).doubleValue());
                    default -> throw new IllegalArgumentException("Unknown mixer operation");
                };
            },v->{if(v instanceof Map<?,?> m){if(m.containsKey("live"))display(m);else toy.status.setText("Preview finished.");}});
        }catch(RuntimeException ex){toy.status.setText("Invalid voice: "+ex.getMessage());}
    }
    private void refresh(){
        if(toy.ready()&&live)toy.use("Reading live meter...",mixer::info,v->display((Map<?,?>)v));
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
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        NativeMicrophonePanel mic=new NativeMicrophonePanel(toy,null);
        ToneScope micScope=new ToneScope();JLabel micTitle=Theme.caption("Microphone reference / frozen mix");
        JSlider micGain=new JSlider(0,100,25);micGain.setPreferredSize(new Dimension(100,24));
        mic.captureBar().add(new JLabel("Mic gain"));mic.captureBar().add(micGain);
        mic.liveView(clip->toy.use("Inspecting microphone…",()->NativeTones.scope(clip),v->{micScope.data(v);micTitle.setText("Live microphone reference");}));
        mic.captureButton("Mix mic + tones",clip->{
            try{List<Object> rows=targets();double g=micGain.getValue()/100.0;
                toy.use("Mixing captured mic with tones…",()->{mixer.replace(rows);return mixer.micMix(clip,g);},v->{micScope.data(v.get("audio"));micTitle.setText("Frozen microphone + oscillator mix");});
            }catch(RuntimeException ex){toy.status.setText("Invalid voice: "+ex.getMessage());}
        });
        mic.captureBar().add(Theme.action("Audition mic mix",()->toy.use("Auditioning frozen mix…",mixer::auditionMic,v->toy.status.setText("Audition complete."))));
        top.add(mic);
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
            toy.use("Setting monitor level...",()->mixer.monitor(v),r->display((Map<?,?>)r));
        }));
        controls.add(Theme.action("Stop",()->toy.use("Stopping live audio...",mixer::stop,v->display((Map<?,?>)v))));
        controls.add(Theme.action("Audition 1 s",()->send("preview",1,"default",volume.getValue()/100.0)));
        top.add(controls);
        JPanel card=Theme.card();card.add(meters,BorderLayout.NORTH);JPanel scopes=new JPanel(new GridLayout(2,1,6,6));scopes.add(scope);
        JPanel ref=new JPanel(new BorderLayout());ref.add(micTitle,BorderLayout.NORTH);ref.add(micScope,BorderLayout.CENTER);scopes.add(ref);card.add(scopes,BorderLayout.CENTER);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(table),card);split.setResizeWeight(.38);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(split,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);

        toy.frame.addWindowListener(new WindowAdapter(){@Override public void windowClosed(WindowEvent e){poll.stop();mixer.close();}});
        poll.start();
        Theme.frame(toy.frame,"Tone mixer / layers","Independent oscillators with phase continuity, amplitude ramps and stereo panning.");
        toy.frame.setSize(1120,850);toy.frame.setMinimumSize(new Dimension(920,520));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);send("step",duration.getValue());
    }
}
