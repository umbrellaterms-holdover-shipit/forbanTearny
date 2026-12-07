package chatterbox;

import java.io.*;
import java.util.*;
import static chatterbox.Json.*;

/** JDK-only conversation request and projection helpers. */
final class RemoteChatData {
    record Attachment(String path,String revision,int start,int length,String preview,int requestedOffset,int requestedLimit){
        Map<String,Object> request(){return obj("path",path,"revision",revision,"offset",requestedOffset,"limit",requestedLimit);}
        @Override public String toString(){return path+" · "+start+"–"+(start+length)+" · "+revision.substring(0,8);}
    }
    record Message(String id,String role,String state,String text,int characters,List<Map<String,Object>> attachments){
        @Override public String toString(){return role+" · "+state+" · "+characters+" chars\n"+(text.length()>300?text.substring(0,300)+"…":text);}
    }
    record Page(String title,boolean archive,String discussion,int offset,int total,List<Message> messages,String activity,String partial,boolean committed){
        boolean active(){return !activity.isBlank();}
    }
    static String validId(String id)throws IOException{
        try{if(!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException();return id;}
        catch(RuntimeException ex){throw new IOException("Invalid conversation resource ID");}
    }
    static Page page(OxygenClient c,String id,Integer offset)throws IOException,InterruptedException{
        var query=obj("id",validId(id),"limit",30);
        if(offset==null)query.put("tail",true);else query.put("offset",offset);
        var row=c.get("/v1/chat",query);int start=n(row,"offset",-1),total=n(row,"total",-1);
        var messages=new ArrayList<Message>();
        for(Object raw:list(row.get("items"))){
            var m=map(raw);String text=s(m,"text");int chars=n(m,"characters",-1);
            if(chars<text.length())throw new IOException("Invalid message length");
            messages.add(new Message(validId(s(m,"id")),s(m,"role"),s(m,"state"),text,chars,list(m.get("attachments")).stream().map(Json::map).toList()));
        }
        if(start<0||total<0||start+messages.size()>total)throw new IOException("Invalid chat page");
        var active=row.get("active") instanceof Map<?,?>?map(row.get("active")):obj();
        String activity=s(active,"activity_id");
        if(!activity.isBlank())validId(activity);
        return new Page(s(row,"title","Chat"),b(row,"archive_enabled"),row.get("discussion") instanceof Map<?,?>?s(map(row.get("discussion")),"path"):"",
            start,total,List.copyOf(messages),activity,s(active,"partial"),b(active,"committed"));
    }
    static Attachment attachment(OxygenClient c,String path,int offset,int limit)throws IOException,InterruptedException{
        var e=map(c.get("/v1/note",Map.of("path",path,"offset",offset,"limit",limit)).get("evidence"));
        String revision=s(e,"revision"),text=s(e,"text");int start=n(e,"start",-1),end=n(e,"end",-1);
        if(!path.equals(s(e,"path"))||!revision.matches("[0-9a-f]{64}")||start<0||end-start!=text.length()||text.isEmpty()||text.length()>limit)
            throw new IOException("Unavailable exact attachment");
        return new Attachment(path,revision,start,text.length(),text,offset,limit);
    }
    static Map<String,Object> send(String id,String prompt,String model,List<Attachment> attachments){
        if(prompt.isBlank()||prompt.length()>16000||model.isBlank()||model.length()>200||attachments.size()>8||
            attachments.stream().mapToInt(Attachment::length).sum()>32000)throw new IllegalArgumentException("Check prompt, model and attachment limits");
        return obj("id",id,"prompt",prompt,"model",model,"attachments",attachments.stream().map(Attachment::request).toList());
    }
    record Correction(String conversation,String proposal,String report,String digest,String mutation,String state,String path,String display){
        Map<String,Object> approval()throws IOException{
            if(!state.equals("missing"))throw new IOException("Historical correction is read-only");
            return obj("conversation",conversation,"proposal",proposal,"digest",digest,"confirmed",true);
        }
    }
    static boolean proposalId(String value){return value!=null&&value.length()<=128&&value.matches("(?:[0-9]+-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
    private static String exactString(Map<String,Object> row,String key)throws IOException{
        if(!(row.get(key) instanceof String value))throw new IOException("Invalid correction "+key);return value;
    }
    private static String correctionPassage(Map<String,Object> row)throws IOException{
        String path=exactString(row,"path"),revision=exactString(row,"revision"),text=exactString(row,"text");
        int start=n(row,"start",-1),end=n(row,"end",-1),total=n(row,"total",-1);
        if(path.isBlank()||!revision.matches("[0-9a-f]{64}")||start<0||end<start||end>total||end-start!=text.length()||!Boolean.FALSE.equals(row.get("code")))
            throw new IOException("Invalid correction evidence");
        return path+"\nRevision "+revision+"\nCharacters "+start+"–"+end+" of "+total+"\n\n"+text;
    }
    static Correction correction(OxygenClient c,String id,String proposal,String report)throws IOException,InterruptedException{
        validId(id);
        if(!proposalId(proposal)||!report.startsWith("Investigations/Activities/"))throw new IOException("Select the exact review document and proposal");
        var row=c.get("/v1/chat/correction/preview",Map.of("conversation",id,"proposal",proposal));
        return correction(row,id,proposal,report);
    }
    static Correction correction(Map<String,Object> row,String id,String proposal,String report)throws IOException{
        String digest=exactString(row,"digest"),mutation=validId(exactString(row,"mutation_id")),state=exactString(row,"status");
        if(!id.equals(s(row,"conversation"))||!proposal.equals(s(row,"proposal"))||!report.equals(s(row,"report"))||
            !digest.matches("[0-9a-f]{64}")||!Boolean.TRUE.equals(row.get("approval_required"))||!(row.get("claim") instanceof Map<?,?>)||
            !(row.get("evidence") instanceof List<?> evidence)||evidence.size()>32)throw new IOException("Correction preview identity mismatch");
        var claim=map(row.get("claim"));String path=exactString(claim,"path");
        var display=new StringBuilder("Review: ").append(report).append("\nProposal: ").append(proposal).append("\nDigest: ").append(digest)
            .append("\nJournal status: ").append(state).append("\n\nOriginal claim\n\n").append(correctionPassage(claim))
            .append("\n\nExact replacement\n\n").append(exactString(row,"replacement"));
        int i=0;for(Object value:evidence){if(!(value instanceof Map<?,?>))throw new IOException("Invalid correction evidence");display.append("\n\nEvidence ").append(++i).append("\n\n").append(correctionPassage(map(value)));}
        display.append("\n\nRationale\n\n").append(exactString(row,"rationale")).append("\n\nUncertainty\n\n").append(exactString(row,"uncertainty"));
        if(!state.equals("missing"))display.append("\n\nHistorical journal status. Inspect current source separately; no new approval offered.");
        return new Correction(id,proposal,report,digest,mutation,state,path,display.toString());
    }
    static void validateCorrectionReceipt(OxygenClient.Command command,Map<String,Object> reply)throws IOException{
        var body=map(parse(command.body()));
        if(!s(body,"conversation").equals(s(reply,"conversation"))||!s(body,"proposal").equals(s(reply,"proposal"))||
            !s(body,"digest").equals(s(reply,"digest"))||!Boolean.TRUE.equals(reply.get("applied"))||
            !Boolean.TRUE.equals(reply.get("historical_receipt"))||s(reply,"path").isBlank())throw new IOException("Unexpected correction receipt");
        validId(s(reply,"mutation_id"));
    }
    static String model(OxygenClient c)throws IOException,InterruptedException{return s(map(c.get("/v1/settings").get("settings")),"model");}
}
