package toys;

import shared.NativeToy;
import shared.NativeMicrophonePanel;
import capabilities.NativeTones;
import java.nio.file.Path;
import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.util.Map;

public final class OscillatorPlayground {
    private final NativeToy toy=new NativeToy("Oscillator Playground");
    private final NativeTones.Oscillator oscillator=new NativeTones.Oscillator();
    private final JSpinner left=new JSpinner(new SpinnerNumberModel(220.0,20.0,12000.0,1.0));
    private final JSpinner right=new JSpinner(new SpinnerNumberModel(330.0,20.0,12000.0,1.0));
    private final JSpinner seconds=new JSpinner(new SpinnerNumberModel(1.0,.05,5.0,.05));
    private final JSlider pan=new JSlider(0,100,50), amp=new JSlider(0,100,25);
    private final JCheckBox loop=new JCheckBox("Integer-cycle loop");
    private final JLabel readout=Theme.caption("Render or adjust the controls.");
    private final ToneScope scope=new ToneScope();
    private final Timer debounce=new Timer(180,e->render());
    private boolean auto;
    public static void main(String[] args){SwingUtilities.invokeLater(OscillatorPlayground::show);}
    public static void show(){Theme.install();new OscillatorPlayground().build();}
    private void render(){
        if(!toy.ready())return;
        Object[] args={left.getValue(),right.getValue(),pan.getValue()/100.0,amp.getValue()/100.0,seconds.getValue(),loop.isSelected()?"yes":"no"};
        toy.use("Rendering oscillator block...",()->oscillator.render(((Number)args[0]).doubleValue(),((Number)args[1]).doubleValue(),((Number)args[2]).doubleValue(),((Number)args[3]).doubleValue(),((Number)args[4]).doubleValue(),"yes".equals(args[5])),v->display((Map<?,?>)v));
    }
    private void display(Map<?,?> m){
        scope.data(m.get("audio"));
        if(m.get("settings") instanceof Map<?,?> s)
            readout.setText("Effective frequencies "+s.get("effective")+" Hz   |   Next phase "+m.get("phase"));
        else readout.setText("Phase reset. Render a new block.");
    }
    private void changed(){if(auto)debounce.restart();}
    private void build(){
        debounce.setRepeats(false);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        NativeMicrophonePanel mic=new NativeMicrophonePanel(toy,null);
        ToneScope reference=new ToneScope();
        JLabel detected=Theme.caption("Microphone pitch reference");
        final double[] pitch={Double.NaN};
        mic.liveView(clip->toy.use("Analyzing microphone pitch…",()->NativeTones.micPreview(clip),v->{
            reference.data(v.get("audio"));Object hz=v.get("pitch_hz");
            pitch[0]=hz instanceof Number n?n.doubleValue():Double.NaN;
            detected.setText("Mic pitch: "+(Double.isFinite(pitch[0])?String.format(java.util.Locale.ROOT,"%.2f Hz",pitch[0]):"unresolved"));
        }));
        mic.captureBar().add(Theme.action("Match mic pitch",()->{if(Double.isFinite(pitch[0])){left.setValue(pitch[0]);right.setValue(pitch[0]);render();}else toy.status.setText("No resolved microphone pitch yet.");}));
        top.add(mic);
        JPanel controls=Theme.row();controls.add(new JLabel("Left Hz"));controls.add(left);controls.add(new JLabel("Right Hz"));controls.add(right);
        controls.add(new JLabel("Seconds"));controls.add(seconds);controls.add(loop);top.add(controls);
        JPanel mix=Theme.row();pan.setPreferredSize(new Dimension(145,26));amp.setPreferredSize(new Dimension(130,26));
        JLabel p=Theme.caption("Pan 50%"),a=Theme.caption("Amplitude 25%");
        mix.add(p);mix.add(pan);mix.add(a);mix.add(amp);
        pan.addChangeListener(e->{p.setText("Pan "+pan.getValue()+"%");changed();});
        amp.addChangeListener(e->{a.setText("Amplitude "+amp.getValue()+"%");changed();});
        left.addChangeListener(e->changed());right.addChangeListener(e->changed());seconds.addChangeListener(e->changed());loop.addActionListener(e->changed());
        JCheckBox livePreview=new JCheckBox("Auto render");livePreview.addActionListener(e->{auto=livePreview.isSelected();if(auto)render();});mix.add(livePreview);
        top.add(mix);
        JPanel actions=Theme.row();actions.add(Theme.action("Render next block",this::render));
        actions.add(Theme.action("Rewind phase",()->toy.use("Resetting phase...",oscillator::rewind,v->display((Map<?,?>)v))));
        actions.add(Theme.action("Audition at 12%",()->toy.use("Playing finite preview...",oscillator::audition,v->toy.status.setText("Audition complete."))));
        actions.add(Theme.action("Save WAV…",()->{
            if(!toy.ready())return;
            JFileChooser c=new JFileChooser();c.setSelectedFile(new java.io.File("oscillator.wav"));
            if(c.showSaveDialog(toy.frame)==JFileChooser.APPROVE_OPTION){
                String path=c.getSelectedFile().getAbsolutePath();
                toy.use("Saving...",()->oscillator.save(Path.of(path)),v->toy.status.setText("Saved "+v));
            }
        }));actions.add(Theme.action("Stop playback",oscillator::stop));top.add(actions);
        JPanel card=Theme.card();card.add(readout,BorderLayout.NORTH);JPanel scopes=new JPanel(new GridLayout(2,1,6,6));scopes.add(scope);
        JPanel ref=new JPanel(new BorderLayout());ref.add(detected,BorderLayout.NORTH);ref.add(reference,BorderLayout.CENTER);scopes.add(ref);
        card.add(scopes,BorderLayout.CENTER);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(card,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.frame.addWindowListener(new java.awt.event.WindowAdapter(){public void windowClosed(java.awt.event.WindowEvent e){debounce.stop();oscillator.close();}});Theme.frame(toy.frame,"Oscillator / stereo","Two frequencies, one stereo field. Inspect phase, pan and seamless loops.");
        toy.frame.setSize(1000,760);toy.frame.setMinimumSize(new Dimension(810,450));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);render();
    }
}
