package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import static chatterbox.Json.*;

/** Exact revision-bound document loading. No local vault access. */
final class RemoteNote {
    static final int PAGE=65536,MAX_EDIT_CHARS=1_000_000;
    record Passage(String path,String revision,int start,int end,int total,String text){}
    record Document(String path,String revision,String text,int total,boolean complete){
        boolean editable(){return complete&&!path.toLowerCase(Locale.ROOT).startsWith("chats/");}
    }
    static String hash(String text){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }
    static Passage passage(OxygenClient client,String path,int offset)throws IOException,InterruptedException{
        var row=map(client.get("/v1/note",Map.of("path",path,"offset",offset,"limit",PAGE)).get("evidence"));
        String revision=s(row,"revision"),text=s(row,"text");int start=n(row,"start",-1),end=n(row,"end",-1),total=n(row,"total",-1);
        if(!path.equals(s(row,"path"))||!revision.matches("[0-9a-f]{64}")||start!=offset||end<start||end>total||
            end-start!=text.length()||text.length()>PAGE||end==start&&end<total)throw new IOException("Invalid note passage");
        return new Passage(path,revision,start,end,total,text);
    }
    static Document load(OxygenClient client,String path)throws IOException,InterruptedException{
        var first=passage(client,path,0);
        if(first.total()>MAX_EDIT_CHARS)return new Document(path,first.revision(),first.text(),first.total(),false);
        var text=new StringBuilder(first.total());text.append(first.text());int offset=first.end();
        while(offset<first.total()){
            var part=passage(client,path,offset);
            if(!part.revision().equals(first.revision())||part.total()!=first.total())throw new IOException("Note changed while loading; reload before editing");
            text.append(part.text());offset=part.end();
        }
        String full=text.toString();
        if(!hash(full).equals(first.revision()))throw new IOException("Note content does not match revision");
        return new Document(path,first.revision(),full,first.total(),true);
    }
    static Document create(String path){
        if(path.isBlank()||!path.toLowerCase(Locale.ROOT).endsWith(".md")||path.startsWith("/")||path.contains("\\")||
            Arrays.stream(path.split("/",-1)).anyMatch(p->p.isBlank()||p.startsWith(".")||p.contains(":"))||
            path.toLowerCase(Locale.ROOT).startsWith("chats/")||path.toLowerCase(Locale.ROOT).startsWith("prompts/"))
            throw new IllegalArgumentException("Enter a relative Markdown path outside managed folders");
        return new Document(path,"missing","",0,true);
    }
    static OxygenClient.Command save(Document base,String text){
        if(!base.editable())throw new IllegalArgumentException("Only complete ordinary notes can be replaced");
        if(text.length()>MAX_EDIT_CHARS)throw new IllegalArgumentException("Note exceeds editor size limit");
        return OxygenClient.Command.create("PUT","/v1/note",obj("path",base.path(),"revision",base.revision(),"text",text));
    }
    static Document acknowledge(Document base,String text,Map<String,Object> receipt)throws IOException{
        if(!base.path().equals(s(receipt,"path"))||!hash(text).equals(s(receipt,"revision")))throw new IOException("Unexpected save receipt; inspect server state");
        return new Document(base.path(),s(receipt,"revision"),text,text.length(),true);
    }
}
