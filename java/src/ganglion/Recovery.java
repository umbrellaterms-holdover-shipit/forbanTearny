package ganglion;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Latest layout is independent of the slower, best-effort weight checkpoint. */
final class Recovery {
    final Path directory,layout,weights;
    Recovery(Path directory){this.directory=directory;layout=directory.resolve("last-layout.ganglion");weights=directory.resolve("last-weights.ganglion");}
    static Recovery local(){return new Recovery(Path.of(System.getProperty("user.home"),".ganglion","recovery"));}
    boolean available(){return Files.isRegularFile(layout);}
    void saveLayout(Properties properties,List<Engine.Node> nodes)throws Exception{
        Files.createDirectories(directory);GraphArchive.saveLayout(layout,properties,nodes);
    }
    GraphArchive.Saved checkpoint(Properties properties,List<Engine.Node> nodes,Engine.Worker worker,Set<String> initialized)throws Exception{
        Files.createDirectories(directory);return GraphArchive.save(weights,properties,nodes,worker,initialized);
    }
    GraphArchive.Saved checkpoint(Properties properties,List<Engine.Node> nodes,Engine engine)throws Exception{
        Files.createDirectories(directory);return GraphArchive.save(weights,properties,nodes,engine);
    }
    static Properties structure(Properties p){
        Properties copy=new Properties();
        for(String key:p.stringPropertyNames()){
            if(key.startsWith("view.")||key.equals("selected.index")||key.equals("format")||key.equals("checkpointMode")||key.endsWith(".weightKey")||key.matches("\\d+\\.[xy]"))continue;
            copy.setProperty(key,p.getProperty(key));
        }
        return copy;
    }
    static boolean compatible(Properties layout,Properties checkpoint){return structure(layout).equals(structure(checkpoint));}
    record Saved(Properties graph,Path weightSource,String notice){}
    Saved read()throws IOException{
        Properties graph=GraphArchive.readGraph(layout);
        if(Files.isRegularFile(weights)){
            try{
                Properties previous=GraphArchive.readGraph(weights);
                if(compatible(graph,previous)){
                    boolean found=false;
                    for(String key:previous.stringPropertyNames())if(key.endsWith(".weightKey")){graph.setProperty(key,previous.getProperty(key));found=true;}
                    if(found)return new Saved(graph,weights,"Restored compatible autosaved weights.");
                    return new Saved(graph,null,"Layout recovered; no initialized weights were checkpointed.");
                }
                return new Saved(graph,null,"Layout recovered; the last weight checkpoint belongs to a different graph configuration.");
            }catch(IOException|RuntimeException ex){return new Saved(graph,null,"Layout recovered; the weight checkpoint could not be read: "+ex.getMessage());}
        }
        return new Saved(graph,null,"Layout recovered; no weight checkpoint is available.");
    }
}
