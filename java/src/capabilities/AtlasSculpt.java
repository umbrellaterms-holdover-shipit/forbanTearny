package capabilities;

import java.util.ArrayDeque;
import java.util.Arrays;

/** Session-local geometry editor. Source arrays are never modified. */
public final class AtlasSculpt {
    private static final int MAX_UNDO=24;
    private final double[] values;
    private final ArrayDeque<double[]> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private double[] before;
    public AtlasSculpt(double[] source){if(source.length==0||source.length>8192)throw new IllegalArgumentException("Shape");values=source.clone();}
    public double[] snapshot(){return values.clone();}
    public void begin(){if(before==null)before=values.clone();}
    public boolean finish(){
        if(before==null)return false;
        boolean changed=!Arrays.equals(before,values);
        if(changed){push(undo,before);redo.clear();}before=null;return changed;
    }
    private static void push(ArrayDeque<double[]> stack,double[] v){stack.addLast(v);while(stack.size()>MAX_UNDO)stack.removeFirst();}
    public boolean undo(){finish();return swap(undo,redo);}
    public boolean redo(){finish();return swap(redo,undo);}
    private boolean swap(ArrayDeque<double[]> from,ArrayDeque<double[]> to){
        if(from.isEmpty())return false;push(to,values.clone());System.arraycopy(from.removeLast(),0,values,0,values.length);return true;
    }
    public void translate(int point,double dx,double dy,double dz){
        int i=Math.multiplyExact(point,3);if(i<0||i+2>=values.length||!Double.isFinite(dx)||!Double.isFinite(dy)||!Double.isFinite(dz))throw new IllegalArgumentException("Point");
        begin();values[i]=bounded(values[i]+dx);values[i+1]=bounded(values[i+1]+dy);values[i+2]=bounded(values[i+2]+dz);
    }
    private static double bounded(double x){return Math.max(-1e6,Math.min(1e6,x));}
    public static double[] worldDelta(double screenX,double screenY,double yaw,double pitch){
        // Inverse of the orthographic camera rotation, with no motion in view-depth.
        double y=screenY*Math.cos(pitch),z=-screenY*Math.sin(pitch);
        return new double[]{screenX*Math.cos(yaw)-z*Math.sin(yaw),y,screenX*Math.sin(yaw)+z*Math.cos(yaw)};
    }
    public void terrain(int side,int index,int radius,double amount){
        if(side<1||side*side!=values.length||index<0||index>=values.length||radius<0||radius>8||!Double.isFinite(amount))throw new IllegalArgumentException("Terrain brush");
        begin();int cx=index%side,cy=index/side;
        for(int y=Math.max(0,cy-radius);y<=Math.min(side-1,cy+radius);y++)for(int x=Math.max(0,cx-radius);x<=Math.min(side-1,cx+radius);x++){
            double d=Math.hypot(x-cx,y-cy);if(d<=radius){int i=y*side+x;values[i]=Math.max(0,Math.min(1,values[i]+amount*(1-d/(radius+1))));}
        }
    }
    public void voxel(int side,int x,int y,int z,double density){
        if(side<1||side>64||side*side*side!=values.length||x<0||y<0||z<0||x>=side||y>=side||z>=side||!Double.isFinite(density))throw new IllegalArgumentException("Voxel");
        begin();values[z*side*side+y*side+x]=Math.max(0,Math.min(1,density));
    }
    public void fill(double value){if(!Double.isFinite(value))throw new IllegalArgumentException("Fill");begin();Arrays.fill(values,Math.max(0,Math.min(1,value)));}
}
