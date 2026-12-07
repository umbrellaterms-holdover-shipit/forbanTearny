package tests;
import java.util.*;
/** Supervisor-authored instrument interaction contracts, one nested main per job. */
public final class SupervisorInstrumentReserve {
    static void ok(boolean b){if(!b)throw new AssertionError("Contract failed");}
    static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
    static void near(double a,double b){if(!Double.isFinite(a)||Math.abs(a-b)>1e-9)throw new AssertionError(a+" != "+b);}
    static void arr(double[] a,double... b){ok(a.length==b.length);for(int i=0;i<a.length;i++)near(a[i],b[i]);}
    static void ints(int[] a,int... b){ok(Arrays.equals(a,b));}
    static void bytes(byte[] a,int... b){ok(a.length==b.length);for(int i=0;i<a.length;i++)ok((a[i]&255)==b[i]);}
    static Class<?>[] s(Class<?>... p){return p;}
    static Object invoke(String owner,String method,Class<?>[] types,Object... args)throws Exception{
        return Class.forName("capabilities."+owner).getMethod(method,types).invoke(null,args);
    }
    public static final class InstrumentWavePeaks {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentWavePeaks",method,types,args);}
        public static void main(String[] args)throws Exception{
            var v=(double[][])c("peaks",s(double[].class,int.class),new double[]{-2,1,3,-1,5},2);arr(v[0],-2,1);arr(v[1],-1,5);
            System.out.println("Supervisor acceptance passed; instrument-waveform-peaks");
        }
    }
    public static final class InstrumentNormalize {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentNormalize",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("scale",s(double[].class,double.class),new double[]{-4,2,0},.5),-.5,.25,0);arr((double[])c("scale",s(double[].class,double.class),new double[]{0,0},1.),0,0);
            System.out.println("Supervisor acceptance passed; instrument-waveform-normalize");
        }
    }
    public static final class InstrumentRmsTrace {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentRmsTrace",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("trace",s(double[].class,int.class,int.class),new double[]{3,4,0,0},2,2),Math.sqrt(12.5),0);arr((double[])c("trace",s(double[].class,int.class,int.class),new double[]{1},2,1));
            System.out.println("Supervisor acceptance passed; instrument-waveform-rms");
        }
    }
    public static final class InstrumentZeroCross {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentZeroCross",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("nearest",s(double[].class,int.class,int.class),new double[]{-1,1,1,-1,1},2,2),1);eq(c("nearest",s(double[].class,int.class,int.class),new double[]{1,1,1},1,2),-1);
            System.out.println("Supervisor acceptance passed; instrument-waveform-zero-cross");
        }
    }
    public static final class InstrumentScrub {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentScrub",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("render",s(double[].class,double.class,double.class,int.class),new double[]{0,2,4},.5,1.,4),1,3,0,0);arr((double[])c("render",s(double[].class,double.class,double.class,int.class),new double[]{0,2,4},2.,-1.,3),4,2,0);
            System.out.println("Supervisor acceptance passed; instrument-waveform-scrub");
        }
    }
    public static final class InstrumentClipMix {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentClipMix",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("mix",s(double[][].class,int[].class,double[].class,int.class),new double[][]{{1,2,3},{4,6}},new int[]{-1,1},new double[]{1,.5},4),2,5,3,0);
            System.out.println("Supervisor acceptance passed; instrument-waveform-mix");
        }
    }
    public static final class InstrumentNoiseGate {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentNoiseGate",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("gate",s(double[].class,double.class,int.class),new double[]{.1,1,.2,.3,.1,-2,.1},.5,2),0,1,.2,.3,0,-2,.1);
            System.out.println("Supervisor acceptance passed; instrument-waveform-gate");
        }
    }
    public static final class InstrumentSpectrumBands {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentSpectrumBands",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("bands",s(double[].class,int[].class),new double[]{3,4,0,2},new int[]{0,2,4}),Math.sqrt(12.5),Math.sqrt(2));
            System.out.println("Supervisor acceptance passed; instrument-spectrum-bands");
        }
    }
    public static final class InstrumentBeatIntervals {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentBeatIntervals",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("intervals",s(int[].class),new int[]{3,7,12,20}),4,5,8);ints((int[])c("intervals",s(int[].class),new int[]{8}));
            System.out.println("Supervisor acceptance passed; instrument-sound-tempo");
        }
    }
    public static final class InstrumentLoopSeam {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentLoopSeam",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("error",s(double[].class,int.class,int.class,int.class),new double[]{1,2,1,2},0,4,2),0);near((double)c("error",s(double[].class,int.class,int.class,int.class),new double[]{1,2,3,4},0,4,2),2);
            System.out.println("Supervisor acceptance passed; instrument-sound-seam");
        }
    }
    public static final class InstrumentGenomeMatrix {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeMatrix",method,types,args);}
        public static void main(String[] args)throws Exception{
            var v=(double[][])c("distances",s(byte[][].class),(Object)new byte[][]{{0},{-1},{1,1}});arr(v[0],0,1,.125);arr(v[1],1,0,.5);arr(v[2],.125,.5,0);
            System.out.println("Supervisor acceptance passed; instrument-genome-matrix");
        }
    }
    public static final class InstrumentGenomeHeatmap {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeHeatmap",method,types,args);}
        public static void main(String[] args)throws Exception{
            var v=(int[][])c("cells",s(byte[].class,int.class,int.class,int.class),new byte[]{1,-1,3},2,2,1);ints(v[0],255,3);ints(v[1],-1,-1);
            System.out.println("Supervisor acceptance passed; instrument-genome-heatmap");
        }
    }
    public static final class InstrumentGenomeDifference {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeDifference",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("changed",s(byte[].class,byte[].class,int.class),new byte[]{1,0,4},new byte[]{1,2},8),1,2);ints((int[])c("changed",s(byte[].class,byte[].class,int.class),new byte[]{1,2},new byte[]{3,4},1),0);
            System.out.println("Supervisor acceptance passed; instrument-genome-difference");
        }
    }
    public static final class InstrumentGenomeHistogram {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeHistogram",method,types,args);}
        public static void main(String[] args)throws Exception{
            var v=(long[])c("counts",s(byte[].class,int.class,int.class),new byte[]{2,-1,2,2},1,4);ok(v.length==256&&v[255]==1&&v[2]==2&&v[0]==0);
            System.out.println("Supervisor acceptance passed; instrument-genome-histogram");
        }
    }
    public static final class InstrumentGenomeBitEdit {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeBitEdit",method,types,args);}
        public static void main(String[] args)throws Exception{
            var x=new byte[]{0,0};bytes((byte[])c("toggle",s(byte[].class,long[].class),x,new long[]{0,7,8,8}),129,0);bytes(x,0,0);
            System.out.println("Supervisor acceptance passed; instrument-genome-bit-edit");
        }
    }
    public static final class InstrumentGenomeTile {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeTile",method,types,args);}
        public static void main(String[] args)throws Exception{
            bytes((byte[])c("tile",s(byte[].class,int.class,int.class),new byte[]{1,2,3},-1,5),3,1,2,3,1);
            System.out.println("Supervisor acceptance passed; instrument-genome-tile");
        }
    }
    public static final class InstrumentGenomeComplement {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeComplement",method,types,args);}
        public static void main(String[] args)throws Exception{
            var x=new byte[]{0,1,-1};bytes((byte[])c("invert",s(byte[].class,int.class,int.class),x,1,3),0,254,0);bytes(x,0,1,255);
            System.out.println("Supervisor acceptance passed; instrument-genome-complement");
        }
    }
    public static final class InstrumentGenomeTransitions {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeTransitions",method,types,args);}
        public static void main(String[] args)throws Exception{
            var v=(long[][])c("counts",s(byte[].class,int.class),new byte[]{0,-1,-1,0},2);ok(Arrays.deepEquals(v,new long[][]{{0,1},{1,1}}));
            System.out.println("Supervisor acceptance passed; instrument-genome-transitions");
        }
    }
    public static final class InstrumentGenomeSample {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeSample",method,types,args);}
        public static void main(String[] args)throws Exception{
            bytes((byte[])c("sample",s(byte[].class,int.class),new byte[]{0,1,2,3,4,5},3),0,2,5);bytes((byte[])c("sample",s(byte[].class,int.class),new byte[]{4,8},1),4);
            System.out.println("Supervisor acceptance passed; instrument-genome-sample");
        }
    }
    public static final class InstrumentGenomeCrossover {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGenomeCrossover",method,types,args);}
        public static void main(String[] args)throws Exception{
            bytes((byte[])c("cross",s(byte[].class,byte[].class,int.class),new byte[]{1,2,3},new byte[]{4,5},1),1,5,0);
            System.out.println("Supervisor acceptance passed; instrument-genome-crossover");
        }
    }
    public static final class InstrumentHighlightRuns {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentHighlightRuns",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((int[][])c("runs",s(int.class,int[][].class),6,new int[][]{{1,4},{3,5}}),new int[][]{{0,1,0},{1,3,1},{3,4,2},{4,5,1},{5,6,0}}));
            System.out.println("Supervisor acceptance passed; instrument-passage-highlight");
        }
    }
    public static final class InstrumentPassageWrap {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentPassageWrap",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("starts",s(String.class,int.class),"a🌱bc\nd",2),0,3,6);ints((int[])c("starts",s(String.class,int.class),"",3),0);
            System.out.println("Supervisor acceptance passed; instrument-passage-wrap");
        }
    }
    public static final class InstrumentTokenSpans {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentTokenSpans",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((int[][])c("spans",s(String.class),"á, 水 12 🌱"),new int[][]{{0,2},{4,5},{6,8}}));
            System.out.println("Supervisor acceptance passed; instrument-passage-token-spans");
        }
    }
    public static final class InstrumentPassageWindow {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentPassageWindow",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("excerpt",s(String.class,int.class,int.class,int.class),"a🌱bc",0,5,2),"a🌱…");eq(c("excerpt",s(String.class,int.class,int.class,int.class),"abc",1,3,4),"bc");
            System.out.println("Supervisor acceptance passed; instrument-passage-window");
        }
    }
    public static final class InstrumentCommonTerms {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentCommonTerms",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("common",s(List.class,List.class,int.class),List.of("b","a","b","c"),List.of("a","b","b"),3),List.of("b","a"));
            System.out.println("Supervisor acceptance passed; instrument-passage-common");
        }
    }
    public static final class InstrumentScoreBars {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentScoreBars",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("relative",s(double[].class),new double[]{-2,0,2}),0,.5,1);arr((double[])c("relative",s(double[].class),new double[]{5,5}),0,0);
            System.out.println("Supervisor acceptance passed; instrument-passage-score");
        }
    }
    public static final class InstrumentOccurrenceNav {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentOccurrenceNav",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("next",s(int[].class,int.class,boolean.class),new int[]{2,5,8},5,true),8);eq(c("next",s(int[].class,int.class,boolean.class),new int[]{2,5,8},2,false),8);eq(c("next",s(int[].class,int.class,boolean.class),new int[0],0,true),-1);
            System.out.println("Supervisor acceptance passed; instrument-passage-navigation");
        }
    }
    public static final class InstrumentPassageDedup {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentPassageDedup",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("first",s(List.class,List.class,int.class),List.of("a","a","b","a|b","a"),List.of("x","x","x","c","b|c"),8),0,2,3,4);
            System.out.println("Supervisor acceptance passed; instrument-passage-dedup");
        }
    }
    public static final class InstrumentNearbyHits {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentNearbyHits",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("cluster",s(int[].class,int.class),new int[]{1,3,3,8,10},2),0,0,0,1,1);
            System.out.println("Supervisor acceptance passed; instrument-passage-nearby");
        }
    }
    public static final class InstrumentEvidenceCoverage {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentEvidenceCoverage",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("fraction",s(int.class,int[][].class),10,new int[][]{{1,5},{3,7},{9,10}}),.7);near((double)c("fraction",s(int.class,int[][].class),0,new int[0][]),0);
            System.out.println("Supervisor acceptance passed; instrument-passage-coverage");
        }
    }
    public static final class InstrumentGraphRing {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGraphRing",method,types,args);}
        public static void main(String[] args)throws Exception{
            var v=(double[][])c("layout",s(int[].class,double.class),new int[]{0,1,1,2},2.);arr(v[0],0,0);arr(v[1],2,0);arr(v[2],-2,0);arr(v[3],4,0);
            System.out.println("Supervisor acceptance passed; instrument-graph-ring");
        }
    }
    public static final class InstrumentEdgeWeights {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentEdgeWeights",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((int[][])c("counts",s(int[][].class),(Object)new int[][]{{1,2},{0,1},{1,2},{2,1}}),new int[][]{{0,1,1},{1,2,2},{2,1,1}}));
            System.out.println("Supervisor acceptance passed; instrument-graph-edge-weights");
        }
    }
    public static final class InstrumentGraphHit {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGraphHit",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("nearest",s(double[][].class,double.class,double.class,double.class),new double[][]{{0,0},{2,0}},1.,0.,1.),0);eq(c("nearest",s(double[][].class,double.class,double.class,double.class),new double[][]{{0,0}},2.,0.,1.),-1);
            System.out.println("Supervisor acceptance passed; instrument-graph-nearest");
        }
    }
    public static final class InstrumentGraphDegree {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGraphDegree",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((int[][])c("degrees",s(int.class,int[][].class),3,new int[][]{{0,1},{0,1},{1,1}}),new int[][]{{0,1},{2,1},{0,0}}));
            System.out.println("Supervisor acceptance passed; instrument-graph-degree");
        }
    }
    public static final class InstrumentPathCost {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentPathCost",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("cost",s(int[].class,int[][].class,double[].class),new int[]{0,1,2},new int[][]{{0,1},{0,1},{1,2}},new double[]{4,2,3}),5);ok(Double.isInfinite((double)c("cost",s(int[].class,int[][].class,double[].class),new int[]{1,0},new int[][]{{0,1}},new double[]{2})));
            System.out.println("Supervisor acceptance passed; instrument-graph-path-cost");
        }
    }
    public static final class InstrumentGraphViewport {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGraphViewport",method,types,args);}
        public static void main(String[] args)throws Exception{
            var v=(double[][])c("fit",s(double[][].class,double.class,double.class,double.class),new double[][]{{0,0},{2,1}},100.,100.,10.);arr(v[0],10,30);arr(v[1],90,70);
            System.out.println("Supervisor acceptance passed; instrument-graph-projection");
        }
    }
    public static final class InstrumentGraphSelection {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentGraphSelection",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((int[][])c("induced",s(int[].class,int[][].class),new int[]{0,2},new int[][]{{0,2},{1,2},{2,0},{0,2}}),new int[][]{{0,2},{2,0}}));
            System.out.println("Supervisor acceptance passed; instrument-graph-selection");
        }
    }
    public static final class InstrumentSensorScale {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentSensorScale",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("normalize",s(double[].class,double[].class,double[].class),new double[]{-2,5,10},new double[]{0,0,0},new double[]{10,10,5}),-1,0,1);
            System.out.println("Supervisor acceptance passed; instrument-body-sensor-scale");
        }
    }
    public static final class InstrumentJointRange {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentJointRange",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("target",s(double.class,double.class,double.class),0.,-2.,4.),1);near((double)c("target",s(double.class,double.class,double.class),2.,-2.,4.),4);
            System.out.println("Supervisor acceptance passed; instrument-body-joint-range");
        }
    }
    public static final class InstrumentSensorVelocity {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentSensorVelocity",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("velocity",s(double[].class,double[].class,double.class),new double[]{1,4},new double[]{3,3},.5),4,-2);
            System.out.println("Supervisor acceptance passed; instrument-body-velocity");
        }
    }
    public static final class InstrumentMuscleWork {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentMuscleWork",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("work",s(double[].class,double[].class),new double[]{2,4,0},new double[]{-3,.5,9}),8);
            System.out.println("Supervisor acceptance passed; instrument-body-energy");
        }
    }
    public static final class InstrumentEpisodeSummary {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentEpisodeSummary",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("summary",s(double[].class),new double[]{-2,5,0}),-2,1,5);arr((double[])c("summary",s(double[].class),new double[0]),0,0,0);
            System.out.println("Supervisor acceptance passed; instrument-body-episode");
        }
    }
    public static final class InstrumentLimbChannels {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentLimbChannels",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("resolve",s(List.class,List.class),List.of("left","right"),List.of("right","missing","left")),1,-1,0);
            System.out.println("Supervisor acceptance passed; instrument-body-limb-map");
        }
    }
    public static final class InstrumentConfusionCounts {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentConfusionCounts",method,types,args);}
        public static void main(String[] args)throws Exception{
            ok(Arrays.deepEquals((long[][])c("counts",s(int[].class,int[].class,int.class),new int[]{0,1,1,0},new int[]{0,0,1,1},2),new long[][]{{1,1},{1,1}}));
            System.out.println("Supervisor acceptance passed; instrument-experiment-confusion");
        }
    }
    public static final class InstrumentLearningTrace {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentLearningTrace",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("running",s(double[].class,int.class),new double[]{2,4,8,10},3),2,3,14./3,22./3);
            System.out.println("Supervisor acceptance passed; instrument-experiment-learning");
        }
    }
    public static final class InstrumentEvidencePosterior {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentEvidencePosterior",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("mean",s(long.class,long.class,double.class,double.class),3L,1L,1.,1.),2./3);near((double)c("mean",s(long.class,long.class,double.class,double.class),Long.MAX_VALUE,Long.MAX_VALUE,1.,1.),.5);
            System.out.println("Supervisor acceptance passed; instrument-experiment-prior");
        }
    }
    public static final class InstrumentThoughtNovelty {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentThoughtNovelty",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("distances",s(double[][].class,double[][].class),new double[][]{{0,0},{3,4}},new double[][]{{0,0}}),0,5);arr((double[])c("distances",s(double[][].class,double[][].class),new double[][]{{3}},new double[0][]),0);
            System.out.println("Supervisor acceptance passed; instrument-thought-distance");
        }
    }
    public static final class InstrumentThoughtTrail {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InstrumentThoughtTrail",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("unseen",s(List.class,List.class,int.class),List.of("a"),List.of("a","b","b","c"),8),1,3);ints((int[])c("unseen",s(List.class,List.class,int.class),List.of(),List.of("a","b"),1),0);
            System.out.println("Supervisor acceptance passed; instrument-thought-trails");
        }
    }
}
