import com.github.stephengold.joltjni.*;
import com.github.stephengold.joltjni.enumerate.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Jolt JNI 8.0.0. Gameplay owns material identities, bonds and saved poses;
 * Jolt owns contact detection, mass/inertia, motion, sleeping and character collision. */
final class Jolt04 implements AutoCloseable {
    static final int MOVING=0,STATIC=1;
    static final float DT=1f/60;
    static final double EYE=Scale06.EYE,CELL_VOLUME=Math.sqrt(.5);
    static final String VERSION="8.0.0";
    static boolean nativeLoaded;
    static synchronized void loadNative()throws IOException{
        if(nativeLoaded)return;
        String os=System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch=System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        if(!arch.equals("amd64")&&!arch.equals("x86_64"))throw new IOException("Jolt04 requires x64 natives");
        String platform=os.contains("win")?"windows":os.contains("linux")?"linux":null;
        if(platform==null)throw new IOException("Jolt04 currently supports Windows/Linux x64");
        String file=System.mapLibraryName("joltjni");
        String resource="/"+platform+"/x86-64/com/github/stephengold/"+file;
        Path dir=Files.createDirectories(Build03.DATA.resolve("native").resolve("jolt-"+VERSION+"-"+platform));
        // Extract from the locally installed native JAR, never from the network.
        try(var in=Jolt04.class.getResourceAsStream(resource)){
            if(in==null)throw new IOException("Missing Jolt JNI "+VERSION+" ReleaseSp native JAR in lib/ ("+resource+")");
            Path dst=dir.resolve(file);
            if(!Files.isRegularFile(dst)){
                Path tmp=Files.createTempFile(dir,"jolt-",".tmp");
                try{Files.copy(in,tmp,StandardCopyOption.REPLACE_EXISTING);Build03.atomic(tmp,dst);}finally{Files.deleteIfExists(tmp);}
            }
            System.load(dst.toAbsolutePath().toString());
        }
        JoltPhysicsObject.startCleaner();Jolt.registerDefaultAllocator();
        Jolt.installDefaultTraceCallback();Jolt.installDefaultAssertCallback();
        if(!Jolt.newFactory())throw new IllegalStateException("Jolt factory already exists");
        Jolt.registerTypes();nativeLoaded=true;
    }
    static Vec3 v(MaritimeAge.V p){return new Vec3(p.x(),p.y(),p.z());}
    static RVec3 r(MaritimeAge.V p){return new RVec3(p.x(),p.y(),p.z());}
    static Quat q(Physics04.Q p){return new Quat((float)p.x(),(float)p.y(),(float)p.z(),(float)p.w());}
    static MaritimeAge.V from(Vec3 p){return Physics04.v(p.getX(),p.getY(),p.getZ());}
    static MaritimeAge.V from(RVec3 p){return Physics04.v(p.get(0),p.get(1),p.get(2));}
    static Physics04.Q from(Quat p){return new Physics04.Q(p.getX(),p.getY(),p.getZ(),p.getW()).unit();}
    static ShapeRefC shape(ShapeSettings s){
        try(ShapeResult result=s.create()){
            if(!result.isValid())throw new IllegalStateException("Jolt shape: "+result.getError());
            return result.get();
        }
    }

