package chatterbox;
import java.util.*;

/** Swept movement encounters; line segments approximate the displayed cubic when forces are paused. */
final class AntTerrain {
    record Hit(double time, String note, DocumentGraph.Wire wire, double fraction, DocumentGraph.Point point){}
    static double cross(double ax,double ay,double bx,double by){return ax*by-ay*bx;}
    static double[] intersection(DocumentGraph.Point a,DocumentGraph.Point b,DocumentGraph.Point c,DocumentGraph.Point d){
        double x=b.x()-a.x(),y=b.y()-a.y(),u=d.x()-c.x(),v=d.y()-c.y(),den=cross(x,y,u,v);
        if(Math.abs(den)<1e-9)return null;
        double t=cross(c.x()-a.x(),c.y()-a.y(),u,v)/den,s=cross(c.x()-a.x(),c.y()-a.y(),x,y)/den;
        return t>1e-6&&t<=1&&s>=0&&s<=1?new double[]{t,s}:null;
    }
    static double entry(DocumentGraph.Point a,DocumentGraph.Point b,DocumentGraph.Box box){
        double lo=0,hi=1;double[] start={a.x(),a.y()},delta={b.x()-a.x(),b.y()-a.y()},min={box.x(),box.y()},max={box.x()+box.width(),box.y()+box.height()};
        for(int i=0;i<2;i++){if(Math.abs(delta[i])<1e-9){if(start[i]<min[i]||start[i]>max[i])return -1;continue;}double x=(min[i]-start[i])/delta[i],y=(max[i]-start[i])/delta[i];lo=Math.max(lo,Math.min(x,y));hi=Math.min(hi,Math.max(x,y));if(lo>hi)return -1;}
        return lo>1e-6&&lo<=1?lo:-1;
    }
    static List<Hit> encounters(AntColony.Geometry geometry,DocumentGraph.Point a,DocumentGraph.Point b,AntColony.Route route,String source,boolean simple){
        if(AntColony.distance(a,b)<1e-8)return List.of();var hits=new ArrayList<Hit>();double l=Math.min(a.x(),b.x()),r=Math.max(a.x(),b.x()),t=Math.min(a.y(),b.y()),bottom=Math.max(a.y(),b.y());
        for(var box:geometry.boxes.values()){if(box.doc().path().equals(source)||box.doc().path().equals(route.target())||box.x()>r||box.x()+box.width()<l||box.y()>bottom||box.y()+box.height()<t)continue;double at=entry(a,b,box);if(at>=0){var p=AntColony.lerp(a,b,at);hits.add(new Hit(at,box.doc().path(),null,AntColony.clamp((p.y()-box.y())/box.height()),p));}}
        for(var w:geometry.layout.wires()){if(w.edge().equals(route.edge()))continue;double bend=simple?0:Math.max(38,Math.min(170,Math.abs(w.tx()-w.sx())*.36+28));if(Math.min(w.sx(),w.tx())-bend>r||Math.max(w.sx(),w.tx())+bend<l||Math.min(w.sy(),w.ty())-bend>bottom||Math.max(w.sy(),w.ty())+bend<t)continue;
            int steps=simple?1:12;var p=AntColony.curve(w,0,simple);Hit earliest=null;for(int i=1;i<=steps;i++){var q=AntColony.curve(w,i/(double)steps,simple);var cross=intersection(a,b,p,q);if(cross!=null){double f=(i-1+cross[1])/steps; // Exclude junctions at note ports; those are handled as document encounters.
                    if(f>.002&&f<.998&&(earliest==null||cross[0]<earliest.time()))earliest=new Hit(cross[0],null,w,f,AntColony.lerp(a,b,cross[0]));}p=q;}
            if(earliest!=null)hits.add(earliest);
        }hits.sort(Comparator.comparingDouble(Hit::time));return hits;
    }
}
