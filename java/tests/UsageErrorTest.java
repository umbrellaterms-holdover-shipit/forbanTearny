package shared;
import java.util.*;
public final class UsageErrorTest {
    public static void main(String[] args){
        var details=ErrorDetails.java(new IllegalArgumentException("PRIVATE_SENTINEL"));
        if(!details.get("type").equals("IllegalArgumentException")||Json.write(details).contains("PRIVATE_SENTINEL"))throw new AssertionError();
        var remote=ErrorDetails.python(Map.of("type","PRIVATE_SENTINEL","frames",List.of(Map.of("source","C:/private","line",12),Map.of("source","forbantearny.playground.worker","line",25))));
        if(!remote.get("type").equals("other-error")||((List<?>)remote.get("frames")).size()!=1)throw new AssertionError();
        var s=new UsageTelemetry.Stats(1,"keflex");
        var d=new LinkedHashMap<String,Object>(details);d.put("operation","ingest");d.put("background",false);
        if(s.failure(d)==null||s.failure(d)!=null||s.drainFailures().size()!=1)throw new AssertionError();
        System.out.println("UsageErrorTest passed");
    }
}
