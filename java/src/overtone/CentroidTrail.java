package overtone;

import java.util.ArrayDeque;

/** First angular moment of the original PCM samples, not the display envelope.
 * An overlapping window only needs its entering and leaving samples. */
final class CentroidTrail {
    enum Mass { ABSOLUTE, ENERGY, SIGNED }
    record Point(long end,double x,double y){}
    final ArrayDeque<Point> points=new ArrayDeque<>();
    private long end=-1;
    private int length,updates;
    private Mass mode;
    private double re,im,mass;
    void clear(){points.clear();end=-1;updates=0;re=im=mass=0;}
    private void add(float[] data,int offset,int n,Mass mode,double sign){
        double angle=2*Math.PI*offset/n,step=2*Math.PI/n;
        double cos=Math.cos(angle),sin=Math.sin(angle),c=Math.cos(step),s=Math.sin(step);
        for(float v:data){double w=mode==Mass.ENERGY?(double)v*v:mode==Mass.SIGNED?v:Math.abs((double)v);
            re+=sign*w*cos;im+=sign*w*sin;mass+=sign*Math.abs(w);
            double next=cos*c-sin*s;sin=sin*c+cos*s;cos=next;}
    }
    boolean capture(AudioSources.Source source,long next,int n,Mass mode,double inertia,double rate){
        long shift=next-end;
        if(end>=0&&shift>0&&shift<n&&n==length&&mode==this.mode&&updates<512){
            float[] leaving=source.copyRange(end-n,(int)shift),entering=source.copyRange(end,(int)shift);
            if(leaving!=null&&entering!=null){
                add(leaving,0,n,mode,-1);add(entering,0,n,mode,1);
                double angle=2*Math.PI*shift/n,c=Math.cos(angle),s=Math.sin(angle);
                double nextRe=re*c+im*s;im=im*c-re*s;re=nextRe;updates++;
            }else if(!rebuild(source,next,n,mode))return false;
        }else if(!rebuild(source,next,n,mode))return false;
        double x=mass>1e-10?im/mass:0,y=mass>1e-10?-re/mass:0;
        if(!Double.isFinite(x)||!Double.isFinite(y)){x=y=0;}
        double magnitude=Math.hypot(x,y);if(magnitude>1){x/=magnitude;y/=magnitude;}
        Point previous=points.peekLast();
        if(previous!=null&&inertia>0){double alpha=-Math.expm1(-(next-previous.end())/rate/inertia);x=previous.x()+alpha*(x-previous.x());y=previous.y()+alpha*(y-previous.y());}
        if(points.size()>=AnalyzerHistory.MAX_FRAMES)points.removeFirst();
        points.addLast(new Point(next,x,y));end=next;length=n;this.mode=mode;return true;
    }
    private boolean rebuild(AudioSources.Source source,long next,int n,Mass mode){
        float[] data=source.copyRange(next-n,n);if(data==null)return false;
        re=im=mass=0;updates=0;add(data,0,n,mode,1);return true;
    }
    void prune(long now,long keep){while(!points.isEmpty()&&points.peekFirst().end()<now-keep)points.removeFirst();}
}
