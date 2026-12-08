package maritime;

import java.util.*;

public final class Wind05Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static MaritimeAge.V v(double x,double y,double z){return Physics04.v(x,y,z);}
    static void scene(){
        var a=v(0,1,0);var b=v(0,2,0);var c=v(0,1,1);
        var samples=WindScene05.samples(List.of(new MaritimeAge.Tri(a,b,c,0,1)),key->7);
        check(samples.size()==1&&samples.get(0).material()==7,"material face retained");
        check(Math.abs(samples.get(0).area()-.5)<1e-8,"triangle area");
        var air=new Atmosphere05(79,36,5.5,0,1);
        var s=new WindScene05(v(0,5,0),v(1,0,0),air,0,0);
        var near=new WindScene05.Sample(v(2,5,0),v(-1,0,0),2,1);
        s.add(near,near.point(),near.normal(),v(0,0,0));
        var far=new WindScene05.Sample(v(-20,5,0),v(-1,0,0),2,2);
        s.add(far,far.point(),far.normal(),v(0,0,0));
        s.add(near,v(2,-1,0),near.normal(),v(0,0,0));
        var result=s.mix(1);
        check(result.size()==2&&result.get(0).material()==1&&result.get(0).pan()>0,"near windward source and spatial direction");
        check(result.get(0).gain()>result.get(1).gain(),"distance attenuation");
        check(s.mix(0).isEmpty(),"mute");
        var still=new WindScene05(v(0,5,0),v(1,0,0),new Atmosphere05(79,36,0,0,1),0,0);
        still.add(near,near.point(),near.normal(),v(0,0,0));check(still.mix(1).isEmpty(),"still air quiet");
    }
    public static void main(String[] args){
        Wind06Test.main(args);scene();System.out.println("Wind05: musical resonance and scene weighting passed.");
    }
}
