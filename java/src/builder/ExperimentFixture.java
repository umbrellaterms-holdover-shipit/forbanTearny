package builder;

import shared.Json;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.*;
import java.util.*;

/** Explicitly saved local observations. Timing is not part of expected behavior. */
public record ExperimentFixture(String recipe,List<Step> steps){
    public static final int MAX_STEPS=32,MAX_BYTES=512_000;
    public record Step(List<String> inputs,boolean ok,Object value,String error){
        public Step{inputs=List.copyOf(inputs);error=Objects.requireNonNull(error);}
        static Step observed(List<String> inputs,ExperimentSession.Result result){
            return new Step(inputs,result.ok(),result.value(),result.error());
        }
        boolean matches(ExperimentSession.Result result){
            return ok==result.ok()&&(ok?Objects.equals(value,result.value()):error.equals(result.error()));
        }
    }
    public ExperimentFixture{
        var r=ExperimentCatalog.get(recipe);steps=List.copyOf(steps);
        if(steps.isEmpty()||steps.size()>MAX_STEPS)throw new IllegalArgumentException("Fixture must contain 1–32 steps");
        for(Step s:steps)if(s.inputs().size()!=r.fields().size()||Json.write(s.inputs()).length()>4096)throw new IllegalArgumentException("Invalid fixture inputs");
    }
    public String encode(){
        List<Object> rows=new ArrayList<>();
        for(Step s:steps){
            Map<String,Object> row=new LinkedHashMap<>();row.put("inputs",s.inputs());row.put("ok",s.ok());row.put("value",s.value());row.put("error",s.error());rows.add(row);
        }
        return Json.write(Map.of("version",1,"recipe",recipe,"steps",rows));
    }
    public static ExperimentFixture decode(String source){
        if(source.length()>MAX_BYTES)throw new IllegalArgumentException("Fixture too large");
        if(!(Json.read(source) instanceof Map<?,?> root)||!Long.valueOf(1).equals(root.get("version"))||!(root.get("recipe") instanceof String recipe)||!(root.get("steps") instanceof List<?> rows)||rows.size()>MAX_STEPS)
            throw new IllegalArgumentException("Invalid fixture");
        List<Step> steps=new ArrayList<>();
        for(Object item:rows){
            if(!(item instanceof Map<?,?> m)||!(m.get("inputs") instanceof List<?> inputs)||!(m.get("ok") instanceof Boolean ok)||!(m.get("error") instanceof String error))
                throw new IllegalArgumentException("Invalid step");
            ArrayList<String> values=new ArrayList<>();for(Object x:inputs)if(x instanceof String s)values.add(s);else throw new IllegalArgumentException("Invalid input");
            steps.add(new Step(values,ok,m.get("value"),error));
        }
        return new ExperimentFixture(recipe,steps);
    }
    public void save(Path path)throws IOException{
        byte[] bytes=encode().getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_BYTES)throw new IOException("Fixture too large");
        Files.write(path,bytes,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
    }
    public static ExperimentFixture load(Path path)throws IOException{
        try(InputStream in=Files.newInputStream(path)){
            byte[] bytes=in.readNBytes(MAX_BYTES+1);if(bytes.length>MAX_BYTES)throw new IOException("Fixture too large");
            return decode(new String(bytes,StandardCharsets.UTF_8));
        }
    }
    /** Caller must supply a fresh session. Returns first mismatching step, or zero. */
    public int replay(ExperimentSession fresh)throws Exception{
        for(int i=0;i<steps.size();i++)if(!steps.get(i).matches(fresh.invoke(recipe,steps.get(i).inputs())))return i+1;
        return 0;
    }
}
