package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static chatterbox.Json.*;

/** Per-active-local-day accounting, including paid no-ops and failed generations. */
final class AntUsage {
    record Summary(int days,int requests,int reported,int estimated,double total,int todayRequests,double todayTotal,long input,long output,int nests,int cuts,int weaves,int carries,int extracts,int none,int failed,int legacy,int pending) {
        int priced(){return reported+estimated;}
        int unknown(){return requests-priced();}
        double daily(){return days==0?0:total/days;}
    }
    private static final class Run {LocalDate began,firstRequest;int calls,reported,estimated;double total;long input,output;String outcome="",action="";}
    static Double cost(Object v){return v instanceof Number n&&Double.isFinite(n.doubleValue())&&n.doubleValue()>=0?n.doubleValue():null;}
    static long tokens(Object v){return v instanceof Number n?Math.max(0,n.longValue()):0;}
    static LocalDate date(Map<String,Object> row,ZoneId zone){try{return Instant.parse(s(row,"time")).atZone(zone).toLocalDate();}catch(RuntimeException e){return null;}}
    static Summary read(Path path,ZoneId zone,LocalDate today)throws IOException{
        var runs=new LinkedHashMap<String,Run>();
        if(Files.exists(path))try(var reader=Files.newBufferedReader(path)){String line;while((line=reader.readLine())!=null){try{var row=map(parse(line));String id=s(row,"wander");if(id.isBlank())continue;var run=runs.computeIfAbsent(id,k->new Run());switch(s(row,"type")){
            case "begin" -> {if(run.began==null)run.began=date(row,zone);}
            case "request" -> {if(run.firstRequest==null)run.firstRequest=date(row,zone);run.calls++;Double reported=cost(row.get("reported_cost_usd")),estimated=cost(row.get("estimated_cost_usd"));if(reported!=null){run.total+=reported;run.reported++;}else if(estimated!=null){run.total+=estimated;run.estimated++;}run.input+=tokens(row.get("input_tokens"));run.output+=tokens(row.get("output_tokens"));}
            case "end" -> {run.outcome=s(row,"outcome");run.action=s(row,"action");}
        }}catch(IllegalArgumentException ignored){/* incomplete final line */}}}
        var days=new HashSet<LocalDate>();int requests=0,reported=0,estimated=0,todayRequests=0,nests=0,cuts=0,weaves=0,carries=0,extracts=0,none=0,failed=0,legacy=0,pending=0;double total=0,todayTotal=0;long input=0,output=0;
        for(var run:runs.values()){LocalDate day=run.began!=null?run.began:run.firstRequest;if(day==null)continue;days.add(day);int calls=Math.max(1,run.calls);requests+=calls;reported+=run.reported;estimated+=run.estimated;total+=run.total;input+=run.input;output+=run.output;if(day.equals(today)){todayRequests+=calls;todayTotal+=run.total;}
            if(run.outcome.equals("failed"))failed++;else if(run.outcome.isBlank())pending++;else switch(run.action){case "nest"->nests++;case "cut"->cuts++;case "weave"->weaves++;case "carry"->carries++;case "extract"->extracts++;case "none"->none++;default->legacy++;}
        }return new Summary(days.size(),requests,reported,estimated,total,todayRequests,todayTotal,input,output,nests,cuts,weaves,carries,extracts,none,failed,legacy,pending);
    }
    static String describe(Summary s){if(s.days()==0)return "No live ant API requests recorded yet.";String average=s.priced()==0?"Unavailable (no recorded prices)":String.format(Locale.US,"$%.6f / active day",s.daily());String today=s.todayRequests()==0?"No requests today":String.format(Locale.US,"$%.6f recorded / %,d requests today",s.todayTotal(),s.todayRequests());return String.format(Locale.US,"Ant cost: %s%n%s%nTotal recorded cost: $%.6f · %,d active days · %,d requests%nPricing: %,d reported, %,d estimated, %,d unknown%nTokens recorded: %,d input / %,d output%nDecisions: %,d nests · %,d cuts · %,d weaves · %,d carries · %,d extracts · %,d no action%n%,d failed · %,d pending/unclosed · %,d older decisions without action labels",average,today,s.total(),s.days(),s.requests(),s.reported(),s.estimated(),s.unknown(),s.input(),s.output(),s.nests(),s.cuts(),s.weaves(),s.carries(),s.extracts(),s.none(),s.failed(),s.pending(),s.legacy());}
}
