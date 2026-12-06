package shared;

import java.nio.file.*;
import java.util.*;

public final class UsageHistoryTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        long now=1_800_000_000_000L, min=UsageHistory.MINUTE, day=UsageHistory.DAY;
        var fresh=new UsageHistory.Use(10,20*min,now);
        var old=new UsageHistory.Use(10,20*min,now-day);
        var light=new UsageHistory.Use(1,0,now);
        var shortHistory=new UsageHistory.Snapshot(now-day,Map.of("a",fresh,"b",old,"c",light),1,0,0);
        var longHistory=new UsageHistory.Snapshot(now-30*day,shortHistory.instruments(),1,0,0);
        check(shortHistory.glow("a",now)>shortHistory.glow("c",now),"more cumulative use glows more");
        check(shortHistory.glow("a",now)>shortHistory.glow("b",now),"recency");
        check(shortHistory.freshness("b",now)<longHistory.freshness("b",now),"short histories fade faster");
        check(shortHistory.glow("unknown",now)==0,"unobserved is not used");
        Path dir=Files.createTempDirectory("usage-history-test");
        try{
            String header=Json.write(Map.of("event","session_start","schema",1,"session","sample","started_epoch_ms",now-60*min));
            String opened=Json.write(Map.of("event","window_open","instrument","keflex","at_ms",min));
            String idle=Json.write(Map.of("event","window_interval","instrument","keflex","at_ms",50*min,"shown_ms",10000,"focused_ms",10000,"active_ms",0,"operations",Map.of("background:info",Map.of("calls",100))));
            String active=Json.write(Map.of("event","window_interval","instrument","keflex","at_ms",2*min,"focused_ms",10000,"active_ms",10000));
            String data=String.join("\n",header,opened,active,idle)+"\n{";
            Files.writeString(dir.resolve("one.jsonl"),data);
            Files.writeString(dir.resolve("duplicate.jsonl"),data);
            var reader=new UsageHistory(dir);var history=reader.load(now);
            check(history.sessions()==1,"deduplicate");
            check(history.use("keflex").opens()==1,"open count");
            check(history.use("keflex").activeMs()==10000,"active time");
            check(history.use("keflex").lastUsed()==now-58*min,"background poll does not renew use");
            check(history.approximateSessions()==0,"precise timestamp");
        }finally{
            try(var paths=Files.list(dir)){for(Path p:paths.toList())Files.deleteIfExists(p);}
            Files.deleteIfExists(dir);
        }
        System.out.println("UsageHistoryTest passed");
    }
}
