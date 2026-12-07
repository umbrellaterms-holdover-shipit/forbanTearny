package capabilities;

import shared.Json;
import java.util.*;

/** Working context, distinct from the append-only unabridged conversation archive. */
final class AntWorkingMemory {
    private static final int CAP=48000;
    record Turn(String command,String result){}
    private final String system,task;
    private final Deque<Turn> turns=new ArrayDeque<>();
    private final Deque<String> notes=new ArrayDeque<>();
    private final Set<String> seenEvidence=new LinkedHashSet<>();
    private final Map<String,Map<String,Object>> observations=new LinkedHashMap<>();
    AntWorkingMemory(String system,Object task){
        this.system=system;
        // The assignment is authoritative and indivisible; evidence can be clipped.
        this.task=Json.write(task);
        if(this.task.length()>24000)throw new IllegalArgumentException("Assignment too large for working context; split the job");
    }
    static String clip(String s,int cap){return s.substring(0,Math.min(cap,s.length()));}
    void note(Object o){
        if(o instanceof String s&&!s.isBlank()){notes.addLast(clip(s,600));while(notes.size()>8)notes.removeFirst();}
    }
    void record(Object command,Object result){
        turns.addLast(new Turn(clip(Json.write(command),5000),clip(Json.write(result),18000)));
        while(turns.size()>12)turns.removeFirst();
    }
    boolean markNew(String observation,Object result){
        String key=AntWorkspace.digestText(observation+"\n"+Json.write(result));
        if(seenEvidence.size()>=512&&!seenEvidence.contains(key))return false;
        return seenEvidence.add(key);
    }
    Map<String,Object> checkpoint(Object latest){
        return Map.of("turns",turns.stream().map(t->Map.of("command",t.command(),"result",t.result())).toList(),
            "notes",List.copyOf(notes),"seen",List.copyOf(seenEvidence),"latest",clip(Json.write(latest),18000));
    }
    void restore(Map<?,?> snapshot){
        for(Object item:AntWorkspace.list(snapshot.get("turns"))){
            Map<?,?> row=AntWorkspace.map(item);
            turns.addLast(new Turn(clip(AntWorkspace.text(row,"command"),5000),clip(AntWorkspace.text(row,"result"),18000)));
            while(turns.size()>12)turns.removeFirst();
        }
        for(Object item:AntWorkspace.list(snapshot.get("notes")))note(item);
        if(snapshot.get("seen") instanceof List<?> list)for(Object item:list)if(item instanceof String key&&key.matches("[0-9a-f]{64}")&&seenEvidence.size()<512)seenEvidence.add(key);
        // Old observation cache is deliberately not restored: the shared
        // checkout can have changed between slices.
    }
    Map<String,Object> observation(String key){return observations.get(key);}
    void observed(String key,Map<String,Object> value){
        if(observations.size()>=48)observations.remove(observations.keySet().iterator().next());
        observations.put(key,value);
    }
    static String observationKey(String tool,Map<?,?> cmd,String fingerprint){
        // Normalize omitted/default arguments and ignore annotations such as remember.
        Map<String,Object> id=new TreeMap<>();id.put("tool",tool);id.put("staged",fingerprint);
        switch(tool){
            case "list"->id.put("contains",get(cmd,"contains",""));
            case "read"->{id.put("path",get(cmd,"path",""));id.put("start",get(cmd,"start",1));id.put("count",get(cmd,"count",160));}
            case "search"->{id.put("query",get(cmd,"query",""));id.put("contains",get(cmd,"contains",""));id.put("after",get(cmd,"after",""));id.put("max_files",get(cmd,"max_files",40));id.put("max_hits",get(cmd,"max_hits",30));}
            default->throw new IllegalArgumentException("Not an observation");
        }
        return AntWorkspace.digestText(Json.write(id));
    }
    static Object get(Map<?,?> m,String k,Object fallback){return m.containsKey(k)?m.get(k):fallback;}
    List<Map<String,String>> messages(int turn,int max,Object progress,Object latest){
        String guidance=Json.write(Map.of("turn",turn,"remaining",max-turn,"progress",progress,"notes",notes,
            "latest_result",clip(Json.write(latest),20000)));
        List<Turn> keep=new ArrayList<>(turns);
        List<Map<String,String>> messages;
        while(true){
            messages=new ArrayList<>();
            messages.add(Map.of("role","system","content",system));
            messages.add(Map.of("role","user","content","Complete assignment (objective, scope, acceptance and deliverables; never truncated):\n"+task));
            for(Turn t:keep){
                messages.add(Map.of("role","assistant","content",t.command()));
                messages.add(Map.of("role","user","content","Tool result:\n"+t.result()));
            }
            messages.add(Map.of("role","user","content","Current job state:\n"+guidance));
            if(Json.write(messages).length()<=CAP)return messages;
            if(!keep.isEmpty()){keep.remove(0);continue;}
            // Keep the complete task and notes, reduce only latest observation.
            guidance=Json.write(Map.of("turn",turn,"remaining",max-turn,"progress",progress,"notes",notes,
                "latest_result_preview",clip(Json.write(latest),4000),"truncated",true));
            messages.set(messages.size()-1,Map.of("role","user","content","Current job state:\n"+guidance));
            if(Json.write(messages).length()>CAP)throw new IllegalArgumentException("Working context cap");
            return messages;
        }
    }
}
