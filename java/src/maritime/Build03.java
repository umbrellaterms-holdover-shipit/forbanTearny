package maritime;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.*;

/** Build 03 persistence, local filesystem catalogue and competitive geology. */
final class Build03 {
    // One native world at a time, but multiple sessions per JVM.
    static Path DATA,ROOT,CURRENT,EXCLUDED;
    static { resetPaths(); }
    static void resetPaths(){
        DATA=Path.of(System.getProperty("maritime.data",
            Path.of(System.getenv().getOrDefault("LOCALAPPDATA",System.getProperty("user.home")),
                "MaritimeAge","build03").toString())).toAbsolutePath().normalize();
        ROOT=Path.of(System.getProperty("maritime.root",
            System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?
                Path.of(System.getProperty("user.home")).getRoot().toString():System.getProperty("user.home"))).toAbsolutePath().normalize();
        CURRENT=DATA.resolve("current");
        EXCLUDED=Path.of(System.getProperty("maritime.excludeRoot",DATA.toString())).toAbsolutePath().normalize();
        catalog=null;playable=null;
    }
    static final int START_MATERIALS=24, SOLID_TARGET=12500;
    static List<Entry> catalog;
    static List<Entry> playable;
    static final long START_BYTES=Long.getLong("maritime.regionBytes",128L*1024*1024);
    static final class NoMaterials extends IOException{NoMaterials(String message){super(message);}}
    record Entry(Path path,long size){}
    record Session(MaritimeAge.World world,MaritimeInventory inventory){}
    static void atomic(Path tmp,Path dst)throws IOException{
        try{Files.move(tmp,dst,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
        catch(AtomicMoveNotSupportedException ex){Files.move(tmp,dst,StandardCopyOption.REPLACE_EXISTING);}
    }
    static int active()throws IOException{
        if(!Files.exists(CURRENT))return -1;
        String s=Files.readString(CURRENT).strip();if(!s.equals("0")&&!s.equals("1"))throw new IOException("Invalid save pointer: "+CURRENT);
        return Integer.parseInt(s);
    }
    static Path slot(int i){return DATA.resolve("slot-"+i);}
    interface ExtraSnapshot{void write(Path dir)throws IOException;}
    static void save(MaritimeAge.World w,MaritimeInventory inv)throws IOException{save(w,inv,null);}
    static void save(MaritimeAge.World w,MaritimeInventory inv,ExtraSnapshot extra)throws IOException{
        Files.createDirectories(DATA);
        int previous=active(),next=previous==0?1:0;
        backupBeforePrototype5(previous);
        backupBeforeShapedAssemblies(previous);
        backupBeforeConnections(previous);
        backupBeforeArticulation(previous);
        Path dir=Files.createDirectories(slot(next));
        w.save(dir.resolve("world.ma3"));inv.save(dir.resolve("inventory.ma3"));
        if(extra!=null)extra.write(dir);else Files.deleteIfExists(dir.resolve("physics.ma4"));
        Path tmp=DATA.resolve("current.tmp");Files.writeString(tmp,Integer.toString(next));atomic(tmp,CURRENT);
        System.out.println("Saved "+Instant.now()+" | "+dir+" | "+w.cells.hashCode());
    }
    /** Preserve the original active snapshot before Prototype 4 changes inventory/objects.
     * Genome and region files are immutable and remain in the original store. */
    static void backupBeforePrototype4()throws IOException{
        int i=active();if(i<0||Files.exists(slot(i).resolve("physics.ma4")))return;
        Path backup=DATA.resolve("prototype03-backup");if(Files.exists(backup.resolve("current")))return;
        Path dir=Files.createDirectories(backup.resolve("slot-"+i));
        Files.copy(slot(i).resolve("world.ma3"),dir.resolve("world.ma3"),StandardCopyOption.REPLACE_EXISTING);
        Files.copy(slot(i).resolve("inventory.ma3"),dir.resolve("inventory.ma3"),StandardCopyOption.REPLACE_EXISTING);
        Path tmp=backup.resolve("current.tmp");Files.writeString(tmp,Integer.toString(i));atomic(tmp,backup.resolve("current"));
        System.out.println("Prototype 03 snapshot backed up: "+backup);
    }
    /** The composite stock is now authoritative inventory data. Preserve the
     * pre-upgrade snapshot before writing either alternating save slot. */
    static void backupBeforePrototype5(int i)throws IOException{
        if(i<0)return;Path source=slot(i),inventory=source.resolve("inventory.ma3");
        if(!Files.isRegularFile(inventory))return;
        try(var in=new DataInputStream(Files.newInputStream(inventory))){if(in.readInt()==0x4D414936)return;}
        Path backup=DATA.resolve("prototype04-backup");
        if(Files.exists(backup.resolve("current")))return;
        Path dir=Files.createDirectories(backup.resolve("slot-"+i));
        for(String name:List.of("world.ma3","inventory.ma3","physics.ma4"))if(Files.isRegularFile(source.resolve(name)))Files.copy(source.resolve(name),dir.resolve(name),StandardCopyOption.REPLACE_EXISTING);
        Path tmp=backup.resolve("current.tmp");Files.writeString(tmp,Integer.toString(i));atomic(tmp,backup.resolve("current"));
        System.out.println("Prototype 04 snapshot backed up: "+backup);
    }
    static void backupBeforeShapedAssemblies(int i)throws IOException{
        if(i<0)return;Path source=slot(i),physics=source.resolve("physics.ma4"),inventory=source.resolve("inventory.ma3");
        if(!Files.isRegularFile(physics)||!Files.isRegularFile(inventory))return;
        try(var in=new DataInputStream(Files.newInputStream(physics))){if(in.readInt()!=0x4d415034)return;}
        try(var in=new DataInputStream(Files.newInputStream(inventory))){if(in.readInt()!=0x4D414936)return;}
        Path backup=DATA.resolve("prototype051-backup");if(Files.exists(backup.resolve("current")))return;
        Path dir=Files.createDirectories(backup.resolve("slot-"+i));
        for(String name:List.of("world.ma3","inventory.ma3","physics.ma4"))Files.copy(source.resolve(name),dir.resolve(name),StandardCopyOption.REPLACE_EXISTING);
        Path tmp=backup.resolve("current.tmp");Files.writeString(tmp,Integer.toString(i));atomic(tmp,backup.resolve("current"));
        System.out.println("Prototype 5.1 snapshot backed up: "+backup);
    }
    static void backupBeforeConnections(int i)throws IOException{
        if(i<0)return;Path source=slot(i),physics=source.resolve("physics.ma4");
        if(!Files.isRegularFile(physics))return;
        try(var in=new DataInputStream(Files.newInputStream(physics))){if(in.readInt()!=0x4d415035)return;}
        Path backup=DATA.resolve("prototype052-backup");if(Files.exists(backup.resolve("current")))return;
        Path dir=Files.createDirectories(backup.resolve("slot-"+i));
        for(String name:List.of("world.ma3","inventory.ma3","physics.ma4"))Files.copy(source.resolve(name),dir.resolve(name),StandardCopyOption.REPLACE_EXISTING);
        Path tmp=backup.resolve("current.tmp");Files.writeString(tmp,Integer.toString(i));atomic(tmp,backup.resolve("current"));
    }
    static void backupBeforeArticulation(int i)throws IOException{
        if(i<0)return;Path source=slot(i),physics=source.resolve("physics.ma4");
        if(!Files.isRegularFile(physics))return;
        try(var in=new DataInputStream(Files.newInputStream(physics))){if(in.readInt()!=0x4d415036)return;}
        Path backup=DATA.resolve("prototype053-backup");if(Files.exists(backup.resolve("current")))return;
        Path dir=Files.createDirectories(backup.resolve("slot-"+i));
        for(String name:List.of("world.ma3","inventory.ma3","physics.ma4"))Files.copy(source.resolve(name),dir.resolve(name),StandardCopyOption.REPLACE_EXISTING);
        Path tmp=backup.resolve("current.tmp");Files.writeString(tmp,Integer.toString(i));atomic(tmp,backup.resolve("current"));
    }
    static Session load()throws IOException{
        int i=active();if(i<0)throw new IOException("No active world");
        Path dir=slot(i);var w=MaritimeAge.World.load(dir.resolve("world.ma3"));
        if(!Files.isRegularFile(dir.resolve("inventory.ma3")))throw new IOException("Missing inventory snapshot: "+dir);
        var inv=MaritimeInventory.load(dir.resolve("inventory.ma3"),w);
        System.out.println("Loaded "+dir+" | "+w.cells.hashCode());
        return new Session(w,inv);
    }
    static void cancelled(StartupSurvey.Stats survey){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();if(survey!=null)survey.cancel.check();}
    static List<Entry> catalogue()throws IOException{return catalogue(null);}
    static List<Entry> catalogue(StartupSurvey.Stats survey)throws IOException{
        cancelled(survey);Files.createDirectories(DATA);Path cache=DATA.resolve("catalogue.bin");
        if(Files.isRegularFile(cache)){
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(cache)))){
                if(in.readInt()==0x4D414333&&in.readUTF().equals(ROOT.toString())){
                    int n=in.readInt();if(n<0||n>20_000_000)throw new IOException("Invalid catalogue count");
                    var entries=new ArrayList<Entry>(n);
                    if(survey!=null)survey.phase("Reading saved catalogue",n,false);
                    for(int i=0;i<n;i++){
                        cancelled(survey);Entry e=new Entry(Path.of(in.readUTF()),in.readLong());
                        Survey06.validateEntry(e.path,e.size,ROOT,EXCLUDED);entries.add(e);
                        if(survey!=null)survey.file(e.path,e.size);
                    }
                    if(in.read()!=-1)throw new IOException("Unexpected trailing catalogue data");
                    cancelled(survey);System.out.println("Catalogue: "+n+" files from "+ROOT);return entries;
                }
            }catch(java.util.concurrent.CancellationException ex){throw ex;}
            catch(IOException|RuntimeException ex){if(Files.exists(CURRENT))throw new IOException("Saved world catalogue cannot be read; refusing to regenerate it.",ex);System.err.println("Rebuilding catalogue: "+ex.getMessage());}
        }
        if(Files.exists(CURRENT))throw new IOException("Saved world catalogue is missing or belongs to another root; refusing to regenerate it.");
        if(survey!=null){survey.reset();survey.phase("Surveying your filesystem",-1,true);}
        System.out.println("Scanning "+ROOT+" (metadata only; read-only)");
        var entries=new ArrayList<Entry>();var dirs=new HashSet<Path>();int[] errors={0};
        Files.walkFileTree(ROOT,EnumSet.noneOf(FileVisitOption.class),Integer.MAX_VALUE,new SimpleFileVisitor<Path>(){
            public FileVisitResult preVisitDirectory(Path d,BasicFileAttributes attrs){
                cancelled(survey);
                try{
                    Path abs=d.toAbsolutePath().normalize();
                    if((abs.startsWith(DATA)||abs.startsWith(EXCLUDED))||attrs.isOther()||attrs.isSymbolicLink()||Files.isSymbolicLink(d))return FileVisitResult.SKIP_SUBTREE;
                    Path real=d.toRealPath();if(!abs.equals(real)||!dirs.add(real))return FileVisitResult.SKIP_SUBTREE;
                    if(survey!=null)survey.directory(abs);
                    return FileVisitResult.CONTINUE;
                }catch(IOException|SecurityException ex){errors[0]++;if(survey!=null)survey.error();return FileVisitResult.SKIP_SUBTREE;}
            }
            public FileVisitResult visitFile(Path p,BasicFileAttributes attrs){
                cancelled(survey);
                if(attrs.isRegularFile()&&!attrs.isSymbolicLink()&&!attrs.isOther()&&Survey06.inside(p,ROOT,EXCLUDED)){
                    Entry e=new Entry(p.toAbsolutePath().normalize(),attrs.size());entries.add(e);
                    if(survey!=null)survey.file(e.path,e.size);
                    if(entries.size()%50000==0)System.out.println("Catalogued "+entries.size()+" files");
                }
                return FileVisitResult.CONTINUE;
            }
            public FileVisitResult visitFileFailed(Path p,IOException ex){cancelled(survey);errors[0]++;if(survey!=null)survey.error();return FileVisitResult.CONTINUE;}
            public FileVisitResult postVisitDirectory(Path p,IOException ex){cancelled(survey);if(ex!=null){errors[0]++;if(survey!=null)survey.error();}return FileVisitResult.CONTINUE;}
        });
        if(survey!=null)survey.phase("Organizing the directory landscape",-1,true);
        cancelled(survey);entries.sort(Comparator.comparing(e->e.path.toString()));
        cancelled(survey);
        if(survey!=null)survey.phase("Writing the local catalogue",-1,true);
        Path tmp=Files.createTempFile(DATA,"catalogue-",".tmp");
        try{
            try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))){
                out.writeInt(0x4D414333);out.writeUTF(ROOT.toString());out.writeInt(entries.size());
                for(Entry e:entries){cancelled(survey);out.writeUTF(e.path.toString());out.writeLong(e.size);}
            }
            cancelled(survey);atomic(tmp,cache);
        }finally{Files.deleteIfExists(tmp);}
        System.out.println("Catalogue: "+entries.size()+" files; "+errors[0]+" inaccessible entries");
        return entries;
    }
    static String group(Entry e){
        Path p=ROOT.relativize(e.path);int depth=Math.min(2,Math.max(0,p.getNameCount()-1));
        return depth==0?"":p.subpath(0,depth).toString();
    }
    record Founder(int id,int x,int z){}
    record Event(int cell,int founder,double time){}
    static List<Entry> playableEntries(List<Entry> entries){
        var result=new ArrayList<Entry>();
        for(var e:entries){String p=e.path.toString().toLowerCase(Locale.ROOT);
            if(p.contains("onedrive")||p.contains("dropbox")||p.endsWith("pagefile.sys")||p.endsWith("hiberfil.sys")||p.endsWith("swapfile.sys"))continue;
            result.add(e);
        }
        return result;
    }
    static void ensureCatalogue()throws IOException{ensureCatalogue(null);}
    static void ensureCatalogue(StartupSurvey.Stats survey)throws IOException{
        if(catalog==null){catalog=catalogue(survey);if(survey!=null)survey.phase("Preparing geological regions",-1,false);playable=playableEntries(catalog);}
    }
    static int provinces(){return (playable.size()+START_MATERIALS-1)/START_MATERIALS;}
    static int regions(){return Geography06.regionCount(provinces());}
    record Province(List<MaritimeAge.Material> materials,Geography06.Plan plan,String note){}
    // Keep only derived material profiles, paths and geometric coefficients.
    // No original file contents are cached or copied.
    static final Map<List<Entry>,Province> provinceCache=new LinkedHashMap<>(32,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<List<Build03.Entry>,Province> e){return size()>32;}
    };
    static MaritimeAge.World generate(List<Entry> entries)throws IOException{
        var w=new MaritimeAge.World();w.rhombic=true;w.region=Geography06.center(0);populate(w,entries);return w;
    }
    static Province provincePlan(List<Entry> entries,StartupSurvey.Stats survey)throws IOException{
        cancelled(survey);var key=List.copyOf(entries);
        synchronized(provinceCache){var cached=provinceCache.get(key);if(cached!=null)return cached;}
        var materials=new MaritimeAge.World();var ids=new ArrayList<Integer>();long bytes=0;
        var groups=new TreeMap<String,List<Entry>>();
        for(Entry e:entries){
            String p=e.path.toString().toLowerCase(Locale.ROOT);
            if(p.contains("onedrive")||p.contains("dropbox")||p.endsWith("pagefile.sys")||p.endsWith("hiberfil.sys")||p.endsWith("swapfile.sys"))continue;
            groups.computeIfAbsent(group(e),k->new ArrayList<>()).add(e);
        }
        for(var bucket:groups.values()){
            bucket.sort(Comparator.comparingLong(Entry::size).thenComparing(e->e.path.toString()));
            for(int attempt=0;attempt<Math.min(bucket.size(),96)&&ids.size()<START_MATERIALS;attempt++){
                cancelled(survey);if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                Entry e=bucket.get((int)((long)attempt*bucket.size()/Math.min(bucket.size(),96)));
                try{
                    if(!Files.isRegularFile(e.path,LinkOption.NOFOLLOW_LINKS)||!e.path.toRealPath().equals(e.path)||Files.size(e.path)>START_BYTES-bytes)continue;
                    Genome genome=Genome.importFile(e.path);
                    if(genome.size>START_BYTES-bytes)continue;
                    int id=materials.add(genome,e.path.getFileName().toString());
                    if(!ids.contains(id)){ids.add(id);bytes+=genome.size;}
                }catch(IOException|SecurityException ex){System.err.println("Skipped inaccessible material: "+ex.getClass().getSimpleName());}
            }
        }
        if(ids.isEmpty())throw new NoMaterials("No importable files within province budget. Catalogue retained.");
        var result=new Province(List.copyOf(materials.materials.subList(1,materials.materials.size())),
            Geography06.plan(materials,ids),entries.size()+" province files; "+ids.size()+" competing materials; "+groups.size()+" directory groups");
        synchronized(provinceCache){
            var existing=provinceCache.get(key);if(existing!=null)return existing;
            provinceCache.put(key,result);return result;
        }
    }
    static void populate(MaritimeAge.World w,List<Entry> entries)throws IOException{populate(w,entries,null);}
    static void populate(MaritimeAge.World w,List<Entry> entries,StartupSurvey.Stats survey)throws IOException{
        var province=provincePlan(entries,survey);
        int[] ids=new int[province.materials().size()+1];int i=1;
        for(var m:province.materials())ids[i++]=w.add(m.genome,m.name);
        var lobes=new ArrayList<Geography06.Lobe>();
        for(var l:province.plan().lobes())lobes.add(new Geography06.Lobe(ids[l.material()],l.x(),l.y(),l.z(),l.rx(),l.ry(),l.rz(),l.bias(),l.phase()));
        Geography06.generate(w,new Geography06.Plan(List.copyOf(lobes),province.plan().caves()),survey);
        cancelled(survey);w.sourceNote=w.cells.pageCount()==0?"Ocean: outside geological growth":province.note();
        System.out.println(w.sourceNote);
    }
    static void grow(MaritimeAge.World w,List<Founder> founders,int target)throws IOException{grow(w,founders,target,null);}
    static void grow(MaritimeAge.World w,List<Founder> founders,int target,StartupSurvey.Stats survey)throws IOException{
        var q=new PriorityQueue<Event>(Comparator.comparingDouble(Event::time).thenComparingInt(Event::founder).thenComparingInt(Event::cell));
        var rngs=new ArrayList<Genome.Keflex>();
        var axes=new ArrayList<Integer>();var origins=new HashSet<Integer>();
        try{
            for(int i=0;i<founders.size();i++){
                Founder f=founders.get(i);var rng=new Genome.Keflex(w.materials.get(f.id).genome,0);rngs.add(rng);
                int y=MaritimeAge.WATER-1+rng.choose(3);
                axes.add(rng.choose(12));
                int origin=MaritimeAge.idx(f.x,y,f.z);
                // Avoid colliding founders, including identical or constant byte streams.
                for(int step=0;!origins.add(origin)&&step<MaritimeAge.W*MaritimeAge.D;step++){
                    int x=2+Math.floorMod(f.x-2+step,MaritimeAge.W-4);
                    int z=2+Math.floorMod(f.z-2+step/(MaritimeAge.W-4),MaritimeAge.D-4);
                    origin=MaritimeAge.idx(x,y,z);
                }
                q.add(new Event(origin,i,0));
            }
            int occupied=0;
            while(!q.isEmpty()&&occupied<target){
                cancelled(survey);
                Event e=q.remove();if(w.cells.get(e.cell)!=0)continue;
                Founder f=founders.get(e.founder);var rng=rngs.get(e.founder);
                var t=w.materials.get(f.id).genome.traits;
                w.cells.set(e.cell,f.id);occupied++;
                for(int d=0;d<12;d++){
                    int j=RhombicMesh.neighbor(e.cell,d);if(j<0||w.cells.get(j)!=0)continue;
                    int x=MaritimeAge.x(j),y=MaritimeAge.y(j),z=MaritimeAge.z(j);
                    if(x<1||z<1||x>=MaritimeAge.W-1||z>=MaritimeAge.D-1||y>=MaritimeAge.H-3)continue;
                    double distance=Math.hypot(x-f.x,z-f.z);
                    // No precomputed island silhouette. Growth slows with distance and elevation.
                    double cost=(.4+1.6*rng.random())/(.2+t.spread());
                    cost*=1+distance*(.025+.08*(1-t.branch()));
                    if(d>=4&&d<8)cost*=1.8+2*(1-t.vertical())+.35*Math.max(0,y-MaritimeAge.WATER);
                    if(d>=8)cost*=.65;
                    // Directional bias and local cohesion distinguish branching
                    // material from compact deposits without assigning fixed rarity.
                    double alignment=Math.abs(RhombicMesh.dot(RhombicMesh.normal(d),RhombicMesh.normal(axes.get(e.founder))));
                    cost*=1+1.7*t.branch()*(1-alignment);
                    int attached=0;for(int k=0;k<12;k++){int neighbor=RhombicMesh.neighbor(j,k);if(neighbor>=0&&w.cells.get(neighbor)==f.id)attached++;}
                    cost*=1+(t.branch()-.5)*.12*Math.min(5,attached-1);
                    q.add(new Event(j,e.founder,e.time+Math.max(.01,cost)));
                }
            }
        }finally{for(var r:rngs)r.close();}
    }
    static List<Entry> regionFiles(int region){
        int from=Geography06.province(region)*START_MATERIALS;if(from>=playable.size())return List.of();return playable.subList(from,Math.min(playable.size(),from+START_MATERIALS));
    }
    // Inactive regions are immutable snapshots. The main two-slot save commits
    // their references together with the shared material table and inventory.
    static Path regionStore()throws IOException{return Files.createDirectories(DATA.resolve("regions"));}
    static String archive(MaritimeAge.World w)throws IOException{
        Path tmp=Files.createTempFile(regionStore(),"region-",".tmp");
        try{
            var digest=Genome.digest();
            try(var out=new DataOutputStream(new BufferedOutputStream(new java.security.DigestOutputStream(Files.newOutputStream(tmp),digest)))){
                out.writeUTF(w.sourceNote);w.cells.write(out);
                out.writeInt(w.crops.size());for(var c:w.crops.values()){out.writeInt(c.cell);out.writeInt(c.material);out.writeDouble(c.growth);}
            }
            String hash=HexFormat.of().formatHex(digest.digest());Path dst=regionStore().resolve(hash);
            if(!Files.exists(dst))atomic(tmp,dst);return hash;
        }finally{Files.deleteIfExists(tmp);}
    }
    static void restoreRegion(MaritimeAge.World w,String hash)throws IOException{
        if(!hash.matches("[0-9a-f]{64}"))throw new IOException("Invalid region reference");
        try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(regionStore().resolve(hash))))){
            String note=in.readUTF();Cells06 cells=Cells06.read(in,MaritimeAge.W,MaritimeAge.H,MaritimeAge.D,w.materials.size()-1);
            var crops=new LinkedHashMap<Integer,MaritimeAge.Crop>();
            int count=MaritimeAge.World.bounded(in.readInt(),MaritimeAge.MAX_CROPS);
            for(int k=0;k<count;k++){
                int i=MaritimeAge.World.bounded(in.readInt(),cells.length-1);
                int id=MaritimeAge.World.positive(in.readInt(),w.materials.size()-1);double growth=in.readDouble();
                if(cells.get(i)==0||!Double.isFinite(growth)||growth<0||growth>MaritimeAge.GROW_SECONDS)throw new IOException("Invalid archived crop");
                crops.put(i,new MaritimeAge.Crop(i,id,growth));
            }
            w.cells.replace(cells);w.crops.clear();w.crops.putAll(crops);w.sourceNote=note;w.pruneMissing();
        }
    }
    static void visit(MaritimeAge.World w,int next)throws IOException{
        ensureCatalogue();if(next<0||next>=regions())throw new IOException("No further catalogue region");
        if(next==w.region)return;
        String previous=archive(w);int old=w.region;
        try{
            String ref=w.regions.get(next);
            if(ref!=null)restoreRegion(w,ref);
            else{w.cells.clear();w.crops.clear();w.region=next;try{populate(w,regionFiles(next));}catch(NoMaterials ocean){w.sourceNote="Ocean: no source province";}}
            w.regions.put(old,previous);w.regions.remove(next);w.region=next;
        }catch(IOException|RuntimeException ex){w.region=old;restoreRegion(w,previous);throw ex;}
    }
    static Session start()throws IOException{return start(null);}
    static Session start(StartupSurvey.Stats survey)throws IOException{
        cancelled(survey);if(active()>=0){ensureCatalogue(survey);if(survey!=null)survey.phase("Restoring your world",-1,false);var result=load();cancelled(survey);return result;}
        ensureCatalogue(survey);var w=new MaritimeAge.World();w.rhombic=true;int first=-1;
        // Skip initial pages consisting entirely of unavailable files.
        for(int province=0;province<provinces();province++){
            int region=Geography06.center(province);w.region=region;
            if(survey!=null)survey.phase("Growing region "+(region+1),-1,false);
            cancelled(survey);try{populate(w,regionFiles(region),survey);if(w.cells.pageCount()==0)continue;first=region;break;}
            catch(IOException ex){w.cells.clear();System.err.println("Region "+region+" unavailable: "+ex.getMessage());}
        }
        if(first<0)throw new IOException("No importable catalogue regions");
        w.region=first;
        var counts=new HashMap<Integer,Integer>();w.cells.each((i,id)->counts.merge(id,1,Integer::sum));
        counts.entrySet().stream().sorted(Map.Entry.<Integer,Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .limit(3).forEach(e->w.give(e.getKey(),4));
        cancelled(survey);if(survey!=null)survey.phase("Saving the first world snapshot",-1,false);
        var inv=new MaritimeInventory();inv.sync(w);save(w,inv);return new Session(w,inv);
    }
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        // test.bat sets maritime.data and maritime.root to isolated temporary paths.
        check(Boolean.getBoolean("maritime.test"),"Use test.bat with isolated data");
        Genome a=Genome.bytes(new byte[]{(byte)0xf0,0}),b=Genome.bytes(new byte[]{15,0}),soil=Genome.bytes(new byte[]{(byte)0xaa});
        var child=Genome.cross(a,b,soil,0);check(child.size==1&&(child.sample(1)[0]&255)==0xa5,"disk crossover");
        try(var k=new Genome.Keflex(Genome.bytes(new byte[]{0x12,0x34}),0)){
            check(k.bits(4)==2&&k.bits(8)==0x41,"little-endian Keflex");var state=k.state();long v=k.bits(53);k.restore(state);check(v==k.bits(53),"Keflex state");
        }
        try(var k=new Genome.Keflex(Genome.bytes(new byte[0]),0)){check(k.choose(12)==0,"empty genome terminates");}
        check(Arrays.equals(a.sound(),a.sound()),"audio deterministic");
        check(!Arrays.equals(a.sound(),soil.sound()),"distinct audio");
        var w=new MaritimeAge.World();w.rhombic=true;int id=w.add(a,"a"),other=w.add(b,"b"),s=w.add(soil,"soil");
        int i=MaritimeAge.idx(10,MaritimeAge.WATER+1,10),j=MaritimeAge.idx(11,MaritimeAge.WATER+1,10);
        w.cells.set(i,s);w.cells.set(j,id);w.give(id,4);w.give(other,4);
        w.makeSeed(id,other);w.plant(i,0);w.tick(2);
        w.cells.set(j,0);w.give(id,1);w.cells.set(MaritimeAge.idx(12,MaritimeAge.WATER+2,10),other);w.give(other,-1);
        var inv=new MaritimeInventory();inv.sync(w);save(w,inv);var result=load();
        check(w.cells.equals(result.world.cells)&&w.stock.equals(result.world.stock)&&w.seeds.equals(result.world.seeds),"terrain and inventory transaction");
        check(result.world.crops.get(i).growth==2&&result.world.cursor==w.cursor,"crop persistence");
        var g=new MaritimeAge.World();int gid=g.add(a,"a"),gid2=g.add(b,"b");
        grow(g,List.of(new Founder(gid,20,20),new Founder(gid2,28,28)),1000);
        check(g.cells.count(v->v!=0)==1000,"competitive growth");
        check(g.cells.count(v->v==gid)>1,"repeated file material");
        String archived=archive(w);Cells06 expected=w.cells.copy();w.cells.clear();w.crops.clear();restoreRegion(w,archived);
        check(expected.equals(w.cells)&&w.crops.get(i).growth==2,"inactive region restore");
        System.out.println("Build 03 persistence, genomes, Keflex, audio and geology tests passed.");
    }
}
