package ganglion;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Bounded edit history. Layout edits do not rewind learning. Structural edits
 * checkpoint weights on the engine thread before the old graph is replaced. */
final class GraphHistory {
    static final int LIMIT=24;
    static final long BUDGET=96L*1024*1024;
    record Python(String id,String key,Path file){}
    record Model(Map<String,LinearLayer> local,List<Python> python,Path dir,long bytes) implements AutoCloseable {
        public void close(){if(dir!=null)try{GraphArchive.removeTree(dir);}catch(IOException ignored){}}
    }
    record Entry(List<Engine.Node> nodes,Set<ConnectionEdits.Cable> locks,Model model) implements AutoCloseable {
        long bytes(){return model==null?0:model.bytes();}
        public void close(){if(model!=null)model.close();}
    }
    final Deque<Entry> entries=new ArrayDeque<>();
    long bytes;
    static boolean layoutOnly(List<Engine.Node> a,List<Engine.Node> b){
        if(a.size()!=b.size())return false;
        for(int i=0;i<a.size();i++){
            Engine.Node x=a.get(i),y=b.get(i);
            if(!x.move(y.x(),y.y()).resize(y.width(),y.height()).equals(y))return false;
        }
        return true;
    }
    static Model capture(Engine engine)throws Exception{
        Map<String,LinearLayer> local=new HashMap<>();
        List<Python> python=new ArrayList<>();
        Path dir=null;long bytes=0;
        Set<String> live=GraphFixer.index(engine.graph).keySet();
        try{
            for(var entry:engine.localLayers.entrySet()){
                if(!live.contains(entry.getKey()))continue;
                LinearLayer l=entry.getValue();
                bytes+=4L*l.weights.length;
                if(bytes>BUDGET)throw new IOException("Graph exceeds the undo weight budget");
                int[] shape=l.kind.equals("Conv2D")?new int[]{1,1,l.units}:new int[]{l.units};
                local.put(entry.getKey(),new LinearLayer(new LinearLayer.Spec(l.kind,l.channels,l.units,1,shape),l.weights.clone()));
            }
            for(String id:engine.pythonNodes){
                if(!live.contains(id)||local.containsKey(id))continue;
                if(engine.worker==null||!engine.worker.alive())throw new IOException("Cannot preserve Python weights: worker is unavailable");
                if(dir==null)dir=Files.createTempDirectory("ganglion-undo-");
                Path file=dir.resolve(python.size()+".weights.h5");
                String key=engine.worker.request("SAVE_LAYER\t"+id+"\t"+GraphArchive.pathArg(file));
                if(key.equals("NONE"))throw new IOException("Cannot preserve missing weights for "+id);
                bytes+=Files.size(file);
                if(bytes>BUDGET)throw new IOException("Graph exceeds the undo weight budget");
                python.add(new Python(id,key,file));
            }
            return new Model(Map.copyOf(local),List.copyOf(python),dir,bytes);
        }catch(Exception ex){if(dir!=null)GraphArchive.removeTree(dir);throw ex;}
    }
    static void restore(Engine engine,Model model)throws Exception{
        if(model==null)return;
        Engine.Worker candidate=null;
        try{
            if(!model.python().isEmpty()){
                candidate=new Engine.Worker(engine.root,engine.python);
                for(Python p:model.python())candidate.request("LOAD_LAYER\t"+p.id()+"\t"+p.key()+"\t"+GraphArchive.pathArg(p.file()));
            }
        }catch(Exception ex){if(candidate!=null)candidate.close();throw ex;}
        if(engine.worker!=null)engine.worker.close();
        engine.worker=candidate;engine.pythonNodes.clear();
        for(Python p:model.python())engine.pythonNodes.add(p.id());
        engine.localLayers.clear();engine.localLayers.putAll(model.local());
        engine.learningStats.clear();engine.learningPolicies.clear();
        engine.delayMemory.clear();engine.repeatMemory.clear();engine.activityMixers.clear();
        engine.frame=new Engine.Frame(Map.of(),Map.of(),Map.of(),0,engine.ticks);
        engine.publishedStamps=Map.of();
    }
    void push(Entry e){
        entries.addLast(e);bytes+=e.bytes();
        while(entries.size()>LIMIT||bytes>BUDGET){Entry old=entries.removeFirst();bytes-=old.bytes();old.close();}
    }
    Entry peek(){return entries.peekLast();}
    void pop(){Entry e=entries.removeLast();bytes-=e.bytes();e.close();}
    void clear(){while(!entries.isEmpty())pop();}
}
