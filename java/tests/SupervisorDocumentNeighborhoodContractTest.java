package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorDocumentNeighborhoodContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("neighborhood");
        try{Path input=Files.createDirectory(root.resolve("input"));Files.writeString(input.resolve("note.txt"),"Synthetic orchard passage for an unrelated document.");
        var corpus=new NativeCorpus(root.resolve("index"));corpus.scan(input,m->{},()->false);
        var result=DocumentNeighborhood.buildNeighborhood("[first](https://example.invalid/a) [second](https://example.invalid/a)","origin",corpus,8);
        check(result.graph.neighbors("origin").stream().filter("https://example.invalid/a"::equals).count()==1,"Graph duplicate edge");
        check(result.edges.stream().filter(e->e.type.equals("link")&&e.to.equals("https://example.invalid/a")).count()==2,"Lost provenance");
        check(result.unresolved.contains("https://example.invalid/a"),"Lost unresolved target");
        expect(UnsupportedOperationException.class,()->result.edges.clear());expect(UnsupportedOperationException.class,()->result.unresolved.clear());
        }finally{cleanup(root);}
        System.out.println("Supervisor acceptance passed; neighborhood-links");
    }
}
