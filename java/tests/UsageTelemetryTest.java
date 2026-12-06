package shared;
import java.util.Map;
public final class UsageTelemetryTest {
    public static void main(String[] args){
        if(!UsageTelemetry.buttonId("Open file").equals("Open file"))throw new AssertionError();
        if(!UsageTelemetry.buttonId("private filename").equals("other-button"))throw new AssertionError();
        if(!UsageTelemetry.operationId("private-query").equals("other-operation"))throw new AssertionError();
        if(!UsageTelemetry.instrumentId("private title").equals("unclassified"))throw new AssertionError();
        if(!UsageTelemetry.instrumentId("File Creature / Pond").equals("file-creature")||!UsageTelemetry.buttonId("Make sound").equals("Make sound")||!UsageTelemetry.operationId("pond-ingest").equals("pond-ingest"))throw new AssertionError();
        if(!UsageTelemetry.instrumentId("Genefall").equals("genefall")||!UsageTelemetry.buttonId("Explore Genefall").equals("Explore Genefall")||!UsageTelemetry.operationId("genefall-plant").equals("genefall-plant"))throw new AssertionError();
        var s=new UsageTelemetry.Stats(1,"keflex");
        s.action("Ingest");s.input("press:button");s.time(true,true,System.nanoTime(),1000);
        s.operation("ordinary:ingest",true,20);s.operation("background:info",false,5);
        var record=s.drain();
        if(!record.get("active_ms").equals(1000L)||s.drain()!=null)throw new AssertionError();
        if(!(((Map<?,?>)((Map<?,?>)record.get("operations")).get("background:info")).get("failures").equals(1L)))throw new AssertionError();
        System.out.println("UsageTelemetryTest passed");
    }
}
