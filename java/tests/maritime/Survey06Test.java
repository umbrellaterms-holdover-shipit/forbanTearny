package maritime;

import java.nio.file.*;
import java.util.concurrent.CancellationException;

public final class Survey06Test {
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("survey06-").toRealPath();
        Path root=Files.createDirectory(base.resolve("source")),excluded=Files.createDirectory(root.resolve("saves"));
        Path file=Files.writeString(root.resolve("material"),"abc");
        check(Survey06.available(file,3,root,excluded),"unchanged file");
        Files.writeString(file,"changed");
        check(!Survey06.available(file,3,root,excluded),"changed size");
        check(!Survey06.inside(excluded.resolve("data"),root,excluded),"save exclusion");
        check(!Survey06.inside(root.resolve("../outside"),root,excluded),"outside root");
        try{Survey06.validateEntry(base.resolve("private"),1,root,excluded);throw new AssertionError("outside cache entry accepted");}catch(java.io.IOException expected){}
        try{Survey06.validateEntry(file,-1,root,excluded);throw new AssertionError("negative size accepted");}catch(java.io.IOException expected){}
        var cancel=new Survey06.Cancel();cancel.check();cancel.request();
        check(cancel.requested(),"cancel state");
        try{cancel.check();throw new AssertionError("cancel ignored");}catch(CancellationException expected){}
        Survey06.check(null);
        System.out.println("Survey06 tests passed.");
    }
}
