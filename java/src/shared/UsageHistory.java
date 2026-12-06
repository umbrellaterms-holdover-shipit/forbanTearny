package shared;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.*;
import java.util.*;

// The launcher is a reflection of recorded use, not an engagement target.
// No database, model call, network request or additional telemetry stream.
public final class UsageHistory {
    public static final long MINUTE=60_000L, DAY=86_400_000L;
    private static final long MAX_FILE=2*1024*1024+1024;
    private static final long MAX_SESSION=365L*DAY;
    private final Path folder;
    private final Map<Path,Cached> cache=new HashMap<>();
    public UsageHistory(Path folder){this.folder=folder;}

    public record Use(long opens,long activeMs,long lastUsed){
        Use plus(Use b){
            return new Use(opens+b.opens,activeMs+b.activeMs,Math.max(lastUsed,b.lastUsed));
        }
        public boolean observed(){return opens>0||activeMs>0||lastUsed>0;}
    }
    public record Snapshot(long firstSeen,Map<String,Use> instruments,int sessions,int approximateSessions,int unreadable){
        public Use use(String id){return instruments.getOrDefault(id,new Use(0,0,0));}
        public boolean hasHistory(){return !instruments.isEmpty();}
        public double halfLife(long now){
            return Math.max(15*MINUTE,Math.min(30*DAY,Math.max(0,now-firstSeen)*.25));
        }
        public double freshness(String id,long now){
            Use u=use(id);
            return u.observed()?Math.pow(.5,Math.max(0,now-u.lastUsed())/halfLife(now)):0;
        }
        public double strength(String id){
            Use u=use(id);
            // One visit contributes one unit; five minutes of actual active time
            // contributes another. Logarithmic saturation prevents a single
            // enormous history from flattening the entire collection.
            double weight=u.opens()+u.activeMs()/(5.0*MINUTE);
            return 1-1/Math.sqrt(1+Math.max(0,weight));
        }
        public double glow(String id,long now){return freshness(id,now)*strength(id);}
    }
    private record Session(String id,long start,long end,boolean approximate,Map<String,Use> uses){}
    private record Cached(long size,long modified,Session session){}
    private record Event(String instrument,String kind,long at,long active,boolean interacted){}
    private static long value(Object v){
        return v instanceof Number n?Math.max(0,n.longValue()):0;
    }
    private static boolean positiveCount(Object o){
        if(!(o instanceof Map<?,?> m))return false;
        for(Object n:m.values())if(value(n)>0)return true;
        return false;
    }
    private static boolean known(String id){return UsageTelemetry.isInstrumentId(id)&&!"launcher".equals(id);}
    public synchronized Snapshot load(long now)throws IOException{
        Map<String,Session> sessions=new HashMap<>();
        Set<Path> existing=new HashSet<>();
        int unreadable=0;
        if(Files.isDirectory(folder)){
            try(DirectoryStream<Path> paths=Files.newDirectoryStream(folder,"*.jsonl")){
                for(Path path:paths){
                    existing.add(path);
                    try{
                        BasicFileAttributes attr=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                        if(!attr.isRegularFile()||attr.size()>MAX_FILE){unreadable++;continue;}
                        long modified=attr.lastModifiedTime().toMillis();
                        Cached prior=cache.get(path);
                        Session parsed;
                        if(prior!=null&&prior.size()==attr.size()&&prior.modified()==modified)parsed=prior.session();
                        else{
                            parsed=parse(path,modified,now);
                            cache.put(path,new Cached(attr.size(),modified,parsed));
                        }
                        if(parsed==null){unreadable++;continue;}
                        sessions.merge(parsed.id(),parsed,(a,b)->a.end()>=b.end()?a:b);
                    }catch(IOException|RuntimeException e){unreadable++;}
                }
            }
        }
        cache.keySet().retainAll(existing);
        Map<String,Use> usage=new HashMap<>();
        long first=now;
        int approx=0;
        for(Session s:sessions.values()){
            first=Math.min(first,s.start());
            if(s.approximate())approx++;
            s.uses().forEach((id,u)->usage.merge(id,u,Use::plus));
        }
        return new Snapshot(first,Map.copyOf(usage),sessions.size(),approx,unreadable);
    }
    private static Session parse(Path path,long modified,long now)throws IOException{
        try(BufferedReader reader=Files.newBufferedReader(path,StandardCharsets.UTF_8)){
            String line=reader.readLine();
            if(line==null||!(Json.read(line) instanceof Map<?,?> header)
                    ||!"session_start".equals(header.get("event"))||value(header.get("schema"))!=1
                    ||!(header.get("session") instanceof String id)||id.isBlank()||id.length()>128)
                return null;
            List<Event> events=new ArrayList<>();
            long end=0;
            while((line=reader.readLine())!=null){
                try{
                    if(!(Json.read(line) instanceof Map<?,?> row))continue;
                    long at=value(row.get("at_ms"));
                    if(at>MAX_SESSION)continue;
                    end=Math.max(end,at);
                    if(!(row.get("instrument") instanceof String instrument)||!known(instrument))continue;
                    if("window_open".equals(row.get("event")))events.add(new Event(instrument,"open",at,0,false));
                    else if("window_interval".equals(row.get("event"))){
                        long active=Math.min(value(row.get("active_ms")),Math.min(value(row.get("focused_ms")),30*MINUTE));
                        boolean interacted=positiveCount(row.get("input_counts"))||positiveCount(row.get("action_counts"));
                        events.add(new Event(instrument,"interval",at,active,interacted));
                    }
                }catch(RuntimeException ignored){/* interrupted tail or malformed record */}
            }
            long start=value(header.get("started_epoch_ms"));
            boolean approximate=start==0;
            if(approximate){
                if(!(header.get("utc_day") instanceof String date))return null;
                long day=LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
                // Old logs only have a UTC date. Estimate from file modification
                // and elapsed time, clamped to that date and current time.
                long latest=Math.min(now,day+DAY-1);
                if(latest<day)return null;
                start=Math.max(day,Math.min(latest,modified-Math.min(end,MAX_SESSION)));
            }
            if(start>now+MINUTE||start<0)return null;
            start=Math.min(start,now);
            Map<String,Use> uses=new HashMap<>();
            for(Event e:events){
                long at=Math.min(now,start+e.at());
                if("open".equals(e.kind()))uses.merge(e.instrument(),new Use(1,0,at),Use::plus);
                else if(e.active()>0||e.interacted())
                    uses.merge(e.instrument(),new Use(0,e.active(),at),Use::plus);
            }
            return new Session(id,start,Math.min(now,start+end),approximate,uses);
        }
    }
}
