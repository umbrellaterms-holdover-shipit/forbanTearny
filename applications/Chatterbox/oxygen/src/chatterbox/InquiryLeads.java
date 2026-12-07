package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.time.Clock;
import java.util.*;
import java.util.function.Predicate;
import static chatterbox.Json.*;

/** Resource-local intellectual opportunities. No queue, dispatch, inference or source mutation.
    All transitions are serialized under the authoritative vault monitor; the runtime owns the writer lease. */
final class InquiryLeads {
    static final long CLAIM_MS=15*60*1000L;
    static final int MAX_LEADS=256,MAX_RECEIPTS=4096,MAX_BYTES=24*1024*1024;
    static final class Refused extends IOException{Refused(String message){super(message);}}
    private final Vault vault;
    private final Clock clock;
    private final Path file;
    InquiryLeads(Vault vault,Clock clock){this.vault=vault;this.clock=clock;file=vault.meta.resolve("agent-work").resolve("inquiry-leads-v1.json");}
    private Map<String,Object> load()throws IOException{
        for(Path p=file;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked inquiry storage excluded");
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return obj("version",1,"leads",obj(),"receipts",obj());
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX_BYTES)throw new IOException("Inquiry storage bound exceeded");
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(MAX_BYTES+1);if(bytes.length>MAX_BYTES)throw new IOException("Inquiry storage bound exceeded");
            var data=map(parse(java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
            if(n(data,"version",0)!=1||map(data.get("leads")).size()>MAX_LEADS||map(data.get("receipts")).size()>MAX_RECEIPTS)throw new IOException("Invalid inquiry storage");
            return data;
        }catch(IllegalArgumentException ex){throw new IOException("Malformed inquiry storage",ex);}
    }
    private void save(Map<String,Object> data)throws IOException{
        if(stringify(data).getBytes(java.nio.charset.StandardCharsets.UTF_8).length>MAX_BYTES)throw new IOException("Inquiry storage full; preserve history");
        write(file,data);
    }
    private static Map<String,Object> leads(Map<String,Object> data){return map(data.get("leads"));}
    private static Map<String,Object> receipts(Map<String,Object> data){return map(data.get("receipts"));}
    private static String key(String activity,String action){return activity+":"+action;}
    private static Map<String,Object> replay(Map<String,Object> data,String key,String digest)throws IOException{
        Object raw=receipts(data).get(key);if(raw==null)return null;
        var row=map(raw);if(!s(row,"digest").equals(digest))throw new IOException("Inquiry action identity reused");
        return copy(map(row.get("result")));
    }
    private Map<String,Object> commit(Map<String,Object> data,String key,String digest,Map<String,Object> result)throws IOException{return commit(data,key,digest,result,null);}
    private Map<String,Object> commit(Map<String,Object> data,String key,String digest,Map<String,Object> result,Map<String,Object> observation)throws IOException{
        if(receipts(data).size()>=MAX_RECEIPTS)throw new IOException("Inquiry history limit reached; no records erased");
        var receipt=obj("digest",digest,"result",result);if(observation!=null)receipt.put("followup",observation);
        receipts(data).put(key,receipt);save(data);return copy(result);
    }
    private static List<EvidencePassage> evidence(Map<String,Object> row){return list(row.get("evidence")).stream().map(EvidencePassage::fromJson).toList();}
    private static List<EvidencePassage> historical(Map<String,Object> row){
        var all=new LinkedHashSet<>(evidence(row));
        for(Object item:list(row.getOrDefault("last_evidence",arr())))all.add(EvidencePassage.fromJson(item));
        return List.copyOf(all);
    }
    private static boolean allowed(Map<String,Object> row,Predicate<String> scope){
        return historical(row).stream().allMatch(e->!e.code()&&scope.test(e.path()))&&map(row.get("basis")).keySet().stream().allMatch(scope);
    }
    private void current(EvidencePassage e,Predicate<String> scope)throws IOException{
        if(e.code()||!scope.test(e.path()))throw new Refused("Read current in-scope vault evidence first");
        try{if(!e.matches(vault.read(e.path())))throw new Refused("Read current in-scope vault evidence first");}
        catch(NoSuchFileException missing){throw new Refused("Evidence source unavailable; reread");}
    }
    private static long millis(Map<String,Object> row,String key){return row.get(key) instanceof Number value?value.longValue():0;}
    private boolean reserved(Map<String,Object> row){long remaining=millis(row,"expires")-clock.millis();return !s(row,"holder").isBlank()&&remaining>0&&remaining<=CLAIM_MS;}
    private static boolean related(Map<String,Object> row,EvidencePassage anchor){return map(row.get("basis")).containsKey(anchor.path());}
    private String availability(Map<String,Object> row,EvidencePassage anchor){
        if(reserved(row))return "claimed";
        if(s(row,"state").equals("open"))return "open";
        return Objects.equals(map(row.get("basis")).get(anchor.path()),anchor.revision())?s(row,"state"):"reactivated";
    }
    private Map<String,Object> view(Map<String,Object> row,EvidencePassage anchor){
        return obj("id",s(row,"id"),"question",s(row,"question"),"reason",s(row,"reason"),"status",availability(row,anchor),
                   "sources",map(row.get("basis")).keySet().stream().sorted().toList(),"last_note",s(row,"last_note"));
    }
    Map<String,Object> leave(String agent,String activity,String action,String digest,String question,String reason,
                             List<EvidencePassage> evidence,Predicate<String> scope)throws IOException{
        synchronized(vault){
            var data=load();String key=key(activity,action);var replay=replay(data,key,digest);if(replay!=null)return replay;
            if(evidence.isEmpty()||evidence.size()>4||question.isBlank()||question.length()>300||question.contains("\n")||reason.isBlank()||reason.length()>1200)throw new Refused("Invalid inquiry lead");
            var basis=obj();var identities=new TreeSet<String>();
            for(var e:evidence){
                if(e.text().isBlank()||e.text().length()>2000)throw new Refused("Use bounded exact lead evidence");
                current(e,scope);basis.put(e.path(),e.revision());identities.add(stringify(e.json()));
            }
            String id=Vault.hash(stringify(obj("question",question.strip().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT),"evidence",identities.stream().toList())));
            var rows=leads(data);
            if(rows.containsKey(id))return commit(data,key,digest,obj("status","ok","lead",id,"existing",true));
            if(rows.size()>=MAX_LEADS)throw new Refused("Inquiry lead capacity reached; no records erased");
            rows.put(id,obj("id",id,"question",question,"reason",reason,"evidence",evidence.stream().map(EvidencePassage::json).toList(),
                "basis",basis,"creator",agent,"origin_activity",activity,"state","open","holder","","token","","expires",0,
                "created",clock.millis(),"last_note","","last_evidence",arr()));
            return commit(data,key,digest,obj("status","ok","lead",id,"existing",false));
        }
    }
    List<Object> discover(EvidencePassage anchor,Predicate<String> scope,int limit)throws IOException{
        synchronized(vault){
            current(anchor,scope);var result=arr();
            for(Object raw:leads(load()).values()){
                var row=map(raw);
                if(related(row,anchor)&&allowed(row,scope)&&Set.of("open","reactivated","claimed").contains(availability(row,anchor)))result.add(view(row,anchor));
            }
            // Reservations are informational and should never crowd out available leads.
            result.sort(Comparator.comparing(x->s(map(x),"status").equals("claimed")));
            return new ArrayList<>(result.subList(0,Math.min(limit,result.size())));
        }
    }
    private Map<String,Object> require(Map<String,Object> data,String id,Predicate<String> scope)throws IOException{
        if(!id.matches("[0-9a-f]{64}")||!leads(data).containsKey(id))throw new Refused("Inquiry unavailable");
        var row=map(leads(data).get(id));if(!allowed(row,scope))throw new Refused("Inquiry unavailable in this scope");return row;
    }
    List<EvidencePassage> inspect(String id,EvidencePassage anchor,Predicate<String> scope)throws IOException{
        synchronized(vault){
            current(anchor,scope);var row=require(load(),id,scope);
            if(!related(row,anchor))throw new Refused("Encounter a related source first");
            return historical(row);
        }
    }
    Map<String,Object> claim(String activity,String action,String digest,String id,EvidencePassage anchor,Predicate<String> scope)throws IOException{
        synchronized(vault){
            var data=load();String key=key(activity,action);var old=replay(data,key,digest);if(old!=null)return old;
            current(anchor,scope);var row=require(data,id,scope);if(!related(row,anchor))throw new Refused("Encounter a related source first");
            if(reserved(row))throw new Refused("Inquiry already temporarily claimed");
            if(!Set.of("open","reactivated").contains(availability(row,anchor)))throw new Refused("Inquiry awaits relevant new evidence");
            for(Object raw:leads(data).values()){var other=map(raw);if(reserved(other)&&s(other,"holder").equals(activity))throw new Refused("Release your existing claim before claiming another lead");}
            long expires=Math.addExact(clock.millis(),CLAIM_MS);
            row.put("holder",activity);row.put("token",action);row.put("expires",expires);row.put("claim_anchor",anchor.json());
            return commit(data,key,digest,obj("status","ok","lead",id,"token",action,"expires",expires));
        }
    }
    List<Map<String,Object>> followups(String creator,Predicate<String> scope)throws IOException{
        synchronized(vault){
            var data=load();var out=new ArrayList<Map<String,Object>>();
            for(Object raw:receipts(data).values()){
                Object value=map(raw).get("followup");if(!(value instanceof Map<?,?>))continue;
                var observation=map(value);String id=s(observation,"lead");
                if(!s(observation,"creator").equals(creator)||!leads(data).containsKey(id))continue;
                var row=map(leads(data).get(id));if(!allowed(row,scope))continue;
                var anchor=EvidencePassage.fromJson(observation.get("anchor"));
                var evidence=list(observation.get("evidence")).stream().map(EvidencePassage::fromJson).toList();
                if(anchor.code()||!scope.test(anchor.path())||evidence.stream().anyMatch(e->e.code()||!scope.test(e.path())))continue;
                out.add(obj("lead",id,"origin_activity",s(observation,"origin_activity"),"activity",s(observation,"activity"),
                    "disposition",s(observation,"disposition"),"anchor_path",anchor.path(),"anchor_revision",anchor.revision(),
                    "evidence",evidence.stream().map(e->obj("path",e.path(),"revision",e.revision(),"start",e.start(),"end",e.end())).toList()));
                if(out.size()>=64)break;
            }
            return List.copyOf(out);
        }
    }
    Map<String,Object> release(String activity,String action,String digest,String id,String token,String disposition,String note,
                               List<EvidencePassage> selected,Predicate<String> scope)throws IOException{
        synchronized(vault){
            var data=load();String key=key(activity,action);var old=replay(data,key,digest);if(old!=null)return old;
            var row=require(data,id,scope);
            if(!reserved(row)||!s(row,"holder").equals(activity)||!s(row,"token").equals(token))throw new Refused("Inquiry claim expired or not owned");
            if(!Set.of("open","suspend","abandon","resolve").contains(disposition)||note.isBlank()||note.length()>1200||selected.size()>4)throw new Refused("Invalid inquiry disposition");
            if(disposition.equals("resolve")&&selected.isEmpty())throw new Refused("Resolution requires selected current evidence");
            var basis=map(row.get("basis"));var anchor=EvidencePassage.fromJson(row.get("claim_anchor"));
            // Even abandonment cannot leak stale or out-of-scope selected evidence.
            for(var e:selected){current(e,scope);if(e.text().isBlank()||e.text().length()>2000)throw new Refused("Use bounded release evidence");}
            if(disposition.equals("suspend")||disposition.equals("resolve"))current(anchor,scope);
            if(!disposition.equals("abandon"))basis.put(anchor.path(),anchor.revision());
            for(var e:selected)basis.put(e.path(),e.revision());
            if(basis.size()>16)throw new Refused("Inquiry source bound reached");
            // Abandon means this agent stops; it does not remove the opportunity for anyone else.
            row.put("state",switch(disposition){case "suspend"->"suspended";case "resolve"->"resolved";default->"open";});
            row.put("holder","");row.put("token","");row.put("expires",0);row.remove("claim_anchor");
            row.put("last_note",note);if(!selected.isEmpty())row.put("last_evidence",selected.stream().map(EvidencePassage::json).toList());
            var observation=obj("lead",id,"creator",s(row,"creator"),"origin_activity",s(row,"origin_activity"),"activity",activity,
                "disposition",disposition,"anchor",anchor.json(),"evidence",selected.stream().map(EvidencePassage::json).toList());
            return commit(data,key,digest,obj("status","ok","lead",id,"disposition",disposition),observation);
        }
    }
}
