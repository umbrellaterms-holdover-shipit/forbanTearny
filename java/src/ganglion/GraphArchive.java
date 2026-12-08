package ganglion;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

final class GraphArchive {
    static final String GRAPH="graph.properties";
    static final long MAX_WEIGHTS=32L*1024*1024;
    static String pathArg(Path p){return Base64.getEncoder().encodeToString(p.toAbsolutePath().toString().getBytes(StandardCharsets.UTF_8));}
    static void removeTree(Path dir)throws IOException{
        try(var files=Files.walk(dir)){for(Path path:files.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}
    }
    static boolean neural(Engine.Node n){return Set.of("Dense","Conv1D","GRU").contains(n.kind());}
    static boolean compatible(Engine.Node n,String key){
        String[] fields=key.split(",",-1);
        return fields.length==4&&n.kind().equals(fields[0])&&Integer.toString(n.units()).equals(fields[1])&&(n.kind().equals("GRU")?n.activation():"linear").equals(fields[2]);
    }
    record Saved(int weights,int uninitialized){}
    static Properties layoutProperties(Properties graph){
        Properties copy=new Properties();copy.putAll(graph);
        copy.keySet().removeIf(k->k.toString().endsWith(".weightKey")||k.toString().endsWith(".surfaceWeights")||k.toString().endsWith(".surfaceChannels"));
        copy.setProperty("checkpointMode","layout-only");return copy;
    }
    static Saved saveLayout(Path target,Properties graph,List<Engine.Node> nodes)throws Exception{
        return save(target,layoutProperties(graph),nodes,null,Set.of());
    }
    static Path rescueLayout(Path target,Properties graph,List<Engine.Node> nodes)throws Exception{
        String name=target.getFileName().toString();
        if(name.toLowerCase(Locale.ROOT).endsWith(".ganglion"))name=name.substring(0,name.length()-9);
        Path recovery=Files.createTempFile(target.toAbsolutePath().getParent(),name+"-layout-",".ganglion");
        try{saveLayout(recovery,graph,nodes);return recovery;}
        catch(Exception ex){Files.deleteIfExists(recovery);throw ex;}
    }
    static String explanation(Throwable error){
        Throwable cause=error;while(cause.getCause()!=null&&cause.getCause()!=cause)cause=cause.getCause();
        String message=Objects.toString(cause.getMessage(),cause.toString());
        return message.contains("unknown request")?"The running Python worker does not support weight checkpoints. Pull forbanTearny and restart Ganglion after saving your layout.":message;
    }
    static Saved save(Path target,Properties graph,List<Engine.Node> nodes,Engine engine)throws Exception{
        Engine.Worker worker=engine.localLayers.values().stream().allMatch(l->l.kind.equals("Conv2D"))?engine.worker:engine.ensureWorker();
        return save(target,graph,nodes,worker,engine.pythonNodes,engine.localLayers);
    }
    static Saved save(Path target,Properties graph,List<Engine.Node> nodes,Engine.Worker worker,Set<String> previouslyEvaluated)throws Exception{
        return save(target,graph,nodes,worker,previouslyEvaluated,Map.of());
    }
    static Saved save(Path target,Properties graph,List<Engine.Node> nodes,Engine.Worker worker,Set<String> previouslyEvaluated,Map<String,LinearLayer> localLayers)throws Exception{
        graph=(Properties)graph.clone();graph.keySet().removeIf(k->k.toString().endsWith(".weightKey")||k.toString().endsWith(".surfaceWeights")||k.toString().endsWith(".surfaceChannels"));
        Path parent=target.toAbsolutePath().getParent(),dir=Files.createTempDirectory("ganglion-checkpoint"),temp=null;
        int weights=0,missing=0;
        try{
            temp=Files.createTempFile(parent,"ganglion-",".tmp");
            try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(temp))){
                for(int i=0;i<nodes.size();i++){
                    Engine.Node n=nodes.get(i);if(n.kind().equals("Conv2D")){LinearLayer s=localLayers.get(n.id());if(s!=null&&s.units==n.units()){graph.setProperty(i+".surfaceWeights",Base64.getEncoder().encodeToString(Engine.bytes(s.weights)));graph.setProperty(i+".surfaceChannels",Integer.toString(s.channels));weights++;}else missing++;continue;}if(!neural(n))continue;
                    LinearLayer local=localLayers.get(n.id());if(local!=null&&!compatible(n,local.key()))local=null;
                    if(worker==null||!worker.alive()){
                        if(local!=null||previouslyEvaluated.contains(n.id()))throw new IOException("Python worker stopped; cannot save learned weights for "+n.kind());
                        missing++;continue;
                    }
                    Path layer=dir.resolve(i+".weights.h5");
                    String key;
                    try{
                        if(local!=null){
                            Path raw=dir.resolve(i+".raw");local.write(raw);
                            worker.request("IMPORT_LINEAR\t"+n.id()+"\t"+local.key()+"\t"+pathArg(raw));Files.delete(raw);
                        }
                        key=worker.request("SAVE_LAYER\t"+n.id()+"\t"+pathArg(layer));
                    }catch(Exception ex){throw new IOException("Cannot checkpoint "+n.kind()+" ("+n.id()+"): "+ex.getMessage(),ex);}
                    finally{if(local!=null&&worker.alive())try{worker.request("DROP\t"+n.id());}catch(Exception ignored){}}
                    if(key.equals("NONE")||!compatible(n,key)){missing++;Files.deleteIfExists(layer);continue;}
                    if(!Files.isRegularFile(layer)||Files.size(layer)>MAX_WEIGHTS)throw new IOException("Invalid Keras weight file");
                    graph.setProperty(i+".weightKey",key);
                    zip.putNextEntry(new ZipEntry("weights/"+i+".weights.h5"));
                    Files.copy(layer,zip);zip.closeEntry();Files.delete(layer);weights++;
                }
                graph.setProperty("format","ganglion-1");
                zip.putNextEntry(new ZipEntry(GRAPH));graph.store(zip,"Ganglion graph and Keras checkpoints");zip.closeEntry();
            }
            try{Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
            return new Saved(weights,missing);
        }finally{if(temp!=null)Files.deleteIfExists(temp);removeTree(dir);}
    }
    static boolean zipped(Path path)throws IOException{
        try(InputStream in=Files.newInputStream(path)){return in.read()=='P'&&in.read()=='K';}
    }
    static Properties readGraph(Path path)throws IOException{
        Properties props=new Properties();
        if(zipped(path)){
            try(ZipFile zip=new ZipFile(path.toFile())){
                ZipEntry entry=zip.getEntry(GRAPH);if(entry==null||entry.getSize()<0||entry.getSize()>4*1024*1024)throw new IOException("Invalid graph manifest");
                try(InputStream in=zip.getInputStream(entry)){byte[] data=in.readNBytes(4*1024*1024+1);if(data.length>4*1024*1024)throw new IOException("Oversized graph");props.load(new ByteArrayInputStream(data));}
            }
            if(!"ganglion-1".equals(props.getProperty("format")))throw new IOException("Unsupported project format");
        }else{
            if(Files.size(path)>4*1024*1024)throw new IOException("Graph manifest too large");
            try(InputStream in=Files.newInputStream(path)){props.load(in);}
        }
        return props;
    }
    static Map<String,LinearLayer> restoreSurfaces(Properties graph,List<Engine.Node> nodes)throws IOException{Map<String,LinearLayer> out=new HashMap<>();for(int i=0;i<nodes.size();i++){String data=graph.getProperty(i+".surfaceWeights");if(data==null)continue;Engine.Node n=nodes.get(i);if(!n.kind().equals("Conv2D")||data.length()>20000)throw new IOException("Invalid surface checkpoint");try{int channels=Integer.parseInt(graph.getProperty(i+".surfaceChannels","1"));SurfaceArt.Config c=SurfaceArt.config(n);if(channels<1||channels>16)throw new IOException("Invalid surface channels");c.validate(n.units(),channels);LinearLayer.Spec spec=new LinearLayer.Spec("Conv2D",channels,n.units(),c.width()*c.height(),new int[]{c.height(),c.width(),n.units()});out.put(n.id(),new LinearLayer(spec,Engine.floats(Base64.getDecoder().decode(data))));}catch(IllegalArgumentException e){throw new IOException("Invalid surface checkpoint",e);}}return out;}
    static Engine.Worker restore(Path path,Properties graph,List<Engine.Node> nodes,String root,String python)throws Exception{
        boolean hasWeights=false;for(int i=0;i<nodes.size();i++)if(graph.containsKey(i+".weightKey")){hasWeights=true;break;}
        if(!hasWeights)return null;
        if(!zipped(path))throw new IOException("Missing project weight archive");
        Path dir=Files.createTempDirectory("ganglion-restore");Engine.Worker candidate=null;
        try(ZipFile zip=new ZipFile(path.toFile())){
            candidate=new Engine.Worker(root,python);
            for(int i=0;i<nodes.size();i++){
                String key=graph.getProperty(i+".weightKey");if(key==null)continue;
                Engine.Node n=nodes.get(i);if(!neural(n)||!compatible(n,key))throw new IOException("Incompatible checkpoint for "+n.kind());
                ZipEntry entry=zip.getEntry("weights/"+i+".weights.h5");
                if(entry==null||entry.getSize()<1||entry.getSize()>MAX_WEIGHTS)throw new IOException("Missing or oversized checkpoint "+i);
                Path layer=dir.resolve(i+".weights.h5");
                try(InputStream in=zip.getInputStream(entry);OutputStream out=Files.newOutputStream(layer)){
                    byte[] buf=new byte[65536];long count=0;for(int size;(size=in.read(buf))!=-1;){count+=size;if(count>MAX_WEIGHTS)throw new IOException("Oversized checkpoint");out.write(buf,0,size);}
                }
                candidate.request("LOAD_LAYER\t"+n.id()+"\t"+key+"\t"+pathArg(layer));
                Files.delete(layer);
            }
            Engine.Worker result=candidate;candidate=null;return result;
        }finally{if(candidate!=null)candidate.close();removeTree(dir);}
    }
}
