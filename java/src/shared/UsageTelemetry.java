package shared;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

// Only fixed identifiers and counts. No text, paths, control values or request payloads.
public final class UsageTelemetry {
    private static final Map<String,String> IDS=Map.ofEntries(
        Map.entry("forbanTearny / Playground","launcher"),
        Map.entry("File Byte Explorer","file-bytes"),
        Map.entry("Resource Inspector","resources"),
        Map.entry("FileChannel Playground","file-channel"),
        Map.entry("Keflex Playground","keflex"),
        Map.entry("Keflex Atlas","keflex-atlas"),
        Map.entry("Genetics Playground","genetics"),
        Map.entry("Randomness Laboratory","randomness"),
        Map.entry("File Creature / Pond","file-creature"),
        Map.entry("WAV Inspector","wav-inspector"),
        Map.entry("Audio Transform Lab","audio-transform"),
        Map.entry("Audio Device Lab","audio-devices"),
        Map.entry("Keflex Embedding Lab","keflex-embedding"),
        Map.entry("Oscillator Playground","oscillator"),
        Map.entry("Tone Mixer","tone-mixer"),
        Map.entry("Spectrum & Pitch","spectrum-pitch"),
        Map.entry("Wavelet Laboratory","wavelets"),
        Map.entry("Centroid Trail","centroid"),
        Map.entry("Sample Composition","composition"),
        Map.entry("Corpus / Text Repository","corpus"),
        Map.entry("Genefall","genefall"),
        Map.entry("Ant Colony","ant-colony"),
        Map.entry("Resonance","resonance"),
        Map.entry("Germarium","germarium"),
        Map.entry("Overtone","overtone"),
        Map.entry("Playground Builder","playground-builder"),
        Map.entry("Ganglion","ganglion"),
        Map.entry("Ganglion | Neural patchwork","ganglion"),
        Map.entry("Maritime Age","maritime-age"),
        Map.entry("Chatterbox","chatterbox"),
        Map.entry("Ripple Pond","discovery-ripple-pond"),
        Map.entry("Rule Tapestry","discovery-rule-tapestry"),
        Map.entry("Magnetic Ink","discovery-magnetic-ink"),
        Map.entry("Gravity Orchard","discovery-gravity-orchard"),
        Map.entry("Sand Table","discovery-sand-table"),
        Map.entry("Moss Window","discovery-moss-window"),
        Map.entry("Path Loom","discovery-path-loom"),
        Map.entry("Paper River","discovery-paper-river"),
        Map.entry("Crystal Table","discovery-crystal-table"),
        Map.entry("Ink Diffusion","discovery-ink-diffusion"),
        Map.entry("Orbit Clock","discovery-orbit-clock"),
        Map.entry("Folded Light","discovery-folded-light"),
        Map.entry("Bead Abacus","discovery-bead-abacus"),
        Map.entry("Strange Atlas","discovery-strange-atlas"),
        Map.entry("Little Language","discovery-little-language"),
        Map.entry("Word Constellations","discovery-word-constellations"),
        Map.entry("Phrase Press","discovery-phrase-press"),
        Map.entry("String Orchard","discovery-string-orchard"),
        Map.entry("Color Mill","discovery-color-mill"),
        Map.entry("Tile Weaver","discovery-tile-weaver"),
        Map.entry("Signal Garden","discovery-signal-garden"),
        Map.entry("Echo Mirror","discovery-echo-mirror"),
        Map.entry("Tiny Compass","discovery-tiny-compass"),
        Map.entry("Domino Garden","discovery-domino-garden")
    );
    private static final Set<String> BUTTONS=Set.copyOf(List.of("Build only","Choose JDK","Build and run","Run last build","Open A","B","C","Add selected lens","Add lens","Split right","Split below","Open instrument","Open file","Open file...","Open file…","Sample","Samples","Refresh","Inspect","Connect","Choose Python...","Disconnect","Devices","Listen","Stop mic","Use mic clip","Capture to A","Capture to B","Match mic pitch","Mix mic + tones","Audition mic mix","Open WAV…","Save new WAV…","Apply from source","Restore","Scan devices","Record","Play ≤10 s","Analyze","Use sample","Clip A…","Clip B…","Crossfade","Audition result / 12%","Render next block","Rewind phase","Audition at 12%","Save WAV…","Add voice","Remove selected","Apply targets","Step","Reset offline phase","Start live / 60 s max","Apply volume","Stop","Audition 1 s","Parent A…","Parent B…","Soil / mask…","Breed","Flip bits","Save offspring…","Rewind original","Ingest","Draw randoms","Draw bits","Round trip","Inspect another root...","Add folder / file...","Add folder / file","Stop scan","Rescan","Forget source","Forget","Search","Search neighbors","Sample words","Compare","Run","Reset","Clear","Mutate","Cross","Release","Sibling","Clear pond","Start","Pause","Genome","Add random file","Open files","Folder…","Eat","Make sound","Start over","Autonomous","Sound","Hatch at exact byte…","Explore Genefall","Creature Management","Release into world","Recall inhabitant","Train here","Brush 1","Brush 8","Brush 32","Return to world","Back to inventory","Grow selected seed","Follow creature","Train creature","Replay best","Pause creature","Single step","Reset trial","Goal from view","Normal training","Fast training","Max training","Save champion","Load champion","World seed…","Random file","Random folder…","Maritime libraries…","Close world","Wake colony","Pause colony","Resume colony","Drain colony","Retry unfinished","Set parallelism","Compiler…","Conversations…","Apply authorized jobs","Settings","Original instruments…","Chirp","Pulse","Stereo tones","Pin sound","Feed text","Grow word field","Words from library","Stop playback","Optimize index","Text Repository","Grow passage words","Feed passage","Passage → parent A","Passage → parent B","Copy text","Open source"));
    private static final Set<String> OPS=Set.copyOf(List.of("builder-graph-fit","builder-graph-zoom","builder-graph-pan","builder-graph-move","builder-graphics-example","builder-layer","builder-afterglow","builder-replay-pause","builder-replay-step","builder-replay-scrub","builder-replay-capture","builder-replay-play","builder-replay-live","builder-fixture-save","builder-fixture-replay","builder-experiment-open","builder-experiment-invoke","builder-experiment-reset","builder-group","builder-ungroup","builder-module-inspect","builder-insert","builder-fragment-save","builder-folder-save","builder-folder-open","builder-rename","builder-select","builder-add","builder-delete","builder-undo","builder-redo","builder-properties","builder-new","builder-open","builder-save","builder-resize","builder-move","builder-wire","builder-unwire","builder-jdk","builder-inspect","builder-trace","builder-freeze","builder-diagnostic","builder-build","builder-run","builder-stop","material-shelf-publish","material-shelf-read","atlas-expedition","atlas-expedition-wander","atlas-expedition-folder","atlas-expedition-sample","atlas-expedition-hold","atlas-expedition-open","atlas-expedition-keep","atlas-cabinet-toggle","atlas-cabinet-load","atlas-cabinet-save","atlas-cabinet-keep","atlas-cabinet-keep-output","atlas-cabinet-open","atlas-cabinet-family","atlas-cabinet-export","atlas-cabinet-remove","atlas-prism","atlas-lab","atlas-prism-bit","atlas-prism-organ","atlas-sculpt-stroke","atlas-sculpt-undo","atlas-sculpt-redo","atlas-sculpt-clear","atlas-space-settings","atlas-history-mode","atlas-history-settings","atlas-output-inspect","atlas-view-settings","atlas-trail-clear","atlas-timing","atlas-discover","atlas-creature-sibling","atlas-creature-mutate","atlas-creature-feed","atlas-creature-cross","atlas-creature-material","atlas-mix","atlas-creature-poke","atlas-creature-alive","atlas-creature-audio","atlas-creature-sound","atlas-creature-inspect","atlas-creature-bit","atlas-creature-pose","atlas-creature-resume","atlas-fit","atlas-draw-mode","atlas-draw-stroke","atlas-feedback-step","atlas-feedback-run","atlas-feedback-reset","atlas-delay-route","atlas-parameters","atlas-layout-save","atlas-layout-restore","atlas-route","atlas-encoding","atlas-promote","atlas-export","atlas-offset","atlas-sweep","atlas-add","atlas-dock","atlas-close","atlas-pin","audition","bits","breed","centroid","close","compare","corpus-passage","corpus-search","corpus-words","describe","devices","embeddings","forget","hello","histogram","info","ingest","instances","join","load","mic-analyze","mic-devices","mic-info","mic-mix","mic-mix-play","mic-preview","mic-start","mic-stop","mic-use","models","monitor","mutate","open","passage","paths","peek","play","preview","progress","put","random","record","remove","render","replace","reset","reset-phase","rewind","root","roundtrip","sample","save","scan","search","set-root","shutdown","spectrum","start","stats","step","stop","tokens","transform","wavelets","words","pond-bite","pond-ingest","pond-predation","pond-call","pond-audio","pond-audio-queue","pond-drag","pond-pan","pond-zoom","pond-poke","pond-stir","pond-food","pond-bit-flip","pond-exact-offset","pond-hatch-file","pond-random-file","genefall-launch","genefall-seed","genefall-random-file","genefall-random-folder","genefall-libraries","genefall-plant","genefall-harvest","genefall-scatter","genefall-select","genefall-fly","genefall-pause","genefall-move","genefall-fruit","genefall-chunk","genefall-look","genefall-close","genefall-jump","genefall-sprint","genefall-recover","genefall-controls","genefall-inventory","genefall-management","genefall-brain-management","genefall-brain-edit","genefall-brain-add-block","genefall-brain-wire","genefall-ganglion-connect","genefall-ganglion-disconnect","genefall-brain-aura","genefall-body-evolution","genefall-body-evolved","genefall-evolution-history","genefall-random-creature","genefall-random-graph","genefall-genetic-graph","genefall-grow-graph","genefall-prune-graph","genefall-graph-size","genefall-inventory-back","genefall-menu","genefall-discard-world","genefall-tool","genefall-inventory-slot","genefall-preview-orbit","genefall-preview-drag","genefall-seed-crafting","genefall-seed-role","genefall-seed-craft","genefall-dig","genefall-deposit","genefall-material","genefall-brush","genefall-release-creature","genefall-recall-creature","genefall-train-here","genefall-inhabitant-recovery","genefall-sensitivity","genefall-grow","genefall-follow","genefall-train","genefall-replay","genefall-trial-pause","genefall-step","genefall-trial-reset","genefall-speed","genefall-goal","genefall-episode","genefall-save","genefall-load","ant-info","ant-start","ant-limit","ant-pause","ant-resume","ant-stop","ant-refresh","ant-archives","ant-background","ant-job","native-result","settings-open","settings-read","settings-save","ant-list","ant-read","ant-search","ant-actions","ant-verify","ant-inference","ant-batch","ant-tool-rejected","ant-repeat","ant-compiler-select","ant-compiler-choose","ant-compiler-discover","ant-retry","ganglion-launch","ganglion-action","maritime-age-launch","maritime-close-save","chatterbox-launch","overtone-launch","overtone-add","overtone-dock","overtone-close","overtone-source","overtone-workspace-save","overtone-workspace-restore","overtone-xy-axis","overtone-xy-history","overtone-harmonic-history","overtone-harmonic-contour","overtone-spectrogram-axis","overtone-spectrogram-history"));
    private static final Map<Window,Stats> windows=new IdentityHashMap<>();
    private static final ThreadLocal<Stats> context=new ThreadLocal<>();
    private static final ThreadLocal<Throwable> recordedFailure=new ThreadLocal<>();
    private static final ThreadLocal<Boolean> poll=ThreadLocal.withInitial(()->false);
    private static final long start=System.nanoTime();
    private static final ThreadPoolExecutor writer=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(128),r->{Thread t=new Thread(r,"usage-writer");t.setDaemon(true);return t;});
    private static Path file;
    private static volatile boolean enabled;
    private static boolean initialized,finished;
    private static int next,ticks;
    private static long last,bytes;
    private static javax.swing.Timer timer;
    private static AWTEventListener listener;
    private UsageTelemetry(){}
    private static long elapsed(){return Math.max(0,(System.nanoTime()-start)/1_000_000);}
    static String buttonId(String name){return name!=null&&BUTTONS.contains(name)?name:"other-button";}
    static String operationId(String name){return name!=null&&OPS.contains(name)?name:"other-operation";}
    public static boolean isInstrumentId(String id){return id!=null&&IDS.containsValue(id);}
    static String instrumentId(String name){return name==null?"unclassified":IDS.getOrDefault(name,"unclassified");}
    private static synchronized void init(){
        if(initialized)return;initialized=true;
        try{
            Path root=RepositoryRoot.find();
            if("0".equals(System.getenv("FORBANTEARNY_TELEMETRY"))||Files.exists(root.resolve(".telemetry-off")))return;
            Path dir=root.resolve("telemetry/sessions");Files.createDirectories(dir);
            String id=UUID.randomUUID().toString(),day=LocalDate.now(ZoneOffset.UTC).toString();
            file=dir.resolve(day+"-java-"+id+".jsonl");Files.createFile(file);enabled=true;
            writer.execute(() -> {
                Map<String, String> rev = TelemetryRevision.probe();
                emit(Map.of("event","session_start","schema",1,"session",id,"client","java","utc_day",day,"started_epoch_ms",System.currentTimeMillis()-elapsed(),"revision",rev.get("revision"),"dirty",rev.get("dirty")));
            });
            listener=UsageTelemetry::input;
            Toolkit.getDefaultToolkit().addAWTEventListener(listener,AWTEvent.MOUSE_EVENT_MASK|AWTEvent.MOUSE_MOTION_EVENT_MASK|AWTEvent.MOUSE_WHEEL_EVENT_MASK|AWTEvent.KEY_EVENT_MASK);
            last=System.nanoTime();
            timer=new javax.swing.Timer(1000,e->tick());timer.start();
            Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
                try{Window active=SwingUtilities.isEventDispatchThread()?KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow():null;
                    failure(get(active),"uncaught",false,ErrorDetails.java(error));}
                finally{if(previous!=null)previous.uncaughtException(thread,error);else error.printStackTrace(System.err);}
            });
            Runtime.getRuntime().addShutdownHook(new Thread(UsageTelemetry::finish,"usage-close"));
        }catch(Exception e){enabled=false;System.err.println("Usage telemetry unavailable.");}
    }
    private static void emit(Map<String,?> data){
        if(!enabled)return;
        String line=Json.write(data)+"\n";
        try{writer.execute(()->{
            if(!enabled)return;
            try{
                byte[] raw=line.getBytes(StandardCharsets.UTF_8);
                if(bytes+raw.length>2*1024*1024){
                    Files.writeString(file,"{\"event\":\"session_truncated\"}\n",StandardCharsets.UTF_8,StandardOpenOption.APPEND);
                    enabled=false;return;
                }
                Files.write(file,raw,StandardOpenOption.APPEND);bytes+=raw.length;
            }catch(IOException e){enabled=false;System.err.println("Usage telemetry write failed.");}
        });}catch(RejectedExecutionException e){enabled=false;}
    }
    public static synchronized void register(JFrame frame){
        init();if(!enabled||finished||windows.containsKey(frame))return;
        Stats s=new Stats(++next,instrumentId(frame.getTitle()));windows.put(frame,s);
        emit(Map.of("event","window_open","instrument",s.instrument,"window",s.id,"at_ms",elapsed()));
        attach(frame.getContentPane(),s);
        frame.addWindowListener(new WindowAdapter(){@Override public void windowClosed(WindowEvent e){closed(frame);}});
        if(timer!=null&&!timer.isRunning()){last=System.nanoTime();timer.start();}
    }
    private static void attach(Component c,Stats s){
        if(c instanceof AbstractButton b){
            String key=buttonId(b.getText());
            b.addActionListener(e->s.action(key));
        }
        if(c instanceof Container p)for(Component child:p.getComponents())attach(child,s);
    }
    private static synchronized Stats get(Window w){return windows.get(w);}
    private static void input(AWTEvent event){
        if(!(event.getSource() instanceof Component c))return;
        Stats s=get(c instanceof Window w?w:SwingUtilities.getWindowAncestor(c));if(s==null)return;
        String kind=null;
        if(event instanceof MouseEvent m){
            if(m.getID()==MouseEvent.MOUSE_PRESSED)kind="press";
            else if(m.getID()==MouseEvent.MOUSE_DRAGGED)kind="drag";
            else if(m.getID()==MouseEvent.MOUSE_WHEEL)kind="wheel";
        }else if(event instanceof KeyEvent k&&k.getID()==KeyEvent.KEY_PRESSED)kind="key";
        if(kind!=null)s.input(kind+":"+control(c));
    }
    private static String control(Component c){
        for(Component p=c;p!=null&&!(p instanceof Window);p=p.getParent()){
            if(p instanceof JSpinner)return "spinner";if(p instanceof JComboBox)return "choice";
            if(p instanceof JSlider)return "slider";if(p instanceof JCheckBox||p instanceof JRadioButton)return "toggle";
            if(p instanceof AbstractButton)return "button";if(p instanceof JTable)return "table";
            if(p instanceof JList)return "list";if(p instanceof JTextComponent)return "text-control";
            if(p instanceof JTabbedPane)return "tab";if(p instanceof JScrollBar)return "scroll";
        }return "canvas";
    }
    private static synchronized void tick(){
        long now=System.nanoTime(),ms=Math.max(0,Math.min(2000,(now-last)/1_000_000));last=now;
        windows.forEach((w,s)->s.time(w.isShowing()||s.nativeFocused,w.isFocused()||s.nativeFocused,now,ms));
        if(++ticks%10==0){windows.values().forEach(UsageTelemetry::flush);flushGlobalFailures();}
    }
    private static void flush(Stats s){
        Map<String,Object> r=s.drain();if(r!=null){r.put("event","window_interval");r.put("at_ms",elapsed());emit(r);}
        for(Map<String,Object> e:s.drainFailures())emit(e);
    }
    private static synchronized void closed(Window w){
        Stats s=windows.remove(w);if(s==null)return;s.closed=true;flush(s);
        emit(Map.of("event","window_close","instrument",s.instrument,"window",s.id,"at_ms",elapsed()));
        if(windows.isEmpty()&&timer!=null)timer.stop();
    }
    private static synchronized void finish(){
        if(file==null||finished)return;finished=true;
        windows.values().forEach(UsageTelemetry::flush);
        flushGlobalFailures();
        emit(Map.of("event","session_end","at_ms",elapsed(),"open_windows",windows.size()));
        writer.shutdown();
        try{writer.awaitTermination(3,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
    public static <T> T job(JFrame frame,String label,Callable<T> task)throws Exception{
        Stats s=get(frame);Stats prior=context.get();boolean priorPoll=poll.get();
        context.set(s);recordedFailure.remove();poll.set(Set.of("Reading microphone...","Reading live meter...","Reading scan progress...","Reading ant activity...").contains(label));
        try{return task.call();}catch(Exception e){
            if(s!=null)s.error();
            if(recordedFailure.get()!=e)failure(s,"job",poll.get(),ErrorDetails.java(e));
            throw e;
        }finally{recordedFailure.remove();context.set(prior);poll.set(priorPoll);}
    }
    public static void operation(String name,boolean ok,long ms){
        Stats s=context.get();if(s!=null)s.operation((poll.get()?"background:":"ordinary:")+operationId(name),ok,ms);
    }
    public static void nativeOperation(JFrame frame,String name,boolean background,boolean ok,long ms){
        Stats s=get(frame);if(s!=null){
            s.operation((background?"background:":"ordinary:")+operationId(name),ok,ms);
            if(!ok)failure(s,name,background,ErrorDetails.java(null));
        }
    }
    private static final Set<String> FAILURE_STAGES=Set.of("job","ui-result","uncaught","usage-history","file-read","mic-stream","tone-stream","corpus-scan","pond-drop");
    private static final Stats global=new Stats(0,"unclassified");
    private static String failureOp(String name){return name!=null&&FAILURE_STAGES.contains(name)?name:operationId(name);}
    private static void failure(Stats s,String operation,boolean background,Map<String,Object> diagnostic){
        if(!enabled)return;
        if(s==null)s=global;
        Map<String,Object> record=new LinkedHashMap<>(diagnostic);
        record.put("operation",failureOp(operation));record.put("background",background);
        // Immediately emit first sighting of each fingerprint; repeated errors
        // are accumulated and flushed with the next interval.
        Map<String,Object> first=s.failure(record);
        if(first!=null)emit(first);
    }
    public static void requestFailure(String operation,Throwable error){
        recordedFailure.set(error);failure(context.get(),operation,poll.get(),ErrorDetails.java(error));
    }
    public static void reportPythonFailure(JFrame frame,String operation,Object diagnostic){
        failure(get(frame),operation,true,ErrorDetails.python(diagnostic));
    }
    public static void asyncFailure(String operation,Object diagnostic){
        failure(context.get(),operation,true,ErrorDetails.python(diagnostic));
    }
    public static void reportBackgroundFailure(JFrame frame,String operation,Throwable error){
        failure(get(frame),operation,true,ErrorDetails.java(error));
    }
    public static void reportFailure(JFrame frame,String operation,Throwable error){
        failure(get(frame),operation,false,ErrorDetails.java(error));
    }
    private static void flushGlobalFailures(){
        for(Map<String,Object> e:global.drainFailures())emit(e);
    }
    public static void nativeFocus(JFrame frame,boolean focused){Stats s=get(frame);if(s!=null)s.nativeFocused=focused;}
    public static void nativeInput(JFrame frame){Stats s=get(frame);if(s!=null)s.input("native:canvas");}
    static final class Stats{
        final int id;final String instrument;
        long shown,focused,active,lastInput=-1,errors;
        volatile boolean closed,nativeFocused;
        final Map<String,Long> inputs=new TreeMap<>(),actions=new TreeMap<>();
        final Map<String,long[]> ops=new TreeMap<>();
        Stats(int id,String instrument){this.id=id;this.instrument=instrument;}
        synchronized void input(String key){if(!closed){lastInput=System.nanoTime();inputs.merge(key,1L,Long::sum);}}
        synchronized void action(String key){if(!closed)actions.merge(key,1L,Long::sum);}
        synchronized void error(){if(!closed)errors++;}
        synchronized void time(boolean visible,boolean focus,long now,long ms){
            if(visible)shown+=ms;
            if(visible&&focus){focused+=ms;if(lastInput>=0&&now-lastInput<=30_000_000_000L)active+=ms;}
        }
        synchronized void operation(String name,boolean ok,long ms){
            if(closed)return;long[] a=ops.computeIfAbsent(name,k->new long[3]);a[0]++;if(!ok)a[1]++;a[2]+=Math.max(0,ms);
        }
        final Map<String,Map<String,Object>> failures=new LinkedHashMap<>();
        final Map<String,Long> repeated=new LinkedHashMap<>();
        synchronized Map<String,Object> failure(Map<String,Object> detail){
            String key=Json.write(detail);
            if(failures.containsKey(key)){repeated.merge(key,1L,Long::sum);return null;}
            if(failures.size()>=128){
                key="overflow";
                if(failures.containsKey(key)){repeated.merge(key,1L,Long::sum);return null;}
                detail=Map.of("language","unknown","type","other-error","frames",List.of(),"operation","other-operation","background",false);
            }
            failures.put(key,detail);
            return errorRecord(detail,1);
        }
        private Map<String,Object> errorRecord(Map<String,Object> detail,long count){
            Map<String,Object> r=new LinkedHashMap<>(detail);
            r.put("event","error");r.put("window",id);r.put("instrument",instrument);r.put("count",count);r.put("at_ms",elapsed());return r;
        }
        synchronized List<Map<String,Object>> drainFailures(){
            List<Map<String,Object>> out=new ArrayList<>();
            repeated.forEach((k,n)->out.add(errorRecord(failures.get(k),n)));
            repeated.clear();return out;
        }
        synchronized Map<String,Object> drain(){
            if(shown==0&&focused==0&&active==0&&errors==0&&inputs.isEmpty()&&actions.isEmpty()&&ops.isEmpty())return null;
            Map<String,Object> r=new LinkedHashMap<>();
            r.put("window",id);r.put("instrument",instrument);r.put("shown_ms",shown);r.put("focused_ms",focused);r.put("active_ms",active);
            r.put("input_counts",new TreeMap<>(inputs));r.put("action_counts",new TreeMap<>(actions));r.put("job_errors",errors);
            Map<String,Object> o=new TreeMap<>();
            ops.forEach((k,v)->o.put(k,Map.of("calls",v[0],"failures",v[1],"duration_ms",v[2])));
            r.put("operations",o);
            shown=focused=active=errors=0;inputs.clear();actions.clear();ops.clear();return r;
        }
    }
}
