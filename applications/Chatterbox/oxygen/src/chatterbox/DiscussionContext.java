package chatterbox;

import java.io.IOException;
import java.util.*;

/** A bounded, read-only discussion context. Uses actual Markdown links, not invented references. */
final class DiscussionContext {
    static final String OPENING="Discuss this note with me. What is interesting or important here, considering its actual sources and their relationships? Develop the thought rather than merely summarizing it.";
    static final int MAX_RELATED=6;
    record Source(String path,String document,String selection){}
    record Candidate(String path,String anchor){}
    static String excerpt(String raw,String anchor,int maximum){
        if(maximum<=0)return "";
        var range=EvidencePassage.range(raw,anchor,0,maximum);
        if(range.headingFound())return raw.substring(range.start(),range.end());
        String prefix="[Referenced heading not found: "+anchor+". Beginning of note follows.]\n";
        if(prefix.length()>=maximum)return excerpt(prefix,"",maximum);
        var fallback=EvidencePassage.range(raw,"",0,maximum-prefix.length());
        return prefix+raw.substring(fallback.start(),fallback.end());
    }
    static List<Candidate> linked(String from,String document,Collection<String> paths,Map<String,String> aliases,String selected){
        return ArchiveNavigation.linked(from,document,paths,aliases,selected).stream().map(c->new Candidate(c.path(),c.anchor())).toList();
    }
    /** Reserve substantial space for the user request and preceding conversation. */
    static List<ChatStore.Context> collect(Vault vault,Source source,List<ChatStore.Context> explicit,int passage,int requestLimit,String chatNote,String prompt,String system,boolean related)throws IOException{
        int available=requestLimit-system.length()-prompt.length()-512;
        if(available<128)throw new IOException("Discussion input budget is too small.");
        int remaining=Math.min(available,Math.max(128,available*2/3));
        var result=new ArrayList<ChatStore.Context>();var seen=new HashSet<String>();
        String document=source.document();
        if(document.isBlank())document=vault.read(source.path());
        String selected=source.selection();
        String primary=selected.isBlank()?document:"Selected passage:\n"+selected+"\n\nSurrounding note:\n"+surrounding(document,selected,passage);
        int rootBudget=Math.min(passage,Math.max(128,remaining/2));
        remaining=add(result,seen,chatNote,source.path(),primary,rootBudget,remaining);
        for(var c:explicit)if(!seen.contains(c.path())){
            int overhead=Vault.markdownLink(chatNote,c.path(),c.path()).length()+160;
            if(c.text().length()+overhead>available-result.stream().mapToInt(x->x.text().length()+Vault.markdownLink(chatNote,x.path(),x.path()).length()+160).sum())throw new IOException("Explicit attachments exceed the discussion context budget.");
            result.add(c);seen.add(c.path());remaining-=c.text().length()+overhead;
        }
        if(!related||remaining<256)return List.copyOf(result);
        var input=vault.graphInput();
        var aliases=WikipediaLinks.aliases(vault.root);
        var candidates=new LinkedHashMap<String,Candidate>();
        for(var c:linked(source.path(),document,input.texts().keySet(),aliases,selected))candidates.putIfAbsent(c.path(),c);
        // Outgoing references take priority; incoming connections supply context
        // when the focal note does not link back to its sources.
        var nav=new ArchiveNavigation(vault,p->!p.equals(chatNote));
        if(input.texts().containsKey(source.path()))for(String path:nav.follow(source.path(),100).incoming())if(!path.startsWith("Chats/"))candidates.putIfAbsent(path,new Candidate(path,""));
        int count=0;
        for(var c:candidates.values()){
            if(count>=MAX_RELATED||remaining<256)break;
            if(seen.contains(c.path()))continue;
            String raw=input.texts().get(c.path());if(raw==null||raw.isBlank())continue;
            int allowance=Math.min(passage,Math.max(256,remaining/Math.min(3,Math.max(1,candidates.size()-count))));
            var read=nav.read(c.path(),c.anchor(),0,Math.max(1,allowance-90));
            var evidence=read.evidence();String body=evidence.text();
            if(!read.headingFound())body="[Referenced heading not found; beginning of note follows.]\n"+body;
            if(evidence.start()>0||evidence.end()<evidence.total())body+="\n[Excerpt from linked note.]";
            int cost=Vault.markdownLink(chatNote,c.path(),c.path()).length()+160+body.length();
            if(!body.isBlank()&&cost<=remaining&&body.length()<=allowance){
                result.add(new ChatStore.Context(c.path(),body,evidence));seen.add(c.path());remaining-=cost;count++;
            }
        }
        return List.copyOf(result);
    }
    private static String surrounding(String document,String selection,int passage){
        int at=document.indexOf(selection);
        if(at<0||document.length()<=passage)return excerpt(document,"",passage);
        int from=Math.max(0,at-passage/3);if(from>0&&Character.isLowSurrogate(document.charAt(from)))from++;
        int to=Math.min(document.length(),from+passage);if(to<document.length()&&Character.isHighSurrogate(document.charAt(to-1)))to--;
        return (from>0?"[Earlier text omitted.]\n":"")+document.substring(from,to)+(to<document.length()?"\n[Later text omitted.]":"");
    }
    private static int add(List<ChatStore.Context> result,Set<String> seen,String chatNote,String path,String text,int maximum,int remaining){
        if(text.isBlank()||seen.contains(path)||path.equals(chatNote))return remaining;
        int overhead=Vault.markdownLink(chatNote,path,path).length()+160;
        int limit=Math.min(maximum,remaining-overhead);
        if(limit<64)return remaining;
        String body=excerpt(text,"",limit);
        if(body.length()<text.length())body+="\n[Excerpt; source continues.]";
        if(body.length()+overhead>remaining)return remaining;
        result.add(new ChatStore.Context(path,body));seen.add(path);return remaining-body.length()-overhead;
    }
}
