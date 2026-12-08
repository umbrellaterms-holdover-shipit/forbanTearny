package maritime;

public final class Scale06Test {
    static void near(double a,double b,String why){if(Math.abs(a-b)>1e-8)throw new AssertionError(why+": "+a+" != "+b);}
    public static void main(String[] args){
        near(Scale06.METRES_PER_CELL,.25,"half linear spacing");
        near(Scale06.CELL_VOLUME_M3/Math.sqrt(.5),.015625,"one sixty-fourth original volume");
        near(Scale06.metres(Scale06.EYE),1.62,"eye height preserved");
        near(Scale06.metres(Scale06.cells(9.81)),9.81,"acceleration conversion");
        near(Scale06.metres(48.),12,"physical region width");
        near(Scale06.metres(Scale06.cells(3.6)),3.6,"walking speed");
        System.out.println("Scale06 spatial conversions passed.");
    }
}
