package maritime;

/** Pure atmosphere tests; no Jolt or graphics dependencies. */
public final class Atmosphere05Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static void near(double a,double b,double tolerance,String why){check(Math.abs(a-b)<=tolerance,why+": "+a+" vs "+b);}
    public static void main(String[] args){
        var a=new Atmosphere05(79,36,5.5,0,1);
        near(a.density(0),79,1e-10,"sea density");
        near(a.density(-10),79,1e-10,"below sea reference");
        near(a.density(36),79/Math.E,1e-10,"scale height");
        near(a.density(a.equilibrium(20)),20,1e-10,"neutral altitude");
        check(a.density(5)>20&&a.density(100)<20,"restoring buoyancy across equilibrium");
        check(a.equilibrium(100)==0&&Double.isInfinite(a.equilibrium(0)),"equilibrium edge cases");
        var wind=a.wind(0,0,0);near(wind.x(),5.5,1e-10,"base wind X");near(wind.z(),0,1e-10,"base wind Z");
        for(int region=-20;region<=20;region++){
            double x=region*48.;var l=a.wind(x-.00001,48,33);var r=a.wind(x+.00001,48,33);
            check(Math.hypot(l.x()-r.x(),l.z()-r.z())<.00001,"continuous across chunk edge");
        }
        var later=a.wind(0,0,20);check(Math.hypot(wind.x()-later.x(),wind.z()-later.z())>.01,"slow temporal change");
        var calm=new Atmosphere05(79,36,0,90,1);near(calm.wind(10,10,100).speed(),0,0,"zero wind");
        var east=new Atmosphere05(79,36,5.5,90,1);near(east.wind(0,0,0).z(),5.5,1e-10,"heading");
        near(a.dragMagnitude(2,.001,1,10,1./60),.002,1e-10,"quadratic drag");
        near(a.dragMagnitude(0,.001,1,10,1./60),0,0,"zero relative flow");
        near(a.dragMagnitude(100,.001,1,.000001,1./60),.000025,1e-12,"bounded light mass acceleration");
        check(a.dragMagnitude(.001,1,1000,.000001,1./60)<=.000001*.001*.5*60,"no drag overshoot");
        boolean rejected=false;try{new Atmosphere05(79,0,5,0,1);}catch(IllegalArgumentException e){rejected=true;}
        check(rejected,"reject invalid density scale");
        System.out.println("Atmosphere05: density, equilibrium, continuity, direction, drag and configuration passed.");
    }
}
