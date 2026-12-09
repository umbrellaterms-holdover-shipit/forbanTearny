package builder;

import java.util.*;

/** Immutable, versioned visual design. IDs are independent of names and layout. */
public record BuilderProject(String title,List<Node> nodes,List<Wire> wires) {
    public static final int WIDTH=720, HEIGHT=480, MAX_NODES=64, MAX_WIRES=128;
    public enum Type { NUMBER, PCM }
    public enum Kind {
        SLIDER(null,Type.NUMBER,"Frequency slider",true,220),
        GAIN(Type.NUMBER,Type.NUMBER,"Numeric multiplier",false,100),
        OSCILLATOR(Type.NUMBER,Type.PCM,"Oscillator (NativeTones.mix)",false,0),
        WAVEFORM(Type.PCM,null,"Waveform",true,0),
        NUMBER(Type.NUMBER,null,"Number display",true,0);
        public final Type input,output;
        public final String description;
        public final boolean visible;
        public final int defaultValue;
        Kind(Type in,Type out,String text,boolean visible,int value){
            input=in;output=out;description=text;this.visible=visible;defaultValue=value;
        }
        public String toString(){return description;}
    }
    public record Node(String id,Kind kind,String title,int x,int y,int width,int height,int value) {
        public Node {
            checkId(id);Objects.requireNonNull(kind);checkTitle(title);
            if(x<0||y<0||width<60||height<38||width>WIDTH||height>HEIGHT||x>WIDTH-width||y>HEIGHT-height)
                throw new IllegalArgumentException("Component outside design canvas");
            if(kind==Kind.SLIDER&&(value<20||value>12000)||kind==Kind.GAIN&&(value<0||value>1000))
                throw new IllegalArgumentException("Value outside allowed range");
        }
        public Node move(int x,int y){return new Node(id,kind,title,Math.max(0,Math.min(WIDTH-width,x)),Math.max(0,Math.min(HEIGHT-height,y)),width,height,value);}
        public Node resize(int w,int h){return new Node(id,kind,title,x,y,Math.max(60,Math.min(WIDTH-x,w)),Math.max(38,Math.min(HEIGHT-y,h)),value);}
        public Node properties(String title,int value){return new Node(id,kind,title,x,y,width,height,value);}
        public String in(){return id+".in";}
        public String out(){return id+".out";}
        public String fail(){return id+".failed";}
    }
    public record Wire(String id,String from,String to){
        public Wire{checkId(id);checkId(from);checkId(to);}
        public String port(){return id+".sent";}
    }
    public BuilderProject {
        checkTitle(title);nodes=List.copyOf(nodes);wires=List.copyOf(wires);
        if(nodes.size()>MAX_NODES||wires.size()>MAX_WIRES)throw new IllegalArgumentException("Design exceeds limits");
        Map<String,Node> byId=new LinkedHashMap<>();
        Set<String> ids=new HashSet<>(),targets=new HashSet<>();
        for(Node n:nodes)if(!ids.add(n.id())||byId.put(n.id(),n)!=null)throw new IllegalArgumentException("Duplicate node ID");
        for(Wire w:wires){
            Node a=byId.get(w.from()),b=byId.get(w.to());
            if(!ids.add(w.id())||a==null||b==null||a.kind().output==null||a.kind().output!=b.kind().input)
                throw new IllegalArgumentException("Incompatible or missing endpoints");
            if(!targets.add(w.to()))throw new IllegalArgumentException("Input already connected");
        }
        // Single-input acyclic graph. Feedback requires a future explicit delay/clock.
        for(Node n:nodes){
            Set<String> seen=new HashSet<>();String current=n.id();
            while(current!=null){
                if(!seen.add(current))throw new IllegalArgumentException("Instantaneous cycle");
                String next=null;for(Wire w:wires)if(w.to().equals(current)){next=w.from();break;}current=next;
            }
        }
    }
    static void checkId(String id){
        if(id==null||!id.matches("[a-z][a-z0-9_]{0,39}"))throw new IllegalArgumentException("Invalid component ID");
    }
    static void checkTitle(String s){if(s==null||s.isBlank()||s.length()>120)throw new IllegalArgumentException("Title must be 1–120 characters");}
    public static String id(){return "n"+UUID.randomUUID().toString().replace("-","");}
    public static BuilderProject empty(){return new BuilderProject("Untitled application",List.of(),List.of());}
    public static BuilderProject sample(){
        return new BuilderProject("Wave garden",List.of(
            new Node("frequency",Kind.SLIDER,"Frequency (Hz)",20,20,680,75,220),
            new Node("oscillator",Kind.OSCILLATOR,"Oscillator",20,120,180,70,0),
            new Node("waveform",Kind.WAVEFORM,"Waveform",20,115,680,275,0),
            new Node("number",Kind.NUMBER,"Frequency",20,410,680,50,0)),
            List.of(new Wire("wire_a","frequency","oscillator"),new Wire("wire_b","oscillator","waveform"),new Wire("wire_c","frequency","number")));
    }
    public Node node(String id){return nodes.stream().filter(n->n.id().equals(id)).findFirst().orElseThrow();}
    public BuilderProject add(Kind kind,int x,int y){
        int w=kind==Kind.WAVEFORM?320:kind==Kind.SLIDER?240:150,h=kind==Kind.WAVEFORM?180:kind==Kind.SLIDER?70:50;
        ArrayList<Node> copy=new ArrayList<>(nodes);
        copy.add(new Node(id(),kind,kind.description,Math.max(0,Math.min(WIDTH-w,x)),Math.max(0,Math.min(HEIGHT-h,y)),w,h,kind.defaultValue));
        return new BuilderProject(title,copy,wires);
    }
    public BuilderProject rename(String title){return new BuilderProject(title,nodes,wires);}
    public BuilderProject replace(Node n){
        node(n.id());return new BuilderProject(title,nodes.stream().map(old->old.id().equals(n.id())?n:old).toList(),wires);
    }
    public BuilderProject remove(String id){
        return new BuilderProject(title,nodes.stream().filter(n->!n.id().equals(id)).toList(),
            wires.stream().filter(w->!w.from().equals(id)&&!w.to().equals(id)&&!w.id().equals(id)).toList());
    }
    public BuilderProject connect(String from,String to){
        ArrayList<Wire> copy=new ArrayList<>(wires);copy.add(new Wire(id(),from,to));return new BuilderProject(title,nodes,copy);
    }
    public List<String> missingInputs(){
        return nodes.stream().filter(n->n.kind().input!=null&&wires.stream().noneMatch(w->w.to().equals(n.id()))).map(Node::id).toList();
    }
}
