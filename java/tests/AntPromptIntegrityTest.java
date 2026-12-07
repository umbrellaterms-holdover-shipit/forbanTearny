package capabilities;

import java.util.*;
import shared.Json;

public final class AntPromptIntegrityTest {
    static void check(boolean condition,String reason){if(!condition)throw new AssertionError(reason);}
    public static void main(String[] args){
        String objective="IMPLEMENT_EXACT_FIXTURE_OBJECTIVE";
        String acceptance="PRESERVE_EXACT_ACCEPTANCE";
        String target="java/src/capabilities/Expected.java";
        var job=Map.of("objective",objective,"acceptance",List.of(acceptance),
            "scope",List.of(target),"write_scope",List.of(target),"required_files",List.of(target));
        var memory=new AntWorkingMemory("system",Map.of("job",job));
        var evidence=Map.of("preloaded",List.of(Map.of("text","source evidence ".repeat(3500))));
        for(int i=0;i<12;i++)memory.record(Map.of("tool","read"),evidence);
        var messages=memory.messages(1,4,Map.of("changed",0),evidence);
        String authoritative=messages.get(1).get("content");
        check(authoritative.contains(objective)&&authoritative.contains(acceptance)&&authoritative.contains(target),"Assignment lost");
        check(!authoritative.contains("source evidence"),"Evidence mixed with assignment");
        check(Json.write(messages).length()<=48000,"Context cap exceeded");
        var resumed=new AntWorkingMemory("system",Map.of("job",job));
        resumed.restore(memory.checkpoint(evidence));
        check(resumed.messages(1,4,Map.of(),evidence).get(1).get("content").equals(authoritative),"Restored assignment changed");
        try{new AntWorkingMemory("system",Map.of("objective","x".repeat(25000)));throw new AssertionError("Oversized assignment was silently cut");}
        catch(IllegalArgumentException expected){}
        System.out.println("AntPromptIntegrityTest passed");
    }
}
