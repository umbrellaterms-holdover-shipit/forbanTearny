package maritime;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;

import javax.sound.sampled.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.*;
import java.time.LocalTime;
import java.util.List;
import java.util.function.Consumer;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.glfw.Callbacks.glfwFreeCallbacks;
import static org.lwjgl.opengl.GL33.*;

/** Prototype 02: hardware-accelerated creative flight, using Prototype 01's world. */
public final class MaritimeGPU {
    static final float SPEED = Scale06.cells(5f), FAST_SPEED = Scale06.cells(12f), REACH = Scale06.cells(12f), SENSITIVITY = .0025f;
    static final double CROP_UPDATE = .12, HUD_UPDATE = .2;
    static final int HUD_W = 1280, HUD_H = 800;
    static final int SLOT=64, GRID_X=320, GRID_Y=220, BAG_BAR_Y=465, PLAY_BAR_Y=652;
    static final String[] TOOLS = {"", "Shovel", "Pitchfork", "Seed machine", "Hammer", "Physics wand"};

    static final String VERTEX = """
        #version 330 core
        layout(location=0) in vec3 position;
        layout(location=1) in vec3 color;
        layout(location=2) in vec3 normal;
        layout(location=3) in vec2 optical;
        layout(location=4) in vec3 textureCoordinate;
        layout(location=5) in vec4 textureProfile;
        uniform mat4 camera;
        uniform vec3 regionOffset;
        uniform vec4 objectRotation;
        vec3 rotateQ(vec3 p){vec3 t=2.0*cross(objectRotation.xyz,p);return p+objectRotation.w*t+cross(objectRotation.xyz,t);}
        out vec3 tint;
        out vec3 worldPos;
        out vec3 surfaceNormal;
        out vec2 finish;
        out vec3 grainPos;
        flat out vec4 grainProfile;
        void main() { worldPos=rotateQ(position)+regionOffset; gl_Position=camera*vec4(worldPos,1.0); tint=color; surfaceNormal=rotateQ(normal); finish=optical; grainPos=textureCoordinate; grainProfile=textureProfile; }
        """;
    static final String FRAGMENT = """
        #version 330 core
        in vec3 tint;
        in vec3 worldPos;
        in vec3 surfaceNormal;
        in vec2 finish;
        in vec3 grainPos;
        flat in vec4 grainProfile;
        uniform vec3 eyePos;
        uniform float opacity;
        uniform bool useTextures;
        out vec4 pixel;
        """+Texture06.GLSL+"""
        void main() {
            vec3 n=normalize(surfaceNormal),v=normalize(eyePos-worldPos);
            if(dot(n,v)<0.0)n=-n;
            vec3 sun=normalize(vec3(-0.4,0.85,0.34));
            float lambert=max(0.0,dot(n,sun));
            float grain=useTextures?materialGrain(grainPos,grainProfile):0.0;
            float rough=clamp(finish.y+grain*.45,0.02,1.0);
            float shine=pow(max(0.0,dot(n,normalize(sun+v))),mix(100.0,5.0,rough));
            vec3 r=reflect(-v,n);
            vec3 sky=mix(vec3(0.20,0.24,0.26),vec3(0.72,0.88,1.0),smoothstep(-0.3,0.9,r.y));
            float fresnel=0.12+0.45*pow(1.0-max(0.0,dot(n,v)),3.0);
            vec3 base=tint*(1.0+grain)*(0.57+0.43*lambert);
            vec3 result=mix(base,sky,finish.x*fresnel*(1.0-0.65*rough));
            result+=vec3(1.0,0.96,0.83)*shine*finish.x*(1.0-0.5*rough);
            pixel=vec4(clamp(result,0.0,1.0),opacity);
        }
        """;
    static final String HUD_VERTEX = """
        #version 330 core
        uniform vec2 extent;
        out vec2 uv;
        void main() {
            vec2 p=vec2(float(gl_VertexID & 1),float(gl_VertexID >> 1));
            uv=p;
            gl_Position=vec4(-1.0+2.0*p.x*extent.x,1.0-2.0*p.y*extent.y,0,1);
        }
        """;
    static final String HUD_FRAGMENT = """
        #version 330 core
        uniform sampler2D panel;
        in vec2 uv;
        out vec4 pixel;
        void main() { pixel=texture(panel,uv); }
        """;

    static int program(String vertex, String fragment) {
        int vs=0, fs=0, p=0;
        try {
            vs=GraphicsTest.shader(GL_VERTEX_SHADER,vertex);
            fs=GraphicsTest.shader(GL_FRAGMENT_SHADER,fragment);
            p=glCreateProgram();
            glAttachShader(p,vs); glAttachShader(p,fs); glLinkProgram(p);
            if(glGetProgrami(p,GL_LINK_STATUS)==GL_FALSE)
                throw new IllegalStateException(glGetProgramInfoLog(p));
            return p;
        } catch(RuntimeException e) {
            if(p!=0) glDeleteProgram(p);
            throw e;
        } finally {
            if(vs!=0) glDeleteShader(vs);
            if(fs!=0) glDeleteShader(fs);
        }
    }

