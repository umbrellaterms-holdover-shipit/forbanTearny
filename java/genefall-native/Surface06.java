package genefallnative;
/** Deterministic material geometry. No rendering or world dependencies. */
final class Surface06 {
    static double trait(String hash,int offset){return Integer.parseInt(hash.substring(offset,offset+4),16)/65535.;}
    static double clamp(double v){return Math.max(0,Math.min(1,v));}
    /** A shared dual vertex, its original lattice corner, crossing mean and
     * summed outward crossing normals. Project onto a local mean plane for
     * planar materials; retain the corner for faceted ones. */
    static double[] vertex(double x,double y,double z,double mx,double my,double mz,
                           double nx,double ny,double nz,double smooth,double plane){
        smooth=clamp(smooth);plane=clamp(plane);
        double px=mx,py=my,pz=mz;
        double length2=nx*nx+ny*ny+nz*nz;
        if(length2>1e-12){
            double distance=((x-mx)*nx+(y-my)*ny+(z-mz)*nz)/length2;
            px=x-nx*distance;py=y-ny*distance;pz=z-nz*distance;
        }
        // All three targets depend on the shared crossing group, not the
        // triangle or material that will later emit this vertex.
        double fx=x+(mx-x)*smooth,fy=y+(my-y)*smooth,fz=z+(mz-z)*smooth;
        return new double[]{fx+(px-fx)*plane,fy+(py-fy)*plane,fz+(pz-fz)*plane};
    }
    static double relaxation(double smooth,double plane){return .40*clamp(smooth)*(1-clamp(plane));}
    private Surface06(){}
}
