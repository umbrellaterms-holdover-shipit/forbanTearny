package chatterbox;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** A local, optimistic, journaled edit of real Markdown links. No question generation. */
final class AntRemodel {
    record Link(String id,String from,String to,int start,int end,String label,String raw,String problem){Link(String id,String from,String to,int start,int end,String label,String raw){this(id,from,to,start,end,label,raw,"");}}
    record Context(Map<String,String> texts,List<Link> links,Map<String,Object> input,Collection<String> inventory){Context(Map<String,String> texts,List<Link> links,Map<String,Object> input){this(texts,links,input,List.copyOf(texts.keySet()));}}
    record Plan(String action,String reason,String from,String to,String nest,Map<String,String> before,Map<String,String> after,Map<String,Object> provenance){Plan(String action,String reason,String from,String to,String nest,Map<String,String> before,Map<String,String> after){this(action,reason,from,to,nest,before,after,Map.of());}}
    record Result(Plan plan,String journal){}
    static final int MAX_NOTES=8,MAX_LINKS=20;
    static String excerpt(String text,double fraction,int limit){int at=(int)(AntColony.clamp(fraction)*text.length());int lo=Math.max(0,Math.min(text.length()-limit,at-limit/2));return text.substring(lo,Math.min(text.length(),lo+limit));}
    static List<Link> links(Map<String,String> texts,Collection<String> inventory){var result=new ArrayList<Link>();for(var e:texts.entrySet()){String raw=e.getValue();var matcher=DocumentGraph.LINK.matcher(DocumentGraph.maskFences(raw));while(matcher.find()){String target,label;if(matcher.group(1)!=null){String[] wiki=matcher.group(1).split("\\|",2);target="wiki:"+wiki[0];label=wiki.length==2?wiki[1]:wiki[0].split("#",2)[0];}else{target=matcher.group(3);label=matcher.group(2);}var dest=MarkdownNote.resolve(e.getKey(),target,inventory);if(dest==null||!texts.containsKey(dest.path())||dest.path().equals(e.getKey()))continue;if(label.isBlank())label=MarkdownNote.displayName(dest.path());result.add(new Link("L"+(result.size()+1),e.getKey(),dest.path(),matcher.start(),matcher.end(),label,raw.substring(matcher.start(),matcher.end())));}}return List.copyOf(result);}
    static final java.util.regex.Pattern HEADING=java.util.regex.Pattern.compile("(?m)^ {0,3}#{1,6}\\s+(.+?)\\s*#*\\s*$");
    static boolean headingExists(String raw,String anchor){if(anchor.isBlank()||anchor.startsWith("^"))return true;String wanted=MarkdownNote.slug(anchor);var m=HEADING.matcher(DocumentGraph.maskFences(raw));while(m.find())if(MarkdownNote.slug(m.group(1)).equals(wanted))return true;return false;}
    static List<Link> degradedLinks(Map<String,String> texts,Collection<String> inventory){
        var out=new ArrayList<Link>();for(var entry:texts.entrySet()){String id=entry.getKey(),raw=entry.getValue();var m=DocumentGraph.LINK.matcher(DocumentGraph.maskFences(raw));while(m.find()){
            String target,label;if(m.group(1)!=null){var parts=m.group(1).split("\\|",2);target="wiki:"+parts[0];label=parts.length>1?parts[1]:parts[0];}else{target=m.group(3);label=m.group(2);}
            // Only local Markdown destinations. External URLs and attachments are not broken notes.
            String path=target.startsWith("wiki:")?target.substring(5):target;String base=path.split("#",2)[0];if(base.contains(":")||base.startsWith("/"))continue;if(!target.startsWith("wiki:")&&!base.isBlank()&&!base.toLowerCase(Locale.ROOT).endsWith(".md"))continue;
            var dest=MarkdownNote.resolve(id,target,inventory);String problem=dest==null?"Unresolved note destination":texts.containsKey(dest.path())&&!headingExists(texts.get(dest.path()),dest.anchor())?"Heading not found in sampled destination":"";
            if(!problem.isEmpty()){if(label.isBlank())label=path;out.add(new Link("D"+(out.size()+1),id,dest==null?"":dest.path(),m.start(),m.end(),label,raw.substring(m.start(),m.end()),problem));}
        }}return out;
    }
    static Context prepareExtraction(Vault v,DocumentGraph.Data graph,AntColony.Sample sample)throws IOException{
        var visits=sample.visits();var ranked=new ArrayList<AntColony.Visit>();for(var visit:visits){var doc=graph.docs().get(visit.note());if(doc!=null&&AntExtract.eligible(visit.note(),doc.length(),visit.start(),visit.end()))ranked.add(visit);}
        ranked.sort(Comparator.<AntColony.Visit>comparingDouble(x->Math.abs(x.end()-x.start())*graph.docs().get(x.note()).length()).reversed());var inventory=v.notes(false);var attempted=new HashSet<String>();
        for(var visit:ranked){String id=visit.note();if(!attempted.add(id)||!inventory.contains(id))continue;String raw;try{raw=v.read(id);}catch(NoSuchFileException ex){continue;}if(raw.length()!=graph.docs().get(id).length())continue;
            var sections=AntExtract.candidates(id,raw,visits);if(sections.isEmpty())continue;
            return new Context(Map.of(id,raw),List.of(),obj("ant",sample.ant(),"task","extract","source",id,"source_title",graph.docs().get(id).title(),"source_characters",raw.length(),"oversized",raw.length()>AntExtract.ORDINARY_TARGET,"sections",sections),inventory);
        }return new Context(Map.of(),List.of(),obj("ant",sample.ant(),"task","extract","sections",arr()),inventory);
    }
    static Map<String,Set<String>> adjacency(DocumentGraph.Data graph){var adj=new HashMap<String,Set<String>>();for(var edge:graph.edges()){if(edge.from().equals(edge.to()))continue;adj.computeIfAbsent(edge.from(),k->new TreeSet<>()).add(edge.to());adj.computeIfAbsent(edge.to(),k->new TreeSet<>()).add(edge.from());}return adj;}
    static String localHub(Set<String> observed,Map<String,Set<String>> adj,long serial){var hubs=observed.stream().filter(id->adj.getOrDefault(id,Set.of()).size()>=2).sorted(Comparator.<String>comparingInt(id->adj.get(id).size()).reversed().thenComparing(Comparator.<String>comparingLong(id->adj.get(id).stream().filter(observed::contains).count()).reversed()).thenComparing(Comparator.naturalOrder())).toList();if(hubs.isEmpty())return "";return serial%5==0&&hubs.size()>1?hubs.get(1):hubs.get(0);}
    static Set<String> words(DocumentGraph.Doc doc){var words=new HashSet<String>();for(var w:doc.words())words.add(w.text().toLowerCase(Locale.ROOT));var m=DocumentGraph.WORD.matcher(doc.title().toLowerCase(Locale.ROOT));while(m.find())if(m.group().length()>2&&!DocumentGraph.STOP.contains(m.group()))words.add(m.group());return words;}
    static double affinity(Set<String> a,Set<String> b,Map<String,Integer> df,int total){double score=0;for(String word:a)if(b.contains(word))score+=Math.log1p((double)total/(1+df.getOrDefault(word,0)));return score/Math.sqrt(Math.max(1,a.size())*Math.max(1,b.size()));}
    // Bare paths can be intentional remnants of Cut/Nest. Only inspect complete,
    // resolvable standalone references outside code; never create links automatically.
    static final java.util.regex.Pattern BARE_REFERENCE=java.util.regex.Pattern.compile("(?m)^[ \\t]*(?:(?:[-+*]|\\d+[.)])[ \\t]+)?([^\\r\\n]+?)[ \\t]*$");
    static final String BARE_PROBLEM="Unlinked note reference (possibly intentional pruning)";
    static List<Link> bareReferences(Map<String,String> texts,Collection<String> inventory){
        var out=new ArrayList<Link>();for(var entry:texts.entrySet()){
            String id=entry.getKey(),raw=entry.getValue();var m=BARE_REFERENCE.matcher(DocumentGraph.maskFences(raw));
            while(m.find()){
                String value=m.group(1).strip();if(!value.toLowerCase(Locale.ROOT).endsWith(".md")||value.contains("[")||value.contains("]")||value.contains("\u0060")||value.startsWith("#")||value.startsWith(">")||value.contains(":"))continue;
                // Don't mistake arbitrary filenames in prose for vault paths.
                if(!value.contains("/")&&!value.contains("\\")&&!value.matches("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.md"))continue;
                var dest=MarkdownNote.resolve(id,value,inventory,false);
                if(dest==null||dest.path().equals(id))continue;
                int start=m.start(1),end=m.end(1);while(start<end&&Character.isWhitespace(raw.charAt(start)))start++;while(end>start&&Character.isWhitespace(raw.charAt(end-1)))end--;
                String exact=raw.substring(start,end);
                if(!exact.equals(value))continue;
                out.add(new Link("P"+(out.size()+1),id,dest.path(),start,end,value,exact,BARE_PROBLEM));
            }
        }return out;
    }
    static String title(Context c,String path){
        return MarkdownNote.headingTitle(c.texts.getOrDefault(path,""),MarkdownNote.displayName(path));
    }
    static String readable(Context c,Link l){
        return l.to.isBlank()?l.label:MarkdownNote.readableLabel(l.label,l.to,title(c,l.to));
    }
    record Pair(String first,String second,double score){}
    static List<Pair> pairs(List<String> neighbors,Map<String,Set<String>> words,Map<String,Integer> df,int total){var pairs=new ArrayList<Pair>();for(int i=0;i<neighbors.size();i++)for(int j=i+1;j<neighbors.size();j++){String a=neighbors.get(i),b=neighbors.get(j);pairs.add(new Pair(a,b,affinity(words.get(a),words.get(b),df,total)));}pairs.sort(Comparator.comparingDouble(Pair::score).reversed());return pairs;}
    static Context prepare(Vault v,DocumentGraph.Data graph,AntColony.Sample sample)throws IOException{
        if(sample.assignment().equals("extract"))return prepareExtraction(v,graph,sample);
        if(sample.assignment().equals("guidebook"))return GuidebookAbsorption.prepare(v,graph,sample);
        var encountered=new LinkedHashSet<String>();var seen=sample.encountered();for(int i=seen.size()-1;i>=0;i--)encountered.add(seen.get(i));var visits=sample.visits();for(int i=visits.size()-1;i>=0;i--){encountered.add(visits.get(i).note());encountered.add(visits.get(i).target());}
        encountered.retainAll(graph.docs().keySet());var adj=adjacency(graph);long serial=sample.serial()+sample.ant();String hub=localHub(encountered,adj,serial);var ids=new LinkedHashSet<String>();var words=new HashMap<String,Set<String>>();var df=new HashMap<String,Integer>();for(var doc:graph.docs().values()){var ws=words(doc);words.put(doc.path(),ws);for(String w:ws)df.merge(w,1,Integer::sum);}int total=words.size();
        String fringe=encountered.stream().filter(id->(!id.equals(hub)||sample.assignment().equals("forage"))&&adj.getOrDefault(id,Set.of()).size()<=2).min(Comparator.comparingInt(id->adj.getOrDefault(id,Set.of()).size())).orElse("");
        // Spend some decisions on the beard, even when a hub was also encountered.
        boolean forage=!fringe.isBlank()&&(hub.isBlank()||sample.assignment().equals("forage")||sample.assignment().isBlank()&&Math.floorMod(serial,3)==0);var suggestedPairs=new ArrayList<Pair>();var forageTargets=new ArrayList<String>();
        if(forage){ids.add(fringe);var excluded=adj.getOrDefault(fringe,Set.of());var targets=graph.docs().keySet().stream().filter(id->!id.equals(fringe)&&!excluded.contains(id)).sorted(Comparator.<String>comparingDouble(id->affinity(words.get(fringe),words.get(id),df,total)).reversed().thenComparing(Comparator.comparingInt((String id)->adj.getOrDefault(id,Set.of()).size()).reversed()).thenComparing(Comparator.naturalOrder())).limit(4).toList();for(String id:targets)if(affinity(words.get(fringe),words.get(id),df,total)>0){ids.add(id);forageTargets.add(id);}for(String id:encountered)if(ids.size()<6&&!id.equals(fringe)&&!excluded.contains(id)){ids.add(id);if(!forageTargets.contains(id))forageTargets.add(id);}}
        else if(!hub.isBlank()){ids.add(hub);var neighbors=new ArrayList<>(adj.get(hub));Collections.shuffle(neighbors,new Random(Objects.hash(sample.ant(),sample.serial(),hub)));if(neighbors.size()>96)neighbors=new ArrayList<>(neighbors.subList(0,96));var ranked=pairs(neighbors,words,df,total);if(!ranked.isEmpty()){int window=Math.min(4,ranked.size());var first=ranked.get(Math.floorMod(serial,window));suggestedPairs.add(first);ids.add(first.first());ids.add(first.second());for(var pair:ranked){if(suggestedPairs.size()>=3)break;if(pair.equals(first))continue;int extra=(ids.contains(pair.first())?0:1)+(ids.contains(pair.second())?0:1);if(ids.size()+extra<=6){suggestedPairs.add(pair);ids.add(pair.first());ids.add(pair.second());}}}}
        for(String id:encountered)if(ids.size()<MAX_NOTES)ids.add(id);
        for(String root:List.copyOf(ids)){for(String id:adj.getOrDefault(root,Set.of())){if(ids.size()>=MAX_NOTES)break;ids.add(id);}}
        var texts=new LinkedHashMap<String,String>();var rows=new ArrayList<Object>();var inventory=v.notes(false);for(String id:ids){if(!inventory.contains(id))continue;String raw;try{raw=v.read(id);}catch(NoSuchFileException ex){continue;}texts.put(id,raw);var visit=visits.stream().filter(x->x.note().equals(id)).reduce((a,b)->b).orElse(null);double fraction=visit==null?.5:(visit.start()+visit.end())/2;var doc=graph.docs().get(id);rows.add(obj("path",id,"title",doc.title(),"distinct_neighbors",adj.getOrDefault(id,Set.of()).size(),"keywords",doc.words().stream().limit(10).map(DocumentGraph.Word::text).toList(),"opening",excerpt(raw,0,350),"passage",excerpt(raw,fraction,850)));}
        // Include one actual destination for a bare reference even if the walker did not visit it.
        for(var ref:bareReferences(texts,inventory)){if(texts.containsKey(ref.to))continue;try{String raw=v.read(ref.to);texts.put(ref.to,raw);var doc=graph.docs().get(ref.to);rows.add(obj("path",ref.to,"title",MarkdownNote.headingTitle(raw,MarkdownNote.displayName(ref.to)),"distinct_neighbors",adj.getOrDefault(ref.to,Set.of()).size(),"keywords",doc==null?List.of():doc.words().stream().limit(10).map(DocumentGraph.Word::text).toList(),"opening",excerpt(raw,0,350),"passage",excerpt(raw,.5,850)));break;}catch(NoSuchFileException ignored){}}
        var bare=bareReferences(texts,inventory).stream().filter(l->texts.containsKey(l.to)).toList();
        var degraded=degradedLinks(texts,inventory);var all=links(texts,inventory).stream().filter(l->degraded.stream().noneMatch(d->d.from.equals(l.from)&&d.start==l.start)).toList();var ordered=new LinkedHashSet<Link>();var groups=new ArrayList<Object>();
        // Present small, deliberately related pairs instead of requiring a single concept for all neighbors.
        if(!forage&&!hub.isBlank()){for(var pair:suggestedPairs){var group=new ArrayList<Link>();for(String other:List.of(pair.first(),pair.second())){var representative=all.stream().filter(l->l.from.equals(hub)&&l.to.equals(other)||l.to.equals(hub)&&l.from.equals(other)).findFirst();representative.ifPresent(group::add);}if(group.size()==2){ordered.addAll(group);var shared=new TreeSet<>(words.get(pair.first()));shared.retainAll(words.get(pair.second()));groups.add(obj("hub",hub,"links",group.stream().map(Link::id).toList(),"neighbors",List.of(pair.first(),pair.second()),"shared_terms",shared,"total_distinct_neighbors",adj.getOrDefault(hub,Set.of()).size()));}}}
        for(var l:bare)if(ordered.size()<MAX_LINKS)ordered.add(l);
        for(var l:degraded)if(ordered.size()<MAX_LINKS)ordered.add(l);
        // Also expose other actual connections for standalone cuts or useful additional nests.
        for(String id:texts.keySet()){var byNeighbor=new LinkedHashMap<String,Link>();for(var l:all){String other=l.from.equals(id)?l.to:l.to.equals(id)?l.from:null;if(other!=null)byNeighbor.putIfAbsent(other,l);}for(var l:byNeighbor.values())if(ordered.size()<MAX_LINKS)ordered.add(l);}
        for(var l:all)if(ordered.size()<MAX_LINKS)ordered.add(l);ordered.addAll(all);var links=List.copyOf(ordered);var connections=links.stream().limit(MAX_LINKS).map(l->obj("id",l.id,"from",l.from,"to",l.to,"label",l.to.isBlank()?l.label:MarkdownNote.readableLabel(l.label,l.to,MarkdownNote.headingTitle(texts.getOrDefault(l.to,""),MarkdownNote.displayName(l.to))),"problem",l.problem,"context",excerpt(texts.get(l.from),l.start/(double)Math.max(1,texts.get(l.from).length()),160))).toList();
        return new Context(texts,links,obj("ant",sample.ant(),"encountered",seen.stream().filter(texts::containsKey).distinct().toList(),"task",forage?"forage":hub.isBlank()?"local":"differentiate","primary_hub",forage?"":hub,"fringe_note",forage?fringe:"","forage_targets",forageTargets.stream().filter(texts::containsKey).toList(),"notes",rows,"nest_candidates",groups,"links",connections),inventory);
    }
    static String path(Context c,Map<String,Object> reply,String key)throws IOException{String id=s(reply,key);if(!c.texts.containsKey(id))throw new IOException("Ant chose a note outside its local sample");return id;}
    static List<Link> selected(Context c,Map<String,Object> reply)throws IOException{if(!(reply.get("links") instanceof List<?> ids)||ids.isEmpty()||ids.size()>12)throw new IOException("Ant must choose 1–12 visible link IDs");var out=new ArrayList<Link>();var used=new HashSet<String>();for(Object id:ids){if(!(id instanceof String key)||!used.add(key))throw new IOException("Duplicate or invalid link ID");var link=c.links.stream().limit(MAX_LINKS).filter(l->l.id.equals(key)).findFirst().orElseThrow(()->new IOException("Ant chose an unknown link"));out.add(link);}return out;}
    static String appendLink(String text,String from,String to,String label){return text+"\n\n"+Vault.markdownLink(from,to,label)+"\n";}
    static String plain(String label){return label.replace("[","\\[").replace("]","\\]");}
    static Plan plan(Context c,Map<String,Object> reply)throws IOException{
        if(s(c.input(),"task").equals("guidebook"))return GuidebookAbsorption.plan(c,reply);
        String action=s(reply,"action"),reason=s(reply,"reason").strip(),from="",to="",nest="";if(reason.length()>2000)reason=reason.substring(0,2000);var before=new LinkedHashMap<String,String>();var after=new LinkedHashMap<String,String>();var provenance=obj();
        switch(action){
            case "none" -> {}
            case "carry","weave" -> {
                if(action.equals("weave")&&reply.get("links") instanceof List<?>){
                    var selected=selected(c,reply);if(selected.size()!=1||!selected.get(0).problem.equals(BARE_PROBLEM))throw new IOException("In-place weave requires one bare reference ID");
                    var l=selected.get(0);from=l.from;to=l.to;if(!c.texts.containsKey(to))throw new IOException("Reference destination not sampled");
                    String raw=c.texts.get(from);if(!raw.substring(l.start,l.end).equals(l.raw))throw new IOException("Reference changed");
                    before.put(from,raw);after.put(from,raw.substring(0,l.start)+Vault.markdownLink(from,to,title(c,to))+raw.substring(l.end));
                }else{
                    from=path(c,reply,"from");to=path(c,reply,"to");if(from.equals(to))throw new IOException("Ant selected the same note twice");
                    if(action.equals("weave")){final String aa=from,bb=to;if(c.links.stream().anyMatch(l->l.from.equals(aa)&&l.to.equals(bb)&&!l.problem.equals(BARE_PROBLEM)))throw new IOException("Link already exists");before.put(from,c.texts.get(from));after.put(from,appendLink(c.texts.get(from),from,to,title(c,to)));}
                }
            }
            case "extract" -> {
                if(!s(c.input,"task").equals("extract"))throw new IOException("No traversed sections were offered");String section=s(reply,"section");Map<String,Object> chosen=null;for(Object row:list(c.input.get("sections"))){var candidate=map(row);if(s(candidate,"id").equals(section)){chosen=candidate;break;}}if(chosen==null)throw new IOException("Ant chose an unknown traversed section");
                from=s(chosen,"path");String raw=c.texts.get(from),title=s(reply,"title").strip();int start=n(chosen,"start",-1),end=n(chosen,"end",-1);
                if(raw==null||start<0||end>raw.length()||end-start<AntExtract.MIN_SECTION||end-start>AntExtract.MAX_SECTION||!raw.substring(start,end).equals(s(chosen,"text"))||from.startsWith("Discoveries/")||from.startsWith("Prompts/"))throw new IOException("Invalid extraction range");
                if(title.isBlank()||title.length()>160||title.contains("\n")||title.contains("\r")||DocumentGraph.LINK.matcher(title).find())throw new IOException("Extraction requires a short descriptive title");
                var covered=AntExtract.coverage(raw);
                if(covered==null||covered.size()>=AntExtract.MAX_COVERAGE||AntExtract.overlaps(covered,start,end)||!AntExtract.safeBoundary(raw,start)||!AntExtract.safeBoundary(raw,end)||!AntExtract.closedFences(raw)||!Vault.hash(raw).equals(s(chosen,"revision"))||n(chosen,"total",-1)!=raw.length())throw new IOException("Extraction source revision or coverage changed");
                nest=NoteNames.unique(NoteNames.parent(from),title,c.inventory);String original=raw.substring(start,end);
                var evidence=EvidencePassage.of(from,raw,Vault.hash(raw),start,end,false);
                String linkedCopy=AntExtract.linkedCopy(from,nest,original,c.inventory);
                provenance.put("extraction_v1",obj("source",evidence.json(),"destination",nest,"passage_hash",Vault.hash(original),"links_rebased",!linkedCopy.equals(original)));
                before.put(from,raw);before.put(nest,null);
                after.put(from,raw+"\n\n"+AntExtract.marker(raw,start,end)+"\n"+Vault.markdownLink(from,nest,title)+"\n");
                after.put(nest,"# "+title+"\n\n"+linkedCopy+"\n\n---\n\n"+(linkedCopy.equals(original)?"":"Link destinations normalized to preserve the original references. Exact passage retained in source and mutation journal.\n\n")+"Source: "+Vault.markdownLink(nest,from,title(c,from))+" (original UTF-16 range "+start+"–"+end+", revision "+evidence.revision()+").\n");
            }
            case "cut","nest" -> {var chosen=selected(c,reply);String title="",note="";if(action.equals("cut")&&chosen.size()!=1)throw new IOException("Cut selects exactly one occurrence");
                if(action.equals("nest")){from=path(c,reply,"hub");var neighbors=new HashSet<String>();for(var l:chosen){if(!l.problem.isBlank())throw new IOException("Nest requires actual connected neighbors");if(l.from.equals(from))neighbors.add(l.to);else if(l.to.equals(from))neighbors.add(l.from);else throw new IOException("Nest links must share the selected hub");}if(neighbors.size()<2)throw new IOException("Nest must mediate at least two distinct neighbors");final String h=from;chosen=c.links.stream().filter(l->l.from.equals(h)&&neighbors.contains(l.to)||l.to.equals(h)&&neighbors.contains(l.from)).toList();title=s(reply,"title").strip();note=s(reply,"note").strip();if(title.isBlank()||title.length()>160||title.contains("\n")||note.isBlank()||note.length()>5000||DocumentGraph.LINK.matcher(title+"\n"+note).find())throw new IOException("Nest requires a short title and link-free explanation");nest=NoteNames.unique("Nests",title,c.inventory);}
                var grouped=new LinkedHashMap<String,List<Link>>();for(var l:chosen)grouped.computeIfAbsent(l.from,k->new ArrayList<>()).add(l);
                for(var group:grouped.entrySet()){String id=group.getKey(),original=c.texts.get(id);var revised=new StringBuilder(original);for(var l:group.getValue().stream().sorted(Comparator.comparingInt(Link::start).reversed()).toList()){if(!original.substring(l.start,l.end).equals(l.raw))throw new IOException("Link occurrence changed");revised.replace(l.start,l.end,plain(readable(c,l)));}before.put(id,original);after.put(id,action.equals("nest")?appendLink(revised.toString(),id,nest,title):revised.toString());}
                if(action.equals("nest")){var content=new StringBuilder("# "+title+"\n\n"+GuidebookAbsorption.GENERATED+"\n\n"+note+"\n\n## Connections\n\n");var targets=new LinkedHashSet<String>();for(var l:chosen)targets.add(l.to);for(String target:targets)content.append("- ").append(Vault.markdownLink(nest,target,title(c,target))).append('\n');before.put(nest,null);after.put(nest,content.toString());}
            }
            default -> throw new IOException("Unknown ant action: "+action);
        }return new Plan(action,reason,from,to,nest,before,after,provenance);
    }
    static Result apply(Vault v,Context context,Plan plan,int ant)throws IOException{
        if(plan.after.isEmpty())return new Result(plan,"");
        String id=MutationService.newId();
        var metadata=obj("ant",ant,"action",plan.action,"reason",plan.reason,"remnants",LinkRemnants.capture(context,plan));
        metadata.putAll(plan.provenance());
        if(plan.action().equals("guidebook")){
            synchronized(v){
                if(!new TreeSet<>(v.freshNotes(false)).equals(new TreeSet<>(context.inventory())))throw new IOException("Guidebook inventory changed; reconsider absorption");
                var deleted=plan.after.entrySet().stream().filter(e->e.getValue()==null).map(Map.Entry::getKey).toList();
                if(deleted.size()!=2||!GuidebookAbsorption.generated(v,deleted,context.texts).containsAll(deleted))throw new IOException("Guidebook generation provenance changed");
                v.mutations.commit(id,context.texts,plan.before,plan.after,metadata);
            }
        }else if(plan.action().equals("extract"))v.mutations.commit(id,context.texts,plan.before,plan.after,metadata);
        else v.mutations.commitCompatible(id,context.texts,plan.before,plan.after,metadata);
        return new Result(plan,id);
    }
    static String undo(Vault v)throws IOException{return v.mutations.undoLatestAnt();}
}
