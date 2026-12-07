package tests;
import java.util.*;
/** Supervisor-owned fixtures. Individual nested mains run independently. */
public final class SupervisorProductBacklog {
    static void ok(boolean b){if(!b)throw new AssertionError("Contract failed");}
    static void near(double a,double b){if(!Double.isFinite(a)||Math.abs(a-b)>1e-9)throw new AssertionError("Expected "+b+" got "+a);}
    static void arr(double[] a,double... b){ok(a.length==b.length);for(int i=0;i<a.length;i++)near(a[i],b[i]);}
    static void ints(int[] a,int... b){if(!Arrays.equals(a,b))throw new AssertionError(Arrays.toString(a)+" != "+Arrays.toString(b));}
    static void bytes(byte[] a,int... b){ok(a.length==b.length);for(int i=0;i<a.length;i++)ok((a[i]&255)==b[i]);}
    static Class<?>[] s(Class<?>... p){return p;}
    static Object invoke(String owner,String method,Class<?>[] types,Object... args)throws Exception{
        return Class.forName("capabilities."+owner).getMethod(method,types).invoke(null,args);
    }
    public static final class SoundEnvelope {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SoundEnvelope",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("apply",s(double[].class,int.class,int.class),new double[]{1,1,1,1,1},3,2),0,.5,1,1,0);arr((double[])c("apply",s(double[].class,int.class,int.class),new double[]{2,3},0,0),2,3);
            System.out.println("Supervisor acceptance passed; backlog-sound-envelope");
        }
    }
    public static final class SoundDelay {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SoundDelay",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("echo",s(double[].class,int.class,double.class,int.class),new double[]{1,2},1,.5,2),1,2.5,1.25,.5);arr((double[])c("echo",s(double[].class,int.class,double.class,int.class),new double[]{3},2,-1.,1),3,0,-3);
            System.out.println("Supervisor acceptance passed; backlog-sound-delay");
        }
    }
    public static final class SoundCrossfade {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SoundCrossfade",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("join",s(double[].class,double[].class,int.class),new double[]{1,2,3},new double[]{5,6,7},2),1,2,6,7);arr((double[])c("join",s(double[].class,double[].class,int.class),new double[]{2},new double[]{4},1),3);
            System.out.println("Supervisor acceptance passed; backlog-sound-crossfade");
        }
    }
    public static final class SoundDynamics {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SoundDynamics",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("compress",s(double[].class,double.class,double.class),new double[]{-2,-.5,0,.5,2},1.,2.),-1.5,-.5,0,.5,1.5);arr((double[])c("compress",s(double[].class,double.class,double.class),new double[]{3},.5,1.),3);
            System.out.println("Supervisor acceptance passed; backlog-sound-dynamics");
        }
    }
    public static final class SoundLoop {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SoundLoop",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("repeat",s(double[].class,int.class,int.class),new double[]{1,2,3},-1,5),3,1,2,3,1);arr((double[])c("repeat",s(double[].class,int.class,int.class),new double[]{4},0,3),4,4,4);
            System.out.println("Supervisor acceptance passed; backlog-sound-loop");
        }
    }
    public static final class SoundPeriod {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SoundPeriod",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok((int)c("strongestLag",s(double[].class,int.class,int.class),new double[]{1,-1,1,-1,1,-1,1,-1},1,4)==2);ok((int)c("strongestLag",s(double[].class,int.class,int.class),new double[]{3,3,3,3},1,2)==-1);
            System.out.println("Supervisor acceptance passed; backlog-sound-period");
        }
    }
    public static final class SoundOnsets {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SoundOnsets",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("detect",s(double[].class,int.class,double.class,int.class),new double[]{0,0,1,1,0,0,2,2},2,.5,0),2,6);ints((int[])c("detect",s(double[].class,int.class,double.class,int.class),new double[]{0,0,1,1,0,0,2,2},2,.5,5),2);
            System.out.println("Supervisor acceptance passed; backlog-sound-onsets");
        }
    }
    public static final class SoundSpatialPan {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SoundSpatialPan",method,types,args);}
        public static void main(String[] args)throws Exception{
            var x=(double[][])c("pan",s(double[].class,double.class,double.class),new double[]{2,-1},-1.,.5);arr(x[0],1,-.5);arr(x[1],0,0);x=(double[][])c("pan",s(double[].class,double.class,double.class),new double[]{1},0.,1.);arr(x[0],Math.sqrt(.5));arr(x[1],Math.sqrt(.5));
            System.out.println("Supervisor acceptance passed; backlog-sound-pan");
        }
    }
    public static final class GenomeRuns {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GenomeRuns",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((int[][])c("runs",s(byte[].class),new byte[]{0,0,-1,-1,0}),new int[][]{{0,2,0},{2,4,255},{4,5,0}}));ok(((int[][])c("runs",s(byte[].class),new byte[0])).length==0);
            System.out.println("Supervisor acceptance passed; backlog-genome-runs");
        }
    }
    public static final class GenomeBitDistance {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GenomeBitDistance",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok((long)c("distance",s(byte[].class,byte[].class),new byte[]{-1,1},new byte[]{0})==9L);near((double)c("normalized",s(byte[].class,byte[].class),new byte[]{-1,1},new byte[]{0}),9./16);near((double)c("normalized",s(byte[].class,byte[].class),new byte[0],new byte[0]),0);
            System.out.println("Supervisor acceptance passed; backlog-genome-distance");
        }
    }
    public static final class GenomeRotation {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GenomeRotation",method,types,args);}
        public static void main(String[] args)throws Exception{
            bytes((byte[])c("rotate",s(byte[].class,int.class),new byte[]{(byte)128,1},1),0,3);bytes((byte[])c("rotate",s(byte[].class,int.class),new byte[]{0,3},-1),128,1);
            System.out.println("Supervisor acceptance passed; backlog-genome-rotation");
        }
    }
    public static final class GenomeSplice {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GenomeSplice",method,types,args);}
        public static void main(String[] args)throws Exception{
            bytes((byte[])c("splice",s(byte[].class,int.class,int.class,byte[].class),new byte[]{1,2,3,4},1,3,new byte[]{9}),1,9,4);bytes((byte[])c("splice",s(byte[].class,int.class,int.class,byte[].class),new byte[]{1,2},1,1,new byte[]{8,9}),1,8,9,2);
            System.out.println("Supervisor acceptance passed; backlog-genome-splice");
        }
    }
    public static final class GenomeMaskBlend {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GenomeMaskBlend",method,types,args);}
        public static void main(String[] args)throws Exception{
            bytes((byte[])c("blend",s(byte[].class,byte[].class,byte[].class),new byte[]{-1,3},new byte[]{0},new byte[]{(byte)0xf0}),240,0);bytes((byte[])c("blend",s(byte[].class,byte[].class,byte[].class),new byte[]{0},new byte[]{-1},new byte[]{0x0f}),240);
            System.out.println("Supervisor acceptance passed; backlog-genome-mask");
        }
    }
    public static final class GenomeMotifs {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GenomeMotifs",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("locate",s(byte[].class,byte[].class,int.class),new byte[]{1,1,1,1},new byte[]{1,1},10),0,1,2);ints((int[])c("locate",s(byte[].class,byte[].class,int.class),new byte[]{1,1,1,1},new byte[]{1,1},2),0,1);
            System.out.println("Supervisor acceptance passed; backlog-genome-motifs");
        }
    }
    public static final class GenomeBitPlanes {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GenomeBitPlanes",method,types,args);}
        public static void main(String[] args)throws Exception{
            var x=(int[][])c("planes",s(byte[].class,int.class),new byte[]{1,2,-1,0},2);ok(x.length==8);ints(x[0],2,0);ints(x[1],1,1);ints(x[7],1,0);
            System.out.println("Supervisor acceptance passed; backlog-genome-bitplanes");
        }
    }
    public static final class GenomeDiversity {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GenomeDiversity",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("meanDistances",s(byte[][].class),(Object)new byte[][]{{0},{-1},{0}}),.5,1,.5);arr((double[])c("meanDistances",s(byte[][].class),(Object)new byte[][]{{1}}),0);
            System.out.println("Supervisor acceptance passed; backlog-genome-diversity");
        }
    }
    public static final class PassageContext {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PassageContext",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("expand",s(String.class,int.class,int.class,int.class),"a🌱b水c",3,4,1),1,5);ints((int[])c("expand",s(String.class,int.class,int.class,int.class),"abc",0,1,8),0,3);
            System.out.println("Supervisor acceptance passed; backlog-passage-context");
        }
    }
    public static final class PassageNgrams {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PassageNgrams",method,types,args);}
        public static void main(String[] args)throws Exception{
            var m=(Map<?,?>)c("count",s(List.class,int.class),List.of("a","b","a","b"),2);ok(m.equals(Map.of("a b",2,"b a",1)));ok(new ArrayList<>(m.keySet()).equals(List.of("a b","b a")));ok(((Map<?,?>)c("count",s(List.class,int.class),List.of("a"),2)).isEmpty());
            System.out.println("Supervisor acceptance passed; backlog-passage-ngrams");
        }
    }
    public static final class PassageConcordance {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PassageConcordance",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((int[][])c("find",s(String.class,String.class,int.class,int.class),"ababa","aba",1,9),new int[][]{{0,3,0,4},{2,5,1,5}}));ok(((int[][])c("find",s(String.class,String.class,int.class,int.class),"abc","z",2,9)).length==0);
            System.out.println("Supervisor acceptance passed; backlog-passage-concordance");
        }
    }
    public static final class PassageLineMap {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PassageLineMap",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("location",s(String.class,int.class),"a\r\nb\rc\nd",3),2,1);ints((int[])c("location",s(String.class,int.class),"a\r\nb\rc\nd",2),1,2);ints((int[])c("location",s(String.class,int.class),"a\r\nb\rc\nd",7),4,1);
            System.out.println("Supervisor acceptance passed; backlog-passage-lines");
        }
    }
    public static final class PassageOverlap {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PassageOverlap",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("jaccard",s(List.class,List.class),List.of("a","b","a"),List.of("b","c")),1./3);near((double)c("jaccard",s(List.class,List.class),List.of(),List.of()),1);ok(c("shared",s(List.class,List.class),List.of("b","a","b"),List.of("a","b")).equals(List.of("b","a")));
            System.out.println("Supervisor acceptance passed; backlog-passage-overlap");
        }
    }
    public static final class PassageSelection {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PassageSelection",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("select",s(double[].class,double[][].class,int.class,double.class),new double[]{1,.9,.8},new double[][]{{1,1,0},{1,1,0},{0,0,1}},3,.5),0,2,1);ints((int[])c("select",s(double[].class,double[][].class,int.class,double.class),new double[]{1,1},new double[][]{{1,0},{0,1}},2,0.),0,1);
            System.out.println("Supervisor acceptance passed; backlog-passage-selection");
        }
    }
    public static final class PassageRankFusion {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PassageRankFusion",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(c("fuse",s(List.class,int.class,int.class),List.of(List.of("a","b"),List.of("b","c")),10,3).equals(List.of("b","a","c")));ok(c("fuse",s(List.class,int.class,int.class),List.of(List.of("b"),List.of("a")),10,1).equals(List.of("a")));
            System.out.println("Supervisor acceptance passed; backlog-passage-fusion");
        }
    }
    public static final class PassageRanges {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PassageRanges",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((int[][])c("merge",s(int[][].class,int.class),new int[][]{{8,10},{1,3},{3,5},{6,7}},1),new int[][]{{1,10}}));ok(Arrays.deepEquals((int[][])c("merge",s(int[][].class,int.class),new int[][]{{1,2},{4,5}},0),new int[][]{{1,2},{4,5}}));
            System.out.println("Supervisor acceptance passed; backlog-passage-ranges");
        }
    }
    public static final class PlayGraphComponents {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PlayGraphComponents",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(c("components",s(int.class,int[][].class),5,new int[][]{{3,1},{1,3},{0,2},{4,4}}).equals(List.of(List.of(0,2),List.of(1,3),List.of(4))));ok(c("components",s(int.class,int[][].class),0,new int[0][]).equals(List.of()));
            System.out.println("Supervisor acceptance passed; backlog-graph-components");
        }
    }
    public static final class PlayGraphWalk {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PlayGraphWalk",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("shortest",s(int.class,int[][].class,double[].class,int.class,int.class),4,new int[][]{{0,1},{0,2},{2,1}},new double[]{5,1,1},0,1),0,2,1);ints((int[])c("shortest",s(int.class,int[][].class,double[].class,int.class,int.class),4,new int[][]{{0,1}},new double[]{1},1,0));
            System.out.println("Supervisor acceptance passed; backlog-graph-walk");
        }
    }
    public static final class PlayGraphFrontier {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PlayGraphFrontier",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("within",s(int.class,int[][].class,int.class,int.class),5,new int[][]{{0,3},{0,2},{2,4},{3,4},{4,0}},0,2),0,2,3,4);ints((int[])c("within",s(int.class,int[][].class,int.class,int.class),5,new int[][]{{0,3}},0,0),0);
            System.out.println("Supervisor acceptance passed; backlog-graph-frontier");
        }
    }
    public static final class PlayEvidenceEntropy {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PlayEvidenceEntropy",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("entropy",s(long[].class),new long[]{Long.MAX_VALUE,Long.MAX_VALUE}),1);near((double)c("gain",s(long[].class,long[][].class),new long[]{2,2},new long[][]{{2,0},{0,2}}),1);near((double)c("gain",s(long[].class,long[][].class),new long[]{2,2},new long[][]{{1,1},{1,1}}),0);
            System.out.println("Supervisor acceptance passed; backlog-evidence-entropy");
        }
    }
    public static final class PlayNoveltyArchive {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PlayNoveltyArchive",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("rank",s(double[][].class,double[][].class,int.class),new double[][]{{0},{3},{1}},new double[][]{{0}},3),1,2,0);ints((int[])c("rank",s(double[][].class,double[][].class,int.class),new double[][]{{9},{2}},new double[0][],2),0,1);
            System.out.println("Supervisor acceptance passed; backlog-thought-novelty");
        }
    }
    public static final class PlayPopulationSelection {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PlayPopulationSelection",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("elite",s(double[].class,int.class),new double[]{-1,5,5,2},3),1,2,3);ok((int)c("tournament",s(double[].class,int[].class),new double[]{-1,5,5,2},new int[]{2,3,1})==1);
            System.out.println("Supervisor acceptance passed; backlog-population-selection");
        }
    }
    public static final class PlayMuscleSignal {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PlayMuscleSignal",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("tension",s(double.class,double.class,double.class,double.class,double.class),2.,1.,0.,10.,100.),0);near((double)c("tension",s(double.class,double.class,double.class,double.class,double.class),2.,1.5,.5,10.,100.),5);near((double)c("tension",s(double.class,double.class,double.class,double.class,double.class),2.,3.,1.,10.,4.),4);
            System.out.println("Supervisor acceptance passed; backlog-muscle-signal");
        }
    }
    public static final class PlaySensorHistory {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PlaySensorHistory",method,types,args);}
        public static void main(String[] args)throws Exception{
            var x=(double[][])c("windows",s(double[].class,int.class,int.class),new double[]{1,2,3,4,5},3,2);ok(x.length==2);arr(x[0],1,2,3);arr(x[1],3,4,5);x[0][2]=99;near(x[1][0],3);
            System.out.println("Supervisor acceptance passed; backlog-sensor-history");
        }
    }
}
