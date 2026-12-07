package capabilities;

import java.io.IOException;
import java.util.*;
import java.util.regex.*;
import static capabilities.AntWorkspace.*;

/** Mechanical, read-only lookup of actual Java definitions; no extra inference. */
final class AntJavaContext {
    static final int MAX_CONTEXT=20000, MAX_FILES=6, MAX_PER_FILE=10000;
    private static final Pattern IDENTIFIER=Pattern.compile("\\b[A-Z][A-Za-z0-9_$]*\\b");
    private static final Pattern METHOD=Pattern.compile("\\b[A-Za-z_$][A-Za-z0-9_$]*\\s*\\(");
    private AntJavaContext(){}
    static boolean allowed(String name){
        try{safe(name);}catch(IllegalArgumentException e){return false;}
        return name.startsWith("java/src/")&&name.endsWith(".java")&&!PROTECTED.contains(name)
            &&!name.startsWith("java/src/capabilities/Ant")&&!name.startsWith("java/src/shared/Json");
    }
    private static Set<String> identifiers(String text){
        Set<String> names=new HashSet<>();var m=IDENTIFIER.matcher(text);
        while(m.find())names.add(m.group());return names;
    }
    private static String simple(String path){return path.substring(path.lastIndexOf('/')+1,path.length()-5);}
    private static String qualified(String path){return path.substring("java/src/".length(),path.length()-5).replace('/','.');}
    static List<String> select(Collection<String> inventory,String target,String diagnostics,String references){
        Set<String> errors=identifiers(diagnostics),refs=identifiers(references);
        Map<String,List<String>> byName=new TreeMap<>();
        for(String path:inventory)if(allowed(path)&&!path.equals(target)&&(errors.contains(simple(path))||refs.contains(simple(path))))
            byName.computeIfAbsent(simple(path),k->new ArrayList<>()).add(path);
        Map<String,Integer> ranked=new TreeMap<>();
        for(var group:byName.values()){
            List<String> exact=group.stream().filter(p->references.contains(qualified(p))||diagnostics.contains(qualified(p))).toList();
            List<String> candidates=exact.isEmpty()?group:exact;
            if(candidates.size()!=1){
                candidates=candidates.stream().filter(p->p.substring(0,p.lastIndexOf('/')).equals(target.substring(0,target.lastIndexOf('/')))).toList();
            }
            if(candidates.size()!=1)continue; // Do not guess among ambiguous class names.
            String path=candidates.get(0);int score=errors.contains(simple(path))?100:10;
            if(!exact.isEmpty())score+=20;
            ranked.put(path,score);
        }
        return ranked.keySet().stream().sorted(Comparator.<String>comparingInt(ranked::get).reversed().thenComparing(Comparator.naturalOrder())).toList();
    }
    static String excerpt(String source,String diagnostics,int cap){
        if(source.length()<=cap)return source;
        // Use original source lines, never synthetic signatures. Preserve
        // header and declaration lines plus windows around named methods.
        Set<String> methods=new HashSet<>();var m=METHOD.matcher(diagnostics);
        while(m.find())methods.add(m.group().replace("(","").strip());
        String[] lines=source.split("\\R",-1);
        Set<Integer> wanted=new TreeSet<>();
        for(int i=0;i<Math.min(35,lines.length);i++)wanted.add(i);
        for(int i=0;i<lines.length;i++){
            String line=lines[i].strip();
            boolean declaration=line.matches(".*\\b(public|protected)\\b.*")||line.matches(".*\\b(class|interface|record|enum)\\s+[A-Z].*");
            boolean errorMethod=methods.stream().anyMatch(name->line.contains(name+"(")||line.contains(name+" ("));
            if(declaration||errorMethod)for(int k=Math.max(0,i-1);k<Math.min(lines.length,i+4);k++)wanted.add(k);
        }
        StringBuilder out=new StringBuilder("[Selected original source lines; not a complete file]\n");
        int previous=-1;
        for(int i:wanted){
            String line=(i==previous+1?"":"\n[...]\n")+(i+1)+": "+lines[i]+"\n";
            if(out.length()+line.length()>cap)break;
            out.append(line);previous=i;
        }
        return out.toString();
    }
    static String gather(AntWorkspace ws,String target,String diagnostics,String references,Set<String> fullSources)throws Exception{
        if(!target.endsWith(".java"))return "";
        StringBuilder out=new StringBuilder();
        int supplied=0;
        for(String path:select(ws.javaContextNames(),target,diagnostics,references)){
            if(fullSources.contains(path))continue;
            if(out.length()>MAX_CONTEXT-500)break;
            byte[] raw;
            try{raw=ws.javaContextBytes(path);}catch(IOException|IllegalArgumentException denied){continue;}
            if(raw==null)continue;
            String source=utf8(raw),heading="\nRead-only Java definition: "+path+"\n";
            int room=Math.min(MAX_PER_FILE,MAX_CONTEXT-out.length()-heading.length()-1);
            if(room<400)break;
            String body=excerpt(source,diagnostics,room);
            if(body.isBlank()||body.length()>room)continue;
            ws.evidence.add(path);
            out.append(heading).append(body).append('\n');
            fullSources.add(path);
            if(++supplied>=MAX_FILES)break;
        }
        return out.toString();
    }
}
