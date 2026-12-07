package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Stable evidence-linked synthesis, deliberately distinct from transient visitation pressure. */
final class Precipitation {
    static final String MARK="<!-- cb-precipitate-v1 ";
    static final int MAX_DOCUMENT=18000,MAX_CLAIMS=8,MAX_QUOTES=16;
    interface Lookup{EvidencePassage get(String id)throws IOException;}
    record Citation(String relation,EvidencePassage passage){}
    record Claim(String statement,String uncertainty,List<Citation> citations){}
    record Synthesis(String title,String overview,List<Claim> claims,String limits,String fingerprint){
        List<EvidencePassage> passages(){return claims.stream().flatMap(c->c.citations().stream()).map(Citation::passage).distinct().toList();}
        Map<String,Object> json(){
            return obj("version",1,"title",title,"overview",overview,"limits",limits,"fingerprint",fingerprint,
                "claims",claims.stream().map(c->obj("statement",c.statement(),"uncertainty",c.uncertainty(),"citations",
                    c.citations().stream().map(e->obj("relation",e.relation(),"passage",e.passage().json())).toList())).toList());
        }
    }
    private static String text(Map<String,Object> row,String key,int max)throws IOException{
        if(!(row.get(key) instanceof String t)||t.isBlank()||t.length()>max)throw new IOException("Invalid synthesis "+key);
        return t;
    }
    private static EvidencePassage quote(Map<String,Object> row,Lookup lookup)throws IOException{
        var source=lookup.get(text(row,"id",64));String quote=text(row,"quote",500);
        int at=source.text().indexOf(quote),end=at+quote.length();
        if(source.code()||at<0||source.text().indexOf(quote,at+1)>=0||!AntExtract.safeBoundary(source.text(),at)||!AntExtract.safeBoundary(source.text(),end))
            throw new IOException("Synthesis requires a unique exact quotation");
        return new EvidencePassage(source.path(),source.revision(),source.start()+at,source.start()+end,source.total(),quote,false);
    }
    static Synthesis validate(Map<String,Object> command,Lookup lookup)throws IOException{
        String title=text(command,"title",160),overview=text(command,"overview",2000),limits=text(command,"limits",1200);
        if(title.contains("\n")||title.contains("\r"))throw new IOException("Synthesis title must be one line");
        if(!(command.get("claims") instanceof List<?> rows)||rows.size()<2||rows.size()>MAX_CLAIMS)throw new IOException("Synthesis needs two to eight distinct claims");
        var claims=new ArrayList<Claim>();var seen=new HashSet<String>();var paths=new HashSet<String>();var keys=new TreeSet<String>();int count=0;
        for(Object value:rows){
            if(!(value instanceof Map<?,?>))throw new IOException("Invalid synthesis claim");
            var row=map(value);String statement=text(row,"statement",1000),uncertainty=text(row,"uncertainty",800);
            if(!seen.add(statement.strip().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT)))throw new IOException("Duplicate claim");
            if(!(row.get("citations") instanceof List<?> citations)||citations.isEmpty()||citations.size()>6)throw new IOException("Each claim requires exact citations");
            var evidence=new ArrayList<Citation>();var unique=new HashSet<EvidencePassage>();boolean support=false;
            for(Object item:citations){
                if(!(item instanceof Map<?,?>)||++count>MAX_QUOTES)throw new IOException("Synthesis citation bound exceeded");
                var q=map(item);String relation=text(q,"relation",20);
                if(!Set.of("supports","contradicts","context").contains(relation))throw new IOException("Invalid synthesis evidence relation");
                var e=quote(q,lookup);
                if(!unique.add(e))throw new IOException("Duplicate claim citation");
                support|=relation.equals("supports");paths.add(e.path());evidence.add(new Citation(relation,e));
                // The identity is independent of model prose, claim order, activity and source selection order.
                keys.add(stringify(obj("path",e.path(),"revision",e.revision(),"start",e.start(),"end",e.end())));
            }
            if(!support)throw new IOException("Each synthesized claim needs at least one supporting citation");
            claims.add(new Claim(statement,uncertainty,List.copyOf(evidence)));
        }
        if(paths.size()<2)throw new IOException("Synthesis must connect at least two source documents");
        return new Synthesis(title,overview,List.copyOf(claims),limits,Vault.hash(stringify(keys.stream().toList())));
    }
    record Absorption(Map<String,String> readSet,Map<String,String> before,Map<String,String> after,Map<String,Object> provenance){}
    static boolean synthesisPath(String path){return path.matches("Guidebooks/Precipitated-[0-9a-f]{64}\\.md");}
    /** A marker alone does not prove authorship: require exact live journaled output.
        Bound history scanning; an unavailable proof means preserve the fragment. */
    private static Map<String,String> generatedProofs(Vault v,String fragment,String guide,Map<String,String> texts)throws IOException{
        Path dir=v.meta.resolve("ant-remodel");
        if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(dir))throw new IOException("Generation journal unavailable");
        var found=new HashMap<String,String>();int inspected=0;long remaining=32L*1024*1024;
        try(var stream=Files.newDirectoryStream(dir,"*.json")){
            for(Path p:stream){
                if(++inspected>4096||remaining<=0)break;
                if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))continue;
                long size=Files.size(p);if(size>2_000_000||size>remaining)continue;
                byte[] bytes;
                try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes((int)size+1);}
                remaining-=bytes.length;
                if(bytes.length!=size)continue;
                try{
                    var row=map(parse(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
                    String id=s(row,"id"),action=s(row,"action");
                    if(!p.getFileName().toString().equals(id+".json")||n(row,"version",0)!=2||!s(row,"state").equals("applied"))continue;
                    var before=MutationService.texts(row.get("before"));var after=MutationService.texts(row.get("after"));
                    if(action.equals("nest")&&before.containsKey(fragment)&&before.get(fragment)==null&&Objects.equals(after.get(fragment),texts.get(fragment)))found.put(fragment,id);
                    if(Set.of("precipitation","precipitation-absorption").contains(action)&&after.containsKey(guide)&&Objects.equals(after.get(guide),texts.get(guide)))found.put(guide,id);
                    if(found.size()==2)return found;
                }catch(IllegalArgumentException|java.nio.charset.CharacterCodingException ignored){}
            }
        }
        throw new IOException("Exact generated fragment and synthesis provenance not found; preserve both");
    }
    private static Set<String> linked(String path,String raw,Collection<String> inventory){
        var links=new HashSet<String>();var match=DocumentGraph.LINK.matcher(DocumentGraph.maskFences(raw));
        while(match.find()){
            String target=match.group(1)!=null?"wiki:"+match.group(1).split("\\|",2)[0]:match.group(3);
            var resolved=MarkdownNote.resolve(path,target,inventory);if(resolved!=null)links.add(resolved.path());
        }
        return links;
    }
    /** Preserve all distinct fragment content and existing synthesis, with exact incoming anchor remapping.
        No semantic deletion, no redirect note and no rewriting historical evidence projections. */
    static Absorption absorb(Vault v,EvidencePassage fragment,EvidencePassage guide,java.util.function.Predicate<String> writable)throws IOException{
        if(fragment.code()||guide.code()||!GuidebookAbsorption.nestPath(fragment.path())||!synthesisPath(guide.path())||
           fragment.start()!=0||fragment.end()!=fragment.total()||guide.start()!=0||guide.end()!=guide.total()||
           fragment.total()>GuidebookAbsorption.MAX_NEST||guide.total()>MAX_DOCUMENT)
            throw new IOException("Absorption requires complete observed generated nest and synthesis");
        v.refreshIndexIfNeeded();var snapshot=v.graphInput();var texts=snapshot.texts();var paths=v.freshNotes(false);
        if(!new TreeSet<>(paths).equals(texts.keySet()))throw new IOException("Inventory changed; reconsider absorption");
        String source=texts.get(fragment.path()),target=texts.get(guide.path());
        if(source==null||target==null||!fragment.matches(source)||!guide.matches(target)||!writable.test(fragment.path())||!writable.test(guide.path())||
           source.contains("<!-- cb-extract-v")||!AntExtract.closedFences(source)||!AntExtract.closedFences(target))
            throw new IOException("Absorption evidence stale or protected");
        String fingerprint=guide.path().substring("Guidebooks/Precipitated-".length(),guide.path().length()-3);
        if(!target.lines().limit(4).anyMatch((MARK+fingerprint+" -->")::equals))throw new IOException("Missing synthesis identity");
        var proof=generatedProofs(v,fragment.path(),guide.path(),texts);
        var prior=new MarkdownNote.PathLookup(paths);var nextPaths=new TreeSet<>(paths);nextPaths.remove(fragment.path());var next=new MarkdownNote.PathLookup(nextPaths);
        var sourceLinks=linked(fragment.path(),source,prior);var targetLinks=linked(guide.path(),target,prior);
        if(sourceLinks.contains(guide.path())||targetLinks.contains(fragment.path()))throw new IOException("Existing synthesis/fragment citation must remain intact");
        sourceLinks.retainAll(targetLinks);sourceLinks.remove(fragment.path());sourceLinks.remove(guide.path());
        if(sourceLinks.isEmpty())throw new IOException("No shared source connects fragment and synthesis");
        int number=1;while(target.contains("Absorbed nest "+number)||target.contains("Finding "+number+"-"))number++;
        var part=GuidebookAbsorption.section(fragment.path(),source,number);
        var consumed=Map.of(fragment.path(),part);
        String copied=GuidebookAbsorption.rewrite(fragment.path(),guide.path(),part.text(),guide.path(),consumed,prior,next);
        String unchanged=GuidebookAbsorption.rewrite(guide.path(),guide.path(),target,guide.path(),consumed,prior,next);
        if(!unchanged.equals(target))throw new IOException("Synthesis source reference would change");
        // Deduplicate exact prose within the appended fragment, preserving its full journal revision.
        String addition="\n\n## "+part.root()+"\n\n_Absorbed generated fragment: "+literal(fragment.path())+" · revision "+fragment.revision()+"._\n\n"+
            GuidebookAbsorption.deduplicate(copied,new HashSet<>(),new HashSet<>());
        String combined=target+addition;
        if(combined.length()>MAX_DOCUMENT)throw new IOException("Absorption exceeds ordinary-note target");
        var before=new LinkedHashMap<String,String>();var after=new LinkedHashMap<String,String>();
        before.put(fragment.path(),source);after.put(fragment.path(),null);before.put(guide.path(),target);after.put(guide.path(),combined);
        int rewritten=0;
        for(var e:texts.entrySet()){
            String path=e.getKey();if(path.equals(fragment.path())||path.equals(guide.path()))continue;
            String revised=GuidebookAbsorption.rewrite(path,path,e.getValue(),guide.path(),consumed,prior,next);
            if(!revised.equals(e.getValue())){
                if(!writable.test(path)||path.startsWith("Chats/")||path.startsWith("Investigations/")||synthesisPath(path)||e.getValue().contains("<!-- cb-extract-v")||++rewritten>GuidebookAbsorption.MAX_INBOUND)
                    throw new IOException("Inbound reference in protected or out-of-scope document");
                before.put(path,e.getValue());after.put(path,revised);
            }
        }
        return new Absorption(texts,before,after,obj("fragment",fragment.json(),"synthesis",guide.json(),"generation_journals",proof,"shared_sources",new TreeSet<>(sourceLinks),"rewritten_notes",rewritten));
    }
    static String path(Synthesis s){return "Guidebooks/Precipitated-"+s.fingerprint()+".md";}
    static String marker(Synthesis s){return MARK+s.fingerprint()+" -->";}
    private static String literal(String text){return Vault.html(text).replace("[","&#91;").replace("]","&#93;").replace("#","&#35;").replace("\u0060","&#96;");}
    private static void block(StringBuilder out,String text){for(String line:literal(text).split("\\R",-1))out.append("> ").append(line).append('\n');out.append('\n');}
    static String render(Synthesis s)throws IOException{
        String path=path(s);var out=new StringBuilder("# "+literal(s.title())+"\n\n"+marker(s)+"\n\n_Generated synthesis; not human-reviewed OIL. Claims and evidence relations are interpretations, not verified truth._\n\n");
        out.append("## Synthesis\n\n");block(out,s.overview());
        int i=0;
        for(var c:s.claims()){
            out.append("## Claim ").append(++i).append("\n\n");block(out,c.statement());
            out.append("Uncertainty:\n\n");block(out,c.uncertainty());
            for(var e:c.citations()){
                var p=e.passage();out.append("**").append(e.relation()).append("** · ").append(Vault.markdownLink(path,p.path(),p.path()))
                    .append(" · revision ").append(p.revision()).append(" · UTF-16 ").append(p.start()).append("–").append(p.end()).append("\n\n");block(out,p.text());
            }
        }
        out.append("## Limits and open questions\n\n");block(out,s.limits());
        if(out.length()>MAX_DOCUMENT)throw new IOException("Synthesis exceeds ordinary-note target; narrow the scope");
        return out.toString();
    }
}
