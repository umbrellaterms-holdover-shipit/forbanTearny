package chatterbox;

import java.io.*;
import java.util.*;
import java.util.function.Predicate;
import static chatterbox.Json.*;

/** Read-only resource capabilities shared by agents, conversations and legacy policies.
    Scope is chosen by the caller, never by model output. */
final class ArchiveNavigation {
    static final int MAX_ACTIONS=3;
    record Action(String op,String query,String path,String heading,int offset){}
    record Read(EvidencePassage evidence,boolean headingFound){}
    record Match(Vault.Hit hit,EvidencePassage evidence){}
    record Links(String path,String revision,List<String> outgoing,List<String> incoming){}
    record Resource(String path,String revision,int characters,List<String> actions){}
    record Candidate(String path,String anchor){}
    private final Vault vault;
    private final Predicate<String> scope;
    ArchiveNavigation(Vault vault,Predicate<String> scope){this.vault=vault;this.scope=scope;}
    static ArchiveNavigation all(Vault vault){return new ArchiveNavigation(vault,p->true);}
    boolean eligible(String path){
        if(path==null||path.isBlank()||path.toLowerCase(Locale.ROOT).startsWith("prompts/")||!scope.test(path))return false;
        try{return vault.rel(vault.path(path)).equals(path);}catch(IOException|RuntimeException ex){return false;}
    }
    private Vault.GraphInput snapshot()throws IOException{
        vault.refreshIndexIfNeeded();return vault.graphInput();
    }
    private void require(String path,Vault.GraphInput input)throws IOException{
        // Validate even unindexed/unknown paths; no basename or guessed path expansion.
        if(!eligible(path)||!input.texts().containsKey(path))throw new IOException("Unavailable exact vault path: "+path);
    }
    boolean available(String path)throws IOException{return eligible(path)&&snapshot().texts().containsKey(path);}
    Resource resource(String path)throws IOException{
        var input=snapshot();require(path,input);
        return new Resource(path,input.fingerprints().get(path),input.texts().get(path).length(),List.of("read","follow","search"));
    }
    Read read(String path,String heading,int offset,int limit)throws IOException{
        var input=snapshot();require(path,input);
        String raw=input.texts().get(path);var range=EvidencePassage.range(raw,heading,offset,limit);
        return new Read(EvidencePassage.of(path,raw,input.fingerprints().get(path),range.start(),range.end(),false),range.headingFound());
    }
    EvidencePassage sample(String path,int limit,int seed,String anchor)throws IOException{
        var input=snapshot();require(path,input);
        return EvidencePassage.sample(path,input.texts().get(path),input.fingerprints().get(path),limit,seed,anchor,false);
    }
    List<String> paths()throws IOException{
        return snapshot().texts().keySet().stream().filter(this::eligible).sorted().toList();
    }
    String randomStart(Random rng)throws IOException{
        var choices=paths();if(choices.isEmpty())throw new IOException("No eligible source notes");
        return choices.get(rng.nextInt(choices.size()));
    }
    List<Vault.Hit> searchHits(String query,int limit,boolean prefix)throws IOException{
        if(limit<0||limit>100||query.length()>300)throw new IOException("Invalid search bounds");
        synchronized(vault){
            var input=snapshot();
            return vault.search(query,limit,prefix,p->input.texts().containsKey(p)&&eligible(p));
        }
    }
    List<Match> search(String query,int limit,boolean prefix,int passage)throws IOException{
        if(limit<0||limit>100||query.length()>300||passage<1)throw new IOException("Invalid search bounds");
        synchronized(vault){
            var input=snapshot();var result=new ArrayList<Match>();
            for(var hit:vault.search(query,limit,prefix,p->input.texts().containsKey(p)&&eligible(p))){
                if(!eligible(hit.path())||!input.texts().containsKey(hit.path()))continue;
                String raw=input.texts().get(hit.path());int offset=hit.offset();
                if(offset<0||offset>=raw.length()||!raw.startsWith(hit.match(),offset))continue;
                // Keep the indexed match in an exact bounded slice, not the synthetic ellipses in Hit.excerpt.
                int width=Math.min(passage,raw.length());
                int start=Math.max(0,Math.min(raw.length()-width,offset-width/3));
                if(start<raw.length()&&Character.isLowSurrogate(raw.charAt(start)))start++;
                int end=Math.min(raw.length(),start+width);
                if(end>start&&end<raw.length()&&Character.isLowSurrogate(raw.charAt(end)))end--;
                result.add(new Match(hit,EvidencePassage.of(hit.path(),raw,input.fingerprints().get(hit.path()),start,end,false)));
            }
            return List.copyOf(result);
        }
    }
    Links follow(String path,int limit)throws IOException{
        if(limit<0||limit>100)throw new IOException("Invalid link limit");
        // Do not nest the vault monitor around GraphCache's own lock.
        for(int attempt=0;attempt<3;attempt++){
            var input=snapshot();require(path,input);
            var graph=vault.graphCache.neighborhood(vault);
            if(vault.revision()!=input.revision())continue;
            return new Links(path,input.fingerprints().get(path),
                graph.out(path).stream().filter(p->input.texts().containsKey(p)&&eligible(p)).limit(limit).toList(),
                graph.in(path).stream().filter(p->input.texts().containsKey(p)&&eligible(p)).limit(limit).toList());
        }
        throw new IOException("Graph changed during navigation; retry");
    }
    /** Heading-preserving outgoing links ordered by distance from a selected passage. */
    static List<Candidate> linked(String from,String document,Collection<String> paths,Map<String,String> aliases,String selected){
        var result=new LinkedHashMap<String,Candidate>();var lookup=new MarkdownNote.PathLookup(paths);
        var parsed=DocumentGraph.parse(from,document);var links=new ArrayList<>(parsed.links());
        int selectedAt=selected==null||selected.isBlank()?-1:document.indexOf(selected);
        if(selectedAt>=0){double position=selectedAt/(double)Math.max(1,document.length());links.sort(Comparator.comparingDouble(l->Math.abs(l.offset()-position)));}
        for(var link:links){
            var article=WikipediaLinks.article(link.target());
            String imported=article==null?null:WikipediaLinks.resolve(article,lookup,aliases);
            var dest=imported==null?MarkdownNote.resolve(from,link.target(),lookup):new MarkdownNote.Destination(imported,article.anchor());
            if(dest==null||dest.path().equals(from)||dest.path().toLowerCase(Locale.ROOT).startsWith("prompts/")||!lookup.contains(dest.path()))continue;
            result.putIfAbsent(dest.path(),new Candidate(dest.path(),dest.anchor()));
        }
        return List.copyOf(result.values());
    }
    static List<Action> decode(String answer)throws IOException{
        String text=answer.strip();
        if(text.startsWith("\u0060\u0060\u0060")){int line=text.indexOf('\n'),end=text.lastIndexOf("\u0060\u0060\u0060");if(line>=0&&end>line)text=text.substring(line+1,end).strip();}
        try{
            Object parsed=Json.parse(text);if(!(parsed instanceof Map<?,?>))throw new IOException("Expected navigation object");
            Object raw=map(parsed).get("actions");if(!(raw instanceof List<?> items)||items.size()>MAX_ACTIONS)throw new IOException("Invalid archive action list");
            var result=new ArrayList<Action>();
            for(Object item:items){
                if(!(item instanceof Map<?,?>))throw new IOException("Invalid archive action");
                var a=map(item);String op=s(a,"op"),query=s(a,"query").strip(),path=s(a,"path").strip(),heading=s(a,"heading").strip();
                int offset=n(a,"offset",0);
                if(!Set.of("search","read","follow").contains(op)||query.length()>300||path.length()>1024||heading.length()>300||offset<0||op.equals("search")&&query.isBlank()||!op.equals("search")&&path.isBlank())throw new IOException("Invalid archive action");
                result.add(new Action(op,query,path,heading,offset));
            }
            return List.copyOf(result);
        }catch(RuntimeException ex){throw new IOException("Invalid navigation JSON",ex);}
    }
}
