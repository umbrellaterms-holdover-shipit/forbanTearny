package capabilities;

import shared.Json;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.*;

public final class NativeCorpus {
    private static final int BATCH=256,BUCKETS=256;
    private static final Pattern TOKEN=Pattern.compile("[\\p{L}\\p{N}\\p{M}]+");
    private static final Pattern QUERY=Pattern.compile("\"([^\"]+)\"|([^\\s\"]+)");
    private static final Object LOCK=new Object();
    private final Path dir;
    public NativeCorpus(){this(defaultPath());}
    public NativeCorpus(Path path){dir=path.toAbsolutePath().normalize();}
    public static Path defaultPath(){
        String env=System.getenv("FORBANTEARNY_NATIVE_TEXT_REPOSITORY");if(env!=null&&!env.isBlank())return Path.of(env);
        String local=System.getenv("LOCALAPPDATA");if(local==null||local.isBlank())local=System.getenv("XDG_DATA_HOME");
        Path base=local==null||local.isBlank()?Path.of(System.getProperty("user.home"),".local","share"):Path.of(local);
        return base.resolve("forbanTearny/native-text-repository");
    }
    private static String digest(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    private static List<String> tokens(String s){
        String normalized=Normalizer.normalize(s.toLowerCase(Locale.ROOT),Normalizer.Form.NFD).replaceAll("\\p{M}+","");
        List<String> out=new ArrayList<>();Matcher m=TOKEN.matcher(normalized);
        while(m.find()){String token=m.group();if(token.length()<=128)out.add(token);}
        return out;
    }
    private record Doc(String locator,String body){}
    private record Segment(String id,int count,long words){}
    private record Source(String path,String root,long modified,long size,String generation,List<Segment> segments){
        long passages(){return segments.stream().mapToLong(Segment::count).sum();}
        long words(){return segments.stream().mapToLong(Segment::words).sum();}
        Map<String,Object> json(){return Map.of("path",path,"root",root,"modified",modified,"size",size,"generation",generation,
            "segments",segments.stream().map(s->Map.of("id",s.id,"count",s.count,"words",s.words)).toList());}
        static Source parse(Map<?,?> m){
            List<Segment> segments=new ArrayList<>();
            for(Object v:(List<?>)m.get("segments")){Map<?,?> s=(Map<?,?>)v;segments.add(new Segment((String)s.get("id"),((Number)s.get("count")).intValue(),((Number)s.get("words")).longValue()));}
            return new Source((String)m.get("path"),(String)m.get("root"),((Number)m.get("modified")).longValue(),((Number)m.get("size")).longValue(),(String)m.get("generation"),segments);
        }
    }
    private interface Work<T>{T run()throws IOException;}
    private <T>T locked(Work<T> work)throws IOException{
        synchronized(LOCK){
            Files.createDirectories(dir.resolve("sources"));Files.createDirectories(dir.resolve("segments"));
            try(FileChannel channel=FileChannel.open(dir.resolve("lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
                var ignored=channel.lock()){return work.run();}
        }
    }
    private Path manifest(String path){return dir.resolve("sources").resolve(digest(path)+".json");}
    private Source readSource(Path p)throws IOException{
        if(!Files.exists(p))return null;
        try{return Source.parse((Map<?,?>)Json.read(Files.readString(p)));}
        catch(RuntimeException e){throw new IOException("Invalid corpus manifest: "+p,e);}
    }
    private List<Source> sources()throws IOException{
        List<Source> out=new ArrayList<>();
        try(var list=Files.list(dir.resolve("sources"))){
            for(Path p:list.filter(x->x.getFileName().toString().endsWith(".json")).sorted().toList()){Source s=readSource(p);if(s!=null)out.add(s);}
        }return out;
    }
    private Path generation(Source s){return dir.resolve("segments").resolve(s.generation);}
    private static void deleteTree(Path p)throws IOException{
        if(!Files.exists(p))return;
        try(var all=Files.walk(p)){for(Path item:all.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(item);}
    }
    private static void writeText(RandomAccessFile out,String text)throws IOException{
        byte[] b=text.getBytes(StandardCharsets.UTF_8);out.writeInt(b.length);out.write(b);
    }
    private static String readText(RandomAccessFile in)throws IOException{
        int n=in.readInt();if(n<0||n>4*1024*1024)throw new IOException("Invalid corpus record length");
        byte[] b=new byte[n];in.readFully(b);return new String(b,StandardCharsets.UTF_8);
    }
    private static int bucket(String term){return term.hashCode()&(BUCKETS-1);}
    // Each small immutable segment has random-access passages and bucketed term postings.
    private static Segment writeSegment(Path folder,String id,List<Doc> docs)throws IOException{
        List<Map<String,Map<Integer,Integer>>> index=new ArrayList<>();for(int i=0;i<BUCKETS;i++)index.add(new TreeMap<>());
        long total=0;
        try(RandomAccessFile data=new RandomAccessFile(folder.resolve(id+".doc").toFile(),"rw")){
            int n=docs.size();data.writeInt(n);data.setLength(4L+12L*n);long offset=data.length();
            for(int i=0;i<n;i++){
                Doc d=docs.get(i);List<String> words=tokens(d.body);int count=words.size();total+=count;
                data.seek(4L+12L*i);data.writeLong(offset);data.writeInt(count);data.seek(offset);writeText(data,d.locator);writeText(data,d.body);offset=data.getFilePointer();
                Map<String,Integer> counts=new HashMap<>();for(String word:words)counts.merge(word,1,Integer::sum);
                for(var entry:counts.entrySet())index.get(bucket(entry.getKey())).computeIfAbsent(entry.getKey(),k->new TreeMap<>()).put(i,entry.getValue());
            }
        }
        try(RandomAccessFile out=new RandomAccessFile(folder.resolve(id+".idx").toFile(),"rw")){
            out.setLength(8L*BUCKETS);long offset=out.length();
            for(int i=0;i<BUCKETS;i++){
                out.seek(8L*i);out.writeLong(offset);out.seek(offset);
                var terms=index.get(i);out.writeInt(terms.size());
                for(var e:terms.entrySet()){
                    out.writeUTF(e.getKey());out.writeInt(e.getValue().size());
                    for(var p:e.getValue().entrySet()){out.writeShort(p.getKey());out.writeInt(p.getValue());}
                }offset=out.getFilePointer();
            }
        }return new Segment(id,docs.size(),total);
    }
    private record Ref(Source source,Segment segment){}
    private static final class SegmentReader implements AutoCloseable{
        final RandomAccessFile index,docs;final int count;
        SegmentReader(Path path,String id)throws IOException{
            index=new RandomAccessFile(path.resolve(id+".idx").toFile(),"r");
            try{docs=new RandomAccessFile(path.resolve(id+".doc").toFile(),"r");}
            catch(IOException e){index.close();throw e;}count=docs.readInt();
        }
        Map<String,int[]> postings(Set<String> terms)throws IOException{
            Map<String,int[]> out=new HashMap<>();Set<Integer> buckets=new HashSet<>();for(String term:terms)buckets.add(bucket(term));
            for(int bucket:buckets){
                index.seek(bucket*8L);index.seek(index.readLong());int n=index.readInt();
                for(int i=0;i<n;i++){
                    String term=index.readUTF();int df=index.readInt();
                    if(terms.contains(term)){
                        int[] freq=new int[count];for(int j=0;j<df;j++)freq[index.readUnsignedShort()]=index.readInt();out.put(term,freq);
                    }else index.seek(index.getFilePointer()+6L*df);
                }
            }return out;
        }
        List<String> vocabulary(int b)throws IOException{
            index.seek(b*8L);index.seek(index.readLong());int n=index.readInt();List<String> words=new ArrayList<>();
            for(int i=0;i<n;i++){words.add(index.readUTF());int df=index.readInt();index.seek(index.getFilePointer()+6L*df);}return words;
        }
        int length(int i)throws IOException{docs.seek(4L+12L*i+8);return docs.readInt();}
        Doc doc(int i)throws IOException{
            if(i<0||i>=count)throw new IOException("Passage no longer exists");
            docs.seek(4L+12L*i);docs.seek(docs.readLong());return new Doc(readText(docs),readText(docs));
        }
        public void close()throws IOException{try{index.close();}finally{docs.close();}}
    }
    private List<Ref> refs(List<Source> sources){
        List<Ref> out=new ArrayList<>();for(Source s:sources)for(Segment segment:s.segments)out.add(new Ref(s,segment));return out;
    }
    private SegmentReader open(Ref r)throws IOException{return new SegmentReader(generation(r.source),r.segment.id);}
    public Map<String,Object> stats()throws IOException{return locked(this::statsUnlocked);}
    private Map<String,Object> statsUnlocked()throws IOException{
        List<Source> list=sources();Map<String,Long> roots=new TreeMap<>();
        for(Source s:list)roots.merge(s.root,1L,Long::sum);
        return Map.of("files",list.size(),"passages",list.stream().mapToLong(Source::passages).sum(),"source_bytes",list.stream().mapToLong(Source::size).sum(),
            "roots",roots.entrySet().stream().map(e->Map.of("root",e.getKey(),"files",e.getValue())).toList(),"database",dir.toString());
    }
    public Map<String,Object> forget(String root)throws IOException{
        return locked(()->{
            for(Source s:sources())if(s.root.equals(root)){Files.deleteIfExists(manifest(s.path));deleteTree(generation(s));}
            return statsUnlocked();
        });
    }
    private void scanOne(Path file,Path root,Map<String,Object> counts,BooleanSupplier cancelled)throws IOException{
        BasicFileAttributes attrs=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!attrs.isRegularFile()||attrs.size()<1||attrs.size()>CorpusImport.limit(file)){increment(counts,"skipped");return;}
        String path=file.toRealPath().toString();long mtime=attrs.lastModifiedTime().toMillis(),size=attrs.size();
        Source old=locked(()->readSource(manifest(path)));
        if(old!=null&&old.modified==mtime&&old.size==size){increment(counts,"unchanged");return;}
        String id=UUID.randomUUID().toString();Path stage=dir.resolve("segments").resolve(id);Files.createDirectory(stage);
        boolean[] published={false};
        try{
            List<Doc> pending=new ArrayList<>();List<Segment> segments=new ArrayList<>();
            CorpusImport.parse(file,(locator,body)->{
                if(cancelled.getAsBoolean())throw new CancellationException();
                pending.add(new Doc(locator,body));
                if(pending.size()==BATCH){segments.add(writeSegment(stage,"s"+segments.size(),pending));pending.clear();}
            });
            if(!pending.isEmpty())segments.add(writeSegment(stage,"s"+segments.size(),pending));
            if(cancelled.getAsBoolean())throw new CancellationException();
            var latest=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(latest.size()!=size||latest.lastModifiedTime().toMillis()!=mtime)throw new IOException("File changed during indexing");
            Source next=new Source(path,root.toString(),mtime,size,id,segments);
            locked(()->{
                Path target=manifest(path);Source previous=readSource(target);
                Path tmp=Files.createTempFile(target.getParent(),"manifest-",".tmp");
                try{
                    Files.writeString(tmp,Json.write(next.json()));
                    Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);published[0]=true;
                }finally{Files.deleteIfExists(tmp);}
                if(previous!=null)deleteTree(generation(previous));return null;
            });
            increment(counts,"indexed");
        }catch(CancellationException e){throw e;}
        catch(Exception e){throw e instanceof IOException io?io:new IOException(e.getMessage(),e);}
        finally{if(!published[0])deleteTree(stage);}
    }
    private static void increment(Map<String,Object> counts,String key){counts.put(key,((Number)counts.get(key)).longValue()+1);}
    public void scan(Path selected,Consumer<Map<String,Object>> progress,BooleanSupplier cancelled)throws IOException{
        Path root=selected.toAbsolutePath().normalize();if(Files.isSymbolicLink(root))throw new IOException("Choose a real source");
        final Path actual=root.toRealPath();
        Map<String,Object> counts=new HashMap<>();for(String key:List.of("found","indexed","unchanged","skipped","errors"))counts.put(key,0L);
        counts.put("running",true);counts.put("outcome","");counts.put("current","");counts.put("last_error","");
        Consumer<Path> one=p->{
            if(cancelled.getAsBoolean())throw new CancellationException();
            increment(counts,"found");counts.put("current",p.toString());progress.accept(Map.copyOf(counts));
            try{scanOne(p,actual,counts,cancelled);}
            catch(CancellationException e){throw e;}
            catch(Exception e){increment(counts,"errors");counts.put("last_error",p+": "+e.getMessage());}
            progress.accept(Map.copyOf(counts));
        };
        try{
            if(Files.isRegularFile(actual)){if(CorpusImport.eligible(actual))one.accept(actual);}
            else if(Files.isDirectory(actual)){
                Files.walkFileTree(actual,new SimpleFileVisitor<Path>(){
                    public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes a){
                        if(cancelled.getAsBoolean())return FileVisitResult.TERMINATE;
                        if(!p.equals(actual)&&(p.startsWith(dir)||p.getFileName().toString().startsWith(".")||CorpusImport.SKIP.contains(p.getFileName().toString().toLowerCase(Locale.ROOT))||a.isOther()||Files.isSymbolicLink(p)))return FileVisitResult.SKIP_SUBTREE;
                        return FileVisitResult.CONTINUE;
                    }
                    public FileVisitResult visitFile(Path p,BasicFileAttributes a){
                        if(cancelled.getAsBoolean())return FileVisitResult.TERMINATE;
                        if(a.isRegularFile()&&!p.startsWith(dir)&&CorpusImport.eligible(p))one.accept(p);return FileVisitResult.CONTINUE;
                    }
                    public FileVisitResult visitFileFailed(Path p,IOException e){increment(counts,"errors");counts.put("last_error",p+": "+e.getMessage());progress.accept(Map.copyOf(counts));return FileVisitResult.CONTINUE;}
                });
            }else throw new IOException("Choose a file or folder");
        }catch(CancellationException ignored){}
        counts.put("running",false);counts.put("current","");counts.put("outcome",cancelled.getAsBoolean()?"cancelled":"complete");progress.accept(Map.copyOf(counts));
    }
    private record Query(Set<String> terms,List<List<String>> phrases){}
    private static Query query(String input){
        if(input.length()>1000)throw new IllegalArgumentException("Search exceeds 1000 characters");
        Set<String> terms=new LinkedHashSet<>();List<List<String>> phrases=new ArrayList<>();Matcher m=QUERY.matcher(input);
        for(int i=0;i<32&&m.find();i++){List<String> words=tokens(m.group(1)==null?m.group(2):m.group(1));terms.addAll(words);if(words.size()>1)phrases.add(words);}
        return new Query(terms,phrases);
    }
    private static boolean phrases(Doc doc,Query query){
        if(query.phrases.isEmpty())return true;
        List<String> words=tokens(doc.body);
        for(List<String> phrase:query.phrases)if(Collections.indexOfSubList(words,phrase)<0)return false;
        return true;
    }
    private record Hit(Ref ref,int ordinal,double score){}
    private static String id(Hit h){return h.ref.source.generation+":"+h.ref.segment.id+":"+h.ordinal;}
    private static String snippet(String text,Set<String> terms){
        String flat=text.replaceAll("\\s+"," ");int at=0;
        Matcher m=TOKEN.matcher(flat);
        while(m.find()){List<String> t=tokens(m.group());if(!t.isEmpty()&&terms.contains(t.get(0))){at=Math.max(0,m.start()-70);break;}}
        int end=Math.min(flat.length(),at+350);return (at>0?"… ":"")+flat.substring(at,end)+(end<flat.length()?" …":"");
    }
    public List<Map<String,Object>> search(String input,int limit)throws IOException{
        int cap=Math.max(1,Math.min(50,limit));Query q=query(input);
        return locked(()->searchUnlocked(q,cap));
    }
    private List<Map<String,Object>> searchUnlocked(Query q,int cap)throws IOException{
        List<Source> sources=sources();List<Ref> refs=refs(sources);
        long total=sources.stream().mapToLong(Source::passages).sum();double avg=total==0?1:Math.max(1,sources.stream().mapToLong(Source::words).sum()/(double)total);
        Map<String,Long> df=new HashMap<>();List<Hit> hits=new ArrayList<>();
        if(q.terms.isEmpty()){
            refs.sort(Comparator.comparingLong((Ref r)->r.source.modified).reversed());
            outer:for(Ref r:refs)for(int i=r.segment.count-1;i>=0;i--){hits.add(new Hit(r,i,0));if(hits.size()>=cap)break outer;}
        }else{
            for(Ref r:refs)try(SegmentReader reader=open(r)){
                for(var e:reader.postings(q.terms).entrySet()){
                    long count=0;for(int tf:e.getValue())if(tf>0)count++;df.merge(e.getKey(),count,Long::sum);
                }
            }
            if(!df.keySet().containsAll(q.terms))return List.of();
            PriorityQueue<Hit> best=new PriorityQueue<>(Comparator.comparingDouble(Hit::score));
            for(Ref r:refs)try(SegmentReader reader=open(r)){
                Map<String,int[]> postings=reader.postings(q.terms);if(!postings.keySet().containsAll(q.terms))continue;
                for(int i=0;i<reader.count;i++){
                    boolean match=true;for(String term:q.terms)if(postings.get(term)[i]==0){match=false;break;}
                    if(!match)continue;
                    double score=0,norm=1.2*(.25+.75*reader.length(i)/avg);
                    for(String term:q.terms){double tf=postings.get(term)[i],d=df.get(term);score+=Math.log1p((total-d+.5)/(d+.5))*tf*2.2/(tf+norm);}
                    if(best.size()==cap&&score<=best.peek().score)continue;
                    if(!q.phrases.isEmpty()&&!phrases(reader.doc(i),q))continue;
                    best.add(new Hit(r,i,score));if(best.size()>cap)best.poll();
                }
            }
            hits.addAll(best);hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        }
        List<Map<String,Object>> results=new ArrayList<>();
        for(Hit h:hits)try(SegmentReader reader=open(h.ref)){
            Doc d=reader.doc(h.ordinal);results.add(Map.of("id",id(h),"source",h.ref.source.path,"locator",d.locator,"preview",snippet(d.body,q.terms)));
        }
        return results;
    }
    public Map<String,Object> passage(Object identifier)throws IOException{
        String id=String.valueOf(identifier);String[] p=id.split(":");if(p.length!=3)throw new IOException("Invalid passage ID");
        return locked(()->passageUnlocked(p,id));
    }
    private Map<String,Object> passageUnlocked(String[] p,String id)throws IOException{
        int index=Integer.parseInt(p[2]);
        for(Source s:sources())if(s.generation.equals(p[0]))for(Segment segment:s.segments)if(segment.id.equals(p[1])){
            try(SegmentReader reader=open(new Ref(s,segment))){Doc doc=reader.doc(index);return Map.of("id",id,"source",s.path,"locator",doc.locator,"body",doc.body);}
        }throw new IOException("Passage no longer exists; search again");
    }
    public List<String> words(String input,int count)throws IOException{
        int n=Math.max(1,Math.min(32,count));Query q=query(input);
        return locked(()->{
            Set<String> candidates=new HashSet<>();Random rng=new Random();
            if(!q.terms.isEmpty()){
                for(var hit:searchUnlocked(q,64)){
                    String id=String.valueOf(hit.get("id"));String body=(String)passageUnlocked(id.split(":"),id).get("body");candidates.addAll(tokens(body));
                }
            }else{
                List<Ref> refs=refs(sources());Collections.shuffle(refs,rng);
                for(Ref r:refs){
                    try(SegmentReader reader=open(r)){for(int i=0;i<8;i++)candidates.addAll(reader.vocabulary(rng.nextInt(BUCKETS)));}
                    if(candidates.size()>n*32)break;
                }
            }
            List<String> words=new ArrayList<>(candidates.stream().filter(t->t.matches("[a-z]{2,40}")).toList());Collections.shuffle(words,rng);
            return List.copyOf(words.subList(0,Math.min(n,words.size())));
        });
    }
}
