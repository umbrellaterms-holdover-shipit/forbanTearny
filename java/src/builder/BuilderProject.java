package builder;

import java.util.*;

/** Immutable, versioned visual design. IDs are independent of names and layout. */
public record BuilderProject(String title,List<Node> nodes,List<Wire> wires,List<Group> groups) {
    public BuilderProject(String title,List<Node> nodes,List<Wire> wires){this(title,nodes,wires,List.of());}
    public record Group(String id,String title,List<String> members){
        public Group{checkId(id);checkTitle(title);members=List.copyOf(members);if(members.isEmpty()||new HashSet<>(members).size()!=members.size())throw new IllegalArgumentException("Invalid group membership");}
    }
    public record Boundary(String groupId,String wireId,boolean input,Type type){
        public String port(){return groupId+"."+wireId+(input?".in":".out");}
    }
    public static final int WIDTH=720, HEIGHT=480, MAX_NODES=64, MAX_WIRES=128;
    public enum Type { NUMBER, PCM }
    public enum Kind {
        SLIDER(null,Type.NUMBER,"Frequency slider",true,220),
        BUTTON(null,Type.NUMBER,"Button · emit value",true,1),
        CONSTANT(null,Type.NUMBER,"Constant",false,220),
        CLOCK(null,Type.NUMBER,"Clock · tick count",false,250),
        WORKER(Type.NUMBER,Type.NUMBER,"Worker boundary",false,0),
        DELAY(Type.NUMBER,Type.NUMBER,"Delay · milliseconds",false,250),
        OFFSET(Type.NUMBER,Type.NUMBER,"Add offset",false,20),
        KEFLEX(Type.NUMBER,Type.NUMBER,"Keflex · ingest and draw",false,0),
        PCM_RMS(Type.PCM,Type.NUMBER,"PCM · RMS amplitude",false,0),
        PCM_PITCH(Type.PCM,Type.NUMBER,"PCM · pitch (Hz)",false,0),
        CUSTOM(Type.NUMBER,Type.NUMBER,"Java function · UserFunctions",false,0),
        GAIN(Type.NUMBER,Type.NUMBER,"Numeric multiplier",false,100),
        OSCILLATOR(Type.NUMBER,Type.PCM,"Oscillator (NativeTones.mix)",false,0),
        GL_VIEWPORT(Type.NUMBER,Type.NUMBER,"Native 3D scene · separate window",false,0),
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
            if(kind==Kind.SLIDER&&(value<20||value>12000)||kind==Kind.GAIN&&(value<0||value>1000)||(kind==Kind.CLOCK||kind==Kind.DELAY)&&(value<20||value>10000)||value<0||value>12000)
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
        checkTitle(title);nodes=List.copyOf(nodes);wires=List.copyOf(wires);groups=List.copyOf(groups);
        if(nodes.stream().filter(n->n.kind()==Kind.GL_VIEWPORT).count()>1)throw new IllegalArgumentException("One native scene per application in this build");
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
        if(groups.size()>MAX_NODES)throw new IllegalArgumentException("Too many groups");
        Set<String> groupIds=new HashSet<>(),members=new HashSet<>();
        for(Group g:groups)if(!ids.add(g.id())||!groupIds.add(g.id()))throw new IllegalArgumentException("Duplicate group ID");
        Map<String,String> parent=new HashMap<>();
        for(Group g:groups)for(String m:g.members()){
            if(!byId.containsKey(m)&&!groupIds.contains(m)||!members.add(m))throw new IllegalArgumentException("Invalid or overlapping groups");
            parent.put(m,g.id());
        }
        for(Group g:groups){Set<String> visited=new HashSet<>();String at=g.id();int depth=0;while(at!=null){if(!visited.add(at)||++depth>8)throw new IllegalArgumentException("Group cycle or excessive depth");at=parent.get(at);}}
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
    public static BuilderProject graphicsSample(){
        return new BuilderProject("Native cube garden",List.of(
            new Node("speed",Kind.SLIDER,"Rotation speed (mrad/s)",20,20,680,75,600),
            new Node("scene",Kind.GL_VIEWPORT,"Native 3D scene",20,120,180,70,0),
            new Node("frames",Kind.NUMBER,"Rendered frames",20,115,680,65,0)),
            List.of(new Wire("speed_wire","speed","scene"),new Wire("frame_wire","scene","frames")));
    }
    public Set<String> descendants(String groupId){
        Group group=groups.stream().filter(g->g.id().equals(groupId)).findFirst().orElseThrow();
        LinkedHashSet<String> result=new LinkedHashSet<>();
        for(String member:group.members()){
            if(groups.stream().anyMatch(g->g.id().equals(member)))result.addAll(descendants(member));else result.add(member);
        }
        return Collections.unmodifiableSet(result);
    }
    public List<Boundary> boundaries(){
        ArrayList<Boundary> result=new ArrayList<>();
        for(Group g:groups){Set<String> inside=descendants(g.id());
            for(Wire w:wires)if(inside.contains(w.from())!=inside.contains(w.to()))
                result.add(new Boundary(g.id(),w.id(),inside.contains(w.to()),node(w.from()).kind().output));
        }
        return List.copyOf(result);
    }
    public BuilderProject group(Set<String> selected,String name){
        if(selected.size()<2)throw new IllegalArgumentException("Select at least two components");
        LinkedHashSet<String> remaining=new LinkedHashSet<>(selected);
        List<String> members=new ArrayList<>();
        Set<String> nested=new HashSet<>();for(Group g:groups)nested.addAll(g.members());
        for(Group g:groups)if(!nested.contains(g.id())){
            Set<String> inside=descendants(g.id());
            if(!Collections.disjoint(inside,selected)){
                if(!selected.containsAll(inside))throw new IllegalArgumentException("Select all members of an existing group before nesting");
                members.add(g.id());remaining.removeAll(inside);
            }
        }
        for(Node n:nodes)if(remaining.contains(n.id()))members.add(n.id());
        if(members.size()<2)throw new IllegalArgumentException("Selection is already one group");
        ArrayList<Group> copy=new ArrayList<>(groups);copy.add(new Group(id(),name,members));
        return new BuilderProject(title,nodes,wires,copy);
    }
    public BuilderProject ungroup(String id){
        Group target=groups.stream().filter(g->g.id().equals(id)).findFirst().orElseThrow();
        ArrayList<Group> result=new ArrayList<>();
        for(Group g:groups)if(!g.id().equals(id)){
            ArrayList<String> members=new ArrayList<>();
            for(String m:g.members())if(m.equals(id))members.addAll(target.members());else members.add(m);
            result.add(new Group(g.id(),g.title(),members));
        }
        return new BuilderProject(title,nodes,wires,result);
    }
    private List<Group> retainedGroups(Set<String> kept){
        ArrayList<Group> result=new ArrayList<>();Set<String> valid=new HashSet<>(kept);
        boolean changed=true;while(changed){changed=false;
            for(Group g:groups)if(!valid.contains(g.id())&&g.members().stream().anyMatch(valid::contains)){valid.add(g.id());changed=true;}
        }
        for(Group g:groups)if(valid.contains(g.id()))result.add(new Group(g.id(),g.title(),g.members().stream().filter(valid::contains).toList()));
        return result;
    }
    public Node node(String id){return nodes.stream().filter(n->n.id().equals(id)).findFirst().orElseThrow();}
    public BuilderProject add(Kind kind,int x,int y){
        int w=kind==Kind.WAVEFORM?320:kind==Kind.SLIDER?240:150,h=kind==Kind.WAVEFORM?180:kind==Kind.SLIDER?70:50;
        ArrayList<Node> copy=new ArrayList<>(nodes);
        copy.add(new Node(id(),kind,kind.description,Math.max(0,Math.min(WIDTH-w,x)),Math.max(0,Math.min(HEIGHT-h,y)),w,h,kind.defaultValue));
        return new BuilderProject(title,copy,wires,groups);
    }
    public BuilderProject rename(String title){return new BuilderProject(title,nodes,wires,groups);}
    public BuilderProject replace(Node n){
        node(n.id());return new BuilderProject(title,nodes.stream().map(old->old.id().equals(n.id())?n:old).toList(),wires,groups);
    }
    public BuilderProject remove(String id){
        return removeAll(Set.of(id));
    }
    public BuilderProject moveAll(Set<String> ids,int dx,int dy){
        List<Node> moving=nodes.stream().filter(n->ids.contains(n.id())&&n.kind().visible).toList();
        if(moving.isEmpty())return this;
        int minX=moving.stream().mapToInt(Node::x).min().orElse(0),minY=moving.stream().mapToInt(Node::y).min().orElse(0);
        int maxX=moving.stream().mapToInt(n->n.x()+n.width()).max().orElse(0),maxY=moving.stream().mapToInt(n->n.y()+n.height()).max().orElse(0);
        final int x=Math.max(-minX,Math.min(WIDTH-maxX,dx)),y=Math.max(-minY,Math.min(HEIGHT-maxY,dy));
        return new BuilderProject(title,nodes.stream().map(n->ids.contains(n.id())&&n.kind().visible?n.move(n.x()+x,n.y()+y):n).toList(),wires,groups);
    }
    public BuilderProject removeAll(Set<String> ids){
        List<Node> kept=nodes.stream().filter(n->!ids.contains(n.id())).toList();
        return new BuilderProject(title,kept,
            wires.stream().filter(w->!ids.contains(w.from())&&!ids.contains(w.to())&&!ids.contains(w.id())).toList(),
            retainedGroups(new HashSet<>(kept.stream().map(Node::id).toList())));
    }
    public BuilderProject fragment(Set<String> ids,String name){
        return new BuilderProject(name,nodes.stream().filter(n->ids.contains(n.id())).toList(),
            wires.stream().filter(w->ids.contains(w.from())&&ids.contains(w.to())).toList(),retainedGroups(ids));
    }
    public record Insertion(BuilderProject project,Set<String> ids){}
    public Insertion insert(BuilderProject fragment,int dx,int dy){
        if(fragment.nodes().isEmpty())throw new IllegalArgumentException("Empty selection");
        int minX=fragment.nodes().stream().mapToInt(Node::x).min().orElse(0),minY=fragment.nodes().stream().mapToInt(Node::y).min().orElse(0);
        int maxX=fragment.nodes().stream().mapToInt(n->n.x()+n.width()).max().orElse(0),maxY=fragment.nodes().stream().mapToInt(n->n.y()+n.height()).max().orElse(0);
        dx=Math.max(-minX,Math.min(WIDTH-maxX,dx));dy=Math.max(-minY,Math.min(HEIGHT-maxY,dy));
        Map<String,String> remap=new LinkedHashMap<>();ArrayList<Node> ns=new ArrayList<>(nodes);ArrayList<Wire> ws=new ArrayList<>(wires);
        for(Node n:fragment.nodes()){
            String fresh=id();remap.put(n.id(),fresh);
            ns.add(new Node(fresh,n.kind(),n.title(),n.x()+dx,n.y()+dy,n.width(),n.height(),n.value()));
        }
        for(Wire w:fragment.wires())ws.add(new Wire(id(),remap.get(w.from()),remap.get(w.to())));
        Set<String> inserted=Set.copyOf(remap.values());ArrayList<Group> gs=new ArrayList<>(groups);
        for(Group g:fragment.groups())remap.put(g.id(),id());
        for(Group g:fragment.groups())gs.add(new Group(remap.get(g.id()),g.title(),g.members().stream().map(remap::get).toList()));
        return new Insertion(new BuilderProject(title,ns,ws,gs),inserted);
    }
    public BuilderProject connect(String from,String to){
        ArrayList<Wire> copy=new ArrayList<>(wires);copy.add(new Wire(id(),from,to));return new BuilderProject(title,nodes,copy,groups);
    }
    public List<String> missingInputs(){
        return nodes.stream().filter(n->n.kind().input!=null&&wires.stream().noneMatch(w->w.to().equals(n.id()))).map(Node::id).toList();
    }
}
