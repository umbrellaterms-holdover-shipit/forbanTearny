package ganglion;

import java.io.IOException;
import java.util.*;

/** Conservative compression of locally initialized Dense subgraphs.
 * Never edit locked, shared, callable, temporal or external boundaries. */
final class GraphCondense {
    record Sample(String id,int channels,float[] rows){}
    record Result(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Set<String> removed,
                  long before,long after,double similarity,String method){}
    static final int MAX_ROWS=96,MAX_CHANNELS=128;
    static Map<String,Sample> sample(Engine.Frame f){
        Map<String,Sample> out=new HashMap<>();
        for(var entry:f.shapes().entrySet()){
            String id=entry.getKey();int[] shape=entry.getValue();float[] v=f.values().get(id);
            if(v==null||shape.length==0||f.errors().containsKey(id))continue;
            int c=shape[shape.length-1];if(c<1||c>MAX_CHANNELS||v.length%c!=0)continue;
            int rows=v.length/c,n=Math.min(rows,MAX_ROWS);float[] x=new float[n*c];
            for(int i=0;i<n;i++)System.arraycopy(v,(int)((long)i*rows/n)*c,x,i*c,c);
            out.put(id,new Sample(id,c,x));
        }
        return out;
    }
    static boolean plain(Engine.Node n){
        return n.kind().equals("Dense")&&n.input()!=null&&n.extraInputs().isEmpty()
            &&n.function()==null&&n.learning().reward()==null&&n.learning().mutation()==null;
    }
    static boolean references(Engine.Node n,String id){
        return Objects.equals(n.input(),id)||n.extraInputs().contains(id)
            ||Objects.equals(Engine.refNode(n.function()),id)
            ||Objects.equals(Engine.refNode(n.learning().reward()),id)
            ||Objects.equals(Engine.refNode(n.learning().mutation()),id);
    }
    static boolean dataOnly(List<Engine.Node> nodes,String id){
        for(var n:nodes)if(Objects.equals(Engine.refNode(n.function()),id)
            ||Objects.equals(Engine.refNode(n.learning().reward()),id)
            ||Objects.equals(Engine.refNode(n.learning().mutation()),id))return false;
        return true;
    }
    static LinearLayer dense(int c,int u,float[] w)throws IOException{
        return new LinearLayer(new LinearLayer.Spec("Dense",c,u,1,new int[]{u}),w);
    }
    static float[] fuse(LinearLayer a,LinearLayer b){
        int c=a.channels,h=a.units,o=b.units;float[] w=new float[(c+1)*o];
        for(int i=0;i<=c;i++)for(int j=0;j<o;j++){
            double v=i==c?b.weights[h*o+j]:0;
            for(int k=0;k<h;k++)v+=(double)a.weights[i*h+k]*b.weights[k*o+j];
            w[i*o+j]=(float)v;
        }
        return w;
    }
    static float[] eval(float[] x,int c,LinearLayer l){
        int rows=x.length/c,o=l.units;float[] y=new float[rows*o];
        for(int r=0;r<rows;r++)for(int j=0;j<o;j++){
            double sum=l.weights[c*o+j];
            for(int i=0;i<c;i++)sum+=(double)x[r*c+i]*l.weights[i*o+j];
            y[r*o+j]=(float)sum;
        }
        return y;
    }
    static double similarity(float[] a,float[] b){
        if(a.length!=b.length||a.length==0)return 0;
        double diff=0,power=0;
        for(int i=0;i<a.length;i++){
            if(!Float.isFinite(a[i])||!Float.isFinite(b[i]))return 0;
            double d=(double)a[i]-b[i];diff+=d*d;power+=(double)a[i]*a[i];
        }
        return Math.max(0,1-Math.sqrt(diff/Math.max(power,a.length*1e-12)));
    }
    static float[] rows(List<Map<String,Sample>> history,String id,int c,int parity){
        ArrayList<float[]> parts=new ArrayList<>();int size=0;
        for(int i=parity;i<history.size();i+=2){
            Sample s=history.get(i).get(id);
            if(s!=null&&s.channels()==c){parts.add(s.rows());size+=s.rows().length;}
        }
        float[] out=new float[size];int at=0;
        for(float[] p:parts){System.arraycopy(p,0,out,at,p.length);at+=p.length;}
        return out;
    }
    /** Distill the teacher's outputs into a narrower hidden layer. Refit the
     * downstream weights with coordinate descent on training rows only. */
    static LinearLayer[] narrow(LinearLayer a,LinearLayer b,float[] x)throws IOException{
        int c=a.channels,h=a.units,o=b.units,k=h-1;
        if(k<1||x.length/c<Math.max(8,k))return null;
        float[] hidden=eval(x,c,a),target=eval(hidden,h,b);
        int n=x.length/c,drop=0;double least=Double.POSITIVE_INFINITY;
        for(int j=0;j<h;j++){
            double norm=0,impact=0;
            for(int r=0;r<n;r++)norm+=(double)hidden[r*h+j]*hidden[r*h+j];
            for(int t=0;t<o;t++)impact+=(double)b.weights[j*o+t]*b.weights[j*o+t];
            if(norm*impact<least){least=norm*impact;drop=j;}
        }
        float[] aw=new float[(c+1)*k],bw=new float[(k+1)*o];
        for(int i=0;i<=c;i++)for(int j=0,q=0;j<h;j++)if(j!=drop)aw[i*k+q++]=a.weights[i*h+j];
        for(int j=0,q=0;j<h;j++)if(j!=drop){System.arraycopy(b.weights,j*o,bw,q*o,o);q++;}
        System.arraycopy(b.weights,h*o,bw,k*o,o);
        LinearLayer na=dense(c,k,aw);float[] z=eval(x,c,na);
        // Centered coordinate updates with residual tracking, no matrix inversion.
        // Bound work so a compression attempt remains a usable interactive operation.
        int sweeps=(int)Math.min(12,Math.max(1,8_000_000L/Math.max(1L,(long)n*(k+1)*o)));
        float[] pred=eval(z,k,dense(k,o,bw));double[] residual=new double[pred.length];
        for(int i=0;i<pred.length;i++)residual[i]=(double)target[i]-pred[i];
        for(int s=0;s<sweeps;s++)for(int j=0;j<=k;j++){
            double denom=1e-8;for(int r=0;r<n;r++){double v=j==k?1:z[r*k+j];denom+=v*v;}
            for(int t=0;t<o;t++){
                double dot=0;for(int r=0;r<n;r++)dot+=(j==k?1:z[r*k+j])*residual[r*o+t];
                float old=bw[j*o+t],next=(float)(old+dot/denom);
                if(!Float.isFinite(next))return null;
                double delta=(double)next-old;bw[j*o+t]=next;
                for(int r=0;r<n;r++)residual[r*o+t]-=delta*(j==k?1:z[r*k+j]);
            }
        }
        return new LinearLayer[]{na,dense(k,o,bw)};
    }
    static Result attempt(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Set<String> selection,
                          Set<String> protectedIds,List<Map<String,Sample>> history,double minimum,String optimize)throws IOException{
        Map<String,Engine.Node> index=GraphFixer.index(nodes);
        Result best=null;
        for(Engine.Node b:nodes){
            if(!plain(b)||protectedIds.contains(b.id())||!dataOnly(nodes,b.id()))continue;
            Engine.Node a=index.get(b.input());
            if(a==null||!plain(a)||protectedIds.contains(a.id())||!dataOnly(nodes,a.id()))continue;
            if(!selection.isEmpty()&&(!selection.contains(a.id())||!selection.contains(b.id())))continue;
            if(nodes.stream().anyMatch(n->!n.id().equals(b.id())&&references(n,a.id())))continue;
            LinearLayer la=weights.get(a.id()),lb=weights.get(b.id());
            if(la==null||lb==null||!la.kind.equals("Dense")||!lb.kind.equals("Dense")
                ||la.units!=lb.channels||la.units!=a.units()||lb.units!=b.units())continue;
            int c=la.channels,h=la.units,o=lb.units;
            if(c>MAX_CHANNELS||h>MAX_CHANNELS||o>MAX_CHANNELS)continue;
            long before=(long)c*h+(long)h*o,fused=(long)c*o;
            float[] test=rows(history,a.input(),c,1),train=rows(history,a.input(),c,0);
            if(fused<before&&((long)c+1)*o<la.weights.length+lb.weights.length){
                LinearLayer candidate=dense(c,o,fuse(la,lb));
                // Analytic fusion is valid for all inputs in real arithmetic;
                // also test float behavior on held-out and deterministic probes.
                float[] probes=test;
                if(probes.length==0){probes=new float[c*16];Random rng=new Random(42);for(int j=0;j<probes.length;j++)probes[j]=(float)rng.nextGaussian();}
                double score=similarity(eval(eval(probes,c,la),h,lb),eval(probes,c,candidate));
                if(score>=minimum){
                    var next=new ArrayList<Engine.Node>();
                    for(var n:nodes)if(!n.id().equals(a.id()))next.add(n.id().equals(b.id())?n.wire(a.input()):n);
                    Result result=new Result(List.copyOf(next),Map.of(b.id(),candidate),Set.of(a.id()),before,fused,score,"Linear fusion");
                    if(better(result,best,optimize))best=result;
                }
            }
            if(!optimize.equals("Nodes")&&history.size()>=4&&test.length/c>=8&&h>1){
                LinearLayer[] candidate=narrow(la,lb,train);
                if(candidate!=null){
                    double score=similarity(eval(eval(test,c,la),h,lb),eval(eval(test,c,candidate[0]),h-1,candidate[1]));
                    if(score>=minimum){
                        var next=new ArrayList<Engine.Node>();
                        for(var n:nodes)next.add(n.id().equals(a.id())?n.config(h-1,n.activation(),n.file(),n.ingest()):n);
                        Result result=new Result(List.copyOf(next),Map.of(a.id(),candidate[0],b.id(),candidate[1]),Set.of(),before,(long)c*(h-1)+(long)(h-1)*o,score,"Channel pruning + distillation");
                        if(better(result,best,optimize))best=result;
                    }
                }
            }
        }
        return best;
    }
    static boolean better(Result a,Result b,String optimize){
        if(b==null)return true;
        if(optimize.equals("Nodes")&&a.removed().size()!=b.removed().size())return a.removed().size()>b.removed().size();
        return a.before()-a.after()>b.before()-b.after();
    }
}
