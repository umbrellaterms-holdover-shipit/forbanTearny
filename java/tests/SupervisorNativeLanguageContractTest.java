package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorNativeLanguageContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        String s="水\u00a0\u2003\u2028字\tA";
        var w=NativeLanguage.whitespaceTokens(s);
        check(w.size()==2,"Expected Unicode whitespace run plus tab");
        check(w.get(0).start()==1&&w.get(0).end()==4&&w.get(0).text().equals(s.substring(1,4)),"Exact Unicode whitespace span");
        check(w.get(1).text().equals("\t"),"Tab lost");
        check(NativeLanguage.wordTokens(s).stream().map(NativeLanguage.Span::text).toList().equals(List.of("水","字","A")),"Word spans changed");
        System.out.println("Supervisor acceptance passed; unicode-language");
    }
}
