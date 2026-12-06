import shared.Json;
import shared.PythonWorker;
import java.nio.file.Path;
import java.util.*;

public final class PythonWorkerTest {
    public static void main(String[] args) throws Exception {
        var sample=Map.of("text","C:\\A folder\\猫 \"quote\" \n","list",List.of(true,42));
        var decoded=(Map<?,?>)Json.read(Json.write(sample));
        check(sample.get("text").equals(decoded.get("text")));
        check(((List<?>)decoded.get("list")).get(1).equals(42L));
        try{Json.read("{\"a\":1,}");throw new AssertionError();}catch(IllegalArgumentException expected){}
        Path root=PythonWorker.projectRoot();
        try(PythonWorker p=new PythonWorker(root,PythonWorker.discover(root))){
            check(((Map<?,?>)p.request("hello",Map.of())).get("version").equals(1L));
            p.open("bytes","a");p.open("bytes","b");
            check(((Map<?,?>)p.call("a","peek",0,1)).get("hex").equals("41"));
            try{p.call("a","missing");throw new AssertionError();}catch(PythonWorker.RemoteError expected){}
            check(p.alive());
            p.open("ipc","c");
            var result=(Map<?,?>)p.call("c","roundtrip","猫");
            check(result.get("received").equals("猫"));
            check(((Map<?,?>)result.get("after")).get("empty").equals(2L));
            p.request("close",Map.of("name","a"));
            check(((Map<?,?>)p.request("instances",Map.of())).size()==2);
            p.request("shutdown",Map.of());
        }
        System.out.println("PythonWorkerTest passed");
    }
    static void check(boolean b){if(!b)throw new AssertionError();}
}
