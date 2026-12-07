package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Explicit transaction-wide resolution preview. Local application is not peer settlement. */
final class ReplicaConflictResolution {
    enum Side { LOCAL, INCOMING, BASE, MERGED, DELETE }
    record Choice(Side side,String merged){
        Choice{
            Objects.requireNonNull(side);
            if((side==Side.MERGED)!=(merged!=null))throw new IllegalArgumentException("Merged choice requires exact content");
        }
        static Choice take(Side side){return new Choice(side,null);}
        static Choice merge(String text){return new Choice(Side.MERGED,text);}
    }
    record Preview(String conflict,String expectedLocal,String target,String digest,SortedMap<String,Choice> choices,
                   SortedMap<String,String> reads,SortedMap<String,String> before,SortedMap<String,String> after){
        Preview{
            choices=Collections.unmodifiableSortedMap(new TreeMap<>(choices));
            reads=Collections.unmodifiableSortedMap(new TreeMap<>(reads));
            before=Collections.unmodifiableSortedMap(new TreeMap<>(before));
            after=Collections.unmodifiableSortedMap(new TreeMap<>(after));
        }
    }
    private final Vault vault;private final ReplicaIdentity identity;private final ReplicaConflictStore store;
    ReplicaConflictResolution(Vault vault,ReplicaIdentity identity,String peer)throws IOException{
        this.vault=vault;this.identity=identity;store=new ReplicaConflictStore(vault,identity,peer);
    }
    private static String retained(Map<String,Object> row,String side,Map<String,Object> content)throws IOException{
        Object raw=row.get(side);if(raw==null)return null;
        var rev=map(raw);Object text=content.get(s(rev,"sha256"));
        if(!(text instanceof String t))throw new IOException("Missing conflict version");
        return t;
    }
    private static String chosen(Choice choice,Map<String,Object> row,Map<String,Object> content)throws IOException{
        return switch(choice.side()){
            case LOCAL->retained(row,"local",content);
            case INCOMING->retained(row,"incoming",content);
            case BASE->retained(row,"base",content);
            case MERGED->choice.merged();
            case DELETE->null;
        };
    }
    /** All evidence rows require an explicit decision, including read-only dependencies. */
    Preview preview(String conflict,Map<String,Choice> decisions)throws IOException{
        synchronized(vault){
            var body=store.load(conflict);
            var live=RevisionManifest.capture(vault,identity,null);
            if(!live.digest().equals(s(body,"local")))throw new IOException("Conflict preview is stale; preserve fresh evidence");
            var rows=new TreeMap<String,Map<String,Object>>();
            for(Object raw:list(body.get("paths"))){var row=map(raw);rows.put(s(row,"path"),row);}
            if(!rows.keySet().equals(decisions.keySet()))throw new IOException("Every conflict path requires an explicit choice");
            var choices=new TreeMap<>(decisions);
            var content=map(body.get("content"));
            var reads=new TreeMap<String,String>();var before=new TreeMap<String,String>();var after=new TreeMap<String,String>();
            var result=new TreeMap<>(live.entries());var encoded=new ArrayList<Object>();long budget=0;
            for(var e:rows.entrySet()){
                String path=e.getKey();var row=e.getValue();Choice choice=choices.get(path);
                if(choice==null)throw new IOException("Missing resolution choice");
                String old=retained(row,"local",content),next=chosen(choice,row,content);
                if(!Objects.equals(ReplicaTransaction.revision(old),live.entries().get(path)))throw new IOException("Retained local revision mismatch");
                if(next!=null){
                    if(!StandardCharsets.UTF_8.newEncoder().canEncode(next))throw new IOException("Invalid merged text");
                    long size=next.getBytes(StandardCharsets.UTF_8).length;
                    if(size>ReplicaConflictStore.MAX_CONTENT-budget)throw new IOException("Resolution content limit exceeded");
                    budget+=size;
                }
                reads.put(path,old);
                if(!Objects.equals(old,next)){
                    before.put(path,old);after.put(path,next);
                    if(next==null)result.remove(path);else result.put(path,ReplicaTransaction.revision(next));
                }
                encoded.add(obj("path",path,"side",choice.side().name(),"revision",next==null?null:ReplicaTransaction.revision(next).json()));
            }
            var names=new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
            for(String path:result.keySet())if(!names.add(path))throw new IOException("Resolution has case-insensitive path collision");
            var target=new RevisionManifest.Manifest(identity.vaultId(),true,result);
            String digest=PortableHost.sha256(stringify(obj("version",1,"conflict",conflict,"local",live.digest(),"target",target.digest(),"choices",encoded)));
            return new Preview(conflict,live.digest(),target.digest(),digest,choices,reads,before,after);
        }
    }
    /** Local journal application only, gated by coordinator's idle lane. No remote acknowledgement.
     * A matching durable journal receipt makes retry safe after interrupted publication.
     */
    private String journalId(String conflict){
        return UUID.nameUUIDFromBytes(("conflict-resolution:"+identity.replicaId()+":"+conflict).getBytes(StandardCharsets.UTF_8)).toString();
    }
    String receipt(String conflict,String digest)throws IOException{
        if(!ReplicaTransaction.hash(conflict)||!ReplicaTransaction.hash(digest))throw new IOException("Invalid resolution identity");
        return vault.mutations.replicationReceipt(journalId(conflict),obj("action","conflict-resolution","conflict_id",conflict,"resolution_digest",digest));
    }
    String apply(String conflict,Map<String,Choice> decisions,String expectedDigest)throws IOException{
        synchronized(vault){
            if(!ReplicaTransaction.hash(expectedDigest))throw new IOException("Invalid preview digest");
            // A single local resolution per immutable conflict. Metadata binds the approved preview.
            String journal=journalId(conflict);
            var metadata=obj("action","conflict-resolution","conflict_id",conflict,"resolution_digest",expectedDigest);
            var state=vault.mutations.replicationReceipt(journal,metadata);
            if(state.equals("applied"))return journal;
            if(!state.equals("missing"))throw new IOException("Prior resolution attempt requires explicit review");
            var plan=preview(conflict,decisions);
            if(!plan.digest().equals(expectedDigest))throw new IOException("Resolution preview changed");
            if(plan.before().isEmpty())return "no-local-change";
            // Existing strict mutation guards enforce protected paths, catalog and inbound links.
            vault.mutations.commitReplica(journal,plan.reads(),plan.before(),plan.after(),metadata,identity,plan.expectedLocal());
            return journal;
        }
    }
}
