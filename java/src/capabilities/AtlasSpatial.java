package capabilities;

/** Small deterministic spatial fields. Coordinates use x,y,z triplets;
 * height and density fields use x-fast row-major indexing. */
public final class AtlasSpatial {
    private AtlasSpatial(){}
    public enum Shape { WALK, CLOUD, TERRAIN, VOLUME }
    public record Field(Shape shape,double[] values,int side){}
    public record Point(double x,double y,double depth){}
    public static Field generate(Shape shape,byte[] bytes,int offset,int count){
        if(shape==null||bytes==null||bytes.length==0||offset<0||offset>=bytes.length||count<16||count>512)
            throw new IllegalArgumentException("Spatial input");
        KeflexBits bits=new KeflexBits(offset);
        if(shape==Shape.WALK||shape==Shape.CLOUD){
            double[] data=new double[count*3];double x=0,y=0,z=0;
            for(int i=0;i<count;i++){
                double a=bits.next(bytes,8)/127.5-1,b=bits.next(bytes,8)/127.5-1,c=bits.next(bytes,8)/127.5-1;
                if(shape==Shape.WALK){x+=a;y+=b;z+=c;}else{x=a;y=b;z=c;}
                data[i*3]=x;data[i*3+1]=y;data[i*3+2]=z;
            }return new Field(shape,data,3);
        }
        int side=shape==Shape.TERRAIN?(int)Math.sqrt(count):Math.max(2,(int)Math.floor(Math.cbrt(count)+1e-9));
        int n=shape==Shape.TERRAIN?side*side:side*side*side;
        double[] data=new double[n];for(int i=0;i<n;i++)data[i]=bits.next(bytes,8)/255.0;
        return new Field(shape,data,side);
    }
    public static Point project(double x,double y,double z,double yaw,double pitch){
        double a=x*Math.cos(yaw)+z*Math.sin(yaw),b=-x*Math.sin(yaw)+z*Math.cos(yaw);
        return new Point(a,y*Math.cos(pitch)-b*Math.sin(pitch),y*Math.sin(pitch)+b*Math.cos(pitch));
    }
}
