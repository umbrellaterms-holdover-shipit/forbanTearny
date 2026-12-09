package builder;

import java.nio.file.*;
import java.util.*;

public final class ExperimentTest{
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static double first(ExperimentSession.Result r){check(r.ok(),r.error());return ((Number)((List<?>)((Map<?,?>)r.value()).get("values")).get(0)).doubleValue();}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("builder-experiment");
        try{
            var jdk=JavaBuild.discover();
            try(var s=new ExperimentSession()){
                s.start(root,jdk);
                check(first(s.invoke("causal",List.of("2","1, .5, .25, 0")))==2,"first causal sample");
                check(first(s.invoke("causal",List.of("0","1, .5, .25, 0")))==1,"retained state");
                check(first(s.invoke("convolve",List.of("1,2,3","1,-1")))==1,"convolution");
                check(!s.invoke("pan",List.of("1","2")).ok(),"invalid argument rejected");
                for(var recipe:ExperimentCatalog.RECIPES){
                    var result=s.invoke(recipe.id(),recipe.fields().stream().map(ExperimentCatalog.Field::initial).toList());
                    check(result.ok(),recipe.id()+": "+result.error());
                }
            }
            ExperimentFixture fixture;
            try(var s=new ExperimentSession()){
                s.start(root,jdk);
                var args1=List.of("0","1, .5, .25, 0");
                var result=s.invoke("causal",args1);check(first(result)==0,"fresh process resets state");
                var args2=List.of("2","1, .5, .25, 0");
                fixture=new ExperimentFixture("causal",List.of(ExperimentFixture.Step.observed(args1,result),ExperimentFixture.Step.observed(args2,s.invoke("causal",args2))));
                fixture.save(root.resolve("fixture.json"));
                check(ExperimentFixture.load(root.resolve("fixture.json")).equals(fixture),"fixture roundtrip");
            }
            try(var s=new ExperimentSession()){
                s.start(root,jdk);check(fixture.replay(s)==0,"fresh fixture replay");
            }
        }finally{try(var walk=Files.walk(root)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("ExperimentTest passed");
    }
}
