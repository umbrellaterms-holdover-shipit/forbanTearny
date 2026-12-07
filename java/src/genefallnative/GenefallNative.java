package genefallnative;

import capabilities.Genefall;
import capabilities.GenefallBrain;
import java.nio.file.Path;
import capabilities.Genefall.*;
import toys.GenefallPlayground.Events;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import java.util.*;
import java.util.function.*;
import java.util.concurrent.*;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33.*;

/** Actual shader, vertex layout, cached VBO/index buffers and frustum from
 * MaritimeGPU/Render06, habitation branch f851862d. No external assets. */
public final class GenefallNative {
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
            float fog=smoothstep(95.0,250.0,length(eyePos-worldPos));
            pixel=vec4(mix(clamp(result,0.0,1.0),vec3(.62,.72,.72),fog),opacity);
        }
        """;

    static int shader(int type, String code) {
        int id=glCreateShader(type);
        glShaderSource(id,code); glCompileShader(id);
        if(glGetShaderi(id,GL_COMPILE_STATUS)==GL_FALSE) {
            String error=glGetShaderInfoLog(id); glDeleteShader(id);
            throw new IllegalStateException(error);
        }
        return id;
    }

    static int program(String vertex, String fragment) {
        int vs=0, fs=0, p=0;
        try {
            vs=shader(GL_VERTEX_SHADER,vertex);
            fs=shader(GL_FRAGMENT_SHADER,fragment);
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


    final World world;final BooleanSupplier stop;final Consumer<String> status;final Events events;
    final Map<Key,GpuMesh> meshes=new LinkedHashMap<>();final ArrayList<Key> active=new ArrayList<>();
    record Prepared(Chunk chunk,Render06.Packed packed,long ms,long revision){}
    record Spawn(byte[] bytes,double x,double z,V direction,float[] weights,boolean automatic,String action){}
    final ExecutorService terrainWorkers=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"genefall-terrain");t.setDaemon(true);return t;});
    final Map<Key,Future<Prepared>> pending=new LinkedHashMap<>();
    final Map<Key,Long> installedRevision=new HashMap<>();
    final Map<Key,Long> pendingRevision=new HashMap<>();
    Spawn requestedSpawn;final Render06.Frustum frustum=new Render06.Frustum();
    double sensitivity=.0025;boolean cursorFree;double frameMs;
    final Set<Integer> down=new HashSet<>();
    public record UiCommand(String action,int value){}
    public record InventoryView(List<Stock> seeds,int selected,List<Stock> materials,int material,int brush){}
    int selectedMaterial=-1,brushMode;
    final BlockingQueue<UiCommand> commands;
    final Consumer<InventoryView> inventory;
    boolean inventoryOpen;
    long window;int program;GpuMesh living;GenefallPhysics physics;V safeEye;boolean jumpPress;
    GenefallTrial trial,inhabitant;GpuMesh creature;boolean follow,headless;int speed=1;double trialClock,nextCreature;boolean singleStep;
    int camera,eye,opacity,offset,rotation,textures;
    double x=85,y=50,z=-30,yaw=-.25,pitch=-.13,lastX,lastY;boolean mouseReady,fly=false,paused;
    double nextPlants,nextTitle,nextMove,nextLook;boolean dirtyPlants=true;Key center;
    GenefallNative(byte[] seed,BooleanSupplier stop,Consumer<String> status,Events events,BlockingQueue<UiCommand> commands,Consumer<InventoryView> inventory){world=new World(seed);this.stop=stop;this.status=status;this.events=events;this.commands=commands;this.inventory=inventory;}
    public static void run(byte[] seed,BooleanSupplier stop,Consumer<String> status,Events events,BlockingQueue<UiCommand> commands,Consumer<InventoryView> inventory){new GenefallNative(seed,stop,status,events,commands,inventory).play();}
    void report(String name,boolean bg,boolean ok,long ms){events.event("genefall-"+name,bg,ok,ms);}
    void play(){
        GLFWErrorCallback errors=GLFWErrorCallback.createPrint(System.err);errors.set();boolean context=false;
        try{
            if(!glfwInit())throw new IllegalStateException("GLFW initialization failed");
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,3);glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,3);
            glfwWindowHint(GLFW_OPENGL_PROFILE,GLFW_OPENGL_CORE_PROFILE);glfwWindowHint(GLFW_DEPTH_BITS,24);
            window=glfwCreateWindow(1152,720,"Genefall",0,0);if(window==0)throw new IllegalStateException("OpenGL 3.3 unavailable");
            glfwMakeContextCurrent(window);GL.createCapabilities();context=true;glfwSwapInterval(1);
            program=program(VERTEX,FRAGMENT);camera=glGetUniformLocation(program,"camera");eye=glGetUniformLocation(program,"eyePos");
            opacity=glGetUniformLocation(program,"opacity");offset=glGetUniformLocation(program,"regionOffset");rotation=glGetUniformLocation(program,"objectRotation");textures=glGetUniformLocation(program,"useTextures");
            living=new GpuMesh();creature=new GpuMesh();glEnable(GL_DEPTH_TEST);glDisable(GL_CULL_FACE);
            try{GenefallPhysics.loadNative();}catch(java.io.IOException e){throw new IllegalStateException(e.getMessage(),e);}
            y=world.surface(x,z)+GenefallPhysics.EYE+2;safeEye=new V(x,y,z);physics=new GenefallPhysics(safeEye,true);
            world.plant(x+7,z+14,world.pool.root());
            var starter=world.forests.get(World.key(x+7,z+14));if(starter!=null&&!starter.isEmpty()){Tree t=starter.get(starter.size()-1);t.age=18;t.nextFruit=19;}
            grow(world.pool.root().bytes(),null,true);
            glfwSetInputMode(window,GLFW_CURSOR,GLFW_CURSOR_DISABLED);
            glfwSetCursorPosCallback(window,(w,mx,my)->{if(mouseReady&&!cursorFree){if(glfwGetTime()>=nextLook&&(Math.abs(mx-lastX)+Math.abs(my-lastY)>0)){nextLook=glfwGetTime()+.5;report("look",false,true,0);}yaw=Genefall.mouseYaw(yaw,mx-lastX,sensitivity);pitch=Math.max(-1.45,Math.min(1.45,pitch-(my-lastY)*sensitivity));}lastX=mx;lastY=my;mouseReady=true;});
            glfwSetMouseButtonCallback(window,(w,button,action,mods)->{if(action==GLFW_PRESS&&!cursorFree&&!follow&&(button==GLFW_MOUSE_BUTTON_LEFT||button==GLFW_MOUSE_BUTTON_RIGHT))shovel(button==GLFW_MOUSE_BUTTON_RIGHT);});
            glfwSetScrollCallback(window,(w,sx,sy)->{if(!cursorFree&&sy!=0)cycleMaterial(sy>0?1:-1);});
            glfwSetWindowFocusCallback(window,(w,focused)->{events.event("native-focus",true,focused,0);if(!focused){down.clear();mouseReady=false;}});
            glfwSetKeyCallback(window,(w,key,scan,action,mods)->{
                if(action==GLFW_RELEASE){down.remove(key);return;}if(action!=GLFW_PRESS)return;down.add(key);
                if(inventoryOpen){if(key==GLFW_KEY_E||key==GLFW_KEY_ESCAPE)openInventory(false);return;}
                switch(key){
                    case GLFW_KEY_ESCAPE->{if(cursorFree)setCursor(false);else glfwSetWindowShouldClose(window,true);}
                    case GLFW_KEY_F1->{setCursor(!cursorFree);report("controls",false,true,0);}
                    case GLFW_KEY_MINUS->{sensitivity=Math.max(.0005,sensitivity/1.2);report("sensitivity",false,true,0);}
                    case GLFW_KEY_EQUAL->{sensitivity=Math.min(.012,sensitivity*1.2);report("sensitivity",false,true,0);}
                    case GLFW_KEY_F->plant();
                    case GLFW_KEY_H->harvest(false);
                    case GLFW_KEY_G->harvest(true);
                    case GLFW_KEY_Q->{world.selected--;report("select",false,true,0);}
                    case GLFW_KEY_E->openInventory(true);
                    case GLFW_KEY_TAB->toggleFlight();
                    case GLFW_KEY_M->{brushMode=(brushMode+1)%3;report("brush",false,true,0);status.accept("Shovel brush: "+new int[]{1,8,32}[brushMode]);}
                    case GLFW_KEY_SPACE->{if(!fly){jumpPress=true;report("jump",false,true,0);}}
                    case GLFW_KEY_R->{recover();}
                    case GLFW_KEY_P->{paused=!paused;report("pause",false,true,0);}
                    case GLFW_KEY_B->grow(world.selected().bytes(),null,false);
                    case GLFW_KEY_V->{follow=!follow;report("follow",false,true,0);}
                    case GLFW_KEY_T->{if(trial!=null){trial.train();trialClock=0;report("train",false,true,0);}}
                    case GLFW_KEY_Y->{if(trial!=null){trial.replay();trialClock=0;report("replay",false,true,0);}}
                    case GLFW_KEY_U->{if(trial!=null){trial.paused=!trial.paused;report("trial-pause",false,true,0);}}
                    case GLFW_KEY_I->{if(trial!=null&&trial.paused){singleStep=true;report("step",false,true,0);}}
                    case GLFW_KEY_O->{if(trial!=null){trial.reset();trialClock=0;report("trial-reset",false,true,0);}}
                    case GLFW_KEY_1->{speed=1;headless=false;report("speed",false,true,0);}
                    case GLFW_KEY_2->{speed=4;headless=false;report("speed",false,true,0);}
                    case GLFW_KEY_3->{speed=16;headless=false;report("speed",false,true,0);}
                    case GLFW_KEY_J->goal();
                    case GLFW_KEY_K->saveChampion();
                    case GLFW_KEY_L->loadChampion();
                    default->{}
                }
            });
            events.event("native-focus",true,glfwGetWindowAttrib(window,GLFW_FOCUSED)==GLFW_TRUE,0);
            status.accept("World open. WASD · mouse look · Shift sprint · Space jump · Tab flight · R recover · F plant · H harvest · G scatter · E inventory · Q cycle seed · P pause · Esc close");
            Matrix4f matrix=new Matrix4f();float[] values=new float[16];int[] w={0},h={0};
            double last=glfwGetTime();
            while(!stop.getAsBoolean()&&!glfwWindowShouldClose(window)){
                glfwPollEvents();double now=glfwGetTime(),elapsed=Math.max(0,now-last),dt=Math.min(.075,elapsed);last=now;frameMs=frameMs==0?elapsed*1000:frameMs*.94+elapsed*60;
                drainCommands();stream();finishSpawn();move(dt,now);train(dt);if(!paused){int fruit=world.tick(dt,active);if(fruit>0){report("fruit",true,true,0);dirtyPlants=true;}}
                if(!headless&&(dirtyPlants||now>=nextPlants)){updateLiving();dirtyPlants=false;nextPlants=now+.22;}
                if(now>=nextTitle){nextTitle=now+.4;String s=String.format(Locale.ROOT,"Genefall | %d Keflexes | seed %d | %d fruit / %.2f seeds | %s | %s",world.pool.genes.size(),world.selected().id,world.fruitCount,world.fruitCount==0?0:world.seedCount/(double)world.fruitCount,fly?"FLY":follow?"FOLLOW":"WALK",trialInfo());glfwSetWindowTitle(window,s+" | shovel "+new int[]{1,8,32}[brushMode]+" | "+(selectedMaterial<0?"no material":"K"+selectedMaterial+" × "+world.amount(selectedMaterial)));status.accept(inspector());}
                if(headless){glfwWaitEventsTimeout(.004);continue;}
                if(displayCreature()!=null&&now>=nextCreature){nextCreature=now+.05;ArrayList<Face> shape=new ArrayList<>();displayCreature().faces(shape);creature.upload(pack(shape,0,0),GL_DYNAMIC_DRAW);}
                glfwGetFramebufferSize(window,w,h);if(w[0]<=0||h[0]<=0){glfwWaitEventsTimeout(.08);continue;}
                glViewport(0,0,w[0],h[0]);glClearColor(.62f,.72f,.72f,1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                V dir=aim(),view=new V(x,y,z);if(follow&&displayCreature()!=null){V c=displayCreature().center();view=c.sub(dir.mul(11)).add(new V(0,4,0));dir=c.sub(view).unit();}matrix.identity().perspective((float)Math.toRadians(72),(float)w[0]/h[0],.25f,290f)
                    .lookAt((float)view.x(),(float)view.y(),(float)view.z(),(float)(view.x()+dir.x()),(float)(view.y()+dir.y()),(float)(view.z()+dir.z()),0,1,0);
                matrix.get(values);frustum.set(values);
                glUseProgram(program);glUniformMatrix4fv(camera,false,values);glUniform3f(eye,(float)view.x(),(float)view.y(),(float)view.z());
                glUniform1f(opacity,1);glUniform4f(rotation,0,0,0,1);glUniform1i(textures,0);
                for(Key k:active){GpuMesh m=meshes.get(k);if(m==null)continue;float ox=(float)(k.x()*Genefall.CHUNK),oz=(float)(k.z()*Genefall.CHUNK);
                    if(!frustum.box(m.bounds,ox,0,oz))continue;glUniform3f(offset,ox,0,oz);m.draw();}
                glUniform3f(offset,0,0,0);living.draw();if(displayCreature()!=null)creature.draw();
                // Maritime-style minimal crosshair via scissor clear.
                glEnable(GL_SCISSOR_TEST);glClearColor(.92f,.97f,.89f,1);glScissor(w[0]/2-6,h[0]/2,13,1);glClear(GL_COLOR_BUFFER_BIT);
                glScissor(w[0]/2,h[0]/2-6,1,13);glClear(GL_COLOR_BUFFER_BIT);drawActivity(w[0],h[0]);drawHotbar(w[0]);glDisable(GL_SCISSOR_TEST);
                glfwSwapBuffers(window);
            }
            report("close",false,true,0);events.event("native-focus",true,false,0);
            status.accept("World closed. Explore Genefall to start a new session.");
        }finally{
            if(inventoryOpen)inventory.accept(null);
            for(var job:pending.values())job.cancel(true);terrainWorkers.shutdownNow();
            if(inhabitant!=null)inhabitant.close();if(trial!=null)trial.close();if(physics!=null)physics.close();
            if(context){for(GpuMesh m:meshes.values())m.close();if(living!=null)living.close();if(creature!=null)creature.close();if(program!=0)glDeleteProgram(program);GL.setCapabilities(null);}
            if(window!=0){org.lwjgl.glfw.Callbacks.glfwFreeCallbacks(window);glfwDestroyWindow(window);}
            glfwTerminate();glfwSetErrorCallback(null);errors.free();
        }
    }
    V aim(){return new V(Math.sin(yaw)*Math.cos(pitch),Math.sin(pitch),Math.cos(yaw)*Math.cos(pitch));}
    boolean key(int key){return !cursorFree&&down.contains(key);}
    void setCursor(boolean free){cursorFree=free;down.clear();jumpPress=false;mouseReady=false;glfwSetInputMode(window,GLFW_CURSOR,free?GLFW_CURSOR_NORMAL:GLFW_CURSOR_DISABLED);status.accept(free?"Cursor released. F1 to return to movement. See controls in the Genefall panel.":"Mouse captured.");}
    boolean collisionReady(double x,double z){
        for(double dx:new double[]{-2,0,2})for(double dz:new double[]{-2,0,2})if(!physics.ready(World.key(x+dx,z+dz)))return false;
        return true;
    }
    void recover(){
        if(safeEye==null)return;x=safeEye.x();y=safeEye.y();z=safeEye.z();physics.resetPlayer(safeEye);fly=false;jumpPress=false;report("recover",false,true,0);
    }
    void toggleFlight(){
        if(!fly){fly=true;jumpPress=false;report("fly",false,true,0);return;}
        // Return to the last physical location rather than teleport a capsule
        // into an arbitrary solid point selected while flying.
        V eye=physics.playerEye();
        if(!collisionReady(eye.x(),eye.z())){recover();return;}
        x=eye.x();y=eye.y();z=eye.z();fly=false;physics.resetPlayer(eye);report("fly",false,true,0);
    }
    void move(double dt,double now){
        double a=(key(GLFW_KEY_D)?1:0)-(key(GLFW_KEY_A)?1:0),b=(key(GLFW_KEY_W)?1:0)-(key(GLFW_KEY_S)?1:0);
        if(a!=0||b!=0)follow=false;
        boolean sprint=key(GLFW_KEY_LEFT_SHIFT);double speed=fly?(sprint?36:15):(sprint?8:4.5);
        V motion=Genefall.moveVector(yaw,a,b,speed);double dx=motion.x(),dz=motion.z();
        double vertical=(key(GLFW_KEY_SPACE)?1:0)-(key(GLFW_KEY_C)?1:0);
        if(fly){x+=dx*dt;z+=dz*dt;y+=vertical*speed*dt;physics.advance(dt,0,0,false,false,true,this::inhabitantBefore,this::inhabitantAfter);}
        else{
            boolean ready=collisionReady(x,z);if(!collisionReady(x+dx*.2,z+dz*.2)){dx=0;dz=0;}
            V eye=physics.advance(dt,dx,dz,jumpPress,ready,false,this::inhabitantBefore,this::inhabitantAfter);jumpPress=false;x=eye.x();y=eye.y();z=eye.z();
            if(y<Genefall.LOW-8||!Double.isFinite(y)){recover();return;}
            if(ready&&physics.grounded())safeEye=eye;
        }
        if((a!=0||b!=0||fly&&vertical!=0)&&now>=nextMove){nextMove=now+.5;report(sprint?"sprint":"move",false,true,0);}
    }
    Set<Key> spawnKeys(){
        Set<Key> keys=new LinkedHashSet<>();if(requestedSpawn==null)return keys;
        Key k=World.key(requestedSpawn.x,requestedSpawn.z);for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++)keys.add(new Key(k.x()+dx,k.z()+dz));return keys;
    }
    Key liveCenter;
    void stream(){
        Key k=World.key(x,z);V live=inhabitant==null?null:inhabitant.center();Key lk=live==null?null:World.key(live.x(),live.z());
        if(!k.equals(center)||!Objects.equals(lk,liveCenter)){center=k;liveCenter=lk;active.clear();
            for(int r=0;r<=2;r++)for(int dz=-r;dz<=r;dz++)for(int dx=-r;dx<=r;dx++)
                if(Math.max(Math.abs(dx),Math.abs(dz))==r)active.add(new Key(k.x()+dx,k.z()+dz));
            if(lk!=null)for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){Key q=new Key(lk.x()+dx,lk.z()+dz);if(!active.contains(q))active.add(q);}
            var it=meshes.entrySet().iterator();while(it.hasNext()){var e=it.next();if(!active.contains(e.getKey())){physics.removeTerrain(e.getKey());installedRevision.remove(e.getKey());e.getValue().close();it.remove();}}dirtyPlants=true;
        }
        Set<Key> wanted=new LinkedHashSet<>(active);wanted.addAll(spawnKeys());
        // Keep obsolete running jobs in the bounded set until cancellation completes;
        // interrupted mesh workers check their flag between columns.
        for(var e:pending.entrySet())if(!wanted.contains(e.getKey())||!Objects.equals(pendingRevision.get(e.getKey()),world.revision(e.getKey())))e.getValue().cancel(true);
        // Two bounded CPU-only jobs; no GL or Jolt calls on worker threads.
        // Obsolete jobs may complete, but are discarded rather than installed.
        var it=pending.entrySet().iterator();boolean installed=false;
        while(it.hasNext()&&!installed){
            var e=it.next();if(!e.getValue().isDone())continue;Key q=e.getKey();
            try{
                Prepared p=e.getValue().get();it.remove();pendingRevision.remove(q);
                if(!wanted.contains(q)||p.revision()!=world.revision(q))continue;
                world.accept(p.chunk());
                if(active.contains(q)&&!Objects.equals(installedRevision.get(q),p.revision())){
                    GpuMesh mesh=new GpuMesh();mesh.upload(p.packed(),GL_STATIC_DRAW);physics.removeTerrain(q);physics.terrain(p.chunk());GpuMesh old=meshes.put(q,mesh);if(old!=null)old.close();installedRevision.put(q,p.revision());dirtyPlants=true;installed=true;
                }
                report("chunk",true,true,p.ms());
            }catch(CancellationException ex){it.remove();pendingRevision.remove(q);}
            catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException("Terrain interrupted",ex);}
            catch(ExecutionException ex){report("chunk",true,false,0);throw new IllegalStateException("Terrain preparation failed",ex.getCause());}
        }
        // Prioritize the immediate collision neighborhood, then the pending specimen,
        // then the outer view radius.
        Set<Key> order=new LinkedHashSet<>();for(Key q:active)if(Math.abs(q.x()-k.x())<=1&&Math.abs(q.z()-k.z())<=1)order.add(q);
        if(lk!=null)for(Key q:active)if(Math.abs(q.x()-lk.x())<=1&&Math.abs(q.z()-lk.z())<=1)order.add(q);
        order.addAll(spawnKeys());order.addAll(active);
        for(Key q:order){
            if(pending.size()>=2)break;
            if(pending.containsKey(q)||Objects.equals(installedRevision.get(q),world.revision(q)))continue;
            Chunk cached=world.cached(q);if(cached!=null&&!active.contains(q))continue;
            World.TerrainSnapshot snapshot=cached==null?world.prepare(q):null;long revision=world.revision(q);
            pendingRevision.put(q,revision);
            pending.put(q,terrainWorkers.submit(()->{
                long start=System.nanoTime();Chunk chunk=cached!=null?cached:snapshot.mesh();
                var packed=Render06.pack(pack(chunk.faces(),q.x()*Genefall.CHUNK,q.z()*Genefall.CHUNK));
                return new Prepared(chunk,packed,(System.nanoTime()-start)/1_000_000,revision);
            }));
        }
    }
    void grow(byte[] bytes,float[] weights,boolean automatic){
        try{
            double bx=x,bz=z,best=Double.POSITIVE_INFINITY;V direction=aim();
            for(int i=0;i<24;i++){double a=i*2.399963,rad=9+i*.7,px=x+Math.cos(a)*rad,pz=z+Math.sin(a)*rad;
                if(Math.abs(px-world.river(pz))<16)continue;
                double y0=world.surface(px,pz),grade=Math.abs(world.surface(px+3,pz)-y0)+Math.abs(world.surface(px,pz+3)-y0);
                double cost=grade+Math.abs(y0-y)*.08;if(cost<best){best=cost;bx=px;bz=pz;}}
            if(!Double.isFinite(best))throw new IllegalStateException("No dry spawn nearby");
            requestedSpawn=new Spawn(bytes.clone(),bx,bz,direction,weights==null?null:weights.clone(),automatic,weights==null?"grow":"load");
            status.accept("Preparing terrain for the next creature…");
        }catch(RuntimeException ex){report(weights==null?"grow":"load",automatic,false,0);status.accept("Cannot grow creature: "+ex.getMessage());}
    }
    void finishSpawn(){
        Spawn request=requestedSpawn;if(request==null)return;
        ArrayList<Chunk> terrain=new ArrayList<>();
        for(Key q:spawnKeys()){Chunk c=world.cached(q);if(c==null)return;terrain.add(c);}
        requestedSpawn=null;
        try{
            GenefallTrial next=new GenefallTrial(world,request.bytes,request.x,request.z,terrain);
            if(trial!=null)trial.close();trial=next;V d=request.direction;
            trial.goal=trial.spawn.add(new V(d.x(),0,d.z()).unit().mul(20));
            if(request.weights!=null){trial.search.champion=request.weights.clone();trial.replay();}
            trialClock=0;nextCreature=0;
            report(request.action,request.automatic,true,0);
            status.accept("Creature ready. V follow · U pause · T train · Y replay.");
        }catch(RuntimeException ex){report(request.action,request.automatic,false,0);status.accept("Cannot grow creature: "+ex.getMessage());}
    }
    GenefallTrial displayCreature(){return inhabitant!=null?inhabitant:trial;}
    void inhabitantBefore(){if(inhabitant!=null)inhabitant.actuate();}
    void inhabitantAfter(){
        if(inhabitant==null)return;
        inhabitant.liveTick();V pos=inhabitant.center();
        if(!Double.isFinite(pos.x())||!Double.isFinite(pos.y())||!Double.isFinite(pos.z())||pos.y()<Genefall.LOW-8){
            inhabitant.close();inhabitant=null;nextCreature=0;
            report("inhabitant-recovery",true,false,0);status.accept("Inhabitant left the safe physical world. Its training specimen is retained.");
        }
    }
    void releaseCreature(){
        if(trial==null){status.accept("Grow a creature first.");report("release-creature",false,false,0);return;}
        // Deploy the champion near the player, onto real loaded terrain.
        V d=aim();V flat=new V(d.x(),0,d.z()).unit();double px=x+flat.x()*10,pz=z+flat.z()*10;
        if(!collisionReady(px,pz)||Math.abs(px-world.river(pz))<10){
            status.accept("Choose dry, loaded terrain ahead of you.");report("release-creature",false,false,0);return;
        }
        for(double dx:new double[]{-2,0,2})for(double dz:new double[]{-2,0,2}){
            Key k=World.key(px+dx,pz+dz);if(!Objects.equals(installedRevision.get(k),world.revision(k))){
                status.accept("Wait for your terrain edits to finish.");report("release-creature",false,false,0);return;
            }
        }
        if(inhabitant!=null){inhabitant.close();inhabitant=null;}
        try{
            inhabitant=new GenefallTrial(world,trial.genome,px,pz,List.of(),physics);
            System.arraycopy(trial.search.champion,0,inhabitant.policy.weights,0,inhabitant.policy.weights.length);
            inhabitant.training=false;inhabitant.goal=inhabitant.spawn.add(flat.mul(20));
            trial.paused=true;headless=false;follow=false;nextCreature=0;
            report("release-creature",false,true,0);openInventory(false);
            status.accept("Creature released into your world. J points it toward a new destination.");
        }catch(RuntimeException ex){inhabitant=null;report("release-creature",false,false,0);status.accept("Cannot release creature: "+ex.getMessage());}
    }
    void recallCreature(){
        if(inhabitant==null){report("recall-creature",false,false,0);return;}
        inhabitant.close();inhabitant=null;nextCreature=0;report("recall-creature",false,true,0);status.accept("Creature recalled; training specimen retained.");
    }
    void goal(){
        GenefallTrial c=displayCreature();if(c==null)return;V d=aim(),flat=new V(d.x(),0,d.z()).unit();
        if(c==inhabitant)c.goal=c.center().add(flat.mul(20));else c.setGoal(c.spawn.add(flat.mul(20)));
        report("goal",false,true,0);
    }
    void trainHere(){
        if(trial==null){status.accept("Grow a creature first.");report("train-here",false,false,0);return;}
        V d=aim(),flat=new V(d.x(),0,d.z()).unit();double px=x+flat.x()*10,pz=z+flat.z()*10;
        if(Math.abs(px-world.river(pz))<10){status.accept("Aim at dry terrain for the trial.");report("train-here",false,false,0);return;}
        requestedSpawn=new Spawn(trial.genome.clone(),px,pz,flat,trial.search.champion.clone(),false,"train-here");
        status.accept("Preparing a fresh trial ten metres ahead, including your terrain edits. Press Train when ready.");
    }
    void train(double dt){
        if(trial==null){singleStep=false;return;}if(trial.paused&&!singleStep){trialClock=0;return;}
        trialClock=Math.min(.25,trialClock+dt*speed);
        int steps=singleStep?1:Math.min(headless?16:8,(int)(trialClock/GenefallPhysics.DT));
        long start=System.nanoTime();
        for(int i=0;i<steps;i++){
            if(!singleStep)trialClock=Math.max(0,trialClock-GenefallPhysics.DT);
            if(trial.step()){boolean training=trial.training,valid=Double.isFinite(trial.score);trial.end();if(training)report("episode",true,valid,0);else break;}
            if(System.nanoTime()-start>9_000_000)break;
        }
        singleStep=false;
    }
    String trialInfo(){
        if(requestedSpawn!=null)return "Preparing creature terrain…";if(inhabitant!=null)return String.format(Locale.ROOT,"INHABITANT | %.2f m from release | J direct | E manage",inhabitant.progress);if(trial==null)return "E inventory / Creature Management";
        return String.format(Locale.ROOT,"%s %s | trial %d / %d accepted | %.2f m | best %.3f | %s",headless?"HEADLESS":speed+"x",trial.paused?"PAUSED":trial.training?"TRAIN":"REPLAY",trial.search.trials,trial.search.accepted,trial.progress,trial.search.best, "V follow B grow");
    }
    String inspector(){
        StringBuilder b=new StringBuilder("INSPECTOR\n").append(trialInfo()).append(String.format(Locale.ROOT,"\nFrame %.1f ms | chunks %d/%d | CPU jobs %d | mouse %.2fx\n",frameMs,meshes.size(),active.size(),pending.size(),sensitivity/.0025));b.append("Shovel: ").append(new int[]{1,8,32}[brushMode]).append(" | material ").append(selectedMaterial<0?"none":"Keflex "+selectedMaterial+" × "+world.amount(selectedMaterial)).append("\n");GenefallTrial trial=displayCreature();if(trial==null)return b.toString();b.append(inhabitant!=null?"\nLive inhabitant sensors\n":"\nSensors (normalized)\n");
        String[] names={"forward v","vertical v","lateral v","up X","up Y","up Z","angular X","angular Y","angular Z"};
        for(int i=0;i<trial.sensors.length;i++){String name=i<9?names[i]:i<9+2*(trial.ids.length-1)?"joint "+((i-9)/2+1)+((i-9)%2==0?" angle":" rate"):"stretch "+(i-9-2*(trial.ids.length-1)+1);
            b.append(String.format(Locale.ROOT,"%-16s %+.2f%n",name,trial.sensors[i]));}
        b.append("\nBrain regions (RMS activation)\n");
        for(int i=0;i<trial.policy.regions.size();i++){var region=trial.policy.regions.get(i);float[] a=trial.policy.activity[i];double rms=0;if(a!=null){for(float f:a)rms+=f*f;rms=Math.sqrt(rms/a.length);}
            b.append(String.format(Locale.ROOT,"R%d  %s ← %s%s  %.2f%n",i,region.activation(),region.parent()==-2?"all":region.parent()<0?"sensors+delay":"R"+region.parent(),region.extra()<0?"":" + R"+region.extra(),rms));}
        b.append("\nMuscle outputs\n");for(int i=0;i<trial.outputs.length;i++)b.append(String.format(Locale.ROOT,"M%02d %.2f%n",i+1,trial.outputs[i]));
        return b.toString();
    }
    // Inexpensive native activity bars; full labelled tensor summaries in the host inspector.
    void drawActivity(int w,int h){
        GenefallTrial trial=displayCreature();if(trial==null)return;int count=trial.policy.activity.length;
        for(int i=0;i<count;i++){float[] a=trial.policy.activity[i];double rms=0;if(a!=null){for(float f:a)rms+=f*f;rms=Math.sqrt(rms/a.length);}
            int yy=h-24-i*13;if(yy<0)break;glScissor(w-94,yy,80,8);glClearColor(.11f,.13f,.18f,1);glClear(GL_COLOR_BUFFER_BIT);
            glScissor(w-94,yy,(int)(80*Math.min(1,rms)),8);glClearColor(.60f,.42f,.86f,1);glClear(GL_COLOR_BUFFER_BIT);}
        for(int i=0;i<trial.outputs.length;i++){int xx=14+i*9;if(xx+6>w)break;glScissor(xx,14,6,42);glClearColor(.14f,.15f,.17f,1);glClear(GL_COLOR_BUFFER_BIT);
            glScissor(xx,14,6,(int)(42*trial.outputs[i]));glClearColor(.92f,.56f,.35f,1);glClear(GL_COLOR_BUFFER_BIT);}
    }
    Path championPath(){return Path.of(System.getProperty("user.home"),".genefall","champion.gfl");}
    void saveChampion(){
        if(trial==null)return;
        try{GenefallBrain.save(championPath(),trial.genome,trial.search.champion);report("save",false,true,0);status.accept("Champion saved locally.");}
        catch(java.io.IOException ex){report("save",false,false,0);status.accept("Champion save failed: "+ex.getMessage());}
    }
    void loadChampion(){
        try{var saved=GenefallBrain.load(championPath());var body=GenefallBrain.grow(saved.genome());int count=body.bones().size(),m=body.muscles().size();
            var check=new GenefallBrain.Policy(saved.genome(),9+2*(count-1)+m,m);if(check.weights.length!=saved.weights().length)throw new java.io.IOException("Champion anatomy mismatch");
            grow(saved.genome(),saved.weights(),false);
        }catch(java.io.IOException|RuntimeException ex){report("load",false,false,0);status.accept("Champion load failed: "+ex.getMessage());}
    }
    void openInventory(boolean open){
        if(inventoryOpen==open)return;
        inventoryOpen=open;setCursor(open);report("inventory",false,true,0);
        if(open){headless=false;publishInventory();}
        else{inventory.accept(null);glfwFocusWindow(window);}
    }
    void publishInventory(){inventory.accept(new InventoryView(world.seedInventory(),world.selected().id,world.stacks(),selectedMaterial,brushMode));}
    void drainCommands(){
        for(int i=0;i<16;i++){
            UiCommand c=commands.poll();if(c==null)return;if(!inventoryOpen)continue;
            switch(c.action()){
                case "resume"->openInventory(false);
                case "seed"->{for(int j=0;j<world.seeds.size();j++)if(world.seeds.get(j).id==c.value()){world.selected=j;report("select",false,true,0);break;}publishInventory();}
                case "management"->report("management",false,true,0);
                case "material"->{if(world.amount(c.value())>0){selectedMaterial=c.value();report("material",false,true,0);publishInventory();}}
                case "brush"->{brushMode=Math.floorMod(c.value(),3);report("brush",false,true,0);publishInventory();}
                case "grow"->{grow(world.selected().bytes(),null,false);openInventory(false);}
                case "follow"->{follow=!follow;report("follow",false,true,0);openInventory(false);}
                case "train"->{if(trial!=null){trial.train();trialClock=0;report("train",false,true,0);}}
                case "replay"->{if(trial!=null){trial.replay();trialClock=0;report("replay",false,true,0);}}
                case "trial-pause"->{if(trial!=null){trial.paused=!trial.paused;report("trial-pause",false,true,0);}}
                case "step"->{if(trial!=null&&trial.paused){singleStep=true;report("step",false,true,0);}}
                case "trial-reset"->{if(trial!=null){trial.reset();trialClock=0;report("trial-reset",false,true,0);}}
                case "speed"->{speed=c.value()==1?1:c.value()==4?4:16;headless=false;report("speed",false,true,0);}
                case "goal"->goal();
                case "release-creature"->releaseCreature();
                case "recall-creature"->recallCreature();
                case "train-here"->trainHere();
                case "save"->saveChampion();
                case "load"->loadChampion();
                default->{}
            }
        }
    }
    void shovel(boolean place){
        Set<Key> ready=new HashSet<>();for(Key k:active)if(Objects.equals(installedRevision.get(k),world.revision(k)))ready.add(k);
        ShovelResult result=world.shovel(new V(x,y,z),aim(),place,selectedMaterial,brushMode,ready);
        if(result.count()>0&&!place)selectedMaterial=result.gene();else if(place&&world.amount(selectedMaterial)==0)cycleMaterial(1);
        report(place?"deposit":"dig",false,result.count()>0,0);
        status.accept(result.count()>0?(place?"Deposited ":"Dug ")+result.count()+" terrain units of Keflex "+result.gene():place?"Select material and aim at clear ground within 12 m.":"Aim at solid ground within 12 m.");
    }
    void cycleMaterial(int delta){
        var ids=world.stacks().stream().map(Stock::gene).distinct().toList();if(ids.isEmpty()){selectedMaterial=-1;return;}
        int index=ids.indexOf(selectedMaterial);selectedMaterial=ids.get(Math.floorMod(index<0?0:index+delta,ids.size()));
        report("material",false,true,0);
    }
    void drawHotbar(int w){
        int size=28,start=w/2-5*size;if(start<0)return;
        glScissor(w/2-14,50,28,26);glClearColor(.68f,.54f,.30f,1);glClear(GL_COLOR_BUFFER_BIT);
        var stacks=world.stacks();int first=0;
        for(int i=0;i<stacks.size();i++)if(stacks.get(i).gene()==selectedMaterial){first=(i/10)*10;break;}
        for(int i=0;i<10;i++){
            int xx=start+i*size;glScissor(xx,20,size-2,26);glClearColor(.14f,.17f,.19f,1);glClear(GL_COLOR_BUFFER_BIT);
            if(first+i<stacks.size()){Stock s=stacks.get(first+i);double tint=world.pool.genes.get(s.gene()).trait(19);glScissor(xx+3,23,size-8,20);
                glClearColor((float)(.4+.4*tint),.44f,.3f,1);glClear(GL_COLOR_BUFFER_BIT);
                if(s.gene()==selectedMaterial){glScissor(xx,20,size-2,3);glClearColor(.95f,.81f,.48f,1);glClear(GL_COLOR_BUFFER_BIT);}
            }
        }
    }
    void plant(){
        V dir=aim();double gx=x+dir.x()*8,gz=z+dir.z()*8;
        for(double t=1;t<48;t+=1){V q=new V(x,y,z).add(dir.mul(t));if(world.density(q.x(),q.y(),q.z())>=0){gx=q.x();gz=q.z();break;}}
        boolean ok=world.plantSelected(gx,gz);dirtyPlants=true;report("plant",false,ok,0);
        status.accept(ok?"Seed planted. Watch it develop.":world.seedAmount(world.selected().id)==0?"Collect fruit for more planting seeds.":"Plant on dry, unoccupied ground.");
    }
    void harvest(boolean scatter){
        int n=world.harvest(x,z,scatter,active);dirtyPlants=true;report(scatter?"scatter":"harvest",false,n>0,0);
        status.accept(n==0?"No available new seeds nearby. Approach fallen fruit.":(scatter?"Dispersed / recovered ":"Collected ")+n+" seeds.");
    }
    static float[] pack(List<Face> faces,double ox,double oz){
        float[] out=new float[faces.size()*54];int i=0;
        for(Face f:faces){V n=f.b().sub(f.a()).cross(f.c().sub(f.a())).unit();int c=f.rgb();
            for(V v:new V[]{f.a(),f.b(),f.c()}){
                out[i++]=(float)(v.x()-ox);out[i++]=(float)v.y();out[i++]=(float)(v.z()-oz);
                out[i++]=(c>>16&255)/255f;out[i++]=(c>>8&255)/255f;out[i++]=(c&255)/255f;
                out[i++]=(float)n.x();out[i++]=(float)n.y();out[i++]=(float)n.z();
                out[i++]=.04f;out[i++]=.82f;out[i++]=0;out[i++]=0;out[i++]=0;
                out[i++]=0;out[i++]=1;out[i++]=0;out[i++]=0;
            }
        }return out;
    }
    static void prism(List<Face> out,V a,V b,double radius,int color){
        V dir=b.sub(a).unit();if(b.sub(a).length()<.001)return;
        V u=dir.cross(Math.abs(dir.y())>.9?new V(1,0,0):new V(0,1,0)).unit(),v=dir.cross(u).unit();
        for(int i=0;i<5;i++){double t=i*6.2831853/5,s=(i+1)*6.2831853/5;
            V p=u.mul(Math.cos(t)*radius).add(v.mul(Math.sin(t)*radius)),q=u.mul(Math.cos(s)*radius).add(v.mul(Math.sin(s)*radius));
            out.add(new Face(a.add(p),a.add(q),b.add(q.mul(.65)),color));out.add(new Face(a.add(p),b.add(q.mul(.65)),b.add(p.mul(.65)),color));}
    }
    static void gem(List<Face> out,V p,double r,int color){
        V top=p.add(new V(0,r,0)),bottom=p.add(new V(0,-r,0));
        V[] ring={p.add(new V(r,0,0)),p.add(new V(0,0,r)),p.add(new V(-r,0,0)),p.add(new V(0,0,-r))};
        for(int i=0;i<4;i++){out.add(new Face(top,ring[i],ring[(i+1)%4],color));out.add(new Face(bottom,ring[(i+1)%4],ring[i],color));}
    }
    void updateLiving(){
        ArrayList<Face> faces=new ArrayList<>();V live=inhabitant==null?null:inhabitant.center();
        for(Key k:active){var trees=world.forests.get(k);if(trees!=null)for(Tree t:trees){
            if(Math.hypot(t.x-x,t.z-z)>150&&(live==null||Math.hypot(t.x-live.x(),t.z-live.z())>100))continue;V root=new V(t.x,t.y,t.z);
            for(Branch b:t.branches){double g=t.growth(b);if(g<=0)continue;V a=root.add(b.a()),end=root.add(t.end(b));prism(faces,a,end,b.radius()*Math.sqrt(g),t.bark);if(b.leaf()){
                double s=t.leafSize*g;if(t.form==1)prism(faces,end,end.add(new V(0,-2*s,0)),s*.55,t.color);else if(t.form==3){gem(faces,end.add(new V(s*.7,0,0)),s,t.color);gem(faces,end.add(new V(-s*.7,0,0)),s,t.color);}else gem(faces,end,s,t.color);
            }}}
            var fruits=world.fruits.get(k);if(fruits!=null)for(Fruit f:fruits)gem(faces,new V(f.x,f.y,f.z),.62,f.color);
        }living.upload(pack(faces,0,0),GL_DYNAMIC_DRAW);
    }
}
