package chatterbox;

import java.util.*;
import java.util.regex.Pattern;
import static chatterbox.Json.*;

/** Extraction candidates are original source ranges, never model-invented offsets or rewritten text. */
final class AntExtract {
    static final int MIN_NOTE=6000,MIN_SECTION=300,MAX_SECTION=3200,MAX_CANDIDATES=3;
    static final int ORDINARY_TARGET=18000, MAX_COVERAGE=8192;
    static final String MARK="<!-- cb-extract-v1 ", MARK2="<!-- cb-extract-v2 ";
    private static final Pattern COVERAGE=Pattern.compile("(?m)^<!-- cb-extract-v([12]) (\\d+):(\\d+) ([0-9a-f]{64})(?: ([A-Za-z0-9_-]+))? -->\\r?$");
    private static final int ANCHOR_CHARS=64, MAX_REANCHOR_MATCHES=256;
    record Span(int start,int end){}
    private static boolean hasMarker(String raw){return raw.contains(MARK)||raw.contains(MARK2);}
    private static String anchor(String passage){
        int end=Math.min(ANCHOR_CHARS,passage.length());
        if(!safeBoundary(passage,end))end--;
        return passage.substring(0,end);
    }
    private static boolean exact(String raw,int start,int end,String hash){
        return start>=0&&end>start&&end<=raw.length()&&safeBoundary(raw,start)&&safeBoundary(raw,end)&&Vault.hash(raw.substring(start,end)).equals(hash);
    }
    /** Locate a moved passage by a bounded exact search, never fuzzy matching.
        A new ambiguous position or changed passage is a refusal. */
    private static Span relocate(String raw,int limit,int start,int length,String hash,String needle){
        if(needle.isEmpty()||needle.length()>length||length<MIN_SECTION||length>MAX_SECTION)return null;
        if(start>=0&&start<=limit-length&&raw.startsWith(needle,start)&&exact(raw,start,start+length,hash))return new Span(start,start+length);
        Span found=null;int matches=0;
        for(int at=raw.indexOf(needle);at>=0&&at<=limit-length;at=raw.indexOf(needle,at+1)){
            if(++matches>MAX_REANCHOR_MATCHES)return null;
            if(exact(raw,at,at+length,hash)){
                if(found!=null)return null;
                found=new Span(at,at+length);
            }
        }
        return found;
    }
    /** Coverage is atomic with source and child publication. V1 remains readable;
        V2 uses an exact passage fingerprint and a bounded prefix anchor. */
    static List<Span> coverage(String raw){
        var spans=new ArrayList<Span>();var m=COVERAGE.matcher(raw);
        int count=0,at=0,maxLegacyEnd=-1;String legacyHash="";
        while((at=raw.indexOf("<!-- cb-extract-v",at))>=0){count++;at+=16;if(count>MAX_COVERAGE)return null;}
        try{
            while(m.find()){
                int start=Integer.parseInt(m.group(2)),end=Integer.parseInt(m.group(3));
                if(start<0||end<=start||end-start>MAX_SECTION||end-start<MIN_SECTION)return null;
                if(m.group(1).equals("1")){
                    if(m.group(5)!=null||end>m.start()||end>raw.length())return null;
                    spans.add(new Span(start,end));
                    if(end>maxLegacyEnd){maxLegacyEnd=end;legacyHash=m.group(4);}
                }else{
                    if(m.group(5)==null||m.group(5).length()>512)return null;
                    String needle=new String(Base64.getUrlDecoder().decode(m.group(5)),java.nio.charset.StandardCharsets.UTF_8);
                    if(needle.length()>ANCHOR_CHARS)return null;
                    var span=relocate(raw,m.start(),start,end-start,m.group(4),needle);
                    if(span==null)return null;
                    spans.add(span);
                }
            }
        }catch(IllegalArgumentException ex){return null;}
        if(spans.size()!=count||maxLegacyEnd>=0&&!Vault.hash(raw.substring(0,maxLegacyEnd)).equals(legacyHash))return null;
        spans.sort(Comparator.comparingInt(Span::start));
        int previous=-1;for(var span:spans){if(span.start()<previous)return null;previous=span.end();}
        return List.copyOf(spans);
    }
    static boolean overlaps(List<Span> covered,int start,int end){
        int lo=0,hi=covered.size();while(lo<hi){int mid=(lo+hi)/2;if(covered.get(mid).end()<=start)lo=mid+1;else hi=mid;}
        return lo<covered.size()&&covered.get(lo).start()<end;
    }
    static String marker(String raw,int start,int end){
        String passage=raw.substring(start,end);
        String prefix=Base64.getUrlEncoder().withoutPadding().encodeToString(anchor(passage).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return MARK2+start+":"+end+" "+Vault.hash(passage)+" "+prefix+" -->";
    }
    static boolean safeBoundary(String raw,int at){return at<=0||at>=raw.length()||!Character.isLowSurrogate(raw.charAt(at));}
    /** Only split very long plain prose at existing whitespace; complex Markdown is deferred. */
    static List<Span> splitLarge(String raw,Span block){
        if(block.end()-block.start()<=MAX_SECTION)return List.of(block);
        String text=raw.substring(block.start(),block.end());
        if(text.stripLeading().startsWith("#")||text.indexOf(96)>=0||text.indexOf('~')>=0||text.indexOf('<')>=0||text.indexOf('|')>=0||text.indexOf('\\')>=0||text.indexOf('*')>=0)return List.of();
        // Only recognized complete inline links may contain brackets. Do not split them.
        var protectedLinks=new ArrayList<Span>();var links=DocumentGraph.LINK.matcher(text);
        var plain=new StringBuilder(text);
        while(links.find()){protectedLinks.add(new Span(block.start()+links.start(),block.start()+links.end()));for(int i=links.start();i<links.end();i++)plain.setCharAt(i,' ');}
        if(plain.indexOf("[")>=0||plain.indexOf("]")>=0)return List.of();
        for(String line:text.split("\\n",-1)){
            String trimmed=line.stripLeading();
            if(line.startsWith("    ")||line.startsWith("\t")||trimmed.startsWith("#")||trimmed.startsWith(">")||trimmed.matches("(?:[-+] |\\d+[.)] ).*"))return List.of();
        }
        var result=new ArrayList<Span>();int start=block.start();
        while(block.end()-start>MAX_SECTION){
            int end=start+MAX_SECTION;
            while(end>start+MIN_SECTION&&(!safeBoundary(raw,end)||!Character.isWhitespace(raw.charAt(end-1))||inside(protectedLinks,end)))end--;
            if(end<=start+MIN_SECTION)return List.of();
            result.add(new Span(start,end));start=end;
        }
        if(block.end()>start)result.add(new Span(start,block.end()));
        return result;
    }
    private static boolean inside(List<Span> links,int point){for(var span:links)if(span.start()<point&&point<span.end())return true;return false;}
    /** Keep the copied text verbatim except where a link would resolve differently.
        The immutable evidence remains in the source and journal. */
    static String linkedCopy(String from,String to,String passage,Collection<String> inventory)throws java.io.IOException{
        var prior=new MarkdownNote.PathLookup(inventory);
        var paths=new LinkedHashSet<String>(inventory);paths.add(to);
        var next=new MarkdownNote.PathLookup(paths);
        var matcher=DocumentGraph.LINK.matcher(DocumentGraph.maskFences(passage));
        var result=new StringBuilder();int at=0;
        while(matcher.find()){
            String raw,label;
            if(matcher.group(1)!=null){
                var parts=matcher.group(1).split("\\|",2);raw="wiki:"+parts[0];label=parts.length==2?parts[1]:parts[0];
            }else{raw=matcher.group(3);label=matcher.group(2);}
            var before=MarkdownNote.resolve(from,raw,prior);
            var after=MarkdownNote.resolve(to,raw,next);
            result.append(passage,at,matcher.start());
            if(Objects.equals(before,after))result.append(passage,matcher.start(),matcher.end());
            else{
                if(before==null)throw new java.io.IOException("Extraction would bind a previously unresolved link: "+raw);
                String link=Vault.markdownLink(to,before.path(),label.isBlank()?MarkdownNote.displayName(before.path()):label);
                if(!before.anchor().isBlank()){
                    String encoded;
                    try{encoded=new java.net.URI(null,null,null,before.anchor()).toASCIIString().substring(1).replace(")","%29").replace("(","%28");}
                    catch(java.net.URISyntaxException ex){throw new java.io.IOException("Invalid copied link anchor",ex);}
                    link=link.substring(0,link.length()-1)+"#"+encoded+")";
                }
                result.append(link);
            }
            at=matcher.end();
        }
        return result.append(passage,at,passage.length()).toString();
    }
    static boolean closedFences(String raw){
        char fence=0;int length=0;
        for(int at=0;at<raw.length();){
            int nl=raw.indexOf('\n',at),end=nl<0?raw.length():nl+1;String line=raw.substring(at,end).strip();int run=0;
            if(!line.isEmpty()&&(line.charAt(0)==96||line.charAt(0)=='~'))while(run<line.length()&&line.charAt(run)==line.charAt(0))run++;
            if(fence==0&&run>=3){fence=line.charAt(0);length=run;}
            else if(fence!=0&&run>=length&&line.charAt(0)==fence&&line.substring(run).isBlank())fence=0;
            at=end;
        }
        return fence==0;
    }
    static boolean eligible(String path,int length,double from,double to){return length>=MIN_NOTE&&!path.startsWith("Discoveries/")&&!path.startsWith("Prompts/")&&Math.abs(from-to)*length>=MIN_SECTION;}
    // Protect the title and imported conversation metadata. Keep fenced code and paragraphs intact.
    static List<Span> blocks(String raw){
        var result=new ArrayList<Span>();int start=-1,at=0;char fence=0;int fenceLength=0;
        while(at<raw.length()){
            int nl=raw.indexOf('\n',at),end=nl<0?raw.length():nl+1;String line=raw.substring(at,end).strip();
            int run=0;if(!line.isEmpty()&&(line.charAt(0)=='`'||line.charAt(0)=='~'))while(run<line.length()&&line.charAt(run)==line.charAt(0))run++;
            boolean blank=line.isEmpty()&&fence==0;
            if(blank){if(start>=0){result.add(new Span(start,at));start=-1;}}
            else {if(start<0)start=at;if(fence==0&&run>=3){fence=line.charAt(0);fenceLength=run;}else if(fence!=0&&run>=fenceLength&&line.charAt(0)==fence&&line.substring(run).isBlank())fence=0;}
            at=end;
        }
        // Never split an unfinished fenced block off the end of a file.
        if(start>=0&&fence==0)result.add(new Span(start,raw.length()));return result;
    }
    static int protectedPrefix(String raw,List<Span> blocks){
        int end=0;for(var b:blocks){String t=raw.substring(b.start,b.end).stripLeading();if(t.startsWith("# ")||t.startsWith("Source: ChatGPT export")||t.startsWith("Conversation ID:")||t.startsWith("Created:")||t.startsWith("_Export has no active branch")){end=b.end;continue;}break;}return end;
    }
    static List<Span> ranges(String raw,double from,double to){var covered=coverage(raw);return covered==null||!closedFences(raw)?List.of():ranges(raw,from,to,covered);}
    private static List<Span> ranges(String raw,double from,double to,List<Span> covered){
        int lo=(int)Math.floor(AntColony.clamp(Math.min(from,to))*raw.length()),hi=(int)Math.ceil(AntColony.clamp(Math.max(from,to))*raw.length());
        var originalBlocks=blocks(raw);int prefix=protectedPrefix(raw,originalBlocks);lo=Math.max(lo,prefix);
        var blocks=new ArrayList<Span>();for(var block:originalBlocks){if(hasMarker(raw.substring(block.start(),block.end())))continue;blocks.addAll(splitLarge(raw,block));}
        double middle=(lo+hi)/2.0;var candidates=new ArrayList<Span>();
        // Complete contiguous blocks wholly inside the traversed range. Start at headings or paragraphs.
        for(int i=0;i<blocks.size();i++){var first=blocks.get(i);if(first.start<lo||first.end>hi||first.end-first.start>MAX_SECTION||overlaps(covered,first.start,first.end))continue;
            int end=first.end;for(int j=i+1;j<blocks.size();j++){var next=blocks.get(j);if(next.end>hi||next.end-first.start>MAX_SECTION||overlaps(covered,first.start,next.end)||!raw.substring(end,next.start).isBlank())break;if(end-first.start>=MIN_SECTION&&raw.substring(next.start,Math.min(next.end,next.start+8)).startsWith("## "))break;end=next.end;}
            if(end-first.start>=MIN_SECTION&&safeBoundary(raw,first.start)&&safeBoundary(raw,end))candidates.add(new Span(first.start,end));
        }
        candidates.sort(Comparator.comparingDouble(x->Math.abs((x.start+x.end)/2.0-middle)));var chosen=new ArrayList<Span>();
        for(var candidate:candidates){if(chosen.stream().anyMatch(x->x.start<candidate.end&&candidate.start<x.end))continue;chosen.add(candidate);if(chosen.size()>=MAX_CANDIDATES)break;}return chosen;
    }
    static List<Object> candidates(String path,String raw,List<AntColony.Visit> visits){var out=new ArrayList<Object>();var seen=new ArrayList<Span>();var covered=coverage(raw);if(covered==null||covered.size()>=MAX_COVERAGE||!closedFences(raw))return out;String revision=Vault.hash(raw);
        for(int i=visits.size()-1;i>=0&&out.size()<MAX_CANDIDATES;i--){var visit=visits.get(i);if(!path.equals(visit.note())||!eligible(path,raw.length(),visit.start(),visit.end()))continue;
            for(var r:ranges(raw,visit.start(),visit.end(),covered)){if(seen.stream().anyMatch(x->x.start<r.end&&r.start<x.end))continue;seen.add(r);out.add(obj("id","S"+(out.size()+1),"path",path,"revision",revision,"start",r.start,"end",r.end,"total",raw.length(),"text",raw.substring(r.start,r.end)));if(out.size()>=MAX_CANDIDATES)break;}}
        return out;
    }
}
