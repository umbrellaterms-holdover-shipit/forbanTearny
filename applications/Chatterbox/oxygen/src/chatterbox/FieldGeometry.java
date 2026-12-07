package chatterbox;

import java.util.*;

/** Pure geometry for an unbounded, lazily sampled sound field. */
final class FieldGeometry {
    static final double SPACING=9, HEAR_RADIUS=22, KEEP_RADIUS=30, PROXIMITY_RADIUS=4, SPEED=4.8, DEAD_ZONE=.12;
    static final double MAX_SPEED=20;
    static final int MAX_SOURCES=32;
    record Position(double x,double y){}
    record Cell(long x,long y){}
    record Spot(Cell cell,double x,double y){}
    record Vector(double x,double y){}
    static Vector joystick(double px,double py,double left,double top,double width,double height){
        if(width<=0||height<=0)return new Vector(0,0);
        double x=(px-left-width/2)/(width/2),y=(py-top-height/2)/(height/2);
        double magnitude=Math.hypot(x,y);
        if(!Double.isFinite(magnitude)||magnitude<=DEAD_ZONE)return new Vector(0,0);
        double strength=Math.min(1,(magnitude-DEAD_ZONE)/(1-DEAD_ZONE));
        return new Vector(x/magnitude*strength,y/magnitude*strength);
    }
    static double clampSpeed(double speed){return Double.isFinite(speed)?Math.max(0,Math.min(MAX_SPEED,speed)):SPEED;}
    static Position advance(Position p,Vector direction,double speed,double dt){
        double travel=clampSpeed(speed)*dt;return new Position(p.x()+direction.x()*travel,p.y()+direction.y()*travel);
    }
    static long mix(long x){x=(x^(x>>>30))*0xbf58476d1ce4e5b9L;x=(x^(x>>>27))*0x94d049bb133111ebL;return x^(x>>>31);}
    static double unit(long x){return (x>>>11)*0x1.0p-53;}
    static Spot spot(Cell cell,long seed){long h=mix(seed^mix(cell.x())^Long.rotateLeft(mix(cell.y()),31));return new Spot(cell,(cell.x()+.2+.6*unit(h))*SPACING,(cell.y()+.2+.6*unit(mix(h)))*SPACING);}
    static double distance(Spot spot,Position p){return Math.hypot(spot.x()-p.x(),spot.y()-p.y());}
    static boolean shouldPlay(boolean proximity, boolean ambient, boolean active, boolean clicked, double distance, long now, long delay, long retryAt){
        return !active&&now>=retryAt&&(clicked||(proximity&&distance<=PROXIMITY_RADIUS)||(ambient&&distance<=HEAR_RADIUS&&now>=delay));
    }
    static Spot hit(Position p,double width,double height,double px,double py,long seed){
        double scale=Math.min(width,height)/36;if(scale<=0)return null;
        Position cursor=new Position(p.x()+(px-width/2)/scale,p.y()+(py-height/2)/scale);
        var hits=nearby(cursor,12/scale,seed);return hits.isEmpty()?null:hits.get(0);
    }
    static int questionIndex(Cell cell,long seed,int size){return Math.floorMod(mix(seed^mix(cell.x())^Long.rotateLeft(mix(cell.y()),31)),size);}
    static List<Spot> nearby(Position p,double radius,long seed){
        long minX=(long)Math.floor((p.x()-radius)/SPACING),maxX=(long)Math.floor((p.x()+radius)/SPACING);
        long minY=(long)Math.floor((p.y()-radius)/SPACING),maxY=(long)Math.floor((p.y()+radius)/SPACING);
        var spots=new ArrayList<Spot>();
        for(long i=minX;i<=maxX;i++)for(long j=minY;j<=maxY;j++){var s=spot(new Cell(i,j),seed);if(distance(s,p)<=radius)spots.add(s);}
        spots.sort(Comparator.comparingDouble(s->distance(s,p)));return List.copyOf(spots);
    }
}
