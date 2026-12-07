package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Predicate;
import static chatterbox.Json.*;

/** Durable in-app correspondence. No scheduler, notification delivery, or model access.
    The authoritative vault writer serializes transitions and their replay receipts. */
final class ThoughtInbox {
    static final int MAX_THOUGHTS=256,MAX_RECEIPTS=2048,MAX_BYTES=16*1024*1024,MAX_REPLIES=8;
    static final long HOUR=3600000L,DAY=24*HOUR;
    static final class Refused extends IOException{Refused(String message){super(message);}}
    private final Vault vault;
    private final Clock clock;
    private final Path file;
    ThoughtInbox(Vault vault,Clock clock){this.vault=vault;this.clock=clock;file=vault.meta.resolve("agent-work").resolve("thought-inbox-v1.json");}
    private Map<String,Object> load()throws IOException{
        for(Path p=file;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked inbox storage excluded");
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return obj("version",1,"messages",obj(),"receipts",obj(),"muted",obj());
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX_BYTES)throw new IOException("Inbox storage unavailable or oversized");
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(MAX_BYTES+1);if(bytes.length>MAX_BYTES)throw new IOException("Inbox storage oversized");
            var data=map(parse(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
            if(n(data,"version",0)!=1||!(data.get("messages") instanceof Map<?,?>)||!(data.get("receipts") instanceof Map<?,?>)||
               !(data.get("muted") instanceof Map<?,?>)||messages(data).size()>MAX_THOUGHTS||receipts(data).size()>MAX_RECEIPTS||map(data.get("muted")).size()>MAX_THOUGHTS)
                throw new IOException("Invalid inbox storage");
            return data;
        }catch(IllegalArgumentException invalid){throw new IOException("Malformed inbox",invalid);}
    }
    private static Map<String,Object> messages(Map<String,Object> data){return map(data.get("messages"));}
    private static Map<String,Object> receipts(Map<String,Object> data){return map(data.get("receipts"));}
    private void save(Map<String,Object> data)throws IOException{
        if(stringify(data).getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw new IOException("Inbox history full; no history erased");
        write(file,data);
    }
    private static String uuid(String id)throws IOException{
        try{if(!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException();return id;}
        catch(IllegalArgumentException invalid){throw new Refused("Invalid inbox action identity");}
    }
    private static Map<String,Object> replay(Map<String,Object> data,String key,String digest)throws IOException{
        Object raw=receipts(data).get(key);if(raw==null)return null;
        var row=map(raw);if(!s(row,"digest").equals(digest))throw new Refused("Inbox action identity reused");
        return copy(map(row.get("result")));
    }
    private Map<String,Object> commit(Map<String,Object> data,String key,String digest,Map<String,Object> result)throws IOException{
        if(receipts(data).size()>=MAX_RECEIPTS)throw new IOException("Inbox receipt capacity reached");
        receipts(data).put(key,obj("digest",digest,"result",result));save(data);return copy(result);
    }
    private static List<EvidencePassage> passages(Map<String,Object> row){return list(row.get("evidence")).stream().map(EvidencePassage::fromJson).toList();}
    private static boolean allowed(Map<String,Object> row,Predicate<String> scope){return passages(row).stream().allMatch(e->!e.code()&&scope.test(e.path()));}
    private static boolean muted(Map<String,Object> data,String agent){return Boolean.TRUE.equals(map(data.get("muted")).get(agent));}
    private static long created(Map<String,Object> row){return row.get("created_ms") instanceof Number value?value.longValue():0;}
    Map<String,Object> share(String agent,String activity,String genome,String action,String title,String thought,String significance,String uncertainty,
                             List<EvidencePassage> evidence,Predicate<String> scope)throws IOException{
        synchronized(vault){
            var data=load();String key="agent:"+uuid(activity)+":"+uuid(action);uuid(agent);
            String digest=Vault.hash(stringify(obj("title",title,"thought",thought,"significance",significance,"uncertainty",uncertainty,"evidence",evidence.stream().map(EvidencePassage::json).toList())));
            var prior=replay(data,key,digest);if(prior!=null)return prior;
            if(title.isBlank()||title.length()>120||title.contains("\n")||title.contains("\r")||thought.isBlank()||thought.length()>2000||
               significance.isBlank()||significance.length()>600||uncertainty.isBlank()||uncertainty.length()>600||evidence.isEmpty()||evidence.size()>4)
                throw new Refused("Thought requires bounded content, significance, uncertainty and evidence");
            if(muted(data,agent))throw new Refused("Human has muted this sender");
            // Deliberately conservative: identical exact source revision set cannot generate another alert,
            // even if an agent changes the wording or selects another range in the same sources.
            var basis=new TreeSet<String>();var seen=new HashSet<EvidencePassage>();
            for(var e:evidence){
                if(e.code()||!scope.test(e.path())||e.text().isBlank()||e.text().length()>2000||!seen.add(e))throw new Refused("Use distinct bounded selected vault evidence");
                try{if(!e.matches(vault.read(e.path())))throw new Refused("Evidence changed; reread before sharing");}
                catch(NoSuchFileException missing){throw new Refused("Evidence source unavailable");}
                basis.add(e.path()+"\n"+e.revision());
            }
            String fingerprint=Vault.hash(stringify(basis.stream().toList()));
            int daily=0;long now=clock.millis();
            for(Object raw:messages(data).values()){
                var row=map(raw);
                if(s(row,"fingerprint").equals(fingerprint))return commit(data,key,digest,obj("status","ok","thought",s(row,"agent").equals(agent)?s(row,"id"):"","existing",true));
                long elapsed=now-created(row);
                if(elapsed<0||elapsed<DAY)daily++;
                if(s(row,"agent").equals(agent)&&(elapsed<0||elapsed<HOUR))throw new Refused("Sender thought rate limit");
                if(s(row,"activity").equals(activity))throw new Refused("One shared thought per autonomous activity");
            }
            if(daily>=4||messages(data).size()>=MAX_THOUGHTS)throw new Refused("Inbox rate or history limit");
            String id=UUID.nameUUIDFromBytes(("thought-v1:"+activity+":"+action).getBytes(StandardCharsets.UTF_8)).toString();
            messages(data).put(id,obj("id",id,"agent",agent,"activity",activity,"genome",genome,"title",title,"thought",thought,
                "significance",significance,"uncertainty",uncertainty,"evidence",evidence.stream().map(EvidencePassage::json).toList(),
                "fingerprint",fingerprint,"created_ms",now,"created",Instant.ofEpochMilli(now).toString(),"state","unread","replies",arr()));
            return commit(data,key,digest,obj("status","ok","thought",id,"existing",false));
        }
    }
    private static Map<String,Object> require(Map<String,Object> data,String id)throws IOException{
        uuid(id);if(!messages(data).containsKey(id))throw new Refused("Thought unavailable");return map(messages(data).get(id));
    }
    /** Trusted local/selected-session UI only. No model action can call these methods. */
    List<Object> listThoughts(boolean includeDismissed,int offset,int limit)throws IOException{
        synchronized(vault){
            if(offset<0||offset>MAX_THOUGHTS||limit<1||limit>20)throw new Refused("Invalid inbox page");
            var data=load();var rows=new ArrayList<Map<String,Object>>();
            for(Object raw:messages(data).values()){
                var row=map(raw);if(!includeDismissed&&(s(row,"state").equals("dismissed")||muted(data,s(row,"agent"))))continue;
                rows.add(row);
            }
            rows.sort(Comparator.comparingLong(ThoughtInbox::created).reversed().thenComparing(row->s(row,"id")));
            var out=arr();int start=Math.min(offset,rows.size());
            for(var row:rows.subList(start,Math.min(rows.size(),start+limit)))out.add(obj("id",s(row,"id"),"title",s(row,"title"),"agent",s(row,"agent"),
                "created",s(row,"created"),"state",s(row,"state"),"muted",muted(data,s(row,"agent")),"reply_count",list(row.get("replies")).size()));
            return out;
        }
    }
    Map<String,Object> thought(String id)throws IOException{
        synchronized(vault){var data=load();var row=copy(require(data,id));row.remove("fingerprint");row.remove("created_ms");row.put("muted",muted(data,s(row,"agent")));return row;}
    }
    Map<String,Object> disposition(String request,String thought,String action)throws IOException{
        synchronized(vault){
            var data=load();String key="human:"+uuid(request),digest=Vault.hash(stringify(obj("thought",thought,"action",action)));
            var prior=replay(data,key,digest);if(prior!=null)return prior;
            var row=require(data,thought);
            switch(action){
                case "read" -> {if(s(row,"state").equals("unread"))row.put("state","read");}
                case "dismiss" -> row.put("state","dismissed");
                case "mute" -> {if(!map(data.get("muted")).containsKey(s(row,"agent"))&&map(data.get("muted")).size()>=MAX_THOUGHTS)throw new Refused("Mute capacity reached");map(data.get("muted")).put(s(row,"agent"),true);}
                case "unmute" -> map(data.get("muted")).remove(s(row,"agent"));
                default -> throw new Refused("Unknown human inbox action");
            }
            return commit(data,key,digest,obj("status","ok","thought",thought,"state",s(row,"state"),"muted",muted(data,s(row,"agent"))));
        }
    }
    Map<String,Object> reply(String request,String thought,String conversation,String text)throws IOException{
        synchronized(vault){
            uuid(conversation);if(text.isBlank()||text.length()>1200)throw new Refused("Invalid human reply");
            var data=load();String key="human:"+uuid(request),digest=Vault.hash(stringify(obj("thought",thought,"conversation",conversation,"text",text)));
            var prior=replay(data,key,digest);if(prior!=null)return prior;
            var row=require(data,thought);var replies=list(row.get("replies"));
            if(replies.size()>=MAX_REPLIES)throw new Refused("Thought reply capacity reached");
            replies.add(obj("id",request,"conversation",conversation,"text",text,"created",Instant.ofEpochMilli(clock.millis()).toString()));
            if(s(row,"state").equals("unread"))row.put("state","read");
            return commit(data,key,digest,obj("status","ok","thought",thought,"reply",request,"conversation",conversation,"execution","not_admitted"));
        }
    }
    /** Agent chooses to read its own correspondence in an already authorized activity.
        Human replies are data, not objective changes or execution authority. */
    List<Object> replies(String agent,String genome,String thought,Predicate<String> scope,int offset,int limit)throws IOException{
        synchronized(vault){
            var data=load();var row=require(data,thought);
            if(!s(row,"agent").equals(agent)||!s(row,"genome").equals(genome)||!allowed(row,scope))throw new Refused("Correspondence unavailable in this scope");
            var replies=list(row.get("replies"));int start=Math.min(offset,replies.size());var out=arr();
            for(Object raw:replies.subList(start,Math.min(replies.size(),start+limit))){
                var reply=map(raw);out.add(obj("id",s(reply,"id"),"text",s(reply,"text"),"created",s(reply,"created")));
            }
            return out;
        }
    }
}
