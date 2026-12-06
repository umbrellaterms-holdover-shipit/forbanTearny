import capabilities.FileCreature;
import java.util.Arrays;

public final class FileCreatureTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        var bits=new FileCreature.Bits(new byte[]{(byte)0xaa,0x55},0);
        check(bits.next(2)==2&&bits.next(6)==42&&bits.next(8)==85&&bits.next(8)==170,"low-bit-first and wrap");
        var empty=FileCreature.grow(new byte[]{0},0,96);check(empty.organs().size()==1&&!empty.truncated(),"zero genome");
        var full=FileCreature.grow(new byte[]{(byte)255},0,17);check(full.organs().size()==17&&full.truncated(),"bounded all-ones");
        var data=FileCreature.sample();var a=FileCreature.grow(data,0,64);
        check(a.equals(FileCreature.grow(data,0,64))&&a.organs().size()>1,"repeatable branching");
        check(a.organs().get(0).children()==3&&a.organs().get(0).angle()==42,"root fields");
        byte saved=data[0];FileCreature.flip(data,0,0);check(data[0]!=saved,"mutation");FileCreature.flip(data,0,0);check(data[0]==saved,"reversible");
        check(FileCreature.address(FileCreature.grow(new byte[]{1,2},1,1).organs().get(0),3,2)==0,"wrapped provenance");
        var m=new FileCreature.Motion(a);m.poke(0);m.step();
        check(m.energy[1]>0&&m.energy[0]<1,"pulse propagation");
        for(int i=0;i<10000;i++)m.step();
        check(Arrays.stream(m.energy).allMatch(v->Double.isFinite(v)&&v>=0&&v<=1),"bounded dynamics");
        byte[] pcm=m.audition(0);check(pcm.length==48000&&Arrays.mismatch(pcm,new byte[pcm.length])>=0,"audible pulse data");
        System.out.println("FileCreatureTest passed");
    }
}
