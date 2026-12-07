package capabilities;
import shared.Json;
import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;
public final class AntManagementReportTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("ant-management-fixture").toRealPath();
        try{
            Files.createDirectory(root.resolve("jobs"));
            Path local=Files.createDirectories(root.resolve(".worker-ants/native"));
            Path receipts=Files.createDirectories(local.resolve("receipts")),history=Files.createDirectories(local.resolve("receipt-history")),calls=Files.createDirectories(local.resolve("calls"));
            String secret="NEVER_EXPORT_PRIVATE_TEXT_7e831",rev="a".repeat(40),attempt="00000000-0000-0000-0000-000000000123",path="java/src/capabilities/Example.java";
            var job=new AntColony.Job("fixture","code","cultivation",secret,List.of(path),List.of(),Map.of(),"b".repeat(64));
            Map<String,Object> raw=new LinkedHashMap<>();
            raw.put("status","failed");raw.put("id","fixture");raw.put("attempt",attempt);raw.put("revision",rev);
            raw.put("report",Map.of("message",secret,"summary",secret,"reason","Combined local source did not compile "+secret,
                "error","IOException","changed_paths",List.of(path,"C:/Users/"+secret+".java"),
                "management_counters",Map.of("tool_read",3,"mutation_batches",1,secret,900),
                "verification",Map.of("check","javac","status","failed","diagnostics",
                    "C:/Users/"+secret+"/"+path+":42: error: cannot find symbol\n  symbol: "+secret)));
            json(receipts.resolve(job.key()+".json"),raw);json(history.resolve("duplicate.json"),raw);
            json(calls.resolve("one.json"),Map.of("job","fixture","attempt",attempt,"arm","arm1","state","known","cost",1234,"http_status",429,secret,secret));
            json(calls.resolve("two.json"),Map.of("job","fixture","attempt",attempt,"arm","arm1","state","unknown","reserve",10000));
            json(calls.resolve("three.json"),Map.of("job","fixture","arm","prior","state","known","cost",2000));
            Files.writeString(calls.resolve("bad.json"),"{broken");
            var snap=Map.of("revision",rev,"state","waiting","limit",16,"paused",false,"jobs",List.of(Map.of("id","fixture","delivery",Map.of("staged",2,"matching_checkout",1,"path",secret))),"active",List.of(),
                "events",List.of(Map.of("job","fixture","seq",1,"phase","error","detail",secret)),"budget",Map.of("spent",1234,"reserved",0,"cap",500000));
            AntManagementReport.publish(root,local,List.of(job),snap,"arm1");
            String output=Files.readString(root.resolve(AntManagementReport.FILE));
            check(!output.contains(secret),"Private value escaped report");
            check(!output.contains(attempt),"Raw attempt ID escaped");
            check(output.contains("missing_symbol")&&output.contains(path)&&output.contains("\"line\":42"),"Safe compiler location/category missing");
            check(output.contains("compile_failed"),"Blocker not classified");
            var parsed=map(Json.read(output));var row=map(list(parsed.get("jobs")).get(0));
            check(num(row.get("observed_terminal_attempts"))==1,"Duplicate receipt counted");
            var run=map(row.get("current_run_costs"));check(num(run.get("calls"))==2&&num(run.get("confirmed_microdollars"))==1234&&num(run.get("unknown_calls"))==1&&num(run.get("provider_http_rejections"))==1,"Current-run ledger wrong");
            check(num(map(row.get("observed_ledger_costs")).get("confirmed_microdollars"))==3234,"Historical cost wrong");
            check(num(map(parsed.get("cost_ledger_scan")).get("unreadable"))==1,"Malformed file not reported");
            check(AntManagementReport.benchmark("files=96 index_ms=12\nunknown=5\n"+secret+"=123").size()==2,"Numeric-only fixture metrics");
            Files.writeString(root.resolve(".telemetry-off"),"");AntManagementReport.publish(root,local,List.of(job),Map.of(),"");
            check(Files.readString(root.resolve(AntManagementReport.FILE)).equals(output),"Opt-out overwrote report");
            System.out.println("AntManagementReportTest passed");
        }finally{removeTree(root);}
    }
}
