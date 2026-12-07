package chatterbox;
import java.util.*;

/** Pure numerical step. No JavaFX objects. All coordinates are world units. */
final class GraphForces {
    record Settings(double repel,double hubs,double springs,double spacing,double damping,double padding,boolean wrap){}
    record Bounds(double left,double top,double right,double bottom){double width(){return right-left;}double height(){return bottom-top;}}
    record State(DocumentGraph.Layout layout,Map<String,DocumentGraph.Point> velocity,Bounds bounds){}
    static final DocumentGraph.Point ZERO=new DocumentGraph.Point(0,0);
    static final double UNIT=300;
    static double charge(int degree,double hubs){return 1+hubs*Math.sqrt(degree);}
    static double wrap(double value,double min,double max){double length=max-min;if(length<=0)return value;return min+((value-min)%length+length)%length;}
    static Bounds envelope(List<DocumentGraph.Box> boxes,int[] degree,Settings s,Bounds fallback){
        double l=Double.POSITIVE_INFINITY,t=l,r=Double.NEGATIVE_INFINITY,b=r;for(int i=0;i<boxes.size();i++)if(degree[i]>0){var x=boxes.get(i);l=Math.min(l,x.x());t=Math.min(t,x.y());r=Math.max(r,x.x()+x.width());b=Math.max(b,x.y()+x.height());}
        double pad=s.spacing*Math.max(.25,s.padding);if(!Double.isFinite(l)){if(fallback!=null)return fallback;double half=Math.max(600,s.spacing*Math.sqrt(Math.max(1,boxes.size())));double cx=0,cy=0;for(var x:boxes){cx+=x.cx();cy+=x.cy();}cx/=Math.max(1,boxes.size());cy/=Math.max(1,boxes.size());return new Bounds(cx-half-pad,cy-half-pad,cx+half+pad,cy+half+pad);}return new Bounds(l-pad,t-pad,r+pad,b+pad);
    }
    static State step(DocumentGraph.Layout layout,Map<String,DocumentGraph.Point> velocity,Settings s,Bounds fallback){
        return step(layout,velocity,s,fallback,Set.of());
    }
    static State step(DocumentGraph.Layout layout,Map<String,DocumentGraph.Point> velocity,Settings s,Bounds fallback,Set<String> selected){
        var boxes=layout.boxes();int n=boxes.size();var index=new HashMap<String,Integer>();for(int i=0;i<n;i++)index.put(boxes.get(i).doc().path(),i);
        // One undirected spring per distinct pair; degree measures distinct neighbors, not repeated mentions.
        var pairs=new HashSet<Long>();int[] degree=new int[n];BitSet[] linked=new BitSet[n];for(int i=0;i<n;i++)linked[i]=new BitSet();for(var w:layout.wires()){int i=index.get(w.edge().from()),j=index.get(w.edge().to());if(i==j)continue;long key=((long)Math.min(i,j)<<32)|(Math.max(i,j)&0xffffffffL);if(pairs.add(key)){degree[i]++;degree[j]++;linked[Math.min(i,j)].set(Math.max(i,j));}}
        double[] x=new double[n],y=new double[n],fx=new double[n],fy=new double[n],q=new double[n];for(int i=0;i<n;i++){x[i]=boxes.get(i).cx();y[i]=boxes.get(i).cy();q[i]=charge(degree[i],s.hubs);}
        for(int i=0;i<n;i++)for(int j=i+1;j<n;j++){double dx=x[j]-x[i],dy=y[j]-y[i];if(Math.abs(dx)+Math.abs(dy)<1e-7){dx=((i+j)%2==0?1:-1);dy=.5;}double d=Math.hypot(dx,dy),u=d/UNIT;// Direct links replace general pairwise repulsion with their spring; overlap prevention remains independent.
            double f=linked[i].get(j)?0:s.repel*q[i]*q[j]*.012/(u*u+.25);double ax=f*dx/d,ay=f*dy/d;var a=boxes.get(i);var b=boxes.get(j);double px=(a.width()+b.width())/2+18-Math.abs(dx),py=(a.height()+b.height())/2+18-Math.abs(dy);if(px>0&&py>0){if(px<py)ax+=Math.copySign(.16*px/UNIT,dx);else ay+=Math.copySign(.16*py/UNIT,dy);}fx[i]-=ax;fy[i]-=ay;fx[j]+=ax;fy[j]+=ay;}
        for(long key:pairs){int i=(int)(key>>>32),j=(int)key;double dx=x[j]-x[i],dy=y[j]-y[i],d=Math.max(1e-6,Math.hypot(dx,dy));double boost=selected.contains(boxes.get(i).doc().path())||selected.contains(boxes.get(j).doc().path())?10:1;double f=.025*s.springs*(d-s.spacing)/UNIT*boost;fx[i]+=f*dx/d;fy[i]+=f*dy/d;fx[j]-=f*dx/d;fy[j]-=f*dy/d;}
        var positions=new LinkedHashMap<String,DocumentGraph.Point>();var nextVelocity=new LinkedHashMap<String,DocumentGraph.Point>();for(int i=0;i<n;i++){var b=boxes.get(i);String id=b.doc().path();var v=velocity.getOrDefault(id,ZERO);double vx=(v.x()+fx[i]*UNIT)*s.damping,vy=(v.y()+fy[i]*UNIT)*s.damping;double speed=Math.hypot(vx,vy);if(speed>60){vx*=60/speed;vy*=60/speed;}positions.put(id,new DocumentGraph.Point(b.x()+vx,b.y()+vy));nextVelocity.put(id,new DocumentGraph.Point(vx,vy));}
        var moved=DocumentGraph.reposition(layout,positions);Bounds bounds=envelope(moved.boxes(),degree,s,fallback);if(s.wrap){boolean changed=false;for(int i=0;i<n;i++)if(degree[i]==0){var b=moved.boxes().get(i);double cx=b.cx(),cy=b.cy();double wx=cx<bounds.left||cx>bounds.right?wrap(cx,bounds.left,bounds.right):cx,wy=cy<bounds.top||cy>bounds.bottom?wrap(cy,bounds.top,bounds.bottom):cy;if(wx!=cx||wy!=cy){positions.put(b.doc().path(),new DocumentGraph.Point(wx-b.width()/2,wy-b.height()/2));changed=true;}}if(changed)moved=DocumentGraph.reposition(moved,positions);}
        return new State(moved,Map.copyOf(nextVelocity),bounds);
    }
}
