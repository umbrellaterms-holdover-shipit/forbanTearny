package maritime;

import java.util.*;

/** Cached body-local physical faces, waterline clipping and relative-flow
 * pressure. No knowledge of sails, keels, rudders or vehicle types. */
final class Fluid05 {
    static MaritimeAge.V v(double x,double y,double z){return Physics04.v(x,y,z);}
    static MaritimeAge.V sub(MaritimeAge.V a,MaritimeAge.V b){return Physics04.sub(a,b);}
    static MaritimeAge.V mul(MaritimeAge.V a,double s){return Physics04.mul(a,s);}
    static double dot(MaritimeAge.V a,MaritimeAge.V b){return Physics04.dot(a,b);}
    static double len(MaritimeAge.V a){return Physics04.length(a);}
    static final MaritimeAge.V ZERO=v(0,0,0);
    static final double CELL_VOLUME=Math.sqrt(.5);
    static final double WATER_PRESSURE=Atmosphere05.checked(Atmosphere05.property("waterDrag",1.0),0,100,"water drag");
    static final double SHEAR=Atmosphere05.checked(Atmosphere05.property("fluidShear",.025),0,1,"fluid shear");
    record Patch(List<MaritimeAge.V> corners,MaritimeAge.V center,MaritimeAge.V normal,double area,double radius,int material){}
    record Cut(double area,MaritimeAge.V center){}
    record Load(MaritimeAge.V point,MaritimeAge.V force){}
    static Cut polygon(List<MaritimeAge.V> points){
        double area=0;var moment=ZERO;
        if(points.size()<3)return new Cut(0,ZERO);
        var a=points.get(0);
        for(int i=1;i+1<points.size();i++){
            var b=points.get(i);var c=points.get(i+1);
            double t=.5*len(Physics04.cross(sub(b,a),sub(c,a)));
            area+=t;moment=moment.add(mul(a.add(b).add(c),t/3));
        }
        return new Cut(area,area>1e-12?moment.div(area):ZERO);
    }
    static Patch patch(List<MaritimeAge.V> points,MaritimeAge.V normal,int material){
        var cut=polygon(points);double r=0;
        for(var p:points)r=Math.max(r,len(sub(p,cut.center)));
        return new Patch(List.copyOf(points),cut.center,normal,cut.area,r,material);
    }
    /** Clip an ordered convex face against the horizontal water plane. */
    static Cut submerged(List<MaritimeAge.V> points,double water){
        var out=new ArrayList<MaritimeAge.V>();
        for(int i=0;i<points.size();i++){
            var a=points.get(i);var b=points.get((i+1)%points.size());
            boolean insideA=a.y()<=water,insideB=b.y()<=water;
            if(insideA)out.add(a);
            if(insideA!=insideB)out.add(a.add(mul(sub(b,a),(water-a.y())/(b.y()-a.y()))));
        }
        return polygon(out);
    }
    static MaritimeAge.V force(MaritimeAge.V relative,MaritimeAge.V normal,double area,double density,double pressure,double shear){
        double vn=dot(relative,normal);
        var tangent=sub(relative,mul(normal,vn));
        // The upstream face receives normal pressure. Both exposed sides
        // receive a small tangential skin resistance.
        double into=Math.max(0,-vn);
        return mul(normal,-.5*density*pressure*area*into*into)
            .add(mul(tangent,.5*density*pressure*shear*area*len(tangent)));
    }
    static MaritimeAge.V relative(MaritimeAge.V flow,MaritimeAge.V linear,MaritimeAge.V angular,MaritimeAge.V point,MaritimeAge.V com){
        return sub(flow,linear.add(Physics04.cross(angular,sub(point,com))));
    }
    // A spatial index makes internal-face rejection proportional to local
    // occupancy rather than comparing every face with every block.
    record Bucket(int x,int y,int z){
        static Bucket at(MaritimeAge.V p){return new Bucket((int)Math.floor(p.x()/2),(int)Math.floor(p.y()/2),(int)Math.floor(p.z()/2));}
    }
    record Solid(MaritimeAge.V center,Physics04.Q rotation,MaritimeAge.V half,int material){
        double radius(){return half==null?.72:len(half);}
        boolean contains(MaritimeAge.V point){
            var p=rotation.inv().turn(sub(point,center));
            if(half!=null)return Math.abs(p.x())<half.x()-1e-7&&Math.abs(p.y())<half.y()-1e-7&&Math.abs(p.z())<half.z()-1e-7;
            for(int i=0;i<12;i++)if(dot(p,RhombicMesh.normal(i))>=.5-1e-7)return false;
            return true;
        }
        MaritimeAge.V point(MaritimeAge.V p){return center.add(rotation.turn(p));}
    }
    static List<Patch> geometry(Physics04.Body body){
        var solids=new ArrayList<Solid>();
        for(var p:body.blocks){
            if(!p.shaped())solids.add(new Solid(p.local(),p.orientation(),null,p.material()));
            else for(var box:Part05.boxes(p.part()))solids.add(new Solid(p.local().add(p.orientation().turn(box.center())),p.orientation(),box.half(),p.surfaceMaterial(box.role())));
        }
        var index=new HashMap<Bucket,List<Solid>>();
        for(var s:solids){
            double r=s.radius();var delta=v(r,r,r);
            var a=Bucket.at(sub(s.center,delta));var b=Bucket.at(s.center.add(delta));
            for(int x=a.x;x<=b.x;x++)for(int y=a.y;y<=b.y;y++)for(int z=a.z;z<=b.z;z++)
                index.computeIfAbsent(new Bucket(x,y,z),k->new ArrayList<>()).add(s);
        }
        var out=new ArrayList<Patch>();
        for(var s:solids){
            if(s.half==null){
                for(int i=0;i<12;i++){
                    var points=new ArrayList<MaritimeAge.V>();for(var p:RhombicMesh.FACES[i])points.add(s.point(p));
                    exposed(out,patch(points,s.rotation.turn(RhombicMesh.normal(i)),s.material),s,index);
                }
            }else{
                double[] h={s.half.x(),s.half.y(),s.half.z()};
                for(int axis=0;axis<3;axis++)for(int sign:new int[]{-1,1}){
                    int u=(axis+1)%3,w=(axis+2)%3;
                    // Subdivide wide surfaces so frame bars and partial
                    // attachments do not hide an entire panel.
                    int nu=Math.max(1,(int)Math.ceil(2*h[u]/.75)),nw=Math.max(1,(int)Math.ceil(2*h[w]/.75));
                    var n=s.rotation.turn(mul(Part05.AXES.get(axis),sign));
                    for(int i=0;i<nu;i++)for(int j=0;j<nw;j++){
                        var points=new ArrayList<MaritimeAge.V>();
                        for(int[] c:new int[][]{{0,0},{1,0},{1,1},{0,1}}){
                            double[] p=new double[3];p[axis]=sign*h[axis];p[u]=h[u]*(2.*(i+c[0])/nu-1);p[w]=h[w]*(2.*(j+c[1])/nw-1);
                            points.add(s.point(v(p[0],p[1],p[2])));
                        }
                        exposed(out,patch(points,n,s.material),s,index);
                    }
                }
            }
        }
        return List.copyOf(out);
    }
    static void exposed(List<Patch> out,Patch patch,Solid owner,Map<Bucket,List<Solid>> index){
        if(patch.area<=1e-10)return;
        var probe=patch.center.add(mul(patch.normal,.002));
        for(var other:index.getOrDefault(Bucket.at(probe),List.of()))if(other!=owner&&other.contains(probe))return;
        out.add(patch);
    }
    static List<Load> loads(List<Patch> patches,MaritimeAge.V position,Physics04.Q rotation,
                            MaritimeAge.V com,MaritimeAge.V linear,MaritimeAge.V angular,
                            Atmosphere05 air,double water,double waterDensity,double time,double mass,double dt){
        var out=new ArrayList<Load>();double total=0,maxSpeed=0;
        for(var p:patches){
            var center=position.add(rotation.turn(p.center));var normal=rotation.turn(p.normal);
            Cut wet;
            if(center.y()+p.radius<=water)wet=new Cut(p.area,center);
            else if(center.y()-p.radius>=water)wet=new Cut(0,center);
            else{
                var points=new ArrayList<MaritimeAge.V>();for(var q:p.corners)points.add(position.add(rotation.turn(q)));
                wet=submerged(points,water);
            }
            double wetArea=Math.min(p.area,wet.area),dryArea=p.area-wetArea;
            if(wetArea>1e-9){
                var r=relative(ZERO,linear,angular,wet.center,com);
                var f=force(r,normal,wetArea,Mass06.nativeDensity(waterDensity),WATER_PRESSURE,SHEAR);
                double size=len(f);if(size>0){out.add(new Load(wet.center,f));total+=size;maxSpeed=Math.max(maxSpeed,len(r));}
            }
            if(dryArea>1e-9&&air.seaDensity>0){
                var at=wetArea<=1e-9?center:sub(mul(center,p.area),mul(wet.center,wetArea)).div(dryArea);
                var wind=air.wind(at.x(),at.z(),time);
                var r=relative(v(wind.x(),0,wind.z()),linear,angular,at,com);
                var f=force(r,normal,dryArea,Mass06.nativeDensity(air.density(at.y()-water)),air.dragCoefficient,SHEAR);
                double size=len(f);if(size>0){out.add(new Load(at,f));total+=size;maxSpeed=Math.max(maxSpeed,len(r));}
            }
        }
        // One budget for the whole body's scalar force magnitudes, not
        // one budget per face. Preserve the relative torque contributions.
        double cap=Math.min(mass*Scale06.cells(25.),mass*maxSpeed*.35/dt);
        if(total>cap&&total>0){double scale=cap/total;for(int i=0;i<out.size();i++){var l=out.get(i);out.set(i,new Load(l.point,mul(l.force,scale)));}}
        return out;
    }
}