    // Cached vertex buffers. The rhombic Surface Nets mesh supplies exact
    // cell/face IDs for CPU ray picking, so the rendered surface is editable.
    static final class GpuMesh implements AutoCloseable {
        final int vao=glGenVertexArrays(), vbo=glGenBuffers(), ebo=glGenBuffers();
        int count;boolean indexed;Render06.Bounds bounds;
        GpuMesh() {
            glBindVertexArray(vao); glBindBuffer(GL_ARRAY_BUFFER,vbo);
            glVertexAttribPointer(0,3,GL_FLOAT,false,72,0L); glEnableVertexAttribArray(0);
            glVertexAttribPointer(1,3,GL_FLOAT,false,72,12L); glEnableVertexAttribArray(1);
            glVertexAttribPointer(2,3,GL_FLOAT,false,72,24L); glEnableVertexAttribArray(2);
            glVertexAttribPointer(3,2,GL_FLOAT,false,72,36L); glEnableVertexAttribArray(3);
            glVertexAttribPointer(4,3,GL_FLOAT,false,72,44L); glEnableVertexAttribArray(4);
            glVertexAttribPointer(5,4,GL_FLOAT,false,72,56L); glEnableVertexAttribArray(5);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,ebo);glBindVertexArray(0);
        }
        void upload(List<MaritimeAge.Tri> tris,int usage,MaritimeAge.World world,Map<MaritimeAge.V,MaritimeAge.V> normals){upload(tris,usage,world,normals,null);}
        void upload(List<MaritimeAge.Tri> tris,int usage,MaritimeAge.World world,Map<MaritimeAge.V,MaritimeAge.V> normals,Physics04.Body body) {
            MaritimeAge.V anchor=body==null?new MaritimeAge.V(-RegionGrid.x(world.region),0,-RegionGrid.z(world.region)):
                body.blocks.stream().min(Comparator.comparingLong(Physics04.Block::uid)).map(Physics04.Block::local).orElse(Physics04.ZERO);
            float[] data=MeshPrep06.pack(tris,normals,key->{
                int cell=RhombicMesh.cell(key),dir=RhombicMesh.face(key),id=body==null?world.cells.get(cell):body.blocks.get(cell).surfaceMaterial(dir);
                if(body==null&&dir==RhombicMesh.CROP){var crop=world.crops.get(cell);if(crop!=null)id=crop.material;}
                return id>0?world.materials.get(id):null;
            },anchor,body!=null);
            upload(data,usage);
        }
        void upload(float[] data,int usage){upload(Render06.pack(data),usage);}
        void upload(Render06.Packed data,int usage){
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER,vbo);glBufferData(GL_ARRAY_BUFFER,data.vertices(),usage);
            indexed=data.indices()!=null;count=data.count();bounds=data.bounds();
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,ebo);
            if(indexed)glBufferData(GL_ELEMENT_ARRAY_BUFFER,data.indices(),usage);
            else glBufferData(GL_ELEMENT_ARRAY_BUFFER,0L,usage);
            glBindVertexArray(0);
        }
        void draw() { if(count==0)return;glBindVertexArray(vao);if(indexed)glDrawElements(GL_TRIANGLES,count,GL_UNSIGNED_INT,0L);else glDrawArrays(GL_TRIANGLES,0,count); }
        public void close() { glDeleteBuffers(ebo);glDeleteBuffers(vbo);glDeleteVertexArrays(vao); }
    }

    static final class Hud implements AutoCloseable {
        final int program=program(HUD_VERTEX,HUD_FRAGMENT);
        final int vao=glGenVertexArrays(), texture=glGenTextures();
        final int extent=glGetUniformLocation(program,"extent");
        final HudDamage06 damage=new HudDamage06(HUD_W,HUD_H);
        long uploadedBytes;
        int uploadRects;
        final ByteBuffer rgba=BufferUtils.createByteBuffer(HUD_W*HUD_H*4);
        Hud() {
            glBindTexture(GL_TEXTURE_2D,texture);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,HUD_W,HUD_H,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
            glUseProgram(program); glUniform1i(glGetUniformLocation(program,"panel"),0);
        }
        void update(List<HudDamage06.Layer> layers) {
            var changed=damage.update(layers);uploadRects=changed.size();uploadedBytes=0;
            if(changed.isEmpty())return;
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture);
            for(var r:changed){
                rgba.clear();
                for(int y=r.y;y<r.y+r.height;y++)for(int x=r.x;x<r.x+r.width;x++){
                    int c=damage.pixels[y*HUD_W+x];
                    rgba.put((byte)(c>>16)).put((byte)(c>>8)).put((byte)c).put((byte)(c>>24));
                }
                rgba.flip();glTexSubImage2D(GL_TEXTURE_2D,0,r.x,r.y,r.width,r.height,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
                uploadedBytes+=4L*r.width*r.height;
            }
        }
        void draw(int w,int h) {
            glDisable(GL_DEPTH_TEST); glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
            glUseProgram(program); glUniform2f(extent,1f,1f);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture);
            glBindVertexArray(vao);glDrawArrays(GL_TRIANGLE_STRIP,0,4);
            glDisable(GL_BLEND);glEnable(GL_DEPTH_TEST);
        }
        public void close() {glDeleteTextures(texture);glDeleteVertexArrays(vao);glDeleteProgram(program);}
    }

    final MaritimeAge.World world;
    final Vector3f eye=new Vector3f(), look=new Vector3f();
    final Matrix4f matrix=new Matrix4f();
    final float[] matrixData=new float[16];
    static final int CHUNK=16,NX=(MaritimeAge.W+CHUNK-1)/CHUNK,NZ=(MaritimeAge.D+CHUNK-1)/CHUNK,NY=(MaritimeAge.H+CHUNK-1)/CHUNK,SECTIONS=NX*NZ*NY;
    static int section(int x,int y,int z){return (y*NZ+z)*NX+x;}
    static int sectionX(int k){return k%NX;}
    static int sectionZ(int k){return k/NX%NZ;}
    static int sectionY(int k){return k/(NX*NZ);}
    final RegionGrid grid;
    final Controls04 controls;
    final Physics04 physics;
    final Audio04 audio;
    WindAudio05 windAudio;
    final WindAnalysis06 windAnalysis=new WindAnalysis06();
    boolean windActive;
    List<WindScene05.Mix> windMix=List.of();
    double windGain=-1;
    double windAudioTime;
    int audibleMaterials;
    Jolt04 jolt;
    final Material04 identity=new Material04();
    final Map<Long,BodyView> objects=new LinkedHashMap<>();
    Physics04.Body pickedBody;
    boolean flying=false,debug=false;
    int binding=-1;
    long messageUntil;
    static final double EYE_HEIGHT=Scale06.EYE;
    static final class BodyView implements AutoCloseable{
        final GpuMesh mesh=new GpuMesh();List<MaritimeAge.Tri> triangles=List.of();int revision=-1;
        List<WindScene05.Sample> acoustic;
        Ray06.Index picking;MaritimeAge.V lastPickPos;Physics04.Q lastPickRotation;int lastPickState=-1;
        public void close(){mesh.close();}
    }
    final Map<Integer,Tile> tiles=new LinkedHashMap<>();
    List<Integer> wanted=List.of();
    Tile pickedTile;
    static final class Tile implements AutoCloseable{
        final MaritimeAge.World world;
        final RhombicMesh[] meshes=new RhombicMesh[SECTIONS];
        final Ray06.Index[] picking=new Ray06.Index[SECTIONS];Ray06.Index cropPicking;
        final BitSet seamDirty=new BitSet(SECTIONS),ready=new BitSet(SECTIONS);
        final long[] revisions=new long[SECTIONS];
        boolean needsSurface(int k){return world.cells.needsSurface(sectionX(k),sectionY(k),sectionZ(k));}
        boolean columnReady(int x,int z){for(int y=0;y<NY;y++)if(!ready.get(section(x,y,z)))return false;return true;}
        final Map<Integer,List<WindScene05.Sample>> acoustic=new HashMap<>();
        final GpuMesh[] terrain=new GpuMesh[SECTIONS];
        final ArrayList<MaritimeAge.Tri> cropTris=new ArrayList<>();
        final GpuMesh crops=new GpuMesh();
        boolean dirtyCrops=true;
        Tile(MaritimeAge.World world){this.world=world;for(int k=0;k<SECTIONS;k++)if(!needsSurface(k))ready.set(k);}
        public void close(){crops.close();for(var m:terrain)if(m!=null)m.close();}
    }
    GpuMesh water;
    Hud hud;
    long window;
    int shader,cameraUniform,opacityUniform,eyeUniform,offsetUniform,rotationUniform,textureUniform;
    final MaritimeInventory inventory;
    int screen=0,mouseX,mouseY; // 0 play, 1 pause, 2 inventory
    final int[] windowW={1},windowH={1};
    float yaw=0,pitch=-.55f;
    double lastX,lastY,cropTime,hudTime;
    boolean firstMouse=true,captured=false,dirtyHud=true;
    volatile boolean sounding;
    volatile String message="Welcome. Dig, breed, plant, harvest, build.";
    int hit;
    double fps;
    long lastSave=System.currentTimeMillis();String saveStatus="Loaded snapshot";
    MaritimeGPU(Build03.Session session)throws java.io.IOException {
        this.world=session.world();
        world.rhombic=true;
        inventory=session.inventory();grid=new RegionGrid(world);controls=new Controls04();physics=new Physics04(world,inventory.crafting);audio=new Audio04();
        inventory.sync(world);spawn();
        int slot=Build03.active();if(slot>=0){var camera=physics.read(Build03.slot(slot).resolve("physics.ma4"));if(camera!=null){eye.set((float)camera.eye().x(),(float)camera.eye().y(),(float)camera.eye().z());yaw=camera.yaw();pitch=camera.pitch();}}
    }
    void spawn(){
        int x=MaritimeAge.W/2,z=MaritimeAge.D/2,y=MaritimeAge.H-1;
        int best=Integer.MAX_VALUE;
        for(int zz=0;zz<MaritimeAge.D;zz++)for(int xx=0;xx<MaritimeAge.W;xx++){int yy=world.cells.highest(xx,zz);if(yy<0)continue;
            int d=(xx-MaritimeAge.W/2)*(xx-MaritimeAge.W/2)+(zz-MaritimeAge.D/2)*(zz-MaritimeAge.D/2);
            if(d<best){best=d;x=xx;y=yy;z=zz;}
        }
        var spawn=RhombicMesh.center(MaritimeAge.idx(x,y,z));
        eye.set((float)spawn.x()+RegionGrid.x(world.region),(float)(spawn.y()+EYE_HEIGHT+1),(float)spawn.z()+RegionGrid.z(world.region));hit=0;
    }
    Vector3f direction() {
        float cp=(float)Math.cos(pitch);
        return look.set((float)Math.sin(yaw)*cp,(float)Math.sin(pitch),-(float)Math.cos(yaw)*cp);
    }
    int meshCell(Tile tile,int x,int y,int z){
        if(y<0||y>=MaritimeAge.H)return 0;
        if(MaritimeAge.inside(x,y,z))return tile.world.get(x,y,z);
        int gx=RegionGrid.x(tile.world.region)+x,gz=RegionGrid.z(tile.world.region)+z;
        int id=grid.at(gx+.5,gz+.5);var neighbor=grid.loaded.get(id);
        return neighbor==null?0:neighbor.get(gx-RegionGrid.x(id),y,gz-RegionGrid.z(id));
    }
    MeshPrep06.Snapshot snapshot(Tile tile,int k){
        return new MeshPrep06.Snapshot(tile.world.region,sectionX(k)*CHUNK,sectionY(k)*CHUNK,sectionZ(k)*CHUNK,
            tile.world.rhombic,tile.needsSurface(k),(x,y,z)->meshCell(tile,x,y,z),tile.world.materials::get);
    }
    void install(Tile tile,int k,MeshPrep06.Prepared prepared){
        // A replacement GPU buffer is staged before altering native collision.
        // If native installation fails, keep the previous visible mesh.
        GpuMesh replacement=null;
        try{
            if(prepared.render().count()!=0){replacement=new GpuMesh();replacement.upload(prepared.render(),GL_STATIC_DRAW);}
            jolt.terrain(tile.world.region,k,prepared.collision(),Physics04.v(RegionGrid.x(tile.world.region),0,RegionGrid.z(tile.world.region)));
        }catch(RuntimeException|Error ex){if(replacement!=null)replacement.close();throw ex;}
        var old=tile.terrain[k];tile.terrain[k]=replacement;tile.meshes[k]=prepared.mesh();tile.picking[k]=prepared.picking();pickDirty=true;
        tile.ready.set(k);tile.acoustic.remove(k);if(!prepared.acoustic().isEmpty())tile.acoustic.put(k,prepared.acoustic());tile.seamDirty.clear(k);
        if(old!=null)old.close();
    }
    // Only the hidden-window bootstrap uses synchronous preparation.
    void rebuild(Tile tile,int k){install(tile,k,MeshPrep06.prepare(snapshot(tile,k)));}
    record MeshJob(int region,MeshPrep06.Stamp stamp,java.util.concurrent.Future<MeshPrep06.Prepared> future){}
    MeshJob meshJob;
    boolean meshStreaming;
    void meshFailure(int region,int k,Throwable ex){
        meshRetry.put(Jolt04.key(region,k),System.currentTimeMillis()+15_000);
        meshError="Region "+region+" mesh "+k+": "+ex.getClass().getSimpleName()+": "+ex.getMessage();
        System.err.println(meshError);ex.printStackTrace(System.err);dirtyHud=true;
    }
    void pollMesh(){
        var job=meshJob;if(job==null||!job.future().isDone())return;
        meshJob=null;var tile=tiles.get(job.region());int k=job.stamp().section();
        if(tile==null||!job.stamp().current(tile,tile.revisions[k]))return;
        try{install(tile,k,job.future().get());meshRetry.remove(Jolt04.key(job.region(),k));dirtyHud=true;}
        catch(InterruptedException ex){Thread.currentThread().interrupt();}
        catch(java.util.concurrent.ExecutionException ex){meshFailure(job.region(),k,ex.getCause());}
        catch(RuntimeException ex){meshFailure(job.region(),k,ex);}
    }
    void requestMesh(Tile tile,int k){
        if(meshJob!=null)return;
        var stamp=new MeshPrep06.Stamp(tile,k,tile.revisions[k]);var data=snapshot(tile,k);
        meshJob=new MeshJob(tile.world.region,stamp,grid.worker.submit(()->MeshPrep06.prepare(data)));
    }
    // Invalidate the edited volume plus the occupancy/relaxation halo, not
    // the full height of the mountain. Region arrival/departure still checks
    // its entire vertical seam.
    void invalidateMeshes(int minX,int minY,int minZ,int maxX,int maxY,int maxZ){
        pickDirty=true;
        int halo=RhombicMesh.HALO+1;
        for(var tile:tiles.values()){
            int ox=RegionGrid.x(tile.world.region),oz=RegionGrid.z(tile.world.region);
            if(maxX<ox-halo||minX>=ox+MaritimeAge.W+halo||maxZ<oz-halo||minZ>=oz+MaritimeAge.D+halo)continue;
            for(int y=Math.max(0,Math.floorDiv(minY-halo,CHUNK));y<=Math.min(NY-1,Math.floorDiv(maxY+halo,CHUNK));y++)
                for(int z=0;z<NZ;z++)for(int x=0;x<NX;x++){
                    int gx=ox+x*CHUNK,gz=oz+z*CHUNK,k=section(x,y,z);
                    if(maxX<gx-halo||minX>=gx+CHUNK+halo||maxZ<gz-halo||minZ>=gz+CHUNK+halo)continue;
                    // Even an unready section may have a worker snapshot.
                    // A revision bump rejects results prepared before this edit.
                    tile.revisions[k]++;
                    meshRetry.remove(Jolt04.key(tile.world.region,k));
                    if(tile.meshes[k]==null&&!tile.needsSurface(k)){tile.ready.set(k);tile.seamDirty.clear(k);continue;}
                    tile.seamDirty.set(k);
                }
        }
        dirtyHud=true;
    }
    void terrainChanged(Tile tile,int cell){
        grid.changed(tile.world);tile.dirtyCrops=true;
        int x=RegionGrid.x(tile.world.region)+MaritimeAge.x(cell),y=MaritimeAge.y(cell),z=RegionGrid.z(tile.world.region)+MaritimeAge.z(cell);
        invalidateMeshes(x,y,z,x,y,z);
    }
    void regionChanged(int id){
        int x=RegionGrid.x(id),z=RegionGrid.z(id);
        invalidateMeshes(x,0,z,x+MaritimeAge.W-1,MaritimeAge.H-1,z+MaritimeAge.D-1);
    }
    int triangleCount(){int n=0;for(var tile:tiles.values())for(var m:tile.meshes)if(m!=null)n+=m.triangles.size();return n;}
    int centerRegion=-1;
    final Map<Long,Long> meshRetry=new HashMap<>();
    String meshError="";
    int meshedCount(){int n=0;for(var tile:tiles.values())n+=tile.ready.cardinality();return n;}
    int nextSection(Tile tile){
        int best=-1;double bestHorizontal=Double.POSITIVE_INFINITY,bestVertical=Double.POSITIVE_INFINITY;
        double ex=eye.x-RegionGrid.x(tile.world.region),ez=eye.z-RegionGrid.z(tile.world.region);
        long now=System.currentTimeMillis();
        for(int k=0;k<SECTIONS;k++){
            if(tile.ready.get(k)&&!tile.seamDirty.get(k))continue;
            if(meshRetry.getOrDefault(Jolt04.key(tile.world.region,k),0L)>now)continue;
            double dx=ex-(sectionX(k)+.5)*CHUNK,dz=ez-(sectionZ(k)+.5)*CHUNK;
            double horizontal=dx*dx+dz*dz,vertical=Math.abs(eye.y-(sectionY(k)+.5)*CHUNK*RhombicMesh.H);
            if(horizontal<bestHorizontal||horizontal==bestHorizontal&&vertical<bestVertical){
                best=k;bestHorizontal=horizontal;bestVertical=vertical;
            }
        }
        return best;
    }
    float streamX,streamZ;boolean streamPositionKnown;
    void stream(){
        try{
            int center=grid.center(eye.x,eye.z);
            double dx=streamPositionKnown?eye.x-streamX:0,dz=streamPositionKnown?eye.z-streamZ:0;
            streamX=eye.x;streamZ=eye.z;streamPositionKnown=true;
            var next=Sailing05.wanted(grid,physics,eye.x,eye.z,dx,dz);
            boolean membershipChanged=next.size()!=wanted.size()||!wanted.containsAll(next);
            wanted=next;
            if(membershipChanged){
                centerRegion=center;
                for(int id:new ArrayList<>(grid.loaded.keySet()))if(!wanted.contains(id)){
                    grid.unload(id);jolt.removeTerrain(id);var tile=tiles.remove(id);if(tile!=null)tile.close();regionChanged(id);
                    for(int k=0;k<SECTIONS;k++)meshRetry.remove(Jolt04.key(id,k));
                    if(pickedTile==tile){hit=0;pickedTile=null;}
                }
                dirtyHud=true;
            }
            centerRegion=center;
            var before=new HashSet<>(grid.loaded.keySet());
            grid.step(wanted);
            for(int id:grid.loaded.keySet())if(!before.contains(id))regionChanged(id);
            // Install at most one finished result, after invalidating changed seams.
            pollMesh();
            // Share the existing bounded geology executor; only one mesh job is outstanding.
            for(int id:wanted){
                var view=grid.loaded.get(id);if(view==null)continue;
                var tile=tiles.get(id);
                if(tile==null){tile=new Tile(view);tiles.put(id,tile);updateCrops(tile);}
                if(meshStreaming&&meshJob==null){
                    int k=nextSection(tile);
                    if(k>=0)try{requestMesh(tile,k);}catch(RuntimeException ex){meshFailure(id,k,ex);}
                }
            }
        }catch(Exception e){say("Streaming failed: "+e.getMessage());System.err.println(message);}
    }
    static void box(List<MaritimeAge.Tri> out,double x,double y,double z,double w,double h,int color,int pick) {
        MaritimeAge.V[] p=new MaritimeAge.V[8];
        for(int i=0;i<8;i++)p[i]=new MaritimeAge.V(x+(i&1)*w,y+(i>>1&1)*h,z+(i>>2&1)*w);
        int[][] faces={{0,2,6,4},{1,5,7,3},{2,3,7,6},{0,4,5,1},{0,1,3,2},{4,6,7,5}};
        for(int d=0;d<6;d++) {
            int[] f=faces[d];int c=MaritimeAge.shade(color,d==2?1:d==0||d==5?.68:.84);
            out.add(new MaritimeAge.Tri(p[f[0]],p[f[1]],p[f[2]],c,pick));
            out.add(new MaritimeAge.Tri(p[f[0]],p[f[2]],p[f[3]],c,pick));
        }
    }
    void updateCrops(Tile tile) {
        var world=tile.world;var cropTris=tile.cropTris;cropTris.clear();
        for(var c:world.crops.values()) {
            var center=RhombicMesh.center(c.cell);
            double x=center.x(),y=center.y()+RhombicMesh.H,z=center.z();
            double progress=c.growth/MaritimeAge.GROW_SECONDS,h=.18+progress*1.35;
            int key=RhombicMesh.key(c.cell,RhombicMesh.CROP);
            box(cropTris,x-.045,y,z-.045,.09,h,0x78a765,key);
            int count=Math.min(MaritimeAge.YIELD,(int)(progress*MaritimeAge.YIELD));
            for(int j=0;j<count;j++){
                double a=j*2.399963,xx=x+Math.cos(a)*.24,zz=z+Math.sin(a)*.24;
                double yy=y+.18+j/(double)MaritimeAge.YIELD*h;
                RhombicMesh.solid(cropTris,new MaritimeAge.V(xx,yy+.12,zz),.24,world.materials.get(c.material).palette[j%16],key);
            }
        }
        tile.crops.upload(cropTris,GL_DYNAMIC_DRAW,tile.world,null);tile.cropPicking=new Ray06.Index(cropTris);tile.dirtyCrops=false;pickDirty=true;
    }
    // Two-sided Moller-Trumbore ray/triangle intersection. No allocations per triangle.
    double hitDistance;
    int placementRotation;
    GpuMesh previewMesh;
    int previewComponent;
    record Placement(Part05.Pose pose,Physics04.Body anchor,long anchorPart,Part05.Socket socket,boolean valid){}
    Placement preview;
    boolean pickDirty=true;
    int cachedPick;
    float pickX,pickY,pickZ,pickDX,pickDY,pickDZ;
    boolean movingPickGeometry(){
        boolean changed=false;
        for(var body:physics.bodies.values()){
            var view=objects.get(body.id);if(view==null){changed=true;continue;}
            if(!Objects.equals(view.lastPickPos,body.pos)||!Objects.equals(view.lastPickRotation,body.rotation)||view.lastPickState!=body.state||view.revision!=body.revision)changed=true;
            view.lastPickPos=body.pos;view.lastPickRotation=body.rotation;view.lastPickState=body.state;
        }
        return changed;
    }
    int pick() {
        direction();
        boolean moved=movingPickGeometry();
        if(!pickDirty&&!moved&&eye.x==pickX&&eye.y==pickY&&eye.z==pickZ&&look.x==pickDX&&look.y==pickDY&&look.z==pickDZ)return cachedPick;
        double best=REACH;int key=0;pickedTile=null;pickedBody=null;
        for(var tile:tiles.values()){
            float ex=eye.x-RegionGrid.x(tile.world.region),ez=eye.z-RegionGrid.z(tile.world.region);
            if(ex < -REACH-2||ex>MaritimeAge.W+REACH+2||ez < -REACH-2||ez>MaritimeAge.D+REACH+2)continue;
            var ray=new Ray06.Ray(ex,eye.y,ez,look.x,look.y,look.z);
            // Preserve original section order for exact inter-section ties.
            for(int cz=0;cz<NZ;cz++)for(int cx=0;cx<NX;cx++){
                if(ex<cx*CHUNK-REACH-2||ex>(cx+1)*CHUNK+REACH+2||ez<cz*CHUNK-REACH-2||ez>(cz+1)*CHUNK+REACH+2)continue;
                for(int cy=0;cy<NY;cy++){
                    var index=tile.picking[section(cx,cy,cz)];if(index==null)continue;
                    var result=index.cast(ray,best);
                    if(result!=null){best=result.distance();key=result.key();pickedTile=tile;}
                }
            }
            if(tile.cropPicking!=null){
                var result=tile.cropPicking.cast(ray,best);
                if(result!=null){best=result.distance();key=result.key();pickedTile=tile;}
            }
        }
        for(var body:physics.bodies.values()){
            if(body.state==Physics04.HELD)continue;var view=objects.get(body.id);if(view==null||view.picking==null)continue;
            var inverse=body.rotation.inv();
            var local=inverse.turn(Physics04.sub(position(),body.pos));var dir=inverse.turn(Physics04.v(look.x,look.y,look.z));
            // Match the previous float-coordinate intersection convention.
            var ray=new Ray06.Ray((float)local.x(),(float)local.y(),(float)local.z(),(float)dir.x(),(float)dir.y(),(float)dir.z());
            var result=view.picking.cast(ray,best);
            if(result!=null){best=result.distance();key=result.key();pickedTile=null;pickedBody=body;}
        }
        if(key>0&&pickedTile!=null){int cell=RhombicMesh.cell(key);int k=section(MaritimeAge.x(cell)/CHUNK,MaritimeAge.y(cell)/CHUNK,MaritimeAge.z(cell)/CHUNK);
            if(pickedTile.seamDirty.get(k)||pickedTile.world.cells.get(cell)==0){pickedTile=null;key=0;}
        }
        hitDistance=best;cachedPick=key;pickDirty=false;
        pickX=eye.x;pickY=eye.y;pickZ=eye.z;pickDX=look.x;pickDY=look.y;pickDZ=look.z;
        return key;
    }
    MaritimeAge.V position(){return Physics04.v(eye.x,eye.y,eye.z);}
    static Vector3f vec(MaritimeAge.V p){return new Vector3f((float)p.x(),(float)p.y(),(float)p.z());}
    void say(String text){message=text==null?"Unknown error":text;messageUntil=System.currentTimeMillis()+3500;dirtyHud=true;}
    MaritimeAge.V hitPoint(){return position().add(Physics04.v(look.x*hitDistance,look.y*hitDistance,look.z*hitDistance));}
    Part05.Socket socket(int key){
        if(pickedBody!=null){
            var block=pickedBody.blocks.get(RhombicMesh.cell(key));var q=pickedBody.orientation(block);var center=pickedBody.center(block);
            if(block.shaped()){
                if(physics.isHinge(block)&&RhombicMesh.face(key)==1)return Part05.pinSocket(center,q,hitPoint());
                return Part05.nearestSocket(block.part(),center,q,hitPoint());
            }
            var n=q.turn(RhombicMesh.normal(RhombicMesh.face(key)));return new Part05.Socket(center.add(Physics04.mul(n,.5)),n);
        }
        if(pickedTile!=null&&RhombicMesh.face(key)<12){
            var center=RhombicMesh.center(RhombicMesh.cell(key)).add(Physics04.v(RegionGrid.x(pickedTile.world.region),0,RegionGrid.z(pickedTile.world.region)));
            var n=RhombicMesh.normal(RhombicMesh.face(key));return new Part05.Socket(center.add(Physics04.mul(n,.5)),n);
        }
        return null;
    }
    Placement componentPlacement(int id,int key){
        var part=inventory.crafting.part(id);var target=socket(key);var rotation=Part05.freeRotation(placementRotation);
        Physics04.Body anchor=null;Part05.Pose pose;
        if(target==null){direction();pose=new Part05.Pose(position().add(Physics04.v(look.x*4,look.y*4,look.z*4)),rotation);}
        else{
            if(pickedBody!=null){anchor=pickedBody;var block=anchor.blocks.get(RhombicMesh.cell(key));rotation=anchor.orientation(block).mul(rotation);}
            pose=Part05.snap(part,target,rotation,0);
        }
        boolean valid=(anchor==null||anchor.state==Physics04.FROZEN)&&physics.canPlaceComponent(id,pose,ground);
        long anchorPart=anchor==null?0:anchor.blocks.get(RhombicMesh.cell(key)).uid();
        if(target!=null&&target.rotating())valid=valid&&physics.canAttachPin(anchor,anchorPart);
        return new Placement(pose,anchor,anchorPart,target,valid);
    }
    void updatePreview(){
        int id=inventory.selectedComponent();preview=null;
        if(screen!=0||!captured||inventory.tool!=4||id==0||physics.held!=null||drivingJoint!=null)return;
        preview=componentPlacement(id,hit);
        if(previewMesh==null)previewMesh=new GpuMesh();
        if(previewComponent!=id){
            var body=new Physics04.Body(0,Physics04.ZERO);body.blocks.add(physics.component(id));var surface=body.surface(world);
            previewMesh.upload(surface.triangles(),GL_STATIC_DRAW,world,surface.normals(),body);previewComponent=id;
        }
    }
    record RawPlacement(MaritimeAge.V at,Physics04.Q rotation){}
    RawPlacement rawPlacement(int key){
        var rotation=Physics04.Q.ID;MaritimeAge.V at;
        if(pickedBody!=null){
            var block=pickedBody.blocks.get(RhombicMesh.cell(key));
            if(block.shaped()){
                var socket=socket(key);
                rotation=Part05.align(Physics04.v(1,0,0),socket.normal());
                at=socket.point().add(Physics04.mul(socket.normal(),.5));
            }else{
                rotation=pickedBody.orientation(block);
                at=pickedBody.center(block).add(rotation.turn(RhombicMesh.normal(RhombicMesh.face(key))));
            }
        }else if(pickedTile!=null&&RhombicMesh.face(key)<12){
            at=RhombicMesh.center(RhombicMesh.cell(key))
                .add(Physics04.v(RegionGrid.x(pickedTile.world.region),0,RegionGrid.z(pickedTile.world.region)))
                .add(RhombicMesh.normal(RhombicMesh.face(key)));
        }else if(key==0){
            direction();at=nearest(position().add(Physics04.v(look.x*4,look.y*4,look.z*4)));
        }else throw new IllegalStateException("Aim at a solid face");
        if(playerIntersects(at))throw new IllegalStateException("Placement space intersects you");
        return new RawPlacement(at,rotation);
    }
    int brushMode=0;
    record Cell06(int x,int y,int z){
        Cell06 step(int f){
            int parity=RhombicMesh.DY[f]==0?0:y&1;
            return new Cell06(x+RhombicMesh.DX[f]+parity,y+RhombicMesh.DY[f],z+RhombicMesh.DZ[f]+parity);
        }
        List<Cell06> neighbors(){
            var out=new ArrayList<Cell06>(12);for(int f=0;f<12;f++)out.add(step(f));return out;
        }
        MaritimeAge.V center(){return Physics04.v(x+.5+(y&1)*.5,(y+.5)*RhombicMesh.H,z+.5+(y&1)*.5);}
    }
    static Cell06 globalCell(Tile tile,int i){
        return new Cell06(RegionGrid.x(tile.world.region)+MaritimeAge.x(i),MaritimeAge.y(i),RegionGrid.z(tile.world.region)+MaritimeAge.z(i));
    }
    record TerrainSite(Tile tile,int cell){}
    TerrainSite terrainSite(Cell06 c){
        if(c.y()<0||c.y()>=MaritimeAge.H)return null;
        int id=grid.at(c.x()+.5,c.z()+.5);var tile=tiles.get(id);if(tile==null)return null;
        int x=c.x()-RegionGrid.x(id),z=c.z()-RegionGrid.z(id);
        if(!MaritimeAge.inside(x,c.y(),z)||!tile.ready.get(section(x/CHUNK,c.y()/CHUNK,z/CHUNK))||tile.seamDirty.get(section(x/CHUNK,c.y()/CHUNK,z/CHUNK)))return null;
        return new TerrainSite(tile,MaritimeAge.idx(x,c.y(),z));
    }
    final class TerrainBatch{
        final Set<Tile> changed=new LinkedHashSet<>();
        int minX=Integer.MAX_VALUE,minY=Integer.MAX_VALUE,minZ=Integer.MAX_VALUE,maxX=Integer.MIN_VALUE,maxY=Integer.MIN_VALUE,maxZ=Integer.MIN_VALUE;
        void mark(Cell06 c,TerrainSite site){
            changed.add(site.tile());minX=Math.min(minX,c.x());maxX=Math.max(maxX,c.x());
            minY=Math.min(minY,c.y());maxY=Math.max(maxY,c.y());minZ=Math.min(minZ,c.z());maxZ=Math.max(maxZ,c.z());
        }
        void finish(){
            if(changed.isEmpty())return;
            for(var tile:changed){grid.changed(tile.world);tile.dirtyCrops=true;}
            inventory.sync(world);invalidateMeshes(minX,minY,minZ,maxX,maxY,maxZ);
        }
    }
    void digTerrain(Tile tile,int i){
        int material=tile.world.cells.get(i),limit=Brush06.limit(brushMode);
        if(tile.world.crops.containsKey(i))throw new IllegalStateException("Harvest the stalk first.");
        limit=Math.min(limit,Integer.MAX_VALUE-world.count(material));
        if(limit==0)throw new IllegalStateException("Material stock is full");
        var batch=new TerrainBatch();
        List<Cell06> removed;
        try{
            removed=Brush06.walk(globalCell(tile,i),limit,Cell06::neighbors,(c,parent)->{
                var site=terrainSite(c);if(site==null)return false;
                var w=site.tile().world;int cell=site.cell();
                if(w.cells.get(cell)!=material||w.crops.containsKey(cell))return false;
                world.give(material,1);w.cells.set(cell,0);batch.mark(c,site);return true;
            });
        }finally{batch.finish();}
        say("Dug "+removed.size()+" cells of "+Material04.name(world.materials.get(material).genome));
    }
    void digAssembly(Physics04.Body anchor,int index){
        var block=anchor.blocks.get(index);
        if(block.shaped()){
            int id=physics.recoverComponent(anchor,index);inventory.sync(world);syncObjects();
            say("Recovered "+inventory.crafting.part(id).recipe());return;
        }
        if(anchor.state!=Physics04.FROZEN)throw new IllegalStateException("Freeze before digging");
        int material=block.material(),limit=Math.min(Brush06.limit(brushMode),Integer.MAX_VALUE-world.count(material));
        if(limit==0)throw new IllegalStateException("Material stock is full");
        var original=new HashMap<Long,Physics04.Block>();
        for(var p:anchor.blocks)original.put(p.uid(),p);
        var chosen=Brush06.walk(block.uid(),limit,uid->{
            var neighbors=new ArrayList<>(physics.connections.neighbors.getOrDefault(uid,Set.of()));
            neighbors.sort(Long::compare);return neighbors;
        },(uid,parent)->{var p=original.get(uid);return p!=null&&!p.shaped()&&p.material()==material;});
        int removed=0;
        try{
            for(long uid:chosen){
                var owner=physics.owners().get(uid);if(owner==null)continue;
                int at=0;while(at<owner.blocks.size()&&owner.blocks.get(at).uid()!=uid)at++;
                if(at==owner.blocks.size())continue;
                int id=physics.remove(owner,at);world.give(id,1);removed++;
            }
        }finally{inventory.sync(world);syncObjects();}
        say("Removed "+removed+" constructed cells.");
    }
    void deposit(int key){
        int material=inventory.material;
        if(material==0||inventory.available(world,material)<=0)throw new IllegalStateException("Select raw material in the hotbar");
        if(pickedBody==null&&(pickedTile==null||RhombicMesh.face(key)>=12))throw new IllegalStateException("Aim at terrain or a frozen construction to deposit");
        if(pickedBody!=null&&socket(key).rotating())throw new IllegalStateException("Use the hammer and a crafted component on a hinge pin");
        int limit=Math.min(Brush06.limit(brushMode),inventory.available(world,material));
        var placement=rawPlacement(key);var at=placement.at();
        var normal=socket(key).normal();
        if(pickedBody!=null){
            var anchor=pickedBody;
            long uid=anchor.blocks.get(RhombicMesh.cell(key)).uid();
            if(anchor.state!=Physics04.FROZEN)throw new IllegalStateException("Freeze the construction before depositing");
            var seed=new Cell06(0,0,0);var origin=seed.center();
            var parents=new HashMap<Cell06,Long>();
            List<Cell06> deposited;
            try{
                deposited=Brush06.walk(seed,limit,Cell06::neighbors,(c,parent)->{
                    var delta=placement.rotation().turn(Physics04.sub(c.center(),origin));
                    if(Physics04.dot(delta,normal)<-1e-8)return false;
                    var target=at.add(delta);long attach=parent==null?uid:parents.get(parent);
                    try{
                        physics.deposit(material,target,placement.rotation(),ground,anchor,attach);
                        parents.put(c,anchor.blocks.get(anchor.blocks.size()-1).uid());return true;
                    }catch(IllegalStateException blocked){if(parent==null)throw blocked;return false;}
                });
            }finally{inventory.sync(world);syncObjects();}
            say("Deposited and bonded "+deposited.size()+" cells.");return;
        }
        var seed=globalCell(pickedTile,RhombicMesh.cell(key)).step(RhombicMesh.face(key));
        var batch=new TerrainBatch();List<Cell06> deposited;
        try{
            deposited=Brush06.walk(seed,limit,Cell06::neighbors,(c,parent)->{
                var target=c.center();if(Physics04.dot(Physics04.sub(target,at),normal)<-1e-8)return false;
                var site=terrainSite(c);if(site==null||playerIntersects(target))return false;
                if(site.tile().world.cells.get(site.cell())!=0||physics.collision(new Physics04.Block(material,Physics04.ZERO,Physics04.Q.ID),target,Physics04.Q.ID,null))return false;
                world.give(material,-1);site.tile().world.cells.set(site.cell(),material);batch.mark(c,site);return true;
            });
        }finally{batch.finish();}
        if(deposited.isEmpty())throw new IllegalStateException("Deposit space occupied or not ready");
        say("Deposited "+deposited.size()+" terrain cells.");
    }
    void harvestBrush(Tile tile,int i){
        var start=tile.world.crops.get(i);
        if(start==null||start.growth<MaritimeAge.GROW_SECONDS)throw new IllegalStateException("That stalk is not mature.");
        int limit=Brush06.limit(brushMode);
        var seed=globalCell(tile,i);
        var candidates=Brush06.walk(seed,limit==1?1:limit*8,Cell06::neighbors,(c,parent)->true);
        var touched=new LinkedHashSet<Tile>();int count=0;
        try{
            for(var c:candidates){
                if(count>=limit)break;
                var site=terrainSite(c);if(site==null)continue;
                var w=site.tile().world;var crop=w.crops.get(site.cell());
                if(crop==null||crop.growth<MaritimeAge.GROW_SECONDS)continue;
                if(world.count(crop.material)>Integer.MAX_VALUE-MaritimeAge.YIELD)continue;
                w.harvest(site.cell());touched.add(site.tile());count++;
            }
        }finally{
            for(var t:touched){grid.changed(t.world);t.dirtyCrops=true;}
            inventory.sync(world);
            for(var t:touched)updateCrops(t);
        }
        say("Harvested "+count+" stalks ("+(count*MaritimeAge.YIELD)+" specimens).");
    }
    void interact(boolean right) {
        try {
            if(drivingJoint!=null){stopLever();return;}
            if(physics.held!=null&&inventory.tool!=5)throw new IllegalStateException("Select the wand to release your held assembly");
            if(inventory.tool==3){
                if(right){inventory.produce(world);say("Seed produced.");}
                else {inventory.insert(world);say("Inserted parent material.");}
                return;
            }
            if(inventory.tool==5&&physics.held!=null){physics.release(right,ground);say(right?"Physics enabled.":"Assembly frozen.");return;}
            if(inventory.tool==2&&right){tune();return;}
            int key=pick();hit=key;
            if(inventory.tool==1&&right){deposit(key);return;}
            if(inventory.tool==4){
                if(right){if(pickedBody==null)throw new IllegalStateException("Aim at an independent assembly");physics.selectBond(pickedBody,pickedBody.blocks.get(RhombicMesh.cell(key)).uid(),ground);say(physics.selected==null?"Assemblies bonded.":"First assembly selected. Right click another nearby assembly.");syncObjects();return;}
                int part=inventory.selectedComponent();
                if(part!=0){
                    var placement=componentPlacement(part,key);if(!placement.valid())throw new IllegalStateException("Component placement blocked; aim elsewhere or rotate");
                    boolean articulated=placement.socket()!=null&&placement.socket().rotating();
                    if(articulated)physics.placeArticulated(part,placement.pose(),ground,placement.anchor(),placement.anchorPart(),placement.socket());
                    else physics.placeComponent(part,placement.pose(),ground,placement.anchor(),placement.anchorPart());
                    inventory.sync(world);syncObjects();
                    say((articulated?"Hinged ":placement.anchor()==null?"Placed ":"Attached ")+inventory.crafting.part(part).recipe());return;
                }
                int material=inventory.material;if(material==0||inventory.available(world,material)<=0)throw new IllegalStateException("Select a material in the hotbar while holding the hammer");
                var placement=rawPlacement(key);var at=placement.at();var rotation=placement.rotation();
                if(!ground.ready(at))throw new IllegalStateException("Placement space is not ready");
                physics.place(material,at,rotation,ground);world.give(material,-1);inventory.sync(world);syncObjects();say("Placed unbound "+Material04.name(world.materials.get(material).genome));return;
            }
            if(inventory.tool==5){if(right||pickedBody==null)throw new IllegalStateException("Left click an independent assembly");physics.grab(pickedBody);physics.holdDistance=Math.max(Scale06.cells(2.),Math.min(Scale06.cells(20.),Physics04.length(Physics04.sub(pickedBody.pos,position()))));say("Holding "+physics.heldPoses.size()+" rigid body(s).");return;}
            if(pickedBody!=null){
                if(inventory.tool==1&&!right){
                    digAssembly(pickedBody,RhombicMesh.cell(key));
                }
                else say("Use hammer or wand on an assembly.");
                return;
            }
            if(key==0||pickedTile==null){say("Aim at material within 12 metres.");return;}
            Tile tile=pickedTile;var w=tile.world;int i=RhombicMesh.cell(key),dir=RhombicMesh.face(key);
            if(i<0||i>=w.cells.length||w.cells.get(i)==0||dir>RhombicMesh.CROP)return;
            if(inventory.tool==1&&!right){
                digTerrain(tile,i);
            }else if(inventory.tool==1){return;}
            else if(inventory.tool!=2){return;}
            else if(w.crops.containsKey(i)){harvestBrush(tile,i);}
            else{if(!RhombicMesh.upper(dir))throw new IllegalStateException("Plant on an upward-facing surface.");if(inventory.seedIndex(world)<0)throw new IllegalStateException("Select a seed first.");w.plant(i,inventory.seedIndex(world));inventory.sync(world);grid.changed(w);updateCrops(tile);say("Planted. Needs sunlight.");}
        }catch(RuntimeException e){say(e.getMessage());}
    }
    int targetedMaterial(){
        if(hit==0)return 0;int i=RhombicMesh.cell(hit);
        if(pickedBody!=null)return i>=0&&i<pickedBody.blocks.size()?pickedBody.blocks.get(i).surfaceMaterial(RhombicMesh.face(hit)):0;
        if(pickedTile==null)return 0;var w=pickedTile.world;if(i<0||i>=w.cells.length)return 0;
        var crop=w.crops.get(i);return crop!=null&&RhombicMesh.face(hit)==RhombicMesh.CROP?crop.material:w.cells.get(i);
    }
    void muteWind(){
        windAnalysis.invalidate();windActive=false;windAudioTime=0;windMix=List.of();windGain=-1;audibleMaterials=0;
        if(windAudio!=null)windAudio.publish(List.of());
    }
    void publishWind(double gain){
        var sources=new ArrayList<WindAudio05.Source>();
        for(var mix:windMix){
            var genome=world.materials.get(mix.material()).genome;
            if(genome.size>0&&gain>0)sources.add(new WindAudio05.Source(genome,mix.gain()*gain,mix.pan()));
        }
        audibleMaterials=sources.size();windAudio.publish(sources);windGain=gain;
    }
    void updateWindAudio(double dt){
        if(windAudio==null)return;
        if(!captured||screen!=0||audio.windPercent==0){
            if(windActive)muteWind();
            return;
        }
        if(!windActive){windActive=true;windAudioTime=.25;}
        double gain=audio.windPercent/100.0*(sounding?.3:1);
        try{
            var result=windAnalysis.poll();
            if(result!=null){windMix=result;publishWind(gain);}
            else if(gain!=windGain)publishWind(gain);
        }catch(InterruptedException ex){Thread.currentThread().interrupt();return;}
        catch(java.util.concurrent.ExecutionException ex){
            System.err.println("Wind analysis: "+ex.getCause());windMix=List.of();publishWind(gain);
        }
        windAudioTime=Math.min(.25,windAudioTime+dt);
        if(windAudioTime<.25||windAnalysis.busy())return;
        windAudioTime=0;
        var listener=position();double reach=WindScene05.RANGE;
        var groups=new ArrayList<WindAnalysis06.Group>();
        for(var tile:tiles.values()){
            double ox=RegionGrid.x(tile.world.region),oz=RegionGrid.z(tile.world.region);
            if(eye.x<ox-reach||eye.x>ox+MaritimeAge.W+reach||eye.z<oz-reach||eye.z>oz+MaritimeAge.D+reach||eye.y>MaritimeAge.H*RhombicMesh.H+reach+3)continue;
            var offset=Physics04.v(ox,0,oz);
            for(var entry:tile.acoustic.entrySet()){
                int k=entry.getKey();if(tile.seamDirty.get(k))continue;
                int x=sectionX(k),y=sectionY(k),z=sectionZ(k);
                if(eye.x<ox+x*CHUNK-reach||eye.x>ox+(x+1)*CHUNK+reach||eye.z<oz+z*CHUNK-reach||eye.z>oz+(z+1)*CHUNK+reach)continue;
                double lo=y*CHUNK*RhombicMesh.H-2,hi=(y+1)*CHUNK*RhombicMesh.H+2;
                if(eye.y<lo-reach||eye.y>hi+reach)continue;
                groups.add(WindAnalysis06.Group.stationary(entry.getValue(),offset));
            }
            if(!tile.world.crops.isEmpty()){
                var crops=new ArrayList<WindScene05.Sample>();
                for(var crop:tile.world.crops.values()){
                    if(world.materials.get(crop.material).genome.size==0)continue;
                    double growth=Math.max(0,Math.min(1,crop.growth/MaritimeAge.GROW_SECONDS));
                    var at=RhombicMesh.center(crop.cell).add(Physics04.v(0,RhombicMesh.H+.1+growth*.7,0));
                    crops.add(new WindScene05.Sample(at,Physics04.ZERO,.04+growth*.8,crop.material));
                }
                if(!crops.isEmpty())groups.add(WindAnalysis06.Group.stationary(crops,offset));
            }
        }
        for(var body:physics.bodies.values()){
            var view=objects.get(body.id);
            if(view==null||view.acoustic==null||view.acoustic.isEmpty()||view.mesh.bounds==null)continue;
            if(Physics04.length(Physics04.sub(listener,body.pos))>reach+view.mesh.bounds.radius())continue;
            groups.add(WindAnalysis06.Group.moving(view.acoustic,body));
        }
        windAnalysis.submit(new WindAnalysis06.Snapshot(listener,Physics04.v(Math.cos(yaw),0,Math.sin(yaw)),jolt.atmosphere,jolt.windTime,Physics04.WATER,groups));
    }
    void tune() {
        if(sounding)return;
        hit=pick();int id=targetedMaterial();if(id==0){say("Aim at a material to tune.");return;}
        Genome genome=world.materials.get(id).genome;int millis=audio.millis();sounding=true;say("Struck "+Material04.name(genome)+".");
        Thread t=new Thread(()->{
            try {
                byte[] pcm=genome.sound(millis);
                AudioFormat format=new AudioFormat(22050,16,1,true,false);
                try(SourceDataLine line=AudioSystem.getSourceDataLine(format)){
                    line.open(format);line.start();line.write(pcm,0,pcm.length);line.drain();
                }
            }catch(Exception e){message="Audio unavailable: "+e.getMessage();}
            finally{sounding=false;}
        },"tuning-fork");t.setDaemon(true);t.start();
    }
    boolean save() {
        try{
            if(inventory.cursor!=null)inventory.finish(world);
            grid.flush();Build03.save(world,inventory,dir->physics.write(dir.resolve("physics.ma4"),position(),yaw,pitch));lastSave=System.currentTimeMillis();saveStatus="Saved "+LocalTime.now().withNano(0);
            say("World saved.");return true;
        }catch(Exception e){lastSave=System.currentTimeMillis();saveStatus="SAVE FAILED";say("Save failed: "+e.getMessage());System.err.println(message);return false;}
    }
    boolean canCapture(){
        return glfwGetWindowAttrib(window,GLFW_VISIBLE)==GLFW_TRUE
            && glfwGetWindowAttrib(window,GLFW_FOCUSED)==GLFW_TRUE
            && glfwGetWindowAttrib(window,GLFW_ICONIFIED)==GLFW_FALSE;
    }
    Connections05.Edge drivingJoint;
    void stopLever(){drivingJoint=null;firstMouse=true;dirtyHud=true;}
    void toggleLever(){
        if(drivingJoint!=null){stopLever();say("Lever released.");return;}
        if(!captured||physics.held!=null)return;
        hit=pick();if(pickedBody==null){say("Aim at a lever attached to a hinge's moving side.");return;}
        var part=pickedBody.blocks.get(RhombicMesh.cell(hit));var joint=physics.leverJoint(pickedBody,part.uid());
        if(joint==null){say("Aim at a lever on a rotating assembly.");return;}
        if(!physics.jointActive(joint)||!jolt.joints.containsKey(joint)){say("Release the machine dynamically with the wand first.");return;}
        drivingJoint=joint;firstMouse=true;
        var h=physics.connections.hinges.get(joint);double angle=jolt.hingeAngle(joint);
        if(!h.motor()&&Double.isFinite(angle))physics.connections.target(joint,angle-h.target());
        say("Lever held. Move mouse left/right; press "+Controls04.name(controls.key(Controls04.LEVER))+" to release.");
    }
    void capture(boolean value) {
        if(!value){stopLever();muteWind();}
        captured=value&&canCapture();firstMouse=true;
        glfwSetInputMode(window,GLFW_CURSOR,captured?GLFW_CURSOR_DISABLED:GLFW_CURSOR_NORMAL);
        dirtyHud=true;
    }
    void openScreen(int next){
        if(screen==2&&next!=2)inventory.finish(world);
        if(screen==5&&next!=5){inventory.crafting.clear();inventory.finish(world);}
        screen=next;capture(next==0);
    }
    void key(int key) {
        if(screen==4&&binding>=0){if(key==GLFW_KEY_ESCAPE){binding=-1;dirtyHud=true;return;}try{controls.bind(binding,key);binding=-1;say("Control updated.");}catch(Exception e){say(e.getMessage());}return;}
        if(key==GLFW_KEY_ESCAPE){openScreen(screen==4?3:screen==3?1:screen==0?1:0);return;}
        if(key==controls.key(Controls04.CRAFT)){if(screen==0||screen==2||screen==5)openScreen(screen==5?0:5);return;}
        if(key==controls.key(Controls04.INVENTORY)||key==GLFW_KEY_TAB){if(screen==0||screen==2||screen==5)openScreen(screen==2?0:2);return;}
        if(key>=GLFW_KEY_1&&key<GLFW_KEY_1+MaritimeInventory.TOOLS){
            int n=key-GLFW_KEY_1;
            if(screen==0)inventory.selectTool(n);
            else if(screen==2&&inventory.cursor==null){
                int i=slotAt(mouseX,mouseY);
                if(i>=0&&i<MaritimeInventory.TOOLS)inventory.swap(i,n);
            }
            dirtyHud=true;return;
        }
        if(screen!=0)return;
        if(key==controls.key(Controls04.BRUSH)){brushMode=(brushMode+1)%Brush06.LIMITS.length;say("Brush: up to "+Brush06.limit(brushMode)+" cells / stalks");return;}
        if(key==controls.key(Controls04.LEVER)){toggleLever();return;}
        if(key==controls.key(Controls04.FLIGHT)){flying=!flying;say(flying?"Flight enabled":"Walking enabled");}
        else if(key==controls.key(Controls04.DEBUG)){debug=!debug;dirtyHud=true;}
        else if(key==controls.key(Controls04.UNLOAD)){
            if(inventory.tool==3){inventory.unload(world);say("Machine unloaded.");}
            else if(inventory.tool==4&&inventory.selectedComponent()!=0){placementRotation=(placementRotation+1)%24;dirtyHud=true;}
        }
        else if(key==controls.key(Controls04.SAVE))save();
    }
    int slotAt(int x,int y){
        if(x<GRID_X||x>=GRID_X+10*SLOT)return -1;
        int col=(x-GRID_X)/SLOT;
        if(y>=GRID_Y&&y<GRID_Y+3*SLOT)return MaritimeInventory.HOTBAR+inventory.page*MaritimeInventory.PAGE+(y-GRID_Y)/SLOT*10+col;
        if(y>=BAG_BAR_Y&&y<BAG_BAR_Y+SLOT){int i=(x-toolBarX())/SLOT;return x>=toolBarX()&&i<MaritimeInventory.TOOLS?i:-1;}
        if(y>=BAG_BAR_Y+SLOT&&y<BAG_BAR_Y+2*SLOT)return MaritimeInventory.TOOLS+col;
        return -1;
    }
    void cursorPosition(double x,double y){
        glfwGetWindowSize(window,windowW,windowH);
        mouseX=(int)(x*HUD_W/Math.max(1,windowW[0]));
        mouseY=(int)(y*HUD_H/Math.max(1,windowH[0]));
    }
    void menuClick(boolean right,boolean shift){
        if(screen==5){craftClick(right,shift);return;}
        if(screen==1){
            if(right||mouseX<460||mouseX>=820)return;
            if(mouseY>=280&&mouseY<330)openScreen(0);
            else if(mouseY>=340&&mouseY<390)openScreen(2);
            else if(mouseY>=400&&mouseY<450)openScreen(3);
            else if(mouseY>=460&&mouseY<510)save();
            else if(mouseY>=520&&mouseY<570){if(save())glfwSetWindowShouldClose(window,true);}
        }else if(screen==3){
            if(right)return;
            if(mouseY>=340&&mouseY<390){
                int delta=mouseX>=480&&mouseX<550?-1:mouseX>=730&&mouseX<800?1:0;
                if(delta!=0)try{grid.radius(grid.radius+delta);}catch(java.io.IOException e){say("Settings save failed: "+e.getMessage());}
            }else if(mouseY>=470&&mouseY<520){
                int delta=mouseX>=480&&mouseX<550?-1:mouseX>=730&&mouseX<800?1:0;
                if(delta!=0)try{audio.change(delta);}catch(java.io.IOException e){say("Audio setting save failed: "+e.getMessage());}
            }else if(mouseY>=545&&mouseY<595){
                int delta=mouseX>=480&&mouseX<550?-1:mouseX>=730&&mouseX<800?1:0;
                if(delta!=0)try{audio.changeWind(delta);}catch(java.io.IOException e){say("Audio setting save failed: "+e.getMessage());}
            }else if(mouseX>=460&&mouseX<820&&mouseY>=605&&mouseY<645){try{grid.textures(!grid.textures);}catch(java.io.IOException e){say("Settings save failed: "+e.getMessage());}}
            else if(mouseX>=460&&mouseX<820&&mouseY>=650&&mouseY<690)openScreen(4);
            else if(mouseX>=460&&mouseX<820&&mouseY>=695&&mouseY<735)openScreen(1);
        }else if(screen==4){
            if(right)return;
            if(mouseX>=380&&mouseX<900&&mouseY>=204&&mouseY<204+Controls04.LABELS.length*26){binding=(mouseY-204)/26;}
            else if(mouseY>=642&&mouseY<690){if(mouseX<640){try{controls.defaults();binding=-1;say("Defaults restored.");}catch(Exception e){say(e.getMessage());}}else{binding=-1;openScreen(3);}}
        }else if(screen==2){
            int i=slotAt(mouseX,mouseY);
            if(i>=0)inventory.click(i,right,shift);
            else if(!right&&mouseY>=416&&mouseY<458){
                if(mouseX>=GRID_X&&mouseX<GRID_X+100)inventory.page=Math.max(0,inventory.page-1);
                if(mouseX>=GRID_X+540&&mouseX<GRID_X+640)inventory.page=Math.min(inventory.pages()-1,inventory.page+1);
            }
        }
        dirtyHud=true;
    }
    boolean down(int k){return glfwGetKey(window,k)==GLFW_PRESS;}
    boolean action(int i){return down(controls.key(i));}
    static MaritimeAge.V nearest(MaritimeAge.V p){
        int cy=(int)Math.floor(p.y()/RhombicMesh.H-.5);double best=Double.POSITIVE_INFINITY;MaritimeAge.V out=p;
        for(int y=cy-1;y<=cy+2;y++){double shift=(y&1)*.5;int cx=(int)Math.floor(p.x()-.5-shift),cz=(int)Math.floor(p.z()-.5-shift);
            for(int x=cx;x<=cx+1;x++)for(int z=cz;z<=cz+1;z++){
                var c=Physics04.v(x+.5+shift,(y+.5)*RhombicMesh.H,z+.5+shift);double d=Physics04.length(Physics04.sub(c,p));
                if(d<best){best=d;out=c;}
            }
        }return out;
    }
    boolean terrainOccupied(MaritimeAge.V p){
        var c=nearest(p);int y=(int)Math.floor(c.y()/RhombicMesh.H);if(y<0)return true;if(y>=MaritimeAge.H)return false;
        int x=(int)Math.floor(c.x()-.5-(y&1)*.5+.001),z=(int)Math.floor(c.z()-.5-(y&1)*.5+.001);
        int id=grid.at(x+.5,z+.5);var view=grid.loaded.get(id);
        return view!=null&&view.get(x-RegionGrid.x(id),y,z-RegionGrid.z(id))!=0;
    }
    boolean terrainReady(MaritimeAge.V p){
        int id=grid.at(p.x(),p.z());if(id<0)return false;var tile=tiles.get(id);if(tile==null)return false;
        int x=(int)(p.x()-RegionGrid.x(id))/CHUNK,z=(int)(p.z()-RegionGrid.z(id))/CHUNK;
        return x>=0&&x<NX&&z>=0&&z<NZ&&tile.columnReady(x,z);
    }
    boolean terrainEditReady(MaritimeAge.V p){
        if(!terrainReady(p))return false;
        var c=nearest(p);int y=(int)Math.floor(c.y()/RhombicMesh.H);
        if(y<0||y>=MaritimeAge.H)return true;
        int x=(int)Math.floor(c.x()-.5-(y&1)*.5+.001),z=(int)Math.floor(c.z()-.5-(y&1)*.5+.001);
        var tile=tiles.get(grid.at(x+.5,z+.5));if(tile==null)return false;
        int lx=x-RegionGrid.x(tile.world.region),lz=z-RegionGrid.z(tile.world.region);
        if(!MaritimeAge.inside(lx,y,lz))return false;
        int k=section(lx/CHUNK,y/CHUNK,lz/CHUNK);return tile.ready.get(k)&&!tile.seamDirty.get(k);
    }
    final Physics04.Ground ground=new Physics04.Ground(){
        public boolean occupied(MaritimeAge.V p){return terrainOccupied(p);}
        public boolean ready(MaritimeAge.V p){return terrainReady(p);}
        public boolean readyBody(Physics04.Body body){
            if(!terrainReady(body.pos))return false;
            var b=Sailing05.bounds(body);
            for(int id:Sailing05.regions(b,grid.count)){
                var tile=tiles.get(id);if(tile==null)return false;
                double ox=RegionGrid.x(id),oz=RegionGrid.z(id);
                for(int z=0;z<NZ;z++)for(int x=0;x<NX;x++){
                    if(b.maxX()<ox+x*CHUNK||b.minX()>ox+(x+1)*CHUNK||b.maxZ()<oz+z*CHUNK||b.minZ()>oz+(z+1)*CHUNK)continue;
                    if(!tile.columnReady(x,z))return false;
                }
            }
            return true;
        }
        public boolean blocksSeat(MaritimeAge.V p){return !terrainEditReady(p)||occupied(p)||playerIntersects(p);}
        public boolean blocksPart(MaritimeAge.V p){return !terrainEditReady(p)||occupied(p)||(Math.hypot(p.x()-eye.x,p.z()-eye.z)<Scale06.cells(.28)&&p.y()>eye.y-EYE_HEIGHT&&p.y()<eye.y+Scale06.cells(.18));}
    };
    boolean playerIntersects(MaritimeAge.V p){return Math.hypot(p.x()-eye.x,p.z()-eye.z)<Scale06.cells(.27)+.5&&p.y()+.5>eye.y-EYE_HEIGHT&&p.y()-.5<eye.y+Scale06.cells(.18);}
    void syncObjects(){
        for(long id:new ArrayList<>(objects.keySet()))if(!physics.bodies.containsKey(id)){objects.remove(id).close();pickDirty=true;if(pickedBody!=null&&pickedBody.id==id){pickedBody=null;hit=0;}}
        for(var body:physics.bodies.values()){
            var view=objects.computeIfAbsent(body.id,id->new BodyView());
            if(view.revision!=body.revision){var surface=body.surface(world);view.triangles=surface.triangles();view.mesh.upload(view.triangles,GL_STATIC_DRAW,world,surface.normals(),body);view.picking=new Ray06.Index(view.triangles);view.revision=body.revision;view.acoustic=WindScene05.samples(view.triangles,key->{int id=body.blocks.get(RhombicMesh.cell(key)).surfaceMaterial(RhombicMesh.face(key));return id>0&&world.materials.get(id).genome.size>0?id:0;});pickDirty=true;}
        }
    }
    void move(float dt) {
        if(!captured)return;
        float f=(action(Controls04.FORWARD)?1:0)-(action(Controls04.BACK)?1:0);
        float s=(action(Controls04.RIGHT)?1:0)-(action(Controls04.LEFT)?1:0);
        boolean jump=action(Controls04.JUMP),descend=action(Controls04.DESCEND);
        float sy=(float)Math.sin(yaw),cy=(float)Math.cos(yaw);
        double dx=0,dz=0;
        if(flying){
            float v=(jump?1:0)-(descend?1:0),len=(float)Math.sqrt(f*f+s*s+v*v);
            if(len>0){float speed=(action(Controls04.SPRINT)?FAST_SPEED:SPEED)*dt/len;eye.add((f*sy+s*cy)*speed,v*speed,(-f*cy+s*sy)*speed);}
        }else{
            double len=Math.hypot(f,s),speed=eye.y<Physics04.WATER+EYE_HEIGHT*.8?Scale06.cells(2.6):action(Controls04.SPRINT)?Scale06.cells(5.5):Scale06.cells(3.6);
            if(len>0){dx=(f*sy+s*cy)*speed/len;dz=(-f*cy+s*sy)*speed/len;}
            // Do not enter an unmeshed region while the generator catches up.
            if(!terrainReady(Physics04.v(eye.x+dx*dt,eye.y,eye.z)))dx=dz=0;
        }
        var p=jolt.advance(dt,position(),flying,new Jolt04.Input(dx,dz,jump,descend,action(Controls04.PADDLE),sy,-cy),ground);
        eye.set((float)p.x(),(float)p.y(),(float)p.z());
        eye.x=Math.max(.1f,Math.min(Math.min(RegionGrid.WIDTH,grid.count)*MaritimeAge.W-.1f,eye.x));
        eye.y=Math.max(.2f,eye.y); // no artificial flight ceiling
        eye.z=Math.max(.1f,Math.min(((grid.count-1)/RegionGrid.WIDTH+1)*MaritimeAge.D-.1f,eye.z));
        // The catalogue's last row may not contain all 256 columns.
        if(grid.at(eye.x,eye.z)<0){int region=grid.center(eye.x,eye.z);eye.x=Math.max(RegionGrid.x(region)+.1f,Math.min(RegionGrid.x(region)+MaritimeAge.W-.1f,eye.x));}
        if(physics.held!=null){direction();physics.follow(position().add(Physics04.v(look.x*physics.holdDistance,look.y*physics.holdDistance,look.z*physics.holdDistance)));}
    }

    static void panel(Graphics2D g,int x,int y,int w,int h){
        g.setColor(new Color(12,23,30,225));g.fillRoundRect(x,y,w,h,14,14);
        g.setColor(new Color(150,180,183,160));g.drawRoundRect(x,y,w,h,14,14);
    }
    static void text(Graphics2D g,String text,int x,int y,int size,Color color){
        g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,size));g.setColor(color);g.drawString(text,x,y);
    }
    static void center(Graphics2D g,String text,int x,int y,int size,Color color){
        g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,size));g.setColor(color);
        g.drawString(text,x-g.getFontMetrics().stringWidth(text)/2,y);
    }
    static void menuButton(Graphics2D g,String label,int x,int y,int w,int h,int fontSize,int baseline){
        g.setColor(new Color(51,76,82));
        g.fillRoundRect(x,y,w,h,8,8);
        center(g,label,x+w/2,y+baseline,fontSize,Color.WHITE);
    }
    static void toolIcon(Graphics2D original,int tool,int x,int y,int size){
        Graphics2D g=(Graphics2D)original.create();
        try{
            g.translate(x,y);g.scale(size/48.0,size/48.0);
            g.setStroke(new BasicStroke(5,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            if(tool==1||tool==2){
                int hx=tool==2?30:32,hy=tool==2?15:12;
                g.setColor(new Color(75,46,30));g.drawLine(12,41,hx,hy);
                g.setStroke(new BasicStroke(3,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                g.setColor(new Color(190,143,89));g.drawLine(12,41,hx,hy);
                g.setColor(new Color(196,212,215));
                if(tool==1){
                    // Draw the blade in its own frame, aligned with the shaft.
                    g.translate(32,12);g.rotate(Math.atan2(20,29));
                    var blade=new java.awt.geom.Path2D.Double();
                    blade.moveTo(-8,5);blade.lineTo(-9,-2);
                    blade.curveTo(-9,-7,-5,-11,0,-13);
                    blade.curveTo(5,-11,9,-7,9,-2);blade.lineTo(8,5);
                    blade.quadTo(0,3,-8,5);blade.closePath();
                    g.setColor(new Color(192,211,216));g.fill(blade);
                    g.setStroke(new BasicStroke(1.2f));g.setColor(new Color(82,111,121));g.draw(blade);
                    g.setColor(new Color(225,237,239));g.drawLine(0,-10,0,0);
                    g.setColor(new Color(104,128,136));g.fillRoundRect(-2,1,4,8,2,2);
                }else{
                    // Center the crossbar and middle tine on the actual shaft endpoint.
                    g.translate(hx,hy);g.rotate(Math.atan2(hx-12,41-hy));
                    g.setStroke(new BasicStroke(3f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                    g.drawLine(-8,0,8,0);
                    g.drawLine(-8,0,-8,-10);
                    g.drawLine(0,0,0,-12);
                    g.drawLine(8,0,8,-10);
                }
            }else if(tool==4||tool==5){
                g.setColor(new Color(151,109,70));g.drawLine(12,41,32,13);
                g.translate(32,13);g.rotate(Math.atan2(20,28));
                if(tool==4){g.setColor(new Color(167,184,193));g.fillRoundRect(-14,-10,28,12,3,3);g.setColor(new Color(212,225,226));g.fillRect(-13,-10,4,12);}
                else{g.setColor(new Color(111,208,221));g.drawOval(-9,-15,18,18);g.fillOval(-4,-10,8,8);}
            }else{
                g.setColor(new Color(69,79,85));g.fillRoundRect(7,8,34,34,6,6);
                g.setColor(new Color(169,185,185));g.fillRoundRect(9,6,30,30,5,5);
                g.setColor(new Color(34,56,62));g.fillRect(13,11,9,10);g.fillRect(26,11,9,10);
                g.setColor(new Color(91,144,110));g.fillOval(20,25,9,8);
                g.setColor(new Color(223,187,108));g.fillRect(13,36,22,4);
            }
        }finally{g.dispose();}
    }
    Color materialColor(int id){
        return new Color(world.materials.get(id).palette[0]);
    }
    void itemIcon(Graphics2D g,MaritimeInventory.Item item,int x,int y,int size){
        if(item.kind()==MaritimeInventory.COMPONENT){partIcon(g,inventory.crafting.part(item.a()),x,y,size);return;}
        if(item.kind()==MaritimeInventory.TOOL){toolIcon(g,item.a(),x,y,size);return;}
        if(item.kind()==MaritimeInventory.MATERIAL){
            Color c=materialColor(item.a());int n=size;
            g.setColor(c.brighter());g.fillPolygon(new int[]{x+n/2,x+n-3,x+n/2,x+3},new int[]{y+3,y+n/4,y+n/2,y+n/4},4);
            g.setColor(c);g.fillPolygon(new int[]{x+3,x+n/2,x+n/2,x+3},new int[]{y+n/4,y+n/2,y+n-3,y+n*3/4},4);
            g.setColor(c.darker());g.fillPolygon(new int[]{x+n/2,x+n-3,x+n-3,x+n/2},new int[]{y+n/2,y+n/4,y+n*3/4,y+n-3},4);
        }else{
            g.setColor(new Color(218,194,134));g.fillOval(x+size/6,y+size/6,size*2/3,size*2/3);
            g.setColor(materialColor(item.a()));g.fillOval(x+size/4,y+size/3,size/4,size/3);
            g.setColor(materialColor(item.b()));g.fillOval(x+size/2,y+size/3,size/4,size/3);
        }
    }
    String itemName(MaritimeInventory.Item i){
        return switch(i.kind()){
            case MaritimeInventory.TOOL -> TOOLS[i.a()];
            case MaritimeInventory.MATERIAL -> Material04.name(world.materials.get(i.a()).genome)+" | "+Mass06.label(world.materials.get(i.a()).genome.size);
            case MaritimeInventory.COMPONENT -> inventory.crafting.part(i.a()).recipe()+" | "+Mass06.label(inventory.crafting.part(i.a()).mass(world));
            default -> "Seed: M"+i.a()+" x M"+i.b();
        };
    }
    void drawStack(Graphics2D g,MaritimeInventory.Stack stack,int x,int y){
        if(stack==null)return;
        itemIcon(g,stack.item(),x+9,y+8,46);
        if(stack.count()>1){
            String count=Integer.toString(stack.count());
            g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,15));int dx=x+59-g.getFontMetrics().stringWidth(count);
            g.setColor(Color.BLACK);g.drawString(count,dx+1,y+58);g.setColor(Color.WHITE);g.drawString(count,dx,y+57);
        }
    }
    static int toolBarX(){return GRID_X+(MaritimeInventory.SUPPLIES-MaritimeInventory.TOOLS)*SLOT/2;}
    void drawSlot(Graphics2D g,int i,int x,int y,boolean hotbar){
        var stack=inventory.slots.get(i);
        g.setColor(new Color(32,47,53,220));g.fillRoundRect(x+2,y+2,60,60,5,5);
        boolean selected=hotbar&&i>=MaritimeInventory.TOOLS&&i==inventory.selected;
        boolean active=stack!=null&&stack.item().kind()==MaritimeInventory.TOOL&&stack.item().a()==inventory.tool;
        g.setColor(selected?new Color(240,189,94):active?new Color(116,212,174):new Color(105,128,133));
        g.setStroke(new BasicStroke(selected||active?3:1));g.drawRoundRect(x+2,y+2,60,60,5,5);
        g.setStroke(new BasicStroke(1));drawStack(g,stack,x,y);
        if(hotbar&&i<MaritimeInventory.TOOLS)text(g,Integer.toString(i+1),x+7,y+16,12,new Color(200,214,216));
    }
    void drawBar(Graphics2D g,int y){
        panel(g,toolBarX()-6,y-6,MaritimeInventory.TOOLS*SLOT+12,SLOT+10);
        panel(g,GRID_X-6,y+SLOT-2,MaritimeInventory.SUPPLIES*SLOT+12,SLOT+8);
        for(int i=0;i<MaritimeInventory.TOOLS;i++)drawSlot(g,i,toolBarX()+i*SLOT,y,true);
        for(int i=0;i<MaritimeInventory.SUPPLIES;i++)drawSlot(g,MaritimeInventory.TOOLS+i,GRID_X+i*SLOT,y+SLOT,true);
    }
    void partIcon(Graphics2D g,Craft05.Part p,int x,int y,int size){
        int n=size,mid=x+n/2;Color a=materialColor(p.ingredients().get(0).material());
        Color b=p.ingredients().size()>1?materialColor(p.ingredients().get(1).material()):a.darker();
        g.setColor(a);
        switch(p.recipe()){
            case "Post" -> g.fillRoundRect(mid-n/7,y+3,n/3,n-6,3,3);
            case "Crossbar" -> g.fillRoundRect(x+3,y+n/3,n-6,n/3,3,3);
            case "Panel" -> {g.setColor(b);g.fillRect(x+5,y+5,n-10,n-10);g.setColor(a);g.fillRect(x+9,y+9,n-18,n-18);}
            case "Hinge" -> {g.fillRect(x+4,y+9,n/2-5,n-18);g.fillRect(mid+2,y+9,n/2-6,n-18);g.setColor(b);g.fillRoundRect(mid-4,y+4,8,n-8,4,4);}
            case "Rudder" -> {g.fillPolygon(new int[]{mid, x+n-5,x+n-9,mid},new int[]{y+n/3,y+n/3+4,y+n-5,y+n-5},4);g.setColor(b);g.fillRect(mid-4,y+3,7,n-6);}
            case "Lever" -> {g.setStroke(new BasicStroke(6));g.drawLine(x+n/3,y+n-7,x+n*2/3,y+7);g.setStroke(new BasicStroke(1));g.setColor(b);g.fillOval(x+5,y+n-14,n/2,10);}
            default -> g.fillRoundRect(x+5,y+5,n-10,n-10,6,6);
        }
    }
    void craftClick(boolean right,boolean shift){
        var c=inventory.crafting;
        try{
            if(mouseX>=30&&mouseX<280&&mouseY>=150&&mouseY<150+Craft05.RECIPES.size()*50){
                if(!right)c.selectRecipe((mouseY-150)/50,inventory,world);
            }else if(mouseX>=985&&mouseX<1250&&mouseY>=180&&mouseY<180+c.recipe().roles().size()*100){
                int role=(mouseY-180)/100;c.activeRole=role;
                if(right)c.clearRole(role,inventory,world);
            }else if(!right&&mouseX>=985&&mouseX<1250&&mouseY>=430&&mouseY<530){
                int n=mouseY<480?1:c.maximum();
                if(n>0&&n<=c.maximum()){int id=c.craft(n,inventory,world);say("Crafted "+n+" "+c.part(id).recipe());}
                else say("Assign enough ingredients first.");
            }else if(!right&&mouseX>=985&&mouseX<1250&&mouseY>=650&&mouseY<700)openScreen(0);
            else{
                int i=slotAt(mouseX,mouseY);
                if(i>=0){var stack=inventory.slots.get(i);
                    if(stack!=null&&stack.item().kind()==MaritimeInventory.MATERIAL)c.assign(stack.item().a(),right?1:stack.count(),inventory,world);
                    else if(stack!=null&&stack.item().kind()==MaritimeInventory.COMPONENT&&right){int n=shift?stack.count():1;c.dismantle(stack.item().a(),n,inventory,world);say("Dismantled "+n+" component(s).");}
                }else if(!right&&mouseY>=416&&mouseY<458){
                    if(mouseX>=GRID_X&&mouseX<GRID_X+100)inventory.page=Math.max(0,inventory.page-1);
                    if(mouseX>=GRID_X+540&&mouseX<GRID_X+640)inventory.page=Math.min(inventory.pages()-1,inventory.page+1);
                }
            }
        }catch(RuntimeException e){say(e.getMessage());}
        dirtyHud=true;
    }
    void drawCraft(Graphics2D g){
        var c=inventory.crafting;var recipe=c.recipe();
        panel(g,20,95,270,610);text(g,"Crafting",40,132,27,Color.WHITE);
        for(int i=0;i<Craft05.RECIPES.size();i++){
            int y=150+i*50;g.setColor(i==c.recipeIndex?new Color(76,112,94):new Color(40,59,66));
            g.fillRoundRect(30,y,250,44,6,6);text(g,Craft05.RECIPES.get(i).name(),46,y+28,18,Color.WHITE);
        }
        text(g,"No workbench required",40,490,14,Color.WHITE);
        text(g,"All stacks: 512 maximum",40,515,14,Color.WHITE);
        text(g,"Right-click crafted item:",40,557,14,Color.WHITE);
        text(g,"Dismantle one",40,578,14,Color.WHITE);
        text(g,"Shift + right: whole stack",40,602,14,Color.WHITE);
        panel(g,300,120,680,565);text(g,"Available inventory",320,158,24,Color.WHITE);
        text(g,"Choose a role, then left-click a stack or right-click for one.",320,182,15,Color.WHITE);
        text(g,"Reserved materials return when you close or change recipes.",320,203,14,Color.WHITE);
        for(int i=0;i<MaritimeInventory.PAGE;i++)drawSlot(g,MaritimeInventory.HOTBAR+inventory.page*MaritimeInventory.PAGE+i,GRID_X+i%10*SLOT,GRID_Y+i/10*SLOT,false);
        text(g,"< Previous",GRID_X+6,443,17,Color.WHITE);
        center(g,"Page "+(inventory.page+1)+" / "+inventory.pages(),640,443,17,Color.WHITE);
        text(g,"Next >",GRID_X+555,443,17,Color.WHITE);drawBar(g,BAG_BAR_Y);
        int slot=slotAt(mouseX,mouseY);var hovered=slot<0?null:inventory.slots.get(slot);
        if(hovered!=null){String name=itemName(hovered.item());text(g,name.substring(0,Math.min(76,name.length())),320,628,14,Color.WHITE);
            if(hovered.item().kind()==MaritimeInventory.COMPONENT){
                var part=c.part(hovered.item().a());int y=648;
                for(var ingredient:part.ingredients()){text(g,ingredient.role()+": "+Material04.name(world.materials.get(ingredient.material()).genome)+" x"+ingredient.quantity(),320,y,12,Color.WHITE);y+=15;}
            }
        }
        panel(g,980,95,280,620);center(g,recipe.name(),1120,136,24,Color.WHITE);
        text(g,"Ingredients (right-click clears)",995,162,13,Color.WHITE);
        for(int i=0;i<recipe.roles().size();i++){
            int y=180+i*100;var role=recipe.roles().get(i);
            g.setColor(i==c.activeRole?new Color(87,117,99):new Color(40,59,66));g.fillRoundRect(985,y,265,92,6,6);
            text(g,role.name()+" x"+role.quantity()+" per craft",997,y+22,15,Color.WHITE);
            if(c.material[i]!=0){drawStack(g,new MaritimeInventory.Stack(MaritimeInventory.material(c.material[i]),c.count[i]),995,y+25);
                String name=Material04.name(world.materials.get(c.material[i]).genome);text(g,name,1060,y+57,13,Color.WHITE);
            }else text(g,"Empty - select a stack",997,y+56,15,Color.WHITE);
        }
        center(g,"Can craft: "+c.maximum(),1120,411,19,Color.WHITE);
        for(int i=0;i<2;i++){int y=430+i*50;g.setColor(c.maximum()>0?new Color(65,99,87):new Color(50,60,62));g.fillRoundRect(985,y,265,44,6,6);center(g,i==0?"Craft one":"Craft all ("+c.maximum()+")",1117,y+28,17,Color.WHITE);}
        text(g,"Components are stored in inventory.",995,556,13,Color.WHITE);
        text(g,"Hammer places selected parts.",995,579,13,Color.WHITE);
        g.setColor(new Color(51,76,82));g.fillRoundRect(985,650,265,50,6,6);center(g,"Back to game",1117,682,17,Color.WHITE);
        if(System.currentTimeMillis()<messageUntil)center(g,message.substring(0,Math.min(100,message.length())),640,750,16,Color.WHITE);
    }
    String controlName(int action){return Controls04.name(controls.key(action));}
    void drawGeneralControls(Graphics2D g){
        String[] lines={
            controlName(Controls04.FORWARD)+" / "+controlName(Controls04.BACK)+" / "+controlName(Controls04.LEFT)+" / "+controlName(Controls04.RIGHT)+"  Move",
            "Mouse  Look",
            controlName(Controls04.JUMP)+"  Jump / ascend",
            controlName(Controls04.DESCEND)+"  Descend",
            controlName(Controls04.SPRINT)+"  Sprint",
            controlName(Controls04.FLIGHT)+"  Flight ("+(flying?"on":"off")+")",
            controlName(Controls04.PADDLE)+"  Paddle",
            controlName(Controls04.INVENTORY)+" / Tab  Inventory",
            controlName(Controls04.CRAFT)+"  Crafting",
            controlName(Controls04.SAVE)+"  Save",
            controlName(Controls04.LEVER)+"  Operate lever",
            controlName(Controls04.DEBUG)+"  Diagnostics",
            "1–5 / Ctrl + wheel  Select tool",
            "Wheel  Select supply",
            "Esc  Menu"
        };
        panel(g,12,12,360,38+lines.length*18);
        text(g,"CONTROLS",26,34,14,new Color(182,226,213));
        for(int i=0;i<lines.length;i++)text(g,lines[i],26,55+i*18,13,Color.WHITE);
    }
    String toolControls(){
        if(drivingJoint!=null)return "Mouse left/right: steer  |  Click or "+controlName(Controls04.LEVER)+": release";
        if(physics.held!=null)return "LMB: freeze  |  RMB: enable physics  |  Wheel: distance";
        return switch(inventory.tool){
            case 1 -> "LMB: dig / recover  |  RMB: deposit  |  "+controlName(Controls04.BRUSH)+": brush "+Brush06.limit(brushMode);
            case 2 -> "LMB: plant / harvest  |  RMB: tune  |  "+controlName(Controls04.BRUSH)+": brush "+Brush06.limit(brushMode);
            case 3 -> "LMB: insert parent  |  RMB: produce seed  |  "+controlName(Controls04.UNLOAD)+": unload";
            case 4 -> "LMB: place  |  RMB: select / bond  |  "+controlName(Controls04.UNLOAD)+": rotate component";
            case 5 -> "LMB: grab assembly  |  When held: LMB freeze / RMB release";
            default -> "Select a tool";
        };
    }
    void drawDebugHud(Graphics2D g){
        {
            Graphics2D original=g;g=(Graphics2D)g.create();g.translate(638,100);
            panel(g,12,12,630,313);
            text(g,String.format("Prototype 6.12 | %.0f FPS | %,d terrain tris",fps,triangleCount()),26,35,16,new Color(182,226,213));
            text(g,"Regions "+tiles.size()+" / "+wanted.size()+" | bodies "+physics.bodies.size()+" | "+(flying?"flight":"walking"),26,58,14,Color.WHITE);
            text(g,String.format("Position %.1f, %.1f, %.1f m",Scale06.metres(eye.x),Scale06.metres(eye.y),Scale06.metres(eye.z)),26,81,14,Color.WHITE);
            text(g,saveStatus,26,103,13,Color.WHITE);
            text(g,"Region "+centerRegion+" / "+grid.count+" | radius "+grid.radius+" | sections "+meshedCount()+"/"+(wanted.size()*SECTIONS)+" | drawn "+visibleMeshes+" / culled "+culledMeshes,26,123,13,Color.WHITE);
            text(g,grid.status(wanted),26,145,13,Color.WHITE);
            String error=meshError.isEmpty()?grid.lastError:meshError;
            if(!error.isEmpty())text(g,error.substring(0,Math.min(85,error.length())),26,167,12,new Color(255,189,140));
            var wind=jolt.windAt(position());double altitude=eye.y-Physics04.WATER;
            text(g,String.format(java.util.Locale.ROOT,"Altitude %.1f m | Air %.3f kg/m³",Scale06.metres(altitude),Mass06.densityKgM3(jolt.atmosphere.density(altitude))),26,190,14,Color.WHITE);
            double bearing=(Math.toDegrees(Math.atan2(wind.x(),-wind.z()))+360)%360;
            text(g,String.format(java.util.Locale.ROOT,"Wind %.2f m/s toward %.0f° | X %+.2f Z %+.2f",Scale06.metres(wind.speed()),bearing,Scale06.metres(wind.x()),Scale06.metres(wind.z())),26,212,14,new Color(182,226,213));
            int faces=0;for(var geometry:jolt.flowGeometry.values())faces+=geometry.patches().size();
            text(g,"Fluid geometry: "+faces+" exposed patches | "+jolt.flowGeometry.size()+" bodies",26,234,13,Color.WHITE);
            text(g,"Wind resonance: "+audibleMaterials+" materials | "+(windAudio==null?"Off":windAudio.status),26,256,13,Color.WHITE);
            text(g,"Native bodies "+jolt.live.size()+" / "+physics.bodies.size()+" | joints "+jolt.joints.size()+" / "+physics.connections.hinges.size(),26,278,13,Color.WHITE);
            String target="Target: none";
            if(hit!=0){
                int i=RhombicMesh.cell(hit),face=RhombicMesh.face(hit);
                if(pickedBody!=null)target="Target: assembly "+pickedBody.id+" | part "+i+" | face "+face;
                else if(pickedTile!=null&&i>=0&&i<pickedTile.world.cells.length){
                    int region=pickedTile.world.region;
                    target="Target: terrain R"+region+" | cell "+(RegionGrid.x(region)+MaritimeAge.x(i))+", "+MaritimeAge.y(i)+", "+(RegionGrid.z(region)+MaritimeAge.z(i))+" | face "+face;
                }
            }
            text(g,target,26,300,13,Color.WHITE);
            g.dispose();g=original;
        }
    }
    void drawMenuHud(Graphics2D g){
        g.setColor(new Color(0,0,0,145));g.fillRect(0,0,HUD_W,HUD_H);
        if(screen==5){drawCraft(g);return;}
        if(screen==1){
            panel(g,430,200,420,420);center(g,"Game paused",640,250,30,Color.WHITE);
            String[] labels={"Resume","Inventory","Settings","Save world","Save and close"};
            for(int i=0;i<labels.length;i++){
                int y=280+i*60;menuButton(g,labels[i],460,y,360,50,20,32);
            }
            center(g,message.length()>65?message.substring(0,65):message,640,600,14,Color.WHITE);
        }else if(screen==3){
            panel(g,430,220,420,530);center(g,"Settings",640,270,30,Color.WHITE);
            center(g,"Chunk generation radius",640,315,20,Color.WHITE);
            g.setColor(new Color(51,76,82));g.fillRoundRect(480,340,70,50,8,8);g.fillRoundRect(730,340,70,50,8,8);
            center(g,"−",515,373,30,Color.WHITE);center(g,"+",765,373,30,Color.WHITE);center(g,Integer.toString(grid.radius),640,375,28,Color.WHITE);
            int side=2*grid.radius+1;center(g,"Radius: up to "+(side*side)+" regions + edge prefetch",640,408,14,Color.WHITE);
            center(g,"Loaded "+grid.loaded.size()+" / "+wanted.size()+" | meshes "+meshedCount()+" / "+(wanted.size()*SECTIONS),640,428,13,Color.WHITE);
            center(g,"Tuning fork sample duration",640,455,19,Color.WHITE);
            g.setColor(new Color(51,76,82));g.fillRoundRect(480,470,70,50,8,8);g.fillRoundRect(730,470,70,50,8,8);
            center(g,"−",515,503,30,Color.WHITE);center(g,"+",765,503,30,Color.WHITE);center(g,String.format(java.util.Locale.ROOT,"%.2f s",audio.millis()/1000.0),640,503,23,Color.WHITE);
            center(g,"Environmental wind volume",640,539,18,Color.WHITE);
            g.setColor(new Color(51,76,82));g.fillRoundRect(480,545,70,50,8,8);g.fillRoundRect(730,545,70,50,8,8);
            center(g,"−",515,578,30,Color.WHITE);center(g,"+",765,578,30,Color.WHITE);center(g,audio.windPercent+"%",640,578,23,Color.WHITE);
            menuButton(g,"Genetic textures: "+(grid.textures?"On":"Off"),460,605,360,40,18,27);
            menuButton(g,"Controls",460,650,360,40,18,27);
            menuButton(g,"Back",460,695,360,40,18,27);
        }else if(screen==4){
            panel(g,120,140,1040,575);center(g,"Controls",640,184,28,Color.WHITE);
            for(int i=0;i<Controls04.LABELS.length;i++){
                int y=204+i*26;g.setColor(i==binding?new Color(94,107,75):new Color(36,55,65));g.fillRoundRect(380,y,520,24,5,5);
                text(g,Controls04.LABELS[i],394,y+20,15,Color.WHITE);center(g,i==binding?"Press a key...":Controls04.name(controls.key(i)),805,y+20,15,Color.WHITE);
            }
            text(g,"Click a row to rebind. Esc cancels.",380,635,12,Color.WHITE);
            text(g,"MOUSE / TOOLS",145,224,16,Color.WHITE);
            String[] help={"Mouse: look", "Wheel: select supplies", "Ctrl+wheel / 1–5: tools", "Shovel: L dig / R deposit", "Pitchfork: L plant / harvest, R tune", "Seed machine: L insert, R produce", "Hammer: select material, L place, R bond", "Wand: L grab / freeze, R release", "Wand holding: wheel distance", "Paddle while standing on a raft", "C: crafting menu", "R: rotate manufactured part", "F: operate lever"};
            for(int i=0;i<help.length;i++)text(g,help[i],145,256+i*29,13,Color.WHITE);
            g.setColor(new Color(51,76,82));g.fillRoundRect(380,642,250,48,6,6);g.fillRoundRect(650,642,250,48,6,6);
            center(g,"Restore defaults",505,672,16,Color.WHITE);center(g,"Back",775,672,16,Color.WHITE);
            center(g,message.length()>76?message.substring(0,76):message,640,705,12,Color.WHITE);
        }else{
            panel(g,300,120,680,565);text(g,"Inventory",320,158,26,Color.WHITE);
            text(g,"Click move / swap   Right click split / place one   Shift click quick move",320,182,15,Color.WHITE);
            text(g,"Tools only above. Ctrl+wheel or 1–5: tools. Wheel: supplies.",320,203,14,Color.WHITE);
            for(int i=0;i<30;i++)drawSlot(g,MaritimeInventory.HOTBAR+inventory.page*MaritimeInventory.PAGE+i,GRID_X+i%10*SLOT,GRID_Y+i/10*SLOT,false);
            text(g,"< Previous",GRID_X+6,443,17,Color.WHITE);
            center(g,"Page "+(inventory.page+1)+" / "+inventory.pages(),640,443,17,Color.WHITE);
            text(g,"Next >",GRID_X+555,443,17,Color.WHITE);
            drawBar(g,BAG_BAR_Y);
            text(g,"Machine: A "+(inventory.parentA==0?"empty":"M"+inventory.parentA)+" / B "+(inventory.parentB==0?"empty":"M"+inventory.parentB),320,618,16,Color.WHITE);
            int slot=slotAt(mouseX,mouseY);
            var hovered=slot<0?null:inventory.slots.get(slot);
            if(hovered!=null){
                String name=itemName(hovered.item());text(g,name.length()>76?name.substring(0,76):name,320,650,14,Color.WHITE);
            }
            if(inventory.cursor!=null)drawStack(g,inventory.cursor,mouseX-22,mouseY-22);
        }
    }

    record TargetHud(int material,String name,String mass,String finish,BufferedImage image){}
    TargetHud targetHud(){
        if(hit==0)return null;
        int id=targetedMaterial();if(id<=0)return null;
        var genome=world.materials.get(id).genome;
        String name=Material04.name(genome);
        Physics04.Block block=pickedBody==null?null:pickedBody.blocks.get(RhombicMesh.cell(hit));
        if(block!=null&&block.shaped()){
            String label=block.part().recipe();
            if(physics.isHinge(block))label=RhombicMesh.face(hit)==1?"Hinge pin":"Hinge housing";
            name=label+" / "+name;
        }
        String mass=Mass06.label(block==null?genome.size:block.mass(world));
        if(block!=null)mass+=" | assembly "+Mass06.label(pickedBody.mass(world))+" | "+pickedBody.blocks.size()+" cells"+(physics.selected==pickedBody?" | selected":"");
        String finish=block!=null&&block.shaped()?"":String.format(java.util.Locale.ROOT,"Smoothness %.2f | Planarity %.2f",genome.traits.smooth(),genome.traits.plane());
        return new TargetHud(id,name,mass,finish,identity.image(genome,audio.millis()));
    }
    void drawTargetHud(Graphics2D g,TargetHud t){
        int x=400,y=16,w=480,h=80;panel(g,x,y,w,h);
        if(t.image()!=null)g.drawImage(t.image(),x+5,y+5,w-10,h-10,null);
        g.setColor(new Color(0,0,0,115));g.fillRoundRect(x+5,y+5,w-10,h-10,8,8);
        itemIcon(g,MaritimeInventory.material(t.material()),x+14,y+12,56);
        g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,23));g.setColor(Color.BLACK);g.drawString(t.name(),x+85,y+38);
        g.setColor(Color.WHITE);g.drawString(t.name(),x+84,y+37);
        text(g,t.mass(),x+84,y+60,13,Color.WHITE);
        if(!t.finish().isEmpty())text(g,t.finish(),x+84,y+74,11,Color.WHITE);
    }
    String specimenHud(){
        String specimen=inventory.material==0?"none":Material04.name(world.materials.get(inventory.material).genome)+" x"+inventory.available(world,inventory.material)+" | "+Mass06.label((double)world.materials.get(inventory.material).genome.size*inventory.available(world,inventory.material));
        if(inventory.selectedComponent()!=0)specimen=itemName(MaritimeInventory.component(inventory.selectedComponent()));
        if(inventory.seed!=null)specimen="Seed: "+Material04.name(world.materials.get(inventory.seed.a()).genome)+" × "+Material04.name(world.materials.get(inventory.seed.b()).genome);
        return specimen;
    }
    record StatusHud(String label,Color color){}
    StatusHud statusHud(){
        if(drivingJoint!=null){
            var h=physics.connections.hinges.get(drivingJoint);
            if(h!=null)return new StatusHud(String.format(java.util.Locale.ROOT,"Lever | target %.0f° | actual %.0f° | %s release",Math.toDegrees(h.target()),Math.toDegrees(jolt.hingeAngle(drivingJoint)),Controls04.name(controls.key(Controls04.LEVER))),new Color(154,226,183));
        }else if(physics.held!=null)return new StatusHud("Held machine ("+physics.heldPoses.size()+" bodies) | L freeze / R release / wheel distance",Color.WHITE);
        else if(preview!=null)return new StatusHud((preview.valid()?(preview.socket()!=null&&preview.socket().rotating()?"Attach rotating body":preview.anchor()!=null?"Attach to frozen assembly":"Place independent part"):"Placement blocked")+" | "+Controls04.name(controls.key(Controls04.UNLOAD))+" rotate",preview.valid()?new Color(154,226,183):new Color(255,159,128));
        if(drivingJoint==null&&physics.held==null&&(inventory.tool==1||inventory.tool==2))
            return new StatusHud("Brush: "+Brush06.limit(brushMode)+" | "+Controls04.name(controls.key(Controls04.BRUSH))+" cycle",Color.WHITE);
        return null;
    }
    static void layer(List<HudDamage06.Layer> layers,String id,Object key,int x,int y,int w,int h,Consumer<Graphics2D> paint){
        layers.add(new HudDamage06.Layer(id,key,new Rectangle(x,y,w,h),paint));
    }
    Object menuHudKey(boolean messageActive){
        if(screen==1)return List.of(screen,message);
        if(screen==3)return List.of(screen,grid.radius,grid.loaded.size(),wanted.size(),meshedCount(),audio.millis(),audio.windPercent,grid.textures);
        if(screen==4)return List.of(screen,Arrays.toString(controls.keys),binding,message);
        int first=MaritimeInventory.HOTBAR+inventory.page*MaritimeInventory.PAGE;
        var slots=new ArrayList<>(inventory.slots.subList(0,MaritimeInventory.HOTBAR));
        slots.addAll(inventory.slots.subList(first,first+MaritimeInventory.PAGE));
        var key=new ArrayList<Object>(Arrays.asList(screen,inventory.page,inventory.pages(),inventory.selected,inventory.tool,slots,slotAt(mouseX,mouseY)));
        if(screen==5){
            var c=inventory.crafting;
            key.addAll(List.of(c.recipeIndex,c.activeRole,Arrays.toString(c.material),Arrays.toString(c.count),c.maximum(),messageActive?message:""));
        }else{
            key.add(inventory.parentA);key.add(inventory.parentB);key.add(inventory.cursor);
            if(inventory.cursor!=null){key.add(mouseX);key.add(mouseY);}
        }
        return key;
    }
    void refreshHud(){
        var layers=new ArrayList<HudDamage06.Layer>();
        long tick=System.nanoTime()/200_000_000L;
        boolean messageActive=System.currentTimeMillis()<messageUntil;
        if(debug)layer(layers,"debug",tick,638,100,642,327,this::drawDebugHud);
        if(screen!=0){
            layer(layers,"menu",menuHudKey(messageActive),0,0,HUD_W,HUD_H,this::drawMenuHud);
        }else{
            var target=targetHud();
            if(target!=null)layer(layers,"target",target,395,10,885,90,g->drawTargetHud(g,target));
            layer(layers,"controls",List.of(Arrays.toString(controls.keys),flying),0,0,395,330,this::drawGeneralControls);
            if(!captured)layer(layers,"capture",true,425,335,430,100,g->{
                panel(g,430,340,420,90);center(g,"Click to play",640,375,24,Color.WHITE);
                center(g,"Mouse capture begins only after your click",640,402,14,new Color(182,226,213));
            });
            int tool=inventory.tool;
            layer(layers,"tool",tool,990,515,290,275,g->{
                toolIcon(g,tool,1017,555,205);panel(g,1000,520,250,36);center(g,TOOLS[tool],1125,544,20,Color.WHITE);
            });
            var slots=new ArrayList<>(inventory.slots.subList(0,MaritimeInventory.HOTBAR));
            layer(layers,"bar",List.of(slots,inventory.selected,tool),300,640,680,155,g->drawBar(g,PLAY_BAR_Y));
            String commands=toolControls(),specimen=specimenHud();
            String label=tool==4?"Building with: "+specimen:TOOLS[tool]+"  |  "+specimen;
            layer(layers,"commands",List.of(commands,label),0,562,HUD_W,78,g->{
                panel(g,300,566,680,32);center(g,commands,640,587,14,Color.WHITE);center(g,label,640,634,16,Color.WHITE);
            });
            var status=statusHud();
            if(status!=null)layer(layers,"status",status,0,588,HUD_W,24,g->center(g,status.label(),640,605,15,status.color()));
            if(messageActive){
                String msg=message.length()>94?message.substring(0,94):message;
                layer(layers,"message",msg,0,106,HUD_W,39,g->{panel(g,300,110,680,32);center(g,msg,640,132,14,Color.WHITE);});
            }
            if(tool==3){
                int a=inventory.parentA,b=inventory.parentB;
                layer(layers,"seed",List.of(a,b),975,420,305,98,g->{
                    panel(g,980,425,280,90);text(g,"SEED MACHINE",995,448,16,Color.WHITE);
                    text(g,"A: "+(a==0?"empty":"M"+a)+"    B: "+(b==0?"empty":"M"+b),995,476,17,Color.WHITE);
                    text(g,"Left insert / Right produce",995,498,14,Color.WHITE);
                });
            }
        }
        hud.update(layers);dirtyHud=false;hudTime=0;
    }
    final Render06.Frustum frustum=new Render06.Frustum();
    record OpaqueDraw(GpuMesh mesh,float x,float y,float z,Physics04.Q rotation,double distance){}
    final ArrayList<OpaqueDraw> opaque=new ArrayList<>();
    int visibleMeshes,culledMeshes;
    void queueOpaque(GpuMesh mesh,float x,float y,float z,Physics04.Q q,boolean rotated){
        if(mesh==null||mesh.bounds==null)return;
        if(!(rotated?frustum.sphere(mesh.bounds,x,y,z):frustum.box(mesh.bounds,x,y,z))){culledMeshes++;return;}
        double distance=rotated?(eye.x-x)*(double)(eye.x-x)+(eye.y-y)*(double)(eye.y-y)+(eye.z-z)*(double)(eye.z-z):
            mesh.bounds.distance2(eye.x-x,eye.y-y,eye.z-z);
        opaque.add(new OpaqueDraw(mesh,x,y,z,q,distance));
    }
    void render(int w,int h) {
        glViewport(0,0,w,h);glClearColor(.46f,.68f,.77f,1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        direction();
        matrix.identity().perspective((float)Math.toRadians(70),w/(float)h,.05f,Math.max(Scale06.cells(350f),Math.min(8192f,eye.y+120f)))
            .lookAt(eye.x,eye.y,eye.z,eye.x+look.x,eye.y+look.y,eye.z+look.z,0,1,0);
        glUseProgram(shader);glUniformMatrix4fv(cameraUniform,false,matrix.get(matrixData));
        glUniform3f(eyeUniform,eye.x,eye.y,eye.z);glUniform1i(textureUniform,grid.textures?1:0);
        frustum.set(matrixData);opaque.clear();culledMeshes=0;
        for(var tile:tiles.values()){
            float x=RegionGrid.x(tile.world.region),z=RegionGrid.z(tile.world.region);
            for(var chunk:tile.terrain)queueOpaque(chunk,x,0,z,Physics04.Q.ID,false);
            queueOpaque(tile.crops,x,0,z,Physics04.Q.ID,false);
        }
        for(var body:physics.bodies.values()){
            var view=objects.get(body.id);if(view==null||view.mesh.bounds==null)continue;
            queueOpaque(view.mesh,(float)body.pos.x(),(float)body.pos.y(),(float)body.pos.z(),body.rotation,true);
        }
        // Front-to-back opaque rendering helps early depth rejection. Keep
        // the transparent preview and ocean in their original later passes.
        opaque.sort(Comparator.comparingDouble(OpaqueDraw::distance));visibleMeshes=opaque.size();
        glUniform1f(opacityUniform,1);
        for(var draw:opaque){
            glUniform3f(offsetUniform,draw.x(),draw.y(),draw.z());var q=draw.rotation();
            glUniform4f(rotationUniform,(float)q.x(),(float)q.y(),(float)q.z(),(float)q.w());draw.mesh().draw();
        }
        if(preview!=null&&previewMesh!=null){
            var p=preview.pose().position();var q=preview.pose().rotation();
            glUniform3f(offsetUniform,(float)p.x(),(float)p.y(),(float)p.z());
            glUniform4f(rotationUniform,(float)q.x(),(float)q.y(),(float)q.z(),(float)q.w());
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
            glUniform1f(opacityUniform,preview.valid()?.5f:.24f);previewMesh.draw();glDepthMask(true);glDisable(GL_BLEND);
        }
        glUniform4f(rotationUniform,0,0,0,1);
        glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
        glUniform1f(opacityUniform,.48f);glUniform3f(offsetUniform,eye.x,0,eye.z);water.draw();
        glDepthMask(true);glDisable(GL_BLEND);
        hud.draw(w,h);
        if(screen==0&&captured){
            glEnable(GL_SCISSOR_TEST);glClearColor(1,1,1,1);
            glScissor(w/2-6,h/2,13,1);glClear(GL_COLOR_BUFFER_BIT);
            glScissor(w/2,h/2-6,1,13);glClear(GL_COLOR_BUFFER_BIT);
            glDisable(GL_SCISSOR_TEST);
        }
    }
    void run(javax.swing.JFrame telemetry) {
        GLFWErrorCallback errors=GLFWErrorCallback.createPrint(System.err);errors.set();
        boolean context=false;
        try {
            if(!glfwInit())throw new IllegalStateException("GLFW initialization failed");
            glfwDefaultWindowHints();
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,3);glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,3);
            glfwWindowHint(GLFW_OPENGL_PROFILE,GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_DEPTH_BITS,24);
            // Prepare the OpenGL window without competing for foreground focus
            // while Swing is handing off the startup survey.
            glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE);
            glfwWindowHint(GLFW_FOCUS_ON_SHOW,GLFW_TRUE);
            window=glfwCreateWindow(1280,800,"Maritime Age | Prototype 6.12",0,0);
            if(window==0)throw new IllegalStateException("OpenGL 3.3 window failed");
            glfwMakeContextCurrent(window);GL.createCapabilities();context=true;glfwSwapInterval(1);
            System.out.println("GPU: "+glGetString(GL_RENDERER)+" | OpenGL: "+glGetString(GL_VERSION));
            shader=program(VERTEX,FRAGMENT);cameraUniform=glGetUniformLocation(shader,"camera");
            opacityUniform=glGetUniformLocation(shader,"opacity");eyeUniform=glGetUniformLocation(shader,"eyePos");offsetUniform=glGetUniformLocation(shader,"regionOffset");rotationUniform=glGetUniformLocation(shader,"objectRotation");textureUniform=glGetUniformLocation(shader,"useTextures");
            water=new GpuMesh();hud=new Hud();jolt=new Jolt04(physics,position());windAudio=new WindAudio05();
            glEnable(GL_DEPTH_TEST); // two-sided terrain and crop rendering
            stream();var initial=tiles.get(centerRegion);if(initial!=null){for(int k=0;k<SECTIONS;k++)if(!initial.ready.get(k)||initial.seamDirty.get(k)){initial.revisions[k]++;rebuild(initial,k);}}meshStreaming=true;syncObjects();
            double oceanRadius=Scale06.cells(360.),sea=Physics04.WATER;
            var a=new MaritimeAge.V(-oceanRadius,sea,-oceanRadius);
            var b=new MaritimeAge.V(oceanRadius,sea,-oceanRadius);
            var c=new MaritimeAge.V(oceanRadius,sea,oceanRadius);
            var d=new MaritimeAge.V(-oceanRadius,sea,oceanRadius);
            water.upload(List.of(new MaritimeAge.Tri(a,b,c,0x257995,0),new MaritimeAge.Tri(a,c,d,0x257995,0)),GL_STATIC_DRAW,world,null);
            glfwSetCursorPosCallback(window,(win,x,y)->{
                if(screen!=0){int oldSlot=slotAt(mouseX,mouseY);cursorPosition(x,y);
                    if((screen==2||screen==5)&&(oldSlot!=slotAt(mouseX,mouseY)||inventory.cursor!=null))dirtyHud=true;return;}
                if(firstMouse){lastX=x;lastY=y;firstMouse=false;return;}
                if(captured){
                    if(drivingJoint!=null){
                        if(physics.jointActive(drivingJoint)&&jolt.joints.containsKey(drivingJoint))physics.connections.target(drivingJoint,(x-lastX)*SENSITIVITY);
                        else stopLever();
                    }else{yaw+=(float)(x-lastX)*SENSITIVITY;pitch=Math.max(-1.55f,Math.min(1.55f,pitch-(float)(y-lastY)*SENSITIVITY));}
                }
                lastX=x;lastY=y;
            });
            glfwSetWindowFocusCallback(window,(win,focused)->{
                shared.UsageTelemetry.nativeFocus(telemetry,focused);
                firstMouse=true;
                if(!focused&&captured){capture(false);if(screen==0)openScreen(1);}
                dirtyHud=true;
            });
            glfwSetKeyCallback(window,(win,k,scan,action,mods)->{if(action==GLFW_PRESS){shared.UsageTelemetry.nativeInput(telemetry);key(k);}});
            glfwSetMouseButtonCallback(window,(win,bn,action,mods)->{
                if(action!=GLFW_PRESS||(bn!=GLFW_MOUSE_BUTTON_LEFT&&bn!=GLFW_MOUSE_BUTTON_RIGHT))return;
                shared.UsageTelemetry.nativeInput(telemetry);
                if(screen==0){
                    // The first click explicitly enters play. Never dig/place on
                    // the same click that grants the game cursor capture.
                    if(!captured){if(bn==GLFW_MOUSE_BUTTON_LEFT)capture(true);return;}
                    interact(bn==GLFW_MOUSE_BUTTON_RIGHT);
                }else{
                    double[] x={0},y={0};glfwGetCursorPos(window,x,y);cursorPosition(x[0],y[0]);
                    menuClick(bn==GLFW_MOUSE_BUTTON_RIGHT,(mods&GLFW_MOD_SHIFT)!=0);
                }
            });
            glfwSetScrollCallback(window,(win,x,y)->{
                if(y==0)return;
                shared.UsageTelemetry.nativeInput(telemetry);
                if(screen==0&&captured){int delta=y>0?-1:1;
                    if(down(GLFW_KEY_LEFT_CONTROL)||down(GLFW_KEY_RIGHT_CONTROL))inventory.scrollTool(delta);
                    else if(physics.held!=null)physics.holdDistance=Math.max(Scale06.cells(1.5),Math.min(Scale06.cells(24.),physics.holdDistance-y*Scale06.cells(.6)));
                    else inventory.scrollSupply(delta);
                }
                else if(screen==2||screen==5)inventory.page=Math.max(0,Math.min(inventory.pages()-1,inventory.page+(y>0?-1:1)));
                dirtyHud=true;
            });
            glfwSetWindowCloseCallback(window,win->{shared.UsageTelemetry.nativeInput(telemetry);boolean ok=save();shared.UsageTelemetry.nativeOperation(telemetry,"maritime-close-save",false,ok,0);if(!ok)glfwSetWindowShouldClose(win,false);});
            // Have a complete first frame ready before revealing the window.
            // Request foreground focus once, but respect Windows if it declines.
            capture(false);refreshHud();
            int[] w={0},h={0};
            glfwGetFramebufferSize(window,w,h);
            if(w[0]>0&&h[0]>0){render(w[0],h[0]);glfwSwapBuffers(window);}
            glfwShowWindow(window);
            shared.UsageTelemetry.nativeFocus(telemetry,true);
            glfwFocusWindow(window);
            glfwPollEvents();
            if(glfwGetWindowAttrib(window,GLFW_FOCUSED)!=GLFW_TRUE)glfwRequestWindowAttention(window);
            double last=glfwGetTime(),fpsTime=0;int frames=0;
            while(!glfwWindowShouldClose(window)) {
                glfwPollEvents();
                if(glfwWindowShouldClose(window))break;
                double now=glfwGetTime(),elapsed=Math.max(0,now-last);last=now;
                double dt=Math.min(.25,elapsed);
                move((float)dt);stream();syncObjects();
                if(screen==0&&captured)for(var tile:tiles.values())if(tile.world.tick(dt)){grid.changed(tile.world);tile.dirtyCrops=true;}
                if(screen!=2&&screen!=5&&System.currentTimeMillis()-lastSave>=60000)save();
                cropTime+=dt;hudTime+=dt;fpsTime+=elapsed;frames++;
                if(fpsTime>=1){fps=frames/fpsTime;frames=0;fpsTime=0;}
                if(cropTime>=CROP_UPDATE){for(var tile:tiles.values())if(tile.dirtyCrops)updateCrops(tile);cropTime=0;}
                if(screen==0)hit=pick();updatePreview();updateWindAudio(dt);
                if((dirtyHud&&hudTime>=.033)||hudTime>=HUD_UPDATE)refreshHud();
                glfwGetFramebufferSize(window,w,h);
                if(w[0]<1||h[0]<1){glfwWaitEventsTimeout(.05);continue;}
                render(w[0],h[0]);glfwSwapBuffers(window);
            }
        } finally {
            shared.UsageTelemetry.nativeFocus(telemetry,false);
            if(meshJob!=null)meshJob.future().cancel(true);
            if(context){
                if(hud!=null)hud.close();if(water!=null)water.close();if(previewMesh!=null)previewMesh.close();
                for(var tile:tiles.values())tile.close();for(var view:objects.values())view.close();
                if(shader!=0)glDeleteProgram(shader);GL.setCapabilities(null);
            }
            if(window!=0){glfwFreeCallbacks(window);glfwDestroyWindow(window);}
            windAnalysis.close();if(windAudio!=null)windAudio.close();if(jolt!=null)jolt.close();identity.close();grid.close();glfwTerminate();glfwSetErrorCallback(null);errors.free();
        }
    }
    static void session(javax.swing.JFrame telemetry)throws Exception {
        try(var channel=World06.lockChannel();var lock=channel.tryLock()){
            if(lock==null){javax.swing.SwingUtilities.invokeLater(()->javax.swing.JOptionPane.showMessageDialog(telemetry,"Maritime Age is already open."));return;}
            var selected=World06.choose();
            if(selected==null)return;
            Build03.resetPaths();Build03.provinceCache.clear();
            Jolt04.loadNative();
            Build03.Session session;
            try(var survey=new StartupSurvey(Build03.ROOT)){
                try{session=Build03.start(survey.stats);Build03.backupBeforePrototype4();}
                catch(java.util.concurrent.CancellationException cancelled){return;}
                catch(Exception failure){survey.failed(failure);throw failure;}
                if(survey.stats.cancel.requested())return;
            }
            new MaritimeGPU(session).run(telemetry);
        }
    }
    public static void main(String[] args){openWindow(null);}
    public static void openWindow(javax.swing.JFrame owner){
        if(!javax.swing.SwingUtilities.isEventDispatchThread()){
            javax.swing.SwingUtilities.invokeLater(()->openWindow(owner));return;
        }
        shared.Theme.install();
        if(!shared.NativeGraphics.acquire("maritime-age")){
            javax.swing.JOptionPane.showMessageDialog(owner,"Close the existing Maritime Age or Genefall world first.");return;
        }
        javax.swing.JFrame telemetry=new javax.swing.JFrame("Maritime Age");
        telemetry.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
        javax.swing.JLabel status=new javax.swing.JLabel("Choose a world in the Maritime Age window.");
        telemetry.add(status);telemetry.pack();telemetry.setLocationByPlatform(true);
        // The native window owns gameplay and close/save. This hidden Swing anchor
        // registers usage without creating a second visible launcher.
        shared.UsageTelemetry.register(telemetry);
        long started=System.nanoTime();
        Thread game=new Thread(()->{
            String[] keys={"maritime.root","maritime.data","maritime.excludeRoot"};
            String[] old=java.util.Arrays.stream(keys).map(System::getProperty).toArray(String[]::new);
            try{
                session(telemetry);
                shared.UsageTelemetry.nativeOperation(telemetry,"maritime-age-launch",false,true,(System.nanoTime()-started)/1_000_000);
            }catch(Exception|LinkageError e){
                shared.UsageTelemetry.reportFailure(telemetry,"maritime-age-launch",e);
                e.printStackTrace();
                javax.swing.SwingUtilities.invokeLater(()->javax.swing.JOptionPane.showMessageDialog(owner,"Maritime Age could not open: "+e,"Maritime Age",javax.swing.JOptionPane.ERROR_MESSAGE));
            }finally{
                for(int i=0;i<keys.length;i++){if(old[i]==null)System.clearProperty(keys[i]);else System.setProperty(keys[i],old[i]);}
                shared.NativeGraphics.release("maritime-age");
                javax.swing.SwingUtilities.invokeLater(()->telemetry.dispose());
            }
        },"maritime-native");
        game.setDaemon(false);game.start();
    }
}
