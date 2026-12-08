package maritime;

/** Continuous atmosphere. Density is in grams per raw cell;
 * distance and wind speed use the same world units as the physics engine.
 * No region seeds, weather simulation, or runtime resources. */
final class Atmosphere05 {
    static final double DEFAULT_DENSITY=Mass06.DEFAULT_AIR_GRAMS_PER_CELL, DEFAULT_SCALE=Scale06.cells(36.), DEFAULT_WIND=Scale06.cells(5.5);
    final double seaDensity,scaleHeight,windSpeed,heading,dragCoefficient;
    record Wind(double x,double z){double speed(){return Math.hypot(x,z);}}
    Atmosphere05(double seaDensity,double scaleHeight,double windSpeed,double headingDegrees,double dragCoefficient){
        this.seaDensity=checked(seaDensity,0,1e9,"air density");
        this.scaleHeight=checked(scaleHeight,1,10000,"air scale height");
        this.windSpeed=checked(windSpeed,0,100,"wind speed");
        this.heading=Math.toRadians(checked(headingDegrees,-360,360,"wind heading"));
        this.dragCoefficient=checked(dragCoefficient,0,100,"air drag");
    }
    Atmosphere05(){this(property("airDensity",DEFAULT_DENSITY),property("airScaleHeight",DEFAULT_SCALE),
        property("windSpeed",DEFAULT_WIND),property("windHeading",0),property("airDrag",1));}
    static double property(String key,double fallback){return Double.parseDouble(System.getProperty("maritime."+key,Double.toString(fallback)));}
    static double checked(double v,double min,double max,String label){
        if(!Double.isFinite(v)||v<min||v>max)throw new IllegalArgumentException("Invalid "+label+": "+v);
        return v;
    }
    double density(double altitude){
        // Sea level is zero; air under water is never sampled as fluid.
        return seaDensity*Math.exp(-Math.max(0,altitude)/scaleHeight);
    }
    double equilibrium(double bytesPerCell){
        if(bytesPerCell<=0)return Double.POSITIVE_INFINITY;
        if(bytesPerCell>=seaDensity)return 0;
        return scaleHeight*Math.log(seaDensity/bytesPerCell);
    }
    Wind wind(double x,double z,double seconds){
        // Long spatial wavelengths, slow temporal variation, continuous
        // across region borders. A zero speed is genuinely still air.
        x=Scale06.metres(x);z=Scale06.metres(z);
        double a=heading+.28*Math.sin(x/180+z/260+seconds/95)
                         +.13*Math.sin(z/95-seconds/57);
        double speed=windSpeed*(1+.22*Math.sin(x/110-z/210+seconds/47)
                                +.10*Math.sin(z/75+seconds/31));
        return new Wind(speed*Math.cos(a),speed*Math.sin(a));
    }
    // Units: normalized mass, normalized density (water = 1), area in
    // nominal cell cross sections. Cap explicit force integration so tiny
    // genomes cannot receive arbitrarily large accelerations in one tick.
    double dragMagnitude(double relativeSpeed,double density,double area,double mass,double dt){
        if(relativeSpeed<=0||density<=0||area<=0||mass<=0)return 0;
        double physical=.5*dragCoefficient*density*area*relativeSpeed*relativeSpeed;
        return Math.min(physical,Math.min(mass*25,mass*relativeSpeed*.5/dt));
    }
}
