package genefallnative;

import capabilities.Genefall;
import capabilities.Genefall.*;
import toys.GenefallPlayground.Events;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import java.util.*;
import java.util.function.*;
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
    final ArrayDeque<Key> pending=new ArrayDeque<>();final Render06.Frustum frustum=new Render06.Frustum();
    final Set<Integer> down=new HashSet<>();
    long window;int program;GpuMesh living;GenefallPhysics physics;V safeEye;boolean jumpPress;
    int camera,eye,opacity,offset,rotation,textures;
    double x=85,y=50,z=-30,yaw=-.25,pitch=-.13,lastX,lastY;boolean mouseReady,fly=false,paused;
    double nextPlants,nextTitle,nextMove,nextLook;boolean dirtyPlants=true;Key center;
    GenefallNative(byte[] seed,BooleanSupplier stop,Consumer<String> status,Events events){world=new World(seed);this.stop=stop;this.status=status;this.events=events;}
    public static void run(byte[] seed,BooleanSupplier stop,Consumer<String> status,Events events){new GenefallNative(seed,stop,status,events).play();}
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
            living=new GpuMesh();glEnable(GL_DEPTH_TEST);glDisable(GL_CULL_FACE);
            try{GenefallPhysics.loadNative();}catch(java.io.IOException e){throw new IllegalStateException(e.getMessage(),e);}
            y=world.surface(x,z)+GenefallPhysics.EYE+2;safeEye=new V(x,y,z);physics=new GenefallPhysics(safeEye,true);
            world.plant(x+7,z+14,world.pool.root());
            var starter=world.forests.get(World.key(x+7,z+14));if(starter!=null&&!starter.isEmpty()){Tree t=starter.get(starter.size()-1);t.age=18;t.nextFruit=19;}
            glfwSetInputMode(window,GLFW_CURSOR,GLFW_CURSOR_DISABLED);
            glfwSetCursorPosCallback(window,(w,mx,my)->{if(mouseReady){if(glfwGetTime()>=nextLook&&(Math.abs(mx-lastX)+Math.abs(my-lastY)>0)){nextLook=glfwGetTime()+.5;report("look",false,true,0);}yaw+=(mx-lastX)*.0025;pitch=Math.max(-1.45,Math.min(1.45,pitch-(my-lastY)*.0025));}lastX=mx;lastY=my;mouseReady=true;});
            glfwSetWindowFocusCallback(window,(w,focused)->{events.event("native-focus",true,focused,0);if(!focused){down.clear();mouseReady=false;}});
            glfwSetKeyCallback(window,(w,key,scan,action,mods)->{
                if(action==GLFW_RELEASE){down.remove(key);return;}if(action!=GLFW_PRESS)return;down.add(key);
                switch(key){
                    case GLFW_KEY_ESCAPE->glfwSetWindowShouldClose(window,true);
                    case GLFW_KEY_F->plant();
                    case GLFW_KEY_H->harvest(false);
                    case GLFW_KEY_G->harvest(true);
                    case GLFW_KEY_Q->{world.selected--;report("select",false,true,0);}
                    case GLFW_KEY_E->{world.selected++;report("select",false,true,0);}
                    case GLFW_KEY_TAB->toggleFlight();
                    case GLFW_KEY_SPACE->{if(!fly){jumpPress=true;report("jump",false,true,0);}}
                    case GLFW_KEY_R->{recover();}
                    case GLFW_KEY_P->{paused=!paused;report("pause",false,true,0);}
                    default->{}
                }
            });
            events.event("native-focus",true,glfwGetWindowAttrib(window,GLFW_FOCUSED)==GLFW_TRUE,0);
            status.accept("World open. WASD · mouse look · Shift sprint · Space jump · Tab flight · R recover · F plant · H harvest · G scatter · Q/E seed · P pause · Esc close");
            Matrix4f matrix=new Matrix4f();float[] values=new float[16];int[] w={0},h={0};
            double last=glfwGetTime();
            while(!stop.getAsBoolean()&&!glfwWindowShouldClose(window)){
                glfwPollEvents();double now=glfwGetTime(),dt=Math.min(.075,Math.max(0,now-last));last=now;
                stream();move(dt,now);if(!paused){int fruit=world.tick(dt,active);if(fruit>0){report("fruit",true,true,0);dirtyPlants=true;}}
                if(dirtyPlants||now>=nextPlants){updateLiving();dirtyPlants=false;nextPlants=now+.22;}
                if(now>=nextTitle){nextTitle=now+.4;String s=String.format(Locale.ROOT,"Genefall | %d Keflexes | seed %d | %d fruit | %.2f seeds/fruit | %s | F plant H harvest G scatter",world.pool.genes.size(),world.selected().id,world.fruitCount,world.fruitCount==0?0:world.seedCount/(double)world.fruitCount,fly?"FLY":"WALK");glfwSetWindowTitle(window,s);}
                glfwGetFramebufferSize(window,w,h);if(w[0]<=0||h[0]<=0){glfwWaitEventsTimeout(.08);continue;}
                glViewport(0,0,w[0],h[0]);glClearColor(.62f,.72f,.72f,1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                V dir=aim();matrix.identity().perspective((float)Math.toRadians(72),(float)w[0]/h[0],.25f,290f)
                    .lookAt((float)x,(float)y,(float)z,(float)(x+dir.x()),(float)(y+dir.y()),(float)(z+dir.z()),0,1,0);
                matrix.get(values);frustum.set(values);
                glUseProgram(program);glUniformMatrix4fv(camera,false,values);glUniform3f(eye,(float)x,(float)y,(float)z);
                glUniform1f(opacity,1);glUniform4f(rotation,0,0,0,1);glUniform1i(textures,0);
                for(Key k:active){GpuMesh m=meshes.get(k);if(m==null)continue;float ox=(float)(k.x()*Genefall.CHUNK),oz=(float)(k.z()*Genefall.CHUNK);
                    if(!frustum.box(m.bounds,ox,0,oz))continue;glUniform3f(offset,ox,0,oz);m.draw();}
                glUniform3f(offset,0,0,0);living.draw();
                // Maritime-style minimal crosshair via scissor clear.
                glEnable(GL_SCISSOR_TEST);glClearColor(.92f,.97f,.89f,1);glScissor(w[0]/2-6,h[0]/2,13,1);glClear(GL_COLOR_BUFFER_BIT);
                glScissor(w[0]/2,h[0]/2-6,1,13);glClear(GL_COLOR_BUFFER_BIT);glDisable(GL_SCISSOR_TEST);
                glfwSwapBuffers(window);
            }
            report("close",false,true,0);events.event("native-focus",true,false,0);
            status.accept("World closed. Explore Genefall to start a new session.");
        }finally{
            if(physics!=null)physics.close();
            if(context){for(GpuMesh m:meshes.values())m.close();if(living!=null)living.close();if(program!=0)glDeleteProgram(program);GL.setCapabilities(null);}
            if(window!=0){org.lwjgl.glfw.Callbacks.glfwFreeCallbacks(window);glfwDestroyWindow(window);}
            glfwTerminate();glfwSetErrorCallback(null);errors.free();
        }
    }
    V aim(){return new V(Math.sin(yaw)*Math.cos(pitch),Math.sin(pitch),Math.cos(yaw)*Math.cos(pitch));}
    boolean key(int key){return down.contains(key);}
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
        boolean sprint=key(GLFW_KEY_LEFT_SHIFT);double speed=fly?(sprint?36:15):(sprint?8:4.5);
        double l=Math.max(1,Math.hypot(a,b)),dx=(Math.cos(yaw)*a+Math.sin(yaw)*b)*speed/l,dz=(-Math.sin(yaw)*a+Math.cos(yaw)*b)*speed/l;
        double vertical=(key(GLFW_KEY_SPACE)?1:0)-(key(GLFW_KEY_C)?1:0);
        if(fly){x+=dx*dt;z+=dz*dt;y+=vertical*speed*dt;}
        else{
            boolean ready=collisionReady(x,z);if(!collisionReady(x+dx*.2,z+dz*.2)){dx=0;dz=0;}
            V eye=physics.advance(dt,dx,dz,jumpPress,ready,false);jumpPress=false;x=eye.x();y=eye.y();z=eye.z();
            if(y<Genefall.LOW-8||!Double.isFinite(y)){recover();return;}
            if(ready&&physics.grounded())safeEye=eye;
        }
        if((a!=0||b!=0||fly&&vertical!=0)&&now>=nextMove){nextMove=now+.5;report(sprint?"sprint":"move",false,true,0);}
    }
    void stream(){
        Key k=World.key(x,z);
        if(!k.equals(center)){center=k;active.clear();pending.clear();
            for(int r=0;r<=2;r++)for(int dz=-r;dz<=r;dz++)for(int dx=-r;dx<=r;dx++){
                if(Math.max(Math.abs(dx),Math.abs(dz))!=r)continue;Key q=new Key(k.x()+dx,k.z()+dz);active.add(q);if(!meshes.containsKey(q))pending.add(q);}
            var it=meshes.entrySet().iterator();while(it.hasNext()){var e=it.next();if(!active.contains(e.getKey())){physics.removeTerrain(e.getKey());e.getValue().close();it.remove();}}dirtyPlants=true;
        }
        if(!pending.isEmpty()){Key q=pending.remove();long t=System.nanoTime();Chunk chunk=world.chunk(q);physics.terrain(chunk);
            GpuMesh mesh=new GpuMesh();mesh.upload(pack(chunk.faces(),q.x()*Genefall.CHUNK,q.z()*Genefall.CHUNK),GL_STATIC_DRAW);meshes.put(q,mesh);dirtyPlants=true;report("chunk",true,true,(System.nanoTime()-t)/1_000_000);}
    }
    void plant(){
        V dir=aim();double gx=x+dir.x()*8,gz=z+dir.z()*8;
        for(double t=1;t<48;t+=1){V q=new V(x,y,z).add(dir.mul(t));if(world.density(q.x(),q.y(),q.z())>=0){gx=q.x();gz=q.z();break;}}
        boolean ok=world.plant(gx,gz,world.selected());dirtyPlants=true;report("plant",false,ok,0);
        status.accept(ok?"Seed planted. Watch it develop.":"Plant on dry, unoccupied ground.");
    }
    void harvest(boolean scatter){
        int n=world.harvest(x,z,scatter,active);dirtyPlants=true;report(scatter?"scatter":"harvest",false,n>0,0);
        status.accept(n==0?"No available new seeds nearby. Approach fallen fruit.":(scatter?"Planted ":"Collected ")+n+" seeds.");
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
        ArrayList<Face> faces=new ArrayList<>();
        for(Key k:active){var trees=world.forests.get(k);if(trees!=null)for(Tree t:trees){
            if(Math.hypot(t.x-x,t.z-z)>150)continue;double g=t.growth();V root=new V(t.x,t.y,t.z);
            for(Branch b:t.branches){if(g<b.level()*.15)continue;V a=root.add(b.a().mul(g)),end=root.add(b.b().mul(g));prism(faces,a,end,b.radius()*g,0x79634c);if(b.leaf())gem(faces,end,1.05+g*1.25,t.color);}}
            var fruits=world.fruits.get(k);if(fruits!=null)for(Fruit f:fruits)gem(faces,new V(f.x,f.y,f.z),.62,0xf3b84f);
        }living.upload(pack(faces,0,0),GL_DYNAMIC_DRAW);
    }
}
