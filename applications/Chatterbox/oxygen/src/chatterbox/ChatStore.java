package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static chatterbox.Json.*;

/** Structured chat state plus an append-only, indexed Markdown projection. */
final class ChatStore {
    record Context(String path,String text,EvidencePassage evidence){
        Context(String path,String text){this(path,text,null);}
        Context{
            if(evidence!=null&&(!evidence.path().equals(path)||!text.contains(evidence.text())))
                throw new IllegalArgumentException("Attachment evidence does not match supplied text");
        }
        Map<String,Object> json(){
            var row=obj("path",path,"text",text);
            if(evidence!=null)row.put("evidence",evidence.json());
            return row;
        }
    }
    record Message(String id,String role,String text,String state,String model,List<Context> context){}
    record Summary(String id,String title,String updated){public String toString(){return title+" · "+updated.substring(0,Math.min(10,updated.length()));}}
    private final Vault vault;
    private final Path dir;
    ChatStore(Vault vault){this.vault=vault;dir=vault.meta.resolve("chats");}
    static boolean valid(String id){try{return UUID.fromString(id).toString().equals(id);}catch(RuntimeException ex){return false;}}
    Path state(String id){
        if(!valid(id))throw new IllegalArgumentException("Invalid conversation identifier");
        Path file=dir.resolve(id+".json");
        for(Path p=file;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IllegalArgumentException("Linked chat storage excluded");
        return file;
    }
    static String note(String id){return "Chats/"+id+".md";}
    synchronized String create()throws IOException{return create(null,null);}
    synchronized String create(Boolean archive,Discussion focus)throws IOException{
        String id=UUID.randomUUID().toString();
        var data=obj("id",id,"title","New chat","updated",Instant.now().toString(),"messages",arr());
        if(archive!=null)data.put("archive_navigation",archive);
        if(focus!=null){
            vault.path(focus.path());data.put("discussion",obj("path",focus.path(),"selection",focus.selection(),"linked",focus.linked()));
            data.put("title","Discuss: "+MarkdownNote.displayName(focus.path()));
        }
        Json.write(state(id),data);return id;
    }
    synchronized boolean exists(String id){return valid(id)&&Files.isRegularFile(state(id));}
    private Map<String,Object> read(String id)throws IOException{return Json.read(state(id));}
    private void write(String id,Map<String,Object> data)throws IOException{
        data.put("updated",Instant.now().toString());Json.write(state(id),data);
    }
    synchronized List<Summary> listChats()throws IOException{
        if(!Files.isDirectory(dir))return List.of();
        var out=new ArrayList<Summary>();
        try(var files=Files.list(dir)){for(Path p:files.filter(x->x.getFileName().toString().endsWith(".json")).toList()){
            String id=p.getFileName().toString().replaceFirst("\\.json$","");
            if(!valid(id))continue;
            try{var data=read(id);out.add(new Summary(id,s(data,"title","Chat"),s(data,"updated")));}catch(IOException|RuntimeException ignored){}
        }}
        out.sort(Comparator.comparing(Summary::updated).reversed());return List.copyOf(out);
    }
    synchronized String title(String id)throws IOException{return s(read(id),"title","Chat");}
    record Discussion(String path,String selection,boolean linked){}
    synchronized Discussion discussion(String id)throws IOException{
        var data=read(id);if(!(data.get("discussion") instanceof Map<?,?>))return null;
        var focus=map(data.get("discussion"));String path=s(focus,"path");
        return path.isBlank()?null:new Discussion(path,s(focus,"selection"),!Boolean.FALSE.equals(focus.get("linked")));
    }
    synchronized void setDiscussion(String id,Discussion focus)throws IOException{
        vault.path(focus.path());var data=read(id);
        data.put("discussion",obj("path",focus.path(),"selection",focus.selection(),"linked",focus.linked()));
        if(messages(data).isEmpty())data.put("title","Discuss: "+MarkdownNote.displayName(focus.path()));
        write(id,data);
    }
    synchronized void configureContext(String id,Boolean archive,boolean changeDiscussion,Discussion focus)throws IOException{
        var data=read(id);
        if(archive!=null)data.put("archive_navigation",archive);
        if(changeDiscussion){
            if(focus==null)data.remove("discussion");
            else{
                vault.path(focus.path());
                data.put("discussion",obj("path",focus.path(),"selection",focus.selection(),"linked",focus.linked()));
                if(messages(data).isEmpty())data.put("title","Discuss: "+MarkdownNote.displayName(focus.path()));
            }
        }
        write(id,data);
    }
    private static List<Object> messages(Map<String,Object> data){return list(data.get("messages"));}
    private static List<Context> context(Map<String,Object> row){
        var result=new ArrayList<Context>();
        if(row.get("context") instanceof List<?> items)for(Object item:items){var m=map(item);result.add(new Context(s(m,"path"),s(m,"text"),m.get("evidence") instanceof Map<?,?>?EvidencePassage.fromJson(m.get("evidence")):null));}
        return List.copyOf(result);
    }
    synchronized List<Message> history(String id)throws IOException{
        return messages(read(id)).stream().map(Json::map).map(row->new Message(s(row,"id"),s(row,"role"),s(row,"text"),s(row,"state"),s(row,"model"),context(row))).toList();
    }
    /** Commit the user message before any network request can begin. */
    synchronized String begin(String id,String text,String model,List<Context> contexts)throws IOException{
        var data=read(id);var rows=messages(data);
        if(rows.stream().map(Json::map).anyMatch(r->s(r,"state").equals("pending")))throw new IOException("Conversation already generating");
        if(rows.isEmpty()&&!(data.get("discussion") instanceof Map<?,?>)){
            String title=text.strip().replaceAll("\\s+"," ");
            if(title.length()>72)title=title.substring(0,71)+"…";
            data.put("title",title);
        }
        String user=UUID.randomUUID().toString(),answer=UUID.randomUUID().toString();
        var attached=contexts.stream().map(Context::json).toList();
        rows.add(obj("id",user,"role","user","text",text,"state","complete","model",model,"context",attached));
        rows.add(obj("id",answer,"role","assistant","text","","state","pending","model",model,"context",arr()));
        write(id,data);
        return answer;
    }
    synchronized List<String> navigationHistory(String id)throws IOException{
        var result=new ArrayList<String>();
        for(Object raw:messages(read(id))){
            var row=map(raw);
            if(!(row.get("navigation") instanceof List<?> entries)||entries.isEmpty())continue;
            result.add("Message: "+s(row,"text"));
            for(Object entry:entries)result.add(s(map(entry),"description"));
        }
        return List.copyOf(result);
    }
    synchronized boolean archiveEnabled(String id)throws IOException{
        var data=read(id);return data.get("archive_navigation") instanceof Boolean value?value:data.get("discussion") instanceof Map<?,?>;
    }
    synchronized void setArchiveEnabled(String id,boolean value)throws IOException{
        var data=read(id);data.put("archive_navigation",value);write(id,data);
    }
    /** Save actual retrieved evidence before the next model request. */
    synchronized void recordNavigation(String id,String answer,String description,List<Context> additions)throws IOException{
        var data=read(id);var rows=messages(data);Map<String,Object> user=null;
        for(int i=1;i<rows.size();i++)if(s(map(rows.get(i)),"id").equals(answer)){user=map(rows.get(i-1));break;}
        if(user==null||!s(user,"role").equals("user")||b(user,"projected"))throw new IOException("Discussion evidence cannot be added to a projected turn");
        var existing=new LinkedHashSet<>(context(user));existing.addAll(additions);
        user.put("context",existing.stream().map(Context::json).toList());
        if(!(user.get("navigation") instanceof List<?>))user.put("navigation",arr());
        list(user.get("navigation")).add(obj("description",description,"sources",additions.stream().map(Context::path).distinct().toList()));
        write(id,data);
    }
    private Map<String,Object> find(Map<String,Object> data,String turn)throws IOException{
        for(Object item:messages(data)){var row=map(item);if(s(row,"id").equals(turn))return row;}
        throw new IOException("Chat message no longer exists");
    }
    synchronized void checkpoint(String id,String turn,String text)throws IOException{
        var data=read(id);var row=find(data,turn);
        if(!s(row,"state").equals("pending"))return;
        row.put("text",text);write(id,data);
    }
    synchronized void finish(String id,String turn,String text,String state)throws IOException{
        if(!Set.of("complete","stopped","failed","interrupted","length").contains(state))throw new IllegalArgumentException("Invalid chat outcome");
        var data=read(id);var row=find(data,turn);
        if(!s(row,"state").equals("pending"))return;
        row.put("text",text);row.put("state",state);write(id,data);project(id,data);
    }
    synchronized void syncTranscript(String id)throws IOException{project(id,read(id));}
    /** Called when a conversation is opened, never while its generation is active. */
    synchronized void recover(String id)throws IOException{
        var data=read(id);boolean changed=false;
        for(Object item:messages(data)){var row=map(item);if(s(row,"state").equals("pending")){row.put("state","interrupted");changed=true;}}
        if(changed)write(id,data);project(id,data);
    }
    private void project(String id,Map<String,Object> data)throws IOException{
        var ready=messages(data).stream().map(Json::map).filter(row->!s(row,"state").equals("pending")&&!b(row,"projected")).toList();
        if(ready.isEmpty())return;
        String path=note(id);
        synchronized(vault){
            Path file=vault.path(path);boolean existing=Files.exists(file);
            String old=existing?vault.read(path):"# "+s(data,"title","Chat")+"\n\nNative Chatterbox conversation.\n";
            var out=new StringBuilder(old);
            for(var row:ready){
                String marker="<!-- cb-chat:"+s(row,"id")+" -->";
                if(old.contains(marker))continue;
                out.append("\n\n").append(marker).append("\n## ").append(s(row,"role").equals("user")?"User":"Assistant").append("\n\n");
                String text=s(row,"text");
                // Reserve our internal markers, even when a user or model emits one.
                out.append(text.replace("<!-- cb-chat:","&lt;!-- cb-chat:")).append("\n");
                if(!s(row,"state").equals("complete"))out.append("\n_Generation ").append(s(row,"state")).append("._\n");
                List<Context> attachments=context(row);
                if(!attachments.isEmpty()){
                    out.append("\nContext supplied:\n");
                    var paths=new LinkedHashSet<String>();for(var c:attachments)paths.add(c.path());
                    for(String source:paths)out.append("- ").append(Vault.markdownLink(path,source,source)).append("\n");
                }
            }
            if(!existing)vault.create(path,out.toString());
            else if(!out.toString().equals(old))vault.save(path,out.toString(),old);
            for(var row:ready)row.put("projected",true);
            write(id,data);
        }
    }
}
