package genefallnative;
import java.util.*;

/** Exact vertex sharing and conservative clip-volume rejection. No GL dependency. */
final class Render06 {
    static final int STRIDE=18;
    record Bounds(float x0,float y0,float z0,float x1,float y1,float z1,double radius){
        double distance2(double x,double y,double z){
            double dx=x-(x0+x1)*.5,dy=y-(y0+y1)*.5,dz=z-(z0+z1)*.5;
            return dx*dx+dy*dy+dz*dz;
        }
    }
    record Packed(float[] vertices,int[] indices,Bounds bounds){
        int count(){return indices==null?vertices.length/STRIDE:indices.length;}
        long bytes(){return 4L*(vertices.length+(indices==null?0:indices.length));}
        float attribute(int vertex,int field){return vertices[(indices==null?vertex:indices[vertex])*STRIDE+field];}
    }
    static Packed pack(float[] input){
        if(input.length%STRIDE!=0)throw new IllegalArgumentException("Vertex stride");
        int count=input.length/STRIDE;
        if(count==0)return new Packed(input,null,null);
        float x0=Float.POSITIVE_INFINITY,y0=x0,z0=x0,x1=Float.NEGATIVE_INFINITY,y1=x1,z1=x1;
        double radius2=0;
        for(int i=0;i<input.length;i+=STRIDE){
            float x=input[i],y=input[i+1],z=input[i+2];
            x0=Math.min(x0,x);y0=Math.min(y0,y);z0=Math.min(z0,z);
            x1=Math.max(x1,x);y1=Math.max(y1,y);z1=Math.max(z1,z);
            radius2=Math.max(radius2,(double)x*x+(double)y*y+(double)z*z);
        }
        var bounds=new Bounds(x0,y0,z0,x1,y1,z1,Math.sqrt(radius2));
        if(count<6)return new Packed(input,null,bounds);
        int capacity=1;while(capacity<2L*count)capacity=Math.multiplyExact(capacity,2);
        int[] table=new int[capacity],indices=new int[count];
        float[] unique=new float[input.length];int used=0;
        for(int i=0;i<count;i++){
            int offset=i*STRIDE,h=1;
            for(int f=0;f<STRIDE;f++)h=31*h+Float.floatToRawIntBits(input[offset+f]);
            h^=h>>>16;h*=0x7feb352d;h^=h>>>15;h*=0x846ca68b;h^=h>>>16;int slot=h&(capacity-1);
            while(table[slot]!=0&&!equal(input,offset,unique,(table[slot]-1)*STRIDE))slot=(slot+1)&(capacity-1);
            if(table[slot]==0){
                System.arraycopy(input,offset,unique,used*STRIDE,STRIDE);
                table[slot]=++used;
            }
            indices[i]=table[slot]-1;
        }
        // Keep ordinary vertex arrays if indexing would increase buffer size.
        if((long)used*STRIDE+count>=input.length)return new Packed(input,null,bounds);
        return new Packed(Arrays.copyOf(unique,used*STRIDE),indices,bounds);
    }
    static boolean equal(float[] a,int i,float[] b,int j){
        for(int k=0;k<STRIDE;k++)if(Float.floatToRawIntBits(a[i+k])!=Float.floatToRawIntBits(b[j+k]))return false;
        return true;
    }
    static final class Frustum {
        final double[] planes=new double[24];
        /** OpenGL column-major view-projection matrix, clip range -w..w. */
        void set(float[] m){
            for(int axis=0;axis<3;axis++)for(int side=0;side<2;side++){
                int base=(axis*2+side)*4,sign=side==0?1:-1;
                for(int i=0;i<4;i++)planes[base+i]=(double)m[i*4+3]+sign*(double)m[i*4+axis];
            }
        }
        boolean box(Bounds b,double x,double y,double z){
            if(b==null)return false;
            for(int i=0;i<24;i+=4){
                double a=planes[i],c=planes[i+1],d=planes[i+2];
                double px=x+(a>=0?b.x1:b.x0),py=y+(c>=0?b.y1:b.y0),pz=z+(d>=0?b.z1:b.z0);
                double v=a*px+c*py+d*pz+planes[i+3];
                // Conservative margin for float shader transforms, including large offsets.
                double tolerance=1e-6*(Math.abs(a*px)+Math.abs(c*py)+Math.abs(d*pz)+Math.abs(planes[i+3])+1);
                if(v < -tolerance)return false;
            }return true;
        }
        boolean sphere(Bounds b,double x,double y,double z){
            if(b==null)return false;
            for(int i=0;i<24;i+=4){
                double a=planes[i],c=planes[i+1],d=planes[i+2];
                double r=b.radius*Math.sqrt(a*a+c*c+d*d);
                double v=a*x+c*y+d*z+planes[i+3]+r;
                double tolerance=1e-6*(Math.abs(a*x)+Math.abs(c*y)+Math.abs(d*z)+Math.abs(planes[i+3])+r+1);
                if(v < -tolerance)return false;
            }return true;
        }
    }
    private Render06(){}
}
