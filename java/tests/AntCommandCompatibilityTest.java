package capabilities;
import java.util.*;
public final class AntCommandCompatibilityTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args){
        var create=Map.of("tool","create","path","java/src/Example.java","text","class Example {}","remember","fixture");
        var normalized=AntColony.normalizeActionCommand(create);
        check("actions".equals(normalized.get("tool")),"Not normalized");
        var row=(Map<?,?>)((List<?>)normalized.get("actions")).get(0);
        check("create".equals(row.get("op"))&&create.get("path").equals(row.get("path"))&&create.get("text").equals(row.get("text")),"Mutation changed");
        check("fixture".equals(normalized.get("remember"))&&!row.containsKey("remember"),"Notebook lost");
        var replace=Map.of("tool","replace-all","path","docs/a.md","sha256","a".repeat(64),"old","a","new","b","expected",2);
        var edit=(Map<?,?>)((List<?>)AntColony.normalizeActionCommand(replace).get("actions")).get(0);
        check(edit.get("sha256").equals(replace.get("sha256"))&&edit.get("expected").equals(2),"Guards lost");
        var unknown=Map.of("tool","shell","command","anything");
        check(AntColony.normalizeActionCommand(unknown).equals(unknown),"Unknown tool granted authority");
        try{AntColony.normalizeActionCommand(Map.of("tool","create","op","move"));throw new AssertionError("Conflict allowed");}catch(IllegalArgumentException expected){}
        var job=Map.of("id","fixture","depends_on",List.of("base"),"objective","test");
        var gated=new LinkedHashMap<String,Object>(job);gated.put("admission_after",List.of("repair"));
        check(AntColony.instructionKey(job,"revision",false).equals(AntColony.instructionKey(gated,"revision",false)),"Admission gate invalidates paid checkpoint");
        System.out.println("AntCommandCompatibilityTest passed");
    }
}
