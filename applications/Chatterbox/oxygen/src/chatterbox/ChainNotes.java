package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static chatterbox.Json.*;

/** Local, resumable conversion of terminal Wander checkpoints to ordinary vault notes. */
final class ChainNotes implements AutoCloseable {
    private final Vault vault;
    private final DiagnosticLog log;
    private final Set<String> processed=new HashSet<>(); // Owned by the single archive worker.
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"chatter-chain-notes");t.setDaemon(true);return t;});
    private static final int BATCH=12;
    volatile String status="Chain notes: starting";
    volatile int created;
    ChainNotes(Vault vault,DiagnosticLog log){this.vault=vault;this.log=log;}
    void start(){worker.scheduleWithFixedDelay(this::scanSafely,0,3,TimeUnit.SECONDS);}
    private void scanSafely(){try{scan();}catch(Exception ex){status="Chain notes: archive/index failed; will retry";log.exception("chain archive",ex);}}
    private static boolean validId(String id){try{return UUID.fromString(id).toString().equals(id);}catch(IllegalArgumentException ex){return false;}}
    static boolean terminal(Map<String,Object> j){return Set.of("done","rejected").contains(s(j,"phase"))&&!s(j,"mode").equals("test-fixture")&&!s(j,"mode").equals("mock");}
    static String oneLine(String text){return text.replaceAll("\\s+"," ").strip();}
    static String destination(Map<String,Object> j){
        var c=j.get("candidate") instanceof Map<?,?>?map(j.get("candidate")):obj();
        String title=oneLine(s(c,"title","Exploration")).replaceAll("[^\\p{L}\\p{N} _-]"," ").replaceAll("\\s+"," ").strip();
        if(title.isBlank())title="Exploration";if(title.length()>48)title=title.substring(0,48).strip();
        return "Wander Chains/"+title+" - "+s(j,"id")+".md";
    }
    private String link(String dest,String source){if(source.isBlank())return "Unknown source";try{if(Files.isRegularFile(vault.path(source)))return Vault.markdownLink(dest,source,source);}catch(Exception ignored){}return oneLine(source);}
    private static void quote(StringBuilder out,String excerpt){if(excerpt.isBlank())return;out.append('\n');for(String line:excerpt.strip().split("\\R",-1))out.append("> ").append(line).append('\n');out.append('\n');}
    private static void detail(StringBuilder out,String label,String value){if(!value.isBlank())out.append("- ").append(label).append(": ").append(oneLine(value)).append('\n');}
    String markdown(Map<String,Object> j,String dest){
        var c=j.get("candidate") instanceof Map<?,?>?map(j.get("candidate")):obj();
        StringBuilder out=new StringBuilder("# Exploration: "+oneLine(s(c,"title","Untitled discovery"))+"\n\n");
        boolean accepted=s(j,"phase").equals("done");
        out.append(accepted?"Completed exploration.\n\n":"Exploration completed; its proposed question was rejected as repetitive.\n\n");
        String discovery=s(j,"discovery_path","Discoveries/"+s(j,"id")+".md");
        if(accepted&&Files.isRegularFile(vault.root.resolve(discovery)))out.append("Discovery: ").append(link(dest,discovery)).append("\n\n");
        if(!s(c,"note").isBlank())out.append("## Insight\n\n").append(s(c,"note").strip()).append("\n\n");
        if(!s(c,"question").isBlank())out.append("## Proposed question\n\n").append(s(c,"question").strip()).append("\n\n");
        out.append("## Exploration path\n\n");
        List<Object> history=j.get("history") instanceof List<?>?list(j.get("history")):List.of();
        String last="",lastExcerpt="";int step=0;
        for(Object item:history){if(!(item instanceof Map<?,?>))continue;var h=map(item);String source=s(h,"note"),action=s(h,"action"),target=s(h,"target");
            out.append("### ").append(++step).append(". ").append(link(dest,source)).append("\n\n");
            switch(action){case "search"->detail(out,"Search",target);case "walk"->{if(!target.isBlank())out.append("- Follow link: ").append(link(dest,target)).append('\n');}case "finish"->out.append("- End exploration\n");default->detail(out,"Action",action);}
            detail(out,"Reason",s(h,"reason"));
            String selected=s(h,"selected");if(!selected.isBlank()&&!selected.equals(target))out.append("- Selected result: ").append(link(dest,selected)).append('\n');
            detail(out,"Selection reason",s(h,"selection_reason"));
            quote(out,s(h,"excerpt"));out.append('\n');last=source;lastExcerpt=s(h,"excerpt");
        }
        String current=s(j,"current"),finalExcerpt=s(j,"final_excerpt");
        if(!current.isBlank()&&(!current.equals(last)||(!finalExcerpt.isBlank()&&!finalExcerpt.equals(lastExcerpt)))){out.append("### Final source: ").append(link(dest,current)).append("\n\n");quote(out,finalExcerpt);}
        return out.toString();
    }
    // A failed index publication leaves the notes in place; the next scan retries indexing.
    synchronized void scan()throws IOException{
        Path jobs=vault.meta.resolve("jobs");if(!Files.isDirectory(jobs)){status="Chain notes: up to date";return;}
        var ids=new ArrayList<String>();var paths=new ArrayList<String>();int newNotes=0;
        try(var files=Files.list(jobs)){
            var it=files.iterator();while(it.hasNext()&&paths.size()<BATCH&&!Thread.currentThread().isInterrupted()){
                Path dir=it.next();String id=dir.getFileName().toString();if(!validId(id)||processed.contains(id)||!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))continue;
                Path file=dir.resolve("checkpoint.json");if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))continue;
                try{var j=Json.read(file);if(!id.equals(s(j,"id")))continue;if(!terminal(j)){if(Set.of("done","rejected").contains(s(j,"phase")))processed.add(id);continue;}
                    String dest=destination(j);synchronized(vault){if(!Files.exists(vault.path(dest))){vault.createUnindexed(dest,markdown(j,dest));newNotes++;}}
                    ids.add(id);paths.add(dest);
                }catch(IOException|RuntimeException ex){log.exception("chain checkpoint",ex);}
            }
        }
        if(!paths.isEmpty()){status="Chain notes: indexing "+paths.size();vault.reindexChanged(paths);processed.addAll(ids);created+=newNotes;log.write("chain_notes_indexed","count",paths.size(),"created",newNotes);}
        status="Chain notes: "+RouterReply.formatCount(created)+" created this session";
    }
    @Override public void close(){Shutdown.drain(worker,30,"chain archive");}
}
