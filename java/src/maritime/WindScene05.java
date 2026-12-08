package maritime;

import java.util.*;
import java.util.function.IntUnaryOperator;

/** Coarse exposed-surface acoustic sampling, independent of the sound device. */
final class WindScene05 {
    static final double RANGE=Scale06.cells(24.), BIN=Scale06.cells(2.);
    record Sample(MaritimeAge.V point,MaritimeAge.V normal,double area,int material){}
    record Bin(int x,int y,int z,int direction,int material){}
    record Mix(int material,double gain,double pan){}
    static final MaritimeAge.V ZERO=Physics04.ZERO;
    static final class Weight {
        double energy,pan;
        void add(double e,double p){energy+=e;pan+=e*p;}
    }
    static final class Aggregate {
        MaritimeAge.V moment=ZERO,normal=ZERO;double area;
        void add(MaritimeAge.V at,MaritimeAge.V n,double a){moment=moment.add(Physics04.mul(at,a));normal=normal.add(Physics04.mul(n,a));area+=a;}
    }
    static int direction(MaritimeAge.V n){
        double x=Math.abs(n.x()),y=Math.abs(n.y()),z=Math.abs(n.z());
        return x>=y&&x>=z?(n.x()<0?0:1):y>=z?(n.y()<0?2:3):(n.z()<0?4:5);
    }
    static List<Sample> samples(List<MaritimeAge.Tri> triangles,IntUnaryOperator material){
        var bins=new LinkedHashMap<Bin,Aggregate>();
        for(var t:triangles){
            int id=material.applyAsInt(t.pick());if(id<=0)continue;
            var normal=Physics04.cross(Physics04.sub(t.b(),t.a()),Physics04.sub(t.c(),t.a()));
            double twice=Physics04.length(normal);if(twice<1e-9)continue;
            normal=normal.div(twice);var center=t.a().add(t.b()).add(t.c()).div(3);
            var key=new Bin((int)Math.floor(center.x()/BIN),(int)Math.floor(center.y()/BIN),(int)Math.floor(center.z()/BIN),direction(normal),id);
            bins.computeIfAbsent(key,k->new Aggregate()).add(center,normal,twice*.5);
        }
        var out=new ArrayList<Sample>();
        for(var e:bins.entrySet()){
            var a=e.getValue();double length=Physics04.length(a.normal);
            if(length>1e-9)out.add(new Sample(a.moment.div(a.area),a.normal.div(length),a.area,e.getKey().material));
        }
        return List.copyOf(out);
    }
    final MaritimeAge.V eye,right;
    final Atmosphere05 atmosphere;final double time,water;
    final Map<Integer,Weight> weights=new HashMap<>();
    WindScene05(MaritimeAge.V eye,MaritimeAge.V right,Atmosphere05 atmosphere,double time,double water){
        this.eye=eye;this.right=right;this.atmosphere=atmosphere;this.time=time;this.water=water;
    }
    void add(Sample s,MaritimeAge.V point,MaritimeAge.V normal,MaritimeAge.V velocity){
        if(point.y()<=water||s.material<=0||s.area<=0||atmosphere.seaDensity<=0)return;
        var delta=Physics04.sub(point,eye);double distance=Physics04.length(delta);
        if(distance>=RANGE)return;
        var wind=atmosphere.wind(point.x(),point.z(),time);
        var relative=Physics04.sub(Physics04.v(wind.x(),0,wind.z()),velocity);
        double speed=Physics04.length(relative);if(speed<.001)return;
        double exposure=Physics04.length(normal)<.001?1:.15+.85*Math.max(0,-Physics04.dot(normal,relative)/speed);
        double fade=1-distance/RANGE;
        double metres=Scale06.metres(distance),physicalSpeed=Scale06.metres(speed);
        double area=s.area*Scale06.METRES_PER_CELL*Scale06.METRES_PER_CELL;
        double energy=area*physicalSpeed*physicalSpeed*exposure*fade*fade/(1+metres*metres*.12)
            *atmosphere.density(point.y()-water)/Atmosphere05.DEFAULT_DENSITY;
        if(!(energy>0)||!Double.isFinite(energy))return;
        double pan=distance<.001?0:Physics04.dot(delta,right)/distance;
        weights.computeIfAbsent(s.material,k->new Weight()).add(energy,pan);
    }
    void stationary(List<Sample> samples,MaritimeAge.V offset){
        for(var s:samples)add(s,offset.add(s.point),s.normal,ZERO);
    }
    void moving(List<Sample> samples,Physics04.Body body){
        moving(samples,body.pos,body.rotation,body.velocity,body.angular);
    }
    void moving(List<Sample> samples,MaritimeAge.V pos,Physics04.Q rotation,MaritimeAge.V velocity,MaritimeAge.V angular){
        for(var s:samples){
            var p=rotation.turn(s.point);
            add(s,pos.add(p),rotation.turn(s.normal),velocity.add(Physics04.cross(angular,p)));
        }
    }
    List<Mix> mix(double volume){
        if(volume<=0)return List.of();
        var entries=new ArrayList<>(weights.entrySet());
        entries.sort(Comparator.<Map.Entry<Integer,Weight>>comparingDouble(e->e.getValue().energy).reversed().thenComparingInt(Map.Entry::getKey));
        if(entries.size()>Wind05.MAX_VOICES)entries.subList(Wind05.MAX_VOICES,entries.size()).clear();
        double sum=0;for(var e:entries)sum+=e.getValue().energy;
        if(sum<=0)return List.of();
        double gain=.22*Math.min(1,Math.sqrt(sum)/18)*Math.min(1,volume);
        var out=new ArrayList<Mix>();
        for(var e:entries){var w=e.getValue();out.add(new Mix(e.getKey(),gain*Math.sqrt(w.energy/sum),w.pan/w.energy));}
        return List.copyOf(out);
    }
}
