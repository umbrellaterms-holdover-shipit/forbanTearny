package chatterbox;

import java.nio.file.Path;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Lightweight, native-reader block model. No UI objects, disk access or web content. */
final class MarkdownNote {
    record Run(String text,String target,boolean bold,boolean italic,boolean code){}
    record Block(String kind,int level,String marker,String text,List<Run> runs){}
    record Document(String title,List<Block> blocks){}
    static final Pattern HEADING=Pattern.compile("^ {0,3}(#{1,6})\\s+(.*)$");
    static final Pattern ITEM=Pattern.compile("^([ \\t]*)([-+*]|\\d+[.)])\\s+(.*)$");
    static final Pattern INLINE=Pattern.compile("(`+)(.+?)\\1|(!?)\\[([^\\]\\n]*)\\]\\(([^)\\n]+)\\)|\\[\\[([^]\\n]+)]]|<((?:https?://)[^>\\s]+)>|\\*\\*([^*\\n]+)\\*\\*|__([^_\\n]+)__|(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)|(?<![\\w_])_([^_\\n]+)_(?![\\w_])|\\\\([\\\\`*_{}\\[\\]()#+.!-])");
    static List<Run> inline(String text){var out=new ArrayList<Run>();Matcher m=INLINE.matcher(text);int at=0;while(m.find()){if(m.start()>at)out.add(new Run(text.substring(at,m.start()),null,false,false,false));if(m.group(1)!=null)out.add(new Run(m.group(2),null,false,false,true));else if(m.group(4)!=null)out.add(new Run((m.group(3).isEmpty()?"":"Image: ")+m.group(4),m.group(5),false,false,false));else if(m.group(6)!=null){String[] w=m.group(6).split("\\|",2);out.add(new Run(w.length==2?w[1]:w[0],"wiki:"+w[0],false,false,false));}else if(m.group(7)!=null)out.add(new Run(m.group(7),m.group(7),false,false,false));else if(m.group(8)!=null||m.group(9)!=null)out.add(new Run(m.group(8)!=null?m.group(8):m.group(9),null,true,false,false));else if(m.group(10)!=null||m.group(11)!=null)out.add(new Run(m.group(10)!=null?m.group(10):m.group(11),null,false,true,false));else out.add(new Run(m.group(12),null,false,false,false));at=m.end();}if(at<text.length())out.add(new Run(text.substring(at),null,false,false,false));return List.copyOf(out);}
    static void append(List<Block> blocks,String kind,int level,String marker,String text){
        // Bound the size of any individual virtualized cell even for malformed huge paragraphs.
        if(text.isEmpty()){blocks.add(new Block(kind,level,marker,"",List.of()));return;}
        for(int at=0;at<text.length();){int end=Math.min(text.length(),at+4000);if(end<text.length()){int split=text.lastIndexOf(' ',end);if(split>at+2000)end=split+1;if(Character.isHighSurrogate(text.charAt(end-1)))end--;}
            String part=text.substring(at,end);blocks.add(new Block(kind,level,at==0?marker:"",part,kind.equals("code")?List.of(new Run(part,null,false,false,true)):inline(part)));at=end;}
    }
    static void flush(List<Block> blocks,StringBuilder p){if(p.length()!=0){append(blocks,"paragraph",0,"",p.toString());p.setLength(0);}}
    static Document parse(String source,String fallback){var blocks=new ArrayList<Block>();String title=fallback;boolean titled=false;var paragraph=new StringBuilder();String fence="";var code=new StringBuilder();
        for(String line:source.split("\\R",-1)){String trim=line.strip();if(!fence.isEmpty()){if(trim.startsWith(fence)&&trim.substring(fence.length()).replace(String.valueOf(fence.charAt(0)), "").isBlank()){append(blocks,"code",0,"",code.toString());code.setLength(0);fence="";}else{if(code.length()!=0)code.append('\n');code.append(line);}continue;}
            if(trim.startsWith("```")||trim.startsWith("~~~")){flush(blocks,paragraph);char ch=trim.charAt(0);int n=0;while(n<trim.length()&&trim.charAt(n)==ch)n++;fence=trim.substring(0,n);continue;}
            if(trim.isEmpty()){flush(blocks,paragraph);continue;}
            // Internal persistence markers are not reader-visible content.
            if(trim.matches("<!-- cb-chat:[0-9a-fA-F-]{36} -->")){flush(blocks,paragraph);continue;}
            line=line.replaceFirst(" <!-- cb-visit:[0-9a-fA-F-]{36} -->\\s*$","");
            Matcher h=HEADING.matcher(line);Matcher item=ITEM.matcher(line);
            if(trim.startsWith("![")&&trim.endsWith(")")&&inline(trim).size()==1&&inline(trim).get(0).target()!=null){flush(blocks,paragraph);append(blocks,"image",0,"",trim);}
            else if(h.matches()){flush(blocks,paragraph);String t=h.group(2).replaceFirst("\\s+#+\\s*$","");int level=h.group(1).length();if(!titled&&level==1){title=t;titled=true;}append(blocks,"heading",level,"",t);}
            else if(trim.matches("(?:-{3,}|\\*{3,}|_{3,})")){flush(blocks,paragraph);append(blocks,"rule",0,"","");}
            else if(item.matches()){flush(blocks,paragraph);String marker=item.group(2);append(blocks,"list",Math.min(6,item.group(1).length()/2),marker.length()==1?"•":marker,item.group(3));}
            else if(trim.startsWith(">")){flush(blocks,paragraph);append(blocks,"quote",0,"",trim.substring(1).stripLeading());}
            else if(trim.startsWith("|")){flush(blocks,paragraph);if(!trim.matches("[| :\\-]+"))append(blocks,"table",0,"",trim);}
            else{if(paragraph.length()!=0)paragraph.append(' ');paragraph.append(line.strip());if(paragraph.length()>8000)flush(blocks,paragraph);}
        }flush(blocks,paragraph);if(!fence.isEmpty())append(blocks,"code",0,"",code.toString());return new Document(title,List.copyOf(blocks));}
    static String displayName(String path){String name=Path.of(path).getFileName().toString().replaceFirst("(?i)\\.md$","");return name.replaceFirst("(?:--[0-9a-fA-F]{24,}| - [0-9a-fA-F]{8}-[0-9a-fA-F-]{27,})$", "");}
    /** Replace only machine-style path labels; explicit prose aliases are not rewritten. */
    static boolean pathLabel(String label,String destination){
        String value=label.strip().replace('\\','/');String path=destination.replace('\\','/');
        if(value.startsWith("Image: "))return false;
        try{value=URLDecoder.decode(value.replace("+","%2B"),StandardCharsets.UTF_8);}catch(IllegalArgumentException ignored){}
        String basename=path.substring(path.lastIndexOf('/')+1);
        String noExt=basename.replaceFirst("(?i)\\.md$","");
        String tail=value.substring(value.lastIndexOf('/')+1);
        return value.equalsIgnoreCase(path)||value.equalsIgnoreCase(basename)||value.equalsIgnoreCase(noExt)||
            (value.contains("/")&&(tail.equalsIgnoreCase(basename)||tail.equalsIgnoreCase(noExt)));
    }
    static String headingTitle(String text,String fallback){
        var matcher=HEADING.matcher("");
        for(String line:text.substring(0,Math.min(text.length(),8192)).split("\\R")){
            matcher.reset(line);if(matcher.matches()&&matcher.group(1).length()==1){
                String title=matcher.group(2).replaceFirst("\\s+#+\\s*$","").strip();
                if(!title.isBlank())return title.substring(0,Math.min(160,title.length()));
            }
        }return fallback;
    }
    static String readableLabel(String label,String destination,String title){
        return label.isBlank()||pathLabel(label,destination)?title:label;
    }
    static Document withLinkTitles(Document doc,String from,Collection<String> paths,Map<String,String> titles){
        var blocks=new ArrayList<Block>(doc.blocks().size());var resolved=new HashMap<String,Destination>();
        for(var block:doc.blocks()){
            var runs=new ArrayList<Run>();boolean changed=false;
            for(var run:block.runs()){
                if(run.target()==null||run.code()){runs.add(run);continue;}
                String label=run.text();String target=run.target();
                // Most authored links already have descriptive labels. Resolve only path-like labels.
                String candidate=label.strip();
                if(candidate.contains("/")||candidate.contains("\\")||candidate.toLowerCase(Locale.ROOT).endsWith(".md")||
                    candidate.matches("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")){
                    if(!resolved.containsKey(target))resolved.put(target,resolve(from,target,paths));
                    var dest=resolved.get(target);
                    if(dest!=null)label=readableLabel(label,dest.path(),titles.getOrDefault(dest.path(),displayName(dest.path())));
                }
                if(!label.equals(run.text()))changed=true;
                runs.add(label.equals(run.text())?run:new Run(label,target,run.bold(),run.italic(),run.code()));
            }
            blocks.add(changed?new Block(block.kind(),block.level(),block.marker(),block.text(),List.copyOf(runs)):block);
        }
        return new Document(doc.title(),List.copyOf(blocks));
    }
    record Destination(String path,String anchor){}
    /** Precomputed exact and case-insensitive names for bulk link resolution. */
    static final class PathLookup extends AbstractCollection<String>{
        private final Set<String> paths;
        private final Map<String,List<String>> casePaths=new TreeMap<>(String.CASE_INSENSITIVE_ORDER),basenames=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        PathLookup(Collection<String> paths){
            this.paths=new LinkedHashSet<>(paths);
            for(String path:this.paths){
                append(casePaths,path,path);
                int slash=path.lastIndexOf('/');append(basenames,path.substring(slash+1),path);
            }
        }
        private static void append(Map<String,List<String>> index,String key,String path){
            var values=index.computeIfAbsent(key,k->new ArrayList<>(2));if(values.size()<2)values.add(path);
        }
        List<String> exact(String name){return casePaths.getOrDefault(name,List.of());}
        List<String> basename(String name){return basenames.getOrDefault(name,List.of());}
        @Override public Iterator<String> iterator(){return Collections.unmodifiableSet(paths).iterator();}
        @Override public int size(){return paths.size();}
        @Override public boolean contains(Object path){return paths.contains(path);}
    }
    static Destination resolve(String from,String raw,Collection<String> paths){return resolve(from,raw,paths,true);}
    static Destination resolve(String from,String raw,Collection<String> paths,boolean recover){try{
        var external=WikipediaLinks.article(raw);
        if(external!=null){String path=WikipediaLinks.resolve(external,paths,Map.of());return path==null?null:new Destination(path,external.anchor());}
        boolean wiki=raw.startsWith("wiki:");String target=(wiki?raw.substring(5):raw).strip();
        if(target.startsWith("<")&&target.endsWith(">"))target=target.substring(1,target.length()-1);
        int hash=target.indexOf('#');String anchor=hash>=0?target.substring(hash+1):"";target=hash>=0?target.substring(0,hash):target;
        target=URLDecoder.decode(target.replace("+","%2B"),StandardCharsets.UTF_8).replace('\\','/');
        anchor=URLDecoder.decode(anchor.replace("+","%2B"),StandardCharsets.UTF_8);
        if(target.isEmpty())return new Destination(from,anchor);
        if(target.contains(":")||target.startsWith("/"))return null;
        if(wiki&&!target.toLowerCase(Locale.ROOT).endsWith(".md"))target+=".md";
        if(!target.toLowerCase(Locale.ROOT).endsWith(".md"))return null;
        Path parent=Path.of(from).getParent();String relative=(parent==null?Path.of(target):parent.resolve(target)).normalize().toString().replace('\\','/');
        String direct=Path.of(target).normalize().toString().replace('\\','/');
        if(outside(relative)&&outside(direct))return null;
        if(!outside(relative)&&paths.contains(relative))return new Destination(relative,anchor);
        if(!outside(direct)&&paths.contains(direct))return new Destination(direct,anchor);
        for(String candidate:List.of(relative,direct)){
            if(outside(candidate))continue;
            var exact=paths instanceof PathLookup lookup?lookup.exact(candidate):paths.stream().filter(p->p.equalsIgnoreCase(candidate)).limit(2).toList();
            if(exact.size()==1)return new Destination(exact.get(0),anchor);
            if(exact.size()>1)return null;
        }
        if(!recover)return null;
        // Old imports and generated links can contain a stale parent directory. Only
        // recover a unique actual note, never manufacture a missing relative path.
        String base=Path.of(target).getFileName().toString();
        var matches=paths instanceof PathLookup lookup?lookup.basename(base):paths.stream().filter(p->Path.of(p).getFileName().toString().equalsIgnoreCase(base)).limit(2).toList();
        return matches.size()==1?new Destination(matches.get(0),anchor):null;
    }catch(RuntimeException ex){return null;}}
    private static boolean outside(String p){return p.equals("..")||p.startsWith("../")||p.startsWith("/");}
    static String slug(String text){return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N} _-]","").strip().replaceAll("\\s+","-");}
}
