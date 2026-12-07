package capabilities;

import java.util.*;
import java.io.*;
import java.nio.file.*;

/** Genefall: bounded active terrain, genetic material and botany.
 * Geography adapted from Maritime Age Geography06: competing lobes, roughness,
 * intersecting longitudinal/transverse cave fields. Surface extraction adapted
 * from MaritimeAge.Mesh: shared dual vertices and one quad per crossed edge. */
public final class Genefall {
    private Genefall(){}
    public static final int CHUNK=64, STEP=4, LOW=-32, HIGH=128, N=CHUNK/STEP, NY=(HIGH-LOW)/STEP;
    public record V(double x,double y,double z){
        public V add(V q){return new V(x+q.x,y+q.y,z+q.z);}
        public V sub(V q){return new V(x-q.x,y-q.y,z-q.z);}
        public V mul(double s){return new V(x*s,y*s,z*s);}
        public double dot(V q){return x*q.x+y*q.y+z*q.z;}
        public V cross(V q){return new V(y*q.z-z*q.y,z*q.x-x*q.z,x*q.y-y*q.x);}
        public double length(){return Math.sqrt(dot(this));}
        public V unit(){return mul(1/Math.max(1e-9,length()));}
    }
    /** JOML lookAt is right-handed: screen right = forward cross world up.
     * At yaw zero the camera faces +Z, so right points toward -X. */
    public static V moveVector(double yaw,double right,double forward,double speed){
        V f=new V(Math.sin(yaw),0,Math.cos(yaw));
        V r=f.cross(new V(0,1,0));
        return f.mul(forward).add(r.mul(right)).mul(speed/Math.max(1,Math.hypot(right,forward)));
    }
    public static double mouseYaw(double yaw,double dx,double sensitivity){return yaw-dx*sensitivity;}
    public record Face(V a,V b,V c,int rgb){}
    public record Cell(long x,int y,long z){
        public V point(){return new V(x*STEP,(double)y*STEP,z*STEP);}
        public static Cell near(V p){return new Cell(Math.round(p.x/STEP),(int)Math.round(p.y/STEP),Math.round(p.z/STEP));}
        public List<Cell> neighbors(){return List.of(new Cell(x+1,y,z),new Cell(x-1,y,z),new Cell(x,y+1,z),new Cell(x,y-1,z),new Cell(x,y,z+1),new Cell(x,y,z-1));}
    }
    record Edit(boolean solid,Gene gene){}
    public record Stock(int gene,int count){}
    public record ShovelResult(int count,int gene){}
    // Adapted from Maritime Age Ray06.distance: two-sided Moller-Trumbore.
    public static double hitDistance(V origin,V direction,Face face){
        V u=face.b.sub(face.a),v=face.c.sub(face.a),p=direction.cross(v);
        double det=u.dot(p);if(Math.abs(det)<1e-9)return Double.POSITIVE_INFINITY;
        V t=origin.sub(face.a);double a=t.dot(p)/det;if(a<0||a>1)return Double.POSITIVE_INFINITY;
        V q=t.cross(u);double b=direction.dot(q)/det;if(b<0||a+b>1)return Double.POSITIVE_INFINITY;
        double d=v.dot(q)/det;return d>.01?d:Double.POSITIVE_INFINITY;
    }
    public record Key(long x,long z){}
    public record Chunk(Key key,List<Face> faces){}
    public static byte[] starter(){return "Genefall | birch, amber, obsidian, river, willow, basalt, lichen, loam, fruit, quartz, rain, fern, branch, copper, wind, roots, dusk.".getBytes(java.nio.charset.StandardCharsets.UTF_8);}
    public static byte[] seed(Path p)throws IOException{
        try(var f=new RandomAccessFile(p.toFile(),"r")){
            long len=f.length();if(len<1||len>256L*1024*1024)throw new IOException("Choose a file between 1 byte and 256 MiB");
            int size=(int)Math.min(4096,len);byte[] out=new byte[size];
            for(int i=0;i<size;i+=256){int n=Math.min(256,size-i);long off=size==len?i:(long)((len-n)*(i/(double)Math.max(1,size-256)));f.seek(Math.min(len-n,off));f.readFully(out,i,n);}
            return out;
        }
    }
    /** Distributed Keflex expression: cyclic raw bytes plus a bit-rotated XOR
     * fold of every byte, so distal genetic changes are not silently ignored.
     * No seeded conventional PRNG or opaque digest. */
    public static byte[] expression(byte[] genome,int domain){
        if(genome.length==0)throw new IllegalArgumentException("empty genome");
        byte[] out=new byte[64];
        for(int i=0;i<genome.length;i++){
            int value=genome[i]&255,shift=(i/64+domain)&7;
            int rotated=((value<<shift)|(value>>>(8-shift)))&255;
            out[Math.floorMod(i*17+domain,64)]^=(byte)rotated;
            out[Math.floorMod(i*31+domain*3+7,64)]^=(byte)(((value<<1)|(value>>>7))&255);
        }
        var raw=new FileCreature.Bits(genome,Math.floorMod(domain,genome.length));
        for(int i=0;i<out.length;i++)out[i]^=(byte)raw.next(8);
        return out;
    }
    public static long address(long x,long z){return x*73856093L+z*19349663L;}
    static double clamp(double v,double lo,double hi){return Math.max(lo,Math.min(hi,v));}
    static double mix(double a,double b,double t){return a+(b-a)*t;}
    static double smooth(double t){return t*t*(3-2*t);}
    public static final class Gene{
        private final byte[] data;
        public final int id,parent,other;
        Gene(byte[] data,int id,int parent,int other){this.data=data.clone();this.id=id;this.parent=parent;this.other=other;}
        public byte[] bytes(){return data.clone();}
        public FileCreature.Bits read(long offset){return new FileCreature.Bits(data,(int)Math.floorMod(offset,(long)data.length));}
        public double trait(long offset){return read(offset).next(16)/65535.0;}
    }
    public static final class Pool{
        public final ArrayList<Gene> genes=new ArrayList<>();
        final Map<Integer,List<Gene>> indexed=new HashMap<>();
        Pool(byte[] seed){if(seed.length==0||seed.length>4096)throw new IllegalArgumentException("seed");register(seed,-1,-1);}
        Gene register(byte[] data,int p,int q){
            int hash=Arrays.hashCode(data);var old=indexed.get(hash);if(old!=null)for(Gene g:old)if(Arrays.equals(g.data,data))return g;
            if(genes.size()>=8192)return null;
            Gene g=new Gene(data,genes.size(),p,q);genes.add(g);indexed.computeIfAbsent(hash,k->new ArrayList<>()).add(g);return g;
        }
        public Gene root(){return genes.get(0);}
        public Gene choose(long key){long n=genes.size();return genes.get((int)((Math.floorMod(key,n)+root().read(key).next(16)%n)%n));}
        /** Maritime Age Genome.cross: (a & soil) | (b & ~soil), zero padding,
         * circular soil reading. Mutation is needed even for the lone founder. */
        public Gene breed(Gene a,Gene b,Gene soil,long key){
            int n=Math.max(a.data.length,b.data.length);byte[] result=new byte[n];var m=soil.read(key);
            for(int i=0;i<n;i++){int av=i<a.data.length?a.data[i]&255:0,bv=i<b.data.length?b.data[i]&255:0,mask=(int)m.next(8);result[i]=(byte)((av&mask)|(bv&~mask));}
            int pos=(int)Math.floorMod(key+m.next(16),(long)n);result[pos]^=(byte)(1<<(int)m.next(3));
            return register(result,a.id,b.id);
        }
    }
    record Lobe(Gene g,double x,double y,double z,double rx,double ry,double rz,double phase,double bias){}
    record Province(Gene gene,List<Lobe> lobes,double caveY,double caveZ,double radius,double phase,double slope){}
    public static final class World{
        public final Pool pool;
        public final boolean flat;
        final Map<Key,Province> provinces=new HashMap<>();
        public final Map<Key,Chunk> meshes=new LinkedHashMap<>(32,.75f,true);
        public final Map<Key,ArrayList<Tree>> forests=new HashMap<>();
        public final Map<Key,ArrayList<Fruit>> fruits=new HashMap<>();
        public final ArrayList<Gene> seeds=new ArrayList<>();
        private final Map<Integer,Integer> seedStock=new HashMap<>();
        public int selected;public long serial,fruitCount,seedCount;
        public double time;
        private boolean frozen;
        private final Map<Cell,Edit> edits=new HashMap<>();
        private final Map<Key,Map<Cell,Edit>> editBuckets=new HashMap<>();
        private final Map<Key,Long> revisions=new HashMap<>();
        private final Map<Integer,Integer> stock=new TreeMap<>();
        public World(byte[] data){this(data,true);}
        public World(byte[] data,boolean flat){this.flat=flat;pool=new Pool(data);seeds.add(pool.root());seedStock.put(0,8);}
        public static Key key(double x,double z){return new Key((long)Math.floor(x/CHUNK),(long)Math.floor(z/CHUNK));}
        public int provinceCount(){return provinces.size();}
        Province province(long x,long z){
            Key key=new Key(x,z);Province existing=provinces.get(key);if(existing!=null)return existing;
            if(frozen)throw new IllegalStateException("Terrain snapshot missing province");
            return provinces.computeIfAbsent(key,k->{
                long a=address(x,z);Gene g=pool.choose(a);var r=g.read(a);
                ArrayList<Lobe> lobes=new ArrayList<>();
                for(int i=0;i<3;i++){
                    double gx=x*192+96+(r.next(8)/255.0-.5)*100,gz=z*192+96+(r.next(8)/255.0-.5)*100;
                    lobes.add(new Lobe(g,gx,12+r.next(8)/255.0*25,gz,55+r.next(8)/255.0*85,20+r.next(8)/255.0*65,55+r.next(8)/255.0*85,r.next(8)/255.0*6.28,.10+r.next(8)/255.0*.18));
                }
                return new Province(g,List.copyOf(lobes),12+r.next(8)/255.0*22,z*192+96+(r.next(8)/255.0-.5)*90,6+r.next(8)/255.0*7,r.next(8)/255.0*6.28,(r.next(8)/255.0-.5)*.12);
            });
        }
        public double river(double z){if(flat)return Double.POSITIVE_INFINITY;return 38*Math.sin(z/132+pool.root().trait(3)*3)+22*Math.sin(z/51)+18*Math.sin(z/300);}
        double base(double x,double z){if(flat)return 2;
            double bank=Math.abs(x-river(z)),valley=smooth(clamp((bank-8)/55,0,1));
            return mix(-4,13+6*Math.sin(x/97)+8*Math.sin(z/103),valley);
        }
        // A cached column preselects relevant lobes; all neighboring provinces are pinned
        // before evaluating any chunk, so future genes cannot change existing seams.
        final class Column{
            final double x,z,base,bank;
            final ArrayList<Lobe> lobes=new ArrayList<>();
            final ArrayList<Province> caves=new ArrayList<>();
            Column(double x,double z){
                this.x=x;this.z=z;base=base(x,z);bank=Math.abs(x-river(z));if(flat)return;
                long px=(long)Math.floor(x/192),pz=(long)Math.floor(z/192);
                for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
                    Province p=province(px+dx,pz+dz);caves.add(p);
                    for(Lobe l:p.lobes){
                        double u=(x-l.x)/l.rx,v=(z-l.z)/l.rz;
                        if(u*u+v*v<1.4)lobes.add(l);
                    }
                }
            }
            double density(double y){
                double result=base-y;if(flat)return result;
                if(bank>12){
                    double valley=smooth(clamp((bank-12)/40,0,1));
                    for(Lobe l:lobes){
                        double xx=(x-l.x)/l.rx,zz=(z-l.z)/l.rz,yy=(y-l.y)/l.ry;
                        double rough=.09*Math.sin(x*.061+z*.045+y*.09+l.phase)+.055*Math.sin(x*.17-z*.09+y*.15+l.phase*2);
                        double strength=(1-xx*xx-zz*zz-yy*yy+rough+l.bias)*l.ry;
                        result=Math.max(result,mix(base-y,strength,valley));
                    }
                    for(Province c:caves){
                        double cy=c.caveY+3*Math.sin(x*.12+c.phase)+c.slope*Math.sin(x/110)*60;
                        double cz=c.caveZ+5*Math.sin(x*.085+c.phase);
                        double d=Math.hypot(y-cy,z-cz)-c.radius;
                        result=Math.min(result,d);
                    }
                }
                return result;
            }
        }
        double sample(Column col,double y){if(edits.isEmpty())return col.density(y);Edit e=edits.get(Cell.near(new V(col.x,y,col.z)));return e==null?col.density(y):e.solid?STEP:-STEP;}
        public double density(double x,double y,double z){return density(new Column(x,z),y);}
        double density(Column col,double y){
            double x=col.x,z=col.z,d=col.density(y);if(edits.isEmpty())return d;
            long ix=(long)Math.floor(x/STEP),iz=(long)Math.floor(z/STEP);int iy=(int)Math.floor(y/STEP);
            double fx=x/STEP-ix,fy=y/STEP-iy,fz=z/STEP-iz;
            for(int dz=0;dz<=1;dz++)for(int dx=0;dx<=1;dx++)for(int dy=0;dy<=1;dy++){
                Cell cell=new Cell(ix+dx,iy+dy,iz+dz);Edit e=edits.get(cell);if(e==null)continue;
                V p=cell.point();double w=(dx==0?1-fx:fx)*(dy==0?1-fy:fy)*(dz==0?1-fz:fz);
                d+=w*((e.solid?STEP:-STEP)-new Column(p.x,p.z).density(p.y));
            }return d;
        }
        public long revision(Key k){return revisions.getOrDefault(k,0L);}
        void changed(Cell cell){
            V p=cell.point();Key k=key(p.x,p.z);
            for(long dz=-1;dz<=1;dz++)for(long dx=-1;dx<=1;dx++){
                Key q=new Key(k.x+dx,k.z+dz);revisions.merge(q,1L,Long::sum);meshes.remove(q);
            }
        }
        public boolean solid(Cell cell){V p=cell.point();return sample(new Column(p.x,p.z),p.y)>=0;}
        int material(Cell cell){Edit e=edits.get(cell);V p=cell.point();return e!=null&&e.solid?e.gene.id:soil(p.x,p.z).id;}
        public int amount(int gene){return stock.getOrDefault(gene,0);}
        public List<Stock> stacks(){
            ArrayList<Stock> out=new ArrayList<>();for(var entry:stock.entrySet())for(int left=entry.getValue();left>0;left-=512)out.add(new Stock(entry.getKey(),Math.min(512,left)));
            return List.copyOf(out);
        }
        boolean editReady(Cell cell,Set<Key> ready){
            V p=cell.point();return p.y>LOW+STEP&&p.y<HIGH-STEP&&ready.contains(key(p.x,p.z));
        }
        public ShovelResult shovel(V eye,V dir,boolean place,int selected,int brush,Set<Key> ready){
            dir=dir.unit();double best=12;Face hit=null;
            Key center=key(eye.x,eye.z);
            for(long dz=-1;dz<=1;dz++)for(long dx=-1;dx<=1;dx++){
                Key q=new Key(center.x+dx,center.z+dz);if(!ready.contains(q))continue;Chunk chunk=cached(q);if(chunk==null)continue;
                for(Face f:chunk.faces){if(f.rgb==0x427d8e)continue;double d=hitDistance(eye,dir,f);if(d<best){best=d;hit=f;}}
            }
            if(hit==null||place&&(selected<0||selected>=pool.genes.size()||amount(selected)==0))return new ShovelResult(0,selected);
            V point=eye.add(dir.mul(best)),normal=hit.b.sub(hit.a).cross(hit.c.sub(hit.a)).unit();
            if(normal.dot(dir)>0)normal=normal.mul(-1);
            V target=point.add(normal.mul(place?STEP*.6:-STEP*.6));Cell near=Cell.near(target),start=null;double nearest=Double.POSITIVE_INFINITY;
            for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++){
                Cell cell=new Cell(near.x+dx,near.y+dy,near.z+dz);if(!editReady(cell,ready)||solid(cell)==place)continue;
                V p=cell.point();if(p.sub(point).dot(normal)*(place?1:-1)<-.1)continue;
                if(place&&(p.sub(eye).length()<STEP*1.25||cell.neighbors().stream().noneMatch(this::solid)))continue;
                double d=p.sub(target).length();if(d<nearest){nearest=d;start=cell;}
            }
            if(start==null)return new ShovelResult(0,selected);
            return editBrush(start,eye,normal,place,selected,brush,ready);
        }
        public ShovelResult editBrush(Cell seed,V eye,V normal,boolean place,int selected,int brush,Set<Key> ready){
            if(!editReady(seed,ready)||solid(seed)==place||place&&(selected<0||selected>=pool.genes.size()||seed.neighbors().stream().noneMatch(this::solid)))return new ShovelResult(0,selected);
            int gene=place?selected:material(seed);
            int limit=place?Math.min(amount(gene),GenefallBrush.limit(brush)):Math.min(Integer.MAX_VALUE-amount(gene),GenefallBrush.limit(brush));
            if(limit<1)return new ShovelResult(0,gene);
            var modified=GenefallBrush.walk(seed,limit,Cell::neighbors,(cell,parent)->{
                if(!editReady(cell,ready)||solid(cell)==place)return false;V p=cell.point();
                if(place){if(p.sub(seed.point()).dot(normal)<-.1||p.sub(eye).length()<STEP*1.25)return false;}
                else if(material(cell)!=gene)return false;
                Edit edit=new Edit(place,pool.genes.get(gene));edits.put(cell,edit);Key bucket=key(p.x,p.z);editBuckets.computeIfAbsent(bucket,k->new HashMap<>()).put(cell,edit);changed(cell);return true;
            });
            int count=modified.size(),remaining=amount(gene)+(place?-count:count);
            if(remaining==0)stock.remove(gene);else stock.put(gene,remaining);
            return new ShovelResult(count,gene);
        }
        public double surface(double x,double z){
            Column c=new Column(x,z);
            for(double y=HIGH;y>=LOW;y-=STEP)if(density(c,y)>=0){
                double lo=y,hi=y+STEP;for(int i=0;i<6;i++){double m=(lo+hi)/2;if(density(c,m)>=0)lo=m;else hi=m;}return (lo+hi)/2;
            }return LOW;
        }
        Gene soil(double x,double z){if(flat)return pool.root();return province((long)Math.floor(x/192),(long)Math.floor(z/192)).gene;}
        public Chunk chunk(Key k){
            Chunk cached=meshes.get(k);if(cached!=null)return cached;
            Chunk c=prepare(k).mesh();accept(c);return c;
        }
        /** Maritime Age MeshPrep06 pattern: owner pins immutable generation inputs,
         * worker owns a bounded snapshot and never accesses the live world. */
        public static final class TerrainSnapshot{
            private final World copy;private final Key key;
            private TerrainSnapshot(World copy,Key key){this.copy=copy;this.key=key;}
            public Chunk mesh(){return copy.mesh(key);}
        }
        public TerrainSnapshot prepare(Key k){
            World copy=new World(pool.root().bytes(),flat);
            double ox=k.x*CHUNK,oz=k.z*CHUNK;
            long minX=(long)Math.floor((ox-STEP)/192)-1,maxX=(long)Math.floor((ox+CHUNK+STEP)/192)+1;
            long minZ=(long)Math.floor((oz-STEP)/192)-1,maxZ=(long)Math.floor((oz+CHUNK+STEP)/192)+1;
            if(!flat)for(long z=minZ;z<=maxZ;z++)for(long x=minX;x<=maxX;x++)copy.provinces.put(new Key(x,z),province(x,z));
            for(long dz=-1;dz<=1;dz++)for(long dx=-1;dx<=1;dx++){
                var bucket=editBuckets.get(new Key(k.x+dx,k.z+dz));if(bucket==null)continue;
                for(var e:bucket.entrySet()){V p=e.getKey().point();if(p.x>=ox-STEP&&p.x<=ox+CHUNK+STEP&&p.z>=oz-STEP&&p.z<=oz+CHUNK+STEP)copy.edits.put(e.getKey(),e.getValue());}
            }
            copy.frozen=true;return new TerrainSnapshot(copy,k);
        }
        public Chunk cached(Key k){return meshes.get(k);}
        public void accept(Chunk c){
            Key k=c.key;meshes.put(k,c);if(meshes.size()>49)meshes.remove(meshes.keySet().iterator().next());
            ensureEcology(k);
        }
        void ensureEcology(Key k){
            forests.computeIfAbsent(k,this::found);fruits.computeIfAbsent(k,q->new ArrayList<>());
        }
        ArrayList<Tree> found(Key k){
            ArrayList<Tree> out=new ArrayList<>();if(flat)return out;Gene g=soil(k.x*CHUNK+32,k.z*CHUNK+32);var r=g.read(address(k.x,k.z));
            for(int i=0;i<3;i++){
                double x=k.x*CHUNK+5+r.next(8)/255.0*54,z=k.z*CHUNK+5+r.next(8)/255.0*54;
                if(Math.abs(x-river(z))>13){Tree t=new Tree(g,x,surface(x,z),z,address(k.x,k.z)+i);t.age=14+r.next(4);out.add(t);}
            }return out;
        }
        public boolean plant(double x,double z,Gene g){
            if(Math.abs(x-river(z))<10)return false;
            Key k=key(x,z);ensureEcology(k);var trees=forests.get(k);if(trees.size()>=40)return false;
            for(Tree t:trees)if(Math.hypot(t.x-x,t.z-z)<2)return false;
            trees.add(new Tree(g,x,surface(x,z),z,++serial));return true;
        }
        public Gene selected(){return seeds.get(Math.floorMod(selected,seeds.size()));}
        public int seedAmount(int id){return seedStock.getOrDefault(id,0);}
        public List<Stock> seedInventory(){return seeds.stream().map(g->new Stock(g.id,seedAmount(g.id))).toList();}
        boolean collect(Gene g){
            if(!seeds.contains(g))seeds.add(g);
            int n=seedAmount(g.id);if(n==Integer.MAX_VALUE)return false;
            seedStock.put(g.id,n+1);selected=seeds.indexOf(g);return true;
        }
        public Gene registerRandomSpecimen(byte[] bytes){
            Gene gene=pool.register(bytes,-1,-1);
            if(gene!=null){if(!seeds.contains(gene))seeds.add(gene);selected=seeds.indexOf(gene);}
            return gene;
        }
        public Gene registerEvolved(byte[] bytes,byte[] parent){
            int id=-1;for(Gene g:pool.genes)if(Arrays.equals(g.data,parent)){id=g.id;break;}
            Gene g=pool.register(bytes,id,-1);if(g!=null&&!seeds.contains(g))seeds.add(g);return g;
        }
        public int seedCraftMaximum(int a,int b){
            if(a<0||b<0||a>=pool.genes.size()||b>=pool.genes.size())return 0;
            return a==b?seedAmount(a)/2:Math.min(seedAmount(a),seedAmount(b));
        }
        public int craftSeeds(int a,int b,int mask,int count){
            if(mask<0||mask>=pool.genes.size()||count<1)return 0;
            int limit=Math.min(512,Math.min(count,seedCraftMaximum(a,b))),made=0;
            for(int i=0;i<limit;i++){
                Gene child=pool.breed(pool.genes.get(a),pool.genes.get(b),pool.genes.get(mask),++serial);
                if(child==null)break;
                takeSeed(a);takeSeed(b);collect(child);made++;
            }return made;
        }
        void takeSeed(int id){int n=seedAmount(id);if(n<=0)throw new IllegalStateException("Missing seed");if(n==1)seedStock.remove(id);else seedStock.put(id,n-1);}
        public boolean plantSelected(double x,double z){
            Gene g=selected();int n=seedAmount(g.id);if(n==0||!plant(x,z,g))return false;
            if(n==1)seedStock.remove(g.id);else seedStock.put(g.id,n-1);return true;
        }
        public int tick(double dt,Collection<Key> keys){
            time+=dt;int births=0;
            for(Key k:keys){
                var trees=forests.get(k);var list=fruits.get(k);if(trees==null||list==null)continue;
                for(Tree t:trees){
                    t.age+=dt;
                    if(t.age>=t.nextFruit&&list.size()<16){
                        t.nextFruit=t.age+9+t.gene.trait(39)*13;long id=++serial;
                        var r=t.gene.read(id);int count=SEED_COUNTS[(int)r.next(4)];
                        // Maintain a slightly-above-four long-run mean without making
                        // every fruit identical, even for biased/constant Keflex material.
                        if(fruitCount>0){double debt=4.0625*(fruitCount+1)-seedCount-count;
                            if(debt>8)count=Math.min(24,count+(int)Math.ceil(debt-4));else if(debt<-8)count=Math.max(1,count+(int)Math.floor(debt+4));}
                        ArrayList<Gene> offspring=new ArrayList<>();
                        for(int i=0;i<count;i++){long a=id*31+i;Gene child=pool.breed(t.gene,pool.choose(a),soil(t.x,t.z),a);if(child!=null)offspring.add(child);}
                        if(offspring.isEmpty())continue;
                        Branch b=t.branches.get((int)(r.next(16)%t.branches.size()));V at=t.end(b).add(new V(t.x,t.y,t.z));
                        double ground=surface(at.x,at.z);list.add(new Fruit(at.x,Math.max(at.y,ground+.6),at.z,ground+.6,t.gene,List.copyOf(offspring)));
                        fruitCount++;seedCount+=offspring.size();births++;
                    }
                }
                for(Fruit f:list){if(f.y==f.floor&&f.v==0)continue;f.v-=9.81*dt;f.y=Math.max(f.floor,f.y+f.v*dt);if(f.y==f.floor)f.v=0;}
            }return births;
        }
        public int harvest(double x,double z,boolean scatter,Collection<Key> active){
            Fruit best=null;ArrayList<Fruit> owner=null;double distance=28;
            for(Key k:active){var list=fruits.get(k);if(list==null)continue;for(Fruit f:list){double d=Math.hypot(f.x-x,f.z-z);if(d<distance&&f.y<=f.floor+.1){best=f;owner=list;distance=d;}}}
            if(best==null)return 0;
            int count=0;
            if(scatter){for(int i=0;i<best.seeds.size();i++){Gene g=best.seeds.get(i);double a=i*2.399963+g.trait(13)*6.28,r=3+i*1.4;if(plant(best.x+Math.cos(a)*r,best.z+Math.sin(a)*r,g))count++;else if(collect(g))count++;}}
            else {for(Gene g:best.seeds)if(collect(g))count++;}
            owner.remove(best);return count;
        }
        // Surface Nets adaptation of MaritimeAge.Mesh: halo dual cells, exact edge ownership.
        // A global sample shared by neighboring chunks produces identical seam vertices.
        static final int[][] CORNERS={{0,0,0},{1,0,0},{0,1,0},{1,1,0},{0,0,1},{1,0,1},{0,1,1},{1,1,1}};
        Chunk mesh(Key k){
            int size=N+3,sy=NY+3;double[][][] d=new double[size][sy][size];V[][][] v=new V[size-1][sy-1][size-1];
            double ox=k.x*CHUNK,oz=k.z*CHUNK;
            for(int x=0;x<size;x++)for(int z=0;z<size;z++){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();Column col=new Column(ox+(x-1)*STEP,oz+(z-1)*STEP);
                for(int y=0;y<sy;y++)d[x][y][z]=sample(col,LOW+(y-1)*STEP);}
            double[] cornerDensity=new double[8];
            for(int x=0;x<size-1;x++)for(int z=0;z<size-1;z++)for(int y=0;y<sy-1;y++){
                int bits=0;
                for(int i=0;i<8;i++){int[] c=CORNERS[i];cornerDensity[i]=d[x+c[0]][y+c[1]][z+c[2]];if(cornerDensity[i]>=0)bits|=1<<i;}
                if(bits==0||bits==255)continue;double sx=0,yy=0,zz=0;int n=0;
                for(int i=0;i<8;i++)for(int axis=0;axis<3;axis++)if((i&(1<<axis))==0){
                    int j=i|(1<<axis);if((cornerDensity[i]>=0)==(cornerDensity[j]>=0))continue;
                    double t=cornerDensity[i]/(cornerDensity[i]-cornerDensity[j]);int[] c=CORNERS[i];sx+=c[0]+(axis==0?t:0);yy+=c[1]+(axis==1?t:0);zz+=c[2]+(axis==2?t:0);n++;}
                v[x][y][z]=new V(ox+(x-1+sx/n)*STEP,LOW+(y-1+yy/n)*STEP,oz+(z-1+zz/n)*STEP);
            }
            ArrayList<Face> out=new ArrayList<>();
            for(int x=1;x<=N;x++)for(int z=1;z<=N;z++)for(int y=1;y<=NY;y++){
                boolean a=d[x][y][z]>=0;
                if(a!=(d[x+1][y][z]>=0))quad(out,v[x][y-1][z-1],v[x][y][z-1],v[x][y][z],v[x][y-1][z],a);
                if(a!=(d[x][y+1][z]>=0))quad(out,v[x-1][y][z-1],v[x-1][y][z],v[x][y][z],v[x][y][z-1],a);
                if(a!=(d[x][y][z+1]>=0))quad(out,v[x-1][y-1][z],v[x][y-1][z],v[x][y][z],v[x-1][y][z],a);
            }
            if(!flat)for(int z=0;z<N;z++){double za=oz+z*STEP,zb=za+STEP,xa=river(za),xb=river(zb);
                if((xa+xb)*.5<ox||(xa+xb)*.5>=ox+CHUNK)continue;
                V a=new V(xa-7,0,za),b=new V(xb-7,0,zb),c=new V(xb+7,0,zb),e=new V(xa+7,0,za);
                out.add(new Face(a,b,c,0x427d8e));out.add(new Face(a,c,e,0x427d8e));}
            return new Chunk(k,List.copyOf(out));
        }
        void quad(List<Face> out,V a,V b,V c,V d,boolean positive){
            if(a==null||b==null||c==null||d==null)return;
            if(!positive){V swap=b;b=d;d=swap;}
            V normal=b.sub(a).cross(c.sub(a)).unit();V center=a.add(b).add(c).add(d).mul(.25);
            double t=soil(center.x,center.z).trait(19);int color;
            if(center.y<2)color=0x9a9e79;
            else if(Math.abs(normal.y)<.58||center.y>58){int band=Math.floorMod((int)Math.floor(center.y/5),3)*12;color=((125+band)<<16)|((112+band)<<8)|(105+band);}
            else color=((int)(65+t*55)<<16)|((int)(105+t*48)<<8)|(int)(65+t*25);
            Cell near=Cell.near(center);double nearest=STEP*1.2;
            if(!edits.isEmpty())for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++){
                Cell cell=new Cell(near.x+dx,near.y+dy,near.z+dz);Edit e=edits.get(cell);
                if(e==null||!e.solid)continue;double distance=cell.point().sub(center).length();if(distance<nearest){
                    nearest=distance;double f=e.gene.trait(19);color=((int)(105+f*100)<<16)|((int)(85+f*65)<<8)|(int)(65+f*45);
                }
            }
            out.add(new Face(a,b,c,color));out.add(new Face(a,c,d,color));
        }
    }
    public record Branch(V a,V b,double radius,int level,boolean leaf){}
    public static final class Tree{
        public final Gene gene;public final double x,y,z;public final List<Branch> branches;
        public final int color,bark,fruitColor,form,levels;
        public final double leafSize,maturity;
        public double age,nextFruit;
        Tree(Gene g,double x,double y,double z,long key){
            gene=g;this.x=x;this.y=y;this.z=z;var r=g.read(11);var orientation=g.read(key);
            form=(int)r.next(3)%6;int depth=2+(int)r.next(2),split=2+(int)r.next(1);levels=depth;
            double len=3.5+r.next(6)/63.0*8,ratio=.50+r.next(5)/31.0*.29,spread=.18+r.next(6)/63.0*1.4,curl=(r.next(6)/63.0-.5)*3.4;
            double heading=orientation.next(16)/65536.0*6.2831853;
            V initial=new V(Math.cos(heading)*.22,1,Math.sin(heading)*.22).unit();
            double radius=.35+r.next(4)*.045;
            ArrayList<Branch> b=new ArrayList<>();grow(b,r,new V(0,0,0),initial,len,depth,split,ratio,spread,curl,0,radius,form,heading);
            branches=List.copyOf(b);
            color=java.awt.Color.HSBtoRGB((float)(r.next(8)/255.0),.43f+(float)(r.next(4)/15.0*.35),.70f+(float)(r.next(4)/15.0*.24))&0xffffff;
            double shade=r.next(8)/255.0;bark=((int)(80+80*shade)<<16)|((int)(55+65*shade)<<8)|(int)(40+65*shade);
            fruitColor=java.awt.Color.HSBtoRGB((float)(r.next(8)/255.0),.82f,.98f)&0xffffff;
            leafSize=.65+r.next(6)/63.0*2.0;maturity=12+r.next(4)*.4;
            nextFruit=maturity+1+r.next(3);
        }
        public double growth(){return clamp(age/maturity,0,1);}
        public double growth(Branch b){return clamp(growth()*(levels+1)-b.level,0,1);}
        public V end(Branch b){return b.a.add(b.b.sub(b.a).mul(growth(b)));}
        static void grow(ArrayList<Branch> b,FileCreature.Bits r,V start,V dir,double len,int depth,int split,double ratio,double spread,double curl,int level,double radius,int form,double heading){
            if(b.size()>=100)return;V end=start.add(dir.mul(len));b.add(new Branch(start,end,radius,level,depth==0));if(depth==0)return;
            double phase=r.next(8)/255.0*6.28+heading;
            int children=form==4?Math.min(4,split+1):split;
            for(int i=0;i<children;i++){
                double a=phase+i*6.2831853/children+curl*level;
                double up=.12+r.next(4)/25.0,wide=spread,carry=.7,shrink=ratio;
                switch(form){
                    case 0->{up+=.65;wide*=.55;shrink=Math.min(.83,ratio+.09);}
                    case 1->{up=level==0?.28:-.7;wide*=1.35;carry=.40;}
                    case 2->{a=heading+level*1.9+i*6.2831853/children;up=.30;wide*=1.3;carry=.35;}
                    case 3->{up=level==0?.20:.02;wide*=1.8;carry=.22;}
                    case 4->{up=.45;wide*=1.15;shrink*=.86;}
                    default->{up+=i==0?.85:-.28;wide*=i==0?.35:1.6;}
                }
                V next=dir.mul(carry).add(new V(Math.cos(a)*wide,up,Math.sin(a)*wide)).unit();
                grow(b,r,end,next,len*shrink*(.82+r.next(4)/50.0),depth-1,split,ratio,spread,curl,level+1,radius*.66,form,heading);
            }
        }
    }
    public static final int[] SEED_COUNTS={1,1,1,2,2,3,3,4,4,4,5,5,6,7,8,9};
    public record FruitForm(int lobes,int segments,double width,double height,double depth,double rib,double taper,int color,int accent){
        public static FruitForm of(byte[] bytes){
            var r=new FileCreature.Bits(expression(bytes,41),0);
            int lobes=1+(int)(r.next(5)%7),segments=6+2*(int)(r.next(3)%5);
            double w=.36+r.next(8)/255.0*.54,h=.32+r.next(8)/255.0*.88,d=.34+r.next(8)/255.0*.52;
            double rib=r.next(8)/255.0*.32,taper=(r.next(8)/255.0-.5)*.8;
            int color=java.awt.Color.HSBtoRGB((float)(r.next(8)/255.0),.72f,.94f)&0xffffff;
            int accent=java.awt.Color.HSBtoRGB((float)(r.next(8)/255.0),.8f,.95f)&0xffffff;
            return new FruitForm(lobes,segments,w,h,d,rib,taper,color,accent);
        }
        public List<Face> faces(V center){
            ArrayList<Face> out=new ArrayList<>();int rings=6;V[][] v=new V[rings+1][segments];
            for(int j=0;j<=rings;j++){
                double phi=-Math.PI/2+Math.PI*j/rings,up=Math.sin(phi),radius=Math.cos(phi)*(1+taper*up);
                for(int i=0;i<segments;i++){double a=2*Math.PI*i/segments,r=radius*(1+rib*Math.cos(a*lobes));
                    v[j][i]=center.add(new V(width*r*Math.cos(a),height*up,depth*r*Math.sin(a)));}
            }
            for(int j=0;j<rings;j++)for(int i=0;i<segments;i++){int k=(i+1)%segments,col=(i+lobes)%5==0?accent:color;
                if(j>0)out.add(new Face(v[j][i],v[j+1][i],v[j][k],col));
                if(j<rings-1)out.add(new Face(v[j][k],v[j+1][i],v[j+1][k],col));}
            return List.copyOf(out);
        }
    }
    public static final class Fruit{
        public final double x,z,floor;public final int color;public final FruitForm form;public final List<Gene> seeds;public double y,v;
        Fruit(double x,double y,double z,double floor,Gene gene,List<Gene> seeds){this.x=x;this.z=z;form=FruitForm.of(gene.bytes());this.floor=floor-.6+form.height();this.y=Math.max(y,this.floor);color=form.color();this.seeds=seeds;}
    }
}
