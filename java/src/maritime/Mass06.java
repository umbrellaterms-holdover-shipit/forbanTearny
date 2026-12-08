package maritime;

import java.util.Locale;

/** Genome length is mass in grams; native mass is kilograms.
 * Positions and volumes remain in lattice units at the native boundary. */
final class Mass06 {
    static final double DEFAULT_WATER_GRAMS_PER_CELL=8192;
    static final double DEFAULT_AIR_GRAMS_PER_CELL=9.875;
    static double kilograms(double grams){return grams/1000.;}
    static double densityKgM3(double gramsPerCell){return kilograms(gramsPerCell)/Scale06.CELL_VOLUME_M3;}
    static double nativeDensity(double gramsPerCell){return kilograms(gramsPerCell)/Math.sqrt(.5);}
    static double displacedKg(double cells,double gramsPerCell){return cells*kilograms(gramsPerCell);}
    static String label(double grams){
        if(grams==0)return "0 g";
        if(grams<1000)return String.format(Locale.ROOT,"%.0f g",grams);
        if(grams<1e6)return decimal(grams/1000)+" kg";
        return decimal(grams/1e6)+" t";
    }
    private static String decimal(double value){return String.format(Locale.ROOT,"%.3f",value).replaceFirst("0+$","").replaceFirst("\\.$","");}
    private Mass06(){}
}
