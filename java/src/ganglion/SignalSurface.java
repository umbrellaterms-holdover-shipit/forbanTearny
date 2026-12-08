package ganglion;

import java.util.*;
final class SignalSurface {
    static final int ROWS=16,COLS=64,MAX_FILTERS=16,MAX_INPUTS=4;
    static float at(float[] v,double p){p=Math.max(0,Math.min(v.length-1,p));int i=(int)p;return (float)(v[i]+((double)v[Math.min(v.length-1,i+1)]-v[i])*(p-i));}
    static double coord(float x){return (Math.max(-1,Math.min(1,x))+1.0)*.5;}
    static Engine.Tensor pack(List<float[]> parts){
        float[] v=new float[ROWS*COLS];for(int k=0;k<parts.size();k++){float[] p=parts.get(k);int lo=k*ROWS/parts.size()*COLS,hi=(k+1)*ROWS/parts.size()*COLS;for(int i=lo;i<hi;i++)v[i]=at(p,(double)(i-lo)*(p.length-1)/Math.max(1,hi-lo-1));}return new Engine.Tensor(v,new int[]{ROWS,COLS,1});
    }
    static Engine.Tensor combine(String kind,List<float[]> parts,List<int[]> dims){
        if(kind.equals("Conv2D"))return pack(parts);
        if(kind.equals("Dense")&&dims.stream().allMatch(d->d.length==1)){int size=0;for(float[] v:parts)size+=Math.min(512,v.length);float[] out=new float[size];int off=0;for(float[] v:parts){int n=Math.min(512,v.length);for(int j=0;j<n;j++)out[off+j]=at(v,(double)j*(v.length-1)/Math.max(1,n-1));off+=n;}return new Engine.Tensor(out,new int[]{size});}
        int rows=1,width=0;int[] counts=new int[parts.size()],widths=new int[parts.size()];
        for(int i=0;i<parts.size();i++){int[] d=dims.get(i);int c=d.length==1?1:d[d.length-1];counts[i]=c;widths[i]=Math.min(c,16);width+=widths[i];rows=Math.max(rows,parts.get(i).length/c);}
        rows=Math.min(rows,256);float[] out=new float[rows*width];
        for(int i=0,off=0;i<parts.size();off+=widths[i],i++){float[] v=parts.get(i);int c=counts[i],n=v.length/c;for(int row=0;row<rows;row++){double p=(double)row*(n-1)/Math.max(1,rows-1);int x=(int)p,y=Math.min(n-1,x+1);for(int j=0;j<widths[i];j++){int ch=j*c/widths[i];out[row*width+off+j]=(float)(v[x*c+ch]+((double)v[y*c+ch]-v[x*c+ch])*(p-x));}}}
        return new Engine.Tensor(out,new int[]{rows,width});
    }
    static float cell(float[] v,int[] d,int y,int x,int f){return v[(y*d[1]+x)*d[2]+f];}
    static float bilinear(float[] v,int[] d,double x,double y,int f){double px=x*(d[1]-1),py=y*(d[0]-1);int a=(int)px,b=(int)py,c=Math.min(d[1]-1,a+1),e=Math.min(d[0]-1,b+1);double t=px-a,u=py-b;return (float)((1-u)*((1-t)*cell(v,d,b,a,f)+t*cell(v,d,b,c,f))+u*((1-t)*cell(v,d,e,a,f)+t*cell(v,d,e,c,f)));}
    static float[] transfer(float[] v,int[] vd,float[] in,int[] shape){float[] out=new float[in.length];int c=shape.length>1?shape[shape.length-1]:1;for(int i=0;i<out.length;i++){double x=coord(in[i]);if(vd!=null&&vd.length==3){int j=c>1?(i/c)*c+(i%c+1)%c:(i+1)%in.length;out[i]=bilinear(v,vd,x,coord(in[j]),i%vd[2]);}else out[i]=at(v,x*(v.length-1));}return out;}
    static void convolution(float[] in,int rows,int cols,int channels,int filters,float[] w,float[] out){int bias=9*channels*filters;for(int y=0;y<rows;y++)for(int x=0;x<cols;x++){int dst=(y*cols+x)*filters;System.arraycopy(w,bias,out,dst,filters);for(int dy=-1;dy<=1;dy++){int sy=y+dy;if(sy<0||sy>=rows)continue;for(int dx=-1;dx<=1;dx++){int sx=x+dx;if(sx<0||sx>=cols)continue;int src=(sy*cols+sx)*channels,k=((dy+1)*3+dx+1)*channels*filters;for(int c=0;c<channels;c++)for(int j=0;j<filters;j++)out[dst+j]+=in[src+c]*w[k+c*filters+j];}}}}
}
