package builder;

import shared.Theme;
import shared.UsageTelemetry;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.*;
import java.util.function.*;

/** Activity snapshot history, independent of execution. No application payloads. */
final class TimelinePanel extends JPanel {
    private final JFrame owner;
    private final Supplier<TraceModel> source;
    private final Consumer<TracePlayback.Frame> showFrame;
    private final Runnable returnLive;
    private final JSlider cursor=new JSlider(0,0,0);
    private final JComboBox<String> speed=new JComboBox<>(new String[]{"0.1×","0.25×","0.5×","1×","2×"});
    private final JLabel status=new JLabel("Capture a running or completed trace.");
    private final DefaultTableModel rows=new DefaultTableModel(new String[]{"Observation","Port","Count","Last activity ms","Duration ms"},0){public boolean isCellEditable(int r,int c){return false;}};
    private final JTable table=new JTable(rows);
    private final JTextField filter=new JTextField(13);
    private final javax.swing.Timer timer=new javax.swing.Timer(40,e->tick());
    private TracePlayback capture;
    private TraceModel origin;
    private boolean updating;
    private long played,started;
    TimelinePanel(JFrame owner,Supplier<TraceModel> source,Consumer<TracePlayback.Frame> showFrame,Runnable returnLive){
        super(new BorderLayout(4,4));this.owner=owner;this.source=source;this.showFrame=showFrame;this.returnLive=returnLive;
        JPanel top=new JPanel(new BorderLayout());JPanel actions=Theme.row();
        actions.add(Theme.action("Capture trace",this::capture));actions.add(Theme.action("Replay",this::play));
        actions.add(Theme.action("Pause replay",()->{timer.stop();usage("builder-replay-pause");}));
        actions.add(Theme.action("Step observation",()->{timer.stop();cursor.setValue(Math.min(cursor.getMaximum(),cursor.getValue()+1));usage("builder-replay-step");}));
        actions.add(speed);actions.add(Theme.action("Live",this::live));
        top.add(actions,BorderLayout.NORTH);top.add(cursor,BorderLayout.CENTER);top.add(status,BorderLayout.SOUTH);add(top,BorderLayout.NORTH);
        add(new JScrollPane(table),BorderLayout.CENTER);
        JPanel bottom=Theme.row();bottom.add(new JLabel("Filter port"));bottom.add(filter);add(bottom,BorderLayout.SOUTH);
        speed.setSelectedIndex(1);
        cursor.addChangeListener(e->{if(!updating&&capture!=null){timer.stop();display();if(!cursor.getValueIsAdjusting())usage("builder-replay-scrub");}});
        filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){public void insertUpdate(javax.swing.event.DocumentEvent e){fill();}public void removeUpdate(javax.swing.event.DocumentEvent e){fill();}public void changedUpdate(javax.swing.event.DocumentEvent e){fill();}});
    }
    private void usage(String op){UsageTelemetry.nativeOperation(owner,op,false,true,0);}
    void capture(){
        TraceModel model=source.get();if(model==null){status.setText("No trace available.");return;}
        TracePlayback next=model.capture();if(next.events().isEmpty()){status.setText("No observations available.");return;}
        timer.stop();origin=model;capture=next;updating=true;cursor.setMaximum(capture.events().size());cursor.setValue(cursor.getMaximum());updating=false;
        fill();display();usage("builder-replay-capture");
    }
    void fill(){
        rows.setRowCount(0);if(capture==null)return;
        String query=filter.getText().toLowerCase(Locale.ROOT);
        for(var e:capture.events())if(e.reading().id().toLowerCase(Locale.ROOT).contains(query)){
            var r=e.reading();rows.addRow(new Object[]{e.sequence(),r.id(),r.count(),r.nanos()/1_000_000,e.durationNanos()<0?"—":String.format(Locale.ROOT,"%.3f",e.durationNanos()/1e6)});
        }
    }
    private void display(){
        if(capture==null)return;
        var frame=capture.frame(cursor.getValue());showFrame.accept(frame);
        status.setText(frame.count()+" / "+capture.events().size()+" aggregate observations · "+String.format(Locale.ROOT,"%.2fs",(frame.now()-capture.start())/1e9)+" · earlier evicted "+capture.evicted()+" · gaps "+capture.gaps());
    }
    void play(){
        if(capture==null)return;
        if(cursor.getValue()==cursor.getMaximum()){updating=true;cursor.setValue(0);updating=false;}
        played=capture.frame(cursor.getValue()).now()-capture.start();started=System.nanoTime();timer.start();usage("builder-replay-play");
    }
    private void tick(){
        if(capture==null||source.get()!=origin){clear();return;}
        double scale=switch(speed.getSelectedIndex()){case 0->.1;case 1->.25;case 2->.5;case 4->2;default->1;};
        long elapsed=played+(long)((System.nanoTime()-started)*scale);
        int n=capture.indexAt(elapsed);updating=true;cursor.setValue(n);updating=false;display();
        if(n==capture.events().size())timer.stop();
    }
    void live(){timer.stop();returnLive.run();status.setText("Live display · capture retained for replay.");usage("builder-replay-live");}
    void clear(){timer.stop();capture=null;origin=null;updating=true;cursor.setMaximum(0);cursor.setValue(0);updating=false;rows.setRowCount(0);status.setText("Capture a running or completed trace.");}
    void checkSource(){if(origin!=null&&source.get()!=origin)clear();}
}
