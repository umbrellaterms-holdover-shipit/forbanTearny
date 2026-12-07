package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import static chatterbox.Json.*;

/** Pure ChatGPT export codec. No vault, network, or UI dependency. */
final class ChatExport {
    record Rendered(String id,String title,String text,int omitted){}
    private static final class Tally{int omitted;}
    static String hash(String text){
        return PortableHost.sha256(text);
    }
    @FunctionalInterface interface Conversation {void accept(Map<String,Object> c)throws IOException;}
    private static int nonspace(Reader r)throws IOException{int c;do{c=r.read();}while(c!=-1&&(Character.isWhitespace(c)||c==0xfeff));return c;}
    /** Stream the top-level array, retaining only one conversation's mapping in memory. */
    static void readConversations(Reader r,Conversation consumer)throws IOException {readConversations(r,64*1024*1024,consumer);}
    static void readConversations(Reader r,int maximum,Conversation consumer)throws IOException {
        int c=nonspace(r);if(c!='[')throw new IOException("Expected ChatGPT conversations JSON array");c=nonspace(r);if(c==']'){if(nonspace(r)!=-1)throw new IOException("Unexpected trailing data");return;}
        while(true){if(c!='{')throw new IOException("Expected conversation object");StringBuilder buf=new StringBuilder();buf.append('{');int depth=1;boolean quoted=false,escaped=false;
            while(depth>0){c=r.read();if(c==-1)throw new IOException("Truncated conversation JSON");buf.append((char)c);if(buf.length()>maximum)throw new IOException("A conversation exceeds the configured parsing safety limit");
                if((buf.length()&16383)==0&&Thread.currentThread().isInterrupted())throw new InterruptedIOException("Export conversion canceled");
                if(quoted){if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c=='"')quoted=false;}
                else if(c=='"')quoted=true;else if(c=='{'||c=='['){if(++depth>128)throw new IOException("Conversation JSON nesting exceeds safety limit");}else if(c=='}'||c==']')depth--;
            }
            Map<String,Object> item;try{item=map(parse(buf.toString()));}catch(IllegalArgumentException ex){throw new IOException("Invalid conversation JSON",ex);}consumer.accept(item);
            c=nonspace(r);if(c==']'){if(nonspace(r)!=-1)throw new IOException("Unexpected trailing data");return;}if(c!=',')throw new IOException("Expected comma between conversations");c=nonspace(r);
        }
    }
    private static Map<String,Object> object(Object x){return x instanceof Map<?,?>?map(x):Map.of();}
    private static String timestamp(Object x){try{return x instanceof Number n?Instant.ofEpochMilli((long)(n.doubleValue()*1000)).toString():"";}catch(Exception ex){return "";}}
    private record Message(String role,String text,String time){}
    private static Message message(Object node,Tally count){
        var m=object(object(node).get("message"));if(m.isEmpty())return null;String role=s(object(m.get("author")),"role");if(!role.equals("user")&&!role.equals("assistant"))return null;
        if(b(object(m.get("metadata")),"is_visually_hidden_from_conversation"))return null;
        var content=object(m.get("content"));var text=new StringBuilder();Object parts=content.get("parts");
        if(parts instanceof List<?> l){for(Object p:l){if(p instanceof String t){if(!t.isBlank()){if(text.length()!=0)text.append("\n\n");text.append(t);}}else if(p!=null){count.omitted++;}}}
        else if(content.get("text") instanceof String t)text.append(t);
        if(text.toString().isBlank())return null;
        return new Message(role,text.toString(),timestamp(m.get("create_time")));
    }
    private static void append(StringBuilder out,Message m){out.append("\n## ").append(m.role().equals("user")?"User":"Assistant");if(!m.time().isBlank())out.append(" · ").append(m.time());out.append("\n\n").append(m.text()).append("\n");}

    static Rendered render(Map<String,Object> c){
        var mapping=object(c.get("mapping"));if(mapping.isEmpty())return null;
        var count=new Tally();
        String title=s(c,"title","Untitled conversation").replaceAll("[\\r\\n]+"," ");String id=s(c,"id",s(c,"conversation_id"));
        if(id.isBlank())id=hash(title+"\n"+s(c,"current_node")+"\n"+stringify(mapping.keySet()));
        var order=new ArrayList<String>();var visited=new HashSet<String>();String cur=s(c,"current_node");
        while(!cur.isBlank()&&mapping.containsKey(cur)&&visited.add(cur)){order.add(cur);cur=s(object(mapping.get(cur)),"parent");}Collections.reverse(order);
        // If the export has no current_node, use chronological order and mark the branch structure as unavailable.
        boolean active=!order.isEmpty();if(!active){order.addAll(mapping.keySet());order.sort(Comparator.comparingDouble(k->{Object t=object(object(mapping.get(k)).get("message")).get("create_time");return t instanceof Number n?n.doubleValue():0;}));visited.addAll(order);}
        var out=new StringBuilder("# "+title+"\n\nSource: ChatGPT export\n\nConversation ID: "+id.replaceAll("[\\r\\n]"," ")+"\n");String created=timestamp(c.get("create_time"));if(!created.isBlank())out.append("\nCreated: ").append(created).append('\n');
        if(!active)out.append("\n_Export has no active branch; messages are in timestamp order._\n");
        int n=0;for(String key:order){Message m=message(mapping.get(key),count);if(m!=null){append(out,m);n++;}}
        boolean heading=false;for(var entry:mapping.entrySet()){if(visited.contains(entry.getKey()))continue;Message m=message(entry.getValue(),count);if(m==null)continue;if(!heading){out.append("\n# Alternate branch messages\n\n_These messages are not on the selected conversation path._\n");heading=true;}out.append("\n<!-- node: ").append(entry.getKey().replace("--", "")).append(" -->\n");append(out,m);n++;}
        if(n==0){count.omitted++;return null;}
        return new Rendered(id,title,out.toString(),count.omitted);

    }
}
