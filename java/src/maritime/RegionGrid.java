package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Bounded live spatial regions over the existing catalogue and save format.
 * All mutation of the shared world happens on the game thread. */
final class RegionGrid implements AutoCloseable {
    static final int WIDTH=256, MIN_RADIUS=0,MAX_RADIUS=3,DEFAULT_RADIUS=1;
    static Path settings(){return Build03.DATA.resolve("settings.properties");}
    final MaritimeAge.World master;
    final int count;
    final Map<Integer,MaritimeAge.World> loaded=new LinkedHashMap<>();
    final Set<Integer> dirty=new HashSet<>();
    final Map<Integer,String> failed=new LinkedHashMap<>();
    final Map<Integer,Long> retryAfter=new HashMap<>();
    static final int WORKERS=2;
    static final long RETRY_MS=15_000, SLOW_MS=20_000;
    final ThreadPoolExecutor worker=new ThreadPoolExecutor(WORKERS,WORKERS,0L,TimeUnit.MILLISECONDS,new LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"geology-generator");t.setDaemon(true);return t;});
    record Job(Future<MaritimeAge.World> future,long started){}
    final Map<Integer,Job> pending=new LinkedHashMap<>();
    int radius=DEFAULT_RADIUS;
    boolean textures=true;
    String lastError="";
    int completed=0;
    RegionGrid(MaritimeAge.World master)throws IOException{
        Build03.ensureCatalogue();this.master=master;count=Build03.regions();
        if(count<1||master.region>=count)throw new IOException("Save region is outside its catalogue");
        master.rhombic=true;loaded.put(master.region,master);
        if(Files.exists(settings())){
            var p=new Properties();try(var in=Files.newInputStream(settings())){p.load(in);}
            try{radius=Math.max(MIN_RADIUS,Math.min(MAX_RADIUS,Integer.parseInt(p.getProperty("chunkRadius","1"))));}
            catch(NumberFormatException ignored){}
            textures=Boolean.parseBoolean(p.getProperty("textures","true"));
        }
    }
    static int col(int id){return id%WIDTH;}
    static int row(int id){return id/WIDTH;}
    static int x(int id){return col(id)*MaritimeAge.W;}
    static int z(int id){return row(id)*MaritimeAge.D;}
    int at(double x,double z){
        int c=(int)Math.floor(x/MaritimeAge.W),r=(int)Math.floor(z/MaritimeAge.D);
        if(c<0||c>=WIDTH||r<0)return -1;
        long id=(long)r*WIDTH+c;return id<count?(int)id:-1;
    }
    int center(double x,double z){
        int id=at(x,z);if(id>=0)return id;
        int c=Math.max(0,Math.min(WIDTH-1,(int)Math.floor(x/MaritimeAge.W)));
        int r=Math.max(0,Math.min((count-1)/WIDTH,(int)Math.floor(z/MaritimeAge.D)));
        return Math.min(count-1,r*WIDTH+c);
    }
    List<Integer> wanted(int center){
        int c=col(center),r=row(center);var out=new ArrayList<Integer>();
        for(int dz=-radius;dz<=radius;dz++)for(int dx=-radius;dx<=radius;dx++){
            int cc=c+dx,rr=r+dz;if(cc<0||cc>=WIDTH||rr<0)continue;
            int id=rr*WIDTH+cc;if(id<count)out.add(id);
        }
        out.sort(Comparator.<Integer>comparingInt(id->Math.max(Math.abs(col(id)-c),Math.abs(row(id)-r)))
            .thenComparingInt(id->Math.abs(col(id)-c)+Math.abs(row(id)-r)).thenComparingInt(id->id));
        return out;
    }
    // Even at radius zero, preload the neighboring region before the
    // movement guard stops the character at an unready boundary.
    List<Integer> wanted(double x,double z){return wanted(x,z,0,0);}
    List<Integer> wanted(double x,double z,double dxTravel,double dzTravel){
        int c=center(x,z);
        var out=new LinkedHashSet<>(wanted(c));
        double localX=x-x(c),localZ=z-z(c),margin=Math.min(MaritimeAge.W*.33,Scale06.cells(8.));
        int dx=localX<margin?-1:localX>MaritimeAge.W-margin?1:0;
        int dz=localZ<margin?-1:localZ>MaritimeAge.D-margin?1:0;
        if(dx!=0)addNeighbor(out,c,dx,0);
        if(dz!=0)addNeighbor(out,c,0,dz);
        if(dx!=0&&dz!=0)addNeighbor(out,c,dx,dz);
        var result=new ArrayList<>(out);
        double length=Math.hypot(dxTravel,dzTravel),lead=length>1e-6?MaritimeAge.W*.5/length:0;
        double targetX=x+dxTravel*lead,targetZ=z+dzTravel*lead;
        result.sort(Comparator.<Integer>comparingInt(id->id==c?0:1).thenComparingDouble(id->{
            double a=RegionGrid.x(id)+MaritimeAge.W*.5-targetX,b=RegionGrid.z(id)+MaritimeAge.D*.5-targetZ;return a*a+b*b;
        }).thenComparingInt(id->id));
        return result;
    }
    void addNeighbor(Set<Integer> out,int id,int dx,int dz){
        int c=col(id)+dx,r=row(id)+dz;
        if(c>=0&&c<WIDTH&&r>=0){long next=(long)r*WIDTH+c;if(next<count)out.add((int)next);}
    }
    void radius(int value)throws IOException{
        int next=Math.max(MIN_RADIUS,Math.min(MAX_RADIUS,value));
        saveSettings(next,textures);radius=next;retryAfter.clear();
    }
    void textures(boolean enabled)throws IOException{saveSettings(radius,enabled);textures=enabled;}
    void saveSettings(int radius,boolean textures)throws IOException{
        var p=new Properties();p.setProperty("chunkRadius",Integer.toString(radius));p.setProperty("textures",Boolean.toString(textures));
        Files.createDirectories(Build03.DATA);Path tmp=settings().resolveSibling("settings.tmp");
        try(var out=Files.newOutputStream(tmp)){p.store(out,"Maritime Age local settings");}
        Build03.atomic(tmp,settings());
    }
    MaritimeAge.World restore(int id)throws IOException{
        if(id==master.region)return master;
        var ref=master.regions.get(id);if(ref==null)return null;
        var view=new MaritimeAge.World(master);view.region=id;
        Build03.restoreRegion(view,ref);return view;
    }
    void request(int id){
        if(pending.size()>=WORKERS||pending.containsKey(id))return;
        var entries=List.copyOf(Build03.regionFiles(id));
        if(entries.isEmpty()){
            var view=new MaritimeAge.World(master);view.region=id;view.sourceNote="Ocean: no source province";loaded.put(id,view);return;
        }
        System.out.println("Region "+id+" queued ("+entries.size()+" source files)");
        var future=worker.submit(()->{
            var local=new MaritimeAge.World();local.region=id;local.rhombic=true;
            try{Build03.populate(local,entries);}
            catch(Build03.NoMaterials ex){local.sourceNote="Ocean: no importable files in this region";}
            return local;
        });
        pending.put(id,new Job(future,System.currentTimeMillis()));
    }
    MaritimeAge.World attach(MaritimeAge.World local){
        if(local.region==master.region){loaded.put(master.region,master);return master;}
        var view=new MaritimeAge.World(master);view.region=local.region;view.sourceNote=local.sourceNote;
        int[] ids=new int[local.materials.size()];
        for(int i=1;i<ids.length;i++){var m=local.materials.get(i);ids[i]=master.add(m.genome,m.name);}
        view.cells.takeRemapped(local.cells,ids);
        for(var c:local.crops.values())view.crops.put(c.cell,new MaritimeAge.Crop(c.cell,ids[c.material],c.growth));
        for(int i=1;i<ids.length;i++)if(master.missing(ids[i])){view.pruneMissing();break;}
        loaded.put(view.region,view);return view;
    }
    void changed(MaritimeAge.World view){dirty.add(view.region);}
    void archive(int id)throws IOException{
        if(id==master.region){dirty.remove(id);return;}
        if(dirty.contains(id)){
            master.regions.put(id,Build03.archive(loaded.get(id)));dirty.remove(id);
        }
    }
    void unload(int id)throws IOException{archive(id);loaded.remove(id);}
    void flush()throws IOException{for(int id:new ArrayList<>(dirty))archive(id);}
    void failure(int id,Throwable ex){
        String detail=ex.getClass().getSimpleName()+": "+Objects.toString(ex.getMessage(),"no detail");
        failed.put(id,detail);retryAfter.put(id,System.currentTimeMillis()+RETRY_MS);
        lastError="Region "+id+": "+detail;System.err.println(lastError);
        ex.printStackTrace(System.err);
    }
    String status(List<Integer> wanted){
        int queued=0,errors=0,slow=0,ocean=0;long oldest=0,now=System.currentTimeMillis();
        for(int id:wanted){
            var job=pending.get(id);if(job!=null){long age=now-job.started;oldest=Math.max(oldest,age);if(age>=SLOW_MS)slow++;}
            else if(!loaded.containsKey(id)){if(failed.containsKey(id))errors++;else queued++;}
            else if(loaded.get(id).sourceNote.startsWith("Ocean:"))ocean++;
        }
        return "Generating "+pending.size()+" | queued "+queued+" | ocean "+ocean+" | errors "+errors+
            (pending.isEmpty()?"":" | oldest "+oldest/1000+"s")+(slow==0?"":" | SLOW "+slow);
    }
    /** Keep independent generation jobs moving. A failed import must not
     * permanently blacklist a region or prevent other regions from loading. */
    void step(List<Integer> wanted)throws IOException{
        boolean cancelled=false;
        for(var it=pending.entrySet().iterator();it.hasNext();){
            var entry=it.next();if(!wanted.contains(entry.getKey())){entry.getValue().future.cancel(true);it.remove();cancelled=true;}
        }
        if(cancelled)worker.purge();
        boolean attached=false;
        for(var entry:new ArrayList<>(pending.entrySet())){
            int id=entry.getKey();var job=entry.getValue();
            if(!job.future.isDone()||attached)continue;
            pending.remove(id);
            try{
                var local=job.future.get();
                if(wanted.contains(id)){
                    attach(local);completed++;attached=true;
                    failed.remove(id);retryAfter.remove(id);
                    System.out.println("Region "+id+" ready: "+local.sourceNote);
                }
                // Unrequested generated data is disposable; do not archive it
                // or assign its material IDs until it is actually needed.
            }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Region import interrupted",e);}
            catch(CancellationException e){/* obsolete generation is not a failure */}
            catch(ExecutionException e){if(!(e.getCause() instanceof CancellationException))failure(id,e.getCause());}
            catch(RuntimeException e){failure(id,e);}
        }
        long now=System.currentTimeMillis();
        for(int id:wanted){
            if(loaded.containsKey(id)||pending.containsKey(id)||retryAfter.getOrDefault(id,0L)>now)continue;
            try{
                if(attached&&master.regions.containsKey(id))continue;
                MaritimeAge.World view=restore(id);
                if(view!=null){loaded.put(id,view);failed.remove(id);retryAfter.remove(id);attached=true;continue;}
                if(pending.size()<WORKERS)request(id);
            }catch(IOException|RuntimeException ex){failure(id,ex);}
        }
    }
    public void close(){
        worker.shutdownNow();
        // Do not let a previous world's geology task write using the next world's paths.
        boolean interrupted=false;
        while(!worker.isTerminated()){
            try{worker.awaitTermination(1,TimeUnit.SECONDS);}
            catch(InterruptedException e){interrupted=true;}
        }
        if(interrupted)Thread.currentThread().interrupt();
    }
}
