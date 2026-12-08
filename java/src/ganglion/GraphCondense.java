package ganglion;

import java.io.IOException;
import java.util.*;

/** Conservative compression of locally initialized Dense subgraphs.
 * Never edit locked, shared, callable, temporal or external boundaries. */
final class GraphCondense {
    record Sample(String id,int channels,float[] rows){}
    record Result(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Set<String> removed,
                  long before,long after,double similarity,String method){}
    static final int MAX_ROWS=96,MAX_CHANNELS=128,MAX_PASSES=12;
    static Map<String,Sample> sample(Engine.Frame f,Set<String> inputs){
        Map<String,Sample> out=new HashMap<>();
        for(var entry:f.shapes().entrySet()){
            String id=entry.getKey();if(!inputs.contains(id))continue;int[] shape=entry.getValue();float[] v=f.values().get(id);
            if(v==null||shape.length==0||f.errors().containsKey(id))continue;
            int c=shape[shape.length-1];if(c<1||c>MAX_CHANNELS||v.length%c!=0)continue;
            int rows=v.length/c,n=Math.min(rows,MAX_ROWS);float[] x=new float[n*c];
            for(int i=0;i<n;i++)System.arraycopy(v,(int)((long)i*rows/n)*c,x,i*c,c);
            out.put(id,new Sample(id,c,x));
        }
        return out;
    }
    static boolean plain(Engine.Node n){
        return Set.of("Dense","Conv1D","Conv2D").contains(n.kind())&&n.input()!=null&&n.extraInputs().isEmpty()
            &&n.learning().reward()==null&&n.learning().mutation()==null;
    }
    static boolean plain(Engine.Node n,Map<String,Engine.Node> index){
        if(plain(n))return true;
        var bus=index.get(Engine.refNode(n.learning().reward()));
        return GraphReward.mixer(bus)&&bus.extraInputs().isEmpty()&&plain(n.learn(n.learning().reward(null)));
    }
    static boolean references(Engine.Node n,String id){
        return Objects.equals(n.input(),id)||n.extraInputs().contains(id)
            
            ||Objects.equals(Engine.refNode(n.learning().reward()),id)
            ||Objects.equals(Engine.refNode(n.learning().mutation()),id);
    }
    static boolean dataOnly(List<Engine.Node> nodes,String id){
        for(var n:nodes)if(Objects.equals(Engine.refNode(n.learning().reward()),id)
            ||Objects.equals(Engine.refNode(n.learning().mutation()),id))return false;
        return true;
    }
    static LinearLayer dense(int c,int u,float[] w)throws IOException{
        return new LinearLayer(new LinearLayer.Spec("Dense",c,u,1,new int[]{u}),w);
    }
    static float[] fuse(LinearLayer a,LinearLayer b){
        int c=a.channels*a.taps,h=a.units,o=b.units;float[] w=new float[(c+1)*o];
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
    record Batch(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Set<String> removed,
                 long savedOps,long savedParameters,double minimumSimilarity,int reductions){}
    static Batch batch(List<Engine.Node> original,Map<String,LinearLayer> originalWeights,
                       Set<String> selection,Set<String> protectedIds,List<Map<String,Sample>> history,
                       double minimum,String optimize,int limit)throws IOException{
        List<Engine.Node> nodes=original;Map<String,LinearLayer> weights=new HashMap<>(originalWeights),changed=new HashMap<>();
        Set<String> removed=new HashSet<>(),protect=new HashSet<>(protectedIds);
        int count=0;long ops=0,parameters=0;double similarity=1;
        for(int i=0;i<Math.min(MAX_PASSES,Math.max(1,limit));i++){
            Result r=prune(nodes,weights,selection,protect,history,minimum,optimize.equals("Prune"));
            Result compress=attempt(nodes,weights,selection,protect,history,minimum,optimize.equals("Prune")?"Nodes":optimize);
            if(compress!=null&&better(compress,r,optimize.equals("Prune")?"Nodes":optimize))r=compress;
            if(!optimize.equals("Nodes")&&!optimize.equals("Prune")){
                Result factor=GraphFactor.attempt(nodes,weights,selection,protect,history,minimum);
                if(factor!=null&&better(factor,r,optimize))r=factor;
            }
            if(r==null)break;
            Set<String> affected=new HashSet<>(r.removed());affected.addAll(r.weights().keySet());
            for(String id:affected){LinearLayer old=weights.get(id);if(old!=null)parameters+=old.weights.length;}
            for(var l:r.weights().values())parameters-=l.weights.length;
            ops+=r.before()-r.after();nodes=r.nodes();weights.putAll(r.weights());changed.putAll(r.weights());
            for(String id:r.removed()){weights.remove(id);changed.remove(id);}
            removed.addAll(r.removed());protect.addAll(affected);count++;similarity=Math.min(similarity,r.similarity());
        }
        return count==0?null:new Batch(nodes,Map.copyOf(changed),Set.copyOf(removed),ops,parameters,similarity,count);
    }
    /** A graph with explicit output roots has a meaningful liveness boundary.
     * Unconnected trainable leaves outside it are dead computations, not low activity. */
    static Set<String> live(List<Engine.Node> nodes,Set<String> protectedIds){
        Set<String> roots=new HashSet<>(protectedIds);
        boolean explicit=nodes.stream().anyMatch(n->Set.of("Observe","Mixer","Muscle Output").contains(n.kind())
            ||n.kind().equals("WAV")&&n.input()!=null);
        if(!explicit)return GraphFixer.index(nodes).keySet();
        for(var n:nodes)if(!Engine.trainable(n.kind()))roots.add(n.id());
        Map<String,Engine.Node> index=GraphFixer.index(nodes);
        ArrayDeque<String> pending=new ArrayDeque<>(roots);Set<String> seen=new HashSet<>();
        while(!pending.isEmpty()){
            String id=pending.removeFirst();if(!seen.add(id))continue;
            var n=index.get(id);if(n==null)continue;
            if(n.input()!=null)pending.add(n.input());pending.addAll(n.extraInputs());
            for(String ref:new String[]{n.learning().reward(),n.learning().mutation()})if(ref!=null)pending.add(Engine.refNode(ref));
        }
        return seen;
    }
    static Result prune(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Set<String> selection,
                        Set<String> protectedIds,List<Map<String,Sample>> history,double minimum,boolean allowDead)throws IOException{
        Set<String> live=live(nodes,protectedIds);Result best=null;var index=GraphFixer.index(nodes);
        for(var n:nodes){
            if(!plain(n,index)||protectedIds.contains(n.id())||!selection.isEmpty()&&!selection.contains(n.id()))continue;
            LinearLayer l=weights.get(n.id());if(l==null||!l.kind.equals(n.kind())||l.units!=n.units())continue;
            long ops=(long)l.channels*l.units*l.taps;
            var consumers=nodes.stream().filter(other->references(other,n.id())).toList();
            if(allowDead&&!live.contains(n.id())&&consumers.isEmpty()){
                var next=GraphPrune.remove(nodes,Set.of(n.id())).nodes();
                var candidate=new Result(next,Map.of(),Set.of(n.id()),ops,0,1,"Dead branch");
                if(better(candidate,best,"Compute"))best=candidate;
                continue;
            }
            // Bypass only a shape-preserving Dense operation; no implicit
            // convolution reshapes, memory changes, or reward-edge rewrites.
            if(!l.kind.equals("Dense")||l.channels!=l.units||l.channels>MAX_CHANNELS||consumers.isEmpty()
                ||!dataOnly(nodes,n.id())||Engine.argumentRoot(n.id(),GraphFixer.index(nodes))!=null)continue;
            if(consumers.stream().anyMatch(c->Objects.equals(c.input(),n.input())||c.extraInputs().contains(n.input())
                ||protectedIds.contains(c.id())))continue;
            double score=identityScore(l,rows(history,n.input(),l.channels,1));
            if(score<minimum)continue;
            ArrayList<Engine.Node> next=new ArrayList<>();
            for(var other:nodes){
                if(other.id().equals(n.id()))continue;
                if(Objects.equals(other.input(),n.id()))other=other.wire(n.input());
                if(other.extraInputs().contains(n.id()))other=other.extras(other.extraInputs().stream().map(id->id.equals(n.id())?n.input():id).toList());
                next.add(other);
            }
            var candidate=new Result(List.copyOf(next),Map.of(),Set.of(n.id()),ops,0,score,"Validated bypass");
            if(better(candidate,best,"Compute"))best=candidate;
        }
        return best;
    }
    static double identityScore(LinearLayer l,float[] observed)throws IOException{
        int c=l.channels;double score=1;Random rng=new Random(891);
        for(double scale:new double[]{.01,.1,1,4}){
            float[] x=new float[c*16];for(int i=0;i<x.length;i++)x[i]=(float)(scale*rng.nextGaussian());
            score=Math.min(score,similarity(x,l.evaluate(x,new LinearLayer.Spec("Dense",c,c,16,new int[]{16,c})).values()));
        }
        if(observed.length>0)score=Math.min(score,similarity(observed,eval(observed,c,l)));
        return score;
    }
    /** Reconstruct a removed output channel in kernel space and transfer its
     * contribution into every downstream tap. No spatial flattening. */
    static LinearLayer[] kernelNarrow(LinearLayer a,LinearLayer b)throws IOException{
        int h=a.units,k=h-1,o=b.units,d=a.channels*a.taps+1;
        if(k<1||b.channels!=h)return null;
        double least=Double.POSITIVE_INFINITY;int drop=0;
        for(int j=0;j<h;j++){
            double norm=0,impact=0;
            for(int i=0;i<d;i++){double v=a.weights[i*h+j];norm+=v*v;}
            for(int t=0;t<b.taps;t++)for(int q=0;q<o;q++){double v=b.weights[(t*h+j)*o+q];impact+=v*v;}
            if(norm*impact<least){least=norm*impact;drop=j;}
        }
        int[] keep=new int[k];for(int i=0,j=0;i<h;i++)if(i!=drop)keep[j++]=i;
        float[] aw=new float[d*k],bw=new float[(b.taps*k+1)*o];double[] coeff=new double[k],residual=new double[d];
        for(int i=0;i<d;i++){
            residual[i]=a.weights[i*h+drop];
            for(int j=0;j<k;j++)aw[i*k+j]=a.weights[i*h+keep[j]];
        }
        int sweeps=(int)Math.min(40,Math.max(1,2_000_000L/Math.max(1L,(long)d*k)));
        for(int s=0;s<sweeps;s++)for(int j=0;j<k;j++){
            double norm=1e-15,dot=0;
            for(int i=0;i<d;i++){double v=aw[i*k+j];norm+=v*v;dot+=v*residual[i];}
            double delta=dot/norm;coeff[j]+=delta;
            for(int i=0;i<d;i++)residual[i]-=delta*aw[i*k+j];
        }
        for(int t=0;t<b.taps;t++)for(int j=0;j<k;j++)for(int q=0;q<o;q++)
            bw[(t*k+j)*o+q]=(float)(b.weights[(t*h+keep[j])*o+q]+coeff[j]*b.weights[(t*h+drop)*o+q]);
        System.arraycopy(b.weights,b.taps*h*o,bw,b.taps*k*o,o);
        for(float w:bw)if(!Float.isFinite(w))return null;
        return new LinearLayer[]{new LinearLayer(new LinearLayer.Spec(a.kind,a.channels,k,1,new int[]{k}),aw),
            new LinearLayer(new LinearLayer.Spec(b.kind,k,o,1,new int[]{o}),bw)};
    }
    static float[] pairOutput(LinearLayer a,LinearLayer b,float[] x,int rows)throws IOException{
        var mid=a.evaluate(x,new LinearLayer.Spec(a.kind,a.channels,a.units,rows,shape(a.kind,rows,a.units)));
        return b.evaluate(mid.values(),new LinearLayer.Spec(b.kind,b.channels,b.units,rows,shape(a.kind,rows,b.units))).values();
    }
    static double kernelScore(LinearLayer a,LinearLayer b,LinearLayer[] candidate,float[] observed)throws IOException{
        double score=1;Random rng=new Random(0xC0FFEE);
        for(double scale:new double[]{0,.1,1,4}){
            int rows=16;float[] x=new float[rows*a.channels];
            for(int i=0;i<x.length;i++)x[i]=(float)(scale*rng.nextGaussian());
            score=Math.min(score,similarity(pairOutput(a,b,x,rows),pairOutput(candidate[0],candidate[1],x,rows)));
        }
        if(a.kind.equals("Dense")&&b.kind.equals("Dense")&&observed.length>0){
            int rows=observed.length/a.channels;
            score=Math.min(score,similarity(pairOutput(a,b,observed,rows),pairOutput(candidate[0],candidate[1],observed,rows)));
        }
        return score;
    }
    static boolean compatiblePair(Engine.Node a,Engine.Node b){
        if(b.kind().equals("Dense"))return true;
        if(b.kind().equals("Conv1D"))return a.kind().equals("Conv1D");
        if(b.kind().equals("Conv2D")&&a.kind().equals("Conv2D")){
            var x=SurfaceArt.config(a);var y=SurfaceArt.config(b);
            return x.width()==y.width()&&x.height()==y.height();
        }
        return false;
    }
    static Result attempt(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Set<String> selection,
                          Set<String> protectedIds,List<Map<String,Sample>> history,double minimum,String optimize)throws IOException{
        Map<String,Engine.Node> index=GraphFixer.index(nodes);
        Result best=null;
        for(Engine.Node b:nodes){
            if(!plain(b,index)||protectedIds.contains(b.id())||!dataOnly(nodes,b.id())||Engine.argumentRoot(b.id(),index)!=null)continue;
            Engine.Node a=index.get(b.input());
            if(a==null||!plain(a,index)||!compatiblePair(a,b)||protectedIds.contains(a.id())||!dataOnly(nodes,a.id()))continue;
            if(!selection.isEmpty()&&(!selection.contains(a.id())||!selection.contains(b.id())))continue;
            if(nodes.stream().anyMatch(n->!n.id().equals(b.id())&&references(n,a.id())))continue;
            LinearLayer la=weights.get(a.id()),lb=weights.get(b.id());
            if(la==null||lb==null||!la.kind.equals(a.kind())||!lb.kind.equals(b.kind())
                ||la.units!=lb.channels||la.units!=a.units()||lb.units!=b.units())continue;
            int c=la.channels,h=la.units,o=lb.units;
            if(c>MAX_CHANNELS||h>MAX_CHANNELS||o>MAX_CHANNELS)continue;
            long before=(long)c*h*la.taps+(long)h*o*lb.taps,fused=(long)c*o*la.taps;
            float[] test=rows(history,a.input(),c,1),train=rows(history,a.input(),c,0);
            if(lb.kind.equals("Dense")&&fused<before&&((long)c*la.taps+1)*o<la.weights.length+lb.weights.length){
                LinearLayer candidate=new LinearLayer(new LinearLayer.Spec(la.kind,c,o,1,new int[]{o}),fuse(la,lb));
                // Analytic fusion is valid for all inputs in real arithmetic;
                // also test float behavior on held-out and deterministic probes.
                double score=fusionScore(la,lb,candidate,test);
                if(score>=minimum){
                    var next=new ArrayList<Engine.Node>();
                    for(var n:nodes)if(!n.id().equals(a.id()))next.add(n.id().equals(b.id())?new Engine.Node(b.id(),a.kind(),b.x(),b.y(),b.units(),a.activation(),a.file(),a.ingest(),a.input(),false,b.learning(),a.extraInputs(),b.width(),b.height()):n);
                    Result result=new Result(List.copyOf(next),Map.of(b.id(),candidate),Set.of(a.id()),before,fused,score,"Linear fusion");
                    if(better(result,best,optimize))best=result;
                }
            }
            if(!optimize.equals("Nodes")&&h>1){
                LinearLayer[] candidate=kernelNarrow(la,lb);
                if(candidate!=null){
                    double score=kernelScore(la,lb,candidate,test);
                    if(score>=minimum){
                        var next=new ArrayList<Engine.Node>();
                        for(var n:nodes)next.add(n.id().equals(a.id())?n.config(h-1,n.activation(),n.file(),n.ingest()):n);
                        Result result=new Result(List.copyOf(next),Map.of(a.id(),candidate[0],b.id(),candidate[1]),Set.of(),
                            before,(long)c*(h-1)*la.taps+(long)(h-1)*o*lb.taps,score,"Kernel channel distillation");
                        if(better(result,best,optimize))best=result;
                    }
                }
            }
            if(la.kind.equals("Dense")&&lb.kind.equals("Dense")&&!optimize.equals("Nodes")&&history.size()>=4&&test.length/c>=8&&h>1){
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
    static int[] shape(String kind,int rows,int units){
        return kind.equals("Conv2D")?new int[]{4,rows/4,units}:new int[]{rows,units};
    }
    static double fusionScore(LinearLayer a,LinearLayer b,LinearLayer merged,float[] observed)throws IOException{
        int c=a.channels,h=a.units,o=b.units,rows=16;
        float[] x=new float[rows*c];Random rng=new Random(42);
        for(int i=0;i<x.length;i++)x[i]=(float)rng.nextGaussian();
        var middle=a.evaluate(x,new LinearLayer.Spec(a.kind,c,h,rows,shape(a.kind,rows,h)));
        var original=b.evaluate(middle.values(),new LinearLayer.Spec("Dense",h,o,rows,shape(a.kind,rows,o)));
        var candidate=merged.evaluate(x,new LinearLayer.Spec(a.kind,c,o,rows,shape(a.kind,rows,o)));
        double score=similarity(original.values(),candidate.values());
        if(a.kind.equals("Dense")&&observed.length>0){
            int n=observed.length/c;
            var hidden=a.evaluate(observed,new LinearLayer.Spec("Dense",c,h,n,new int[]{n,h}));
            var teacher=b.evaluate(hidden.values(),new LinearLayer.Spec("Dense",h,o,n,new int[]{n,o}));
            var student=merged.evaluate(observed,new LinearLayer.Spec("Dense",c,o,n,new int[]{n,o}));
            score=Math.min(score,similarity(teacher.values(),student.values()));
        }
        return score;
    }
    static boolean better(Result a,Result b,String optimize){
        if(b==null)return true;
        if((optimize.equals("Nodes")||optimize.equals("Prune"))&&a.removed().size()!=b.removed().size())return a.removed().size()>b.removed().size();
        return a.before()-a.after()>b.before()-b.after();
    }
}
