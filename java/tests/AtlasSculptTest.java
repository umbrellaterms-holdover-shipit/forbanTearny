import capabilities.AtlasSculpt;
import java.util.Arrays;
public final class AtlasSculptTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        double[] source={0,0,0,1,2,3};
        var s=new AtlasSculpt(source);s.begin();s.translate(1,2,-1,4);s.translate(1,1,0,0);check(s.finish());
        check(Arrays.equals(s.snapshot(),new double[]{0,0,0,4,1,7}));check(source[3]==1);
        check(s.undo()&&Arrays.equals(s.snapshot(),source));check(s.redo()&&s.snapshot()[5]==7);
        s.undo();s.translate(0,1,0,0);s.finish();check(!s.redo());
        var t=new AtlasSculpt(new double[9]);t.terrain(3,4,1,.8);t.finish();check(t.snapshot()[4]==.8&&t.snapshot()[1]==.4&&t.snapshot()[0]==0);
        t.terrain(3,4,0,-1);t.finish();check(t.snapshot()[4]==0);
        var v=new AtlasSculpt(new double[27]);v.voxel(3,2,1,2,.75);v.finish();check(v.snapshot()[23]==.75);v.fill(0);v.finish();check(v.undo()&&v.snapshot()[23]==.75);
        double yaw=.72,pitch=-.31;double[] d=AtlasSculpt.worldDelta(2,3,yaw,pitch);
        double a=d[0]*Math.cos(yaw)+d[2]*Math.sin(yaw),b=-d[0]*Math.sin(yaw)+d[2]*Math.cos(yaw);
        check(Math.abs(a-2)<1e-12&&Math.abs(d[1]*Math.cos(pitch)-b*Math.sin(pitch)-3)<1e-12);
        check(Math.abs(d[1]*Math.sin(pitch)+b*Math.cos(pitch))<1e-12);
        System.out.println("AtlasSculptTest passed");
    }
}
