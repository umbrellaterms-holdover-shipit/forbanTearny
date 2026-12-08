package maritime;

import javax.swing.*;
import javax.sound.sampled.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.List;

/** Maritime Age: dependency-free, finite-world agriculture prototype. Java 17+. */
public final class MaritimeAge {
    // Editable prototype settings. Original source files are never modified.
    static final Path SOURCE = Path.of("genetic_sources"), SAVE = Path.of("world-reference.ma3");
    static final int W=48, H=512, D=48, WATER=128, MAX_FILE=1<<20, MAX_TOTAL=16<<20;
    static final int MAX_MATERIALS=1_000_000, MAX_CROPS=300, YIELD=8;
    static final double GROW_SECONDS=8;
    static final int[] DX={-1,1,0,0,0,0}, DY={0,0,1,-1,0,0}, DZ={0,0,0,0,-1,1};
    static final int MAGIC=0x4D414732;
    record V(double x,double y,double z) { V add(V b){return new V(x+b.x,y+b.y,z+b.z);} V div(double d){return new V(x/d,y/d,z/d);} }
    record Tri(V a,V b,V c,int color,int pick) {}
    record Seed(int a,int b) { public String toString(){return "M"+a+" × M"+b;} }
    static final class Crop {
        int cell, material; double growth;
        Crop(int cell,int material,double growth){this.cell=cell;this.material=material;this.growth=growth;}
    }
    static final class Material {
        final Genome genome;final String name,hash;final int[] palette=new int[16];
        Material(Genome genome,String name){
            this.genome=genome;this.name=name;this.hash=genome.hash;
            Arrays.fill(palette,genome.traits.color());
        }
        int color(int x,int y,int z){return palette[0];}
    }
    static String hash(byte[] data){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    static int rgb(int r,int g,int b){return (clamp(r,0,255)<<16)|(clamp(g,0,255)<<8)|clamp(b,0,255);}
    static int clamp(int v,int lo,int hi){return Math.max(lo,Math.min(hi,v));}
    static int shade(int c,double s){return rgb((int)((c>>16&255)*s),(int)((c>>8&255)*s),(int)((c&255)*s));}
    static int idx(int x,int y,int z){return (y*D+z)*W+x;}
    static int x(int i){return i%W;} static int z(int i){return i/W%D;} static int y(int i){return i/(W*D);}
    static boolean inside(int x,int y,int z){return x>=0&&x<W&&y>=0&&y<H&&z>=0&&z<D;}
    // Port of Gametes combine_gamete, with zero padding, Keflex cyclic soil
    // byte reads and explicit per-plant offset; empty soil supplies zeroes.
    static byte[] cross(byte[] a,byte[] b,byte[] soil,long offset){
        byte[] result=new byte[Math.max(a.length,b.length)];
        int p=soil.length==0?0:(int)Math.floorMod(offset,(long)soil.length);
        for(int i=0;i<result.length;i++){
            int av=i<a.length?a[i]&255:0, bv=i<b.length?b[i]&255:0;
            int m=soil.length==0?0:soil[p]&255;
            if(soil.length!=0 && ++p==soil.length)p=0;
            result[i]=(byte)((av&m)|(bv&~m));
        }
        int n=result.length;while(n>0&&result[n-1]==0)n--;
        return n==result.length?result:Arrays.copyOf(result,n);
    }
    static final class World {
        final Cells06 cells=new Cells06(W,H,D); // 0 = medium, material IDs start at 1, including empty file
        final ArrayList<Material> materials;
        final HashMap<String,Integer> byHash;
        final TreeMap<Integer,Integer> stock;
        final ArrayList<Seed> seeds;
        final World owner;
        final LinkedHashMap<Integer,Crop> crops=new LinkedHashMap<>();
        long cursor,totalBytes; String sourceNote="";
        int region;final TreeMap<Integer,String> regions=new TreeMap<>();
        World(){
            owner=this;materials=new ArrayList<>();materials.add(null);byHash=new HashMap<>();
            stock=new TreeMap<>();seeds=new ArrayList<>();
        }
        World(World shared){
            owner=shared.owner;materials=owner.materials;byHash=owner.byHash;
            stock=owner.stock;seeds=owner.seeds;rhombic=true;
        }
        int add(byte[] data,String name){
            try{return add(Genome.bytes(data),name);}
            catch(IOException ex){throw new UncheckedIOException(ex);}
        }
        int add(Genome genome,String name){
            if(owner!=this)return owner.add(genome,name);
            Integer old=byHash.get(genome.identity());if(old!=null)return old;
            if(materials.size()>=MAX_MATERIALS)throw new IllegalStateException("Material ID limit reached.");
            int id=materials.size();materials.add(new Material(genome,name));byHash.put(genome.identity(),id);
            totalBytes=Math.addExact(totalBytes,genome.size);return id;
        }
        int get(int x,int y,int z){return inside(x,y,z)?cells.get(idx(x,y,z)):0;}
        // The GPU lattice uses staggered layers; the software reference stays cubic.
        boolean rhombic;
        boolean sky(int i){
            int x=x(i),y=y(i),z=z(i);
            if(y+1<WATER)return false;
            for(int j=y+1;j<H;j++){
                if(!rhombic||((j^y)&1)==0){if(get(x,j,z)!=0)return false;}
                else{
                    int shift=(y&1)-1;
                    for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++)
                        if(get(x+shift+dx,j,z+shift+dz)!=0)return false;
                }
            }
            return true;
        }
        int count(int id){return stock.getOrDefault(id,0);}
        void give(int id,int n){if(n==0)return;int v=Math.addExact(count(id),n);if(v<0)throw new IllegalStateException("Not enough material");if(v==0)stock.remove(id);else stock.put(id,v);}
        static World create(Path dir) throws IOException {
            World w=new World();TreeMap<String,List<Integer>> groups=new TreeMap<>();int skipped=0;
            if(Files.isDirectory(dir)){
                // Do not follow symlinks; no automatic whole-drive or home scan.
                try(var walk=Files.walk(dir,12)){
                    List<Path> paths=walk.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)).sorted().limit(512).toList();
                    for(Path p:paths){try{
                        long length=Files.size(p);if(length>MAX_FILE||w.totalBytes+length>MAX_TOTAL){skipped++;continue;}
                        Genome genome=Genome.importFile(p);
                        if(genome.size>MAX_FILE||w.totalBytes+genome.size>MAX_TOTAL){skipped++;continue;}
                        Path rel=dir.relativize(p);String parent=rel.getNameCount()>1?rel.getName(0).toString():"root";
                        int id=w.add(genome,rel.toString());List<Integer> ids=groups.computeIfAbsent(parent,k->new ArrayList<>());if(!ids.contains(id))ids.add(id);
                    }catch(IOException|IllegalStateException e){skipped++;}}
                }
            }
            if(groups.isEmpty()){
                int a=w.add("grain and tide\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),"demo/tide.txt");
                int b=w.add(new byte[]{(byte)240,42,(byte)192,0,37,12,90},"demo/mineral.bin");
                int c=w.add(new byte[]{(byte)255,0,85,(byte)170},"demo/soil.bin");
                groups.put("demo",new ArrayList<>(List.of(a,b,c)));
            }
            // Bounded archipelago: top-level source directories are island families.
            // Source bytes control radii, terrain variation and strata. Files remain whole.
            List<List<Integer>> islands=new ArrayList<>(groups.values());
            // Fold excess directory families into the last island instead of losing files.
            if(islands.size()>5){List<Integer> merged=new ArrayList<>();for(int i=4;i<islands.size();i++)merged.addAll(islands.get(i));islands=new ArrayList<>(islands.subList(0,4));islands.add(merged);}
            int[][] centers={{24,24,12},{7,8,6},{40,9,6},{8,39,6},{40,39,6}};
            for(int g=0;g<islands.size();g++){
                List<Integer> ids=islands.get(g);Material first=w.materials.get(ids.get(0));int[] center=centers[g];
                for(int z=0;z<D;z++)for(int x=0;x<W;x++){
                    double dist=Math.hypot(x-center[0],z-center[1]);double ang=Math.atan2(z-center[1],x-center[0]);
                    double coast=center[2]+1.4*Math.sin(ang*3+first.genome.traits.smooth()*6)+.9*Math.cos(ang*5+first.genome.traits.rough()*6);
                    if(dist>coast)continue;
                    int top=clamp(WATER+(int)((1-dist/coast)*5+Math.sin(x*.35+z*.23)*1.3),WATER-1,H-5);
                    for(int y=0;y<=top;y++){
                        int k=Math.floorMod(x/3+z/3+y/2,ids.size());w.cells.set(idx(x,y,z),ids.get(k));
                    }
                }
            }
            // Surface outcrops ensure every imported material can be found, including
            // when a folder holds more files than the ordinary strata can expose.
            int placed=0;
            for(int id=1;id<w.materials.size();id++){
                boolean exposed=false;
                for(int z=0;z<D&&!exposed;z++)for(int x=0;x<W&&!exposed;x++)for(int y=H-1;y>=0;y--){int t=w.get(x,y,z);if(t!=0){if(t==id&&y>=WATER-1)exposed=true;break;}}
                if(!exposed){outer:for(int z=0;z<D;z++)for(int x=0;x<W;x++){if(placed>0 && z*W+x<placed)continue;for(int y=H-2;y>=WATER-1;y--)if(w.get(x,y,z)!=0){w.cells.set(idx(x,y+1,z),id);placed=z*W+x+1;break outer;}}}
            }
            // A few starter specimens, enough to immediately test breeding.
            for(int id:islands.get(0).subList(0,Math.min(3,islands.get(0).size())))w.give(id,4);
            if(w.stock.size()<2)for(int id=1;id<w.materials.size()&&w.stock.size()<2;id++)if(w.count(id)==0)w.give(id,4);
            w.sourceNote=w.materials.size()-1+" genomes; "+groups.size()+" source groups; "+skipped+" files skipped by limits/errors";
            return w;
        }
        Seed makeSeed(int a,int b){if(a<=0||b<=0||count(a)<(a==b?2:1)||count(b)<1)throw new IllegalStateException("Select two available parent specimens.");give(a,-1);give(b,-1);Seed s=new Seed(a,b);seeds.add(s);return s;}
        Crop plant(int i,int seedIndex){
            if(i<0||i>=cells.length||cells.get(i)==0||crops.containsKey(i)||y(i)>=H-1||!sky(i))throw new IllegalStateException("Plant on exposed solid material above the waterline.");
            if(crops.size()>=MAX_CROPS||seedIndex<0||seedIndex>=seeds.size())throw new IllegalStateException("Select a seed; crop limit is "+MAX_CROPS+".");
            Seed s=seeds.get(seedIndex);Genome offspring;
            try{offspring=Genome.cross(materials.get(s.a).genome,materials.get(s.b).genome,materials.get(cells.get(i)).genome,owner.cursor);}
            catch(IOException ex){throw new UncheckedIOException(ex);}
            int child=add(offspring,"offspring "+s+" / M"+cells.get(i));owner.cursor++;seeds.remove(seedIndex);Crop c=new Crop(i,child,0);crops.put(i,c);return c;
        }
        void harvest(int i){Crop c=crops.get(i);if(c==null||c.growth<GROW_SECONDS)throw new IllegalStateException("That stalk is not mature.");give(c.material,YIELD);crops.remove(i);}
        boolean tick(double dt){boolean change=false;for(Crop c:crops.values())if(c.growth<GROW_SECONDS&&sky(c.cell)){c.growth=Math.min(GROW_SECONDS,c.growth+dt);change=true;}return change;}
        void save(Path file)throws IOException{
            Path tmp=file.resolveSibling(file.getFileName()+".tmp");
            try(DataOutputStream o=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))){
                o.writeInt(MAGIC);o.writeInt(W);o.writeInt(H);o.writeInt(D);o.writeLong(cursor);o.writeUTF(sourceNote);o.writeInt(region);o.writeInt(regions.size());for(var e:regions.entrySet()){o.writeInt(e.getKey());o.writeUTF(e.getValue());}o.writeInt(materials.size()-1);
                for(int i=1;i<materials.size();i++){Material m=materials.get(i);o.writeUTF(m.name);o.writeLong(m.genome.size);o.writeUTF(m.genome.hash);o.writeBoolean(m.genome.natural);if(m.genome.natural)o.writeUTF(m.genome.path.toString());}
                cells.write(o);o.writeInt(stock.size());for(var e:stock.entrySet()){o.writeInt(e.getKey());o.writeInt(e.getValue());}
                o.writeInt(seeds.size());for(Seed s:seeds){o.writeInt(s.a);o.writeInt(s.b);}o.writeInt(crops.size());for(Crop c:crops.values()){o.writeInt(c.cell);o.writeInt(c.material);o.writeDouble(c.growth);}
            }
            try{Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
        }
        static World load(Path file)throws IOException{
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))){
                if(in.readInt()!=MAGIC||in.readInt()!=W||in.readInt()!=H||in.readInt()!=D)throw new IOException("Unsupported save format");World w=new World();w.cursor=in.readLong();w.sourceNote=in.readUTF();w.region=bounded(in.readInt(),Integer.MAX_VALUE);int r=bounded(in.readInt(),1_000_000);for(int k=0;k<r;k++){int region=bounded(in.readInt(),Integer.MAX_VALUE);String ref=in.readUTF();if(!ref.matches("[0-9a-f]{64}"))throw new IOException("Invalid region reference");w.regions.put(region,ref);}
                int n=bounded(in.readInt(),MAX_MATERIALS-1);for(int i=1;i<=n;i++){String name=in.readUTF();long size=in.readLong();String hash=in.readUTF();boolean natural=in.readBoolean();if(!hash.matches("[0-9a-f]{64}"))throw new IOException("Invalid genome hash");Genome genome=natural?Genome.restoreSource(Path.of(in.readUTF()),hash):Genome.open(hash,size);if(w.add(genome,name)!=i)throw new IOException("Invalid material record");}
                w.cells.replace(Cells06.read(in,W,H,D,n));
                int m=bounded(in.readInt(),n);for(int i=0;i<m;i++){int id=positive(in.readInt(),n), count=positive(in.readInt(),Integer.MAX_VALUE);w.stock.put(id,count);}
                m=bounded(in.readInt(),100000);for(int i=0;i<m;i++)w.seeds.add(new Seed(positive(in.readInt(),n),positive(in.readInt(),n)));
                m=bounded(in.readInt(),MAX_CROPS);for(int i=0;i<m;i++){int cell=bounded(in.readInt(),w.cells.length-1),id=positive(in.readInt(),n);double growth=in.readDouble();if(!Double.isFinite(growth)||growth<0||growth>GROW_SECONDS||w.cells.get(cell)==0)throw new IOException("Invalid crop");w.crops.put(cell,new Crop(cell,id,growth));}
                w.pruneMissing();return w;
            }catch(IllegalStateException e){throw new IOException("Invalid genome data",e);}
        }
        boolean missing(int id){return id>0&&materials.get(id).genome.missing;}
        boolean pruneMissing(){
            boolean changed=false;
            changed=cells.removeIf(this::missing);
            if(crops.entrySet().removeIf(e->cells.get(e.getKey())==0||missing(e.getValue().material)))changed=true;
            if(owner==this){if(stock.keySet().removeIf(this::missing))changed=true;if(seeds.removeIf(s->missing(s.a())||missing(s.b())))changed=true;}
            return changed;
        }
        static int bounded(int n,int max)throws IOException{if(n<0||n>max)throw new IOException("Invalid save count");return n;}
        static int positive(int n,int max)throws IOException{if(n==0)throw new IOException("Invalid material ID");return bounded(n,max);}
    }
    static int byteAt(byte[] b,int i){return b.length==0?0:b[Math.floorMod(i,b.length)]&255;}

    // Naive Surface Nets: one vertex per sign-changing dual cell, at the
    // average of edge intersections. A quad around each crossed primal edge.
    static final class Mesh {
        final ArrayList<Tri> triangles=new ArrayList<>();
        final V[] verts=new V[(W+1)*(H+1)*(D+1)];
        static int vi(int x,int y,int z){return ((y+1)*(D+1)+z+1)*(W+1)+x+1;}
        V v(int x,int y,int z){return verts[vi(x,y,z)];}
        Mesh(World w){
            for(int y=-1;y<H;y++)for(int z=-1;z<D;z++)for(int x=-1;x<W;x++){
                int bits=0;for(int k=0;k<8;k++)if(w.get(x+(k&1),y+(k>>1&1),z+(k>>2&1))!=0)bits|=1<<k;
                if(bits==0||bits==255)continue;
                double sx=0,sy=0,sz=0;int n=0;
                for(int k=0;k<8;k++)for(int axis=0;axis<3;axis++)if((k&(1<<axis))==0){int other=k|(1<<axis);
                    if(((bits>>k)&1)==((bits>>other)&1))continue;
                    sx+=x+.5+(k&1)+(axis==0?.5:0);sy+=y+.5+(k>>1&1)+(axis==1?.5:0);sz+=z+.5+(k>>2&1)+(axis==2?.5:0);n++;
                }
                verts[vi(x,y,z)]=new V(sx/n,sy/n,sz/n);
            }
            for(int y=0;y<H;y++)for(int z=0;z<D;z++)for(int x=-1;x<W;x++){
                int a=w.get(x,y,z),b=w.get(x+1,y,z);if((a==0)==(b==0))continue;
                face(w,a!=0?idx(x,y,z):idx(x+1,y,z),a!=0?1:0,v(x,y-1,z-1),v(x,y,z-1),v(x,y,z),v(x,y-1,z));
            }
            for(int y=-1;y<H;y++)for(int z=0;z<D;z++)for(int x=0;x<W;x++){
                int a=w.get(x,y,z),b=w.get(x,y+1,z);if((a==0)==(b==0))continue;
                face(w,a!=0?idx(x,y,z):idx(x,y+1,z),a!=0?2:3,v(x-1,y,z-1),v(x,y,z-1),v(x,y,z),v(x-1,y,z));
            }
            for(int y=0;y<H;y++)for(int z=-1;z<D;z++)for(int x=0;x<W;x++){
                int a=w.get(x,y,z),b=w.get(x,y,z+1);if((a==0)==(b==0))continue;
                face(w,a!=0?idx(x,y,z):idx(x,y,z+1),a!=0?5:4,v(x-1,y-1,z),v(x,y-1,z),v(x,y,z),v(x-1,y,z));
            }
        }
        void face(World w,int i,int dir,V a,V b,V c,V d){if(a==null||b==null||c==null||d==null)return;int color=w.materials.get(w.cells.get(i)).color(x(i),y(i),z(i));int pick=(i+1)*8+dir;
            triangles.add(new Tri(a,b,c,lit(a,b,c,color,dir),pick));triangles.add(new Tri(a,c,d,lit(a,c,d,color,dir),pick));}
        static int lit(V a,V b,V c,int color,int dir){double ux=b.x-a.x,uy=b.y-a.y,uz=b.z-a.z,vx=c.x-a.x,vy=c.y-a.y,vz=c.z-a.z;double nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;double len=Math.sqrt(nx*nx+ny*ny+nz*nz);if(len==0)return color;if(nx*DX[dir]+ny*DY[dir]+nz*DZ[dir]<0)len=-len;double light=(-.4*nx+.85*ny+.34*nz)/len;return shade(color,.72+.28*light);}
    }
    // Orthographic software rasterizer: cached mesh, depth and logical-cell pick buffers.
    static final class View extends JPanel {
        final Game game; BufferedImage image; int[] pixels,pick; float[] depth;
        double cx=W/2.0,cz=D/2.0,cy=5,angle=Math.PI/4,scale=15,el=.62;
        double ca,sa,ce,se; int width,height; boolean dirty=true;
        View(Game g){game=g;setPreferredSize(new Dimension(900,680));setBackground(new Color(0x20333c));setFocusable(true);
            addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){requestFocusInWindow();if(dirty)render();game.click(hit(e.getX(),e.getY()),SwingUtilities.isRightMouseButton(e));}});
            addMouseMotionListener(new MouseMotionAdapter(){public void mouseMoved(MouseEvent e){game.inspect(hit(e.getX(),e.getY()));}});
            addMouseWheelListener(e->{scale=Math.max(7,Math.min(36,scale*Math.pow(1.12,-e.getPreciseWheelRotation())));invalidateImage();});
        }
        void invalidateImage(){dirty=true;repaint();}
        int hit(int sx,int sy){if(pick==null||getWidth()==0||getHeight()==0)return 0;int x=sx*width/getWidth(),y=sy*height/getHeight();return x>=0&&x<width&&y>=0&&y<height?pick[y*width+x]:0;}
        void pan(int dx,int dz){cx+= (ca*dx+sa*dz)*2;cz+=(-sa*dx+ca*dz)*2;cx=Math.max(-8,Math.min(W+8,cx));cz=Math.max(-8,Math.min(D+8,cz));invalidateImage();}
        V project(V p){double x=p.x-cx,z=p.z-cz,y=p.y-cy,h=sa*x+ca*z;return new V(width*.5+(ca*x-sa*z)*scale,height*.5+(se*h-ce*y)*scale,ce*h+se*y);}
        void draw(Tri t,boolean water){V a=project(t.a),b=project(t.b),c=project(t.c);double area=edge(a,b,c.x,c.y);if(Math.abs(area)<.0001)return;
            int x0=Math.max(0,(int)Math.floor(Math.min(a.x,Math.min(b.x,c.x)))),x1=Math.min(width-1,(int)Math.ceil(Math.max(a.x,Math.max(b.x,c.x))));
            int y0=Math.max(0,(int)Math.floor(Math.min(a.y,Math.min(b.y,c.y)))),y1=Math.min(height-1,(int)Math.ceil(Math.max(a.y,Math.max(b.y,c.y))));
            for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++){double u=edge(b,c,x+.5,y+.5)/area,v=edge(c,a,x+.5,y+.5)/area,w=1-u-v;if(u<0||v<0||w<0)continue;float z=(float)(u*a.z+v*b.z+w*c.z);int i=y*width+x;if(z<=depth[i])continue;
                if(water){int old=pixels[i];pixels[i]=rgb(((old>>16&255)*3+35*2)/5,((old>>8&255)*3+117*2)/5,((old&255)*3+147*2)/5);}
                else{depth[i]=z;pixels[i]=t.color;pick[i]=t.pick;}
            }
        }
        static double edge(V a,V b,double x,double y){return (b.x-a.x)*(y-a.y)-(b.y-a.y)*(x-a.x);}
        void box(double x,double y,double z,double w,double h,int color,int pick){V[] p=new V[8];for(int i=0;i<8;i++)p[i]=new V(x+(i&1)*w,y+(i>>1&1)*h,z+(i>>2&1)*w);int[][] faces={{0,2,6,4},{1,5,7,3},{2,3,7,6},{0,4,5,1},{0,1,3,2},{4,6,7,5}};for(int d=0;d<6;d++){int[] f=faces[d];int c=shade(color,d==2?1:d==0||d==5?.68:.84);draw(new Tri(p[f[0]],p[f[1]],p[f[2]],c,pick),false);draw(new Tri(p[f[0]],p[f[2]],p[f[3]],c,pick),false);}}
        void render(){width=Math.max(1,Math.min(1000,getWidth()));height=Math.max(1,Math.min(800,getHeight()));if(image==null||image.getWidth()!=width||image.getHeight()!=height){image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();depth=new float[width*height];pick=new int[width*height];}
            ca=Math.cos(angle);sa=Math.sin(angle);ce=Math.cos(el);se=Math.sin(el);
            for(int y=0;y<height;y++){int c=rgb(31+y*17/height,53+y*25/height,68+y*28/height);Arrays.fill(pixels,y*width,(y+1)*width,c);}Arrays.fill(depth,Float.NEGATIVE_INFINITY);Arrays.fill(pick,0);
            for(Tri t:game.mesh.triangles)draw(t,false);
            for(Crop c:game.world.crops.values()){
                double x=x(c.cell)+.5,y=y(c.cell)+1,z=z(c.cell)+.5,p=c.growth/GROW_SECONDS,h=.18+p*1.35;int key=(c.cell+1)*8+2;
                box(x-.045,y,z-.045,.09,h,0x78a765,key);int count=Math.min(YIELD,(int)(p*YIELD));
                for(int j=0;j<count;j++){double a=j*2.399963;double xx=x+Math.cos(a)*.24,zz=z+Math.sin(a)*.24;double yy=y+.18+(j/(double)YIELD)*h;box(xx-.12,yy,zz-.12,.24,.24,game.world.materials.get(c.material).palette[j%16],key);}
            }
            V a=new V(0,WATER,0),b=new V(W,WATER,0),c=new V(W,WATER,D),d=new V(0,WATER,D);draw(new Tri(a,b,c,0,0),true);draw(new Tri(a,c,d,0,0),true);dirty=false;
        }
        protected void paintComponent(Graphics g){super.paintComponent(g);if(dirty||image==null||width!=Math.min(1000,getWidth())||height!=Math.min(800,getHeight()))render();g.drawImage(image,0,0,getWidth(),getHeight(),null);}
    }
    // Small Bell Lab-inspired modal renderer: actual bell profile ratios,
    // amplitudes and tails; genome directly controls pitch, brightness and decay.
    static byte[] resonance(byte[] genome){
        double[] ratios={.5,1,1.2,1.5,2,2.76,3,4.07,5.43,6.79};
        double[] weights={.45,1,.65,.35,.8,.3,.22,.18,.12,.08};
        double[] tails={1.5,1,.85,.7,.8,.45,.4,.3,.22,.16};
        int rate=22050,n=rate*2;double[] wave=new double[n];double peak=0;
        double pitch=130+byteAt(genome,0)*2.1, brightness=byteAt(genome,1)/255.0, decay=.15+byteAt(genome,2)/255.0*.65;
        for(int j=0;j<ratios.length;j++){double f=pitch*ratios[j],amp=weights[j]*Math.pow(Math.max(1,ratios[j]),-2+1.85*brightness),tau=decay*tails[j];if(f>=rate*.5)continue;
            for(int i=0;i<n;i++){double t=i/(double)rate;wave[i]+=amp*Math.exp(-t/tau)*Math.sin(2*Math.PI*f*t);}}
        for(int i=0;i<n;i++){double t=i/(double)rate;wave[i]*=(.5-.5*Math.cos(Math.PI*Math.min(1,t/.005)))*Math.min(1,(n-1-i)/(rate*.15));peak=Math.max(peak,Math.abs(wave[i]));}
        byte[] pcm=new byte[n*2];for(int i=0;i<n;i++){int v=(int)(wave[i]/Math.max(peak,1e-12)*13000);pcm[2*i]=(byte)v;pcm[2*i+1]=(byte)(v>>8);}return pcm;
    }
    static final class Game {
        World world;Mesh mesh;View view; JFrame frame;
        final DefaultListModel<Integer> inventory=new DefaultListModel<>();final DefaultListModel<Seed> seedModel=new DefaultListModel<>();
        final JList<Integer> items=new JList<>(inventory);final JList<Seed> seedList=new JList<>(seedModel);
        final JLabel parents=new JLabel(), status=new JLabel(" "), inspect=new JLabel("Hover a material"), stats=new JLabel();
        int parentA,parentB,hoverKey; boolean sounding;String mode="DIG";long last=System.nanoTime();
        Game(World w){world=w;mesh=new Mesh(w);}
        void start(){frame=new JFrame("Maritime Age | prototype 01");view=new View(this);frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);frame.addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){if(saveWorld()||JOptionPane.showConfirmDialog(frame,"Save failed. Quit without saving?","Unsaved world",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION){frame.dispose();}}});
            JPanel side=new JPanel();side.setLayout(new BoxLayout(side,BoxLayout.Y_AXIS));side.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));side.setPreferredSize(new Dimension(330,650));
            side.add(new JLabel("MARITIME AGE / 01"));side.add(Box.createVerticalStrut(8));side.add(stats);side.add(Box.createVerticalStrut(8));
            ButtonGroup group=new ButtonGroup();JPanel modes=new JPanel(new GridLayout(2,2,4,4));for(String m:List.of("DIG","BUILD","PLANT","HARVEST")){JToggleButton b=new JToggleButton(m);group.add(b);modes.add(b);b.setSelected(m.equals(mode));b.addActionListener(e->{mode=m;view.requestFocusInWindow();});bind(modes,"mode"+m,KeyStroke.getKeyStroke(switch(m){case "DIG"->"1";case "BUILD"->"2";case "PLANT"->"3";default->"4";}),()->{b.doClick();});}side.add(modes);
            side.add(Box.createVerticalStrut(8));side.add(new JLabel("Specimens: select material"));items.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            items.setCellRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){int id=(Integer)v;Material m=world.materials.get(id);JLabel label=(JLabel)super.getListCellRendererComponent(l,"M"+id+"  ×"+world.count(id)+"  |  "+m.genome.size+" B",i,selected,focus);label.setIcon(new Icon(){public int getIconWidth(){return 14;}public int getIconHeight(){return 14;}public void paintIcon(Component c,Graphics g,int x,int y){g.setColor(new Color(m.palette[0]));g.fillRect(x,y,13,13);}});label.setToolTipText(m.name);return label;}});
            items.addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&items.getSelectedValue()!=null){int id=items.getSelectedValue();Material m=world.materials.get(id);say("M"+id+": "+m.name);}});
            JScrollPane inv=new JScrollPane(items);inv.setPreferredSize(new Dimension(280,155));side.add(inv);
            JPanel p=new JPanel(new GridLayout(1,2,4,4));p.add(button("Set parent A",()->{parentA=selected();refreshParents();}));p.add(button("Set parent B",()->{parentB=selected();refreshParents();}));side.add(p);side.add(parents);side.add(button("Seed machine: combine parents",()->{try{world.makeSeed(parentA,parentB);say("Seed made. Select it and plant on an exposed block.");refresh();seedList.setSelectedIndex(seedModel.size()-1);}catch(RuntimeException e){say(e.getMessage());}}));
            side.add(Box.createVerticalStrut(6));side.add(new JLabel("Seeds: select before planting"));JScrollPane sp=new JScrollPane(seedList);sp.setPreferredSize(new Dimension(280,95));side.add(sp);side.add(Box.createVerticalStrut(6));side.add(inspect);
            side.add(new JLabel("<html>Left click: active tool<br>Right click: place selected material<br>WASD pan · Q/E rotate · wheel zoom<br>1 dig · 2 build · 3 plant · 4 harvest<br>T: strike material with tuning fork</html>"));
            JPanel commands=new JPanel(new GridLayout(1,2,4,4));commands.add(button("Save",this::save));commands.add(button("New world",()->{if(JOptionPane.showConfirmDialog(frame,"Replace current world? Source files stay untouched.","New world",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION){try{world=World.create(SOURCE);parentA=parentB=0;changed();refresh();save();say("New world generated.");}catch(IOException e){say(e.toString());}}}));side.add(commands);
            for(Component child:side.getComponents())if(child instanceof JComponent j){j.setAlignmentX(Component.LEFT_ALIGNMENT);if(j instanceof JButton||j instanceof JLabel)j.setMaximumSize(new Dimension(Integer.MAX_VALUE,j.getPreferredSize().height));}
            JPanel root=new JPanel(new BorderLayout());root.add(view,BorderLayout.CENTER);root.add(side,BorderLayout.EAST);status.setBorder(BorderFactory.createEmptyBorder(5,8,5,8));root.add(status,BorderLayout.SOUTH);frame.setContentPane(root);
            bind(root,"left",KeyStroke.getKeyStroke("W"),()->view.pan(0,-1));bind(root,"right",KeyStroke.getKeyStroke("S"),()->view.pan(0,1));bind(root,"west",KeyStroke.getKeyStroke("A"),()->view.pan(-1,0));bind(root,"east",KeyStroke.getKeyStroke("D"),()->view.pan(1,0));bind(root,"rotL",KeyStroke.getKeyStroke("Q"),()->{view.angle-=Math.PI/12;view.invalidateImage();});bind(root,"rotR",KeyStroke.getKeyStroke("E"),()->{view.angle+=Math.PI/12;view.invalidateImage();});
            bind(root,"tune",KeyStroke.getKeyStroke("T"),this::tune);
            refresh();say(world.sourceNote);frame.pack();frame.setMinimumSize(new Dimension(850,540));frame.setLocationRelativeTo(null);frame.setVisible(true);view.requestFocusInWindow();
            new javax.swing.Timer(150,e->{long now=System.nanoTime();double dt=Math.min(.5,(now-last)/1e9);last=now;if(world.tick(dt))view.invalidateImage();}).start();
        }
        static JButton button(String text,Runnable action){JButton b=new JButton(text);b.addActionListener(e->action.run());return b;}
        static void bind(JComponent c,String name,KeyStroke key,Runnable action){c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(key,name);c.getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}});}
        int selected(){Integer id=items.getSelectedValue();return id==null?0:id;}
        void refreshParents(){parents.setText("Parents: "+(parentA==0?"—":"M"+parentA)+" / "+(parentB==0?"—":"M"+parentB));}
        void refresh(){Integer old=items.getSelectedValue();int s=seedList.getSelectedIndex();inventory.clear();for(int id:world.stock.keySet())inventory.addElement(id);if(old!=null&&world.count(old)>0)items.setSelectedValue(old,true);else if(!inventory.isEmpty())items.setSelectedIndex(0);seedModel.clear();for(Seed seed:world.seeds)seedModel.addElement(seed);if(!seedModel.isEmpty())seedList.setSelectedIndex(clamp(s,0,seedModel.size()-1));refreshParents();stats.setText("<html>"+(world.materials.size()-1)+" materials · "+world.crops.size()+" stalks<br>"+world.totalBytes+" genome bytes stored</html>");}
        void say(String text){status.setText(text==null?" ":text);}
        void inspect(int key){hoverKey=key;if(key==0){inspect.setText("Hover a material");return;}int i=key/8-1;if(i<0||i>=world.cells.length||world.cells.get(i)==0)return;int id=world.cells.get(i);Crop c=world.crops.get(i);inspect.setText("<html>M"+id+" | mass "+world.materials.get(id).genome.size+" bytes<br>"+(c!=null?(c.growth>=GROW_SECONDS?"Mature: harvest":"Growing "+(int)(100*c.growth/GROW_SECONDS)+"%"):(world.sky(i)?"Sunlit":"No direct sunlight"))+"</html>");}
        void tune(){if(hoverKey==0||sounding)return;int i=hoverKey/8-1;if(i<0||i>=world.cells.length||world.cells.get(i)==0)return;Crop c=world.crops.get(i);int id=c!=null?c.material:world.cells.get(i);Genome genome=world.materials.get(id).genome;sounding=true;say("Struck M"+id+" with the tuning fork.");
            Thread worker=new Thread(()->{try{byte[] pcm=genome.sound();AudioFormat format=new AudioFormat(22050,16,1,true,false);try(SourceDataLine line=AudioSystem.getSourceDataLine(format)){line.open(format);line.start();line.write(pcm,0,pcm.length);line.drain();}}catch(Exception e){SwingUtilities.invokeLater(()->say("Audio unavailable: "+e.getMessage()));}finally{SwingUtilities.invokeLater(()->sounding=false);}},"tuning-fork");worker.setDaemon(true);worker.start();}
        void changed(){mesh=new Mesh(world);view.invalidateImage();}
        void click(int key,boolean right){if(key==0){say("Aim at an exposed surface.");return;}int i=key/8-1,dir=key%8;if(i<0||i>=world.cells.length||dir>5||world.cells.get(i)==0)return;String action=right?"BUILD":mode;
            try{switch(action){
                case "DIG"->{if(world.crops.containsKey(i))throw new IllegalStateException("Harvest the stalk first.");int id=world.cells.get(i);world.give(id,1);world.cells.set(i,0);changed();refresh();items.setSelectedValue(id,true);say("Dug M"+id+" ("+world.materials.get(id).genome.size+" bytes).");}
                case "BUILD"->{int id=selected();if(id==0||world.count(id)==0)throw new IllegalStateException("Select a specimen to place.");int xx=x(i)+DX[dir],yy=y(i)+DY[dir],zz=z(i)+DZ[dir];if(!inside(xx,yy,zz)||world.get(xx,yy,zz)!=0)throw new IllegalStateException("No free cell there.");if(dir==2&&world.crops.containsKey(i))throw new IllegalStateException("The stalk occupies that space.");world.cells.set(idx(xx,yy,zz),id);world.give(id,-1);changed();refresh();say("Placed M"+id+".");}
                case "PLANT"->{if(dir!=2)throw new IllegalStateException("Plant on the upper face of a block.");Crop c=world.plant(i,seedList.getSelectedIndex());view.invalidateImage();refresh();say("Planted. The stalk will mature in sunlight.");}
                case "HARVEST"->{world.harvest(i);view.invalidateImage();refresh();say("Harvested "+YIELD+" identical specimens.");}
            }}catch(RuntimeException ex){say(ex.getMessage());}
        }
        void save(){saveWorld();}
        boolean saveWorld(){try{world.save(SAVE);say("Saved to "+SAVE.toAbsolutePath());return true;}catch(IOException e){say("Save failed: "+e.getMessage());return false;}}
    }
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void selfTest() throws Exception {
        check(Arrays.equals(cross(new byte[]{(byte)0xf0,0},new byte[]{15,0},new byte[]{(byte)0xaa},0),new byte[]{(byte)0xa5}),"crossover and trailing zero trim");
        check(cross(new byte[]{0},new byte[0],new byte[0],0).length==0,"empty child");
        check(Arrays.equals(cross(new byte[]{1,2,3},new byte[]{1,2,3},new byte[]{0,5},0),new byte[]{1,2,3}),"self clone");
        check(Arrays.equals(cross(new byte[]{(byte)255,(byte)255},new byte[0],new byte[]{1,2},1),new byte[]{2,1}),"cyclic soil and offset");
        World w=new World();int a=w.add(new byte[]{1,2},"a"),b=w.add(new byte[]{3},"b"),s=w.add(new byte[]{(byte)255,0},"soil");int i=idx(10,WATER+1,10);w.cells.set(i,s);w.give(a,2);w.give(b,1);w.makeSeed(a,b);Crop c=w.plant(i,0);check(c.material>0&&w.count(a)==1&&w.count(b)==0,"plant consumes seed and parents");w.cells.set(idx(10,WATER+4,10),s);w.tick(20);check(c.growth==0,"roof prevents growth");w.cells.set(idx(10,WATER+4,10),0);w.tick(20);w.harvest(i);check(w.count(c.material)>=YIELD,"harvest clones");
        check(new Mesh(w).triangles.size()==12,"isolated surface nets solid");Path p=Files.createTempFile("maritime-test", ".save");try{w.save(p);World r=World.load(p);check(w.cells.equals(r.cells)&&w.stock.equals(r.stock)&&w.cursor==r.cursor&&w.materials.size()==r.materials.size(),"save/load");}finally{Files.deleteIfExists(p);}
        World demo=World.create(SOURCE);Mesh mesh=new Mesh(demo);check(mesh.triangles.size()>0,"world generation");System.out.printf("Self-tests passed. %d genomes, %d triangles, %d cells.%n",demo.materials.size()-1,mesh.triangles.size(),demo.cells.length);
        // Render offscreen in a headless JVM and verify actual logical picks.
        Game g=new Game(demo);View v=new View(g);v.setSize(900,680);long t=System.nanoTime();v.render();int picked=0;for(int k:v.pick)if(k!=0)picked++;check(picked>1000,"visible selectable terrain");check(resonance(new byte[]{42,83,17}).length==88200,"resonance PCM length");System.out.printf("Offscreen render: %.1f ms, %d pickable pixels.%n",(System.nanoTime()-t)/1e6,picked);
    }
    public static void main(String[] args)throws Exception{
        if(args.length==1&&args[0].equals("--self-test")){selfTest();return;}
        World w=Files.exists(SAVE)?World.load(SAVE):World.create(SOURCE);
        SwingUtilities.invokeLater(()->new Game(w).start());
    }
}
