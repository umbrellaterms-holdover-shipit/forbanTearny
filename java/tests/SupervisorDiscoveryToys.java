package tests;
import java.util.*;
import java.awt.Component;
import java.awt.Container;
import javax.swing.*;
/** Supervisor-owned interaction and behavior checks; no frame creation in headless mode. */
public final class SupervisorDiscoveryToys {
    static void ok(boolean b){if(!b)throw new AssertionError("Contract failed");}
    static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
    static void near(double a,double b){ok(Double.isFinite(a)&&Math.abs(a-b)<1e-8);}
    static void arr(double[] a,double... b){ok(a.length==b.length);for(int i=0;i<a.length;i++)near(a[i],b[i]);}
    static void ints(int[] a,int... b){ok(Arrays.equals(a,b));}
    static Class<?>[] s(Class<?>... p){return p;}
    static Object invoke(String owner,String method,Class<?>[] types,Object... args)throws Exception{return Class.forName("toys."+owner).getMethod(method,types).invoke(null,args);}
    static JButton button(Component x,String label){if(x instanceof JButton b&&label.equals(b.getText()))return b;if(x instanceof Container t)for(Component child:t.getComponents()){JButton b=button(child,label);if(b!=null)return b;}return null;}
    static void ui(String owner)throws Exception{SwingUtilities.invokeAndWait(()->{try{
        JPanel panel=(JPanel)invoke(owner,"createPanel",s());
        Object first=panel.getClientProperty("toy-state");ok(first instanceof String&&!((String)first).isBlank());
        JButton step=button(panel,"Step"),reset=button(panel,"Reset");ok(step!=null&&reset!=null&&step.isEnabled());
        step.doClick(0);Object after=panel.getClientProperty("toy-state");ok(after instanceof String&&!first.equals(after));
        reset.doClick(0);eq(panel.getClientProperty("toy-state"),first);
    }catch(Exception e){throw new RuntimeException(e);}});}
    public static final class RipplePond {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("RipplePond",method,types,args);}
        public static void main(String[] args)throws Exception{
            var x=new double[25];x[12]=1;var y=(double[])c("advance",s(double[].class,double[].class,int.class,double.class),x,new double[25],5,1.);near(y[7],.5);near(y[11],.5);near(y[12],0);
            ui("RipplePond");
            System.out.println("Supervisor acceptance passed; discovery-ripple-pond");
        }
    }
    public static final class RuleTapestry {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("RuleTapestry",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("next",s(int[].class,int.class),new int[]{0,0,1,0,0},90),0,1,0,1,0);
            ui("RuleTapestry");
            System.out.println("Supervisor acceptance passed; discovery-rule-tapestry");
        }
    }
    public static final class MagneticInk {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("MagneticInk",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("field",s(double.class,double.class,double[][].class),1.,0.,new double[][]{{0,0,2}}),2/Math.pow(2,1.5),0);
            ui("MagneticInk");
            System.out.println("Supervisor acceptance passed; discovery-magnetic-ink");
        }
    }
    public static final class GravityOrchard {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("GravityOrchard",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("pull",s(double.class,double.class,double[][].class),0.,0.,new double[][]{{1,0,2}}),2/Math.pow(2,1.5),0);
            ui("GravityOrchard");
            System.out.println("Supervisor acceptance passed; discovery-gravity-orchard");
        }
    }
    public static final class SandTable {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SandTable",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("fall",s(int[].class,int.class),new int[]{0,1,0,0,2,0,0,0,0},3),0,0,0,1,2,0,0,0,0);
            ui("SandTable");
            System.out.println("Supervisor acceptance passed; discovery-sand-table");
        }
    }
    public static final class MossWindow {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("MossWindow",method,types,args);}
        public static void main(String[] args)throws Exception{
            var x=new int[25];x[11]=x[12]=x[13]=1;var e=new int[25];e[7]=e[12]=e[17]=1;ints((int[])c("generation",s(int[].class,int.class,int.class,int.class),x,5,8,12),e);
            ui("MossWindow");
            System.out.println("Supervisor acceptance passed; discovery-moss-window");
        }
    }
    public static final class PathLoom {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PathLoom",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("path",s(int[].class,int.class,int.class,int.class),new int[]{0,0,0,1,1,0,0,0,0},3,0,8),0,1,2,5,8);
            ui("PathLoom");
            System.out.println("Supervisor acceptance passed; discovery-path-loom");
        }
    }
    public static final class PaperRiver {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PaperRiver",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("flow",s(int[].class,int.class,int.class),new int[]{5,4,3,6,7,2,9,8,1},3,0),0,1,2,5,8);
            ui("PaperRiver");
            System.out.println("Supervisor acceptance passed; discovery-paper-river");
        }
    }
    public static final class CrystalTable {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("CrystalTable",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("grow",s(int[].class,int.class),new int[]{0,2,0,0,0,0,0,1,0},3),2,2,2,0,1,0,1,1,1);
            ui("CrystalTable");
            System.out.println("Supervisor acceptance passed; discovery-crystal-table");
        }
    }
    public static final class InkDiffusion {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("InkDiffusion",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("diffuse",s(double[].class,int.class,double.class),new double[]{1,0,0,0},2,.25),.5,.25,.25,0);
            ui("InkDiffusion");
            System.out.println("Supervisor acceptance passed; discovery-ink-diffusion");
        }
    }
    public static final class OrbitClock {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("OrbitClock",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("point",s(double[].class,double[].class,double.class),new double[]{2,1},new double[]{1,2},Math.PI/2),-1,2);
            ui("OrbitClock");
            System.out.println("Supervisor acceptance passed; discovery-orbit-clock");
        }
    }
    public static final class FoldedLight {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("FoldedLight",method,types,args);}
        public static void main(String[] args)throws Exception{
            var v=(double[][])c("copies",s(double.class,double.class,int.class),1.,2.,2);ok(v.length==4);arr(v[0],1,2);arr(v[1],1,-2);arr(v[2],-1,-2);arr(v[3],-1,2);
            ui("FoldedLight");
            System.out.println("Supervisor acceptance passed; discovery-folded-light");
        }
    }
    public static final class BeadAbacus {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("BeadAbacus",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("increment",s(int[].class,int.class),new int[]{3,1,0},4),0,2,0);ints((int[])c("increment",s(int[].class,int.class),new int[]{1,1},2),0,0);
            ui("BeadAbacus");
            System.out.println("Supervisor acceptance passed; discovery-bead-abacus");
        }
    }
    public static final class StrangeAtlas {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("StrangeAtlas",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("orbit",s(double.class,double.class,int.class),.25,4.,2),.75,.75);
            ui("StrangeAtlas");
            System.out.println("Supervisor acceptance passed; discovery-strange-atlas");
        }
    }
    public static final class LittleLanguage {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("LittleLanguage",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("rewrite",s(String.class,Map.class,int.class),"ABA",Map.of('A',"AB",'B',"A"),100),"ABAAB");
            ui("LittleLanguage");
            System.out.println("Supervisor acceptance passed; discovery-little-language");
        }
    }
    public static final class WordConstellations {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("WordConstellations",method,types,args);}
        public static void main(String[] args)throws Exception{
            near((double)c("similarity",s(String.class,String.class),"aab!","bc"),1./3);near((double)c("similarity",s(String.class,String.class),"水A","a水"),1);
            ui("WordConstellations");
            System.out.println("Supervisor acceptance passed; discovery-word-constellations");
        }
    }
    public static final class PhrasePress {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("PhrasePress",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("weave",s(String.class,String.class),"one two three","red blue"),"one red two blue three");
            ui("PhrasePress");
            System.out.println("Supervisor acceptance passed; discovery-phrase-press");
        }
    }
    public static final class StringOrchard {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("StringOrchard",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("cross",s(String.class,String.class,int.class),"apple","water",2),"apter");eq(c("cross",s(String.class,String.class,int.class),"a","b",0),"b");
            ui("StringOrchard");
            System.out.println("Supervisor acceptance passed; discovery-string-orchard");
        }
    }
    public static final class ColorMill {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("ColorMill",method,types,args);}
        public static void main(String[] args)throws Exception{
            eq(c("mix",s(int.class,int.class,double.class),0xff0000,0x0000ff,.5),0x800080);
            ui("ColorMill");
            System.out.println("Supervisor acceptance passed; discovery-color-mill");
        }
    }
    public static final class TileWeaver {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("TileWeaver",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("weave",s(int[].class,int.class),new int[]{1,2,3,4,5,6},3),3,1,2,5,6,4);
            ui("TileWeaver");
            System.out.println("Supervisor acceptance passed; discovery-tile-weaver");
        }
    }
    public static final class SignalGarden {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("SignalGarden",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("smooth",s(double[].class,int.class),new double[]{0,3,0},1),1.5,1,1.5);
            ui("SignalGarden");
            System.out.println("Supervisor acceptance passed; discovery-signal-garden");
        }
    }
    public static final class EchoMirror {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("EchoMirror",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("echo",s(double[].class,int.class,double.class),new double[]{1,0,0,0},2,.5),1,0,.5,0);
            ui("EchoMirror");
            System.out.println("Supervisor acceptance passed; discovery-echo-mirror");
        }
    }
    public static final class TinyCompass {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("TinyCompass",method,types,args);}
        public static void main(String[] args)throws Exception{
            arr((double[])c("move",s(double.class,double.class,double.class,double.class),1.,2.,Math.PI/2,3.),1,5);
            ui("TinyCompass");
            System.out.println("Supervisor acceptance passed; discovery-tiny-compass");
        }
    }
    public static final class DominoGarden {
        static Object c(String method,Class<?>[] types,Object... args)throws Exception{return invoke("DominoGarden",method,types,args);}
        public static void main(String[] args)throws Exception{
            ints((int[])c("topple",s(int[].class,int.class),new int[]{2,1,1,0,1,0},3),2,2,1,0,1,0);
            ui("DominoGarden");
            System.out.println("Supervisor acceptance passed; discovery-domino-garden");
        }
    }
}
