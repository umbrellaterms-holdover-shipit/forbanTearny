import capabilities.AtlasCabinet;
import java.nio.file.*;
import java.util.*;

public final class AtlasCabinetTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("atlas-cabinet-test"),path=dir.resolve("cabinet.bin");
        try{
            AtlasCabinet c=AtlasCabinet.load(path);byte[] data={1,2,3,4};
            var a=c.keep("Parent",data,2,List.of(),"Root");data[2]=99;check(a.bytes()[2]==3);
            var b=c.keep("Child",new byte[]{7,8},1,List.of(a.id()),"Bit change");
            c.save(path);var restored=AtlasCabinet.load(path);check(restored.all().size()==2&&restored.total()==6);
            check(restored.get(a.id()).offset()==2&&restored.get(b.id()).parents().equals(List.of(a.id())));
            check(!restored.remove(a.id())&&restored.remove(b.id())&&restored.remove(a.id()));
            byte[] invalid=Files.readAllBytes(path);Files.write(path,Arrays.copyOf(invalid,invalid.length-1));
            try{AtlasCabinet.load(path);throw new AssertionError("Accepted truncation");}catch(java.io.IOException expected){}
            System.out.println("AtlasCabinetTest passed");
        }finally{Files.deleteIfExists(path);Files.deleteIfExists(dir);}
    }
}
