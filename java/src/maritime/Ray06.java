package maritime;

import java.util.*;

/** Local-coordinate triangle BVH. Original triangle order resolves exact ties. */
final class Ray06 {
    static final int LEAF=8;
    record Ray(double ox,double oy,double oz,double dx,double dy,double dz){}
    record Hit(int key,double distance,int triangle,int tested){}
    static final class Node {
        double x0=Double.POSITIVE_INFINITY,y0=x0,z0=x0,x1=Double.NEGATIVE_INFINITY,y1=x1,z1=x1;
        int start,end;Node left,right;
        void include(MaritimeAge.V p){
            x0=Math.min(x0,p.x());y0=Math.min(y0,p.y());z0=Math.min(z0,p.z());
            x1=Math.max(x1,p.x());y1=Math.max(y1,p.y());z1=Math.max(z1,p.z());
        }
        double entry(Ray r,double limit){
            double lo=.01,hi=limit,a,b;
            if(r.dx==0){if(r.ox<x0||r.ox>x1)return Double.POSITIVE_INFINITY;}
            else{a=(x0-r.ox)/r.dx;b=(x1-r.ox)/r.dx;lo=Math.max(lo,Math.min(a,b));hi=Math.min(hi,Math.max(a,b));}
            if(r.dy==0){if(r.oy<y0||r.oy>y1)return Double.POSITIVE_INFINITY;}
            else{a=(y0-r.oy)/r.dy;b=(y1-r.oy)/r.dy;lo=Math.max(lo,Math.min(a,b));hi=Math.min(hi,Math.max(a,b));}
            if(r.dz==0){if(r.oz<z0||r.oz>z1)return Double.POSITIVE_INFINITY;}
            else{a=(z0-r.oz)/r.dz;b=(z1-r.oz)/r.dz;lo=Math.max(lo,Math.min(a,b));hi=Math.min(hi,Math.max(a,b));}
            return lo<=hi+1e-9?lo:Double.POSITIVE_INFINITY;
        }
    }
    static final class Index {
        final List<MaritimeAge.Tri> triangles;
        final int[] order;
        final Node root;
        Index(List<MaritimeAge.Tri> triangles){
            this.triangles=List.copyOf(triangles);
            order=new int[triangles.size()];for(int i=0;i<order.length;i++)order[i]=i;
            root=order.length==0?null:build(0,order.length);
        }
        static double coordinate(MaritimeAge.V p,int axis){return axis==0?p.x():axis==1?p.y():p.z();}
        double centroid(int index,int axis){
            var t=triangles.get(index);return (coordinate(t.a(),axis)+coordinate(t.b(),axis)+coordinate(t.c(),axis))/3;
        }
        Node build(int start,int end){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            var n=new Node();n.start=start;n.end=end;
            for(int i=start;i<end;i++){var t=triangles.get(order[i]);n.include(t.a());n.include(t.b());n.include(t.c());}
            if(end-start<=LEAF)return n;
            double x=n.x1-n.x0,y=n.y1-n.y0,z=n.z1-n.z0;
            int axis=x>=y&&x>=z?0:y>=z?1:2;
            double split=axis==0?(n.x0+n.x1)*.5:axis==1?(n.y0+n.y1)*.5:(n.z0+n.z1)*.5;
            int lo=start,hi=end-1;
            while(lo<=hi){
                if(centroid(order[lo],axis)<split)lo++;
                else{int swap=order[lo];order[lo]=order[hi];order[hi--]=swap;}
            }
            // Avoid pathological recursion when centroids cluster.
            if(lo-start<(end-start)/8||end-lo<(end-start)/8)lo=start+(end-start)/2;
            if(lo==start||lo==end)lo=start+(end-start)/2;
            n.left=build(start,lo);n.right=build(lo,end);return n;
        }
        Hit cast(Ray ray,double limit){
            if(root==null||!Double.isFinite(root.entry(ray,limit)))return null;
            var s=new Search(ray,limit);visit(root,s);
            return s.index<0?null:new Hit(triangles.get(s.index).pick(),s.best,s.index,s.tested);
        }
        static final class Search{
            final Ray ray;double best;int index=-1,tested;
            Search(Ray ray,double limit){this.ray=ray;best=limit;}
        }
        void visit(Node n,Search s){
            if(n.left==null){
                for(int i=n.start;i<n.end;i++){
                    int k=order[i];s.tested++;double d=distance(s.ray,triangles.get(k));
                    if(d<s.best||(d==s.best&&s.index>=0&&k<s.index)){s.best=d;s.index=k;}
                }return;
            }
            double a=n.left.entry(s.ray,s.best),b=n.right.entry(s.ray,s.best);
            if(a<=b){
                if(Double.isFinite(a))visit(n.left,s);
                if(Double.isFinite(b)&&b<=s.best+1e-9)visit(n.right,s);
            }else{
                if(Double.isFinite(b))visit(n.right,s);
                if(Double.isFinite(a)&&a<=s.best+1e-9)visit(n.left,s);
            }
        }
    }
    // Same two-sided Moller-Trumbore test and near cutoff as the original picker.
    static double distance(Ray r,MaritimeAge.Tri t){
        var a=t.a();var b=t.b();var c=t.c();
        double ux=b.x()-a.x(),uy=b.y()-a.y(),uz=b.z()-a.z();
        double vx=c.x()-a.x(),vy=c.y()-a.y(),vz=c.z()-a.z();
        double px=r.dy*vz-r.dz*vy,py=r.dz*vx-r.dx*vz,pz=r.dx*vy-r.dy*vx;
        double det=ux*px+uy*py+uz*pz;
        if(Math.abs(det)<1e-9)return Double.POSITIVE_INFINITY;
        double tx=r.ox-a.x(),ty=r.oy-a.y(),tz=r.oz-a.z(),inv=1/det;
        double u=(tx*px+ty*py+tz*pz)*inv;
        if(u<0||u>1)return Double.POSITIVE_INFINITY;
        double qx=ty*uz-tz*uy,qy=tz*ux-tx*uz,qz=tx*uy-ty*ux;
        double v=(r.dx*qx+r.dy*qy+r.dz*qz)*inv;
        if(v<0||u+v>1)return Double.POSITIVE_INFINITY;
        double d=(vx*qx+vy*qy+vz*qz)*inv;
        return d>.01?d:Double.POSITIVE_INFINITY;
    }
    private Ray06(){}
}
