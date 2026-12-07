package capabilities;

public final class AtlasDrawing {
    private AtlasDrawing(){}
    public static double value(double low,double high,double fraction){
        if(!Double.isFinite(low)||!Double.isFinite(high)||!Double.isFinite(fraction)||low>high)throw new IllegalArgumentException("Invalid brush range");
        double t=Math.max(0,Math.min(1,fraction));return low*(1-t)+high*t;
    }
    /** Inclusive stroke over a one-dimensional series; direction independent. */
    public static void stroke(double[] values,int from,double first,int to,double last){
        if(from<0||to<0||from>=values.length||to>=values.length||!Double.isFinite(first)||!Double.isFinite(last))throw new IllegalArgumentException("Invalid stroke");
        if(from==to){values[to]=last;return;}
        int delta=to>from?1:-1,steps=Math.abs(to-from);
        for(int i=0;i<=steps;i++){double t=i/(double)steps;values[from+i*delta]=first*(1-t)+last*t;}
    }
    /** A Bresenham brush across a row-major grid, ignoring unused trailing cells. */
    public static void grid(double[] values,int columns,int from,int to,double value){
        if(columns<1||from<0||to<0||from>=values.length||to>=values.length||!Double.isFinite(value))throw new IllegalArgumentException("Invalid grid stroke");
        int x=from%columns,y=from/columns,tx=to%columns,ty=to/columns;
        int dx=Math.abs(tx-x),dy=-Math.abs(ty-y),sx=x<tx?1:-1,sy=y<ty?1:-1,err=dx+dy;
        while(true){int p=y*columns+x;if(p<values.length)values[p]=value;if(x==tx&&y==ty)break;int e=2*err;if(e>=dy){err+=dy;x+=sx;}if(e<=dx){err+=dx;y+=sy;}}
    }
}
