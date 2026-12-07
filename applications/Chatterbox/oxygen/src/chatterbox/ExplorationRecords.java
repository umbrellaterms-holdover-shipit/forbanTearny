package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static chatterbox.Json.*;

/** Deterministic activity records. Markdown is committed before batched index publication. */
final class ExplorationRecords implements AutoCloseable {
    static final String JOURNALS="Journals",SESSIONS="Listening sessions";
    static final Duration ACTIVITY_GAP=Duration.ofMinutes(30);
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT);
    private static final DateTimeFormatter STAMP=DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss",Locale.ROOT);
    private final Vault vault;
    private final Path inbox;
    private final Clock clock;
    private final Consumer<Exception> error;
    private final ScheduledExecutorService writer=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"chatter-exploration-records");t.setDaemon(true);return t;});
    private final LinkedHashSet<String> dirty=new LinkedHashSet<>();
    private Instant lastActivity;
    private LocalDate activityDate;
    private volatile boolean closed;
    private long sequence;
    record OpenDocument(String tab,String path){}
    static final class Session {
        final String id,field,path;
        private final Set<String> encountered=ConcurrentHashMap.newKeySet();
        Session(String id,String field,String path){this.id=id;this.field=field;this.path=path;}
    }
    ExplorationRecords(Vault vault,Clock clock,Consumer<Exception> error){
        this.vault=vault;this.clock=clock;this.error=error;inbox=vault.meta.resolve("exploration-pending");
        writer.execute(this::replay);
        writer.scheduleWithFixedDelay(()->{replay();publish();},2,2,TimeUnit.SECONDS);
    }
    static String journal(LocalDate day){return JOURNALS+"/"+day+".md";}
    String today(){return journal(LocalDate.now(clock));}
    private boolean submit(Runnable task){
        if(closed)return false;
        try{writer.execute(task);return true;}catch(RejectedExecutionException ex){return false;}
    }
    private void report(Exception ex){try{error.accept(ex);}catch(RuntimeException ignored){}}
    /**
     * Small atomic write-ahead records make a visit durable even while the
     * vault's index lock is held. Process them on the single writer immediately.
     */
    private synchronized boolean enqueue(Map<String,Object> event){
        if(closed)return false;
        try{
            String id=UUID.randomUUID().toString();
            Path file=inbox.resolve(String.format(Locale.ROOT,"%019d-%012d-%s.json",System.currentTimeMillis(),++sequence,id));
            event.put("event",id);
            Json.write(file,event);
            submit(()->process(file));
            return true;
        }catch(IOException|RuntimeException ex){report(ex);return false;}
    }
    private void replay(){
        if(!Files.isDirectory(inbox))return;
        try(var files=Files.list(inbox)){
            for(Path file:files.filter(p->p.getFileName().toString().endsWith(".json")).sorted().toList())process(file);
        }catch(IOException|RuntimeException ex){report(ex);}
    }
    private void process(Path file){
        if(!Files.isRegularFile(file))return;
        try{
            var event=Json.read(file);
            switch(s(event,"kind")){
                case "visit" -> appendVisit(s(event,"target"),Instant.parse(s(event,"at")),s(event,"event"));
                case "begin" -> createSession(s(event,"path"));
                case "encounter" -> appendEncounter(s(event,"path"),s(event,"target"));
                default -> throw new IOException("Unknown exploration event");
            }
            Files.deleteIfExists(file);
        }catch(IOException|RuntimeException ex){report(ex);}
    }
    /** The timestamp is captured at the actual human action, not at queue execution. */
    void visit(String path){enqueue(obj("kind","visit","target",path,"at",clock.instant().toString()));}
    private void appendVisit(String target,Instant at,String event)throws IOException{
        LocalDate day=at.atZone(clock.getZone()).toLocalDate();String path=journal(day);
        if(path.equals(target))return;
        synchronized(vault){
            if(!Files.isRegularFile(vault.path(target)))return;
            Path file=vault.path(path);boolean fresh=!Files.exists(file);
            String old=fresh?"# Exploration · "+day+"\n":vault.read(path);
            String marker="<!-- cb-visit:"+event+" -->";
            if(old.contains(marker)){dirty.add(path);return;}
            boolean newPeriod=fresh||lastActivity==null||!day.equals(activityDate)||Duration.between(lastActivity,at).compareTo(ACTIVITY_GAP)>=0||at.isBefore(lastActivity);
            String addition=(newPeriod?"\n## "+at.atZone(clock.getZone()).format(CLOCK)+"\n\n":"")+link(path,target).stripTrailing()+" "+marker+"\n";
            commit(path,old,addition);
            activityDate=day;lastActivity=at;
        }
    }
    Session begin(String field,String sessionId,String name){
        if(!UUID.fromString(sessionId).toString().equals(sessionId)||!UUID.fromString(field).toString().equals(field))throw new IllegalArgumentException("Invalid listening session identity");
        String safe=Objects.requireNonNullElse(name,"Listen").replaceAll("[^\\p{L}\\p{N} _-]","_").strip();
        if(safe.isBlank())safe="Listen";if(safe.length()>40)safe=safe.substring(0,40);
        String path=SESSIONS+"/"+clock.instant().atZone(clock.getZone()).format(STAMP)+" "+safe+" "+sessionId+".md";
        Session session=new Session(sessionId,field,path);
        enqueue(obj("kind","begin","path",path));
        return session;
    }
    /** Record the first qualifying spatial encounter, independently of audio playback. */
    void encounter(Session session,String target){
        if(session==null||target==null||target.isBlank()||target.equals(session.path)||!session.encountered.add(target))return;
        if(!enqueue(obj("kind","encounter","path",session.path,"target",target)))session.encountered.remove(target);
    }
    private void requireSessionPath(String path)throws IOException{
        if(!path.startsWith(SESSIONS+"/")||!path.endsWith(".md")||Path.of(path).getNameCount()!=2)throw new IOException("Invalid session record path");
        vault.path(path);
    }
    private void createSession(String path)throws IOException{
        requireSessionPath(path);
        synchronized(vault){if(!Files.exists(vault.path(path)))commit(path,"","");else dirty.add(path);}
    }
    private void appendEncounter(String path,String target)throws IOException{
        requireSessionPath(path);
        synchronized(vault){
            if(!Files.isRegularFile(vault.path(target)))return;
            String old=Files.exists(vault.path(path))?vault.read(path):"";
            String entry=link(path,target);
            if(!old.lines().anyMatch(line->line.equals(entry.stripTrailing())))commit(path,old,entry);
            else dirty.add(path);
        }
    }
    private String link(String from,String to){
        String label=MarkdownNote.displayName(to).replaceAll("[\\r\\n]+"," ");
        return "- "+Vault.markdownLink(from,to,label)+"\n";
    }
    /** Call under the vault lock; preserve all preceding human/agent content. */
    private void commit(String path,String old,String addition)throws IOException{
        String separator=!old.isEmpty()&&!old.endsWith("\n")&&!addition.isEmpty()?"\n":"";
        Json.atomic(vault.path(path),old+separator+addition);
        dirty.add(path);
    }
    private void publish(){
        if(dirty.isEmpty())return;
        try{vault.reindexChanged(List.copyOf(dirty));dirty.clear();}catch(IOException|RuntimeException ex){report(ex);}
    }
    /** Test/explicit flush barrier; no work is deferred to the next listening session. */
    void flush()throws Exception{
        if(!closed)writer.submit(()->{replay();publish();}).get(30,TimeUnit.SECONDS);
    }
    @Override public void close(){
        synchronized(this){
            if(!closed){
                closed=true;
                try{writer.submit(()->{replay();publish();});}
                catch(RejectedExecutionException ex){report(ex);}
                writer.shutdown();
            }
        }
        Shutdown.drain(writer,30,"exploration recorder");
    }
}
