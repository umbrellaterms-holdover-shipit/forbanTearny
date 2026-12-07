package genefallnative;

import capabilities.Genefall;
import capabilities.Genefall.Chunk;
import capabilities.Genefall.Key;
import capabilities.Genefall.V;
import capabilities.Genefall.Face;
import com.github.stephengold.joltjni.*;
import com.github.stephengold.joltjni.enumerate.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Extracted and adapted from Maritime Age Jolt04, habitation f851862d.
 * All ownership and native updates are confined to the game thread. Metres. */
final class GenefallPhysics implements AutoCloseable {
    static final int MOVING=0,STATIC=1;
    static final float DT=1f/60;
    static final double EYE=1.65;
    static final String VERSION="8.0.0";
    static boolean nativeLoaded;
    static synchronized void loadNative()throws IOException{
        if(nativeLoaded)return;
        String os=System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch=System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        if(!arch.equals("amd64")&&!arch.equals("x86_64"))throw new IOException("Genefall requires x64 natives");
        String platform=os.contains("win")?"windows":os.contains("linux")?"linux":null;
        if(platform==null)throw new IOException("Genefall currently supports Windows/Linux x64");
        String file=System.mapLibraryName("joltjni");
        String resource="/"+platform+"/x86-64/com/github/stephengold/"+file;
        Path dir=Files.createDirectories(Path.of(System.getProperty("user.home"),".genefall","native").resolve("jolt-"+VERSION+"-"+platform));
        // Extract from the locally installed native JAR, never from the network.
        try(var in=GenefallPhysics.class.getResourceAsStream(resource)){
            if(in==null)throw new IOException("Missing Jolt JNI "+VERSION+" ReleaseSp native JAR in lib/ ("+resource+")");
            Path dst=dir.resolve(file);
            if(!Files.isRegularFile(dst)){
                Path tmp=Files.createTempFile(dir,"jolt-",".tmp");
                try{Files.copy(in,tmp,StandardCopyOption.REPLACE_EXISTING);Files.move(tmp,dst,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(tmp);}
            }
            System.load(dst.toAbsolutePath().toString());
        }
        JoltPhysicsObject.startCleaner();Jolt.registerDefaultAllocator();
        Jolt.installDefaultTraceCallback();Jolt.installDefaultAssertCallback();
        if(!Jolt.newFactory())throw new IllegalStateException("Jolt factory already exists");
        Jolt.registerTypes();nativeLoaded=true;
    }

    static Vec3 v(V p){return new Vec3(p.x(),p.y(),p.z());}
    static RVec3 r(V p){return new RVec3(p.x(),p.y(),p.z());}
    static V from(Vec3 p){return new V(p.getX(),p.getY(),p.getZ());}
    static V from(RVec3 p){return new V(p.get(0),p.get(1),p.get(2));}
    static ShapeRefC shape(ShapeSettings s){
        try(ShapeResult result=s.create()){
            if(!result.isValid())throw new IllegalStateException("Jolt shape: "+result.getError());
            return result.get();
        }
    }
    final ObjectLayerPairFilterTable pairs=new ObjectLayerPairFilterTable(2);
    final BroadPhaseLayerInterfaceTable layers=new BroadPhaseLayerInterfaceTable(2,2);
    final ObjectVsBroadPhaseLayerFilterTable broad;
    final PhysicsSystem system=new PhysicsSystem();
    final TempAllocatorMalloc allocator=new TempAllocatorMalloc();
    final JobSystemThreadPool jobs;
    final BroadPhaseLayerFilter bpFilter=new BroadPhaseLayerFilter();
    final ObjectLayerFilter objectFilter=new ObjectLayerFilter();
    final BodyFilter bodyFilter=new BodyFilter();
    final ShapeFilter shapeFilter=new ShapeFilter();
    final ExtendedUpdateSettings walk=new ExtendedUpdateSettings();
    final CharacterVirtual character;
    final BodyInterface bi;
    final Map<Key,Integer> terrain=new HashMap<>();
    final ArrayList<Integer> bodies=new ArrayList<>();
    final ArrayList<HingeConstraint> hinges=new ArrayList<>();
    double accumulator;boolean jumpQueued;
    GenefallPhysics(V eye,boolean player){
        if(!nativeLoaded)throw new IllegalStateException("Load Jolt first");
        jobs=new JobSystemThreadPool(Jolt.cMaxPhysicsJobs,Jolt.cMaxPhysicsBarriers,player?2:1);
        // Adjacent creature shapes are small and separated at rest. Self contact is
        // disabled in this first articulated trial to avoid fighting joint limits.
        pairs.enableCollision(MOVING,STATIC);
        layers.mapObjectToBroadPhaseLayer(MOVING,0);layers.mapObjectToBroadPhaseLayer(STATIC,1);
        broad=new ObjectVsBroadPhaseLayerFilterTable(layers,2,pairs,2);
        system.init(4096,0,16384,8192,layers,broad,pairs);system.setGravity(0,-9.81f,0);
        bi=system.getBodyInterface();
        if(player){
            try(var capsule=new CapsuleShape(.65f,.24f);
                var translated=new RotatedTranslatedShapeSettings(new Vec3(0,.89f,0),new Quat(0,0,0,1),capsule);
                var capsuleRef=shape(translated);var settings=new CharacterVirtualSettings()){
                settings.setShape(capsuleRef);settings.setMaxSlopeAngle((float)Math.toRadians(50));
                settings.setCharacterPadding(.025f);settings.setMass(70f);settings.setMaxStrength(700f);
                settings.setSupportingVolume(new Plane(0,1,0,-.30f));
                character=new CharacterVirtual(settings,r(eye.sub(new V(0,EYE,0))),new Quat(0,0,0,1),0,system);
            }
            walk.setWalkStairsStepUp(new Vec3(0,.48f,0));walk.setStickToFloorStepDown(new Vec3(0,-.48f,0));
        }else character=null;
    }
    void destroy(int id){bi.removeBody(id);bi.destroyBody(id);}
    boolean ready(Key k){return terrain.containsKey(k);}
    void removeTerrain(Key k){Integer id=terrain.remove(k);if(id!=null&&id!=Jolt.cInvalidBodyId)destroy(id);}
    void terrain(Chunk c){
        if(ready(c.key()))return;
        var faces=c.faces().stream().filter(f->f.rgb()!=0x427d8e).toList();
        if(faces.isEmpty()){terrain.put(c.key(),Jolt.cInvalidBodyId);return;}
        double ox=c.key().x()*Genefall.CHUNK,oz=c.key().z()*Genefall.CHUNK;
        FloatBuffer points=ByteBuffer.allocateDirect(faces.size()*36).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for(Face f:faces)for(V p:new V[]{f.a(),f.b(),f.c()})points.put((float)(p.x()-ox)).put((float)p.y()).put((float)(p.z()-oz));
        points.flip();
        try(var settings=new MeshShapeSettings(points)){
            settings.sanitize();
            try(var ref=shape(settings);var body=new BodyCreationSettings(ref,r(new V(ox,0,oz)),new Quat(0,0,0,1),EMotionType.Static,STATIC)){
                body.setFriction(.8f);int id=bi.createAndAddBody(body,EActivation.DontActivate);
                if(id==Jolt.cInvalidBodyId)throw new IllegalStateException("Jolt terrain body limit");
                terrain.put(c.key(),id);
            }
        }
    }
    void resetPlayer(V eye){
        character.setPosition(r(eye.sub(new V(0,EYE,0))));character.setLinearVelocity(0,0,0);accumulator=0;jumpQueued=false;
    }
    V playerEye(){return from(character.getPosition()).add(new V(0,EYE,0));}
    boolean grounded(){return character.getGroundState()==EGroundState.OnGround;}
    boolean jump(double dx,double dz,boolean jump){
        character.updateGroundVelocity();boolean supported=grounded();
        var gv=supported?character.getGroundVelocity():new Vec3(0,0,0);
        double vy=supported?gv.getY():character.getLinearVelocity().getY();
        boolean fired=supported&&jump;
        if(fired)vy=4.6+Math.max(0,gv.getY());else vy=Math.max(-24,vy-9.81*DT);
        character.setLinearVelocity((float)(dx+gv.getX()),(float)vy,(float)(dz+gv.getZ()));
        character.extendedUpdate(DT,new Vec3(0,-9.81f,0),walk,bpFilter,objectFilter,bodyFilter,shapeFilter,allocator);
        return fired;
    }
    void tick(){int err=system.update(DT,1,allocator,jobs);if(err!=0)throw new IllegalStateException("Jolt update flags="+err);}
    V advance(double dt,double dx,double dz,boolean press,boolean ready,boolean flying){
        return advance(dt,dx,dz,press,ready,flying,()->{},()->{});
    }
    V advance(double dt,double dx,double dz,boolean press,boolean ready,boolean flying,Runnable before,Runnable after){
        if(flying)jumpQueued=false;else if(press)jumpQueued=true;
        accumulator+=Math.min(.075,Math.max(0,dt));
        while(accumulator>=DT){
            before.run();tick();after.run();
            if(!flying&&ready){jump(dx,dz,jumpQueued);jumpQueued=false;}else jumpQueued=false;
            accumulator-=DT;
        }
        return playerEye();
    }
    int bone(V pos,V half,double density){
        try(var settings=new BoxShapeSettings(v(half),(float)Math.min(.025,Math.min(half.x(),Math.min(half.y(),half.z()))*.25))){
            settings.setDensity((float)density);
            try(var ref=shape(settings);var body=new BodyCreationSettings(ref,r(pos),new Quat(0,0,0,1),EMotionType.Dynamic,MOVING)){
                body.setFriction(.85f);body.setRestitution(.02f);
                body.setAllowSleeping(false).setMotionQuality(EMotionQuality.LinearCast).setLinearDamping(.08f).setAngularDamping(.15f);
                int id=bi.createAndAddBody(body,EActivation.Activate);if(id==Jolt.cInvalidBodyId)throw new IllegalStateException("Jolt bone limit");
                bodies.add(id);return id;
            }
        }
    }
    HingeConstraint hinge(int a,int b,V localA,V localB,V axis,V normal,double limit){
        try(var settings=new HingeConstraintSettings()){
            settings.setSpace(EConstraintSpace.LocalToBodyCom);
            settings.setPoint1(r(localA));settings.setPoint2(r(localB));
            settings.setHingeAxis1(v(axis));settings.setHingeAxis2(v(axis));
            settings.setNormalAxis1(v(normal));settings.setNormalAxis2(v(normal));
            settings.setLimitsMin((float)-limit);settings.setLimitsMax((float)limit);
            HingeConstraint joint;
            try(var la=new BodyLockWrite(system.getBodyLockInterfaceNoLock(),a);var lb=new BodyLockWrite(system.getBodyLockInterfaceNoLock(),b)){
                if(!la.succeeded()||!lb.succeeded())throw new IllegalStateException("Missing bone");
                joint=(HingeConstraint)settings.create(la.getBody(),lb.getBody());
            }
            joint.setMotorState(EMotorState.Off);system.addConstraint(joint);hinges.add(joint);return joint;
        }
    }
    V pos(int id){return from(bi.getCenterOfMassPosition(id));}
    V velocity(int id){return from(bi.getLinearVelocity(id));}
    V angular(int id){return from(bi.getAngularVelocity(id));}
    V rotate(int id,V p){
        var q=bi.getRotation(id);V u=new V(q.getX(),q.getY(),q.getZ());
        V t=u.cross(p).mul(2);return p.add(t.mul(q.getW())).add(u.cross(t));
    }
    V anchor(int id,V local){return pos(id).add(rotate(id,local));}
    V anchorVelocity(int id,V point){return velocity(id).add(angular(id).cross(point.sub(pos(id))));}
    void force(int id,V point,V force){
        V torque=point.sub(pos(id)).cross(force);
        bi.addForce(id,(float)force.x(),(float)force.y(),(float)force.z());
        bi.addTorque(id,(float)torque.x(),(float)torque.y(),(float)torque.z());
    }
    void clearBones(){
        for(var joint:hinges){system.removeConstraint(joint);joint.close();}hinges.clear();
        for(int id:bodies)destroy(id);bodies.clear();
    }
    public void close(){
        if(character!=null)character.close();clearBones();
        for(Key k:new ArrayList<>(terrain.keySet()))removeTerrain(k);
        walk.close();shapeFilter.close();bodyFilter.close();objectFilter.close();bpFilter.close();
        jobs.close();allocator.close();system.close();broad.close();layers.close();pairs.close();
    }
}
