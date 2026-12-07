package capabilities;

import shared.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;
import static capabilities.AntWorkspace.*;

/**
 * Deliberately public management projection. No raw receipt, tool command, model
 * output, exception message, local path, source text or credential is serialized.
 * Everything in the output is constructed from fixed fields and trusted board IDs.
 */
final class AntManagementReport {
    private AntManagementReport(){}
    static final String FILE="jobs/colony-management.json";
    static final int SCAN_LIMIT=4096, FILE_LIMIT=256*1024, REPORT_LIMIT=2*1024*1024;
    static final long SCAN_BYTES=16L*1024*1024,SCAN_NANOS=java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
    static final Set<String> STATES=Set.of("queued","running","passed","failed","blocked","applied","reported","already-present","candidate","sleeping","yielded","interrupted");
    static final Set<String> PHASES=Set.of("starting","thinking","waiting-slot","waiting-compiler","mechanical","tool","verify","integrate","queued","passed","failed","blocked","applied","reported","already-present","candidate","sleeping","yielded","interrupted","error","ready","retry","billing");
    static final Set<String> KINDS=Set.of("code","remodel","research","idea-audit","telemetry-audit","java-compile","reviewed-test","sibling-inventory");
    static final Set<String> ERROR_TYPES=Set.of("IOException","IllegalArgumentException","IllegalStateException","SecurityException","AssertionError","NoSuchFileException","FileSystemException","AccessDeniedException","AtomicMoveNotSupportedException","InterruptedException","TimeoutException","HttpTimeoutException","HttpConnectTimeoutException","ConnectException","UnknownHostException","SocketException","ExecutionException","NullPointerException","NumberFormatException","UnsupportedOperationException");
    static final List<String> COUNTERS=List.of("tool_list","tool_read","tool_search","tool_actions","tool_verify","tool_rejected","repeat_observation","mutation_batches","new_observations","verify_passed","verify_failed","exceptions","calls");
    static final Set<String> BENCH_KEYS=Set.of("files","input_paragraphs","index_ms","files_per_second","first_query_p50_ms","first_query_p95_ms","warm_p95_ms","concurrent_queries","concurrent_p95_ns","edt_samples","edt_p95_ns","heap_delta_bytes","writer_completion_ms","uncontended_ms","first_query_p50_us","first_query_p95_us","warm_p50_us","warm_p95_us","heap_peak_delta_bytes","cancel_latency_ns");
    static final Pattern DIAGNOSTIC=Pattern.compile("(?:^|/)((?:java/src|java/tests)/[A-Za-z0-9_.$ /-]+\\.java):(\\d{1,7}):\\s*(error|warning):\\s*(.*)");
    static final Pattern FRAME=Pattern.compile("\\(([A-Za-z0-9_$]+\\.java):(\\d{1,7})\\)");
    static final Pattern METRIC=Pattern.compile("([a-z_][a-z_0-9]*)=(-?\\d{1,16}(?:\\.\\d{1,8})?)");
    static Map<?,?> obj(Object o){return o instanceof Map<?,?> m?m:Map.of();}
    static List<?> arr(Object o){return o instanceof List<?> l?l:List.of();}
    static String str(Object o){return o instanceof String s?s:"";}
    static String pick(Object o,Set<String> allowed){String s=str(o);return allowed.contains(s)?s:"unknown";}
    static String revisionId(Object o){String s=str(o);return s.matches("[0-9a-f]{40,64}")?s:"unknown";}
    static boolean attemptId(String s){return s.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
    static long count(Object o){return o instanceof Number n?Math.max(0,Math.min(1_000_000_000_000L,n.longValue())):0;}
    static Map<String,Object> nums(Map<?,?> input,Collection<String> keys){
        Map<String,Object> out=new LinkedHashMap<>();
        for(String k:keys)if(input.get(k) instanceof Number)out.put(k,count(input.get(k)));
        return out;
    }
    static String errorType(Object o){return pick(o,ERROR_TYPES);}
    static String category(String s){
        // Only a fixed category leaves the process, never the original text.
        String x=s.toLowerCase(Locale.ROOT);
        if(x.contains("run request limit"))return "request_limit";
        if(x.contains("output token allowance exhausted"))return "output_token_limit";
        if(x.contains("three unusable native source responses"))return "invalid_native_source";
        if(x.contains("allowance exhausted"))return "budget_limit";
        if(x.contains("set your openrouter key"))return "credential_unavailable";
        if(x.contains("provider rejected request"))return "provider_rejected";
        if(x.contains("checkpoint conflicts")||x.contains("touched source changed")||x.contains("local java changed")||x.contains("assignment changed"))return "source_conflict";
        if(x.contains("graphics jars missing"))return "missing_local_dependency";
        if(x.contains("compiler unavailable")||x.contains("installed jdk")||x.contains("reviewed process"))return "compiler_or_runtime_unavailable";
        if(x.contains("combined local source did not compile")||x.contains("fixture did not compile"))return "compile_failed";
        if(x.contains("fixture failed"))return "test_failed";
        if(x.contains("three turns without")||x.contains("no progress in slice")||x.contains("repeated finish attempts"))return "no_progress";
        if(x.contains("unusable model commands"))return "invalid_model_commands";
        if(x.contains("required changed deliverables incomplete"))return "missing_changed_deliverables";
        if(x.contains("no edits"))return "no_edits";
        if(x.contains("work slice yielded"))return "continuation";
        if(x.contains("run application disabled")||x.contains("not authorized")||x.contains("structural only"))return "application_not_authorized";
        if(x.contains("stopped")||x.contains("previous process ended"))return "interrupted";
        if(x.contains("cannot find symbol"))return "missing_symbol";
        if(x.contains("does not exist"))return "missing_package_or_type";
        if(x.contains("incompatible types")||x.contains("no suitable method")||x.contains("cannot be applied"))return "type_or_signature_mismatch";
        if(x.contains("preview feature")||x.contains("not supported in -source"))return "java_version";
        if(x.contains("already defined")||x.contains("duplicate class"))return "duplicate_definition";
        if(x.contains("unreported exception"))return "unhandled_exception";
        if(x.contains("private access")||x.contains("not public")||x.contains("cannot be accessed"))return "access_violation";
        if(x.contains("expected")||x.contains("illegal start")||x.contains("reached end of file"))return "syntax";
        if(x.contains("assertionerror"))return "assertion_failed";
        if(x.contains("exception"))return "exception";
        return "unspecified";
    }
    static List<Map<String,Object>> diagnostics(String raw,Set<String> allowed,boolean reviewed){
        List<Map<String,Object>> out=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        String input=raw.length()>12000?raw.substring(0,12000):raw;
        for(String line:input.replace('\\','/').split("\\R")){
            Matcher m=DIAGNOSTIC.matcher(line);
            if(m.find()){
                String path=m.group(1),cat=category(m.group(4));
                Map<String,Object> d=new LinkedHashMap<>();
                d.put("severity",m.group(3));d.put("category",cat);
                if(allowed.contains(path)){d.put("source",path);d.put("line",Long.parseLong(m.group(2)));}
                else d.put("source","unlisted");
                if(seen.add(Json.write(d)))out.add(d);
            }else if(reviewed){
                Matcher f=FRAME.matcher(line);
                if(f.find()){
                    List<String> matches=allowed.stream().filter(p->p.endsWith("/"+f.group(1))).toList();
                    if(matches.size()==1){
                        var d=Map.<String,Object>of("category","fixture_stack_frame","source",matches.get(0),"line",Long.parseLong(f.group(2)));
                        if(seen.add(Json.write(d)))out.add(d);
                    }
                }else if(line.contains("AssertionError")&&seen.add("assertion"))out.add(Map.of("category","assertion_failed"));
            }
            if(out.size()>=12)break;
        }
        return out;
    }
    static Map<String,Object> benchmark(String raw){
        Map<String,Object> out=new TreeMap<>();
        if(raw.length()>12000)return out;
        for(String line:raw.split("\\R")){
            // A line must consist exclusively of recognized numeric fields.
            Map<String,Object> row=new LinkedHashMap<>();boolean valid=true;
            for(String token:line.trim().split(" +")){
                Matcher m=METRIC.matcher(token);
                if(!m.matches()||!BENCH_KEYS.contains(m.group(1))){valid=false;break;}
                try{
                    String v=m.group(2);
                    Number n=v.contains(".")?Double.valueOf(v):Long.valueOf(v);
                    if(!Double.isFinite(n.doubleValue())||Math.abs(n.doubleValue())>1e15){valid=false;break;}
                    row.put(m.group(1),n);
                }catch(NumberFormatException e){valid=false;break;}
            }
            if(valid)out.putAll(row);
        }
        return out;
    }
    static Map<String,Object> check(Map<?,?> raw,Set<String> allowed,boolean reviewed){
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("status",pick(raw.get("status"),STATES));
        out.put("check",pick(raw.get("check"),Set.of("javac","structural-only","reviewed-test")));
        if(raw.containsKey("mode"))out.put("mode",pick(raw.get("mode"),Set.of("full","targeted")));
        if(raw.containsKey("phase"))out.put("phase",pick(raw.get("phase"),Set.of("compile","execution")));
        out.putAll(nums(raw,List.of("sources","elapsed_ms")));
        if(raw.get("exit_code") instanceof Number n)out.put("exit_code",Math.max(-255,Math.min(255,n.intValue())));
        String reason=category(str(raw.get("reason")));if(!reason.equals("unspecified"))out.put("reason_code",reason);
        String rawDiagnostics=str(raw.get("diagnostics"));
        if(reviewed)rawDiagnostics+="\n"+str(raw.get("output"));
        var ds=diagnostics(rawDiagnostics,allowed,reviewed);
        if(!ds.isEmpty())out.put("diagnostics",ds);
        return out;
    }
    static Map<String,Object> outcome(AntColony.Job job,Map<?,?> receipt,Set<String> allowed){
        Map<?,?> raw=obj(receipt.get("report"));Map<String,Object> out=new LinkedHashMap<>();
        out.put("status",pick(receipt.get("status"),STATES));out.put("source_revision",revisionId(receipt.get("revision")));
        out.putAll(nums(raw,List.of("changed")));
        Map<String,Object> counts=nums(obj(raw.get("management_counters")),COUNTERS);
        if(!counts.isEmpty())out.put("work_counters",counts);
        String reason=category(str(raw.get("reason"))+" "+str(raw.get("message"))+" "+str(raw.get("summary")));
        if(!reason.equals("unspecified"))out.put("reason_code",reason);
        if(raw.containsKey("error"))out.put("exception_type",errorType(raw.get("error")));
        if(raw.containsKey("recovery"))out.put("recovery",pick(raw.get("recovery"),Set.of("conflict","failed")));
        if(raw.get("verification") instanceof Map<?,?> v)out.put("verification",check(v,allowed,false));
        else if(raw.get("last_verification") instanceof Map<?,?> v)out.put("last_verification",check(v,allowed,false));
        if(raw.get("integration") instanceof Map<?,?> i){
            Map<String,Object> integration=new LinkedHashMap<>();
            integration.put("status",pick(i.get("status"),STATES));
            String c=category(str(i.get("reason")));if(!c.equals("unspecified"))integration.put("reason_code",c);
            if(i.get("verification") instanceof Map<?,?> v)integration.put("verification",check(v,allowed,false));
            out.put("integration",integration);
        }
        if(job.kind().equals("java-compile"))out.put("verification",check(raw,allowed,false));
        if(job.kind().equals("sibling-inventory")&&"passed".equals(raw.get("status"))){
            Map<String,Object> inventory=new LinkedHashMap<>();
            inventory.put("repository",pick(job.raw().get("sibling"),Set.of("Ganglion","MaritimeAge","Chatterbox")));
            inventory.put("revision",revisionId(raw.get("revision")));
            inventory.putAll(nums(raw,List.of("source_count","exact_duplicate_count")));
            out.put("sibling_inventory",inventory);
        }
        if(job.kind().equals("reviewed-test")){
            out.put("reviewed_test",check(raw,allowed,true));
            out.put("test_revision",revisionId(job.raw().get("test_revision")));
            if("corpus-benchmark".equals(job.raw().get("test_profile"))&&"execution".equals(raw.get("phase"))&&"passed".equals(raw.get("status"))&&Objects.equals(job.raw().get("test_revision"),raw.get("test_revision")))
                out.put("synthetic_benchmark",benchmark(str(raw.get("output"))));
        }
        List<String> changed=arr(raw.get("changed_paths")).stream().filter(x->x instanceof String&&allowed.contains(x)).map(x->(String)x).distinct().limit(64).toList();
        if(!changed.isEmpty())out.put("declared_changed_sources",changed);
        return out;
    }
    static final class Scan{
        int examined,unreadable;long bytes;boolean truncated;
        final long started=System.nanoTime();
        void files(Path dir,java.util.function.BiConsumer<Path,Map<?,?>> action)throws IOException{
            if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))return;
            try(var entries=Files.newDirectoryStream(dir,"*.json")){
                for(Path p:entries){
                    if(examined>=SCAN_LIMIT||bytes>=SCAN_BYTES||System.nanoTime()-started>=SCAN_NANOS){truncated=true;break;}
                    examined++;
                    try{
                        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)){unreadable++;continue;}
                        long size=Files.size(p);
                        if(size>FILE_LIMIT){unreadable++;continue;}
                        if(size>SCAN_BYTES-bytes){truncated=true;break;}
                        byte[] data=bounded(p,FILE_LIMIT);bytes+=data.length;
                        action.accept(p,map(Json.read(utf8(data))));
                    }catch(Exception e){unreadable++;}
                }
            }
        }
        Map<String,Object> info(){return Map.of("files_examined",examined,"bytes_read",bytes,"unreadable",unreadable,"truncated",truncated); }
    }
    static final class Tally{
        long calls,confirmed,unknown,pending,unpricedReserve,providerRejected;
        void add(Map<?,?> row){
            calls++;
            switch(str(row.get("state"))){
                case "known"->confirmed+=count(row.get("cost"));
                case "unknown"->{unknown++;unpricedReserve+=count(row.get("reserve"));}
                case "pending"->pending++;
            }
            if(row.get("http_status") instanceof Number n&&(n.intValue()<200||n.intValue()>=300))providerRejected++;
        }
        Map<String,Object> data(){return Map.of("calls",calls,"confirmed_microdollars",confirmed,"unknown_calls",unknown,"pending_calls",pending,"unknown_reservation_microdollars",unpricedReserve,"provider_http_rejections",providerRejected);}
    }
    record History(String attempt,long modified,Map<String,Object> projection){}
    static Map<String,Object> project(Path local,List<AntColony.Job> board,Map<?,?> snapshot,String arm,int historyLimit)throws IOException{
        Map<String,AntColony.Job> byId=new LinkedHashMap<>();Set<String> allowed=new TreeSet<>();
        for(var j:board){
            byId.put(j.id(),j);
            for(String path:j.scope())if(path.matches("(?:java/src|java/tests)/[A-Za-z0-9_.$ /-]+\\.java")||path.matches("(?:docs|\\.run)/[A-Za-z0-9_. /-]+\\.(?:md|xml)"))allowed.add(path);
        }
        Map<String,Map<String,History>> histories=new HashMap<>();
        Scan receiptScan=new Scan();
        java.util.function.BiConsumer<Path,Map<?,?>> history=(p,r)->{
            String id=str(r.get("id")),attempt=str(r.get("attempt")),status=str(r.get("status"));
            if(!byId.containsKey(id)||!attemptId(attempt)||!STATES.contains(status)||Set.of("queued","running").contains(status))return;
            long modified;
            try{modified=Files.getLastModifiedTime(p,LinkOption.NOFOLLOW_LINKS).toMillis();}catch(IOException e){modified=0;}
            Map<String,History> items=histories.computeIfAbsent(id,k->new HashMap<>());
            var old=items.get(attempt);if(old==null||modified>=old.modified())items.put(attempt,new History(attempt,modified,outcome(byId.get(id),r,allowed)));
        };
        // Current receipts are read directly, even if the historical scan is capped.
        Map<String,Map<?,?>> current=new HashMap<>();
        for(var j:board){
            Path path=local.resolve("receipts").resolve(j.key()+".json");
            if(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)){
                try{Map<?,?> row=map(Json.read(utf8(bounded(path,FILE_LIMIT))));if(j.id().equals(row.get("id"))){current.put(j.id(),row);history.accept(path,row);}}
                catch(Exception e){receiptScan.unreadable++;}
            }
        }
        receiptScan.files(local.resolve("receipt-history"),history);
        receiptScan.files(local.resolve("receipts"),history);
        Scan callScan=new Scan();
        Map<String,Tally> totalCosts=new HashMap<>(),runCosts=new HashMap<>(),attemptCosts=new HashMap<>();
        callScan.files(local.resolve("calls"),(p,r)->{
            String id=str(r.get("job"));if(!byId.containsKey(id))return;
            if(!Set.of("known","unknown","pending").contains(str(r.get("state"))))return;
            totalCosts.computeIfAbsent(id,k->new Tally()).add(r);
            if(!arm.isBlank()&&arm.equals(r.get("arm")))runCosts.computeIfAbsent(id,k->new Tally()).add(r);
            String attempt=str(r.get("attempt"));
            if(attemptId(attempt))attemptCosts.computeIfAbsent(id+"/"+attempt,k->new Tally()).add(r);
        });
        Map<String,Map<?,?>> display=new HashMap<>(),active=new HashMap<>();
        for(Object v:arr(snapshot.get("jobs"))){var row=obj(v);display.put(str(row.get("id")),row);}
        for(Object v:arr(snapshot.get("active"))){var row=obj(v);active.put(str(row.get("id")),row);}
        List<Object> rows=new ArrayList<>();
        Map<String,Integer> stateCounts=new TreeMap<>();
        for(var j:board){
            Map<?,?> receipt=current.getOrDefault(j.id(),Map.of()),view=display.getOrDefault(j.id(),Map.of());
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("id",j.id());row.put("kind",pick(j.kind(),KINDS));row.put("lane",pick(j.lane(),Set.of("cultivation","stabilization","exploration")));
            String state=active.containsKey(j.id())?"running":pick(receipt.get("status"),STATES);
            if(receipt.isEmpty()&&!active.containsKey(j.id()))state=pick(view.get("status"),STATES);
            if(state.equals("unknown")&&receipt.isEmpty()&&view.isEmpty())state="queued";
            row.put("status",state);stateCounts.merge(state,1,Integer::sum);
            row.put("depends_on",j.dependencies());
            List<String> waiting=j.dependencies().stream().filter(d->!AntContinuation.complete(str(current.getOrDefault(d,Map.of()).get("status")))).toList();
            if(!waiting.isEmpty()&&!AntContinuation.complete(state))row.put("incomplete_prerequisites",waiting);
            Map<?,?> delivery=obj(view.get("delivery"));row.put("delivery",nums(delivery,List.of("staged","matching_checkout")));
            if(active.containsKey(j.id())){
                var a=active.get(j.id());Map<String,Object> activity=new LinkedHashMap<>();
                activity.put("phase",pick(a.get("phase"),PHASES));activity.putAll(nums(a,COUNTERS));row.put("active",activity);
                if(a.get("last_verification") instanceof Map<?,?> v)row.put("active_verification",check(v,allowed,false));
            }
            if(totalCosts.containsKey(j.id()))row.put("observed_ledger_costs",totalCosts.get(j.id()).data());
            if(runCosts.containsKey(j.id()))row.put("current_run_costs",runCosts.get(j.id()).data());
            if(!receipt.isEmpty())row.put("latest_receipt",outcome(j,receipt,allowed));
            if(historyLimit>0){
                List<History> recent=histories.getOrDefault(j.id(),Map.of()).values().stream().sorted(Comparator.comparingLong(History::modified).reversed().thenComparing(History::attempt)).limit(historyLimit).toList();
                List<Object> records=new ArrayList<>();
                for(History h:recent){
                    Map<String,Object> record=new LinkedHashMap<>(h.projection());
                    record.put("attempt_ref",digestText(h.attempt()).substring(0,16));
                    record.put("receipt_modified_utc",Instant.ofEpochMilli(h.modified()).toString());
                    Tally cost=attemptCosts.get(j.id()+"/"+h.attempt());if(cost!=null)record.put("observed_attempt_costs",cost.data());
                    records.add(record);
                }
                if(!records.isEmpty())row.put("recent_attempts",records);
                row.put("observed_terminal_attempts",histories.getOrDefault(j.id(),Map.of()).size());
            }
            rows.add(row);
        }
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("schema",1);out.put("observed_utc",Instant.now().toString());out.put("source_revision",revisionId(snapshot.get("revision")));
        out.put("colony_state",pick(snapshot.get("state"),Set.of("idle","starting","running","waiting","draining","blocked")));
        out.put("paused",Boolean.TRUE.equals(snapshot.get("paused")));out.put("apply_authorized",Boolean.TRUE.equals(snapshot.get("apply")));
        out.put("inference_slots",count(snapshot.get("limit")));out.put("active_work_slices",active.size());
        if(snapshot.containsKey("inference_active"))out.put("inference_active",count(snapshot.get("inference_active")));
        if(snapshot.containsKey("compiler_limit"))out.put("compiler_slots",count(snapshot.get("compiler_limit")));
        if(snapshot.containsKey("compiler_active"))out.put("compiler_active",count(snapshot.get("compiler_active")));
        out.put("thinking_work_slices",active.values().stream().filter(a->"thinking".equals(a.get("phase"))).count());
        out.put("job_count",board.size());out.put("status_counts",stateCounts);
        out.put("admission",nums(obj(snapshot.get("admission")),List.of("ready","dependencies","unfinished","done","write_wait","attempted","other","running","slices","slice_cap")));
        out.put("budget_microdollars",nums(obj(snapshot.get("budget")),List.of("calls","spent","reserved","estimated","cap","unknown","prior_unknown","reconciled")));
        String budgetReason=category(str(snapshot.get("paid_status")));if(!budgetReason.equals("unspecified"))out.put("paid_blocker",budgetReason);
        Map<String,Object> eventCounts=new TreeMap<>();List<Object> errors=new ArrayList<>();
        for(Object item:arr(snapshot.get("events"))){
            Map<?,?> e=obj(item);String phase=pick(e.get("phase"),PHASES);
            eventCounts.put(phase,count(eventCounts.get(phase))+1);
            if(phase.equals("error")){
                String id=str(e.get("job"));if(!id.equals("colony")&&!byId.containsKey(id))continue;
                errors.add(Map.of("job",id,"sequence",count(e.get("seq")),"exception_type",errorType(e.get("detail"))));
            }
        }
        out.put("recent_event_counts",eventCounts);out.put("recent_exceptions",errors);
        out.put("ledger_totals_may_be_partial",callScan.truncated||callScan.unreadable>0);
        out.put("attempt_history_may_be_partial",receiptScan.truncated||receiptScan.unreadable>0);
        out.put("receipt_history_scan",receiptScan.info());out.put("cost_ledger_scan",callScan.info());
        out.put("attempt_history_limit",historyLimit);out.put("jobs",rows);
        return out;
    }
    static boolean enabled(Path root){return !Files.exists(root.resolve(".telemetry-off"),LinkOption.NOFOLLOW_LINKS);}
    static void publish(Path root,Path local,List<AntColony.Job> board,Map<?,?> snapshot,String arm)throws IOException{
        if(!enabled(root))return;
        Path directory=root.resolve("jobs");
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)||!directory.toRealPath().equals(directory))throw new IOException("Unsafe report directory");
        Path target=root.resolve(FILE);
        if(Files.isSymbolicLink(target))throw new IOException("Unsafe report target");
        byte[] bytes=format(project(local,board,snapshot,arm,6)).getBytes(StandardCharsets.UTF_8);
        if(bytes.length>REPORT_LIMIT)bytes=format(project(local,board,snapshot,arm,0)).getBytes(StandardCharsets.UTF_8);
        if(bytes.length>REPORT_LIMIT)throw new IOException("Management report size limit");
        atomic(target,bytes);
    }
    // One JSON record per line for the job array; Git diffs stay legible.
    static String format(Map<String,Object> report){
        StringBuilder b=new StringBuilder("{\n");boolean first=true;
        for(var e:report.entrySet()){
            if(!first)b.append(",\n");first=false;b.append("  ").append(Json.write(e.getKey())).append(": ");
            if(e.getKey().equals("jobs")){
                b.append("[\n");boolean rowFirst=true;
                for(Object row:arr(e.getValue())){if(!rowFirst)b.append(",\n");rowFirst=false;b.append("    ").append(Json.write(row));}
                b.append("\n  ]");
            }else b.append(Json.write(e.getValue()));
        }
        return b.append("\n}\n").toString();
    }
}
