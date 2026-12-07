package chatterbox;

import java.util.*;
import static chatterbox.Json.*;

/** Read-only human-readable view of saved run metadata, including pre-diagnostics runs. */
final class InvestigationDetails {
    static String format(Map<String,Object> data){
        var plan=map(data.get("plan"));
        var out=new StringBuilder();
        line(out,"Operation",InvestigationPlan.Mode.valueOf(s(plan,"mode")).label);
        line(out,"Status",s(data,"state"));
        line(out,b(data,"deliberative")?"Authorized requests used":"Completed rounds",n(data,"completed",0)+"/"+n(plan,"rounds",1));
        if(b(data,"deliberative")){
            line(out,"Agent ID",s(data,"agent"));line(out,"Activity ID",s(data,"activity"));
            line(out,"Published findings",Integer.toString(list(data.get("rounds")).size()));
            if(data.get("action_batch") instanceof Map<?,?>)line(out,"Recovery","Checkpointed actions await explicit resume");
        }
        line(out,"Result / error",s(data,"message","No message was recorded."));
        if(data.get("failure") instanceof Map<?,?>){
            var failure=map(data.get("failure"));
            line(out,"Failed during",s(failure,"phase"));
            int round=n(failure,"round",0);if(round>0)line(out,"Attempted round",Integer.toString(round));
            line(out,"Exception",s(failure,"type"));
        }else if(s(data,"state").equals("failed")){
            out.append("Detailed failure stage was not recorded by this older run.\n");
        }
        if(data.get("inflight") instanceof Map<?,?>){
            var inflight=map(data.get("inflight"));
            line(out,"Last submitted round",Integer.toString(n(inflight,"round",0)));
            if(inflight.get("context") instanceof Map<?,?>){
                var context=map(inflight.get("context"));
                if(context.get("evidence") instanceof List<?> items){
                    out.append("Sources in last request:\n");
                    for(Object item:items)line(out,"  Source",s(map(item),"path"));
                }
            }
        }
        if(data.get("last_response") instanceof Map<?,?>){
            var response=map(data.get("last_response"));
            line(out,"Last response round",Integer.toString(n(response,"round",0)));
            line(out,"Finish reason",s(response,"finish"));
            line(out,"Response characters",Integer.toString(n(response,"characters",0)));
        }
        if(data.get("pending_round") instanceof Map<?,?>)line(out,"Recoverable finding",s(map(data.get("pending_round")),"report"));
        if(data.get("round_issues") instanceof List<?> issues&&!issues.isEmpty()){
            out.append("\nRound recovery history\n");
            for(Object entry:issues){
                var issue=map(entry);line(out,"Round "+n(issue,"round",0)+" ("+s(issue,"kind")+")",s(issue,"message"));
                if(issue.get("sources") instanceof List<?> sources)for(Object source:sources)line(out,"  Source",Objects.toString(source,""));
            }
        }
        out.append("\nRun configuration\n");
        line(out,"Model",s(plan,"model"));
        line(out,"Scope",InvestigationPlan.Scope.valueOf(s(plan,"scope")).label);
        line(out,"Folder",s(plan,"folder"));
        line(out,"Objective",s(plan,"objective"));
        line(out,"Run ID",s(data,"id"));
        line(out,"Started",s(data,"started"));
        line(out,"Updated",s(data,"updated"));
        return out.toString();
    }
    private static void line(StringBuilder out,String key,String value){if(!value.isBlank())out.append(key).append(": ").append(value).append('\n');}
}
