package toys;

import capabilities.Genefall;
import shared.Theme;
import shared.UsageTelemetry;
import shared.PythonWorker;
import javax.swing.*;
import javax.tools.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

/** Native renderer is compiled only on launch against the user's existing Maritime Age jars.
 * The ordinary Playground Java module remains dependency-free. */
public final class GenefallPlayground{
    final JFrame frame=new JFrame("Genefall");
    final JLabel status=Theme.caption(""),help=Theme.caption("WASD move · mouse look · F plant · H harvest · G scatter · Q/E select seed · Esc close");
    final AtomicBoolean stop=new AtomicBoolean();
    static final AtomicBoolean runtimeBusy=new AtomicBoolean();
    static URLClassLoader nativeLoader;
    static Path nativeLibraryPath;
    static Class<?> nativeGame;
    byte[] seed=Genefall.starter();
    Path libraries;boolean running,closed;
    public interface Events {void event(String id,boolean background,boolean ok,long millis);}
    public static void main(String[] args){SwingUtilities.invokeLater(GenefallPlayground::show);}
    public static void show(){Theme.install();new GenefallPlayground().build();}
    void event(String id,boolean bg,boolean ok,long ms){if(id.equals("native-focus")){UsageTelemetry.nativeFocus(frame,ok);return;}if(!bg)UsageTelemetry.nativeInput(frame);UsageTelemetry.nativeOperation(frame,id,bg,ok,ms);}
    void build(){
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel content=new JPanel(new BorderLayout(8,8));JPanel tools=Theme.row();
        tools.add(Theme.action("Explore Genefall",this::launch));tools.add(Theme.action("World seed…",this::chooseSeed));
        tools.add(Theme.action("Maritime libraries…",this::chooseLibs));tools.add(Theme.action("Close world",()->stop.set(true)));
        content.add(tools,BorderLayout.NORTH);JPanel panel=Theme.card();panel.add(help,BorderLayout.NORTH);
        JTextArea info=new JTextArea("A living world, beginning with one Keflex.\n\nHarvest fallen fruit to collect new genetic material. Plant it anywhere dry. New regions inherit from the growing gene pool.\n\nUses your existing Maritime Age LWJGL/JOML runtime. No downloads. This first world is session-only.");
        info.setEditable(false);info.setLineWrap(true);info.setWrapStyleWord(true);panel.add(info,BorderLayout.CENTER);content.add(panel,BorderLayout.CENTER);content.add(status,BorderLayout.SOUTH);
        frame.setContentPane(content);Theme.frame(frame,"Genefall","First playable · Maritime Age engine extraction");
        frame.setSize(790,350);frame.setLocationByPlatform(true);
        frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){closed=true;stop.set(true);}});
        frame.setVisible(true);
        SwingUtilities.invokeLater(this::launch);
    }
    void chooseSeed(){
        if(running){status.setText("Close the current world first.");return;}
        JFileChooser c=new JFileChooser();if(c.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return;Path p=c.getSelectedFile().toPath();
        running=true;new SwingWorker<byte[],Void>(){
            protected byte[] doInBackground()throws Exception{return Genefall.seed(p);}
            protected void done(){running=false;if(closed)return;try{seed=get();status.setText("World seed loaded. Explore Genefall to begin.");event("genefall-seed",false,true,0);}
                catch(Exception ex){status.setText("Could not load seed.");event("genefall-seed",false,false,0);UsageTelemetry.reportFailure(frame,"genefall-seed",ex);}}
        }.execute();
    }
    static boolean valid(Path p){
        if(p==null||!Files.isDirectory(p))return false;
        try(var entries=Files.list(p)){var names=entries.map(q->q.getFileName().toString()).toList();
            return names.stream().anyMatch(n->n.startsWith("lwjgl-glfw")&&n.endsWith(".jar")&&!n.contains("sources")&&!n.contains("javadoc")&&!n.contains("natives"))
                &&names.stream().anyMatch(n->n.startsWith("joml-")&&n.endsWith(".jar")&&!n.contains("sources")&&!n.contains("javadoc"));}
        catch(IOException e){return false;}
    }
    void chooseLibs(){
        if(running){status.setText("Close the current world first.");return;}
        JFileChooser c=new JFileChooser();c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(c.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION){Path p=c.getSelectedFile().toPath();if(valid(p.resolve("lib")))p=p.resolve("lib");
            if(valid(p)){libraries=p;status.setText("Maritime runtime selected. Explore Genefall.");event("genefall-libraries",false,true,0);}else{status.setText("Select MaritimeAge or its lib folder.");event("genefall-libraries",false,false,0);}}
    }
    Path discover(Path root){
        if(valid(libraries))return libraries;
        for(Path p:List.of(root.resolveSibling("MaritimeAge").resolve("lib"),root.resolveSibling("Maritime Age").resolve("lib"),root.resolve("lib")))if(valid(p))return p;
        return null;
    }
    void launch(){
        if(running||closed)return;
        try{
            Path root=PythonWorker.projectRoot(),lib=discover(root);
            if(lib==null){status.setText("Maritime Age libraries not found. Choose Maritime libraries…");return;}
            if(!runtimeBusy.compareAndSet(false,true)){status.setText("Another Genefall world is open. Close it first.");return;}
            libraries=lib;running=true;stop.set(false);status.setText("Preparing existing Maritime Age graphics runtime…");
            byte[] data=seed.clone();long start=System.nanoTime();
            Thread thread=new Thread(()->{
                try{
                    Class<?> game=loadNative(root,lib);
                    Thread.currentThread().setContextClassLoader(nativeLoader);
                    if(stop.get())return;
                    event("genefall-launch",false,true,(System.nanoTime()-start)/1_000_000);
                    game.getMethod("run",byte[].class,BooleanSupplier.class,Consumer.class,Events.class).invoke(null,data,(BooleanSupplier)stop::get,
                        (Consumer<String>)message->SwingUtilities.invokeLater(()->{if(!closed)status.setText(message);}), (Events)this::event);
                }catch(Throwable e){Throwable cause=e instanceof java.lang.reflect.InvocationTargetException&&e.getCause()!=null?e.getCause():e;
                    event("genefall-launch",false,false,0);UsageTelemetry.reportFailure(frame,"genefall-launch",cause);
                    SwingUtilities.invokeLater(()->{if(!closed)status.setText("Genefall failed: "+cause.getMessage());});cause.printStackTrace();}
                finally{UsageTelemetry.nativeFocus(frame,false);Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
                    runtimeBusy.set(false);SwingUtilities.invokeLater(()->running=false);}
            },"genefall-native");thread.setDaemon(false);thread.start();
        }catch(Exception e){if(running)runtimeBusy.set(false);running=false;status.setText("Cannot locate project: "+e.getMessage());event("genefall-launch",false,false,0);}
    }
    // LWJGL native libraries are scoped to their loader. Reuse it for every
    // subsequent world in this JVM rather than reloading native DLLs.
    static synchronized Class<?> loadNative(Path root,Path lib)throws Exception{
        lib=lib.toRealPath();
        if(nativeGame!=null){
            if(!lib.equals(nativeLibraryPath))throw new IOException("Restart Playground to change the Maritime runtime");
            return nativeGame;
        }
        JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();
        if(compiler==null)throw new IOException("Run with a JDK, not a JRE");
        Path source=root.resolve("java/genefall-native"),temp=Files.createTempDirectory("genefall-classes-");
        ArrayList<Path> jars=new ArrayList<>();
        try(var stream=Files.list(lib)){stream.filter(q->{String n=q.getFileName().toString();return n.endsWith(".jar")&&!n.contains("-sources")&&!n.contains("-javadoc");}).sorted().forEach(jars::add);}
        ArrayList<String> args=new ArrayList<>(List.of("--release","17","-classpath",System.getProperty("java.class.path")+File.pathSeparator+String.join(File.pathSeparator,jars.stream().map(Path::toString).toList()),"-d",temp.toString()));
        try(var files=Files.list(source)){files.filter(q->q.toString().endsWith(".java")).sorted().forEach(q->args.add(q.toString()));}
        int result=compiler.run(null,System.out,System.err,args.toArray(String[]::new));
        try(var paths=Files.walk(temp)){paths.sorted(Comparator.comparingInt(Path::getNameCount)).forEach(q->q.toFile().deleteOnExit());}
        if(result!=0)throw new IOException("Native renderer compilation failed; see IDEA console");
        ArrayList<URL> urls=new ArrayList<>();urls.add(temp.toUri().toURL());for(Path jar:jars)urls.add(jar.toUri().toURL());
        URLClassLoader loader=new URLClassLoader(urls.toArray(URL[]::new),GenefallPlayground.class.getClassLoader());
        try{
            Class<?> game=Class.forName("genefallnative.GenefallNative",false,loader);
            nativeLoader=loader;nativeLibraryPath=lib;nativeGame=game;return game;
        }catch(Exception e){loader.close();throw e;}
    }

}
