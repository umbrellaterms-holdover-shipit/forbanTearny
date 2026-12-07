package capabilities;
import java.util.*;

public final class NativeEmbeddings {
    private static List<List<Double>> rows(double[][] a){return Arrays.stream(a).map(r->Arrays.stream(r).boxed().toList()).toList();}
    public static Map<String,Object> map(NativeKeflex keflex,String text,int count,int offset,String metric){
        if(text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>8192)throw new IllegalArgumentException("Input exceeds 8192 bytes");
        List<String> words=text.lines().map(String::strip).filter(s->!s.isEmpty()).toList();
        int n=words.size();if(n<1||n>32)throw new IllegalArgumentException("Enter 1–32 words or phrases");
        if(!metric.equals("euclidean") && !metric.equals("cosine"))
            throw new IllegalArgumentException("Unsupported metric: " + metric);
        double[][] raw=new double[n][], geometry=new double[n][];
        for(int i=0;i<n;i++){
            raw[i]=NativeKeflex.vector(keflex.original(),words.get(i),count,offset);
            geometry[i]=raw[i].clone();
            if(metric.equals("cosine")){
                double norm=0;for(double v:geometry[i])norm+=v*v;norm=Math.sqrt(norm);
                if(norm>0)for(int k=0;k<count;k++)geometry[i][k]/=norm;
            }
        }
        double[][] distances=new double[n][n], g=new double[n][n], axes=new double[n][n];
        double[] mean=new double[n];double totalMean=0;
        for(int i=0;i<n;i++)for(int j=0;j<n;j++){
            double sum=0;for(int k=0;k<count;k++){double d=geometry[i][k]-geometry[j][k];sum+=d*d;}
            distances[i][j]=Math.sqrt(sum);g[i][j]=sum;mean[i]+=sum/n;totalMean+=sum/(n*(double)n);
        }
        // Compute neighbor ordering from original-space distances (ascending, tie by index)
        List<List<Integer>> neighbors = neighborsList(distances, n);
        for(int i=0;i<n;i++){axes[i][i]=1;for(int j=0;j<n;j++)g[i][j]=-.5*(g[i][j]-mean[i]-mean[j]+totalMean);}
        // Symmetric Jacobi eigensolver for at most 32 x 32 classical MDS matrix.
        for(int step=0;step<100*n*n;step++){
            int p=0,q=0;double largest=0;
            for(int i=0;i<n;i++)for(int j=i+1;j<n;j++)if(Math.abs(g[i][j])>largest){largest=Math.abs(g[i][j]);p=i;q=j;}
            if(largest<1e-12)break;
            double angle=.5*Math.atan2(2*g[p][q],g[q][q]-g[p][p]),c=Math.cos(angle),s=Math.sin(angle);
            double a=g[p][p],b=g[q][q],h=g[p][q];
            for(int k=0;k<n;k++)if(k!=p&&k!=q){double x=g[k][p],y=g[k][q];g[k][p]=g[p][k]=c*x-s*y;g[k][q]=g[q][k]=s*x+c*y;}
            g[p][p]=c*c*a-2*s*c*h+s*s*b;g[q][q]=s*s*a+2*s*c*h+c*c*b;g[p][q]=g[q][p]=0;
            for(int k=0;k<n;k++){double x=axes[k][p],y=axes[k][q];axes[k][p]=c*x-s*y;axes[k][q]=s*x+c*y;}
        }
        Integer[] order=new Integer[n];double total=0,kept=0;
        for(int i=0;i<n;i++){order[i]=i;total+=Math.max(0,g[i][i]);}
        Arrays.sort(order,Comparator.comparingDouble((Integer i)->g[i][i]).reversed());
        double[][] points=new double[n][2];
        for(int k=0;k<Math.min(n,2);k++){
            int col=order[k];double v=Math.max(0,g[col][col]);kept+=v;int pivot=0;
            for(int i=1;i<n;i++)if(Math.abs(axes[i][col])>Math.abs(axes[pivot][col]))pivot=i;
            double scale=Math.sqrt(v)*(axes[pivot][col]<0?-1:1);
            for(int i=0;i<n;i++)points[i][k]=axes[i][col]*scale;
        }
        double error=0,denom=0;
        for(int i=0;i<n;i++)for(int j=0;j<n;j++){
            double d=distances[i][j], projected=Math.hypot(points[i][0]-points[j][0],points[i][1]-points[j][1]);
            error+=(d-projected)*(d-projected);denom+=d*d;
        }
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("words",words);out.put("vectors",rows(raw));out.put("distances",rows(distances));out.put("neighbors",neighbors);out.put("points",rows(points));
        out.put("dimensions",count);out.put("offset",offset);out.put("metric",metric);out.put("source",keflex.source());
        out.put("genome_sha256",NativeKeflex.hash(keflex.original()));out.put("retained",total==0?1:kept/total);
        out.put("stress",denom==0?0:Math.sqrt(error/denom));return out;
    }
    private static List<List<Integer>> neighborsList(double[][] distances, int n) {
        List<List<Integer>> result = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            final int row = i;
            Integer[] indices = new Integer[n - 1];
            int idx = 0;
            for (int j = 0; j < n; j++) {
                if (j == i) continue;
                indices[idx++] = j;
            }
            Arrays.sort(indices, Comparator.comparingDouble((Integer j) -> distances[row][j]).thenComparingInt(j -> j));
            result.add(Collections.unmodifiableList(Arrays.asList(indices)));
        }
        return Collections.unmodifiableList(result);
    }
}
