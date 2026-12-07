package chatterbox;

import java.util.*;
import java.util.regex.*;
import java.io.IOException;

/** Document-relative graph geometry. One edge per actual link occurrence. */
final class DocumentGraph {
    static final double WIDTH=220;
    record Word(String text,int count){}
    record Doc(String path,String title,int length,List<Word> words){}
    record Edge(String from,String to,double offset){}
    record Point(double x,double y){}
    record Box(Doc doc,double x,double y,double width,double height){double cx(){return x+width/2;}double cy(){return y+height/2;}boolean contains(double a,double b){return a>=x&&a<=x+width&&b>=y&&b<=y+height;}}
    record Wire(Edge edge,double sx,double sy,double tx,double ty,boolean right,boolean top){}
    record Layout(List<Box> boxes,List<Wire> wires,double width,double height){}
    interface Reader {String read(String path)throws IOException;}
    record Data(Map<String,Doc> docs,List<Edge> edges){}
    static final Pattern LINK=Pattern.compile("(?<!!)\\[\\[([^]\\n]+)]]|(?<!!)\\[([^]\\n]*)]\\(([^)\\n]+)\\)");
    static final Pattern WORD=Pattern.compile("[\\p{L}][\\p{L}’']{1,30}");
    static final Pattern TITLE=Pattern.compile("(?m)^#\\s+(.+)$");
    static final Set<String> STOP=new HashSet<>(Arrays.asList(("the a an and or but if then else of for to in on at with from by as is are was were be been being this that these those it its they them their there here we our you your i me my he she his her him not no so can could would should will do does did done have has had what when where which who why how all any some more most very just also about into out up down over under than too such because only other both each through between while after before again still one two new using use used like may might must need want really get got user assistant chatgpt markdown http https com md json note sources source question").split(" ")));
    static double height(int length){return 105+55*Math.log10(1+Math.max(0,length)/250.0);}
    record Link(String target,double offset){}
    record Parsed(Doc doc,List<Link> links){}
    static Parsed parse(String path,String raw){
        String clean=maskFences(raw);Matcher link=LINK.matcher(clean);StringBuilder cloud=new StringBuilder();int previous=0;var links=new ArrayList<Link>();
        while(link.find()){cloud.append(clean,previous,link.start());String target,label;if(link.group(1)!=null){String[] wiki=link.group(1).split("\\|",2);target="wiki:"+wiki[0];label=wiki.length==2?wiki[1]:wiki[0].split("#",2)[0];}else{target=link.group(3);label=link.group(2);}cloud.append(' ').append(label).append(' ');previous=link.end();links.add(new Link(target,link.start()/(double)Math.max(1,raw.length())));}
        cloud.append(clean,previous,clean.length());Matcher title=TITLE.matcher(clean);String name=title.find()?title.group(1).strip():MarkdownNote.displayName(path);if(name.length()>160)name=name.substring(0,160);
        var counts=new HashMap<String,Integer>();Matcher words=WORD.matcher(cloud);while(words.find()){String w=words.group().toLowerCase(Locale.ROOT);if(w.length()>2&&!STOP.contains(w))counts.merge(w,1,Integer::sum);}var ranked=counts.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed().thenComparing(Map.Entry::getKey)).limit(18).map(x->new Word(x.getKey(),x.getValue())).toList();
        return new Parsed(new Doc(path,name,raw.length(),ranked),List.copyOf(links));
    }
    static Data assemble(Collection<Parsed> parsed){return assemble(parsed,Map.of());}
    static Data assemble(Collection<Parsed> parsed,Map<String,String> aliases){var docs=new LinkedHashMap<String,Doc>();var edges=new ArrayList<Edge>();for(var p:parsed)docs.put(p.doc.path,p.doc);var known=new MarkdownNote.PathLookup(docs.keySet());for(var p:parsed)for(var link:p.links){var article=WikipediaLinks.article(link.target);String imported=article==null?null:WikipediaLinks.resolve(article,known,aliases);var dest=imported==null?MarkdownNote.resolve(p.doc.path,link.target,known):new MarkdownNote.Destination(imported,article.anchor());if(dest!=null&&known.contains(dest.path()))edges.add(new Edge(p.doc.path,dest.path(),link.offset));}return new Data(Collections.unmodifiableMap(docs),List.copyOf(edges));}
    static Data build(Collection<String> paths,Reader reader)throws IOException{var parsed=new ArrayList<Parsed>();for(String path:new TreeSet<>(paths)){if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();try{parsed.add(parse(path,reader.read(path)));}catch(java.nio.file.NoSuchFileException ignored){}}return assemble(parsed);}
    static String maskFences(String raw){char[] chars=raw.toCharArray();boolean inside=false;char kind=0;int at=0;while(at<raw.length()){int end=raw.indexOf('\n',at);if(end<0)end=raw.length();String line=raw.substring(at,end).stripLeading();boolean boundary=line.startsWith("```")||line.startsWith("~~~");if(boundary&&(!inside||line.charAt(0)==kind)){Arrays.fill(chars,at,end,' ');if(inside){inside=false;}else{inside=true;kind=line.charAt(0);}}else if(inside)Arrays.fill(chars,at,end,' ');at=end+1;}return new String(chars);}
    static Set<String> neighborhood(Data data,String focus){var selected=new LinkedHashSet<String>();if(!data.docs.containsKey(focus))return selected;selected.add(focus);for(Edge e:data.edges){if(e.from.equals(focus))selected.add(e.to);if(e.to.equals(focus))selected.add(e.from);}return selected;}
    static Layout layout(Data data,Set<String> subset){var paths=new TreeSet<>(subset);paths.retainAll(data.docs.keySet());var adj=new HashMap<String,Set<String>>();for(String p:paths)adj.put(p,new TreeSet<>());var edges=data.edges.stream().filter(e->paths.contains(e.from)&&paths.contains(e.to)).toList();for(Edge e:edges){adj.get(e.from).add(e.to);adj.get(e.to).add(e.from);}
        // Connected nodes are placed near each other by breadth-first traversal, without force simulation.
        var roots=paths.stream().sorted(Comparator.<String>comparingInt(p->adj.get(p).size()).reversed().thenComparing(p->p)).toList();var seen=new HashSet<String>();var order=new ArrayList<String>();for(String root:roots){if(!seen.add(root))continue;var queue=new ArrayDeque<String>();queue.add(root);while(!queue.isEmpty()){String p=queue.remove();order.add(p);for(String n:adj.get(p))if(seen.add(n))queue.add(n);}}
        int cols=Math.max(1,(int)Math.ceil(Math.sqrt(order.size()*1.25)));var boxes=new LinkedHashMap<String,Box>();double y=50;for(int at=0;at<order.size();at+=cols){double rowHeight=0;for(int i=at;i<Math.min(order.size(),at+cols);i++){Doc doc=data.docs.get(order.get(i));double h=height(doc.length);Box b=new Box(doc,50+(i-at)*(WIDTH+100),y,WIDTH,h);boxes.put(doc.path,b);rowHeight=Math.max(rowHeight,h);}y+=rowHeight+110;}
        return connect(boxes,edges);
    }
    static Layout reposition(Layout original,Map<String,Point> positions){
        if(positions.isEmpty())return original;
        var boxes=new LinkedHashMap<String,Box>();
        for(Box b:original.boxes){Point p=positions.get(b.doc.path);boxes.put(b.doc.path,p==null?b:new Box(b.doc,p.x,p.y,b.width,b.height));}
        return connect(boxes,original.wires.stream().map(Wire::edge).toList());
    }
    static Set<String> intersect(Layout layout,double x1,double y1,double x2,double y2){
        double l=Math.min(x1,x2),r=Math.max(x1,x2),t=Math.min(y1,y2),b=Math.max(y1,y2);var result=new LinkedHashSet<String>();
        for(Box box:layout.boxes)if(box.x<=r&&box.x+box.width>=l&&box.y<=b&&box.y+box.height>=t)result.add(box.doc.path);
        return result;
    }
    static Map<String,Point> translate(Layout layout,Set<String> selected,double dx,double dy){
        var result=new LinkedHashMap<String,Point>();for(Box b:layout.boxes)if(selected.contains(b.doc.path))result.put(b.doc.path,new Point(b.x+dx,b.y+dy));return result;
    }
    static Layout subset(Layout original,Set<String> paths){
        var boxes=new LinkedHashMap<String,Box>();for(Box b:original.boxes)if(paths.contains(b.doc.path))boxes.put(b.doc.path,b);
        return connect(boxes,original.wires.stream().map(Wire::edge).filter(e->paths.contains(e.from)&&paths.contains(e.to)).toList());
    }
    private static Layout connect(Map<String,Box> boxes,List<Edge> edges){
        record Port(String path,boolean top){}var incoming=new HashMap<Port,List<Integer>>();for(int i=0;i<edges.size();i++){Edge e=edges.get(i);Box a=boxes.get(e.from),b=boxes.get(e.to);boolean top=a.cy()<=b.cy();incoming.computeIfAbsent(new Port(e.to,top),k->new ArrayList<>()).add(i);}
        double[] fractions=new double[edges.size()];for(var list:incoming.values()){list.sort(Comparator.comparingDouble(i->boxes.get(edges.get(i).from).cx()));for(int i=0;i<list.size();i++)fractions[list.get(i)]=(i+1.0)/(list.size()+1.0);}
        var wires=new ArrayList<Wire>();for(int i=0;i<edges.size();i++){Edge e=edges.get(i);Box a=boxes.get(e.from),b=boxes.get(e.to);boolean right=b.cx()>=a.cx(),top=a.cy()<=b.cy();wires.add(new Wire(e,right?a.x+a.width:a.x,a.y+a.height*e.offset,b.x+b.width*fractions[i],top?b.y:b.y+b.height,right,top));}
        double l=Double.POSITIVE_INFINITY,t=l,r=Double.NEGATIVE_INFINITY,b=r;for(Box box:boxes.values()){l=Math.min(l,box.x);t=Math.min(t,box.y);r=Math.max(r,box.x+box.width);b=Math.max(b,box.y+box.height);}
        return new Layout(List.copyOf(boxes.values()),List.copyOf(wires),boxes.isEmpty()?300:Math.max(300,r-l+100),boxes.isEmpty()?250:Math.max(250,b-t+100));
    }
}
