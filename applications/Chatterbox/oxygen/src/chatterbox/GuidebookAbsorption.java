package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import static chatterbox.Json.*;

/** Local, conservative contraction. A model chooses a pair, never a destructive edit. */
final class GuidebookAbsorption {
    static final String GENERATED="<!-- cb-generated-nest-v1 -->";
    static final int MAX_NEST=6000, MAX_GUIDE=18000, MAX_INBOUND=64;
    private static final Pattern HEADING=Pattern.compile("(?m)^ {0,3}(#{1,6})[ \t]+([^\\r\\n]+)");
    private static final Pattern EMBED=Pattern.compile("!\\[\\[([^]\\n]+)]]|!\\[[^]\\n]*]\\(([^)\\n]+)\\)");
    private static final Pattern REFERENCE=Pattern.compile("(?m)^ {0,3}\\[[^]\\n]+]:[ \\t]*(<[^>\\n]+>|[^\\s]+)");
    private static final Pattern HTML_LINK=Pattern.compile("(?i)\\b(?:href|src)\\s*=\\s*[\"']([^\"']+)[\"']");
    record Section(String path,String root,Map<String,String> anchors,String text){}
    static boolean nestPath(String path){return path.startsWith("Nests/")&&path.endsWith(".md");}
    static boolean marked(String raw){return raw!=null&&raw.lines().limit(4).anyMatch(GENERATED::equals);}
    /** Legacy nests are eligible only with an applied creation journal; namespace alone is not authorship. */
    static Set<String> generated(Vault v,Collection<String> candidates,Map<String,String> texts)throws IOException{
        var eligible=new HashSet<String>();var remaining=new HashSet<String>();
        for(String p:candidates){String raw=texts.get(p);if(!nestPath(p)||raw==null||raw.length()>MAX_NEST||!AntExtract.closedFences(raw)||raw.contains("<!-- cb-extract-v"))continue;
            if(marked(raw))eligible.add(p);else remaining.add(p);}
        Path dir=v.meta.resolve("ant-remodel");
        if(remaining.isEmpty()||!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))return eligible;
        try(var stream=Files.list(dir)){
            var it=stream.iterator();
            while(it.hasNext()&&!remaining.isEmpty()){
                Path p=it.next();
                if(!p.getFileName().toString().endsWith(".json")||!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))continue;
                var row=read(p);
                if(!s(row,"state").equals("applied")||!s(row,"action").equals("nest")||!(row.get("before") instanceof Map<?,?>)||!(row.get("after") instanceof Map<?,?>))continue;
                var before=map(row.get("before"));var after=map(row.get("after"));
                for(String candidate:List.copyOf(remaining))
                    if(before.containsKey(candidate)&&before.get(candidate)==null&&Objects.equals(after.get(candidate),texts.get(candidate))){eligible.add(candidate);remaining.remove(candidate);}
            }
        }
        return eligible;
    }
    static AntRemodel.Context prepare(Vault v,DocumentGraph.Data graph,AntColony.Sample sample)throws IOException{
        var encountered=new TreeSet<String>(sample.encountered());
        for(var visit:sample.visits()){encountered.add(visit.note());encountered.add(visit.target());}
        encountered.removeIf(p->!nestPath(p));
        if(encountered.size()<2)return empty(sample);
        // The immutable full snapshot is the read-set; only the chosen local material goes to the model.
        v.refreshIndexIfNeeded();var snapshot=v.graphInput();var texts=snapshot.texts();
        var inventory=v.freshNotes(false);
        if(!new TreeSet<>(inventory).equals(texts.keySet()))return empty(sample);
        var eligible=new TreeSet<>(generated(v,encountered,texts));
        var adj=AntRemodel.adjacency(graph);String a="",b="";int score=0;
        for(String first:eligible)for(String second:eligible){
            if(first.compareTo(second)>=0)continue;
            var shared=new HashSet<>(adj.getOrDefault(first,Set.of()));shared.retainAll(adj.getOrDefault(second,Set.of()));
            int overlap=shared.size()+(adj.getOrDefault(first,Set.of()).contains(second)?2:0);
            if(overlap>score){a=first;b=second;score=overlap;}
        }
        if(score==0)return empty(sample);
        var neighbors=new TreeSet<String>();neighbors.addAll(adj.getOrDefault(a,Set.of()));neighbors.addAll(adj.getOrDefault(b,Set.of()));neighbors.remove(a);neighbors.remove(b);
        var sources=new ArrayList<Object>();
        for(String path:neighbors){
            if(sources.size()>=4)break;
            String raw=texts.get(path);if(raw==null)continue;
            int end=Math.min(1000,raw.length());if(!AntExtract.safeBoundary(raw,end))end--;
            sources.add(obj("path",path,"revision",snapshot.fingerprints().get(path),"start",0,"end",end,"text",raw.substring(0,end)));
        }
        return new AntRemodel.Context(texts,List.of(),obj("ant",sample.ant(),"task","guidebook",
            "pair","G1","nests",List.of(obj("path",a,"revision",Vault.hash(texts.get(a)),"text",texts.get(a)),obj("path",b,"revision",Vault.hash(texts.get(b)),"text",texts.get(b))),
            "underlying_sources",sources),inventory);
    }
    static AntRemodel.Context empty(AntColony.Sample sample){return new AntRemodel.Context(Map.of(),List.of(),obj("ant",sample.ant(),"task","guidebook"),List.of());}

    /** Namespace every original heading so inbound anchors stay specific after absorption. */
    static Section section(String path,String raw,int number)throws IOException{
        var anchors=new LinkedHashMap<String,String>();String root="Absorbed nest "+number;
        var matcher=HEADING.matcher(DocumentGraph.maskFences(raw));var out=new StringBuilder();int at=0,index=0;
        while(matcher.find()){
            String title=matcher.group(2).replaceFirst("\\s+#+\\s*$","").strip();
            String old=MarkdownNote.slug(title);
            if(old.isBlank()||anchors.containsKey(old))throw new IOException("Ambiguous source heading in "+path);
            String heading="Finding "+number+"-"+(++index)+": "+title;
            anchors.put(old,MarkdownNote.slug(heading));
            out.append(raw,at,matcher.start()).append("#".repeat(Math.min(6,matcher.group(1).length()+2))).append(" ").append(heading);at=matcher.end();
        }
        out.append(raw,at,raw.length());
        // Only our own generator marker is removed; all other body content stays.
        String body=out.toString();
        // Remove only the generator's leading metadata, not a quotation or code example.
        int marker=body.indexOf(GENERATED);
        if(marked(raw)&&marker>=0&&body.substring(0,marker).lines().count()<=4)
            body=body.substring(0,marker)+body.substring(marker+GENERATED.length());
        return new Section(path,root,Map.copyOf(anchors),body);
    }
    static String anchor(Section section,String old)throws IOException{
        if(old.isBlank())return MarkdownNote.slug(section.root());
        String mapped=section.anchors().get(MarkdownNote.slug(old));
        if(mapped==null)throw new IOException("Cannot preserve heading anchor "+old+" in "+section.path());
        return mapped;
    }
    static String link(String from,String to,String label,String anchor)throws IOException{
        String base=Vault.markdownLink(from,to,label);
        if(anchor.isBlank())return base;
        try{
            String encoded=new java.net.URI(null,null,null,anchor).toASCIIString().substring(1).replace(")","%29").replace("(","%28");
            return base.substring(0,base.length()-1)+"#"+encoded+")";
        }catch(java.net.URISyntaxException ex){throw new IOException("Invalid link anchor",ex);}
    }
    /** The graph parser does not own embed/reference/HTML links. Refuse known
        unsupported references to consumed nodes instead of deleting their destinations. */
    static void protectUnsupported(String path,String raw,Set<String> consumed,Collection<String> prior,boolean moving)throws IOException{
        String text=DocumentGraph.maskFences(raw);
        for(Pattern pattern:List.of(EMBED,REFERENCE,HTML_LINK)){
            var matcher=pattern.matcher(text);
            while(matcher.find()){
                String target=matcher.group(1);
                if(pattern==EMBED){if(target!=null)target="wiki:"+target.split("\\|",2)[0];else target=matcher.group(2);}
                var resolved=MarkdownNote.resolve(path,target,prior);
                if(resolved!=null&&consumed.contains(resolved.path()))throw new IOException("Unsupported inbound reference in "+path);
                if(moving){
                    String value=target.strip();if(value.startsWith("<")&&value.endsWith(">"))value=value.substring(1,value.length()-1);
                    if(!value.matches("(?i)^(https?://|mailto:|data:).*"))throw new IOException("Cannot safely relocate nonstandard reference in "+path);
                }
            }
        }
    }
    /** Rebase copied links and redirect references to deleted nodes. No guidebook self-link edges. */
    static String rewrite(String oldPath,String newPath,String raw,String guide,Map<String,Section> consumed,
                          Collection<String> prior,Collection<String> next)throws IOException{
        protectUnsupported(oldPath,raw,consumed.keySet(),prior,!oldPath.equals(newPath));
        var matcher=DocumentGraph.LINK.matcher(DocumentGraph.maskFences(raw));var out=new StringBuilder();int at=0;
        while(matcher.find()){
            String target,label;
            if(matcher.group(1)!=null){var parts=matcher.group(1).split("\\|",2);target="wiki:"+parts[0];label=parts.length>1?parts[1]:parts[0].split("#",2)[0];}
            else{target=matcher.group(3);label=matcher.group(2);}
            var old=MarkdownNote.resolve(oldPath,target,prior);
            var now=MarkdownNote.resolve(newPath,target,next);
            out.append(raw,at,matcher.start());
            if(old!=null&&consumed.containsKey(old.path())){
                var section=consumed.get(old.path());String destination=anchor(section,old.anchor());
                String display=label.isBlank()?MarkdownNote.displayName(old.path()):label;
                // Cross-references inside the new document remain readable section references,
                // rather than graph self-loops. External backlinks retain exact section anchors.
                if(newPath.equals(guide))out.append(AntRemodel.plain(display)).append(" (see ").append(destination.replace('-',' ')).append(")");
                else out.append(link(newPath,guide,display,destination));
            }else if(Objects.equals(old,now))out.append(raw,matcher.start(),matcher.end());
            else if(oldPath.equals(newPath))throw new IOException("Absorption would change an unrelated link binding in "+oldPath+": "+target);
            else if(old!=null)out.append(link(newPath,old.path(),label.isBlank()?MarkdownNote.displayName(old.path()):label,old.anchor()));
            else throw new IOException("Absorption would rebind unresolved link: "+target);
            at=matcher.end();
        }
        return out.append(raw,at,raw.length()).toString();
    }
    /** Deduplicate only exact plain paragraphs, never collapse similar claims or headings. */
    static String deduplicate(String raw,Set<String> paragraphs,Set<String> standaloneLinks){
        var out=new StringBuilder();int at=0;
        for(var span:AntExtract.blocks(raw)){
            String block=raw.substring(span.start(),span.end()),key=block.strip();
            out.append(raw,at,span.start());
            boolean plain=!key.isBlank()&&key.indexOf('[')<0&&key.indexOf('<')<0&&key.indexOf(96)<0&&key.indexOf('~')<0&&key.lines().noneMatch(line->line.stripLeading().matches("(?:#|>|[-+*] |\\d+[.)] ).*"));
            boolean standalone=DocumentGraph.LINK.matcher(key).matches();
            if(standalone){if(standaloneLinks.add(key))out.append(block);else{var match=DocumentGraph.LINK.matcher(key);match.matches();String label=match.group(1)!=null?match.group(1).replaceFirst("^.*\\\\|",""):match.group(2);out.append("Reference also listed above: ").append(AntRemodel.plain(label)).append("\n");}}
            else if(!plain||paragraphs.add(key))out.append(block);
            else out.append("Identical finding retained above.\n");
            at=span.end();
        }
        return out.append(raw,at,raw.length()).toString();
    }
    static AntRemodel.Plan plan(AntRemodel.Context c,Map<String,Object> reply)throws IOException{
        String action=s(reply,"action"),reason=s(reply,"reason").strip();
        if(action.equals("none"))return new AntRemodel.Plan("none",reason,"","","",Map.of(),Map.of());
        if(!action.equals("nest")||!s(reply,"pair").equals("G1")||!s(c.input(),"pair").equals("G1"))throw new IOException("Choose the offered guidebook pair or none");
        String title=s(reply,"title").strip();
        if(title.isBlank()||title.length()>120||title.contains("\n")||title.contains("\r")||DocumentGraph.LINK.matcher(title).find())throw new IOException("Guidebook requires a short title");
        var rows=list(c.input().get("nests"));
        if(rows.size()!=2)throw new IOException("Guidebook requires two observed nests");
        var consumed=new LinkedHashMap<String,Section>();
        int number=0;
        for(Object value:rows){
            var row=map(value);String path=s(row,"path"),raw=c.texts().get(path);
            if(!nestPath(path)||raw==null||raw.length()>MAX_NEST||raw.contains("<!-- cb-extract-v")||!AntExtract.closedFences(raw)||!Vault.hash(raw).equals(s(row,"revision"))||!raw.equals(s(row,"text"))||consumed.containsKey(path))throw new IOException("Invalid absorption source");
            consumed.put(path,section(path,raw,++number));
        }
        String guide=NoteNames.unique("Guidebooks",title,c.inventory());
        var finalPaths=new TreeSet<>(c.inventory());finalPaths.removeAll(consumed.keySet());finalPaths.add(guide);
        var prior=new MarkdownNote.PathLookup(c.inventory());var next=new MarkdownNote.PathLookup(finalPaths);
        var before=new LinkedHashMap<String,String>();var after=new LinkedHashMap<String,String>();
        var paragraphs=new HashSet<String>();var standaloneLinks=new HashSet<String>();var body=new StringBuilder("# ").append(title).append("\n\n");
        for(var entry:consumed.entrySet()){
            String path=entry.getKey();var part=entry.getValue();String raw=c.texts().get(path);
            protectUnsupported(path,raw,consumed.keySet(),prior,true);
            String rewritten=rewrite(path,guide,part.text(),guide,consumed,prior,next);
            body.append("## ").append(part.root()).append("\n\n").append(deduplicate(rewritten,paragraphs,standaloneLinks)).append("\n\n");
            before.put(path,raw);after.put(path,null);
        }
        if(body.length()>MAX_GUIDE)throw new IOException("Guidebook exceeds ordinary-note target");
        before.put(guide,null);after.put(guide,body.toString());
        int rewrittenCount=0;
        for(var e:c.texts().entrySet()){
            String path=e.getKey();if(consumed.containsKey(path))continue;
            String rewritten=rewrite(path,path,e.getValue(),guide,consumed,prior,next);
            if(!rewritten.equals(e.getValue())){
                if(++rewrittenCount>MAX_INBOUND)throw new IOException("Too many inbound edits for one absorption");
                before.put(path,e.getValue());after.put(path,rewritten);
            }
        }
        var provenance=obj("guidebook_v1",obj("consumed",consumed.keySet().stream().map(p->obj("path",p,"revision",Vault.hash(c.texts().get(p)))).toList(),"destination",guide,"rewritten_notes",rewrittenCount));
        return new AntRemodel.Plan("guidebook",reason,"","",guide,before,after,provenance);
    }
}
