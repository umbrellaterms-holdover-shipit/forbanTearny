package capabilities;

import java.util.*;

/** Computational history, separate from visual trails. Each sample is an
 * explicit numerical interpretation, not a wall-clock time measurement. */
public final class AtlasHistory {
    public static final int MAX_FRAMES=64, MAX_VALUES=8192;
    public enum Mode {
        CURRENT("Current interpretation"), MEAN("Moving mean"), CHANGE("Change per distinct frame"),
        CENTERS("Bounding-box center history"), WATERFALL("Recent frames / waterfall"),
        RANGE("Per-value variation");
        private final String title;
        Mode(String title){this.title=title;}
        @Override public String toString(){return title;}
    }
    private final ArrayDeque<KeflexLenses.View> frames=new ArrayDeque<>();
    private int limit=16;
    public int limit(){return limit;}
    public int size(){return frames.size();}
    public void limit(int n){if(n<2||n>MAX_FRAMES)throw new IllegalArgumentException("History length");limit=n;trim();}
    public void clear(){frames.clear();}
    private void trim(){while(frames.size()>limit)frames.removeFirst();}
    public void capture(KeflexLenses.View v){
        if(v==null||v.y().length==0||v.y().length>MAX_VALUES)throw new IllegalArgumentException("History shape");
        var last=frames.peekLast();
        if(last!=null&&(last.kind()!=v.kind()||last.y().length!=v.y().length||last.x().length!=v.x().length||last.columns()!=v.columns()||!Arrays.equals(last.parents(),v.parents()))){
            clear();last=null;
        }
        if(last!=null&&Arrays.equals(last.x(),v.x())&&Arrays.equals(last.y(),v.y()))return;
        frames.addLast(new KeflexLenses.View(v.kind(),v.y().clone(),v.x().clone(),v.columns(),v.parents().clone(),v.note()));trim();
    }
    private static double difference(double a,double b){
        double v=a-b;if(Double.isFinite(v))return v;return a>=b?Double.MAX_VALUE:-Double.MAX_VALUE;
    }
    private static KeflexLenses.View line(double[] y,double[] x,String note){
        return new KeflexLenses.View(x.length==0?KeflexLenses.Kind.LINE:KeflexLenses.Kind.PATH,y,x,0,new int[0],note);
    }
    public KeflexLenses.View output(KeflexLenses.View current,Mode mode){
        if(current==null||mode==null)throw new IllegalArgumentException("No interpretation");
        if(mode==Mode.CURRENT)return current;
        var all=List.copyOf(frames);if(all.isEmpty())all=List.of(current);
        var last=all.get(all.size()-1);int n=last.y().length,m=all.size();
        String note=mode+" · "+m+" distinct frame(s)";
        switch(mode){
            case CHANGE -> {
                var before=all.get(Math.max(0,m-2));double[] y=new double[n],x=new double[last.x().length];
                for(int i=0;i<n;i++)y[i]=difference(last.y()[i],before.y()[i]);
                for(int i=0;i<x.length;i++)x[i]=difference(last.x()[i],before.x()[i]);
                return line(y,x,note);
            }
            case MEAN -> {
                double[] y=new double[n],x=new double[last.x().length];
                // Divide first, accumulate scaled values, clamp the extremely rare rounded overflow.
                for(var f:all){for(int i=0;i<n;i++)y[i]=sum(y[i],f.y()[i]/m);for(int i=0;i<x.length;i++)x[i]=sum(x[i],f.x()[i]/m);}
                return line(y,x,note);
            }
            case RANGE -> {
                double[] y=new double[n],x=new double[last.x().length];
                for(int i=0;i<n;i++){double lo=last.y()[i],hi=lo;for(var f:all){lo=Math.min(lo,f.y()[i]);hi=Math.max(hi,f.y()[i]);}y[i]=difference(hi,lo);}
                for(int i=0;i<x.length;i++){double lo=last.x()[i],hi=lo;for(var f:all){lo=Math.min(lo,f.x()[i]);hi=Math.max(hi,f.x()[i]);}x[i]=difference(hi,lo);}
                return line(y,x,note);
            }
            case CENTERS -> {
                double[] y=new double[m],x=last.x().length==0?new double[0]:new double[m];
                for(int i=0;i<m;i++){var f=all.get(i);y[i]=AtlasTrace.center(f.y());if(x.length>0)x[i]=AtlasTrace.center(f.x());}
                return line(y,x,note);
            }
            case WATERFALL -> {
                // Most recent complete rows, oldest first; no partial frames.
                int rows=Math.min(m,MAX_VALUES/n);double[] y=new double[rows*n];
                for(int i=0;i<rows;i++)System.arraycopy(all.get(m-rows+i).y(),0,y,i*n,n);
                return new KeflexLenses.View(KeflexLenses.Kind.GRID,y,new double[0],n,new int[0],note+" · "+rows+" complete y rows");
            }
            default -> throw new AssertionError(mode);
        }
    }
    private static double sum(double a,double b){double v=a+b;return Double.isFinite(v)?v:Math.copySign(Double.MAX_VALUE,v);}
}
