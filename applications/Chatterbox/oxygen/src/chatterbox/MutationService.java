package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static chatterbox.Json.*;

/** Shared, optimistic Markdown transaction boundary. Only commit/recovery hold the vault monitor. */
final class MutationService {
    private final Vault vault;
    private final Path directory;
    private volatile boolean recoveryRequired;
    private SemanticEvents events;
    void attachEvents(SemanticEvents events){synchronized(vault){this.events=events;}}
    interface Fault {void after(String boundary,int writes)throws IOException;}
    private static final Fault NONE=(boundary,writes)->{};
    MutationService(Vault vault){this.vault=vault;directory=vault.meta.resolve("ant-remodel");}
    static String newId(){return System.currentTimeMillis()+"-"+UUID.randomUUID();}
    void requireHealthy()throws IOException{
        if(recoveryRequired)throw new IOException("Vault mutation recovery required; close and reopen Oxygen");
    }
    private Path journal(String id)throws IOException{
        if(!id.matches("(?:[0-9]+-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new IOException("Invalid mutation ID");
        if(Files.isSymbolicLink(directory))throw new IOException("Linked mutation journal directory");
        Path path=directory.resolve(id+".json");
        if(Files.isSymbolicLink(path))throw new IOException("Linked mutation journal");
        return path;
    }
    private Path note(String id)throws IOException{
        Path p=vault.path(id);
        if(!vault.rel(p).equals(id)||id.toLowerCase(Locale.ROOT).startsWith("prompts/"))
            throw new IOException("Noncanonical or protected mutation path: "+id);
        if(Files.exists(p,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Not a regular note: "+id);
        return p;
    }
    private String actual(String id)throws IOException{
        Path p=note(id);return Files.exists(p)?PortableFiles.readString(p):null;
    }
    private void verify(Map<String,String> expected)throws IOException{
        for(var entry:expected.entrySet())if(!Objects.equals(actual(entry.getKey()),entry.getValue()))
            throw new IOException("Note changed since inspection: "+entry.getKey());
    }
    static Map<String,String> texts(Object raw){
        var out=new LinkedHashMap<String,String>();
        map(raw).forEach((k,v)->{if(v!=null&&!(v instanceof String))throw new IllegalArgumentException("Invalid mutation journal");out.put(k,(String)v);});
        return out;
    }
    private static Map<String,Object> fingerprints(Map<String,String> readSet){
        var out=new TreeMap<String,Object>();readSet.forEach((p,t)->out.put(p,t==null?null:Vault.hash(t)));return out;
    }
    private void validateShape(Map<String,String> before,Map<String,String> after)throws IOException{
        if(before.isEmpty()||!before.keySet().equals(after.keySet()))throw new IOException("Mutation requires matching nonempty before/after paths");
        var names=new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for(String p:before.keySet()){
            note(p);
            if(!names.add(p))throw new IOException("Case-insensitive destination collision: "+p);
            if(before.get(p)==null&&after.get(p)==null)throw new IOException("Empty mutation entry: "+p);
        }
    }
    private void protectCatalog(Map<String,String> before,Map<String,String> after)throws IOException{
        Path file=vault.meta.resolve("state.json");
        if(!Files.isRegularFile(file))return;
        var state=read(file);
        if(!(state.get("catalog") instanceof List<?> catalog))return;
        for(Object item:catalog){
            String id=s(map(item),"note");
            if(!after.containsKey(id))continue;
            String old=before.get(id),next=after.get(id);
            if(next==null)throw new IOException("Catalog-referenced note cannot be deleted: "+id);
            if(!Objects.equals(old,next)&&
                (old==null||!QuestionSection.read(old).equals(QuestionSection.read(next))))
                throw new IOException("Catalog question changes require the catalog editor: "+id);
        }
    }
    private static boolean generatedFolder(String path){
        // Conservative policy: only these organizational namespaces may be consumed.
        // This is not an authorship classifier; the caller must still authorize exact sources.
        return path.startsWith("Nests/")||path.startsWith("Guidebooks/");
    }
    private static List<String> linkTargets(String text){
        if(text==null)return List.of();
        var result=new ArrayList<String>();
        var matcher=DocumentGraph.LINK.matcher(DocumentGraph.maskFences(text));
        while(matcher.find())result.add(matcher.group(1)!=null?"wiki:"+matcher.group(1).split("\\|",2)[0]:matcher.group(3));
        return result;
    }
    private static boolean localNote(String target){
        if(target.startsWith("wiki:"))return true;
        String raw=target.strip();
        if(raw.startsWith("<")&&raw.endsWith(">"))raw=raw.substring(1,raw.length()-1);
        raw=raw.split("#",2)[0];
        try{raw=java.net.URLDecoder.decode(raw.replace("+","%2B"),java.nio.charset.StandardCharsets.UTF_8);}
        catch(IllegalArgumentException ignored){}
        return !raw.contains(":")&&!raw.startsWith("/")&&raw.toLowerCase(Locale.ROOT).endsWith(".md");
    }
    private void validateLinks(Map<String,String> before,Map<String,String> after,boolean strict,boolean undo)throws IOException{
        var deleted=new HashSet<String>();var created=new HashSet<String>();
        for(String p:before.keySet()){
            if(after.get(p)==null){
                if(!undo&&!generatedFolder(p))throw new IOException("Protected source cannot be deleted: "+p);
                deleted.add(p);
            }else if(before.get(p)==null)created.add(p);
        }
        if(deleted.isEmpty()&&created.isEmpty()&&!strict)return;
        var inventory=vault.freshNotes(false);
        var names=new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);names.addAll(inventory);
        for(String p:created)if(!names.add(p))throw new IOException("Destination already exists (case insensitive): "+p);
        var finalPaths=new TreeSet<>(inventory);finalPaths.removeAll(deleted);finalPaths.addAll(created);
        var prior=new MarkdownNote.PathLookup(inventory);
        var next=new MarkdownNote.PathLookup(finalPaths);
        // Deletion must examine even newly created external backlinks, not stale graph caches.
        Collection<String> sources=deleted.isEmpty()?after.keySet():finalPaths;
        for(String source:sources){
            String text=after.containsKey(source)?after.get(source):actual(source);
            if(text==null)continue;
            var oldTargets=new HashMap<String,Integer>();
            if(strict&&after.containsKey(source))
                for(String raw:linkTargets(before.get(source)))oldTargets.merge(raw,1,Integer::sum);
            for(String raw:linkTargets(text)){
                var was=MarkdownNote.resolve(source,raw,prior);
                var now=MarkdownNote.resolve(source,raw,next);
                if(was!=null&&deleted.contains(was.path())&&
                    (now==null||!now.path().equals(was.path())))
                    throw new IOException("Deletion leaves or rebinds inbound link from "+source+" to "+was.path());
                if(strict&&after.containsKey(source)&&localNote(raw)&&now==null){
                    int count=oldTargets.getOrDefault(raw,0);
                    if(count<=0||was!=null)throw new IOException("New unresolved note link in "+source+": "+raw);
                    oldTargets.put(raw,count-1);
                }
            }
        }
    }
    String commit(String id,Map<String,String> readSet,Map<String,String> before,Map<String,String> after,
                  Map<String,Object> metadata)throws IOException{
        return commit(id,readSet,before,after,metadata,true,NONE);
    }
    String commitCompatible(String id,Map<String,String> readSet,Map<String,String> before,Map<String,String> after,
                     Map<String,Object> metadata)throws IOException{
        return commit(id,readSet,before,after,metadata,false,NONE);
    }
    /** Only opted-in capture vaults journal ordinary local editor writes. Prompts remain local. */
    boolean captureEditorWrite(String id,String before,String after)throws IOException{
        synchronized(vault){
            Path capture=vault.meta.resolve("replication-capture");
            if(Files.isSymbolicLink(capture))throw new IOException("Linked replication capture directory");
            if(!Files.isDirectory(capture,LinkOption.NOFOLLOW_LINKS)||id.toLowerCase(Locale.ROOT).startsWith("prompts/"))return false;
            try(var entries=Files.list(capture)){
                if(entries.noneMatch(p->p.getFileName().toString().matches("[0-9a-f-]{36}\\.json")&&Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)))return false;
            }
            try{RevisionManifest.pathId(id);}catch(IllegalArgumentException invalid){throw new IOException("Nonreplicable editor path",invalid);}
            if(after==null)throw new IOException("Editor journal does not authorize deletion");
            if(Objects.equals(before,after))return true;
            var from=new TreeMap<String,String>();from.put(id,before);
            var to=new TreeMap<String,String>();to.put(id,after);
            // Preserve local editor semantics (draft links and catalog edits remain locally permitted).
            // Remote application still goes through the existing strict receiving policy.
            commitInternal(newId(),from,from,to,obj("action","local-editor"),false,NONE,true,false);
            return true;
        }
    }
    // Package-local fault injection is used only by regression fixtures.
    String commit(String id,Map<String,String> readSet,Map<String,String> before,Map<String,String> after,
                  Map<String,Object> metadata,boolean strict,Fault fault)throws IOException{
        return commitInternal(id,readSet,before,after,metadata,strict,fault,false,true);
    }
    /** Receiving and resolution mutations revalidate the complete expected manifest at the
     * prepare boundary, after ordinary read/link/catalog checks. No full content copy is required.
     */
    String commitReplica(String id,Map<String,String> readSet,Map<String,String> before,Map<String,String> after,
            Map<String,Object> metadata,ReplicaIdentity identity,String expectedManifest)throws IOException{
        if(!ReplicaTransaction.hash(expectedManifest))throw new IOException("Invalid expected manifest");
        return commitInternal(id,readSet,before,after,metadata,true,NONE,false,true,()->{
            if(!RevisionManifest.capture(vault,identity,null).digest().equals(expectedManifest))
                throw new IOException("Full replica read frontier changed before prepare");
        });
    }
    interface PrepareGuard{void verify()throws IOException;}
    private String commitInternal(String id,Map<String,String> readSet,Map<String,String> before,Map<String,String> after,
                  Map<String,Object> metadata,boolean strict,Fault fault,boolean localEditor,boolean publishIndex)throws IOException{
        return commitInternal(id,readSet,before,after,metadata,strict,fault,localEditor,publishIndex,()->{});
    }
    private String commitInternal(String id,Map<String,String> readSet,Map<String,String> before,Map<String,String> after,
                  Map<String,Object> metadata,boolean strict,Fault fault,boolean localEditor,boolean publishIndex,PrepareGuard guard)throws IOException{
        synchronized(vault){
            requireHealthy();
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Mutation canceled before commit");
            Path file=journal(id);
            validateShape(before,after);
            var hashes=fingerprints(readSet);
            if(Files.isRegularFile(file)){
                var prior=read(file);
                if(s(prior,"state").equals("applied")&&texts(prior.get("before")).equals(before)&&
                   texts(prior.get("after")).equals(after)&&Objects.equals(prior.get("read_set"),hashes)&&
                   Objects.equals(prior.get("metadata"),copy(metadata)))return id;
                throw new IOException("Mutation ID already used: "+id);
            }
            verify(readSet);verify(before);
            if(localEditor){
                if(after.size()!=1||after.values().stream().anyMatch(Objects::isNull))throw new IOException("Invalid local editor operation");
            }else{protectCatalog(before,after);validateLinks(before,after,strict,false);}
            var record=copy(metadata);
            record.put("version",2);record.put("id",id);record.put("state","prepared");
            record.put("created",Instant.now().toString());record.put("metadata",copy(metadata));
            record.put("replica_order",nextReplicationOrder());
            record.put("read_set",hashes);record.put("before",new LinkedHashMap<>(before));record.put("after",new LinkedHashMap<>(after));
            guard.verify();
            write(file,record);
            transition(file,record,before,after,"applied","rolled_back",fault,publishIndex);
            return id;
        }
    }
    private void applyFiles(Map<String,String> from,Map<String,String> to,Fault fault)throws IOException{
        // Create destinations, rewrite references, then delete sources. Index remains at the prior generation.
        var paths=new ArrayList<>(to.keySet());
        paths.sort(Comparator.comparingInt(p->to.get(p)==null?2:from.get(p)==null?0:1));
        int count=0;
        for(String id:paths){
            String current=actual(id),desired=to.get(id);
            if(!Objects.equals(current,from.get(id)))throw new IOException("Note changed during commit: "+id);
            if(!Objects.equals(current,desired)){
                Path p=note(id);
                if(desired==null)Files.delete(p);else atomic(p,desired);
            }
            fault.after("note",++count);
        }
    }
    private void protectRecoveryReferences(Map<String,String> target,Map<String,String> alternate)throws IOException{
        // Recovery may remove a partially published new note. Refuse if a
        // nonparticipating source acquired a backlink in the meantime.
        var removed=new HashSet<String>();
        for(String id:target.keySet())if(target.get(id)==null&&actual(id)!=null)removed.add(id);
        if(removed.isEmpty())return;
        protectCatalog(alternate,target);
        var inventory=vault.freshNotes(false);var prior=new MarkdownNote.PathLookup(inventory);
        var paths=new TreeSet<>(inventory);
        for(String id:target.keySet())if(target.get(id)==null)paths.remove(id);else paths.add(id);
        var next=new MarkdownNote.PathLookup(paths);
        for(String source:paths){
            String text=target.containsKey(source)?target.get(source):actual(source);
            for(String raw:linkTargets(text)){
                var was=MarkdownNote.resolve(source,raw,prior);var now=MarkdownNote.resolve(source,raw,next);
                if(was!=null&&removed.contains(was.path())&&(now==null||!now.path().equals(was.path())))
                    throw new IOException("Recovery conflict; later inbound link from "+source+" to "+was.path());
            }
        }
    }
    private void restore(Map<String,String> target,Map<String,String> alternate)throws IOException{
        // Check ALL participants before touching any. Never overwrite third-party content.
        for(String id:target.keySet()){
            String current=actual(id);
            if(!Objects.equals(current,target.get(id))&&!Objects.equals(current,alternate.get(id)))
                throw new IOException("Recovery conflict; note has a third revision: "+id);
        }
        protectRecoveryReferences(target,alternate);
        for(String id:target.keySet()){
            String current=actual(id),desired=target.get(id);
            if(Objects.equals(current,desired))continue;
            if(!Objects.equals(current,alternate.get(id)))throw new IOException("Recovery conflict: "+id);
            Path p=note(id);
            if(desired==null)Files.delete(p);else atomic(p,desired);
        }
    }
    private void flushEvent(Map<String,Object> record)throws IOException{
        if(events!=null&&record.get("event_outbox") instanceof Map<?,?>)events.publish(map(record.get("event_outbox")));
    }
    private void terminal(Path file,Map<String,Object> record,String state,String operation,Map<String,String> paths)throws IOException{
        // Previous terminal outbox must survive until published, including a failed undo.
        flushEvent(record);
        record.put("state",state);record.put("finished",Instant.now().toString());
        if(events!=null){
            var ids=paths.keySet().stream().sorted().limit(8).toList();
            var bounded=ids.stream().map(p->p.length()>1024?p.substring(0,1024):p).toList();
            record.put("event_outbox",SemanticEvents.outbox("mutation:"+s(record,"id")+":"+operation+":"+UUID.randomUUID(),
                "mutation."+state,obj("mutation_id",s(record,"id"),"operation",operation,"state",state,
                    "paths",bounded,"path_count",paths.size())));
        }
        write(file,record);
    }
    private void transition(Path file,Map<String,Object> record,Map<String,String> from,Map<String,String> to,
                            String committed,String reverted,Fault fault)throws IOException{
        transition(file,record,from,to,committed,reverted,fault,true);
    }
    private void transition(Path file,Map<String,Object> record,Map<String,String> from,Map<String,String> to,
                            String committed,String reverted,Fault fault,boolean publishIndex)throws IOException{
        boolean durable=false;String operation=committed.equals("undone")?"undo":"commit";
        try{
            fault.after("prepared",0);
            applyFiles(from,to,fault);
            fault.after("before_commit",to.size());
            terminal(file,record,committed,operation,to);
            durable=true;
            fault.after("committed",to.size());
            if(publishIndex)vault.reindexChanged(to.keySet());flushEvent(record);
        }catch(Exception failure){
            boolean interrupted=Thread.interrupted();
            try{
                if(!durable){
                    restore(from,to);terminal(file,record,reverted,operation,from);
                    // Publish only the fully restored state; normal commit publishes once.
                    vault.reindexChanged(from.keySet());flushEvent(record);
                }else{
                    // Durable result must not be rolled back after the commit marker.
                    vault.reindexChanged(to.keySet());flushEvent(record);
                }
            }catch(Exception recovery){recoveryRequired=true;failure.addSuppressed(recovery);}
            finally{if(interrupted)Thread.currentThread().interrupt();}
            throw new IOException((durable?"Mutation committed; publication interrupted: ":"Mutation interrupted: ")+file.getFileName(),failure);
        }
    }
    /** Startup under exclusive OS lease, BEFORE opening the index or starting writers. */
    void recover()throws IOException{
        synchronized(vault){
            recoveryRequired=true;
            for(Path file:journals()){
                var record=read(file);flushEvent(record);
                String state=s(record,"state");
                if(!Set.of("prepared","undo_prepared").contains(state))continue;
                var before=texts(record.get("before"));var after=texts(record.get("after"));validateShape(before,after);
                // An incomplete forward commit rolls back; an incomplete undo rolls forward.
                if(state.equals("prepared"))restore(before,after);else restore(after,before);
                record.put("recovered",Instant.now().toString());
                terminal(file,record,state.equals("prepared")?"rolled_back":"applied",state.equals("prepared")?"commit-recovery":"undo-recovery",before);
                flushEvent(record);
            }
            recoveryRequired=false;
        }
    }
    private List<Path> journals()throws IOException{
        if(Files.isSymbolicLink(directory))throw new IOException("Linked mutation journal directory");
        if(!Files.isDirectory(directory))return List.of();
        try(var stream=Files.list(directory)){
            var files=stream.filter(p->p.getFileName().toString().endsWith(".json")).sorted(Comparator.reverseOrder()).toList();
            for(Path p:files)if(Files.isSymbolicLink(p))throw new IOException("Linked mutation journal");
            return files;
        }
    }
    /** Reserve a durable order before preparing a new journal; gaps from failed commits are harmless. */
    private long nextReplicationOrder()throws IOException{
        Path counter=vault.meta.resolve("mutation-order.json");
        if(Files.isSymbolicLink(vault.meta)||Files.isSymbolicLink(counter))throw new IOException("Linked mutation order");
        long prior=0;
        if(Files.exists(counter,LinkOption.NOFOLLOW_LINKS)){
            if(!Files.isRegularFile(counter,LinkOption.NOFOLLOW_LINKS)||Files.size(counter)>1024)throw new IOException("Invalid mutation order counter");
            var row=read(counter);Object value=row.get("last");
            if(!row.keySet().equals(Set.of("version","last"))||n(row,"version",0)!=1||!(value instanceof Long l)||l<0)
                throw new IOException("Invalid mutation order counter");
            prior=l;
        }else{
            // Recover a missing counter from recorded reservations; legacy journals have no order.
            for(Path p:journals()){
                var row=read(p);
                for(String field:List.of("replica_order","replica_undo_order")){
                    Object value=row.get(field);
                    if(value!=null){
                        if(!(value instanceof Long l)||l<1)throw new IOException("Invalid historical mutation order");
                        prior=Math.max(prior,l);
                    }
                }
            }
        }
        if(prior==Long.MAX_VALUE)throw new IOException("Mutation order exhausted");
        long next=prior+1;write(counter,obj("version",1,"last",next));return next;
    }
    record ReplicationStep(long order,ReplicaTransaction.Transaction transaction,RevisionManifest.Manifest target){}
    /** Derive a historical target from a journal, not from the current live contents. */
    ReplicationStep replicationStep(String id,ReplicaIdentity identity,RevisionManifest.Manifest base)throws IOException{
        synchronized(vault){
            requireHealthy();var row=read(journal(id));Object order=row.get("replica_order");
            if(!(order instanceof Long l)||l<1||!s(row,"state").equals("applied")||
               map(row.get("metadata")).containsKey("replica_operation"))
                throw new IOException("Journal lacks a locally ordered forward operation");
            var after=texts(row.get("after"));var entries=new TreeMap<>(base.entries());
            for(var e:after.entrySet()){
                var revision=ReplicaTransaction.revision(e.getValue());
                if(revision==null)entries.remove(e.getKey());else entries.put(e.getKey(),revision);
            }
            var target=new RevisionManifest.Manifest(identity.vaultId(),true,entries);
            var tx=ReplicaTransaction.fromJournal(identity,base,target,id,row);
            return new ReplicationStep(l,tx,target);
        }
    }
    long replicationOrder(String id)throws IOException{
        synchronized(vault){
            requireHealthy();var row=read(journal(id));Object value=row.get("replica_order");
            if(!(value instanceof Long l)||l<1||!s(row,"state").equals("applied"))throw new IOException("Journal has no ordered forward operation");
            return l;
        }
    }
    record OrderedOperation(long order,String journal,boolean undo){}
    private Map<String,Object> historicalRecord(String id,ReplicaIdentity identity,boolean undo)throws IOException{
        var row=read(journal(id));String state=s(row,"state");
        if(n(row,"version",0)!=2||!id.equals(s(row,"id"))||!Set.of("applied","undone").contains(state))
            throw new IOException("Journal not committed");
        if(!undo){
            if(map(row.get("metadata")).containsKey("replica_operation"))throw new IOException("Received operation is not a new local commit");
            var forward=copy(row);forward.put("state","applied");return forward;
        }
        if(!state.equals("undone"))throw new IOException("Undo not committed");
        var before=texts(row.get("after"));var after=texts(row.get("before"));
        String undoId=UUID.nameUUIDFromBytes(("replica-undo:"+identity.replicaId()+":"+id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return obj("version",2,"id",undoId,"state","applied","before",before,"after",after,"read_set",fingerprints(before));
    }
    long historicalOrder(String id,boolean undo)throws IOException{
        synchronized(vault){
            requireHealthy();var row=read(journal(id));Object order=row.get(undo?"replica_undo_order":"replica_order");
            if(!(order instanceof Long l)||l<1)throw new IOException("Journal operation has no durable order");
            return l;
        }
    }
    ReplicationStep historicalStep(String id,boolean undo,ReplicaIdentity identity,RevisionManifest.Manifest base)throws IOException{
        synchronized(vault){
            requireHealthy();var row=historicalRecord(id,identity,undo);
            var entries=new TreeMap<>(base.entries());
            for(var e:texts(row.get("after")).entrySet()){
                var rev=ReplicaTransaction.revision(e.getValue());
                if(rev==null)entries.remove(e.getKey());else entries.put(e.getKey(),rev);
            }
            var target=new RevisionManifest.Manifest(identity.vaultId(),true,entries);
            var tx=ReplicaTransaction.fromJournal(identity,base,target,s(row,"id"),row);
            return new ReplicationStep(historicalOrder(id,undo),tx,target);
        }
    }
    Map<String,String> historicalAfter(String id,boolean undo,ReplicaIdentity identity,
            RevisionManifest.Manifest base,RevisionManifest.Manifest target,ReplicaTransaction.Transaction expected)throws IOException{
        synchronized(vault){
            requireHealthy();var row=historicalRecord(id,identity,undo);
            if(!ReplicaTransaction.fromJournal(identity,base,target,s(row,"id"),row).equals(expected))
                throw new IOException("Historical journal descriptor changed");
            return texts(row.get("after"));
        }
    }
    /** Bounds apply only to replication inventory; never discard journal history to fit. */
    static final int MAX_REPLICATION_MARKS=RevisionManifest.MAX_ENTRIES;
    static final int MAX_REPLICATION_JOURNAL_BYTES=64*1024*1024;
    /** Durable journal-state inventory, used only by explicitly enabled local capture scans. */
    Map<String,Object> replicationMarks()throws IOException{
        return replicationMarks(MAX_REPLICATION_MARKS,MAX_REPLICATION_JOURNAL_BYTES);
    }
    /** A smaller bound may be supplied by a fixture or stricter caller, never a larger one. */
    Map<String,Object> replicationMarks(int maxMarks,int maxJournalBytes)throws IOException{
        if(maxMarks<1||maxMarks>MAX_REPLICATION_MARKS||maxJournalBytes<1||maxJournalBytes>MAX_REPLICATION_JOURNAL_BYTES)
            throw new IllegalArgumentException("Invalid replication inventory allowance");
        synchronized(vault){
            requireHealthy();var marks=new TreeMap<String,Object>();
            if(Files.isSymbolicLink(vault.meta)||Files.isSymbolicLink(directory))throw new IOException("Linked mutation journal directory");
            if(!Files.exists(directory,LinkOption.NOFOLLOW_LINKS))return marks;
            if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid mutation journal directory");
            // Do not materialize or sort an unbounded directory listing before enforcing the limit.
            try(var entries=Files.newDirectoryStream(directory,"*.json")){
                for(Path p:entries){
                    if(marks.size()>=maxMarks)throw new IOException("Journal inventory exceeds limit");
                    String name=p.getFileName().toString(),id=name.substring(0,name.length()-5);
                    if(id.length()>128||!ReplicaTransaction.journalId(id)||
                        !Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>maxJournalBytes)
                        throw new IOException("Invalid or oversized mutation journal");
                    Map<String,Object> row;
                    // Enforce the byte bound during reading too, not just against a size observed earlier.
                    try(var input=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){
                        byte[] bytes=input.readNBytes(maxJournalBytes+1);
                        if(bytes.length>maxJournalBytes)throw new IOException("Oversized mutation journal");
                        String json=java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
                        row=map(parse(json));
                    }catch(IllegalArgumentException ex){throw new IOException("Invalid mutation journal",ex);}
                    String state=s(row,"state");
                    if(!Set.of("applied","undone","rolled_back").contains(state)||
                        row.containsKey("id")&&!id.equals(s(row,"id")))
                        throw new IOException("Unresolved or unsupported mutation journal");
                    marks.put(id,state);
                }
            }catch(DirectoryIteratorException ex){throw new IOException("Cannot enumerate mutation journals",ex);}
            return marks;
        }
    }
    /** Undo is a separate operation, not reuse of the original forward operation ID. */
    ReplicaTransaction.Transaction replicationUndo(String id,ReplicaIdentity identity,
            RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            requireHealthy();var original=read(journal(id));
            if(n(original,"version",0)!=2||!s(original,"id").equals(id)||!s(original,"state").equals("undone"))
                throw new IOException("Expected completed v2 undo");
            var before=texts(original.get("after"));var after=texts(original.get("before"));
            // Undo validates its participants, catalog and live backlinks, not the original forward read hashes.
            String undoId=UUID.nameUUIDFromBytes(("replica-undo:"+identity.replicaId()+":"+id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            var synthetic=obj("version",2,"id",undoId,"state","applied","before",before,"after",after,"read_set",fingerprints(before));
            return ReplicaTransaction.fromJournal(identity,base,target,undoId,synthetic);
        }
    }
    /** Export only an applied journal, never operational metadata or raw note text. */
    ReplicaTransaction.Transaction replicationTransaction(String id,ReplicaIdentity identity,
            RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            requireHealthy();Path file=journal(id);
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Missing mutation journal");
            return ReplicaTransaction.fromJournal(identity,base,target,id,read(file));
        }
    }
    /** Materialize original applied journal revisions, not later edits to the active note. */
    Map<String,String> replicationAfter(String id,ReplicaIdentity identity,RevisionManifest.Manifest base,
            RevisionManifest.Manifest target,ReplicaTransaction.Transaction expected)throws IOException{
        synchronized(vault){
            requireHealthy();var row=read(journal(id));
            if(!ReplicaTransaction.fromJournal(identity,base,target,id,row).equals(expected))throw new IOException("Journal transaction changed");
            return texts(row.get("after"));
        }
    }
    /** Authenticate local receiving journal identity before treating it as a replication receipt. */
    String replicationReceipt(String id,Map<String,Object> metadata)throws IOException{
        synchronized(vault){
            requireHealthy();Path file=journal(id);
            if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return "missing";
            var row=read(file);
            if(!id.equals(s(row,"id"))||!Objects.equals(row.get("metadata"),copy(metadata)))throw new IOException("Replication journal identity mismatch");
            return s(row,"state");
        }
    }
    String state(String id)throws IOException{
        synchronized(vault){
            requireHealthy();Path file=journal(id);
            return Files.isRegularFile(file)?s(read(file),"state"):"missing";
        }
    }
    String undo(String id)throws IOException{return undo(id,NONE);}
    String undo(String id,Fault fault)throws IOException{
        synchronized(vault){
            requireHealthy();Path file=journal(id);var record=read(file);
            if(s(record,"state").equals("undone"))return "Undid "+s(record,"action");
            if(!s(record,"state").equals("applied"))throw new IOException("Mutation is not applied");
            var before=texts(record.get("before"));var after=texts(record.get("after"));
            validateShape(after,before);verify(after);protectCatalog(after,before);validateLinks(after,before,false,true);
            flushEvent(record);record.put("replica_undo_order",nextReplicationOrder());record.put("state","undo_prepared");write(file,record);
            transition(file,record,after,before,"undone","applied",fault);
            return "Undid "+s(record,"action");
        }
    }
    String undoLatestAnt()throws IOException{
        synchronized(vault){
            requireHealthy();
            for(Path file:journals()){
                var record=read(file);
                if(!s(record,"state").equals("applied"))continue;
                // Legacy journals contain ant; general transactions need an explicit ID.
                if(!record.containsKey("ant"))continue;
                String name=file.getFileName().toString();
                return undo(name.substring(0,name.length()-5));
            }
            return "No remodel to undo";
        }
    }
}
