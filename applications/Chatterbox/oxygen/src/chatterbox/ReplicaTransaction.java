package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Journal-derived replication transaction, distinct from a snapshot diff. No application authority. */
final class ReplicaTransaction {
    private ReplicaTransaction(){}
    static final int MAX_ROWS=RevisionManifest.MAX_ENTRIES*2;
    static void uuid(String value){if(!UUID.fromString(value).toString().equals(value))throw new IllegalArgumentException("Invalid UUID");}
    static boolean hash(String value){return value!=null&&value.matches("[0-9a-f]{64}");}
    static boolean journalId(String id){return id!=null&&id.matches("(?:[0-9]+-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
    record Transaction(String origin,String journal,RevisionManifest.Delta delta){
        Transaction{
            uuid(origin);uuid(delta.vaultId());
            if(!journalId(journal)||!hash(delta.base())||!hash(delta.target())||delta.changes().isEmpty()||
               delta.changes().size()+delta.readSet().size()>MAX_ROWS)throw new IllegalArgumentException("Invalid transaction");
            String last=null;
            for(var c:delta.changes()){
                if(last!=null&&last.compareTo(c.path())>=0||!delta.readSet().containsKey(c.path())||
                   !Objects.equals(delta.readSet().get(c.path()),c.before()))throw new IllegalArgumentException("Invalid change read set");
                last=c.path();
            }
            for(String path:delta.readSet().keySet())RevisionManifest.pathId(path);
        }
        Map<String,Object> json(){return obj("version",1,"origin",origin,"journal",journal,"delta",delta.json());}
        String digest(){return PortableHost.sha256(stringify(json()));}
        /** Stable origin identity is separate from the digest; changed data under this identity must be rejected. */
        String operationId(){return PortableHost.sha256(stringify(arr(delta.vaultId(),origin,journal)));}
    }
    static RevisionManifest.Revision revision(String text){
        if(text==null)return null;
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
        return new RevisionManifest.Revision(PortableHost.sha256(bytes),bytes.length);
    }
    static Transaction fromJournal(ReplicaIdentity identity,RevisionManifest.Manifest base,RevisionManifest.Manifest target,
                                   String id,Map<String,Object> record)throws IOException{
        try{
            if(!journalId(id)||!id.equals(s(record,"id"))||!exact(record.get("version"),2)||!s(record,"state").equals("applied")||
                !identity.vaultId().equals(base.vaultId())||!base.vaultId().equals(target.vaultId())||!base.full()||!target.full())
                throw new IOException("Not an applied v2 journal for these full manifests");
            var before=MutationService.texts(record.get("before"));var after=MutationService.texts(record.get("after"));
            var reads=map(record.get("read_set"));var dependencies=new TreeSet<>(reads.keySet());dependencies.addAll(before.keySet());
            if(before.isEmpty()||!before.keySet().equals(after.keySet()))throw new IOException("Journal participants mismatch");
            for(String path:reads.keySet()){
                var r=base.entries().get(path);
                if(!Objects.equals(reads.get(path),r==null?null:r.sha256()))throw new IOException("Journal read set disagrees with base");
            }
            for(String path:before.keySet()){
                if(!Objects.equals(base.entries().get(path),revision(before.get(path)))||
                   !Objects.equals(target.entries().get(path),revision(after.get(path))))throw new IOException("Journal revision disagrees with manifest");
            }
            var delta=RevisionManifest.delta(base,target,dependencies);
            var changed=new TreeSet<String>();for(String p:before.keySet())if(!Objects.equals(before.get(p),after.get(p)))changed.add(p);
            if(!changed.equals(new TreeSet<>(delta.changes().stream().map(RevisionManifest.Change::path).toList())))
                throw new IOException("Manifest includes unrelated changes");
            return new Transaction(identity.replicaId(),id,delta);
        }catch(RuntimeException ex){throw new IOException("Invalid journal-derived transaction",ex);}
    }
    /** Reconstruct target manifest from base and exact declared before/after revisions, no disk writes. */
    static RevisionManifest.Manifest verify(Transaction tx,RevisionManifest.Manifest base)throws IOException{
        var d=tx.delta();
        if(!base.full()||!d.vaultId().equals(base.vaultId())||!d.base().equals(base.digest()))throw new IOException("Wrong transaction base");
        for(var e:d.readSet().entrySet())if(!Objects.equals(e.getValue(),base.entries().get(e.getKey())))
            throw new IOException("Read dependency changed");
        var result=new TreeMap<>(base.entries());
        for(var c:d.changes()){
            if(c.after()==null)result.remove(c.path());else result.put(c.path(),c.after());
        }
        var target=new RevisionManifest.Manifest(base.vaultId(),true,result);
        if(!target.digest().equals(d.target()))throw new IOException("Target digest mismatch");
        return target;
    }
    private static boolean exact(Object o,long n){return (o instanceof Long||o instanceof Integer)&&((Number)o).longValue()==n;}
    private static RevisionManifest.Revision readRevision(Object raw){
        if(raw==null)return null;
        var r=map(raw);Object bytes=r.get("bytes");
        if(!r.keySet().equals(Set.of("sha256","bytes"))||!(bytes instanceof Long||bytes instanceof Integer))throw new IllegalArgumentException("Invalid revision");
        return new RevisionManifest.Revision(s(r,"sha256"),((Number)bytes).longValue());
    }
    /** Strict canonical local descriptor decoder. The enclosing receipt must also pin its digest and identity. */
    static Transaction decode(Object raw)throws IOException{
        try{
            var body=map(raw);var d=map(body.get("delta"));
            var changes=new ArrayList<RevisionManifest.Change>();var reads=new TreeMap<String,RevisionManifest.Revision>();
            var cr=list(d.get("changes"));var rr=list(d.get("read_set"));
            if((long)cr.size()+rr.size()>MAX_ROWS)throw new IOException("Oversized transaction");
            for(Object item:cr){
                var row=map(item);
                changes.add(new RevisionManifest.Change(s(row,"path"),readRevision(row.get("before")),readRevision(row.get("after"))));
            }
            for(Object item:rr){
                var row=map(item);String path=s(row,"path");
                if(reads.containsKey(path))throw new IOException("Duplicate read dependency");
                reads.put(path,readRevision(row.get("revision")));
            }
            var tx=new Transaction(s(body,"origin"),s(body,"journal"),
                new RevisionManifest.Delta(s(d,"vault_id"),s(d,"base"),s(d,"target"),changes,reads));
            if(!stringify(tx.json()).equals(stringify(raw)))throw new IOException("Noncanonical transaction descriptor");
            return tx;
        }catch(RuntimeException ex){throw new IOException("Invalid transaction descriptor",ex);}
    }
    /** Pages are consecutive slices of one immutable transaction: changes first, then dependencies. */
    static final class Pages{
        private final Transaction tx;private final List<Object> rows=new ArrayList<>();private final String digest;
        Pages(Transaction tx){
            this.tx=tx;digest=tx.digest();
            for(var c:tx.delta().changes())rows.add(obj("type","change","entry",c.json()));
            tx.delta().readSet().forEach((p,r)->rows.add(obj("type","read","entry",obj("path",p,"path_id",RevisionManifest.pathId(p),"revision",r==null?null:r.json()))));
        }
        Map<String,Object> page(int start){
            if(start<0||start>=rows.size())throw new IllegalArgumentException("Invalid delta page cursor");
            var slice=new ArrayList<Object>();int end=start,bytes=0;
            while(end<rows.size()&&slice.size()<ReplicaProtocol.MAX_PAGE){
                Object row=rows.get(end);int size=stringify(row).getBytes(StandardCharsets.UTF_8).length+1;
                if(bytes+size>ReplicaProtocol.MAX_FRAME/8&&!slice.isEmpty())break;
                bytes+=size;slice.add(row);end++;
            }
            var d=tx.delta();
            return obj("version",1,"origin",tx.origin(),"journal",tx.journal(),"vault_id",d.vaultId(),"base",d.base(),"target",d.target(),
                       "operation_id",tx.operationId(),"digest",digest,"total",rows.size(),"start",start,"next",end,"rows",slice);
        }
    }
    static final class Assembly{
        private final String origin,vault,journal,base,target,digest,operation;private final int total;
        private final List<RevisionManifest.Change> changes=new ArrayList<>();
        private final TreeMap<String,RevisionManifest.Revision> reads=new TreeMap<>();
        private int position;private Transaction finished;
        /** All identity fields are pinned before accepting rows. Caller obtains them from authenticated negotiation. */
        Assembly(String origin,String vault,String journal,String base,String target,String digest,String operation,int total){
            uuid(origin);uuid(vault);
            if(!journalId(journal)||!hash(base)||!hash(target)||!hash(digest)||!hash(operation)||total<2||total>MAX_ROWS)
                throw new IllegalArgumentException("Invalid transaction expectation");
            this.origin=origin;this.vault=vault;this.journal=journal;this.base=base;this.target=target;this.digest=digest;this.operation=operation;this.total=total;
        }
        void accept(Map<String,Object> page)throws IOException{
            try{
                if(finished!=null||!page.keySet().equals(Set.of("version","origin","journal","vault_id","base","target","operation_id","digest","total","start","next","rows"))||
                   !exact(page.get("version"),1)||!origin.equals(s(page,"origin"))||!journal.equals(s(page,"journal"))||!vault.equals(s(page,"vault_id"))||
                   !base.equals(s(page,"base"))||!target.equals(s(page,"target"))||!digest.equals(s(page,"digest"))||!operation.equals(s(page,"operation_id"))||
                   !exact(page.get("total"),total)||!exact(page.get("start"),position))throw new IOException("Unexpected delta page");
                var rows=list(page.get("rows"));int next=position+rows.size();
                if(rows.isEmpty()||rows.size()>ReplicaProtocol.MAX_PAGE||next>total||!exact(page.get("next"),next))throw new IOException("Invalid delta range");
                // Validate into page-local collections; rejection never advances the cursor.
                var added=new ArrayList<RevisionManifest.Change>();var dependencies=new TreeMap<String,RevisionManifest.Revision>();
                String lastChange=changes.isEmpty()?null:changes.get(changes.size()-1).path(),lastRead=reads.isEmpty()?null:reads.lastKey();
                for(Object raw:rows){
                    var row=map(raw);if(!row.keySet().equals(Set.of("type","entry")))throw new IOException("Invalid delta row");
                    var entry=map(row.get("entry"));String path=s(entry,"path");
                    if(!RevisionManifest.pathId(path).equals(s(entry,"path_id")))throw new IOException("Bad path ID");
                    switch(s(row,"type")){
                        case "change"->{
                            if(lastRead!=null||lastChange!=null&&lastChange.compareTo(path)>=0||!entry.keySet().equals(Set.of("path","path_id","before","after","tombstone")))
                                throw new IOException("Invalid change ordering");
                            var change=new RevisionManifest.Change(path,readRevision(entry.get("before")),readRevision(entry.get("after")));
                            if(!Objects.equals(entry.get("tombstone"),change.tombstone()))throw new IOException("Wrong tombstone");
                            added.add(change);lastChange=path;
                        }
                        case "read"->{
                            if(lastRead!=null&&lastRead.compareTo(path)>=0||!entry.keySet().equals(Set.of("path","path_id","revision")))
                                throw new IOException("Invalid read ordering");
                            dependencies.put(path,readRevision(entry.get("revision")));lastRead=path;
                        }
                        default->throw new IOException("Unknown delta row");
                    }
                }
                Transaction candidate=null;
                if(next==total){
                    var all=new ArrayList<>(changes);all.addAll(added);var deps=new TreeMap<>(reads);deps.putAll(dependencies);
                    candidate=new Transaction(origin,journal,new RevisionManifest.Delta(vault,base,target,all,deps));
                    if(!candidate.digest().equals(digest)||!candidate.operationId().equals(operation))throw new IOException("Transaction digest mismatch");
                }
                changes.addAll(added);reads.putAll(dependencies);position=next;finished=candidate;
            }catch(RuntimeException ex){throw new IOException("Invalid delta page",ex);}
        }
        Transaction finish()throws IOException{if(finished==null)throw new IOException("Incomplete transaction");return finished;}
    }
}
