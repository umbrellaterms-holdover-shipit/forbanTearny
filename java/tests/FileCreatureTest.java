import capabilities.FileCreature;
import java.util.Arrays;

public final class FileCreatureTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args) throws Exception {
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
        var p=java.nio.file.Files.createTempFile("pond",".bin");
        try{
            try(var f=new java.io.RandomAccessFile(p.toFile(),"rw")){f.setLength(capabilities.FilePond.MAX_FILE_BYTES);f.seek(f.length()-1);f.write(0x83);f.seek(0);f.write(0x45);}
            var genome=capabilities.FilePond.read(p,capabilities.FilePond.MAX_FILE_BYTES-1);
            check(genome.bytes().length==384&&(genome.bytes()[0]&255)==0x83&&(genome.bytes()[1]&255)==0x45,"256 MiB region wraps without reading full file");
            var swimmer=new capabilities.FilePond.Swimmer(capabilities.FilePond.sample(1),200,200,0);
            swimmer.ripple(190,200,2);for(int i=0;i<180;i++)swimmer.step(500,500,.5);
            check(Double.isFinite(swimmer.x)&&Double.isFinite(swimmer.y)&&Math.hypot(swimmer.x-200,swimmer.y-200)>1,"responsive moving swimmer");
            var aGenome=capabilities.FilePond.sample(0);
            check(!Arrays.equals(aGenome.bytes(),aGenome.mutate(new java.util.Random(3),8).bytes()),"mutant differs");
            check(capabilities.FilePond.Genome.cross(aGenome,aGenome,new java.util.Random(2)).bytes().length==aGenome.bytes().length,"hybrid size");
            try(var f=new java.io.RandomAccessFile(p.toFile(),"rw")){f.setLength(capabilities.FilePond.MAX_FILE_BYTES+1);}
            boolean rejected=false;try{capabilities.FilePond.read(p,0);}catch(java.io.IOException e){rejected=true;}check(rejected,"oversize rejected");
        }finally{java.nio.file.Files.deleteIfExists(p);}
        check(capabilities.FilePond.wrap(1001,1000)==1&&capabilities.FilePond.wrap(-1,1000)==999,"world wraps");
        check(capabilities.FilePond.delta(999,1,1000)==2,"shortest seam displacement");
        var s=new capabilities.FilePond.Swimmer(capabilities.FilePond.sample(1),999,100,0);
        s.grab();s.drag(1002,-2);s.step(1000,1000,1);
        check(s.x==2&&s.y==998,"held drag wraps and ignores current");s.release();
        s.eat();s.call();check(s.meals==1&&s.nourishment==1&&s.callGlow==1,"actions");
        var folder=java.nio.file.Files.createTempDirectory("pond-random");
        try{var valid=folder.resolve("one.bin");java.nio.file.Files.write(valid,new byte[]{1});java.nio.file.Files.createFile(folder.resolve("empty"));
            check(capabilities.FilePond.randomFile(folder,new java.util.Random(2)).equals(valid),"random eligible file");
            java.nio.file.Files.delete(valid);java.nio.file.Files.delete(folder.resolve("empty"));
        }finally{java.nio.file.Files.deleteIfExists(folder);}
        var eater=new capabilities.FilePond.Swimmer(new capabilities.FilePond.Genome("A",null,2,0,new byte[]{1,2}),999,50,0);
        var meal=new byte[]{4,8,16};var ingested=eater.genome.ingest(meal,1);
        check(Arrays.equals(ingested.bytes(),new byte[]{4,9,18}),"zero pad rotate xor");
        eater.bite();check(eater.biteTicks>0,"eat is active action");eater.ingest(meal);check(eater.meals==1&&eater.biteTicks==0&&eater.genome.source()==null,"ingestion redevelops");
        var near=capabilities.PondAudio.spatial(1,50,999,50);var far=capabilities.PondAudio.spatial(300,50,999,50);
        check(near.gain()>far.gain()&&near.lowpass()>far.lowpass()&&near.pan()>0,"spatial audio seam, attenuation and filtering");
        System.out.println("FileCreatureTest passed");
    }
}
