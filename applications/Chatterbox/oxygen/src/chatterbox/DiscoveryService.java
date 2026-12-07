package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.function.*;

/** A shared, derived read-only graph snapshot; does not alter the ants' graph or positions. */
final class DiscoveryService implements AutoCloseable {
    record Preview(String title,String excerpt,int incoming,int outgoing,boolean available){}
    private final Vault vault;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"chatter-discovery");t.setDaemon(true);return t;});
    private DiscoveryNeighborhood.Index index;

    private volatile boolean closed;
    DiscoveryService(Vault vault){this.vault=vault;}
    private void execute(Runnable task){if(!closed)try{worker.execute(task);}catch(RejectedExecutionException ignored){}}
    void neighborhood(String root,int depth,boolean force,Consumer<DiscoveryNeighborhood.Result> done,Consumer<Exception> failed){
        execute(()->{try{
            if(force)vault.reconcileIndex();
            index=vault.graphCache.neighborhood(vault);
            if(!closed)done.accept(index.around(root,depth,DiscoveryNeighborhood.DEFAULT_FANOUT,DiscoveryNeighborhood.MAX_NODES));
        }catch(Exception ex){if(!closed)failed.accept(ex);}});
    }
    void preview(String path,Consumer<Preview> done,Consumer<Exception> failed){
        execute(()->{try{
            if(path.isBlank()||!Files.isRegularFile(vault.path(path))){
                if(!closed)done.accept(new Preview("No linked discovery","This speaker has no available source note.",0,0,false));return;
            }
            String raw=vault.read(path);String title=MarkdownNote.headingTitle(raw,MarkdownNote.displayName(path));
            String excerpt=raw.length()>2400?raw.substring(0,2400):raw;
            var parsed=MarkdownNote.parse(excerpt,title);
            var prose=new StringBuilder();
            for(var block:parsed.blocks()){
                if(block.kind().equals("code")||block.kind().equals("heading"))continue;
                String line=ReadingSelection.visible(block).strip();
                if(!line.isBlank()){if(prose.length()!=0)prose.append("\n\n");prose.append(line);}
                if(prose.length()>=800)break;
            }
            String text=prose.toString();if(text.length()>800)text=text.substring(0,799)+"…";
            int incoming=index==null?0:index.in(path).size(),outgoing=index==null?0:index.out(path).size();
            if(!closed)done.accept(new Preview(title,text,incoming,outgoing,true));
        }catch(Exception ex){if(!closed)failed.accept(ex);}});
    }
    @Override public void close(){closed=true;worker.shutdownNow();Shutdown.drain(worker,5,"discovery service");}
}
