package maritime;

import java.util.*;

public final class Ray06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static MaritimeAge.V v(double x,double y,double z){return new MaritimeAge.V(x,y,z);}
    static MaritimeAge.Tri tri(double x,double y,double z,int key){
        return new MaritimeAge.Tri(v(x,y,z),v(x+.9,y,z),v(x,y+.9,z),0,key);
    }
    static Ray06.Ray ray(double x,double y,double z,double dx,double dy,double dz){return new Ray06.Ray(x,y,z,dx,dy,dz);}
    static void compare(Ray06.Index index,Ray06.Ray r,double limit){
        double best=limit;int expected=-1;
        for(int i=0;i<index.triangles.size();i++){
            double d=Ray06.distance(r,index.triangles.get(i));if(d<best){best=d;expected=i;}
        }
        var h=index.cast(r,limit);
        check(expected<0?h==null:h!=null&&h.triangle()==expected&&h.distance()==best&&h.key()==index.triangles.get(expected).pick(),"BVH differs from brute force");
    }
    public static void main(String[] args){
        var triangles=new ArrayList<MaritimeAge.Tri>();
        for(int z=0;z<8;z++)for(int y=0;y<32;y++)for(int x=0;x<32;x++)triangles.add(tri(x,y,z*2,triangles.size()+1));
        triangles.add(tri(0,0,0,99999)); // exact tie, first triangle wins
        var index=new Ray06.Index(triangles);
        compare(index,ray(.2,.2,-1,0,0,1),30);
        compare(index,ray(.2,.2,20,0,0,-1),30);
        compare(index,ray(.2,.2,-1,0,0,1),1);
        compare(index,ray(-5,-5,-1,0,0,1),30);
        compare(index,ray(.2,.2,0,1,0,0),30);
        compare(index,ray(.2,.2,-.005,0,0,1),30);
        var random=new Random(612);
        for(int i=0;i<600;i++)compare(index,ray(random.nextDouble()*40-4,random.nextDouble()*40-4,random.nextDouble()*30-7,
            random.nextDouble()-.5,random.nextDouble()-.5,random.nextDouble()-.5),48);
        var hit=index.cast(ray(15.2,17.2,-1,0,0,1),30);
        check(hit!=null&&hit.tested()<triangles.size()/100,"spatial pruning");
        check(new Ray06.Index(List.of()).cast(ray(0,0,0,0,0,1),10)==null,"empty mesh");
        System.out.println("Ray06: 606 brute-force comparisons passed; representative hit tested "+hit.tested()+" of "+triangles.size()+" triangles.");
    }
}
