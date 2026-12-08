package maritime;

public final class Surface06Test {
    static void near(double a,double b,String why){if(Math.abs(a-b)>1e-9)throw new AssertionError(why+": "+a+" != "+b);}
    static void point(double[] p,double x,double y,double z){near(p[0],x,"x");near(p[1],y,"y");near(p[2],z,"z");}
    public static void main(String[] args){
        near(Surface06.trait("0000ffff",0),0,"trait minimum");near(Surface06.trait("0000ffff",4),1,"trait maximum");
        point(Surface06.vertex(1,1,1,.5,.5,.5,0,1,0,0,0),1,1,1);
        point(Surface06.vertex(1,1,1,.5,.5,.5,0,1,0,1,0),.5,.5,.5);
        point(Surface06.vertex(1,1,1,.5,.5,.5,0,1,0,0,1),1,.5,1);
        point(Surface06.vertex(1,1,1,.5,.5,.5,0,1,0,.5,0),.75,.75,.75);
        point(Surface06.vertex(1,1,1,.5,.5,.5,0,0,0,0,1),.5,.5,.5);
        point(Surface06.vertex(101,1,-49,100.5,.5,-49.5,0,1,0,0,1),101,.5,-49);
        near(Surface06.relaxation(0,0),0,"faceted no relaxation");near(Surface06.relaxation(1,1),0,"planar no relaxation");near(Surface06.relaxation(1,0),.4,"smooth relaxation");
        System.out.println("Surface06: trait range, three geometry targets, projection, continuity and translation passed.");
    }
}
