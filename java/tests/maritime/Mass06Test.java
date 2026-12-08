package maritime;

public final class Mass06Test {
    static void near(double a,double b){if(Math.abs(a-b)>1e-9)throw new AssertionError(a+" != "+b);}
    static void equal(String a,String b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
    public static void main(String[] args){
        near(Mass06.kilograms(1),.001);
        near(Mass06.kilograms(1000),1);
        near(Mass06.displacedKg(1,65536),65.536);
        near(Mass06.nativeDensity(65536)*Math.sqrt(.5),65.536);
        near(Mass06.densityKgM3(79)*Scale06.CELL_VOLUME_M3,.079);
        equal(Mass06.label(0),"0 g");equal(Mass06.label(999),"999 g");
        equal(Mass06.label(1001),"1.001 kg");equal(Mass06.label(65536),"65.536 kg");
        equal(Mass06.label(1000000),"1 t");
        System.out.println("Mass06 conversions and labels passed.");
    }
}
