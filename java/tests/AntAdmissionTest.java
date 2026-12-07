package capabilities;
import java.util.*;
public final class AntAdmissionTest{
    static AntColony.Job job(String id,List<String> deps,String file){
        return new AntColony.Job(id,"code","cultivation",id,List.of(file),deps,Map.of("write_scope",List.of(file)),id);
    }
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    public static void main(String[] args){
        var first=job("kanban-first-model",List.of(),"java/src/Board.java");
        var dep=job("kanban-first-grid",List.of(first.id()),"java/src/Grid.java");
        var independent=job("other",List.of(),"java/src/Other.java");
        var conflict=job("overlap",List.of(),"java/src/Board.java");
        var sleep=job("sleep",List.of(),"java/src/Sleep.java");
        var board=List.of(first,dep,independent,conflict,sleep);
        var states=Map.of(first.id(),"running",dep.id(),"queued",independent.id(),"queued",conflict.id(),"queued",sleep.id(),"sleeping");
        check(!AntColony.writeConflict(independent,board,List.of(first.id())),"Independent work should not be blocked by priority");
        check(AntColony.writeConflict(conflict,board,List.of(first.id())),"Overlapping writes serialized");
        var counts=AntColony.admissionSummary(board,states,List.of(first.id()),Set.of(first.key()),1);
        for(var e:Map.of("ready",1,"dependencies",1,"write_wait",1,"unfinished",1,"running",1).entrySet())
            check(e.getValue().equals(counts.get(e.getKey())),e.getKey());
        check(AntColony.overlaps("java/src","java/src/Board.java"),"directory conflict");
        check(!AntColony.overlaps("java/src/A.java","java/src/AB.java"),"distinct files");
        var promotedRaw=new LinkedHashMap<String,Object>();
        promotedRaw.put("write_scope",List.of("java/src/Other.java"));
        var before=AntColony.instructionKey(promotedRaw,"revision",false);
        promotedRaw.put("planner_priority",true);
        var promoted=new AntColony.Job("integration","code","cultivation","integration",List.of("java/src/Other.java"),List.of(),promotedRaw,"integration");
        check(AntColony.priorityJob(first),"Existing Kanban priority");
        check(AntColony.priorityJob(promoted),"Planner priority should affect dispatch");
        check(!AntColony.priorityJob(independent),"Reserve job remains ordinary");
        check(before.equals(AntColony.instructionKey(promotedRaw,"revision",false)),"Priority must preserve paid receipt identity");
        check(!AntColony.writeConflict(promoted,board,List.of(first.id())),"Priority must not block disjoint writers");
        System.out.println("AntAdmissionTest passed");
    }
}
