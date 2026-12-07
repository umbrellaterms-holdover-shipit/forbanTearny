package toys;

import shared.NativeToy;
import shared.NativeMicrophonePanel;
import capabilities.NativeComposition;
import java.nio.file.Path;
import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.util.Map;
import java.util.List;

public final class CompositionPlayground {
    private final NativeToy toy=new NativeToy("Sample Composition");
    private final NativeComposition composition=new NativeComposition();
    private final JSpinner overlap=new JSpinner(new SpinnerNumberModel(150,0,5000,10));
    private final JComboBox<String> mode=new JComboBox<>(new String[]{"strict","mono"});
    private final Tracks tracks=new Tracks();
    private final JLabel readout=Theme.caption("Two synthetic clips ready");
    public static void main(String[] args){SwingUtilities.invokeLater(CompositionPlayground::show);}
    public static void show(){Theme.install();new CompositionPlayground().build();}
    private void call(String op,Object... args){toy.use("Composition: "+op+"...",()->{
        switch(op){
            case "load" -> composition.load((String)args[0],Path.of((String)args[1]));
            case "sample" -> composition.sample();
            case "join" -> composition.join(((Number)args[0]).doubleValue(),String.valueOf(args[1]));
            case "info" -> {}
            default -> throw new IllegalArgumentException("Unknown composition operation");
        }
        return composition.info();
    },r->{
        Map<?,?> m=(Map<?,?>)r;tracks.data=m;tracks.repaint();readout.setText("Actual overlap: "+m.get("overlap_ms")+" ms");
    });}
    private void load(String role){if(!toy.ready())return;JFileChooser c=new JFileChooser();if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION)call("load",role,c.getSelectedFile().getAbsolutePath());}
    private void build(){
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        NativeMicrophonePanel mic=new NativeMicrophonePanel(toy,null);
        for(String role:List.of("a","b"))mic.captureButton("Capture to "+role.toUpperCase(java.util.Locale.ROOT),clip->{
            toy.use("Freezing microphone…",()->{composition.capture(role,clip,"Microphone capture");return composition.info();},m->{tracks.data=m;tracks.repaint();readout.setText("Microphone clip captured; crossfade when ready.");});
        });
        top.add(mic);
        JPanel row=Theme.row();row.add(Theme.action("Clip A…",()->load("a")));row.add(Theme.action("Clip B…",()->load("b")));row.add(Theme.action("Samples",()->call("sample")));row.add(new JLabel("Overlap ms"));row.add(overlap);row.add(mode);
        row.add(Theme.action("Crossfade",()->call("join",overlap.getValue(),mode.getSelectedItem())));top.add(row);
        JPanel actions=Theme.row();actions.add(Theme.action("Audition result / 12%",()->toy.use("Playing result...",composition::audition,v->toy.status.setText("Preview complete."))));
        actions.add(Theme.action("Save new WAV…",()->{if(!toy.ready())return;JFileChooser c=new JFileChooser();c.setSelectedFile(new java.io.File("composition.wav"));if(c.showSaveDialog(toy.frame)==JFileChooser.APPROVE_OPTION){String path=c.getSelectedFile().getAbsolutePath();toy.use("Saving...",()->composition.save(Path.of(path)),v->toy.status.setText("Saved "+v));}}));actions.add(Theme.action("Stop playback",composition::stop));top.add(actions);
        JPanel card=Theme.card();card.add(readout,BorderLayout.NORTH);card.add(tracks,BorderLayout.CENTER);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(card,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.frame.addWindowListener(new java.awt.event.WindowAdapter(){public void windowClosed(java.awt.event.WindowEvent e){composition.close();}});Theme.frame(toy.frame,"Composition / crossfade","Join two clips with the original equal-power crossfade. Strict keeps channel/rate; mono converts both to A's rate.");
        toy.frame.setSize(1040,750);toy.frame.setMinimumSize(new Dimension(800,490));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);call("info");
    }
    private static final class Tracks extends JPanel{
        Map<?,?> data=Map.of();
        Tracks(){setBackground(Theme.FIELD);}
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
            int w=getWidth(),h=getHeight(),lane=Math.max(1,h/3);
            String[] keys={"a","b","result"};Color[] colors={Theme.ACCENT,Theme.VIOLET,new Color(246,197,112)};
            for(int k=0;k<3;k++){
                int y=k*lane;g.setColor(colors[k]);g.drawString(keys[k].toUpperCase(),10,y+18);
                if(!(data.get(keys[k]) instanceof Map<?,?> item))continue;
                Map<?,?> audio=(Map<?,?>)item.get("audio");g.setColor(Theme.MUTED);g.drawString(item.get("name")+"   /   "+audio.get("rate")+" Hz   /   "+String.format(java.util.Locale.ROOT,"%.3f s",((Number)audio.get("seconds")).doubleValue()),85,y+18);
                List<?> channels=(List<?>)audio.get("envelope");int space=Math.max(1,(lane-32)/channels.size());
                for(int ch=0;ch<channels.size();ch++){int mid=y+24+space*ch+space/2,amp=Math.max(1,space/2-3);g.setColor(Theme.BORDER);g.drawLine(12,mid,w-12,mid);g.setColor(colors[k]);
                    List<?> samples=(List<?>)channels.get(ch);
                    for(int i=0;i<samples.size();i++){List<?> p=(List<?>)samples.get(i);int x=12+i*(w-24)/Math.max(1,samples.size()-1);double lo=((Number)p.get(0)).doubleValue(),hi=((Number)p.get(1)).doubleValue();g.drawLine(x,mid-(int)(Math.max(-1,Math.min(1,hi))*amp),x,mid-(int)(Math.max(-1,Math.min(1,lo))*amp));}
                }
            }
            g.dispose();
        }
    }
}