    final Physics04 model;
    final Atmosphere05 atmosphere=new Atmosphere05();
    double windTime;
    Atmosphere05.Wind windAt(MaritimeAge.V p){return atmosphere.wind(p.x(),p.z(),windTime);}
    final ObjectLayerPairFilterTable pairs=new ObjectLayerPairFilterTable(2);
    final BroadPhaseLayerInterfaceTable layers=new BroadPhaseLayerInterfaceTable(2,2);
    final ObjectVsBroadPhaseLayerFilterTable broad;
    final PhysicsSystem system=new PhysicsSystem();
    final TempAllocatorMalloc allocator=new TempAllocatorMalloc();
    final JobSystemThreadPool jobs=new JobSystemThreadPool(Jolt.cMaxPhysicsJobs,Jolt.cMaxPhysicsBarriers,
        Math.max(1,Math.min(3,Runtime.getRuntime().availableProcessors()-1)));
    final BroadPhaseLayerFilter bpFilter=new BroadPhaseLayerFilter();
    final ObjectLayerFilter objectFilter=new ObjectLayerFilter();
    final BodyFilter bodyFilter=new BodyFilter();
    final ShapeFilter shapeFilter=new ShapeFilter();
    final ExtendedUpdateSettings walk=new ExtendedUpdateSettings();
    final CharacterVirtual character;
    final BodyInterface bi;
    final Map<Long,Integer> terrain=new HashMap<>();
    final Map<Long,Live> live=new HashMap<>();
    record FlowGeometry(int revision,List<Fluid05.Patch> patches,double mass){}
    final Map<Long,FlowGeometry> flowGeometry=new HashMap<>();
    final Map<Integer,Physics04.Body> reverse=new HashMap<>();
    final Map<Integer,ShapeRefC> materials=new HashMap<>(),components=new HashMap<>();
    record Live(int id,int revision,int state){}
    record JointLive(HingeConstraint constraint,int bodyA,int bodyB,double target,boolean motor){}
    final Map<Connections05.Edge,JointLive> joints=new LinkedHashMap<>();
    double accumulator;
    boolean wasFlying,jumpWasDown,jumpQueued;
    Jolt04(Physics04 model,MaritimeAge.V eye){
        if(!nativeLoaded)throw new IllegalStateException("Load Jolt before constructing the simulation");
        this.model=model;
        pairs.enableCollision(MOVING,MOVING);pairs.enableCollision(MOVING,STATIC);
        layers.mapObjectToBroadPhaseLayer(MOVING,0);layers.mapObjectToBroadPhaseLayer(STATIC,1);
        broad=new ObjectVsBroadPhaseLayerFilterTable(layers,2,pairs,2);
        system.init(16384,0,65536,32768,layers,broad,pairs);system.setGravity(0,-(float)Physics04.G,0);
        bi=system.getBodyInterface();
        // The capsule is 1.78 high, and its origin is at its feet.
        try(var capsule=new CapsuleShape(Scale06.cells(.65f),Scale06.cells(.24f));
            var translated=new RotatedTranslatedShapeSettings(new Vec3(0,Scale06.cells(.89f),0),new Quat(0,0,0,1),capsule);
            var capsuleRef=shape(translated);var settings=new CharacterVirtualSettings()){
            settings.setShape(capsuleRef);settings.setMaxSlopeAngle((float)Math.toRadians(50));
            settings.setCharacterPadding(Scale06.cells(.025f));settings.setMass(70f);settings.setMaxStrength(Scale06.cells(700f));
            settings.setSupportingVolume(new Plane(0,1,0,Scale06.cells(-.30f)));
            character=new CharacterVirtual(settings,r(eye.add(Physics04.v(0,-EYE,0))),new Quat(0,0,0,1),0,system);
        }
        walk.setWalkStairsStepUp(new Vec3(0,Scale06.cells(.48f),0));walk.setStickToFloorStepDown(new Vec3(0,Scale06.cells(-.48f),0));
    }
    static long key(int region,int chunk){return ((long)region<<32)|(chunk&0xffffffffL);}
    void destroy(int id){bi.removeBody(id);bi.destroyBody(id);}
    void removeTerrain(int region){
        for(long k:new ArrayList<>(terrain.keySet()))if((int)(k>>>32)==region)destroy(terrain.remove(k));
    }
    void terrain(int region,int chunk,List<MaritimeAge.Tri> triangles,MaritimeAge.V offset){
        terrain(region,chunk,MeshPrep06.collision(triangles),offset);
    }
    void terrain(int region,int chunk,FloatBuffer points,MaritimeAge.V offset){
        long key=key(region,chunk);Integer old=terrain.get(key);
        if(points==null||!points.hasRemaining()){if(old!=null){destroy(old);terrain.remove(key);}return;}
        try(var settings=new MeshShapeSettings(points)){
            settings.sanitize();
            try(var ref=shape(settings);var body=new BodyCreationSettings(ref,r(offset),new Quat(0,0,0,1),EMotionType.Static,STATIC)){
                body.setFriction(.7f);int id=bi.createAndAddBody(body,EActivation.DontActivate);
                if(id==Jolt.cInvalidBodyId)throw new IllegalStateException("Jolt body limit reached");
                if(old!=null)destroy(old);terrain.put(key,id);
            }
        }
    }
    ShapeRefC materialShape(int id){
        return materials.computeIfAbsent(id,k->{
            var corners=new LinkedHashSet<MaritimeAge.V>();for(var face:RhombicMesh.FACES)Collections.addAll(corners,face);
            Vec3[] points=corners.stream().map(Jolt04::v).toArray(Vec3[]::new);
            try(var settings=new ConvexHullShapeSettings(points,.015f)){
                // Convert genome grams to kilograms. A zero
                // byte genome uses only a small inertial floor, not an arbitrary heavy block.
                double mass=Mass06.kilograms(Math.max(1,model.world.materials.get(k).genome.size));
                settings.setDensity((float)(mass/CELL_VOLUME));return shape(settings);
            }
        });
    }
    ShapeRefC boxShape(Craft05.Part part,Part05.Box box){
        double mass=Mass06.kilograms(Part05.inertialBoxMass(part,box,model.world));
        float radius=(float)Math.min(.015,Math.min(box.half().x(),Math.min(box.half().y(),box.half().z()))*.25);
        try(var settings=new BoxShapeSettings(v(box.half()),radius)){
            settings.setDensity((float)(mass/box.volume()));return shape(settings);
        }
    }
    ShapeRefC blockShape(Physics04.Block block){
        if(!block.shaped())return materialShape(block.material());
        return components.computeIfAbsent(block.component(),id->{
            var part=block.part();var boxes=Part05.boxes(part);
            if(boxes.size()==1&&boxes.get(0).center().equals(Physics04.ZERO))return boxShape(part,boxes.get(0));
            var children=new ArrayList<ShapeRefC>();
            try(var settings=new StaticCompoundShapeSettings()){
                for(var box:boxes){var child=boxShape(part,box);children.add(child);
                    settings.addShape(v(box.center()),new Quat(0,0,0,1),child);
                }
                return shape(settings);
            }finally{for(var child:children)child.close();}
        });
    }
    ShapeRefC assemblyShape(Physics04.Body body){
        if(body.blocks.size()==1){
            var b=body.blocks.get(0);
            try(var settings=new RotatedTranslatedShapeSettings(v(b.local()),q(b.orientation()),blockShape(b))){return shape(settings);}
        }
        try(var settings=new StaticCompoundShapeSettings()){
            for(var b:body.blocks)settings.addShape(v(b.local()),q(b.orientation()),blockShape(b));
            return shape(settings);
        }
    }
    void removeJoint(Connections05.Edge key){
        var joint=joints.remove(key);if(joint!=null){system.removeConstraint(joint.constraint());joint.constraint().close();}
    }
    void remove(long id){
        flowGeometry.remove(id);
        var old=live.remove(id);if(old!=null){
            for(var key:new ArrayList<>(joints.keySet())){
                var j=joints.get(key);if(j.bodyA()==old.id()||j.bodyB()==old.id())removeJoint(key);
            }
            reverse.remove(old.id());destroy(old.id());
        }
    }
    HingeConstraint createJoint(Connections05.Hinge h,Physics04.Body a,Physics04.Body b,Live la,Live lb){
        var pa=model.part(a,h.a());var pb=model.part(b,h.b());
        var qa=a.orientation(pa);var qb=b.orientation(pb);
        var aa=a.center(pa).add(qa.turn(h.anchorA()));var ab=b.center(pb).add(qb.turn(h.anchorB()));
        // Jolt's LocalToBodyCom coordinates are relative to the actual shape COM,
        // not the game's body origin (especially for nonuniform composite parts).
        var comA=from(bi.getCenterOfMassPosition(la.id()));var comB=from(bi.getCenterOfMassPosition(lb.id()));
        var ra=a.rotation.inv();var rb=b.rotation.inv();
        try(var settings=new HingeConstraintSettings()){
            settings.setSpace(EConstraintSpace.LocalToBodyCom);
            settings.setPoint1(r(ra.turn(Physics04.sub(aa,comA))));
            settings.setPoint2(r(rb.turn(Physics04.sub(ab,comB))));
            settings.setHingeAxis1(v(ra.turn(qa.turn(h.axisA()))));settings.setHingeAxis2(v(rb.turn(qb.turn(h.axisB()))));
            settings.setNormalAxis1(v(ra.turn(qa.turn(h.normalA()))));settings.setNormalAxis2(v(rb.turn(qb.turn(h.normalB()))));
            settings.setLimitsMin((float)-Connections05.LIMIT);settings.setLimitsMax((float)Connections05.LIMIT);
            double massA=0,massB=0;for(var p:a.blocks)massA+=Mass06.kilograms(p.inertiaMass(model.world));
            for(var p:b.blocks)massB+=Mass06.kilograms(p.inertiaMass(model.world));
            float torque=(float)Math.min(1e7,Math.max(.002,20*Math.min(massA,massB)));
            settings.getMotorSettings().setTorqueLimit(torque);
            settings.getMotorSettings().getSpringSettings().setFrequency(2.5f).setDamping(1f);
            HingeConstraint hinge;
            // All native topology changes run on the game thread outside update().
            // The no-lock interface avoids taking two potentially identical mutexes.
            try(var lockA=new BodyLockWrite(system.getBodyLockInterfaceNoLock(),la.id());
                var lockB=new BodyLockWrite(system.getBodyLockInterfaceNoLock(),lb.id())){
                if(!lockA.succeeded()||!lockB.succeeded())throw new IllegalStateException("Joint body disappeared");
                hinge=(HingeConstraint)settings.create(lockA.getBody(),lockB.getBody());
            }
            hinge.setMotorState(h.motor()?EMotorState.Position:EMotorState.Off);
            hinge.setTargetAngle((float)h.target());
            system.addConstraint(hinge);
            return hinge;
        }
    }
    void syncJoints(){
        if(model.connections.hinges.isEmpty()){
            for(var key:new ArrayList<>(joints.keySet()))removeJoint(key);return;
        }
        var owners=model.owners();
        for(var key:new ArrayList<>(joints.keySet())){
            var h=model.connections.hinges.get(key);var j=joints.get(key);
            var a=h==null?null:owners.get(h.a());var b=h==null?null:owners.get(h.b());
            var la=a==null?null:live.get(a.id);var lb=b==null?null:live.get(b.id);
            if(la==null||lb==null||a.state!=Physics04.DYNAMIC||b.state!=Physics04.DYNAMIC||la.id()!=j.bodyA()||lb.id()!=j.bodyB())removeJoint(key);
        }
        for(var e:model.connections.hinges.entrySet()){
            var key=e.getKey();var h=e.getValue();var a=owners.get(h.a());var b=owners.get(h.b());
            if(a==null||b==null||a.state!=Physics04.DYNAMIC||b.state!=Physics04.DYNAMIC)continue;
            var la=live.get(a.id);var lb=live.get(b.id);if(la==null||lb==null)continue;
            var j=joints.get(key);
            if(j==null){var c=createJoint(h,a,b,la,lb);joints.put(key,new JointLive(c,la.id(),lb.id(),h.target(),h.motor()));}
            else if(j.target()!=h.target()||j.motor()!=h.motor()){
                j.constraint().setMotorState(h.motor()?EMotorState.Position:EMotorState.Off);
                j.constraint().setTargetAngle((float)h.target());
                bi.activateBody(la.id());bi.activateBody(lb.id());
                joints.put(key,new JointLive(j.constraint(),la.id(),lb.id(),h.target(),h.motor()));
            }
        }
    }
    double hingeAngle(Connections05.Edge edge){
        var j=joints.get(edge);return j==null?Double.NaN:j.constraint().getCurrentAngle();
    }
    void sync(Physics04.Ground ground){
        var ready=model.readyBodies(ground);
        for(long id:new ArrayList<>(live.keySet()))if(!model.bodies.containsKey(id))remove(id);
        for(var b:model.bodies.values()){
            // Held objects are a noncolliding placement preview; distant bodies
            // keep their saved state until their terrain returns to memory.
            if(!ready.contains(b.id)){remove(b.id);continue;}
            var old=live.get(b.id);
            if(old!=null&&old.revision()==b.revision&&old.state()==b.state)continue;
            remove(b.id);
            boolean dynamic=b.state==Physics04.DYNAMIC;
            try(var ref=assemblyShape(b);var settings=new BodyCreationSettings(ref,r(b.pos),q(b.rotation),
                dynamic?EMotionType.Dynamic:EMotionType.Static,dynamic?MOVING:STATIC)){
                settings.setFriction(.65f);settings.setRestitution(.06f);
                if(dynamic){settings.setAllowSleeping(true).setMotionQuality(EMotionQuality.LinearCast)
                    .setLinearDamping(.08f).setAngularDamping(.15f);}
                int id=bi.createAndAddBody(settings,dynamic?EActivation.Activate:EActivation.DontActivate);
                if(id==Jolt.cInvalidBodyId)throw new IllegalStateException("Jolt body limit reached");
                live.put(b.id,new Live(id,b.revision,b.state));reverse.put(id,b);
                if(dynamic)bi.setLinearAndAngularVelocity(id,v(b.velocity),v(b.angular));
            }
        }
        syncJoints();
    }
    record Displacement(MaritimeAge.V point,double wet,double volume){}
    List<Displacement> displacement(Physics04.Body b){
        var out=new ArrayList<Displacement>();
        for(var cell:b.blocks){
            var at=b.center(cell);
            if(!cell.shaped()){
                double fraction=Math.max(0,Math.min(1,Physics04.WATER-at.y()+.5));
                out.add(new Displacement(at,fraction,1));continue;
            }
            var q=b.orientation(cell);
            for(var box:Part05.boxes(cell.part())){
                var placed=Part05.pose(box,at,q);
                double vertical=placed.support(Physics04.v(0,1,0));
                double fraction=Math.max(0,Math.min(1,(Physics04.WATER-placed.center().y()+vertical)/(2*vertical)));
                double volume=box.volume()/CELL_VOLUME;
                out.add(new Displacement(placed.center(),fraction*volume,volume));
            }
        }return out;
    }
    FlowGeometry flowGeometry(Physics04.Body body){
        var cached=flowGeometry.get(body.id);
        if(cached!=null&&cached.revision()==body.revision)return cached;
        double mass=0;for(var cell:body.blocks)mass+=Mass06.kilograms(cell.inertiaMass(model.world));
        var geometry=new FlowGeometry(body.revision,Fluid05.geometry(body),mass);
        flowGeometry.put(body.id,geometry);return geometry;
    }
    // Air and water partition the same displacement samples for buoyancy.
    // Pressure and skin resistance now act on cached exposed physical faces.
    void fluidForces(Physics04.Body b,Live nativeBody){
        int id=nativeBody.id();
        var geometry=flowGeometry(b);double mass=geometry.mass();
        var samples=displacement(b);
        double displaced=0;
        for(var sample:samples)displaced+=Mass06.displacedKg(sample.wet,Physics04.DENSITY)+Mass06.displacedKg(sample.volume-sample.wet,atmosphere.density(sample.point.y()-Physics04.WATER));
        if(displaced>0){
            double scale=Math.min(1,mass*(Physics04.G+Scale06.cells(40.))/(Physics04.G*displaced));
            for(var sample:samples){
                var p=sample.point;
                double airMass=Mass06.displacedKg(sample.volume-sample.wet,atmosphere.density(p.y()-Physics04.WATER));
                double lift=Physics04.G*(Mass06.displacedKg(sample.wet,Physics04.DENSITY)+airMass)*scale;
                if(lift>0)bi.addForce(id,0,(float)lift,0,p.x(),p.y(),p.z());
            }
        }
        var com=from(bi.getCenterOfMassPosition(id));
        var linear=from(bi.getLinearVelocity(id));var angular=from(bi.getAngularVelocity(id));
        var loads=Fluid05.loads(geometry.patches(),b.pos,b.rotation,com,linear,angular,
            atmosphere,Physics04.WATER,Physics04.DENSITY,windTime,mass,DT);
        // Aggregate the force/torque wrench once per body rather than
        // crossing the JNI boundary separately for every exposed patch.
        var force=Physics04.ZERO;var torque=Physics04.ZERO;
        for(var load:loads){
            force=force.add(load.force());
            torque=torque.add(Physics04.cross(Physics04.sub(load.point(),com),load.force()));
        }
        if(Physics04.dot(force,force)>0)bi.addForce(id,(float)force.x(),(float)force.y(),(float)force.z());
        if(Physics04.dot(torque,torque)>0)bi.addTorque(id,(float)torque.x(),(float)torque.y(),(float)torque.z());
    }
    void readBodies(){
        for(var entry:live.entrySet()){
            var b=model.bodies.get(entry.getKey());if(b==null||b.state!=Physics04.DYNAMIC)continue;
            int id=entry.getValue().id();b.pos=from(bi.getPosition(id));b.rotation=from(bi.getRotation(id));b.velocity=from(bi.getLinearVelocity(id));b.angular=from(bi.getAngularVelocity(id));b.sleeping=!bi.isActive(id);
        }
    }
    record Input(double x,double z,boolean jump,boolean descend,boolean paddle,double paddleX,double paddleZ){}
    MaritimeAge.V advance(double dt,MaritimeAge.V eye,boolean flying,Input input,Physics04.Ground ground){
        sync(ground);
        if(flying||wasFlying){
            character.setPosition(r(eye.add(Physics04.v(0,-EYE,0))));character.setLinearVelocity(0,0,0);
        }
        wasFlying=flying;
        if(input.jump&&!jumpWasDown)jumpQueued=true;
        jumpWasDown=input.jump;
        if(flying)jumpQueued=false;
        accumulator+=Math.min(.1,Math.max(0,dt));
        while(accumulator>=DT){
            windTime+=DT;
            for(var e:live.entrySet()){
                var b=model.bodies.get(e.getKey());if(b!=null&&b.state==Physics04.DYNAMIC)fluidForces(b,e.getValue());
            }
            if(!flying&&input.paddle){
                var support=reverse.get(character.getGroundBodyId());
                if(support!=null&&support.state==Physics04.DYNAMIC){
                    var nativeBody=live.get(support.id);
                    double mass=0;for(var cell:support.blocks)mass+=Mass06.kilograms(cell.inertiaMass(model.world));
                    bi.addForce(nativeBody.id(),(float)(input.paddleX*mass*Scale06.cells(3.)),0,(float)(input.paddleZ*mass*Scale06.cells(3.)));
                }
            }
            int err=system.update(DT,1,allocator,jobs);
            if(err!=0)throw new IllegalStateException("Jolt physics update failed, flags="+err);
            readBodies();
            if(!flying&&ground.ready(eye)){
                character.updateGroundVelocity();
                var velocity=character.getLinearVelocity();var feet=from(character.getPosition());
                boolean supported=character.getGroundState()==EGroundState.OnGround;
                var gv=supported?character.getGroundVelocity():new Vec3(0,0,0);
                boolean swimming=feet.y()+EYE<Physics04.WATER+EYE*.8;
                double vy=supported?gv.getY():velocity.getY();
                if(swimming&&!supported){
                    double target=Physics04.WATER-EYE*.45;
                    vy+=(Math.max(Scale06.cells(-4.),Math.min(Scale06.cells(4.),(target-feet.y())*3))-vy)*DT*4;
                    if(input.jump)vy=Scale06.cells(2.2);if(input.descend)vy=Scale06.cells(-2.2);
                }else{
                    if(supported&&jumpQueued)vy=Scale06.cells(4.6)+Math.max(0,gv.getY());
                    else vy=Math.max(Scale06.cells(-24.),vy-Physics04.G*DT);
                }
                jumpQueued=false;
                character.setLinearVelocity((float)(input.x+gv.getX()),(float)vy,(float)(input.z+gv.getZ()));
                var gravity=new Vec3(0,-Physics04.G,0);
                character.extendedUpdate(DT,gravity,walk,bpFilter,objectFilter,bodyFilter,shapeFilter,allocator);
                eye=from(character.getPosition()).add(Physics04.v(0,EYE,0));
            }
            accumulator-=DT;
        }
        return flying?eye:from(character.getPosition()).add(Physics04.v(0,EYE,0));
    }
    public void close(){
        character.close();for(var key:new ArrayList<>(joints.keySet()))removeJoint(key);
        for(long id:new ArrayList<>(live.keySet()))remove(id);
        for(int id:terrain.values())destroy(id);terrain.clear();
        for(var ref:materials.values())ref.close();materials.clear();for(var ref:components.values())ref.close();components.clear();
        walk.close();shapeFilter.close();bodyFilter.close();objectFilter.close();bpFilter.close();
        jobs.close();allocator.close();system.close();broad.close();layers.close();pairs.close();
        // Native types remain registered for the lifetime of this JVM; the
        // cleaner may still own refcounted wrapper objects.
    }
}
