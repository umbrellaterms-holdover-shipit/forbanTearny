package chatterbox;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.io.*;
import java.util.*;
import static chatterbox.Json.*;

/** Derived per-document graph data. Re-read only changed Markdown files. */
final class GraphCache {
    /**
     * One graph cache per open vault. Both graph views consume the same immutable
     * data and adjacency index. Nothing is scanned or parsed on a warm hit.
     */
    static final class Session {
        private final Map<String,Entry> entries=new TreeMap<>();
        private Result result;
        private DiscoveryNeighborhood.Index neighborhood;
        private long revision=-1;
        private Map<String,String> aliases=Map.of();
        private boolean initialized;
        private DocumentGraph.Layout layout;
        private String aliasStamp="";
        private Map<String,String> loadedAliases=Map.of();
        private Map<String,Entry> pendingWrite;
        private boolean writing;
        private Map<String,String> readAliases(Vault vault)throws IOException{
            Path file=WikipediaLinks.aliasesFile(vault.root);
            String stamp;
            try{var attrs=Files.readAttributes(file,BasicFileAttributes.class);stamp=attrs.size()+"|"+attrs.lastModifiedTime()+"|"+Objects.toString(attrs.fileKey(),"");}
            catch(NoSuchFileException ex){stamp="missing";}
            if(!stamp.equals(aliasStamp)){loadedAliases=WikipediaLinks.aliases(vault.root);aliasStamp=stamp;}
            return loadedAliases;
        }
        synchronized Result refresh(Vault vault)throws IOException{
            long nextRevision=vault.revision();
            // Alias updates can arrive after the article note itself has been indexed.
            var nextAliases=readAliases(vault);
            if(result!=null&&revision==nextRevision&&aliases.equals(nextAliases))return result;
            var input=vault.graphInput();
            if(!initialized){entries.putAll(load(vault.meta.resolve("graph-shared-cache.json")));if(entries.isEmpty())entries.putAll(load(vault.meta.resolve("graph-cache.json")));initialized=true;}
            var next=new TreeMap<String,Entry>();int reused=0,parsed=0;
            for(var row:input.texts().entrySet()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                String id=row.getKey(),raw=row.getValue();
                // Content fingerprints are computed when the vault publishes changed records, not on graph opens.
                String stamp="content:"+input.fingerprints().get(id);Entry prior=entries.get(id);
                if(prior!=null&&prior.modified().equals(stamp)){next.put(id,prior);reused++;}
                else if(prior!=null&&legacyMatch(prior,input.stamps().get(id))){next.put(id,new Entry(raw.length(),stamp,prior.parsed()));reused++;}
                else{next.put(id,new Entry(raw.length(),stamp,DocumentGraph.parse(id,raw)));parsed++;}
            }
            var data=DocumentGraph.assemble(next.values().stream().map(Entry::parsed).toList(),nextAliases);
            var nextResult=new Result(data,reused,parsed);
            if(!next.equals(entries)||!Files.isRegularFile(vault.meta.resolve("graph-shared-cache.json")))queueWrite(vault.meta.resolve("graph-shared-cache.json"),next);
            entries.clear();entries.putAll(next);revision=input.revision();aliases=Map.copyOf(nextAliases);
            result=nextResult;neighborhood=null;layout=null;
            return result;
        }
        private static boolean legacyMatch(Entry prior,Object stamp){
            if(!(stamp instanceof String text))return false;
            String[] parts=text.split("\\|",3);
            return parts.length>=2&&Long.toString(prior.size()).equals(parts[0])&&prior.modified().equals(parts[1]);
        }
        private void queueWrite(Path file,Map<String,Entry> next){
            pendingWrite=new TreeMap<>(next);
            if(writing)return;writing=true;
            Thread writer=new Thread(()->{
                while(true){
                    Map<String,Entry> snapshot;
                    synchronized(this){snapshot=pendingWrite;pendingWrite=null;if(snapshot==null){writing=false;return;}}
                    try{save(file,snapshot);}catch(IOException|RuntimeException ignored){}
                }
            },"oxygen-graph-cache");
            // Derived, disposable cache; retain the prior virtual worker's daemon lifecycle.
            writer.setDaemon(true);writer.start();
        }
        synchronized DiscoveryNeighborhood.Index neighborhood(Vault vault)throws IOException{
            var graph=refresh(vault);
            if(neighborhood==null)neighborhood=new DiscoveryNeighborhood.Index(graph.data());
            return neighborhood;
        }
        synchronized DocumentGraph.Layout layout(Vault vault,Result graph){
            if(graph==result){if(layout==null)layout=DocumentGraph.layout(graph.data(),graph.data().docs().keySet());return layout;}
            return DocumentGraph.layout(graph.data(),graph.data().docs().keySet());
        }
    }
    static final int VERSION=1;
    record Entry(long size,String modified,DocumentGraph.Parsed parsed){}
    record Result(DocumentGraph.Data data,int reused,int parsed){}
    static Map<String,Entry> load(Path file){var out=new TreeMap<String,Entry>();try{var root=read(file);if(n(root,"version",0)!=VERSION)return out;for(var entry:map(root.get("notes")).entrySet()){var m=map(entry.getValue());var words=new ArrayList<DocumentGraph.Word>();for(var w:list(m.get("words"))){var x=map(w);words.add(new DocumentGraph.Word(s(x,"word"),n(x,"count",0)));}var links=new ArrayList<DocumentGraph.Link>();for(var l:list(m.get("links"))){var x=map(l);links.add(new DocumentGraph.Link(s(x,"target"),((Number)x.get("offset")).doubleValue()));}var doc=new DocumentGraph.Doc(entry.getKey(),s(m,"title"),n(m,"length",0),List.copyOf(words));out.put(entry.getKey(),new Entry(((Number)m.get("size")).longValue(),s(m,"modified"),new DocumentGraph.Parsed(doc,List.copyOf(links))));}}catch(Exception ex){out.clear();}return out;}
    static void save(Path file,Map<String,Entry> entries)throws IOException{var notes=obj();for(var x:entries.entrySet()){var e=x.getValue();var d=e.parsed.doc();notes.put(x.getKey(),obj("size",e.size,"modified",e.modified,"title",d.title(),"length",d.length(),"words",d.words().stream().map(w->obj("word",w.text(),"count",w.count())).toList(),"links",e.parsed.links().stream().map(l->obj("target",l.target(),"offset",l.offset())).toList()));}write(file,obj("version",VERSION,"notes",notes));}
    static Result refresh(Path root,Path file,DocumentGraph.Reader reader,boolean force)throws IOException{
        var old=force?Map.<String,Entry>of():load(file);var next=new TreeMap<String,Entry>();int[] counts={0,0};
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes a)throws IOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();return !dir.equals(root)&&(dir.getFileName().toString().startsWith(".")||dir.equals(root.resolve("Prompts")))?FileVisitResult.SKIP_SUBTREE:FileVisitResult.CONTINUE;}
            public FileVisitResult visitFile(Path p,BasicFileAttributes a)throws IOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(!a.isRegularFile()||p.getFileName().toString().startsWith(".")||!p.toString().toLowerCase(Locale.ROOT).endsWith(".md"))return FileVisitResult.CONTINUE;
                String id=root.relativize(p).toString().replace('\\','/'),modified=a.lastModifiedTime().toString();Entry prior=old.get(id);if(prior!=null&&prior.size==a.size()&&prior.modified.equals(modified)){next.put(id,prior);counts[0]++;}else{try{String raw=reader.read(id);next.put(id,new Entry(a.size(),modified,DocumentGraph.parse(id,raw)));counts[1]++;}catch(NoSuchFileException ignored){}}return FileVisitResult.CONTINUE;}
        });
        var data=DocumentGraph.assemble(next.values().stream().map(Entry::parsed).toList(),WikipediaLinks.aliases(root));if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(!next.equals(old)||!Files.exists(file))save(file,next);return new Result(data,counts[0],counts[1]);
    }
}
