package maritime;

import java.io.*;
import java.util.*;

/** Persistent connections reference placed parts, never transient Jolt IDs.
 * Rigid edges describe membership in a compound body. Hinge edges describe
 * separate rigid bodies. Native constraints are recreated from these records. */
final class Connections05 {
    record Edge(long a,long b){
        Edge{if(a<=0||b<=0||a==b)throw new IllegalArgumentException("Invalid connection");if(a>b){long t=a;a=b;b=t;}}
    }
    // Anchors and axes are expressed in each endpoint part's local frame.
    record Hinge(long a,long b,MaritimeAge.V anchorA,MaritimeAge.V anchorB,
                 MaritimeAge.V axisA,MaritimeAge.V axisB,MaritimeAge.V normalA,MaritimeAge.V normalB,double target,boolean motor){
        Hinge(long a,long b,MaritimeAge.V anchorA,MaritimeAge.V anchorB,MaritimeAge.V axisA,MaritimeAge.V axisB,double target){
            this(a,b,anchorA,anchorB,axisA,axisB,perpendicular(axisA),perpendicular(axisB),target,true);
        }
        Hinge target(double value){return new Hinge(a,b,anchorA,anchorB,axisA,axisB,normalA,normalB,value,true);}
    }
    static MaritimeAge.V perpendicular(MaritimeAge.V axis){
        var n=Physics04.cross(axis,Math.abs(axis.x())<.8?Physics04.v(1,0,0):Physics04.v(0,1,0));
        return n.div(Physics04.length(n));
    }
    static boolean unit(MaritimeAge.V v){return Math.abs(Physics04.length(v)-1)<1e-6;}
    static final double LIMIT=Math.PI*5/6;
    boolean occupiedPin(long id){return hinges.values().stream().anyMatch(h->h.a==id);}
    void target(Edge e,double delta){
        var h=hinges.get(e);if(h!=null&&Double.isFinite(delta))hinges.put(e,h.target(Math.max(-LIMIT,Math.min(LIMIT,h.target+delta))));
    }
    final LinkedHashSet<Edge> rigid=new LinkedHashSet<>();
    final LinkedHashMap<Edge,Hinge> hinges=new LinkedHashMap<>();
    final Map<Long,Set<Long>> neighbors=new HashMap<>();
    void rigid(long a,long b){
        var e=new Edge(a,b);
        if(hinges.containsKey(e))throw new IllegalStateException("Connection already articulated");
        if(rigid.add(e)){
            neighbors.computeIfAbsent(a,k->new LinkedHashSet<>()).add(b);
            neighbors.computeIfAbsent(b,k->new LinkedHashSet<>()).add(a);
        }
    }
    boolean bonded(long a,long b){return a!=b&&a>0&&b>0&&neighbors.getOrDefault(a,Set.of()).contains(b);}
    void hinge(Hinge h,Map<Long,Physics04.Body> owners){
        var e=new Edge(h.a,h.b);
        if(owners.get(h.a)==null||owners.get(h.b)==null||owners.get(h.a)==owners.get(h.b)||rigid.contains(e))
            throw new IllegalArgumentException("Hinge requires distinct rigid bodies");
        if(!unit(h.axisA)||!unit(h.axisB)||!unit(h.normalA)||!unit(h.normalB)
            ||Math.abs(Physics04.dot(h.axisA,h.normalA))>1e-6||Math.abs(Physics04.dot(h.axisB,h.normalB))>1e-6
            ||!Double.isFinite(h.target)||Math.abs(h.target)>LIMIT+1e-6)
            throw new IllegalArgumentException("Invalid hinge axis or target");
        if(occupiedPin(h.a)||hinges.putIfAbsent(e,h)!=null)throw new IllegalArgumentException("Duplicate hinge or occupied pin");
    }
    void remove(long uid){
        var adjacent=neighbors.remove(uid);
        if(adjacent!=null)for(long other:adjacent){
            rigid.remove(new Edge(uid,other));
            var links=neighbors.get(other);if(links!=null){links.remove(uid);if(links.isEmpty())neighbors.remove(other);}
        }
        hinges.keySet().removeIf(e->e.a==uid||e.b==uid);
    }
    List<Physics04.Body> machine(Physics04.Body root,Map<Long,Physics04.Body> owners){
        if(hinges.isEmpty())return List.of(root);
        var adjacency=new HashMap<Physics04.Body,List<Physics04.Body>>();
        for(var h:hinges.values()){
            var a=owners.get(h.a);var b=owners.get(h.b);if(a==null||b==null||a==b)continue;
            adjacency.computeIfAbsent(a,k->new ArrayList<>()).add(b);
            adjacency.computeIfAbsent(b,k->new ArrayList<>()).add(a);
        }
        var seen=new LinkedHashSet<Physics04.Body>();var todo=new ArrayDeque<Physics04.Body>();seen.add(root);todo.add(root);
        while(!todo.isEmpty())for(var b:adjacency.getOrDefault(todo.remove(),List.of()))if(seen.add(b))todo.add(b);
        return new ArrayList<>(seen);
    }
    Set<Long> reachable(long start){
        var seen=new HashSet<Long>();var todo=new ArrayDeque<Long>();seen.add(start);todo.add(start);
        while(!todo.isEmpty())for(long other:neighbors.getOrDefault(todo.remove(),Set.of()))if(seen.add(other))todo.add(other);
        return seen;
    }
    // Old saves did not retain bonds. Reconstruct proximity edges once.
    // If a historical compound contains gaps, preserve its old membership
    // by linking disconnected islands with their nearest original parts.
    void migrate(Physics04.Body body){
        var parts=body.blocks;if(parts.size()<2)return;
        for(int i=0;i<parts.size();i++)for(int j=i+1;j<parts.size();j++){
            var a=parts.get(i);var b=parts.get(j);
            if(Physics04.closeBlocks(a,a.local(),a.orientation(),b,b.local(),b.orientation()))rigid(a.uid(),b.uid());
        }
        var connected=reachable(parts.get(0).uid());
        while(connected.size()<parts.size()){
            long a=0,b=0;double best=Double.POSITIVE_INFINITY;
            for(var p:parts)if(connected.contains(p.uid()))for(var q:parts)if(!connected.contains(q.uid())){
                var delta=Physics04.sub(p.local(),q.local());double d=Physics04.dot(delta,delta);
                if(d<best){best=d;a=p.uid();b=q.uid();}
            }
            rigid(a,b);connected.addAll(reachable(b));
        }
    }
    void write(DataOutputStream out)throws IOException{
        out.writeInt(rigid.size());for(var e:rigid){out.writeLong(e.a);out.writeLong(e.b);}
        out.writeInt(hinges.size());for(var h:hinges.values()){
            out.writeLong(h.a);out.writeLong(h.b);
            Physics04.writeV(out,h.anchorA);Physics04.writeV(out,h.anchorB);
            Physics04.writeV(out,h.axisA);Physics04.writeV(out,h.axisB);Physics04.writeV(out,h.normalA);Physics04.writeV(out,h.normalB);out.writeDouble(h.target);out.writeBoolean(h.motor);
        }
    }
    void read(DataInputStream in,Map<Long,Physics04.Body> owners,int version)throws IOException{
        int n=MaritimeAge.World.bounded(in.readInt(),10_000_000);
        try{
            for(int i=0;i<n;i++){
                long a=in.readLong(),b=in.readLong();
                if(owners.get(a)==null||owners.get(a)!=owners.get(b)||bonded(a,b))throw new IOException("Invalid rigid edge");
                rigid(a,b);
            }
            int m=MaritimeAge.World.bounded(in.readInt(),1_000_000);
            for(int i=0;i<m;i++){
                long a=in.readLong(),b=in.readLong();var aa=Physics04.readV(in);var ab=Physics04.readV(in);
                var xa=Physics04.readV(in);var xb=Physics04.readV(in);
                if(version>=0x4d415037)hinge(new Hinge(a,b,aa,ab,xa,xb,Physics04.readV(in),Physics04.readV(in),in.readDouble(),in.readBoolean()),owners);
                else hinge(new Hinge(a,b,aa,ab,xa,xb,in.readDouble()),owners);
            }
        }catch(IllegalArgumentException|IllegalStateException e){throw new IOException("Invalid connection graph",e);}
        // A saved rigid body must correspond to one connected rigid graph.
        var checked=new HashSet<Physics04.Body>();
        for(var body:owners.values())if(checked.add(body)){
            if(reachable(body.blocks.get(0).uid()).size()!=body.blocks.size())throw new IOException("Disconnected rigid body");
        }
        for(var h:hinges.values())if(owners.get(h.a).state!=owners.get(h.b).state)
            throw new IOException("Joint endpoints must share a machine state");
    }
}
