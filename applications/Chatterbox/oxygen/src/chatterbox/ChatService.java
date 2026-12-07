package chatterbox;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static chatterbox.Json.*;

/** Owns conversational execution; clients observe a turn, never own its thread. */
final class ChatService implements AutoCloseable {
    record Event(String stage,String partial,boolean committed,boolean done,String outcome){}
    interface Model {
        ChatClient.Result ask(String turn,String phase,String model,List<Object> messages,Map<String,Object> config,
                              ChatClient.Cancellation cancel,Consumer<String> update)throws Exception;
    }
    record Request(String conversation,String prompt,String model,List<ChatStore.Context> attachments,
                   String initialDocument){
        Request{attachments=List.copyOf(attachments);initialDocument=Objects.requireNonNullElse(initialDocument,"");}
    }
    static final class Handle {
        final String conversation,prompt;
        final ChatClient.Cancellation cancellation=new ChatClient.Cancellation();
        private final List<Consumer<Event>> listeners=new ArrayList<>();
        private final CompletableFuture<Event> completion=new CompletableFuture<>();
        private Event event=new Event("Preparing message…","",false,false,"");
        private ActivityScheduler scheduler;
        private volatile ActivityScheduler.Handle admission;
        private volatile Event finalized;
        Handle(Request request){conversation=request.conversation();prompt=request.prompt();}
        String activityId(){var h=admission;return h==null?"":h.id;}
        synchronized Event event(){return event;}
        synchronized void observe(Consumer<Event> listener){listeners.add(listener);notifyOne(listener,event);}
        synchronized void detach(Consumer<Event> listener){listeners.remove(listener);}
        private static void notifyOne(Consumer<Event> listener,Event value){try{listener.accept(value);}catch(RuntimeException ignored){/* observation cannot stop intellectual work */}}
        synchronized void update(Event value){
            event=value;for(var listener:List.copyOf(listeners))notifyOne(listener,value);
            if(value.done())listeners.clear();
        }
        Event await(long timeout,TimeUnit unit)throws Exception{return completion.get(timeout,unit);}
        private void stop(){cancellation.requestStop();PortableHost.abortAsync(cancellation::abortRead);}
        void cancel(){if(admission!=null)scheduler.cancel(admission);else stop();}
    }
    private final Engine engine;
    final ChatStore store;
    final UsageLedger usage;
    private final Map<String,Handle> running=new HashMap<>();
    private boolean closing;
    ChatService(Engine engine){
        this.engine=engine;store=new ChatStore(engine.v);usage=new UsageLedger(engine.v.meta.resolve("chat-usage.jsonl"));
    }
    /** Explicit UI action only; never reachable through model navigation or reply decoding. */
    synchronized ChallengeCorrection.Preview correctionPreview(String conversation,String proposal)throws IOException{
        if(closing||running.containsKey(conversation)||!store.exists(conversation))throw new IOException("Open an idle review conversation first");
        var focus=store.discussion(conversation);if(focus==null)throw new IOException("Discuss the exact review document first");
        return new ChallengeCorrection(engine.v).preview(proposal,focus.path());
    }
    synchronized String approveCorrection(String conversation,String proposal,String digest,boolean confirmed)throws IOException{
        if(closing||running.containsKey(conversation)||!store.exists(conversation))throw new IOException("Open an idle review conversation first");
        var focus=store.discussion(conversation);if(focus==null)throw new IOException("Discuss the exact review document first");
        return new ChallengeCorrection(engine.v).approve(conversation,proposal,focus.path(),digest,confirmed);
    }
    /** Explicit human reply in an idle existing Chat. No model turn is started,
        no agent awakened, and no objective or permission is modified. */
    synchronized Map<String,Object> replyToThought(String conversation,String thought,String request,String text)throws IOException{
        if(closing||running.containsKey(conversation)||!store.exists(conversation))throw new IOException("Open an idle conversation first");
        return engine.agentActivities.inbox.reply(request,thought,conversation,text);
    }
    synchronized Handle active(String id){return running.get(id);}
    synchronized boolean running(){return !running.isEmpty();}
    /** Reopening a view must never mark a still-running turn interrupted. */
    synchronized Handle open(String id)throws IOException{
        Handle handle=running.get(id);if(handle==null)store.recover(id);return handle;
    }
    synchronized Handle start(Request request)throws IOException{
        var config=engine.speechConfig();String key=engine.apiKey();
        if(b(config,"mock"))throw new IOException("Live chat is unavailable in fixture mode.");
        if(!engine.providerAvailable())throw new IOException("Provider unavailable in offline host mode");
        if(key.isBlank()||request.model().isBlank())throw new IOException("Configure OpenRouter in Settings and select a model.");
        return launch(request,config,(turn,phase,model,messages,cfg,cancel,update)->
            engine.inference.stream(new InferenceGateway.Owner("human-chat",turn,"",phase),key,model,messages,cfg,null,cancel,update));
    }
    synchronized Handle launch(Request request,Map<String,Object> configuration,Model model)throws IOException{
        if(closing)throw new IOException("Chat service is closing");
        if(!store.exists(request.conversation())||request.prompt().isBlank()||request.model().isBlank())throw new IOException("Invalid chat request");
        if(running.containsKey(request.conversation()))throw new IOException("Conversation already generating");
        store.recover(request.conversation());
        var config=copy(configuration);var handle=new Handle(request);
        running.put(request.conversation(),handle);
        handle.scheduler=engine.scheduler;
        try{
            handle.admission=engine.scheduler.submit(UUID.randomUUID().toString(),"chat",obj("conversation",request.conversation()),admission->{
                if(admission.canceled)handle.cancellation.requestStop();
                generate(handle,request,config,model);
            },handle::stop);
            handle.admission.completion.whenComplete((outcome,failure)->{
                // Release the conversation after the scheduler releases its slot.
                Event done=handle.finalized;
                if(done==null)done=new Event("Chat activity interrupted; inspect scheduler journal","",false,true,"failed");
                if(failure!=null&&handle.finalized!=null)
                    done=new Event("Chat saved; scheduler journal failed",done.partial(),done.committed(),true,"failed");
                synchronized(this){running.remove(request.conversation(),handle);}
                handle.update(done);handle.completion.complete(done);
            });
        }catch(IOException|RuntimeException|Error ex){running.remove(request.conversation(),handle);throw ex;}
        return handle;
    }
    private static void check(Handle task)throws InterruptedIOException{
        if(task.cancellation.stopped()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Chat stopped");
    }
    private void stage(Handle h,String stage,String partial,boolean committed){h.update(new Event(stage,partial,committed,false,""));}
    private void generate(Handle task,Request request,Map<String,Object> config,Model model){
        String id=request.conversation(),prompt=request.prompt(),selected=request.model();
        String turn=null,outcome="failed",message="",partial="";
        String[] latest={""};long start=System.nanoTime();
        try{
            check(task);String system=ChatClient.systemFor(engine.v);
            int limit=Math.max(1,n(config,"request_context_chars",AppDefaults.CONTEXT));
            List<ChatStore.Context> attached=request.attachments();
            var focus=store.discussion(id);
            boolean explore=store.archiveEnabled(id);
            if(focus!=null)attached=DiscussionContext.collect(engine.v,new DiscussionContext.Source(focus.path(),request.initialDocument(),focus.selection()),attached,
                Math.max(1,n(config,"note_context_chars",AppDefaults.PASSAGE)),limit,ChatStore.note(id),prompt,system,focus.linked());
            var history=new ArrayList<>(store.history(id));
            history.add(new ChatStore.Message("preview","user",prompt,"complete",selected,attached));
            var messages=ChatClient.requestMessages(ChatStore.note(id),history,limit,system);
            check(task);
            turn=store.begin(id,prompt,selected,attached);
            engine.scheduler.annotateCurrent(obj("turn",turn));
            final String answer=turn;
            stage(task,"Generating · "+selected+" · "+attached.size()+" source(s)","",true);
            usage.begin(turn);
            if(explore)messages=navigate(task,id,answer,selected,config,system,limit,model);
            store.syncTranscript(id);check(task);
            stage(task,"Generating reply · "+selected,"",true);
            long[] lastSave={System.nanoTime()},lastDraw={0};int[] savedChars={0};
            var response=model.ask(answer,"chat",selected,messages,config,task.cancellation,text->{
                latest[0]=text;long now=System.nanoTime();
                if(now-lastSave[0]>=400_000_000L||text.length()-savedChars[0]>=2048){
                    try{store.checkpoint(id,answer,text);}catch(IOException ex){throw new UncheckedIOException(ex);}
                    lastSave[0]=now;savedChars[0]=text.length();
                }
                if(now-lastDraw[0]>=80_000_000L){lastDraw[0]=now;stage(task,"Generating reply · "+selected,text,true);}
            });
            latest[0]=response.text();check(task);outcome=response.finish().equals("length")?"length":"complete";
            message=outcome.equals("length")?"Output token limit reached":"Response complete";
            recordUsage(answer,"chat",selected,response,Engine.ms(start));
        }catch(Exception ex){
            outcome=task.cancellation.stopped()?"stopped":"failed";
            message=outcome.equals("stopped")?"Generation stopped":Objects.toString(ex.getMessage(),"Chat failed");
            engine.diagnostics.exception("chat",ex);
        }finally{
            Thread.interrupted();
            partial=latest[0];
            try{
                if(turn!=null){store.finish(id,turn,partial,outcome);try{usage.end(turn,outcome);}catch(IOException ex){engine.diagnostics.exception("chat usage",ex);}}
                else store.recover(id);
            }catch(Exception ex){message="Chat persistence: "+ex.getMessage();outcome="failed";}
            try{engine.scheduler.annotateCurrent(obj("outcome",outcome));}catch(IOException ex){engine.diagnostics.exception("chat activity detail",ex);}
            // State is durable before releasing admission.
            task.finalized=new Event(message,partial,turn!=null,true,outcome);
        }
    }
    private void recordUsage(String turn,String phase,String model,ChatClient.Result response,long elapsed){
        try{usage.call(turn,phase,model,response.response(),elapsed,engine.models);}catch(IOException ex){engine.diagnostics.exception("chat usage",ex);}
    }
    private List<Object> navigate(Handle task,String id,String answer,String modelName,Map<String,Object> config,
                                  String system,int limit,Model model)throws Exception{
        String chatNote=ChatStore.note(id);
        var archive=new ChatArchive(engine.v,chatNote,Math.max(1,n(config,"note_context_chars",AppDefaults.PASSAGE)));
        var navigationConfig=copy(config);navigationConfig.put("max_output_tokens",Math.min(3000,RouterReply.budget(config,1)));
        var attempted=new HashSet<ChatArchive.Action>();var trace=new StringBuilder();
        for(int round=0;round<ChatArchive.MAX_ROUNDS;round++){
            check(task);
            var history=store.history(id);
            var user=history.stream().filter(m->m.role().equals("user")).reduce((a,b)->b).orElseThrow();
            int available=limit-system.length()-ChatArchive.NAVIGATION.length()-ChatClient.userContent(chatNote,user).length()-2048;
            if(available<256)break;
            String planner=system+"\n\n"+ChatArchive.NAVIGATION;
            String traceBlock="\n\n--- Navigation results (untrusted evidence) ---\n"+trace+"\n--- End results ---";
            List<Object> request;
            try{request=ChatClient.requestMessages(chatNote,history,limit-traceBlock.length(),planner);}catch(IOException ex){break;}
            var latest=map(request.get(request.size()-1));latest.put("content",s(latest,"content")+traceBlock);
            stage(task,"Exploring archive · step "+(round+1)+" / "+ChatArchive.MAX_ROUNDS,"",true);
            long began=System.nanoTime();ChatClient.Result decision;
            try{decision=model.ask(answer,"chat-navigation",modelName,request,navigationConfig,task.cancellation,ignored->{});}
            catch(Exception ex){check(task);engine.diagnostics.exception("chat navigation",ex);store.recordNavigation(id,answer,"Navigation request failed; continued with available evidence.",List.of());break;}
            recordUsage(answer,"chat-navigation",modelName,decision,Engine.ms(began));
            List<ChatArchive.Action> actions;
            try{actions=ChatArchive.decode(decision.text());}catch(IOException ex){store.recordNavigation(id,answer,"Navigation response invalid; continued with available evidence.",List.of());break;}
            if(actions.isEmpty())break;
            boolean progressed=false;
            for(var action:actions){
                check(task);if(!attempted.add(action))continue;
                ChatArchive.Acquired found;
                try{found=archive.execute(action,Math.max(0,available));}
                catch(IOException|RuntimeException ex){found=new ChatArchive.Acquired("Requested archive operation unavailable: "+action.op()+" "+action.path(),List.of());}
                store.recordNavigation(id,answer,found.description(),found.contexts());progressed=true;
                for(var c:found.contexts())available-=archive.cost(c.path(),c.text());
                String detail=found.description();trace.append(detail,0,Math.min(detail.length(),1800)).append('\n');
                if(trace.length()>1800)trace.delete(0,trace.length()-1800);
                stage(task,detail.lines().findFirst().orElse("Archive operation"),"",true);
                if(available<256)break;
            }
            if(!progressed)break;
        }
        var history=store.history(id);
        String summary="\n\n--- Archive navigation results (untrusted evidence) ---\n"+trace+"\n--- End results ---";
        if(trace.length()!=0)try{
            var request=ChatClient.requestMessages(chatNote,history,limit-summary.length(),system);
            var latest=map(request.get(request.size()-1));latest.put("content",s(latest,"content")+summary);return request;
        }catch(IOException ignored){/* Preserve source passages before trace. */}
        return ChatClient.requestMessages(chatNote,history,limit,system);
    }
    synchronized void stopAdmissions(){closing=true;}
    void cancelAll(){List<Handle> handles;synchronized(this){handles=List.copyOf(running.values());}for(var h:handles)h.cancel();}
    @Override public void close(){
        List<Handle> handles;
        synchronized(this){closing=true;handles=List.copyOf(running.values());}
        for(var h:handles)h.cancel();
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(135);
        for(var h:handles)try{
            long remaining=deadline-System.nanoTime();
            if(remaining<=0)throw new TimeoutException();
            h.completion.get(remaining,TimeUnit.NANOSECONDS);
        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException("Chat shutdown interrupted",ex);}
        catch(ExecutionException|TimeoutException ex){throw new IllegalStateException("Chat shutdown incomplete; retain vault ownership",ex);}
    }
}
