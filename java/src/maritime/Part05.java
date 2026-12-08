package maritime;

import java.util.*;

/** Fixed manufactured shapes, local attachment faces, and pure geometry.
 * The same constituent boxes are used by rendering, collisions and buoyancy.
 * Hinge pin ends are articulated attachment points. */
final class Part05 {
    record Box(int role,MaritimeAge.V center,MaritimeAge.V half){
        double volume(){return 8*half.x()*half.y()*half.z();}
    }
    record Socket(MaritimeAge.V point,MaritimeAge.V normal,boolean rotating){
        Socket(MaritimeAge.V point,MaritimeAge.V normal){this(point,normal,false);}
    }
    record Pose(MaritimeAge.V position,Physics04.Q rotation){}
    static MaritimeAge.V v(double x,double y,double z){return Physics04.v(x,y,z);}
    static MaritimeAge.V add(MaritimeAge.V a,MaritimeAge.V b){return a.add(b);}
    static MaritimeAge.V sub(MaritimeAge.V a,MaritimeAge.V b){return Physics04.sub(a,b);}
    static MaritimeAge.V mul(MaritimeAge.V a,double k){return Physics04.mul(a,k);}
    static double dot(MaritimeAge.V a,MaritimeAge.V b){return Physics04.dot(a,b);}
    static double len(MaritimeAge.V a){return Physics04.length(a);}
    static Box box(int role,double x,double y,double z,double hx,double hy,double hz){return new Box(role,v(x,y,z),v(hx,hy,hz));}
    static final List<MaritimeAge.V> AXES=List.of(v(1,0,0),v(0,1,0),v(0,0,1));
    static final Map<String,List<Box>> SHAPES=Map.of(
        "Post",List.of(box(0,0,0,0,.14,1,.14)),
        "Crossbar",List.of(box(0,0,0,0,1.5,.14,.14)),
        "Panel",List.of(box(0,0,0,0,1.4,.9,.035),
            box(1,0,.95,0,1.5,.05,.065),box(1,0,-.95,0,1.5,.05,.065),
            box(1,-1.45,0,0,.05,.9,.065),box(1,1.45,0,0,.05,.9,.065)),
        "Hinge",List.of(box(0,-.18,0,0,.1,.22,.12),box(0,.18,0,0,.1,.22,.12),box(1,0,0,0,.08,.32,.08)),
        "Rudder",List.of(box(0,.55,-.45,0,.45,.55,.065),box(1,-.1,0,0,.1,1,.1)),
        "Lever",List.of(box(0,0,.4,0,.08,.6,.08),box(1,0,-.26,0,.18,.06,.18))
    );
    static List<Box> boxes(Craft05.Part part){var b=SHAPES.get(part.recipe());if(b==null)throw new IllegalArgumentException("Unknown component shape: "+part.recipe());return b;}
    static int material(Craft05.Part part,int role){return part.ingredients().get(Math.min(role,part.ingredients().size()-1)).material();}
    static double roleVolume(Craft05.Part part,int role){double n=0;for(Box b:boxes(part))if(b.role==role)n+=b.volume();return n;}
    static double boxMass(Craft05.Part part,Box b,MaritimeAge.World w){
        var i=part.ingredients().get(b.role);return (double)w.materials.get(i.material()).genome.size*i.quantity()*b.volume()/roleVolume(part,b.role);
    }
    static double mass(Craft05.Part p,MaritimeAge.World w){return Math.max(1,p.mass(w));}
    static double inertialBoxMass(Craft05.Part p,Box b,MaritimeAge.World w){
        double sum=0;for(Box other:boxes(p))sum+=Math.max(.000001,boxMass(p,other,w));
        return mass(p,w)*Math.max(.000001,boxMass(p,b,w))/sum;
    }
    static Physics04.Q freeRotation(int turns){
        int k=Math.floorMod(turns,24);
        // Six choices of local up, four twists around that up.
        var up=AXES.get(k/8);if((k/4)%2!=0)up=mul(up,-1);
        // Make the first four orientations the ordinary upright ones.
        if(k<8)up=v(0,(k/4)%2==0?1:-1,0);
        else if(k<16)up=v((k/4)%2==0?1:-1,0,0);
        else up=v(0,0,(k/4)%2==0?1:-1);
        return Physics04.Q.rotation(up,(k%4)*Math.PI/2).mul(align(v(0,1,0),up)).unit();
    }
    static double radius(Craft05.Part p){double r=0;for(Box b:boxes(p))r=Math.max(r,len(b.center)+len(b.half));return r;}
    static List<Socket> sockets(Craft05.Part p){
        // Socket positions are on the actual exposed faces. Multiple boxes
        // supply candidates, including panel edge faces and beam ends.
        var out=new ArrayList<Socket>();
        for(Box b:boxes(p))for(var axis:AXES)for(int sign:new int[]{-1,1}){
            if(p.recipe().equals("Hinge")&&b.role==1)continue; // Incoming bonds attach to housing only.
            var n=mul(axis,sign);var at=add(b.center,mul(n,dot(axis,b.half)));
            boolean internal=false;var probe=add(at,mul(n,.001));
            for(Box other:boxes(p))if(other!=b&&inside(probe,other)){internal=true;break;}
            if(!internal)out.add(new Socket(at,n));
        }
        // Mid-edge sockets for a complete panel rather than only its bars.
        if(p.recipe().equals("Panel")){
            out.add(new Socket(v(0,1,0),v(0,1,0)));out.add(new Socket(v(0,-1,0),v(0,-1,0)));
            out.add(new Socket(v(1.5,0,0),v(1,0,0)));out.add(new Socket(v(-1.5,0,0),v(-1,0,0)));
        }
        return out;
    }
    static boolean inside(MaritimeAge.V p,Box b){var d=sub(p,b.center);return Math.abs(d.x())<b.half.x()&&Math.abs(d.y())<b.half.y()&&Math.abs(d.z())<b.half.z();}
    static Physics04.Q align(MaritimeAge.V from,MaritimeAge.V to){
        double d=Math.max(-1,Math.min(1,dot(from,to)));
        if(d>.999999)return Physics04.Q.ID;
        if(d<-.999999){var axis=Physics04.cross(from,Math.abs(from.x())<.8?v(1,0,0):v(0,1,0));return Physics04.Q.rotation(axis.div(len(axis)),Math.PI);}
        var axis=Physics04.cross(from,to);return new Physics04.Q(axis.x(),axis.y(),axis.z(),1+d).unit();
    }
    static Pose snap(Craft05.Part p,Socket target,Physics04.Q base,int turns){
        Socket best=null;double score=-Double.MAX_VALUE;
        var inward=mul(target.normal,-1);
        for(var s:sockets(p)){
            // Prefer an already-aligned, central contact rather than rotating
            // the component arbitrarily. Tie-break favors the outer face.
            double a=dot(base.turn(s.normal),inward)*100+dot(s.point,s.normal)-.1*len(Physics04.cross(s.point,s.normal));
            if(a>score){score=a;best=s;}
        }
        var q=align(base.turn(best.normal),inward).mul(base);
        q=Physics04.Q.rotation(target.normal,Math.floorMod(turns,4)*Math.PI/2).mul(q).unit();
        return new Pose(sub(target.point,q.turn(best.point)),q);
    }
    static Socket pinSocket(MaritimeAge.V center,Physics04.Q q,MaritimeAge.V hit){
        var local=q.inv().turn(sub(hit,center));double sign=local.y()<0?-1:1;
        var n=q.turn(v(0,sign,0));return new Socket(add(center,mul(n,.32)),n,true);
    }
    static Socket nearestSocket(Craft05.Part p,MaritimeAge.V center,Physics04.Q q,MaritimeAge.V hit){
        // Wide surfaces and thin end faces should be selectable without
        // pixel-perfect aiming. Near a perimeter, choose its actual edge socket.
        var local=q.inv().turn(sub(hit,center));Socket edge=null;double nearest=.22;
        if(p.recipe().equals("Hinge")&&Math.abs(local.x())<=.10&&Math.abs(local.y())>=.20)return pinSocket(center,q,hit);
        var preferred=new ArrayList<Socket>();
        if(p.recipe().equals("Panel")){
            preferred.add(new Socket(v(-1.5,0,0),v(-1,0,0)));preferred.add(new Socket(v(1.5,0,0),v(1,0,0)));
            preferred.add(new Socket(v(0,-1,0),v(0,-1,0)));preferred.add(new Socket(v(0,1,0),v(0,1,0)));
        }else if(p.recipe().equals("Crossbar")){
            preferred.add(new Socket(v(-1.5,0,0),v(-1,0,0)));preferred.add(new Socket(v(1.5,0,0),v(1,0,0)));
        }else if(p.recipe().equals("Post")){
            preferred.add(new Socket(v(0,-1,0),v(0,-1,0)));preferred.add(new Socket(v(0,1,0),v(0,1,0)));
        }else if(p.recipe().equals("Rudder")&&local.x()>.1){
            preferred.add(new Socket(v(1,-.45,0),v(1,0,0)));preferred.add(new Socket(v(.55,-1,0),v(0,-1,0)));
        }
        for(var s:preferred){double d=Math.abs(dot(sub(local,s.point),s.normal));if(d<nearest){nearest=d;edge=s;}}
        if(edge!=null)return new Socket(add(center,q.turn(edge.point)),q.turn(edge.normal));
        Socket best=null;double distance=Double.POSITIVE_INFINITY;
        for(var s:sockets(p)){var at=add(center,q.turn(s.point));double d=len(sub(at,hit));
            if(d<distance){distance=d;best=new Socket(at,q.turn(s.normal));}}
        return best;
    }
    static void triangles(List<MaritimeAge.Tri> out,Craft05.Part part,MaritimeAge.World w,MaritimeAge.V center,Physics04.Q q,int index){
        int[][] faces={{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}};
        for(Box b:boxes(part)){
            var p=new MaritimeAge.V[8];for(int i=0;i<8;i++)p[i]=add(center,q.turn(add(b.center,v((i&1)==0?-b.half.x():b.half.x(),(i&2)==0?-b.half.y():b.half.y(),(i&4)==0?-b.half.z():b.half.z()))));
            int color=w.materials.get(material(part,b.role)).palette[0],key=RhombicMesh.key(index,b.role);
            for(var f:faces){out.add(new MaritimeAge.Tri(p[f[0]],p[f[1]],p[f[2]],color,key));out.add(new MaritimeAge.Tri(p[f[0]],p[f[2]],p[f[3]],color,key));}
        }
    }
    // Oriented bounding boxes: separating axes for box-box intersection.
    // Face contact is legal; a positive overlap larger than tolerance is not.
    record OBB(MaritimeAge.V center,MaritimeAge.V half,Physics04.Q q){
        MaritimeAge.V axis(int i){return q.turn(AXES.get(i));}
        double support(MaritimeAge.V axis){return half.x()*Math.abs(dot(axis(0),axis))+half.y()*Math.abs(dot(axis(1),axis))+half.z()*Math.abs(dot(axis(2),axis));}
    }
    static OBB pose(Box b,MaritimeAge.V at,Physics04.Q q){return new OBB(add(at,q.turn(b.center)),b.half,q);}
    static boolean separated(OBB a,OBB b,MaritimeAge.V axis,double tolerance){
        double n=len(axis);if(n<1e-8)return false;axis=axis.div(n);
        return Math.abs(dot(sub(a.center,b.center),axis))>=a.support(axis)+b.support(axis)-tolerance;
    }
    static boolean overlaps(OBB a,OBB b,double tolerance){
        for(int i=0;i<3;i++){if(separated(a,b,a.axis(i),tolerance)||separated(a,b,b.axis(i),tolerance))return false;}
        for(int i=0;i<3;i++)for(int j=0;j<3;j++)if(separated(a,b,Physics04.cross(a.axis(i),b.axis(j)),tolerance))return false;
        return true;
    }
    static List<MaritimeAge.V> samples(OBB box){
        // Interior samples avoid classifying touching terrain as penetration.
        var out=new ArrayList<MaritimeAge.V>();
        int nx=Math.max(1,(int)Math.ceil(box.half.x()*4)),ny=Math.max(1,(int)Math.ceil(box.half.y()*4)),nz=Math.max(1,(int)Math.ceil(box.half.z()*4));
        for(int i=0;i<=nx;i++)for(int j=0;j<=ny;j++)for(int k=0;k<=nz;k++){
            var p=v((2.*i/nx-1)*Math.max(0,box.half.x()-.025),(2.*j/ny-1)*Math.max(0,box.half.y()-.025),(2.*k/nz-1)*Math.max(0,box.half.z()-.025));
            out.add(add(box.center,box.q.turn(p)));
        }out.add(box.center);return out;
    }
}
