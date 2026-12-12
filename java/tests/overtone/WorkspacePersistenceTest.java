package overtone;

import javax.swing.*;
import java.nio.file.*;

public final class WorkspacePersistenceTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Path directory=Files.createTempDirectory("overtone-test-");Path file=directory.resolve("workspace.xml");
        try{
            SwingUtilities.invokeAndWait(()->{
                Chrome.install();Overtone a=new Overtone(),b=new Overtone();
                a.timer.stop();b.timer.stop();
                try{
                    Overtone.ProcessorPane graph=a.active;
                    Overtone.ProcessorPane mix=a.addProcessor(Overtone.Side.RIGHT,Overtone.Kind.MIXER);
                    Overtone.ProcessorPane amp=a.addProcessor(Overtone.Side.CENTER,Overtone.Kind.AMPLIFIER);
                    Overtone.ProcessorPane side=a.addProcessor(Overtone.Side.BELOW,Overtone.Kind.SIDEWINDER);
                    graph.setSource(mix.mixer.output);amp.setSource(a.sources.defaultMic());amp.amplifier.setGain(9);
                    amp.amplifier.bypassButton.doClick();
                    mix.mixer.channels.get(0).change(amp.amplifier.output);
                    mix.mixer.channels.get(0).restoreControls(-6,.3f,true,false);
                    mix.mixer.masterDb=-3;mix.mixer.selectMonitorDevice("missing-test-device");
                    graph.graph.fit=false;graph.fitButton.setSelected(false);
                    side.seeker.intervalSeconds=.7;side.seeker.explicitSamples=100;side.seeker.changed();
                    WorkspaceState.save(a,file);WorkspaceState.restore(b,file);
                    check(b.panes.size()==4&&b.groups.size()==3&&b.active.kind==Overtone.Kind.SIDEWINDER);
                    Overtone.ProcessorPane g=b.panes.get(0),m=b.panes.get(1),am=b.panes.get(2),sw=b.panes.get(3);
                    check(g.source==m.mixer.output&&!g.graph.fit&&!g.fitButton.isSelected());
                    check(m.mixer.channels.get(0).source==am.amplifier.output);
                    check(m.mixer.channels.get(0).db==-6&&m.mixer.channels.get(0).mute&&m.mixer.channels.get(0).m.isSelected());
                    check(m.mixer.channels.get(0).panSlider.getValue()==30&&m.mixer.masterDb==-3);
                    check(!m.mixer.monitor&&m.mixer.selectedMonitorKey.equals("missing-test-device"));
                    check(am.amplifier.db==9&&am.amplifier.bypass&&am.amplifier.bypassButton.isSelected());
                    check(sw.seeker.intervalSeconds==.7&&sw.seeker.explicitSamples==100);
                    // Checkpoint during a running session, without closing the window.
                    WorkspaceState.Checkpoint checkpoint=new WorkspaceState.Checkpoint(file);
                    check(checkpoint.saveIfChanged(a));
                    check(!checkpoint.saveIfChanged(a));
                    amp.amplifier.setGain(13);
                    check(checkpoint.saveIfChanged(a));
                    check(!checkpoint.saveIfChanged(a));
                    WorkspaceState.restore(b,file);
                    check(b.panes.get(2).amplifier.db==13);
                    check(b.panes.size()==4&&b.groups.size()==3);
                    a.close(side);
                    check(checkpoint.saveIfChanged(a));
                    WorkspaceState.restore(b,file);
                    check(b.panes.size()==3&&b.groups.size()==2);
                    check(Files.isRegularFile(WorkspaceState.previous(file)));
                    WorkspaceState.restore(b,WorkspaceState.previous(file));
                    check(b.panes.size()==4&&b.panes.get(2).amplifier.db==13);
                    var broken=WorkspaceState.snapshot(a);broken.setProperty("root.type","broken");
                    WorkspaceState.write(broken,file);WorkspaceState.restore(b,file);
                    check(b.layoutRecovered&&b.panes.size()==3&&b.groups.size()==1);
                    check(b.panes.get(2).amplifier.db==13&&b.panes.get(0).source==b.panes.get(1).mixer.output);
                    WorkspaceState.save(b,file);WorkspaceState.restore(a,file);
                    check(!a.layoutRecovered&&a.panes.size()==3&&a.groups.size()==1);
                }catch(Exception e){throw new RuntimeException(e);}
                finally{a.disposeWorkspace();b.disposeWorkspace();}
            });
            System.out.println("Workspace round trip passed");
        }finally{Files.deleteIfExists(file);Files.deleteIfExists(WorkspaceState.previous(file));Files.deleteIfExists(directory);}
    }
}
