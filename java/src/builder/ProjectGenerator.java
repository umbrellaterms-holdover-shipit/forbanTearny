package builder;

import java.nio.file.Path;
import java.util.*;
import static builder.BuilderProject.Kind.*;

/** Generate ordinary Java: direct typed calls and Swing listeners, not a graph interpreter. */
public final class ProjectGenerator {
    private ProjectGenerator(){}
    public static final String FILE="DesignedApp.java";
    public static JavaBuild.Spec spec(Path workspace,BuilderProject p)throws Exception{
        if(!p.missingInputs().isEmpty())throw new IllegalArgumentException("Connect required inputs: "+String.join(", ",p.missingInputs()));
        if(p.nodes().stream().anyMatch(n->n.kind()==CUSTOM))throw new IllegalArgumentException("Save as a project folder and implement src/UserFunctions.java first.");
        return new JavaBuild.Spec(workspace,Map.of(FILE,generate(p)),NativeClasspath.forProject(p),"DesignedApp");
    }
    /** Escape Java literals, including backslash before u, controls, and Unicode line separators. */
    static String literal(String s){
        StringBuilder b=new StringBuilder("\"");
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            switch(c){
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {if(c<32||c==127)b.append(String.format(Locale.ROOT,"\\%03o",(int)c));else b.append(c);}
            }
        }
        return b.append('"').toString();
    }
    private static void line(StringBuilder b,String s){b.append(s).append('\n');}
    public static String generate(BuilderProject p){
        StringBuilder b=new StringBuilder();
        var nativeScene=p.nodes().stream().filter(n->n.kind()==GL_VIEWPORT).findFirst().orElse(null);
        line(b,"import javax.swing.*;");line(b,"import java.awt.*;");
        line(b,"import java.util.Map;");line(b,"import builder.PortTrace;");line(b,"import builder.DispatchQueue;");line(b,"import java.util.concurrent.*;");
        line(b,"import capabilities.NativeAudio;");line(b,"import capabilities.NativeTones;");line(b,"import builder.CapabilityRegistry;");if(p.nodes().stream().anyMatch(n->n.kind()==KEFLEX))line(b,"import capabilities.NativeKeflex;");
        line(b,"");
        if(nativeScene!=null)line(b,"import shared.NativeScene;");
        line(b,"public final class DesignedApp {");
        if(nativeScene!=null)line(b,"    private JFrame controlFrame;");
        line(b,"    private final PortTrace trace = PortTrace.fromEnvironment();");
        line(b,"    private volatile boolean closing;");
        line(b,"    private final ScheduledThreadPoolExecutor workers = new ScheduledThreadPoolExecutor(2, task -> { Thread t = new Thread(task, \"builder-worker\"); t.setDaemon(true); return t; });");
        for(var n:p.nodes()){
            String v="n_"+n.id();
            switch(n.kind()){
                case GL_VIEWPORT -> line(b,"    private volatile double speed_"+n.id()+" = .6;");
                case KEFLEX -> line(b,"    private final NativeKeflex "+v+" = new NativeKeflex();");
                case BUTTON -> line(b,"    private final JButton "+v+" = new JButton("+literal(n.title())+");");
                case CLOCK -> {line(b,"    private long tick_"+n.id()+";");line(b,"    private final Timer timer_"+n.id()+" = new Timer("+n.value()+", event -> emit_"+n.id()+"());");}
                case SLIDER -> line(b,"    private final JSlider "+v+" = new JSlider(20, 12000, "+n.value()+");");
                case WAVEFORM -> line(b,"    private final Waveform "+v+" = new Waveform();");
                case NUMBER -> line(b,"    private final JLabel "+v+" = new JLabel(\"—\");");
                case OSCILLATOR -> line(b,"    private Map<String, NativeTones.Voice> state_"+n.id()+" = Map.of();");
                default -> {}
            }
            if(n.kind().input!=null)register(b,"in_"+n.id(),n.in(),"ACCEPTED");
            if(n.kind().output!=null)register(b,"out_"+n.id(),n.out(),"PRODUCED");
            register(b,"fail_"+n.id(),n.fail(),"FAILED");
            register(b,"completed_"+n.id(),n.id()+".completed","COMPLETED");
            if(n.kind()==GL_VIEWPORT){register(b,"update_"+n.id(),n.id()+".update","COMPLETED");register(b,"draw_"+n.id(),n.id()+".draw","COMPLETED");register(b,"swap_"+n.id(),n.id()+".swap","COMPLETED");}
            if(ExecutionPolicy.queued(n.kind())){
                register(b,"queued_"+n.id(),n.id()+".queued","QUEUED");
                register(b,"dropped_"+n.id(),n.id()+".dropped","DROPPED");
                register(b,"wait_"+n.id(),n.id()+".queueWait","COMPLETED");
            }
        }
        for(var w:p.wires())register(b,"wire_"+w.id(),w.port(),"SENT");
        for(var boundary:p.boundaries())register(b,boundaryVariable(boundary),boundary.port(),boundary.input()?"ACCEPTED":"PRODUCED");
        for(var n:p.nodes())if(ExecutionPolicy.queued(n.kind())){
            String id=n.id(),generic=n.kind().input==BuilderProject.Type.NUMBER?"Double":"NativeAudio.Clip";
            String executor=switch(ExecutionPolicy.lane(n.kind())){
                case WORKER -> "workers";
                case DELAY -> "task -> workers.schedule(task, "+n.value()+", TimeUnit.MILLISECONDS)";
                case EDT -> "SwingUtilities::invokeLater";
                default -> throw new IllegalStateException();
            };
            line(b,"    private final DispatchQueue<"+generic+"> queue_"+id+" = new DispatchQueue<>("+ExecutionPolicy.capacity(n.kind())+", "+executor+", this::process_"+id+", queued_"+id+", dropped_"+id+", wait_"+id+");");
        }
        if(nativeScene==null)line(b,"    public static void main(String[] args) { SwingUtilities.invokeLater(() -> new DesignedApp().open()); }");
        else{
            String id=nativeScene.id();
            line(b,"    public static void main(String[] args) throws Exception {");
            line(b,"        final DesignedApp[] instance = new DesignedApp[1];");
            line(b,"        SwingUtilities.invokeAndWait(() -> { instance[0] = new DesignedApp(); instance[0].open(); });");
            line(b,"        DesignedApp app = instance[0];");
            line(b,"        try {");
            line(b,"            NativeScene.run("+literal(nativeScene.title())+", () -> !app.closing, () -> app.speed_"+id+",");
            line(b,"                new NativeScene.Observers(app.update_"+id+"::completed, app.draw_"+id+"::completed, app.swap_"+id+"::completed, frame -> app.publish_"+id+"(frame)));");
            line(b,"        } catch (RuntimeException | LinkageError ex) { app.fail_"+id+".activity(); throw ex; }");
            line(b,"        finally {");
            line(b,"            try { SwingUtilities.invokeAndWait(() -> { app.shutdown(); app.controlFrame.dispose(); }); }");
            line(b,"            finally { app.trace.close(); app.trace.await(1000); }");
            line(b,"        }");
            line(b,"    }");
        }
        line(b,"    private void open() {");
        line(b,"        JFrame frame = new JFrame("+literal(p.title())+");");
        if(nativeScene!=null)line(b,"        controlFrame = frame;");
        line(b,"        JPanel canvas = new JPanel(null);");
        line(b,"        canvas.setPreferredSize(new Dimension("+BuilderProject.WIDTH+", "+BuilderProject.HEIGHT+"));");
        line(b,"        canvas.setBackground(new Color(19, 25, 34));");
        for(var n:p.nodes())if(n.kind().visible){
            String v="n_"+n.id();
            line(b,"        // Design component "+n.id());
            line(b,"        "+v+".setBorder(BorderFactory.createTitledBorder("+literal(n.title())+"));");
            line(b,"        "+v+".setBounds("+n.x()+", "+n.y()+", "+n.width()+", "+n.height()+");");
            line(b,"        canvas.add("+v+");");
            line(b,"        canvas.setComponentZOrder("+v+", 0);");
            if(n.kind()==SLIDER)line(b,"        "+v+".addChangeListener(event -> emit_"+n.id()+"());");
            if(n.kind()==BUTTON)line(b,"        "+v+".addActionListener(event -> emit_"+n.id()+"());");
        }
        line(b,"        frame.setContentPane(new JScrollPane(canvas));");
        line(b,"        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);");
        line(b,"        frame.addWindowListener(new java.awt.event.WindowAdapter() {");
        line(b,"            public void windowClosed(java.awt.event.WindowEvent e) { shutdown(); }");
        line(b,"        });");
        line(b,"        trace.start(); frame.pack(); frame.setLocationByPlatform(true); frame.setVisible(true);");
        for(var n:p.nodes())if(n.kind()==SLIDER||n.kind()==CONSTANT)line(b,"        emit_"+n.id()+"();");
        for(var n:p.nodes())if(n.kind()==CLOCK)line(b,"        timer_"+n.id()+".start();");
        line(b,"    }");
        line(b,"    private void shutdown() {");
        line(b,"        if (closing) return;");
        line(b,"        closing = true;");
        for(var n:p.nodes())if(n.kind()==CLOCK)line(b,"        timer_"+n.id()+".stop();");
        for(var n:p.nodes())if(ExecutionPolicy.queued(n.kind()))line(b,"        queue_"+n.id()+".close();");
        line(b,"        workers.shutdownNow();");
        if(nativeScene==null)line(b,"        trace.close();");
        line(b,"    }");
        for(var n:p.nodes()){
            String id=n.id(),v="n_"+id;
            if(n.kind().input==null){
                String expression=switch(n.kind()){
                    case SLIDER -> v+".getValue()";
                    case BUTTON,CONSTANT -> Integer.toString(n.value());
                    case CLOCK -> "++tick_"+id;
                    default -> throw new IllegalStateException();
                };
                line(b,"    private void emit_"+id+"() {");
                line(b,"        long began = System.nanoTime();");
                line(b,"        try { publish_"+id+"("+expression+"); } catch (RuntimeException ex) { fail_"+id+".activity(); ex.printStackTrace(); } finally { completed_"+id+".completed(System.nanoTime() - began); }");
                line(b,"    }");
            }else{
                line(b,"    private void accept_"+id+"("+type(n.kind().input)+" value) {");
                if(ExecutionPolicy.queued(n.kind())){
                    line(b,"        if (!closing) queue_"+id+".offer(value);");
                    line(b,"    }");
                    line(b,"    private void process_"+id+"("+type(n.kind().input)+" value) {");
                }
                line(b,"        if (closing) return;");
                line(b,"        in_"+id+".activity();");
                for(var w:p.wires())if(w.to().equals(id))for(var boundary:p.boundaries())if(boundary.wireId().equals(w.id())&&boundary.input())line(b,"        "+boundaryVariable(boundary)+".activity();");
                line(b,"        long began = System.nanoTime();");
                line(b,"        try {");
                switch(n.kind()){
                    case KEFLEX -> line(b,"            "+v+".ingest(Double.toString(value)); publish_"+id+"("+v+".random());");
                    case PCM_RMS -> line(b,"            publish_"+id+"(CapabilityRegistry.rms(value));");
                    case PCM_PITCH -> line(b,"            publish_"+id+"(CapabilityRegistry.pitch(value));");
                    case GL_VIEWPORT -> line(b,"            if (!Double.isFinite(value)) throw new IllegalArgumentException(\"Nonfinite scene speed\"); speed_"+id+" = Math.max(-12, Math.min(12, value / 1000.0));");
                    case WORKER,DELAY -> line(b,"            publish_"+id+"(value);");
                    case OFFSET -> line(b,"            publish_"+id+"(value + "+n.value()+");");
                    case CUSTOM -> line(b,"            publish_"+id+"(UserFunctions.transform(value));");
                    case GAIN -> line(b,"            publish_"+id+"(value * "+n.value()+" / 100.0);");
                    case OSCILLATOR -> {
                        line(b,"            // Real shared oscillator: one bounded 1024-frame block, 44.1 kHz.");
                        line(b,"            var block = NativeTones.mix(1024, Map.of(\"voice\", new NativeTones.Target(value, 0.5, 0.7)), state_"+id+");");
                        line(b,"            state_"+id+" = block.next();");
                        line(b,"            publish_"+id+"(block.audio());");
                    }
                    case WAVEFORM -> line(b,"            "+v+".setClip(value);");
                    case NUMBER -> line(b,"            "+v+".setText(String.format(java.util.Locale.ROOT, \"%.2f\", value));");
                    default -> throw new IllegalStateException();
                }
                line(b,"        } catch (RuntimeException ex) { fail_"+id+".activity(); ex.printStackTrace(); } finally { completed_"+id+".completed(System.nanoTime() - began); }");
                line(b,"    }");
            }
            if(n.kind().output!=null){
                line(b,"    private void publish_"+id+"("+type(n.kind().output)+" value) {");
                line(b,"        if (closing) return;");
                line(b,"        out_"+id+".activity();");
                for(var w:p.wires())if(w.from().equals(id)){
                    line(b,"        wire_"+w.id()+".activity();");
                    for(var boundary:p.boundaries())if(boundary.wireId().equals(w.id())&&!boundary.input())line(b,"        "+boundaryVariable(boundary)+".activity();");
                    line(b,"        accept_"+w.to()+"(value);");
                }
                line(b,"    }");
            }
        }
        line(b,"    private static final class Waveform extends JPanel {");
        line(b,"        private NativeAudio.Clip clip;");
        line(b,"        void setClip(NativeAudio.Clip value) { clip = value; repaint(); }");
        line(b,"        protected void paintComponent(Graphics graphics) {");
        line(b,"            super.paintComponent(graphics);");
        line(b,"            if (clip == null || clip.frames() < 2) return;");
        line(b,"            Graphics2D g = (Graphics2D)graphics.create();");
        line(b,"            g.setColor(new Color(38, 150, 138));");
        line(b,"            int w=getWidth(), h=getHeight(), previous=h/2;");
        line(b,"            for(int x=0;x<w;x++){");
        line(b,"                int i=(int)((long)x*(clip.frames()-1)/Math.max(1,w-1));");
        line(b,"                int y=h/2-Math.round(clip.samples()[i*clip.channels()]*h/2);");
        line(b,"                if(x>0)g.drawLine(x-1,previous,x,y);previous=y;");
        line(b,"            } g.dispose();");
        line(b,"        }");
        line(b,"    }");
        line(b,"}");
        return b.toString();
    }
    private static String boundaryVariable(BuilderProject.Boundary b){return "boundary_"+b.groupId()+"_"+b.wireId()+(b.input()?"_in":"_out");}
    private static String type(BuilderProject.Type type){return type==BuilderProject.Type.NUMBER?"double":"NativeAudio.Clip";}
    private static void register(StringBuilder b,String name,String id,String kind){
        line(b,"    private final PortTrace.Port "+name+" = trace.port("+literal(id)+", PortTrace.Kind."+kind+");");
    }
}
