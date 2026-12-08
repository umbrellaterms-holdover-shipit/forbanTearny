package capabilities;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

/** Bounded history of distinct numerical interpretations. No paint-time sampling. */
public final class AtlasTrace {
    public static final int MAX_FRAMES=64, MAX_POINTS=8192;
    public record Frame(double[] x,double[] y){}
    private final ArrayDeque<Frame> frames=new ArrayDeque<>();
    private int limit=16;
    public void limit(int value){
        if(value<0||value>MAX_FRAMES)throw new IllegalArgumentException("History length");
        limit=value;trim();
    }
    public int limit(){return limit;}
    public void clear(){frames.clear();}
    private void trim(){while(frames.size()>limit)frames.removeFirst();}
    public List<Frame> frames(){return List.copyOf(frames);}
    public void capture(double[] x,double[] y){
        if(limit==0)return;
        if(y.length==0||y.length>MAX_POINTS||(x.length!=0&&x.length!=y.length))throw new IllegalArgumentException("Invalid trace shape");
        Frame last=frames.peekLast();
        if(last!=null&&Arrays.equals(last.x,x)&&Arrays.equals(last.y,y))return;
        frames.addLast(new Frame(x.clone(),y.clone()));trim();
    }
    /** Midpoint of the bounding box, using half-sums to avoid overflow. */
    public static double center(double[] a){
        if(a.length==0)return 0;
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(double v:a){low=Math.min(low,v);high=Math.max(high,v);}
        return low/2+high/2;
    }
    /** Relative intensity in frame order: newest is fully visible. */
    public static double opacity(int index,int size,double decay){
        if(size<1||index<0||index>=size||!Double.isFinite(decay)||decay<0||decay>1)throw new IllegalArgumentException("Invalid decay");
        return Math.pow(1-decay,size-1-index);
    }
}
