package capabilities;

import shared.Json;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.ByteBuffer;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.*;

public final class NativeCorpus implements KnowledgeSearch {
    private static final int BATCH=512,BUCKETS=256, BUFFER=64*1024;
    private static final long POSTING_BUDGET=24L*1024*1024;
    private static final Pattern SPACE=Pattern.compile("\\s+");
    private static final Pattern TOKEN=TextTokens.FOLDED_WORD;
    private static final Pattern QUERY=Pattern.compile("\"([^\"]+)\"|([^\\s\"]+)");

    // Instrumentation: count of bucket file opens (index file per segment)
    public static final AtomicLong bucketFileOpens = new AtomicLong();
    public static void resetBucketFileOpens() { bucketFileOpens.set(0); }

    private static final class Store {
        Map<String,Source> catalog;
        final AtomicBoolean maintenance=new AtomicBoolean();
        final AtomicInteger interactive=new AtomicInteger();
        FileTime stamp;
        String revision;
        Map<String,Source> generations=new HashMap<>();
        final Map<SearchKey,List<Map<String,Object>>> results=new LinkedHashMap<>(32,.75f,true){
            protected boolean removeEldestEntry(Map.Entry<SearchKey,List<Map<String,Object>>> e){return size()>24;}
        };
    }
    private static final Map<Path,Store> STORES=new ConcurrentHashMap<>();
    private final Path dir;
    private final Store store;
    public NativeCorpus(){this(defaultPath());}
    public NativeCorpus(Path path){dir=path.toAbsolutePath().normalize();store=STORES.computeIfAbsent(dir,k->new Store());}
    public static Path defaultPath(){
        String env=System.getenv("FORBANTEARNY_NATIVE_TEXT_REPOSITORY");if(env!=null&&!env.isBlank())return Path.of(env);
        String local=System.getenv("LOCALAPPDATA");if(local==null||local.isBlank())local=System.getenv("XDG_DATA_HOME");
        Path base=local==null||local.isBlank()?Path.of(System.getProperty("user.home"),".local","share"):Path.of(local);
        return base.resolve("forbanTearny/native-text-repository");
    }
    private static String digest(String s){return TextIdentity.sha256(s);}
    private static List<String> tokens(String s){
        return TextTokens.folded(s);
    }
    private record Doc(String locator,String body){}
    private record Segment(String id,int count,long words,byte[] route,int[] lengths){
        boolean mightContain(String term){return route==null||CorpusRouting.mightContain(route,term);}
    }
    private record Source(String path,String root,long modified,long size,String generation,List<Segment> segments){
        long passages(){return segments.stream().mapToLong(Segment::count).sum();}
        long words(){return segments.stream().mapToLong(Segment::words).sum();}
        Map<String,Object> json(){return Map.of("path",path,"root",root,"modified",modified,"size",size,"generation",generation,
            "segments",segments.stream().map(s->Map.of("id",s.id,"count",s.count,"words",s.words,"route",s.route==null?"":Base64.getEncoder().encodeToString(s.route),"lengths",encodeLengths(s.lengths))).toList());}
        static Source parse(Map<?,?> m){
            List<Segment> segments=new ArrayList<>();
            for(Object v:(List<?>)m.get("segments")){Map<?,?> s=(Map<?,?>)v;String encoded=s.get("route") instanceof String v2?v2:"";byte[] route=encoded.isEmpty()?null:Base64.getDecoder().decode(encoded);int count=((Number)s.get("count")).intValue();segments.add(new Segment((String)s.get("id"),count,((Number)s.get("words")).longValue(),route,decodeLengths(s.get("lengths"),count)));}
            return new Source((String)m.get("path"),(String)m.get("root"),((Number)m.get("modified")).longValue(),((Number)m.get("size")).longValue(),(String)m.get("generation"),segments);
        }
    }
    private static String encodeLengths(int[] lengths){
        if(lengths==null)return "";ByteBuffer b=ByteBuffer.allocate(lengths.length*4);for(int n:lengths)b.putInt(n);return Base64.getEncoder().encodeToString(b.array());
    }
    private static int[] decodeLengths(Object value,int count){
        if(!(value instanceof String text)||text.isEmpty())return null;
        byte[] bytes=Base64.getDecoder().decode(text);if(bytes.length!=count*4)throw new IllegalArgumentException("Invalid passage lengths");
        ByteBuffer b=ByteBuffer.wrap(bytes);int[] lengths=new int[count];for(int i=0;i<count;i++)lengths[i]=b.getInt();return lengths;
    }
    private interface Work<T>{T run()throws IOException;}
    private <T>T locked(Work<T> work)throws IOException{
        synchronized(store){
            Files.createDirectories(dir.resolve("sources"));Files.createDirectories(dir.resolve("segments"));
            try(FileChannel channel=FileChannel.open(dir.resolve("lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
                var ignored=channel.lock()){return work.run();}
        }
    }
    private <T>T interactive(Work<T> work)throws IOException{
        store.interactive.incrementAndGet();
        try{return locked(work);}finally{store.interactive.decrementAndGet();}
    }
    private static void checkpoint(BooleanSupplier cancelled){
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new CancellationException();
    }
    // Do not contend with the reader at segment boundaries. Never wait while
    // holding the manifest lock. A reader can finish on the published snapshot.
    private void yieldToSearch(BooleanSupplier cancelled){
        checkpoint(cancelled);
        while(store.interactive.get()>0){
            LockSupport.parkNanos(10_000_000L);checkpoint(cancelled);
        }
    }
    private Path manifest(String path){return dir.resolve("sources").resolve(digest(path)+".json");}
    private Source readSource(Path p)throws IOException{
        if(!Files.exists(p))return null;
        try{return Source.parse((Map<?,?>)Json.read(Files.readString(p)));}
        catch(RuntimeException e){throw new IOException("Invalid corpus manifest: "+p,e);}
    }
    // A shared catalog cache, checked against a revision marker and the directory
    // timestamp. Only a changed catalog invalidates cached query results.
    private String revision()throws IOException{
        Path marker=dir.resolve("revision");return Files.exists(marker)?Files.readString(marker):"";
    }
    private String advanceRevision()throws IOException{
        String rev=UUID.randomUUID().toString();Files.writeString(dir.resolve("revision"),rev);return rev;
    }
    private void refreshCatalog()throws IOException{
        FileTime stamp=Files.getLastModifiedTime(dir.resolve("sources"));String rev=revision();
        if(store.catalog!=null&&stamp.equals(store.stamp)&&rev.equals(store.revision))return;
        Map<String,Source> fresh=new LinkedHashMap<>(),generations=new HashMap<>();
        try(var list=Files.list(dir.resolve("sources"))){
            for(Path p:list.filter(x->x.getFileName().toString().endsWith(".json")).sorted().toList()){
                Source s=readSource(p);if(s!=null){fresh.put(s.path,s);generations.put(s.generation,s);}
            }
        }
        store.catalog=fresh;store.generations=generations;store.stamp=stamp;store.revision=rev;store.results.clear();
    }
    private List<Source> sources()throws IOException{
        refreshCatalog();return new ArrayList<>(store.catalog.values());
    }
    private void publish(Source next)throws IOException{
        Path target=manifest(next.path);FileTime before=Files.getLastModifiedTime(target.getParent());
        String prior=revision();boolean cached=store.catalog!=null&&before.equals(store.stamp)&&prior.equals(store.revision);
        Path tmp=Files.createTempFile(target.getParent(),"manifest-",".tmp");
        try{
            Files.writeString(tmp,Json.write(next.json()));
            // Change the revision before publication while holding the filesystem lock.
            String rev=advanceRevision();
            Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            store.results.clear();
            if(cached){
                Source previous=store.catalog.put(next.path,next);
                if(previous!=null)store.generations.remove(previous.generation);
                store.generations.put(next.generation,next);
                try{store.stamp=Files.getLastModifiedTime(target.getParent());store.revision=rev;}
                catch(IOException e){store.catalog=null;}
            }else store.catalog=null;
        }finally{Files.deleteIfExists(tmp);}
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
    // Same on-disk format as v1. Build metadata and postings in memory, then
    // stream bulk writes instead of issuing OS calls for every short/int/byte.
    private static final class Pairs{
        int[] values=new int[8];int used;
        void add(int doc,int tf){
            if(used==values.length)values=Arrays.copyOf(values,used*2);
            values[used++]=doc;values[used++]=tf;
        }
        void write(DataOutputStream out)throws IOException{
            out.writeInt(used/2);
            for(int i=0;i<used;i+=2){out.writeShort(values[i]);out.writeInt(values[i+1]);}
        }
    }
    private static DataOutputStream output(Path path)throws IOException{
        return new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path,StandardOpenOption.CREATE_NEW),BUFFER));
    }
    private static Segment writeSegment(Path folder,String id,List<Doc> docs)throws IOException{
        Map<String,Pairs> terms=new HashMap<>();
        int n=docs.size();long total=0,offset=4L+12L*n;
        byte[][] loc=new byte[n][],body=new byte[n][];
        int[] lengths=new int[n];long[] offsets=new long[n];
        for(int i=0;i<n;i++){
            Doc d=docs.get(i);List<String> words=tokens(d.body);lengths[i]=words.size();total+=lengths[i];
            loc[i]=d.locator.getBytes(StandardCharsets.UTF_8);body[i]=d.body.getBytes(StandardCharsets.UTF_8);
            offsets[i]=offset;offset+=8L+loc[i].length+body[i].length;
            Map<String,Integer> counts=new HashMap<>();for(String word:words)counts.merge(word,1,Integer::sum);
            for(var entry:counts.entrySet())terms.computeIfAbsent(entry.getKey(),k->new Pairs()).add(i,entry.getValue());
        }
        try(DataOutputStream out=output(folder.resolve(id+".doc"))){
            out.writeInt(n);
            for(int i=0;i<n;i++){out.writeLong(offsets[i]);out.writeInt(lengths[i]);}
            for(int i=0;i<n;i++){out.writeInt(loc[i].length);out.write(loc[i]);out.writeInt(body[i].length);out.write(body[i]);}
        }
        List<List<Map.Entry<String,Pairs>>> buckets=new ArrayList<>();
        for(int i=0;i<BUCKETS;i++)buckets.add(new ArrayList<>());
        for(var entry:terms.entrySet())buckets.get(bucket(entry.getKey())).add(entry);
        long[] starts=new long[BUCKETS];offset=8L*BUCKETS;
        Path index=folder.resolve(id+".idx");
        try(DataOutputStream out=output(index)){
            out.write(new byte[8*BUCKETS]);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DataOutputStream encoded=new DataOutputStream(bytes);
            for(int i=0;i<BUCKETS;i++){
                starts[i]=offset;bytes.reset();
                var entries=buckets.get(i);entries.sort(Map.Entry.comparingByKey());encoded.writeInt(entries.size());
                for(var entry:entries){encoded.writeUTF(entry.getKey());entry.getValue().write(encoded);}
                bytes.writeTo(out);offset+=bytes.size();
            }
        }
        ByteBuffer header=ByteBuffer.allocate(8*BUCKETS);for(long start:starts)header.putLong(start);
        try(RandomAccessFile out=new RandomAccessFile(index.toFile(),"rw")){out.write(header.array());}
        return new Segment(id,n,total,CorpusRouting.build(terms.keySet()),lengths);
    }
    private record Ref(Source source,Segment segment){}
    private static final class SegmentReader implements AutoCloseable{
        final Path path;final String id;final int count;
        RandomAccessFile index,docs;
        long[] starts,offsets;int[] lengths;
        SegmentReader(Path path,String id,int count){this.path=path;this.id=id;this.count=count;}
        private void openIndex()throws IOException{
            if(index!=null)return;
            index=new RandomAccessFile(path.resolve(id+".idx").toFile(),"r");
            bucketFileOpens.incrementAndGet(); // instrumentation
            byte[] header=new byte[8*BUCKETS];index.readFully(header);ByteBuffer b=ByteBuffer.wrap(header);
            starts=new long[BUCKETS+1];for(int i=0;i<BUCKETS;i++)starts[i]=b.getLong();starts[BUCKETS]=index.length();
        }
        private DataInputStream readBucket(int b)throws IOException{
            openIndex();long size=starts[b+1]-starts[b];
            if(starts[b]<8L*BUCKETS||size<4||size>64L*1024*1024)throw new IOException("Invalid index bucket");
            byte[] bytes=new byte[(int)size];index.seek(starts[b]);index.readFully(bytes);
            return new DataInputStream(new ByteArrayInputStream(bytes));
        }
        Map<String,int[]> postings(Set<String> terms)throws IOException{
            Map<String,int[]> out=new HashMap<>();Set<Integer> buckets=new HashSet<>();for(String term:terms)buckets.add(bucket(term));
            for(int b:buckets)try(DataInputStream input=readBucket(b)){
                int n=input.readInt();
                for(int i=0;i<n;i++){
                    String term=input.readUTF();int df=input.readInt();
                    if(df<0||df>count)throw new IOException("Invalid posting count");
                    if(terms.contains(term)){
                        int[] freq=new int[count];for(int j=0;j<df;j++){int doc=input.readUnsignedShort();if(doc>=count)throw new IOException("Invalid posting");freq[doc]=input.readInt();}out.put(term,freq);
                    }else input.skipNBytes(6L*df);
                }
            }return out;
        }
        List<String> vocabulary(int b)throws IOException{
            try(DataInputStream input=readBucket(b)){
                int n=input.readInt();List<String> words=new ArrayList<>();
                for(int i=0;i<n;i++){words.add(input.readUTF());int df=input.readInt();if(df<0||df>count)throw new IOException("Invalid posting count");input.skipNBytes(6L*df);}return words;
            }
        }
        byte[] route()throws IOException{
            // All buckets are contiguous in the legacy format. Read them in one
            // sequential buffered stream, not 256 tiny random reads.
            List<String> all=new ArrayList<>();
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(path.resolve(id+".idx")),BUFFER))){
                in.skipNBytes(8L*BUCKETS);
                for(int b=0;b<BUCKETS;b++){
                    int terms=in.readInt();if(terms<0)throw new IOException("Invalid term count");
                    for(int i=0;i<terms;i++){all.add(in.readUTF());int df=in.readInt();if(df<0||df>count)throw new IOException("Invalid posting count");in.skipNBytes(6L*df);}
                }
            }
            return CorpusRouting.build(all);
        }
        private void openDocs()throws IOException{
            if(docs!=null)return;
            docs=new RandomAccessFile(path.resolve(id+".doc").toFile(),"r");
            if(docs.readInt()!=count)throw new IOException("Invalid document count");
            byte[] table=new byte[12*count];docs.readFully(table);ByteBuffer b=ByteBuffer.wrap(table);
            lengths=new int[count];offsets=new long[count];for(int i=0;i<count;i++){offsets[i]=b.getLong();lengths[i]=b.getInt();}
        }
        int length(int i)throws IOException{openDocs();return lengths[i];}
        int[] lengths()throws IOException{openDocs();return lengths.clone();}
        Doc doc(int i)throws IOException{
            if(i<0||i>=count)throw new IOException("Passage no longer exists");
            openDocs();docs.seek(offsets[i]);return new Doc(readText(docs),readText(docs));
        }
        public void close()throws IOException{try{if(index!=null)index.close();}finally{if(docs!=null)docs.close();}}
    }
    private List<Ref> refs(List<Source> sources){
        List<Ref> out=new ArrayList<>();for(Source s:sources)for(Segment segment:s.segments)out.add(new Ref(s,segment));return out;
    }
    private SegmentReader open(Ref r)throws IOException{return new SegmentReader(generation(r.source),r.segment.id,r.segment.count);}
    public Map<String,Object> stats()throws IOException{return locked(this::statsUnlocked);}
    private Map<String,Object> statsUnlocked()throws IOException{
        List<Source> list=sources();Map<String,Long> roots=new TreeMap<>();
        for(Source s:list)roots.merge(s.root,1L,Long::sum);
        return Map.of("files",list.size(),"passages",list.stream().mapToLong(Source::passages).sum(),"source_bytes",list.stream().mapToLong(Source::size).sum(),
            "roots",roots.entrySet().stream().map(e->Map.of("root",e.getKey(),"files",e.getValue())).toList(),"database",dir.toString());
    }
    public Map<String,Object> forget(String root)throws IOException{
        List<Path> obsolete=new ArrayList<>();
        Map<String,Object> result=locked(()->{
            store.catalog=null;List<Source> current=sources();advanceRevision();
            for(Source s:current)if(s.root.equals(root)){Files.deleteIfExists(manifest(s.path));obsolete.add(generation(s));}
            store.catalog=null;return statsUnlocked();
        });
        for(Path path:obsolete)deleteTree(path);
        return result;
    }
    private void scanOne(Path file,Path root,Map<String,Object> counts,BooleanSupplier cancelled)throws IOException{
        yieldToSearch(cancelled);
        BasicFileAttributes attrs=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!attrs.isRegularFile()||attrs.size()<1||attrs.size()>CorpusImport.limit(file)){increment(counts,"skipped");return;}
        String path=file.toRealPath().toString();long mtime=attrs.lastModifiedTime().toMillis(),size=attrs.size();
        Source old = locked(() -> {
            // Use cached catalog to avoid reading manifest for unchanged files.
            if (store.catalog != null) {
                Source cached = store.catalog.get(path);
                if (cached != null) return cached;
            }
            return readSource(manifest(path));
        });
        if(old!=null&&old.modified==mtime&&old.size==size){increment(counts,"unchanged");return;}
        String id=UUID.randomUUID().toString();Path stage=dir.resolve("segments").resolve(id);Files.createDirectory(stage);
        boolean[] published={false};
        try{
            List<Doc> pending=new ArrayList<>();List<Segment> segments=new ArrayList<>();
            CorpusImport.parse(file,(locator,body)->{
                if(cancelled.getAsBoolean())throw new CancellationException();
                pending.add(new Doc(locator,body));
                if(pending.size()==BATCH){yieldToSearch(cancelled);segments.add(writeSegment(stage,"s"+segments.size(),pending));pending.clear();}
            });
            if(!pending.isEmpty()){yieldToSearch(cancelled);segments.add(writeSegment(stage,"s"+segments.size(),pending));}
            if(cancelled.getAsBoolean())throw new CancellationException();
            var latest=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(latest.size()!=size||latest.lastModifiedTime().toMillis()!=mtime)throw new IOException("File changed during indexing");
            Source next=new Source(path,root.toString(),mtime,size,id,segments);
            Source previous=locked(()->{
                Source prior=readSource(manifest(path));
                publish(next);published[0]=true;return prior;
            });
            if(previous!=null)deleteTree(generation(previous));
            increment(counts,"indexed");
        }catch(CancellationException e){throw e;}
        catch(Exception e){throw e instanceof IOException io?io:new IOException(e.getMessage(),e);}
        finally{if(!published[0])deleteTree(stage);}
    }
    private static void increment(Map<String,Object> counts,String key){counts.put(key,((Number)counts.get(key)).longValue()+1);}
    /** Add routing metadata to v1 segments without opening the original source files. */
    public void optimize(Consumer<Map<String,Object>> progress,BooleanSupplier cancelled)throws IOException{
        if(!store.maintenance.compareAndSet(false,true))throw new IOException("Another window is already indexing or optimizing this repository");
        try{optimizeInternal(progress,cancelled);}finally{store.maintenance.set(false);}
    }
    private void optimizeInternal(Consumer<Map<String,Object>> progress,BooleanSupplier cancelled)throws IOException{
        List<Source> snapshot=locked(this::sources);
        Map<String,Object> counts=new HashMap<>();for(String key:List.of("found","indexed","unchanged","skipped","errors"))counts.put(key,0L);
        counts.put("running",true);counts.put("mode","optimize");counts.put("outcome","");counts.put("current","");counts.put("last_error","");
        for(Source source:snapshot){
            if(cancelled.getAsBoolean())break;
            increment(counts,"found");counts.put("current",source.path);progress.accept(Map.copyOf(counts));
            try{
                if(source.segments.stream().allMatch(seg->seg.route!=null&&seg.lengths!=null)){increment(counts,"unchanged");continue;}
                List<Segment> improved=new ArrayList<>();
                for(Segment seg:source.segments){
                    if(cancelled.getAsBoolean())break;
                    if(seg.route!=null&&seg.lengths!=null){improved.add(seg);continue;}
                    yieldToSearch(cancelled);
                    try(SegmentReader reader=open(new Ref(source,seg))){
                        improved.add(new Segment(seg.id,seg.count,seg.words,seg.route==null?reader.route():seg.route,seg.lengths==null?reader.lengths():seg.lengths));
                    }
                }
                if(cancelled.getAsBoolean())break;
                boolean updated=locked(()->{
                    Source current=readSource(manifest(source.path));
                    if(current==null||!current.generation.equals(source.generation))return false;
                    publish(new Source(current.path,current.root,current.modified,current.size,current.generation,improved));return true;
                });
                increment(counts,updated?"indexed":"skipped");
            }catch(CancellationException e){break;}
            catch(Exception e){increment(counts,"errors");counts.put("last_error",source.path+": "+e.getMessage());}
            progress.accept(Map.copyOf(counts));
        }
        counts.put("running",false);counts.put("current","");counts.put("outcome",cancelled.getAsBoolean()?"cancelled":"complete");progress.accept(Map.copyOf(counts));
    }
    public void scan(Path selected,Consumer<Map<String,Object>> progress,BooleanSupplier cancelled)throws IOException{
        if(!store.maintenance.compareAndSet(false,true))throw new IOException("Another window is already indexing or optimizing this repository");
        try{scanInternal(selected,progress,cancelled);}finally{store.maintenance.set(false);}
    }
    private void scanInternal(Path selected,Consumer<Map<String,Object>> progress,BooleanSupplier cancelled)throws IOException{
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
    private record SearchKey(Query query,int cap){}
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
        String flat=SPACE.matcher(text).replaceAll(" ");int at=0;
        Matcher m=TOKEN.matcher(flat);
        while(m.find()){List<String> t=tokens(m.group());if(!t.isEmpty()&&terms.contains(t.get(0))){at=Math.max(0,m.start()-70);break;}}
        int end=Math.min(flat.length(),at+350);return (at>0?"… ":"")+flat.substring(at,end)+(end<flat.length()?" …":"");
    }
    public List<Map<String,Object>> search(String input,int limit)throws IOException{return search(input,limit,()->false);}
    public List<Map<String,Object>> search(String input,int limit,BooleanSupplier cancelled)throws IOException{
        checkpoint(cancelled);
        int cap=Math.max(1,Math.min(50,limit));Query q=query(input);
        return interactive(()->searchCached(q,cap,cancelled));
    }
    private List<Map<String,Object>> searchCached(Query q,int cap,BooleanSupplier cancelled)throws IOException{
        checkpoint(cancelled);refreshCatalog();SearchKey key=new SearchKey(q,cap);List<Map<String,Object>> cached=store.results.get(key);
        if(cached!=null)return cached;
        List<Map<String,Object>> found=List.copyOf(searchUnlocked(q,cap,cancelled));checkpoint(cancelled);store.results.put(key,found);return found;
    }
    private List<Map<String,Object>> searchUnlocked(Query q,int cap,BooleanSupplier cancelled)throws IOException{
        List<Source> sources=sources();List<Ref> refs=refs(sources);
        long total=sources.stream().mapToLong(Source::passages).sum();double avg=total==0?1:Math.max(1,sources.stream().mapToLong(Source::words).sum()/(double)total);
        Map<String,Long> df=new HashMap<>();List<Hit> hits=new ArrayList<>();
        if(q.terms.isEmpty()){
            refs.sort(Comparator.comparingLong((Ref r)->r.source.modified).reversed());
            outer:for(Ref r:refs)for(int i=r.segment.count-1;i>=0;i--){hits.add(new Hit(r,i,0));if(hits.size()>=cap)break outer;}
        }else{
            // Exact DF across the corpus, but skip segments that cannot contain
            // any requested term. Keep matching postings within a bounded budget.
            record Candidate(Ref ref,Map<String,int[]> cached){}
            List<Candidate> candidates=new ArrayList<>();long cachedBytes=0;
            for(Ref r:refs){
                checkpoint(cancelled);
                Set<String> possible=new HashSet<>();
                for(String term:q.terms)if(r.segment.mightContain(term))possible.add(term);
                if(possible.isEmpty())continue;
                try(SegmentReader reader=open(r)){
                    Map<String,int[]> postings=reader.postings(possible);
                    for(var e:postings.entrySet()){
                        long count=0;for(int tf:e.getValue())if(tf>0)count++;df.merge(e.getKey(),count,Long::sum);
                    }
                    if(postings.keySet().containsAll(q.terms)){
                        long bytes=(long)r.segment.count*q.terms.size()*4+128L*q.terms.size()+128;
                        boolean cache=cachedBytes+bytes<=POSTING_BUDGET;
                        if(cache)cachedBytes+=bytes;
                        candidates.add(new Candidate(r,cache?postings:null));
                    }
                }
            }
            if(!df.keySet().containsAll(q.terms))return List.of();
            Map<String,Double> weights=new HashMap<>();
            for(String term:q.terms){long d=df.get(term);weights.put(term,Math.log1p((total-d+.5)/(d+.5)));}
            PriorityQueue<Hit> best=new PriorityQueue<>(Comparator.comparingDouble(Hit::score));
            for(Candidate candidate:candidates){
                checkpoint(cancelled);
                Ref r=candidate.ref();
                try(SegmentReader reader=open(r)){
                    Map<String,int[]> postings=candidate.cached()!=null?candidate.cached():reader.postings(q.terms);
                    // Iterate the rarest posting list, not every document.
                    int[] rare=null;int smallest=Integer.MAX_VALUE;
                    for(int[] freq:postings.values()){int n=0;for(int tf:freq)if(tf>0)n++;if(n<smallest){smallest=n;rare=freq;}}
                    if(rare==null)continue;
                    for(int i=0;i<reader.count;i++){
                        if(rare[i]==0)continue;
                        boolean match=true;for(String term:q.terms)if(postings.get(term)[i]==0){match=false;break;}
                        if(!match)continue;
                        int length=r.segment.lengths==null?reader.length(i):r.segment.lengths[i];
                        double score=0,norm=1.2*(.25+.75*length/avg);
                        for(String term:q.terms){double tf=postings.get(term)[i];score+=weights.get(term)*tf*2.2/(tf+norm);}
                        if(best.size()==cap&&score<=best.peek().score)continue;
                        if(!q.phrases.isEmpty()&&!phrases(reader.doc(i),q))continue;
                        best.add(new Hit(r,i,score));if(best.size()>cap)best.poll();
                    }
                }
            }
            hits.addAll(best);hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        }
        // Group hits by Ref to reuse SegmentReader per segment
        Map<Ref, List<Hit>> grouped = new LinkedHashMap<>();
        for (Hit h : hits) {
            grouped.computeIfAbsent(h.ref, k -> new ArrayList<>()).add(h);
        }
        List<Map<String,Object>> results=new ArrayList<>();
        for (Map.Entry<Ref, List<Hit>> entry : grouped.entrySet()) {
            try (SegmentReader reader = open(entry.getKey())) {
                for (Hit h : entry.getValue()) {
                    checkpoint(cancelled);
                    Doc d = reader.doc(h.ordinal);
                    results.add(Map.of("id", id(h), "source", h.ref.source.path, "locator", d.locator, "preview", snippet(d.body, q.terms)));
                }
            }
        }
        return results;
    }
    @Override public Map<String,Object> read(Map<String,Object> hit,BooleanSupplier cancelled)throws IOException{
        KnowledgeSearch.checkpoint(cancelled);
        Map<String,Object> full=passage(hit.get("id"));
        KnowledgeSearch.checkpoint(cancelled);
        if(!Objects.equals(hit.get("source"),full.get("source")))throw new IOException("Passage source changed; search again");
        var result=new LinkedHashMap<>(hit);result.putAll(full);
        return KnowledgeSearch.super.read(result,cancelled);
    }
    public Map<String,Object> passage(Object identifier)throws IOException{
        String id=String.valueOf(identifier);String[] p=id.split(":");if(p.length!=3)throw new IOException("Invalid passage ID");
        return interactive(()->passageUnlocked(p,id));
    }
    private Map<String,Object> passageUnlocked(String[] p,String id)throws IOException{
        int index=Integer.parseInt(p[2]);
        refreshCatalog();Source s=store.generations.get(p[0]);
        if(s!=null)for(Segment segment:s.segments)if(segment.id.equals(p[1])){
            try(SegmentReader reader=open(new Ref(s,segment))){Doc doc=reader.doc(index);return Map.of("id",id,"source",s.path,"locator",doc.locator,"body",doc.body);}
        }throw new IOException("Passage no longer exists; search again");
    }
    public List<String> words(String input,int count)throws IOException{
        int n=Math.max(1,Math.min(32,count));Query q=query(input);
        return interactive(()->{
            Set<String> candidates=new HashSet<>();Random rng=new Random();
            if(!q.terms.isEmpty()){
                for(var hit:searchCached(q,64,()->false)){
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