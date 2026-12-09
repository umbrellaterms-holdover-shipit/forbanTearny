package builder;

import shared.Json;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Explicit local design files; no execution, path references or source writes on import. */
public final class ProjectIO {
    private ProjectIO(){}
    static final int LIMIT=1_000_000;
    public static String encode(BuilderProject p){
        List<Object> nodes=new ArrayList<>(),wires=new ArrayList<>();
        for(var n:p.nodes())nodes.add(Map.of("id",n.id(),"kind",n.kind().name(),"title",n.title(),"x",n.x(),"y",n.y(),"width",n.width(),"height",n.height(),"value",n.value()));
        for(var w:p.wires())wires.add(Map.of("id",w.id(),"from",w.from(),"to",w.to()));
        Map<String,Object> root=new LinkedHashMap<>();root.put("version",1);root.put("title",p.title());root.put("nodes",nodes);root.put("wires",wires);
        root.put("groups",p.groups().stream().map(g->Map.of("id",g.id(),"title",g.title(),"members",g.members())).toList());
        return Json.write(root);
    }
    private static Map<?,?> map(Object o){if(o instanceof Map<?,?> m)return m;throw new IllegalArgumentException("Expected object");}
    private static List<?> list(Object o,int max){if(o instanceof List<?> l&&l.size()<=max)return l;throw new IllegalArgumentException("Invalid list");}
    private static String text(Map<?,?> m,String k){if(m.get(k) instanceof String s)return s;throw new IllegalArgumentException("Missing text: "+k);}
    private static int num(Map<?,?> m,String k){
        if(m.get(k) instanceof Long n&&n>=Integer.MIN_VALUE&&n<=Integer.MAX_VALUE)return n.intValue();
        throw new IllegalArgumentException("Expected integer: "+k);
    }
    public static BuilderProject decode(String text){
        if(text.length()>LIMIT)throw new IllegalArgumentException("Design exceeds size limit");
        Map<?,?> m=map(Json.read(text));if(num(m,"version")!=1)throw new IllegalArgumentException("Unsupported design version");
        List<BuilderProject.Node> nodes=new ArrayList<>();List<BuilderProject.Wire> wires=new ArrayList<>();
        for(Object o:list(m.get("nodes"),BuilderProject.MAX_NODES)){
            Map<?,?> n=map(o);nodes.add(new BuilderProject.Node(text(n,"id"),BuilderProject.Kind.valueOf(text(n,"kind")),text(n,"title"),num(n,"x"),num(n,"y"),num(n,"width"),num(n,"height"),num(n,"value")));
        }
        for(Object o:list(m.get("wires"),BuilderProject.MAX_WIRES)){
            Map<?,?> w=map(o);wires.add(new BuilderProject.Wire(text(w,"id"),text(w,"from"),text(w,"to")));
        }
        List<BuilderProject.Group> groups=new ArrayList<>();
        if(m.containsKey("groups"))for(Object o:list(m.get("groups"),BuilderProject.MAX_NODES)){
            Map<?,?> g=map(o);List<String> members=new ArrayList<>();
            for(Object member:list(g.get("members"),BuilderProject.MAX_NODES))if(member instanceof String s)members.add(s);else throw new IllegalArgumentException("Invalid group member");
            groups.add(new BuilderProject.Group(text(g,"id"),text(g,"title"),members));
        }
        return new BuilderProject(text(m,"title"),nodes,wires,groups);
    }
    public static BuilderProject load(Path path)throws IOException{
        try(InputStream in=Files.newInputStream(path)){
            byte[] bytes=in.readNBytes(LIMIT+1);if(bytes.length>LIMIT)throw new IOException("Design exceeds size limit");
            return decode(new String(bytes,StandardCharsets.UTF_8));
        }
    }
    public static void save(Path path,BuilderProject p)throws IOException{
        path=path.toAbsolutePath().normalize();
        Path tmp=Files.createTempFile(path.getParent(),".builder-",".tmp");
        try{
            Files.writeString(tmp,encode(p),StandardCharsets.UTF_8);
            try{Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
}
