package chatterbox;
import capabilities.TextTokens;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import static chatterbox.Json.*;

final class Vault {
    final Path root,meta,index; final Map<String,Map<String,Object>> docs=new TreeMap<>();
    private final Map<String,NavigableMap<String,Object>> termCache=new HashMap<>();
    private Map<String,Object> stamps=new TreeMap<>();
    private List<String> inventory;
    private long inventoryAt,checkedAt,revision;
    private volatile GraphInput graphSnapshot;
    private record SearchView(Map<String,Map<String,Object>> documents,Map<String,NavigableMap<String,Object>> buckets){}
    private volatile SearchView searchView;
    private Path currentGeneration;
    private boolean opened;
    private String warmGeneration="";
    private boolean warmSaving;
    private long titleRevision=-1;
    private Map<String,String> titleCache=Map.of();
    private static final long INVENTORY_TTL=10_000_000_000L;
    final GraphCache.Session graphCache=new GraphCache.Session();
    final MutationService mutations;
    final ArchiveNavigation navigation;
    static final Pattern TOKEN=TextTokens.POSITIONED_WORD;
    static final Pattern LINK=Pattern.compile("\\[\\[([^]#|]+)(?:[#|][^]]*)?]]|(?<!!)\\[[^]]*]\\(([^)]+)\\)");
    record Hit(String path,String excerpt,double score,int offset,String match){Hit(String path,String excerpt,double score){this(path,excerpt,score,0,"");}public String toString(){return path+"  ·  "+excerpt.replaceAll("\\s+"," ");}}
    Vault(Path p)throws IOException{Files.createDirectories(p);root=p.toRealPath();meta=root.resolve(".chatterbox");index=meta.resolve("indexes");Files.createDirectories(meta);mutations=new MutationService(this);navigation=ArchiveNavigation.all(this);}
    Path path(String rel)throws IOException{Path r=Path.of(rel);if(r.isAbsolute()||r.getNameCount()==0||!rel.toLowerCase(Locale.ROOT).endsWith(".md"))throw new IOException("Expected a relative Markdown path");for(Path c:r)if(c.toString().equals("..")||c.toString().startsWith("."))throw new IOException("Protected path");Path p=root.resolve(r).normalize();if(!p.startsWith(root))throw new IOException("Outside vault");for(Path q=p;!q.equals(root);q=q.getParent())if(Files.isSymbolicLink(q)||(Files.exists(q)&&!q.toRealPath().startsWith(root)))throw new IOException("Linked path outside vault");return p;}
    String rel(Path p){return root.relativize(p).toString().replace('\\','/');}
    String read(String id)throws IOException{return PortableFiles.readString(path(id));}
    // Existing UUID filenames remain stable; expose their actual headings to the reader without disk reads.
    synchronized String noteTitle(String id){
        String fallback=MarkdownNote.displayName(id);var entry=docs.get(id);
        if(entry!=null)return MarkdownNote.headingTitle(s(entry,"text"),fallback);
        try(var reader=Files.newBufferedReader(path(id))){char[] head=new char[8192];int count=reader.read(head);return count>0?MarkdownNote.headingTitle(new String(head,0,count),fallback):fallback;}catch(IOException ex){return fallback;}
    }
    synchronized Map<String,String> legacyTitles(){if(titleRevision==revision)return titleCache;var titles=new HashMap<String,String>();for(var entry:docs.entrySet()){String name=MarkdownNote.displayName(entry.getKey());if(!name.matches("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))continue;String text=s(entry.getValue(),"text");var matcher=DocumentGraph.TITLE.matcher(text.substring(0,Math.min(8192,text.length())));if(matcher.find()){String title=matcher.group(1).strip();if(!title.isBlank())titles.put(entry.getKey(),title.substring(0,Math.min(160,title.length())));}}titleCache=Map.copyOf(titles);titleRevision=revision;return titleCache;}
    synchronized void save(String id,String text,String expected)throws IOException{
        mutations.requireHealthy();Path p=path(id);
        String before=Files.exists(p)?PortableFiles.readString(p):null;
        if(expected!=null&&!Objects.equals(before,expected))throw new IOException("Note changed externally. Reopen before saving.");
        if(!mutations.captureEditorWrite(rel(p),before,text))atomic(p,text);
        reindexChanged(List.of(id));
    }
    synchronized void create(String id,String text)throws IOException{createUnindexed(id,text);reindexChanged(List.of(id));}
    synchronized void createUnindexed(String id,String text)throws IOException{
        mutations.requireHealthy();Path p=path(id);if(Files.exists(p))throw new IOException("Note already exists");
        if(!mutations.captureEditorWrite(rel(p),null,text))atomic(p,text);
        invalidateInventory();
    }
    synchronized List<String> notes(boolean prompts)throws IOException{
        if(inventory==null||System.nanoTime()-inventoryAt>=INVENTORY_TTL){inventory=scanNotes(true);inventoryAt=System.nanoTime();}
        return prompts?inventory:inventory.stream().filter(p->!p.startsWith("Prompts/")).toList();
    }
    /** Destructive operations must not rely on the ten-second inventory cache. */
    synchronized List<String> freshNotes(boolean prompts)throws IOException{
        inventory=scanNotes(true);inventoryAt=System.nanoTime();
        return prompts?inventory:inventory.stream().filter(p->!p.startsWith("Prompts/")).toList();
    }
    private void invalidateInventory(){inventory=null;}
    private List<String> scanNotes(boolean prompts)throws IOException{var out=new ArrayList<String>();Files.walkFileTree(root,new SimpleFileVisitor<Path>(){public FileVisitResult preVisitDirectory(Path d,BasicFileAttributes a){return !d.equals(root)&&(d.getFileName().toString().startsWith(".")||(!prompts&&d.equals(root.resolve("Prompts"))))?FileVisitResult.SKIP_SUBTREE:FileVisitResult.CONTINUE;}public FileVisitResult visitFile(Path p,BasicFileAttributes a){if(a.isRegularFile()&&!p.getFileName().toString().startsWith(".")&&p.toString().toLowerCase(Locale.ROOT).endsWith(".md"))out.add(rel(p));return FileVisitResult.CONTINUE;}});Collections.sort(out);return List.copyOf(out);}
    static List<Map<String,Object>> tokens(String text){var a=new ArrayList<Map<String,Object>>();TextTokens.positioned(text,(term,start,end)->a.add(obj("term",term,"start",start,"end",end,"position",a.size())));return a;}
    static String bucket(String t){return !t.isEmpty()&&t.charAt(0)>='a'&&t.charAt(0)<='z'?t.substring(0,1):"other";}
    static String hash(String t){return PortableHost.sha256(t);}
    private static String stamp(BasicFileAttributes a){return a.size()+"|"+a.lastModifiedTime()+"|"+Objects.toString(a.fileKey(),"");}
    private String stamp(String id)throws IOException{return stamp(Files.readAttributes(path(id),BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS));}
    private Map<String,Object> scanStamps()throws IOException{
        var found=new TreeMap<String,Object>();var all=new ArrayList<String>();
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult preVisitDirectory(Path d,BasicFileAttributes a){return !d.equals(root)&&d.getFileName().toString().startsWith(".")?FileVisitResult.SKIP_SUBTREE:FileVisitResult.CONTINUE;}
            @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a){
                if(a.isRegularFile()&&!p.getFileName().toString().startsWith(".")&&p.toString().toLowerCase(Locale.ROOT).endsWith(".md")){
                    String id=rel(p);all.add(id);if(!id.startsWith("Prompts/"))found.put(id,stamp(a));
                }
                return FileVisitResult.CONTINUE;
            }
        });Collections.sort(all);inventory=List.copyOf(all);inventoryAt=System.nanoTime();return found;
    }
    /** Reuse the committed generation; compare metadata before trusting any cached document.
        Old generations without stamps are verified against source text once. */
    synchronized void openIndex()throws IOException{
        if(opened)return;
        if(!Files.isRegularFile(index.resolve("manifest.json"))){reindex();return;}
        try{
            Path gen=generation();var manifest=Json.read(gen.resolve("documents.json"));
            var live=scanStamps();var saved=Files.isRegularFile(gen.resolve("stamps.json"))?Json.read(gen.resolve("stamps.json")):obj();
            Map<String,Map<String,Object>> cached=Map.of();
            try{cached=IndexWarmCache.load(index.resolve("warm-index.bin"),gen.getFileName().toString(),manifest).docs();warmGeneration=gen.getFileName().toString();}
            catch(IOException|RuntimeException ignored){warmGeneration="";}
            var fresh=new TreeMap<String,Map<String,Object>>();
            var verified=new TreeMap<String,Object>();var changed=new LinkedHashSet<String>();
            for(var entry:manifest.entrySet()){
                String id=entry.getKey();
                if(!Objects.equals(entry.getValue(),hash(id)))throw new IOException("Invalid cached document identity");
                var record=cached.get(id);if(record==null)record=Json.read(gen.resolve("documents").resolve(entry.getValue()+".json"));
                if(!id.equals(s(record,"path"))||!(record.get("tokens") instanceof List<?>))throw new IOException("Invalid cached document");
                fresh.put(id,record);
                Object now=live.get(id);
                if(now!=null&&(Objects.equals(now,saved.get(id))||!saved.containsKey(id)&&s(record,"text").equals(read(id))&&now.equals(stamp(id))))verified.put(id,now);
                else changed.add(id);
            }
            for(String id:live.keySet())if(!fresh.containsKey(id))changed.add(id);
            docs.clear();docs.putAll(fresh);stamps=verified;termCache.clear();currentGeneration=gen;opened=true;revision++;
            if(!changed.isEmpty())reindexChanged(changed);
            else if(!saved.equals(verified))write(gen.resolve("stamps.json"),verified);
            publishSnapshots();checkedAt=System.nanoTime();
        }catch(IOException|RuntimeException ex){opened=false;currentGeneration=null;termCache.clear();reindex();}
    }
    /** A single best-effort write, outside the vault monitor. The generation
        header prevents stale snapshots from being used after a crash or edit. */
    void saveWarmCache(){
        final String generation;final Map<String,Map<String,Object>> snapshot;
        synchronized(this){
            if(!opened||currentGeneration==null||warmSaving)return;
            generation=currentGeneration.getFileName().toString();
            if(generation.equals(warmGeneration))return;
            warmSaving=true;snapshot=new TreeMap<>(docs);
        }
        try{IndexWarmCache.save(index.resolve("warm-index.bin"),generation,snapshot);synchronized(this){warmGeneration=generation;}}
        catch(IOException|RuntimeException ignored){}
        finally{synchronized(this){warmSaving=false;}}
    }
    synchronized void refreshIndexIfNeeded()throws IOException{
        if(!opened){openIndex();return;}
        if(System.nanoTime()-checkedAt<INVENTORY_TTL)return;
        reconcileIndex();
    }
    synchronized void reconcileIndex()throws IOException{
        if(!opened){openIndex();return;}
        var live=scanStamps();var changed=new LinkedHashSet<String>();
        for(String id:live.keySet())if(!Objects.equals(live.get(id),stamps.get(id)))changed.add(id);
        for(String id:docs.keySet())if(!live.containsKey(id))changed.add(id);
        if(!changed.isEmpty())reindexChanged(changed);
        checkedAt=System.nanoTime();
    }
    record GraphInput(long revision,Map<String,String> texts,Map<String,Object> stamps,Map<String,String> fingerprints){}
    /** Postings may warm many times within one document generation. Reuse the
        published immutable document map until a document snapshot changes. */
    private void publishSearchView(boolean documentsChanged){
        SearchView prior=searchView;
        var documents=documentsChanged||prior==null?Map.copyOf(docs):prior.documents();
        searchView=new SearchView(documents,Map.copyOf(termCache));
    }
    private void publishSnapshots(){
        var texts=new TreeMap<String,String>();var fingerprints=new HashMap<String,String>();GraphInput prior=graphSnapshot;
        docs.forEach((id,doc)->{String raw=s(doc,"text");texts.put(id,raw);String hash=prior!=null&&prior.texts().get(id)==raw?prior.fingerprints().get(id):null;fingerprints.put(id,hash==null?Vault.hash(raw):hash);});
        graphSnapshot=new GraphInput(revision,Collections.unmodifiableMap(texts),Map.copyOf(stamps),Map.copyOf(fingerprints));
        publishSearchView(true);
    }
    GraphInput graphInput()throws IOException{
        var snapshot=graphSnapshot;if(snapshot!=null)return snapshot;
        synchronized(this){if(!opened)openIndex();if(graphSnapshot==null)publishSnapshots();return graphSnapshot;}
    }
    long revision(){var snapshot=graphSnapshot;return snapshot==null?0:snapshot.revision();}
    synchronized void reindex()throws IOException{var fresh=new TreeMap<String,Map<String,Object>>();var inv=new TreeMap<String,Map<String,Object>>();var manifest=obj();var freshStamps=new TreeMap<String,Object>();Path gen=index.resolve("gen-"+UUID.randomUUID());Files.createDirectories(gen.resolve("terms"));Files.createDirectories(gen.resolve("documents"));try{for(String id:scanNotes(false)){String stampBefore=stamp(id);String tx=read(id);if(stampBefore.equals(stamp(id)))freshStamps.put(id,stampBefore);var ts=tokens(tx);var rec=obj("id",hash(id),"path",id,"text",tx,"tokens",ts);fresh.put(id,rec);manifest.put(id,hash(id));write(gen.resolve("documents").resolve(hash(id)+".json"),rec);for(var t:ts){String term=s(t,"term");var bm=inv.computeIfAbsent(bucket(term),k->obj());var by=map(bm.computeIfAbsent(term,k->obj()));list(by.computeIfAbsent(id,k->arr())).add(t.get("position"));}}for(var e:inv.entrySet())write(gen.resolve("terms").resolve(e.getKey()+".json"),e.getValue());write(gen.resolve("documents.json"),manifest);write(gen.resolve("stamps.json"),freshStamps);write(index.resolve("manifest.json"),obj("generation",gen.getFileName().toString(),"schema",1));docs.clear();docs.putAll(fresh);stamps=freshStamps;currentGeneration=gen;opened=true;termCache.clear();revision++;publishSnapshots();invalidateInventory();checkedAt=System.nanoTime();try(var stream=Files.list(index)){for(Path old:stream.filter(x->x.getFileName().toString().startsWith("gen-")&&!x.equals(gen)).toList())try(var walk=Files.walk(old)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}catch(IOException ignored){}}}catch(Exception e){throw new IOException("Index build failed",e);}}
    private static Map<String,List<Object>> postings(Map<String,Object> doc){
        var out=new TreeMap<String,List<Object>>();if(doc!=null)for(Object x:list(doc.get("tokens"))){var t=map(x);out.computeIfAbsent(s(t,"term"),k->arr()).add(t.get("position"));}return out;
    }
    private static void reuse(Path from,Path to)throws IOException{try{Files.createLink(to,from);}catch(IOException|UnsupportedOperationException ex){Files.copy(from,to);}}
    private static void deleteGeneration(Path dir){try(var walk=Files.walk(dir)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}catch(IOException ignored){}}
    /** Publish a new immutable generation, touching only changed document records and postings buckets. */
    synchronized void reindexChanged(Collection<String> ids)throws IOException{
        if(!opened){openIndex();return;}
        if(!Files.exists(index.resolve("manifest.json"))){reindex();return;}
        Path old=generation(),next=index.resolve("gen-"+UUID.randomUUID());
        var nextStamps=new TreeMap<String,Object>(stamps);
        var changed=new LinkedHashMap<String,Map<String,Object>>();var updates=new TreeMap<String,Map<String,Map<String,List<Object>>>>();
        for(String id:new LinkedHashSet<>(ids)){
            if(id.startsWith("Prompts/"))continue;
            var before=docs.get(id);Map<String,Object> after=null;
            if(Files.exists(path(id))){String stampBefore=stamp(id);String text=read(id);
                if(stampBefore.equals(stamp(id)))nextStamps.put(id,stampBefore);else nextStamps.remove(id);
                if(before!=null&&s(before,"text").equals(text))continue;after=obj("id",hash(id),"path",id,"text",text,"tokens",tokens(text));}
            else{nextStamps.remove(id);if(before==null)continue;}
            changed.put(id,after);var a=postings(before);var b=postings(after);var terms=new HashSet<>(a.keySet());terms.addAll(b.keySet());
            for(String term:terms){var prev=a.get(term);var curr=b.get(term);if(Objects.equals(prev,curr))continue;updates.computeIfAbsent(bucket(term),k->new TreeMap<>()).computeIfAbsent(term,k->new LinkedHashMap<>()).put(id,curr);}
        }
        if(changed.isEmpty()){if(!nextStamps.equals(stamps)){write(old.resolve("stamps.json"),nextStamps);stamps=nextStamps;}return;}
        boolean published=false;
        try{
            Files.createDirectories(next.resolve("terms"));Files.createDirectories(next.resolve("documents"));
            var manifest=Json.read(old.resolve("documents.json"));var updatedCache=new HashMap<String,NavigableMap<String,Object>>();
            for(var entry:manifest.entrySet())if(!changed.containsKey(entry.getKey())){String name=entry.getValue()+".json";reuse(old.resolve("documents").resolve(name),next.resolve("documents").resolve(name));}
            for(var entry:changed.entrySet()){String id=entry.getKey();if(entry.getValue()==null)manifest.remove(id);else{manifest.put(id,hash(id));write(next.resolve("documents").resolve(hash(id)+".json"),entry.getValue());}}
            try(var paths=Files.list(old.resolve("terms"))){for(Path f:paths.toList()){String name=f.getFileName().toString();if(!updates.containsKey(name.substring(0,name.length()-5)))reuse(f,next.resolve("terms").resolve(name));}}
            for(var entry:updates.entrySet()){String name=entry.getKey()+".json";Path f=old.resolve("terms").resolve(name);var cachedBucket=termCache.get(entry.getKey());var bucket=cachedBucket==null?(Files.exists(f)?Json.read(f):obj()):new TreeMap<String,Object>(cachedBucket);
                for(var term:entry.getValue().entrySet()){var previous=bucket.get(term.getKey());var by=previous==null?obj():new LinkedHashMap<String,Object>(map(previous));bucket.put(term.getKey(),by);for(var delta:term.getValue().entrySet()){if(delta.getValue()==null)by.remove(delta.getKey());else by.put(delta.getKey(),delta.getValue());}if(by.isEmpty())bucket.remove(term.getKey());}
                if(!bucket.isEmpty())write(next.resolve("terms").resolve(name),bucket);if(cachedBucket!=null)updatedCache.put(entry.getKey(),new TreeMap<>(bucket));
            }
            write(next.resolve("documents.json"),manifest);write(next.resolve("stamps.json"),nextStamps);write(index.resolve("manifest.json"),obj("generation",next.getFileName().toString(),"schema",1));published=true;
            changed.forEach((id,doc)->{if(doc==null)docs.remove(id);else docs.put(id,doc);});stamps=nextStamps;currentGeneration=next;termCache.putAll(updatedCache);revision++;publishSnapshots();invalidateInventory();deleteGeneration(old);
        }finally{if(!published)deleteGeneration(next);}
    }
    synchronized Path generation()throws IOException{if(currentGeneration==null)currentGeneration=index.resolve(s(Json.read(index.resolve("manifest.json")),"generation"));return currentGeneration;}
    static String excerpt(Map<String,Object> d,int pos,int margin){var ts=list(d.get("tokens"));String t=s(d,"text");if(ts.isEmpty())return t.substring(0,Math.min(240,t.length()));int start=n(map(ts.get(Math.max(0,pos-margin))),"start",0),end=n(map(ts.get(Math.min(ts.size()-1,pos+margin))),"end",t.length());return (start>0?"…":"")+t.substring(start,end)+(end<t.length()?"…":"");}
    List<Hit> search(String q,int limit)throws IOException{return search(q,limit,true);}
    /** Opportunistically warm small postings buckets without holding the vault lock during disk reads. */
    void warmSearchBuckets(){
        final Path gen;
        synchronized(this){if(!opened||currentGeneration==null)return;gen=currentGeneration;}
        long allowance=Math.min(16L*1024*1024,Runtime.getRuntime().maxMemory()/32),loadedBytes=0;
        try(var files=Files.list(gen.resolve("terms"))){
            var candidates=files.filter(p->p.getFileName().toString().endsWith(".json")).sorted(Comparator.comparingLong(p->{try{return Files.size(p);}catch(IOException ex){return Long.MAX_VALUE;}})).toList();
            for(Path file:candidates){
                if(Thread.currentThread().isInterrupted())return;
                String name=file.getFileName().toString(),key=name.substring(0,name.length()-5);
                synchronized(this){if(!gen.equals(currentGeneration))return;if(termCache.containsKey(key))continue;}
                long bytes=Files.size(file);if(bytes>allowance-loadedBytes)break;
                var terms=new TreeMap<String,Object>(Json.read(file));loadedBytes+=bytes;
                synchronized(this){if(!gen.equals(currentGeneration))return;termCache.putIfAbsent(key,terms);publishSearchView(false);}
            }
        }catch(IOException|RuntimeException ignored){/* a changed generation or cache miss is harmless */}
    }
    private NavigableMap<String,Object> searchBucket(Path gen,String term)throws IOException{
        String key=bucket(term);var cached=termCache.get(key);if(cached!=null)return cached;
        Path file=gen.resolve("terms").resolve(key+".json");
        var loaded=new TreeMap<String,Object>(Files.exists(file)?Json.read(file):obj());termCache.put(key,loaded);return loaded;
    }
    List<Hit> search(String q,int limit,boolean prefix)throws IOException{return search(q,limit,prefix,p->true);}
    List<Hit> search(String q,int limit,boolean prefix,java.util.function.Predicate<String> scope)throws IOException{
        var query=tokens(q).stream().map(t->s(t,"term")).toList();
        if(query.isEmpty()||limit==0)return List.of();
        if(limit<0)throw new IllegalArgumentException("Negative search limit");
        SearchView view=searchView;
        var required=query.stream().map(Vault::bucket).distinct().toList();
        if(view==null||!view.buckets().keySet().containsAll(required)){
            synchronized(this){
                if(!opened)openIndex();
                Path gen=generation();for(String term:query)searchBucket(gen,term);
                publishSearchView(false);view=searchView;
            }
        }
        var documents=view.documents();
        var scores=new HashMap<String,Double>();var positions=new HashMap<String,Integer>();
        for(String term:new LinkedHashSet<>(query)){
            var bm=view.buckets().get(bucket(term));
            boolean expand=prefix&&term.equals(query.get(query.size()-1));
            var entries=expand?bm.subMap(term,true,term+Character.MAX_VALUE,true).entrySet():
                bm.containsKey(term)?Map.of(term,bm.get(term)).entrySet():Collections.<Map.Entry<String,Object>>emptySet();
            for(var entry:entries){
                if(!entry.getKey().equals(term)&&!(expand&&entry.getKey().startsWith(term)))continue;
                var by=map(entry.getValue());
                double weight=Math.log(1+(documents.size()-by.size()+.5)/(by.size()+.5))*(entry.getKey().equals(term)?1:.55);
                for(var e:by.entrySet()){
                    var ps=list(e.getValue());if(ps.isEmpty())continue;
                    scores.merge(e.getKey(),weight*Math.log1p(ps.size()),Double::sum);
                    positions.putIfAbsent(e.getKey(),((Number)ps.get(0)).intValue());
                }
            }
        }
        Object first=view.buckets().get(bucket(query.get(0))).get(query.get(0));
        Map<String,Object> firstPostings=first==null?Map.of():map(first);
        record Ranked(String path,double score,int position,int count){}
        var ranked=new ArrayList<Ranked>();
        for(var e:scores.entrySet()){
            var d=documents.get(e.getKey());if(d==null)continue;
            double sc=e.getValue();int p=positions.get(e.getKey()),matchCount=1;
            var ts=list(d.get("tokens"));
            if(p<0||p>=ts.size())continue;
            if(query.size()>1&&firstPostings.containsKey(e.getKey())){
                for(Object raw:list(firstPostings.get(e.getKey()))){
                    int i=((Number)raw).intValue();if(i<0||i+query.size()>ts.size())continue;
                    boolean match=true;
                    for(int j=1;j<query.size();j++)if(!s(map(ts.get(i+j)),"term").equals(query.get(j))){match=false;break;}
                    if(match){sc+=5;p=i;matchCount=query.size();break;}
                }
            }
            ranked.add(new Ranked(e.getKey(),sc,p,matchCount));
        }
        ranked.sort(Comparator.comparingDouble(Ranked::score).reversed().thenComparing(Ranked::path));
        var hits=new ArrayList<Hit>();
        // Scope does not affect scores. Check eligibility in ranked order, stopping
        // as soon as enough authorized hits are found. In ArchiveNavigation this
        // avoids filesystem validation for the entire matching population.
        for(var row:ranked){
            if(hits.size()>=limit)break;
            if(!scope.test(row.path()))continue;
            var d=documents.get(row.path());var ts=list(d.get("tokens"));String text=s(d,"text");int p=row.position();
            int start=n(map(ts.get(p)),"start",0),end=n(map(ts.get(Math.min(ts.size()-1,p+row.count()-1))),"end",start);
            hits.add(new Hit(row.path(),excerpt(d,p,13),row.score(),start,text.substring(start,end)));
        }
        return List.copyOf(hits);
    }
    /** Compact JSON-only document snapshot for the concordance. */
    private record ConcordanceDoc(String text,int[] starts,int[] ends) {
        static ConcordanceDoc load(Path file)throws IOException {
            var d=Json.read(file);var ts=list(d.get("tokens"));int[] starts=new int[ts.size()],ends=new int[ts.size()];
            for(int i=0;i<ts.size();i++){var token=map(ts.get(i));starts[i]=n(token,"start",0);ends[i]=n(token,"end",0);}
            return new ConcordanceDoc(s(d,"text"),starts,ends);
        }
        String around(int pos){if(pos<0||pos>=starts.length)return "";int a=starts[Math.max(0,pos-7)],b=ends[Math.min(ends.length-1,pos+7)];return (a>0?"…":"")+text.substring(a,b)+(b<text.length()?"…":"");}
    }
    static final Pattern SPACE=Pattern.compile("\\s+");
    synchronized void concordance()throws IOException {concordance(()->false,message->{});}
    synchronized void concordance(java.util.function.BooleanSupplier cancelled,java.util.function.Consumer<String> progress)throws IOException {
        if(!opened)openIndex();Path gen=generation(),output=index.resolve("concordance.md");
        var manifest=Json.read(gen.resolve("documents.json"));var cache=new HashMap<String,ConcordanceDoc>();
        Path temp=Files.createTempFile(index,".concordance-",".tmp");
        try {
            List<Path> buckets;try(var paths=Files.list(gen.resolve("terms"))){buckets=paths.sorted().toList();}
            try(var out=Files.newBufferedWriter(temp,StandardCharsets.UTF_8)){
                int i=0;for(Path bucket:buckets){checkExport(cancelled);progress.accept("Exporting term bucket "+(++i)+" of "+buckets.size()+" · "+bucket.getFileName());
                    for(var e:new TreeMap<>(Json.read(bucket)).entrySet()){
                        checkExport(cancelled);out.write("# "+e.getKey()+"\n\n");
                        for(var d:map(e.getValue()).entrySet()){
                            checkExport(cancelled);String id=d.getKey();var rec=cache.get(id);
                            if(rec==null){rec=ConcordanceDoc.load(gen.resolve("documents").resolve(manifest.get(id)+".json"));cache.put(id,rec);}
                            String prefix="- "+markdownLink(".chatterbox/indexes/concordance.md",id,id)+": ";
                            int count=0;for(Object position:list(d.getValue())){if((count++&255)==0)checkExport(cancelled);out.write(prefix);out.write(SPACE.matcher(rec.around(((Number)position).intValue())).replaceAll(" "));out.newLine();}
                        }out.newLine();
                    }
                }
            }
            checkExport(cancelled);progress.accept("Saving concordance…");
            try(var channel=java.nio.channels.FileChannel.open(temp,StandardOpenOption.WRITE)){channel.force(true);}
            checkExport(cancelled);Files.move(temp,output,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {Files.deleteIfExists(temp);}
    }
    static void checkExport(java.util.function.BooleanSupplier cancelled)throws java.io.InterruptedIOException {if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("Concordance export cancelled");}
    synchronized Set<String> links(String id)throws IOException{var all=new HashSet<>(notes(false));var aliases=WikipediaLinks.aliases(root);var out=new TreeSet<String>();Matcher m=LINK.matcher(read(id));while(m.find()){boolean wiki=m.group(1)!=null;String t=wiki?m.group(1):m.group(2).split("#",2)[0];var article=WikipediaLinks.article(t);if(article!=null){String imported=WikipediaLinks.resolve(article,all,aliases);if(imported!=null)out.add(imported);continue;}if(t.isBlank()||t.contains(":"))continue;try{t=java.net.URLDecoder.decode(t.replace("+","%2B"),StandardCharsets.UTF_8);if(!t.endsWith(".md")){if(!wiki)continue;t+=".md";}Path parent=Path.of(id).getParent();String r=(parent==null?Path.of(t):parent.resolve(t)).normalize().toString().replace('\\','/');if(!wiki&&all.contains(r))out.add(r);else if(all.contains(t))out.add(t);else if(all.contains(r))out.add(r);else if(wiki){String basename=Path.of(t).getFileName().toString();var matches=all.stream().filter(x->Path.of(x).getFileName().toString().equals(basename)).toList();if(matches.size()==1)out.add(matches.get(0));}}catch(Exception ignored){}}return out;}
    static String markdownLink(String from,String to,String label){Path p=Path.of(from).getParent();Path relative=(p==null?Path.of(""):p).relativize(Path.of(to));String target=relative.toString().replace('\\','/');try{target=new URI(null,null,target,null).toASCIIString().replace("(","%28").replace(")","%29");}catch(Exception ignored){}return "["+label.replace("[","\\[").replace("]","\\]")+"]("+target+")";}
    synchronized void addLink(String from,String to)throws IOException{mutations.requireHealthy();if(from.equals(to)||links(from).contains(to))return;String t=read(from),next=t+"\n\n"+markdownLink(from,to,noteTitle(to))+"\n";Path p=path(from);if(!mutations.captureEditorWrite(rel(p),t,next))atomic(p,next);}
    static String html(String t){return t.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");}
}
