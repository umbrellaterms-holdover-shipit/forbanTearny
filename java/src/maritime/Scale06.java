package maritime;

/** Prototype 6 spatial convention. Geometry and storage remain in FCC lattice
 * units; physical distances, speed and acceleration convert at their boundary.
 * One nearest-neighbor spacing is 0.25 m. Time remains seconds. */
final class Scale06 {
    static final double METRES_PER_CELL=.25;
    static final double CELLS_PER_METRE=1/METRES_PER_CELL;
    static final double CELL_VOLUME_M3=Math.sqrt(.5)*METRES_PER_CELL*METRES_PER_CELL*METRES_PER_CELL;
    static final double EYE_METRES=1.62;
    static final double EYE=cells(EYE_METRES);
    static double cells(double metres){return metres*CELLS_PER_METRE;}
    static float cells(float metres){return (float)(metres*CELLS_PER_METRE);}
    static double metres(double cells){return cells*METRES_PER_CELL;}
    static float metres(float cells){return (float)(cells*METRES_PER_CELL);}
    private Scale06(){}
}
