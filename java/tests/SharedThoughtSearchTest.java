package capabilities;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;

public final class SharedThoughtSearchTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        Path tmp=Files.createTempDirectory("thought-sources-");
        try{
            Path source=Files.createDirectory(tmp.resolve("sources"));
            String one="River "+ "water ".repeat(200)+"ends in the ocean.";
            String two="River stones hold rain. Water returns.";
            Files.writeString(source.resolve("a.txt"),one);Files.writeString(source.resolve("b.txt"),two);
            NativeCorpus nativeIndex=new NativeCorpus(tmp.resolve("index"));
            nativeIndex.scan(source,m->{},()->false);
            KnowledgeSearch backend=nativeIndex;
            var hits=backend.search("river",20,()->false);
            check(hits.size()==2,"indexed real documents");
            for(var hit:hits){
                check(!hit.containsKey("body"),"search preview is not full text");
                var material=PassageMaterial.fromMap(backend.read(hit,()->false));
                check(!material.originalText().isBlank()&&material.originalText().contains("River"),"resolved native passage");
            }
            var thought=ThoughtExploration.explore(backend,new byte[]{1,2,3},"river",20);
            check(!thought.isExhausted()&&!thought.sourceA().equals(thought.sourceB()),"distinct native parents");
            for(var fragment:List.of(thought.fragmentA(),thought.fragmentB())){
                String original=fragment.source().endsWith("a.txt")?one:two;
                check(original.contains(fragment.originalText())&&fragment.originalText().contains("River"),"native actual body not preview or blank");
            }
            check(thought.fragmentA().originalText().length()>200||thought.fragmentB().originalText().length()>200,"long passage not reduced to snippet");
            KnowledgeSearch incomplete=(q,l,c)->List.of(Map.of("id","1","source","a","preview","invented snippet"));
            try{incomplete.read(incomplete.search("x",1,()->false).get(0),()->false);throw new AssertionError("Preview promoted");}catch(IOException expected){}
            try{backend.read(hits.get(0),()->true);throw new AssertionError("Cancellation ignored");}catch(CancellationException expected){}
        }finally{try(var walk=Files.walk(tmp)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("SharedThoughtSearchTest passed");
    }
}
