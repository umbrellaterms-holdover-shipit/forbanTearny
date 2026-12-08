package maritime;

import java.nio.file.*;
import java.io.IOException;
public final class WorldCopy06Test {
    static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("maritime-copy-").toRealPath();
        try{
            Path original=Files.createDirectory(base.resolve("original"));
            Files.writeString(original.resolve("current"),"0");
            Files.createDirectories(original.resolve("slot-0"));
            Files.writeString(original.resolve("slot-0/world.ma3"),"fixture");
            Path copy=base.resolve("copy");WorldCopy06.copy(original,copy);
            check(Files.readString(copy.resolve("current")).equals("0"),"pointer copied");
            check(Files.readString(copy.resolve("slot-0/world.ma3")).equals("fixture"),"nested save copied");
            Files.writeString(copy.resolve("current"),"1");
            check(Files.readString(original.resolve("current")).equals("0"),"independent files");
            try{WorldCopy06.copy(original,copy);throw new AssertionError("overwrite accepted");}catch(IOException expected){}
            try{WorldCopy06.copy(original,original.resolve("nested"));throw new AssertionError("recursive copy accepted");}catch(IOException expected){}
            check(!Files.exists(original.resolve("nested")),"no partial nested copy");
            boolean linked=false;
            try{Files.createSymbolicLink(original.resolve("link"),copy.resolve("current"));linked=true;}catch(IOException|UnsupportedOperationException|SecurityException unavailable){}
            if(linked){
                Path invalid=base.resolve("invalid");
                try{WorldCopy06.copy(original,invalid);throw new AssertionError("link accepted");}catch(IOException expected){}
                check(!Files.exists(invalid),"failed copy cleaned up");
            }
            System.out.println("WorldCopy06: nested copy, independence, overwrite and recursion protections passed; link fixture "+(linked?"passed":"unavailable"));
        }finally{WorldCopy06.remove(base);}
    }
}
