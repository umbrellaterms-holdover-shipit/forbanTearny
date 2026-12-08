package maritime;

import java.util.*;
public final class Render06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static void same(float[] input,Render06.Packed p){
        check(p.count()*18==input.length,"count");
        for(int i=0;i<input.length;i++)check(Float.floatToRawIntBits(input[i])==Float.floatToRawIntBits(p.attribute(i/18,i%18)),"exact attribute stream");
    }
    static Render06.Bounds box(float x,float y,float z){return new Render06.Bounds(x,y,z,x+.2f,y+.2f,z+.2f,2);}
    public static void main(String[] args){
        float[] grid=new float[18*6000];
        for(int i=0;i<6000;i++){int k=i%1000;grid[i*18]=k;grid[i*18+3]=k%5;grid[i*18+8]=1;}
        var p=Render06.pack(grid);same(grid,p);check(p.indices()!=null&&p.vertices().length==18000,"share complete vertices");
        float[] distinct=new float[18*30];for(int i=0;i<30;i++)distinct[i*18+17]=i;
        var q=Render06.pack(distinct);same(distinct,q);check(q.indices()==null,"no savings fallback");
        float[] seams=new float[18*12];for(int i=0;i<12;i++){seams[i*18+6]=i%2;seams[i*18+14]=i%3;seams[i*18+17]=i%4==0?-0f:0f;}
        same(seams,Render06.pack(seams));
        check(Render06.pack(new float[0]).bounds()==null,"empty bounds");
        var f=new Render06.Frustum();float[] m={1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};f.set(m);
        check(f.box(box(0,0,0),0,0,0),"visible box");
        for(int axis=0;axis<3;axis++)for(int side:new int[]{-1,1}){
            double x=axis==0?side*3:0,y=axis==1?side*3:0,z=axis==2?side*3:0;
            check(!f.box(box(0,0,0),x,y,z),"reject each plane");
        }
        check(f.box(box(.95f,0,0),0,0,0),"intersecting boundary");
        check(f.sphere(box(0,0,0),2,0,0)&&!f.sphere(box(0,0,0),5,0,0),"rotation-independent sphere");
        // Perspective, near=1, far=10, vertical FOV 90, camera faces -Z.
        f.set(new float[]{1,0,0,0,0,1,0,0,0,0,-11f/9,-1,0,0,-20f/9,0});
        check(f.box(box(0,0,-5),0,0,0),"perspective visible");
        check(!f.box(box(0,0,2),0,0,0)&&!f.box(box(0,0,-12),0,0,0),"behind/far");
        check(!f.box(box(8,0,-5),0,0,0)&&f.box(box(4.9f,0,-5),0,0,0),"perspective sides");
        System.out.println("Render06 exact attributes, fallback and frustum checks passed; "+(grid.length*4L)+" -> "+p.bytes()+" buffer bytes.");
    }
}
