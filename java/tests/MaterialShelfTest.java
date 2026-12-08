import capabilities.MaterialShelf;
import java.nio.file.*;
import java.util.Arrays;
public final class MaterialShelfTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        var dir=Files.createTempDirectory("material-shelf-test");var path=dir.resolve("shelf.bin");
        try{
            byte[] input={1,2,3};var a=new MaterialShelf.Material("A","Atlas",input,2);input[2]=9;
            MaterialShelf.publish(path,a);var b=MaterialShelf.read(path);var c=MaterialShelf.read(path);
            check(Arrays.equals(b.bytes(),new byte[]{1,2,3})&&b.offset()==2&&b.identity().equals(c.identity()));
            check(a.identity().equals(new MaterialShelf.Material("Different label","Pond",a.bytes(),2).identity()));
            check(!a.identity().equals(new MaterialShelf.Material("A","Atlas",a.bytes(),0).identity()));
            MaterialShelf.publish(path,new MaterialShelf.Material("B","Pond",new byte[]{4},0));check(MaterialShelf.read(path).bytes()[0]==4);
            byte[] raw=Files.readAllBytes(path);raw[raw.length-1]^=1;Files.write(path,raw);
            try{MaterialShelf.read(path);throw new AssertionError("Accepted corruption");}catch(java.io.IOException expected){}
            System.out.println("MaterialShelfTest passed");
        }finally{Files.deleteIfExists(path);Files.deleteIfExists(dir);}
    }
}
