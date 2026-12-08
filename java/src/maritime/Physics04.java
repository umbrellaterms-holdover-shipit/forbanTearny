package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Prototype 4: independent frozen/held/dynamic assemblies.
 * Coordinates are global, so assemblies do not belong to a streamed region.
 * Jolt04 handles dynamics; this class owns the gameplay state and save format. */
final class Physics04 {
    static final double G=Scale06.cells(9.81), WATER=MaritimeAge.WATER*RhombicMesh.H, DENSITY=density();
    static double density(){double d=Double.parseDouble(System.getProperty("maritime.waterDensity",Double.toString(Mass06.DEFAULT_WATER_GRAMS_PER_CELL)));if(!Double.isFinite(d)||d<=0)throw new IllegalArgumentException("water density must be positive");return d;}
    static final int FROZEN=0, HELD=1, DYNAMIC=2;
    static final double BOND_RADIUS=1.6, SEAT_LIMIT=1.6;
    static final MaritimeAge.V ZERO=new MaritimeAge.V(0,0,0);
    static MaritimeAge.V v(double x,double y,double z){return new MaritimeAge.V(x,y,z);}
    static MaritimeAge.V sub(MaritimeAge.V a,MaritimeAge.V b){return RhombicMesh.subtract(a,b);}
    static MaritimeAge.V mul(MaritimeAge.V a,double s){return v(a.x()*s,a.y()*s,a.z()*s);}
    static double dot(MaritimeAge.V a,MaritimeAge.V b){return RhombicMesh.dot(a,b);}
    static double length(MaritimeAge.V a){return Math.sqrt(dot(a,a));}
    static MaritimeAge.V cross(MaritimeAge.V a,MaritimeAge.V b){return RhombicMesh.cross(a,b);}
    record Q(double x,double y,double z,double w){
        static final Q ID=new Q(0,0,0,1);
        Q mul(Q b){return new Q(w*b.x+x*b.w+y*b.z-z*b.y,w*b.y-x*b.z+y*b.w+z*b.x,
            w*b.z+x*b.y-y*b.x+z*b.w,w*b.w-x*b.x-y*b.y-z*b.z);}
        Q inv(){return new Q(-x,-y,-z,w);}
        Q unit(){double n=Math.sqrt(x*x+y*y+z*z+w*w);return n<1e-12?ID:new Q(x/n,y/n,z/n,w/n);}
        MaritimeAge.V turn(MaritimeAge.V p){var q=v(x,y,z);var t=mulV(cross(q,p),2);return p.add(mulV(t,w)).add(cross(q,t));}
        static MaritimeAge.V mulV(MaritimeAge.V a,double s){return Physics04.mul(a,s);}
        static Q rotation(MaritimeAge.V omega,double dt){double angle=length(omega)*dt;if(angle<1e-10)return ID;double f=Math.sin(angle/2)/length(omega);return new Q(omega.x()*f,omega.y()*f,omega.z()*f,Math.cos(angle/2));}
    }
    record Block(int material,MaritimeAge.V local,Q orientation,int component,Craft05.Part part,long uid){
        Block(int material,MaritimeAge.V local,Q orientation){this(material,local,orientation,0,null,0);}
        Block(int material,MaritimeAge.V local,Q orientation,int component,Craft05.Part part){this(material,local,orientation,component,part,0);}
        Block moved(MaritimeAge.V p,Q q){return new Block(material,p,q,component,part,uid);}
        Block identified(long id){return new Block(material,local,orientation,component,part,id);}
        boolean shaped(){return component!=0;}
        int surfaceMaterial(int role){return shaped()?Part05.material(part,role):material;}
        double radius(){return shaped()?Part05.radius(part):.72;}
        double mass(MaritimeAge.World w){return shaped()?part.mass(w):w.materials.get(material).genome.size;}
        double inertiaMass(MaritimeAge.World w){return shaped()?Part05.mass(part,w):Math.max(1,mass(w));}
    }
    static final class Body {
        final long id;final ArrayList<Block> blocks=new ArrayList<>();
        MaritimeAge.V pos,velocity=ZERO,angular=ZERO;
        Q rotation=Q.ID;int state=FROZEN,revision=0;boolean sleeping;
        Body(long id,MaritimeAge.V pos){this.id=id;this.pos=pos;}
        MaritimeAge.V point(MaritimeAge.V p){return pos.add(rotation.turn(p));}
        MaritimeAge.V center(Block b){return point(b.local);}
        Q orientation(Block b){return rotation.mul(b.orientation);}
        double radius(){double r=.72;for(var b:blocks)r=Math.max(r,length(b.local)+b.radius());return r;}
        double mass(MaritimeAge.World w){double m=0;for(var b:blocks)m+=b.mass(w);return m;}
        double weight(MaritimeAge.World w,Block b){return b.inertiaMass(w);}
        void recenter(MaritimeAge.World w){
            var mean=ZERO;double total=0;for(var b:blocks){double m=weight(w,b);mean=mean.add(mul(b.local,m));total+=m;}
            if(total==0)return;mean=mean.div(total);pos=point(mean);
            for(int i=0;i<blocks.size();i++){var b=blocks.get(i);blocks.set(i,b.moved(sub(b.local,mean),b.orientation));}
            revision++;
        }
        record Surface(List<MaritimeAge.Tri> triangles,IdentityHashMap<MaritimeAge.V,MaritimeAge.V> normals){}
        // A body can contain several rotated lattices from older wand builds.
        // Each compatible lattice shares the terrain Surface Nets algorithm.
        static final class Frame {
            static final MaritimeAge.V BASE=v(.5,RhombicMesh.H*.5,.5);
            final MaritimeAge.V origin;final Q orientation;
            final Map<Integer,MaritimeAge.V> centers=new LinkedHashMap<>();
            final Set<RhombicMesh.Site> occupied=new HashSet<>();
            Frame(Block block){origin=block.local;orientation=block.orientation;}
            boolean add(int index,Block block){
                if(Math.abs(orientation.inv().mul(block.orientation).w)<.999999999)return false;
                var p=orientation.inv().turn(sub(block.local,origin)).add(BASE);
                var site=RhombicMesh.Site.at(p);
                var exact=v(site.x()*.5,(site.y()+.5)*RhombicMesh.H,site.z()*.5);
                if(Math.floorMod(site.x()-1-site.y(),2)!=0||Math.floorMod(site.z()-1-site.y(),2)!=0||length(sub(exact,p))>1e-4)return false;
                if(!occupied.add(site))return false;
                centers.put(index,exact);return true;
            }
            MaritimeAge.V local(MaritimeAge.V p){return origin.add(orientation.turn(sub(p,BASE)));}
        }
        Surface surface(MaritimeAge.World w){
            var out=new ArrayList<MaritimeAge.Tri>();var normals=new IdentityHashMap<MaritimeAge.V,MaritimeAge.V>();
            var frames=new ArrayList<Frame>();
            for(int i=0;i<blocks.size();i++){
                Block block=blocks.get(i);if(block.shaped()){Part05.triangles(out,block.part,w,block.local,block.orientation,i);continue;}boolean added=false;
                for(Frame frame:frames)if(frame.add(i,block)){added=true;break;}
                if(!added){var frame=new Frame(block);frame.add(i,block);frames.add(frame);}
            }
            for(Frame frame:frames){
                var net=new RhombicMesh(frame.centers,i->w.materials.get(blocks.get(i).material));
                var transformed=new IdentityHashMap<MaritimeAge.V,MaritimeAge.V>();
                for(var t:net.triangles){
                    var a=transformed.computeIfAbsent(t.a(),frame::local);var b=transformed.computeIfAbsent(t.b(),frame::local);var c=transformed.computeIfAbsent(t.c(),frame::local);
                    out.add(new MaritimeAge.Tri(a,b,c,t.color(),t.pick()));
                }
                for(var e:net.normals.entrySet()){
                    var p=transformed.get(e.getKey());if(p!=null)normals.put(p,frame.orientation.turn(e.getValue()));
                }
            }
            return new Surface(out,normals);
        }
        List<MaritimeAge.Tri> mesh(MaritimeAge.World w){return surface(w).triangles();}
    }
    interface Ground {
        boolean occupied(MaritimeAge.V point);
        boolean ready(MaritimeAge.V point);
        default boolean readyBody(Body body){return ready(body.pos);}
        default boolean blocksSeat(MaritimeAge.V point){return !ready(point)||occupied(point);}
        default boolean blocksPart(MaritimeAge.V point){return blocksSeat(point);}
    }
    final MaritimeAge.World world;final Craft05 crafting;final LinkedHashMap<Long,Body> bodies=new LinkedHashMap<>();
    long nextId=1,nextPartId=1;Body held,selected;double holdDistance=Scale06.cells(4.);
    final Connections05 connections=new Connections05();
    final LinkedHashMap<Long,Part05.Pose> heldPoses=new LinkedHashMap<>();
    long selectedPart;
    Block identify(Block block){return block.uid>0?block:block.identified(nextPartId++);}
    Map<Long,Body> owners(){
        var out=new HashMap<Long,Body>();
        for(var b:bodies.values())for(var p:b.blocks)if(p.uid>0)out.put(p.uid,b);
        return out;
    }
    List<Body> machine(Body root){
        return connections.hinges.isEmpty()?List.of(root):connections.machine(root,owners());
    }
    Set<Long> readyBodies(Ground ground){
        var out=new HashSet<Long>();
        if(connections.hinges.isEmpty()){for(var b:bodies.values())if(b.state!=HELD&&ground.readyBody(b))out.add(b.id);return out;}
        var visited=new HashSet<Long>();var ownership=owners();
        for(var root:bodies.values())if(visited.add(root.id)){
            var group=connections.machine(root,ownership);boolean ready=true;
            for(var b:group){visited.add(b.id);if(b.state==HELD||!ground.readyBody(b))ready=false;}
            if(ready)for(var b:group)out.add(b.id);
        }
        return out;
    }
    Physics04(MaritimeAge.World world){this(world,new Craft05());}
    Physics04(MaritimeAge.World world,Craft05 crafting){this.world=world;this.crafting=crafting;}
    Body place(int material,MaritimeAge.V at,Q orientation,Ground terrain){
        if(material<=0||material>=world.materials.size())throw new IllegalArgumentException("Select material");
        if(!terrain.ready(at)||terrain.occupied(at)||collision(new Block(material,ZERO,Q.ID),at,orientation,null))throw new IllegalStateException("Space occupied");
        Body b=new Body(nextId++,at);b.rotation=orientation;b.blocks.add(identify(new Block(material,ZERO,Q.ID)));bodies.put(b.id,b);return b;
    }
    static final double CONTACT=.025;
    static List<MaritimeAge.V> rawVertices(){
        var out=new LinkedHashSet<MaritimeAge.V>();for(var face:RhombicMesh.FACES)Collections.addAll(out,face);return List.copyOf(out);
    }
    static final List<MaritimeAge.V> RAW_VERTICES=rawVertices();
    static boolean separatedRaw(Part05.OBB box,MaritimeAge.V center,Q rotation,MaritimeAge.V axis){
        double n=length(axis);if(n<1e-8)return false;axis=axis.div(n);
        double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        for(var v:RAW_VERTICES){double p=dot(rotation.turn(v),axis);min=Math.min(min,p);max=Math.max(max,p);}
        double d=dot(sub(box.center(),center),axis),r=box.support(axis);
        return d-r>=max-CONTACT||d+r<=min+CONTACT;
    }
    static boolean boxRaw(Part05.OBB box,MaritimeAge.V center,Q rotation){
        for(int i=0;i<3;i++)if(separatedRaw(box,center,rotation,box.axis(i)))return false;
        for(int f=0;f<12;f++)if(separatedRaw(box,center,rotation,rotation.turn(RhombicMesh.normal(f))))return false;
        // Edge cross axes complete the convex SAT for a box and rhombic cell.
        for(var face:RhombicMesh.FACES)for(int j=0;j<4;j++){
            var edge=rotation.turn(sub(face[(j+1)%4],face[j]));
            for(int i=0;i<3;i++)if(separatedRaw(box,center,rotation,cross(edge,box.axis(i))))return false;
        }
        return true;
    }
    static List<MaritimeAge.V> rawEdges(){
        var edges=new ArrayList<MaritimeAge.V>();
        for(var face:RhombicMesh.FACES)for(int i=0;i<4;i++){
            var d=sub(face[(i+1)%4],face[i]);d=d.div(length(d));boolean found=false;
            for(var old:edges)if(Math.abs(dot(old,d))>.999999){found=true;break;}
            if(!found)edges.add(d);
        }
        return List.copyOf(edges);
    }
    static final List<MaritimeAge.V> RAW_EDGES=rawEdges();
    static boolean separatesRawPair(MaritimeAge.V delta,Q a,Q b,MaritimeAge.V axis){
        double n=length(axis);if(n<1e-8)return false;axis=axis.div(n);
        double ra=0,rb=0;var la=a.inv().turn(axis);var lb=b.inv().turn(axis);
        for(var p:RAW_VERTICES){ra=Math.max(ra,Math.abs(dot(p,la)));rb=Math.max(rb,Math.abs(dot(p,lb)));}
        return Math.abs(dot(delta,axis))>=ra+rb-CONTACT;
    }
    static boolean rawOverlap(MaritimeAge.V a,Q aq,MaritimeAge.V b,Q bq){
        var delta=sub(b,a);
        // Same-oriented cells have a particularly cheap exact SAT.
        if(aligned(aq,bq)){
            var local=aq.inv().turn(delta);
            for(int i=0;i<12;i++)if(dot(local,RhombicMesh.normal(i))>=1-CONTACT)return false;
            return true;
        }
        for(int i=0;i<12;i++){
            if(separatesRawPair(delta,aq,bq,aq.turn(RhombicMesh.normal(i)))||
                separatesRawPair(delta,aq,bq,bq.turn(RhombicMesh.normal(i))))return false;
        }
        for(var e:RAW_EDGES)for(var f:RAW_EDGES)
            if(separatesRawPair(delta,aq,bq,cross(aq.turn(e),bq.turn(f))))return false;
        return true;
    }
    boolean overlap(MaritimeAge.V at,Body except){
        return collision(new Block(1,ZERO,Q.ID),at,Q.ID,except);
    }
    boolean collision(Block candidate,MaritimeAge.V at,Q q,Body except){
        return collisionExcept(candidate,at,q,except==null?Set.of():Set.of(except.id));
    }
    boolean collisionExcept(Block candidate,MaritimeAge.V at,Q q,Set<Long> except){
        for(var b:bodies.values())if(!except.contains(b.id)&&length(sub(b.pos,at))<b.radius()+candidate.radius()){
            for(var cell:b.blocks){
                var other=b.center(cell);var oq=b.orientation(cell);
                if(length(sub(other,at))>=candidate.radius()+cell.radius())continue;
                if(!candidate.shaped()&&!cell.shaped()){if(rawOverlap(at,q,other,oq))return true;continue;}
                if(candidate.shaped()){
                    for(var box:Part05.boxes(candidate.part)){
                        var placed=Part05.pose(box,at,q);
                        if(cell.shaped()){
                            for(var ob:Part05.boxes(cell.part))if(Part05.overlaps(placed,Part05.pose(ob,other,oq),CONTACT))return true;
                        }else if(boxRaw(placed,other,oq))return true;
                    }
                }else for(var box:Part05.boxes(cell.part))if(boxRaw(Part05.pose(box,other,oq),at,q))return true;
            }
        }
        return false;
    }
    boolean space(Block block,MaritimeAge.V at,Q q,Ground ground,Body except,boolean player){
        return spaceExcept(block,at,q,ground,except==null?Set.of():Set.of(except.id),player);
    }
    boolean spaceExcept(Block block,MaritimeAge.V at,Q q,Ground ground,Set<Long> except,boolean player){
        if(collisionExcept(block,at,q,except))return false;
        if(!block.shaped())return player?!ground.blocksSeat(at):ground.ready(at)&&!ground.occupied(at);
        for(var box:Part05.boxes(block.part))for(var sample:Part05.samples(Part05.pose(box,at,q))){
            if(player?ground.blocksPart(sample):!ground.ready(sample)||ground.occupied(sample))return false;
        }
        return true;
    }
    Block component(int id){
        if(id<=0||id>=crafting.parts.size())throw new IllegalArgumentException("Select manufactured component");
        var part=crafting.part(id);return new Block(Part05.material(part,0),ZERO,Q.ID,id,part);
    }
    Block part(Body body,long uid){
        for(var b:body.blocks)if(b.uid==uid)return b;
        throw new IllegalArgumentException("Placed part not found");
    }
    boolean isHinge(Block b){return b.shaped()&&b.part.recipe().equals("Hinge");}
    boolean canAttachPin(Body anchor,long uid){
        return anchor!=null&&anchor.state==FROZEN&&isHinge(part(anchor,uid))&&!connections.occupiedPin(uid);
    }
    // A rotating socket makes a separate body instead of a rigid merge.
    Body placeArticulated(int id,Part05.Pose pose,Ground ground,Body anchor,long uid,Part05.Socket socket){
        if(!socket.rotating()||!canAttachPin(anchor,uid))throw new IllegalStateException("Hinge pin already occupied or not frozen");
        var housing=part(anchor,uid);var aq=anchor.orientation(housing);
        var axis=socket.normal();var normal=aq.turn(v(1,0,0));
        var at=socket.point();var b=placeComponent(id,pose,ground,null,0);var rotor=b.blocks.get(0);
        var bq=b.orientation(rotor);
        connections.hinge(new Connections05.Hinge(uid,rotor.uid,
            aq.inv().turn(sub(at,anchor.center(housing))),bq.inv().turn(sub(at,b.center(rotor))),
            aq.inv().turn(axis),bq.inv().turn(axis),aq.inv().turn(normal),bq.inv().turn(normal),0,false),owners());
        return b;
    }
    Connections05.Edge leverJoint(Body body,long leverId){
        var lever=part(body,leverId);
        if(!lever.shaped()||!lever.part.recipe().equals("Lever"))return null;
        var ownership=owners();Connections05.Edge best=null;double distance=Double.POSITIVE_INFINITY;
        for(var e:connections.hinges.entrySet()){
            var h=e.getValue();
            if(ownership.get(h.b())!=body)continue;
            var rotor=part(body,h.b());double d=length(sub(body.center(lever),body.center(rotor)));
            if(d<distance){distance=d;best=e.getKey();}
        }
        return best;
    }
    boolean jointActive(Connections05.Edge edge){
        var h=connections.hinges.get(edge);if(h==null)return false;
        var ownership=owners();var a=ownership.get(h.a());var b=ownership.get(h.b());
        return a!=null&&b!=null&&a.state==DYNAMIC&&b.state==DYNAMIC;
    }
    boolean canPlaceComponent(int id,Part05.Pose pose,Ground ground){
        return space(component(id),pose.position(),pose.rotation(),ground,null,true);
    }
    Body placeComponent(int id,Part05.Pose pose,Ground ground,Body anchor){
        return placeComponent(id,pose,ground,anchor,anchor==null?0:closestPart(anchor,pose.position()));
    }
    long closestPart(Body body,MaritimeAge.V point){
        long best=0;double distance=Double.POSITIVE_INFINITY;
        for(var p:body.blocks){double d=length(sub(body.center(p),point));if(d<distance){best=p.uid;distance=d;}}
        return best;
    }
    Body placeComponent(int id,Part05.Pose pose,Ground ground,Body anchor,long anchorPart){
        Block block=component(id);
        if(anchor!=null&&anchor.state!=FROZEN)throw new IllegalStateException("Freeze the attachment assembly first");
        if(!space(block,pose.position(),pose.rotation(),ground,null,true))throw new IllegalStateException("Component placement obstructed");
        int owned=crafting.stock.getOrDefault(id,0);if(owned<1)throw new IllegalStateException("No component in stock");
        if(anchor!=null&&anchor.blocks.stream().noneMatch(p->p.uid==anchorPart))throw new IllegalStateException("Attachment target changed");
        block=identify(block);
        Body b;
        if(anchor==null){b=new Body(nextId++,pose.position());b.rotation=pose.rotation();b.blocks.add(block);bodies.put(b.id,b);}
        else{b=anchor;b.blocks.add(block.moved(b.rotation.inv().turn(sub(pose.position(),b.pos)),b.rotation.inv().mul(pose.rotation()).unit()));connections.rigid(anchorPart,block.uid);b.recenter(world);}
        if(owned==1)crafting.stock.remove(id);else crafting.stock.put(id,owned-1);
        return b;
    }
    Body deposit(int material,MaritimeAge.V at,Q rotation,Ground ground,Body anchor,long anchorPart){
        if(anchor==null||anchor.state!=FROZEN)throw new IllegalStateException("Freeze the construction before depositing");
        if(world.count(material)<1)throw new IllegalStateException("No material available");
        var target=part(anchor,anchorPart);var block=new Block(material,ZERO,Q.ID);
        if(!touching(target,anchor.center(target),anchor.orientation(target),block,at,rotation))
            throw new IllegalStateException("Deposit must touch a solid attachment face");
        if(!space(block,at,rotation,ground,null,true))throw new IllegalStateException("Deposit space obstructed");
        var placed=identify(block).moved(anchor.rotation.inv().turn(sub(at,anchor.pos)),anchor.rotation.inv().mul(rotation).unit());
        anchor.blocks.add(placed);connections.rigid(anchorPart,placed.uid);
        for(var p:anchor.blocks)if(p!=placed&&p.uid!=anchorPart&&touching(p,anchor.center(p),anchor.orientation(p),placed,at,rotation))connections.rigid(p.uid,placed.uid);
        anchor.recenter(world);world.give(material,-1);return anchor;
    }
    static boolean withinBondRadius(MaritimeAge.V a,MaritimeAge.V b){
        var d=sub(a,b);return dot(d,d)<=BOND_RADIUS*BOND_RADIUS+1e-9;
    }
    static List<Part05.Socket> sockets(Block p,MaritimeAge.V center,Q q){
        var out=new ArrayList<Part05.Socket>();
        if(p.shaped())for(var socket:Part05.sockets(p.part))out.add(new Part05.Socket(center.add(q.turn(socket.point())),q.turn(socket.normal())));
        else for(int f=0;f<12;f++){var n=q.turn(RhombicMesh.normal(f));out.add(new Part05.Socket(center.add(mul(n,.5)),n));}
        return out;
    }
    static boolean closeBlocks(Block a,MaritimeAge.V at,Q aq,Block b,MaritimeAge.V bt,Q bq){
        if(!a.shaped()&&!b.shaped())return withinBondRadius(at,bt);
        if(length(sub(at,bt))>a.radius()+b.radius()+.75)return false;
        for(var p:sockets(a,at,aq))for(var q:sockets(b,bt,bq))if(length(sub(p.point(),q.point()))<=.75)return true;
        return false;
    }
    boolean nearby(Body a,Body b){
        if(length(sub(a.pos,b.pos))>a.radius()+b.radius()+BOND_RADIUS)return false;
        for(var p:a.blocks)for(var q:b.blocks)if(closeBlocks(p,a.center(p),a.orientation(p),q,b.center(q),b.orientation(q)))return true;
        return false;
    }
    record Seat(MaritimeAge.V pos,Q rotation,double distance){}
    static boolean aligned(Q a,Q b){return Math.abs(a.inv().mul(b).w)>.999999999;}
    static boolean touching(Block a,MaritimeAge.V at,Q aq,Block b,MaritimeAge.V bt,Q bq){
        if(!a.shaped()&&!b.shaped()){
            if(!aligned(aq,bq))return false;
            var delta=aq.inv().turn(sub(bt,at));
            for(int f=0;f<12;f++)if(length(sub(delta,RhombicMesh.normal(f)))<1e-5)return true;
            return false;
        }
        for(var p:sockets(a,at,aq))for(var q:sockets(b,bt,bq))
            if(length(sub(p.point(),q.point()))<1e-5&&dot(p.normal(),q.normal())<-.99999)return true;
        return false;
    }
    boolean seatClear(Body b,MaritimeAge.V pos,Q rotation,Ground ground){
        for(var cell:b.blocks){
            var at=pos.add(rotation.turn(cell.local));var q=rotation.mul(cell.orientation);
            if(ground==null?collision(cell,at,q,b):!space(cell,at,q,ground,b,true))return false;
        }
        return true;
    }
    // The radius is a search range, not permission to bond through air.
    // Prefer minimal displacement; align a single raw cell to its target lattice.
    Seat findSeat(Body a,Body b,Ground ground){
        Seat best=null;
        for(var p:a.blocks)for(var q:b.blocks){
            var first=a.center(p);var second=b.center(q);
            if(!closeBlocks(p,first,a.orientation(p),q,second,b.orientation(q)))continue;
            Q frame=a.orientation(p),oldFrame=b.orientation(q);
            if(!p.shaped()&&!q.shaped()){
                if(!aligned(frame,oldFrame)&&b.blocks.size()>1)continue;
                Q rotation=aligned(frame,oldFrame)?b.rotation:frame.mul(q.orientation.inv()).unit();
                for(int f=0;f<12;f++){
                    var target=first.add(frame.turn(RhombicMesh.normal(f)));
                    var pos=sub(target,rotation.turn(q.local));double d=length(sub(target,second));
                    if(d>SEAT_LIMIT||best!=null&&d>=best.distance)continue;
                    if(seatClear(b,pos,rotation,ground))best=new Seat(pos,rotation,d);
                }
            }else{
                for(var ps:sockets(p,first,frame))for(var qs:sockets(q,second,oldFrame)){
                    if(dot(ps.normal(),qs.normal())>-.99999)continue;
                    var delta=sub(ps.point(),qs.point());double d=length(delta);
                    if(d>.75||best!=null&&d>=best.distance)continue;
                    var pos=b.pos.add(delta);
                    if(seatClear(b,pos,b.rotation,ground))best=new Seat(pos,b.rotation,d);
                }
            }
        }
        return best;
    }
    List<Connections05.Edge> contacts(Body a,Body b){
        var out=new ArrayList<Connections05.Edge>();
        for(var p:a.blocks)for(var q:b.blocks)
            if(touching(p,a.center(p),a.orientation(p),q,b.center(q),b.orientation(q)))out.add(new Connections05.Edge(p.uid,q.uid));
        return out;
    }
    void bind(Body a,Body b){bind(a,b,null);}
    void bind(Body a,Body b,Ground ground){
        if(a==b||a.state!=FROZEN||b.state!=FROZEN)throw new IllegalStateException("Freeze two separate assemblies first");
        if(!nearby(a,b))throw new IllegalStateException("Move assemblies within "+BOND_RADIUS+" cell widths (or .75 between component sockets)");
        if(machine(a).contains(b))throw new IllegalStateException("Cannot rigidly bond across an articulated connection");
        var edges=contacts(a,b);
        if(edges.isEmpty()){
            // Try either side, so selecting a small loose block first does not
            // force the entire larger construction to move or rotate.
            var seatB=machine(b).size()==1?findSeat(a,b,ground):null;
            var seatA=machine(a).size()==1?findSeat(b,a,ground):null;
            boolean moveA=seatA!=null&&(seatB==null||a.blocks.size()<b.blocks.size());
            var seat=moveA?seatA:seatB;var moving=moveA?a:b;
            if(seat==null)throw new IllegalStateException("No clear attachment face in reach; move or rotate one assembly");
            var pos=moving.pos;var rotation=moving.rotation;
            moving.pos=seat.pos;moving.rotation=seat.rotation;
            edges=contacts(a,b);
            if(edges.isEmpty()){moving.pos=pos;moving.rotation=rotation;throw new IllegalStateException("No valid contact after seating");}
        }
        for(var edge:edges)connections.rigid(edge.a(),edge.b());
        for(var p:b.blocks)a.blocks.add(p.moved(a.rotation.inv().turn(sub(b.center(p),a.pos)),a.rotation.inv().mul(b.orientation(p)).unit()));
        bodies.remove(b.id);a.recenter(world);selected=null;selectedPart=0;
    }
    void selectBond(Body b,Ground ground){selectBond(b,b.blocks.get(0).uid,ground);}
    void selectBond(Body b,long part,Ground ground){
        if(b.state!=FROZEN)throw new IllegalStateException("Freeze the assembly with the wand first");
        if(selected==null||selected==b||!bodies.containsKey(selected.id)||selected.state!=FROZEN){selected=b;selectedPart=part;return;}
        bind(selected,b,ground);
    }
    void grab(Body b){
        if(held!=null)throw new IllegalStateException("Release held assembly first");
        held=b;heldPoses.clear();
        for(var member:machine(b)){
            heldPoses.put(member.id,new Part05.Pose(member.pos,member.rotation));
            member.state=HELD;member.velocity=member.angular=ZERO;member.sleeping=false;
        }
        selected=null;selectedPart=0;
    }
    boolean clear(Body b,Ground g){return clear(b,g,Set.of(b.id));}
    boolean clear(Body b,Ground g,Set<Long> except){
        for(var p:b.blocks)if(!spaceExcept(p,b.center(p),b.orientation(p),g,except,false))return false;
        return true;
    }
    void release(boolean dynamic,Ground g){
        if(held==null)return;
        for(long id:heldPoses.keySet())if(!clear(bodies.get(id),g,heldPoses.keySet()))throw new IllegalStateException("Move held machine into clear space");
        for(long id:heldPoses.keySet()){
            var b=bodies.get(id);b.state=dynamic?DYNAMIC:FROZEN;b.velocity=b.angular=ZERO;b.sleeping=false;
        }
        held=null;heldPoses.clear();
    }
    void follow(MaritimeAge.V target){
        if(held==null)return;var delta=sub(target,held.pos);
        for(long id:heldPoses.keySet()){var b=bodies.get(id);b.pos=b.pos.add(delta);}
    }
    int remove(Body b,int index){if(b.blocks.get(index).shaped())throw new IllegalStateException("Use component recovery");return removeBlock(b,index).material;}
    int recoverComponent(Body b,int index){
        Block block=b.blocks.get(index);if(!block.shaped())throw new IllegalArgumentException("Not a manufactured component");
        int total=Math.addExact(crafting.stock.getOrDefault(block.component,0),1);removeBlock(b,index);crafting.stock.put(block.component,total);return block.component;
    }
    Block removeBlock(Body b,int index){
        if(b.state!=FROZEN)throw new IllegalStateException("Freeze before digging");
        Block removed=b.blocks.remove(index);connections.remove(removed.uid);
        if(b.blocks.isEmpty()){bodies.remove(b.id);if(selected==b){selected=null;selectedPart=0;}return removed;}
        // Follow explicit rigid edges, not accidental spatial proximity.
        var remaining=new LinkedHashMap<Long,Block>();for(var block:b.blocks)remaining.put(block.uid,block);b.blocks.clear();
        boolean first=true;var parts=new ArrayList<Body>();
        while(!remaining.isEmpty()){
            long root=remaining.keySet().iterator().next();
            var component=new ArrayList<Block>();component.add(remaining.remove(root));
            for(int i=0;i<component.size();i++){
                var p=component.get(i);for(long other:connections.neighbors.getOrDefault(p.uid,Set.of())){
                    var block=remaining.remove(other);if(block!=null)component.add(block);
                }
            }
            Body part;if(first){part=b;first=false;}else{part=new Body(nextId++,b.pos);part.rotation=b.rotation;bodies.put(part.id,part);}
            part.blocks.addAll(component);parts.add(part);
        }
        // Recenter only after every component has been copied in the old frame.
        for(var p:parts)p.recenter(world);
        selected=null;selectedPart=0;return removed;
    }
    void write(Path path,MaritimeAge.V eye,float yaw,float pitch)throws IOException{
        try(var o=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path)))){
            o.writeInt(0x4d415037);writeV(o,eye);o.writeFloat(yaw);o.writeFloat(pitch);o.writeLong(nextId);o.writeLong(nextPartId);o.writeInt(bodies.size());
            for(var b:bodies.values()){
                var saved=heldPoses.get(b.id);
                o.writeLong(b.id);o.writeInt(b.state==HELD?FROZEN:b.state);writeV(o,saved==null?b.pos:saved.position());writeQ(o,saved==null?b.rotation:saved.rotation());writeV(o,b.velocity);writeV(o,b.angular);
                o.writeInt(b.blocks.size());for(var p:b.blocks){o.writeInt(p.material);writeV(o,p.local);writeQ(o,p.orientation);o.writeInt(p.component);o.writeLong(p.uid);}
            }
            connections.write(o);
        }
    }
    record Camera(MaritimeAge.V eye,float yaw,float pitch){}
    void pruneMissing(){
        // Snapshot IDs are preserved until graph validation finishes. Then
        // remove vanished raw matter / affected components using the same
        // connected-component splitting as ordinary excavation.
        var lost=new ArrayList<Long>();
        for(var body:bodies.values())for(var block:body.blocks)
            if(block.shaped()?crafting.missing(block.component(),world):world.missing(block.material()))lost.add(block.uid());
        for(long uid:lost){
            var body=owners().get(uid);if(body==null)continue;
            // A source deletion can break a machine. Freeze affected bodies
            // rather than impart an artificial impulse during reconciliation.
            body.state=FROZEN;body.velocity=ZERO;body.angular=ZERO;
            for(int i=0;i<body.blocks.size();i++)if(body.blocks.get(i).uid()==uid){removeBlock(body,i);break;}
        }
        // Edited source sizes change centres of mass even without deletions.
        for(var body:bodies.values())body.recenter(world);
    }
    Camera read(Path path)throws IOException{
        if(!Files.isRegularFile(path))return null;
        try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))){
            int version=in.readInt();if(version!=0x4d415034&&version!=0x4d415035&&version!=0x4d415036&&version!=0x4d415037)throw new IOException("Invalid assembly snapshot");var camera=new Camera(readV(in),in.readFloat(),in.readFloat());nextId=in.readLong();if(version>=0x4d415036){nextPartId=in.readLong();if(nextPartId<=0||nextPartId==Long.MAX_VALUE)throw new IOException("Invalid next placed part ID");}int n=MaritimeAge.World.bounded(in.readInt(),1_000_000);
            var seen=new HashSet<Long>();
            for(int i=0;i<n;i++){long id=in.readLong();int state=in.readInt();if(id<1||state!=FROZEN&&state!=DYNAMIC)throw new IOException("Invalid body");
                var b=new Body(id,readV(in));b.state=state;b.rotation=readQ(in);b.velocity=readV(in);b.angular=readV(in);
                int k=MaritimeAge.World.positive(in.readInt(),1_000_000);for(int j=0;j<k;j++){
                    int m=MaritimeAge.World.positive(in.readInt(),world.materials.size()-1);var p=readV(in);var q=readQ(in);int component=version>=0x4d415035?in.readInt():0;
                    if(component<0||component>=crafting.parts.size())throw new IOException("Invalid placed component reference");
                    Block block;
                    if(component==0)block=new Block(m,p,q);else{block=component(component);if(block.material!=m)throw new IOException("Component material mismatch");block=block.moved(p,q);}
                    long uid=version>=0x4d415036?in.readLong():nextPartId++;
                    if(uid<=0||uid==Long.MAX_VALUE||!seen.add(uid))throw new IOException("Invalid placed part ID");
                    nextPartId=Math.max(nextPartId,uid+1);b.blocks.add(block.identified(uid));
                }
                if(bodies.put(id,b)!=null)throw new IOException("Duplicate body");nextId=Math.max(nextId,id+1);
            }
            if(version>=0x4d415036)connections.read(in,owners(),version);
            else for(var body:bodies.values())connections.migrate(body);
            if(in.read()!=-1)throw new IOException("Unexpected assembly snapshot data");
            pruneMissing();return camera;
        }
    }
    static void writeV(DataOutputStream o,MaritimeAge.V p)throws IOException{o.writeDouble(p.x());o.writeDouble(p.y());o.writeDouble(p.z());}
    static MaritimeAge.V readV(DataInputStream in)throws IOException{var p=v(in.readDouble(),in.readDouble(),in.readDouble());if(!Double.isFinite(length(p)))throw new IOException("Invalid vector");return p;}
    static void writeQ(DataOutputStream o,Q q)throws IOException{o.writeDouble(q.x);o.writeDouble(q.y);o.writeDouble(q.z);o.writeDouble(q.w);}
    static Q readQ(DataInputStream in)throws IOException{var q=new Q(in.readDouble(),in.readDouble(),in.readDouble(),in.readDouble());if(!Double.isFinite(q.x*q.x+q.y*q.y+q.z*q.z+q.w*q.w))throw new IOException("Invalid rotation");return q.unit();}
}
