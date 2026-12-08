package ganglion;

import java.io.IOException;
import java.util.*;

/** Rank-revealing compression of a single linear organ into a bottleneck.
 * The public tensor shape and output identity survive the rewrite. */
final class GraphFactor {
    static final int MAX_RANK=32;
    record Factor(LinearLayer first,LinearLayer second,double score,long before,long after){}
    static long ops(LinearLayer l){return (long)l.channels*l.taps*l.units;}
    static LinearLayer layer(String kind,int c,int u,float[] w)throws IOException{
        return new LinearLayer(new LinearLayer.Spec(kind,c,u,1,new int[]{u}),w);
    }
    static double score(float[] teacher,float[] student,int channels){
        double score=GraphCondense.similarity(teacher,student);
        if(teacher.length!=student.length||channels<1||teacher.length%channels!=0)return 0;
        // A high-energy channel must not hide errors in a quieter channel.
        double[] power=new double[channels],error=new double[channels];
        for(int i=0;i<teacher.length;i++){
            double t=teacher[i],d=t-student[i];power[i%channels]+=t*t;error[i%channels]+=d*d;
        }
        for(int i=0;i<channels;i++)score=Math.min(score,Math.max(0,1-Math.sqrt(error[i]/Math.max(power[i],teacher.length/(double)channels*1e-12))));
        return score;
    }
    static double validate(LinearLayer teacher,LinearLayer first,LinearLayer second,float[] observed)throws IOException{
        int c=teacher.channels,o=teacher.units;double result=1;Random random=new Random(0xFAB1E);
        for(double scale:new double[]{0,.05,.5,2,5}){
            int rows=16;float[] x=new float[rows*c];
            for(int i=0;i<x.length;i++)x[i]=(float)(random.nextGaussian()*scale);
            var target=teacher.evaluate(x,new LinearLayer.Spec(teacher.kind,c,o,rows,GraphCondense.shape(teacher.kind,rows,o)));
            result=Math.min(result,score(target.values(),GraphCondense.pairOutput(first,second,x,rows),o));
        }
        if(teacher.kind.equals("Dense")&&observed.length>0){
            int rows=observed.length/c;
            var target=teacher.evaluate(observed,new LinearLayer.Spec("Dense",c,o,rows,new int[]{rows,o}));
            result=Math.min(result,score(target.values(),GraphCondense.pairOutput(first,second,observed,rows),o));
        }
        return result;
    }
    /** Greedy orthogonal column basis of the learned kernel matrix. Bias stays
     * in the output projection; padded spatial edges are preserved by the first
     * convolution. Only material savings count. */
    static Factor factor(LinearLayer teacher,float[] observed,double minimum)throws IOException{
        int d=teacher.channels*teacher.taps,o=teacher.units;
        int limit=Math.min(MAX_RANK,Math.min(d,o)-1);
        long before=ops(teacher);
        while(limit>0&&((long)limit*(d+o)*5>before*4L||(long)(d+1)*limit+(long)(limit+1)*o>=teacher.weights.length))limit--;
        if(limit<1||teacher.channels>GraphCondense.MAX_CHANNELS||o>GraphCondense.MAX_CHANNELS)return null;
        double[] residual=new double[d*o],basis=new double[d*limit],coef=new double[limit*o];
        double energy=0;
        for(int i=0;i<residual.length;i++){residual[i]=teacher.weights[i];energy+=residual[i]*residual[i];}
        for(int k=0;k<limit;k++){
            double largest=0;int pivot=0;
            for(int j=0;j<o;j++){
                double norm=0;for(int i=0;i<d;i++){double v=residual[i*o+j];norm+=v*v;}
                if(norm>largest){largest=norm;pivot=j;}
            }
            if(largest>1e-30){
                double norm=Math.sqrt(largest);
                for(int i=0;i<d;i++)basis[i*limit+k]=residual[i*o+pivot]/norm;
                for(int j=0;j<o;j++){
                    double v=0;for(int i=0;i<d;i++)v+=basis[i*limit+k]*residual[i*o+j];
                    coef[k*o+j]=v;
                    for(int i=0;i<d;i++)residual[i*o+j]-=basis[i*limit+k]*v;
                }
            }
            double remaining=0;for(double v:residual)remaining+=v*v;
            if(remaining>Math.max(1e-20,energy*Math.pow(Math.max(.000001,1-minimum)*2,2))&&k+1<limit)continue;
            int rank=k+1;float[] a=new float[(d+1)*rank],b=new float[(rank+1)*o];
            for(int i=0;i<d;i++)for(int j=0;j<rank;j++)a[i*rank+j]=(float)basis[i*limit+j];
            for(int i=0;i<rank*o;i++)b[i]=(float)coef[i];
            System.arraycopy(teacher.weights,d*o,b,rank*o,o);
            LinearLayer first=layer(teacher.kind,teacher.channels,rank,a),second=layer("Dense",rank,o,b);
            double score=validate(teacher,first,second,observed);
            if(score>=minimum)return new Factor(first,second,score,before,ops(first)+ops(second));
        }
        return null;
    }
    static GraphCondense.Result attempt(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Set<String> selection,
                                        Set<String> protectedIds,List<Map<String,GraphCondense.Sample>> history,double minimum)throws IOException{
        if(nodes.size()>=500)return null;
        GraphCondense.Result best=null;Map<String,Engine.Node> index=GraphFixer.index(nodes);
        int examined=0;var ordered=new ArrayList<>(nodes);
        ordered.sort(Comparator.comparingLong((Engine.Node n)->weights.containsKey(n.id())?ops(weights.get(n.id())):0).reversed());
        for(var n:ordered){
            if(!GraphCondense.plain(n,index)||protectedIds.contains(n.id())||!selection.isEmpty()&&!selection.contains(n.id())
                ||!GraphCondense.dataOnly(nodes,n.id())||Engine.argumentRoot(n.id(),index)!=null)continue;
            var l=weights.get(n.id());if(l==null||!l.kind.equals(n.kind())||l.units!=n.units()
                ||l.channels>GraphCondense.MAX_CHANNELS||l.units>GraphCondense.MAX_CHANNELS||l.units<3||l.channels*l.taps<3)continue;
            if(++examined>8)break;
            var f=factor(l,GraphCondense.rows(history,n.input(),l.channels,1),minimum);if(f==null)continue;
            // Avoid adding another locally rewarded learner whose objective would
            // act on the latent representation rather than on the old output.
            String id=UUID.randomUUID().toString();
            var fixed=new Engine.Node(id,n.kind(),n.x(),n.y(),f.first.units,n.activation(),n.file(),n.ingest(),n.input(),false,
                Engine.Learning.forKind(n.kind()).config(false,n.learning().rate(),n.learning().every()));
            var projection=new Engine.Node(n.id(),"Dense",n.x(),n.y(),n.units(),n.activation(),"",false,id,false,n.learning(),List.of(),n.width(),n.height());
            var next=new ArrayList<Engine.Node>();for(var old:nodes)next.add(old.id().equals(n.id())?projection:old);
            fixed=GraphGrowth.place(fixed,projection,next,new Random(0xFAB1E));next.add(fixed);
            var candidate=new GraphCondense.Result(List.copyOf(next),Map.of(id,f.first,n.id(),f.second),Set.of(),f.before,f.after,f.score,"Low-rank bottleneck");
            if(GraphCondense.better(candidate,best,"Compute"))best=candidate;
        }
        return best;
    }
}
