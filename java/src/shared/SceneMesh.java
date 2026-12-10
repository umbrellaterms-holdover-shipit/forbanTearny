package shared;

/** Small device-independent colored cube mesh, position/RGB, 36 vertices. */
public final class SceneMesh {
    private SceneMesh(){}
    public static float[] cube(){
        float[][] points={{-1,-1,-1},{1,-1,-1},{1,1,-1},{-1,1,-1},{-1,-1,1},{1,-1,1},{1,1,1},{-1,1,1}};
        int[][] faces={{4,5,6,7},{1,0,3,2},{0,4,7,3},{5,1,2,6},{3,7,6,2},{0,1,5,4}};
        float[][] colors={{.22f,.73f,.67f},{.24f,.44f,.72f},{.32f,.54f,.78f},{.68f,.42f,.64f},{.93f,.75f,.36f},{.19f,.36f,.46f}};
        int[] order={0,1,2,0,2,3};
        float[] mesh=new float[36*6];int at=0;
        for(int face=0;face<faces.length;face++)for(int corner:order){
            for(float x:points[faces[face][corner]])mesh[at++]=x*.55f;
            for(float x:colors[face])mesh[at++]=x;
        }
        return mesh;
    }
}
