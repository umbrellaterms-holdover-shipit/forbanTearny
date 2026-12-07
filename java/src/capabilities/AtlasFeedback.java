package capabilities;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.BiConsumer;

public final class AtlasFeedback {
    private AtlasFeedback(){}
    /** Capture every requested output before callers install any new memory. */
    public static <K> Map<K,byte[]> capture(List<K> targets,Function<K,byte[]> output,BiConsumer<K,RuntimeException> failure){
        Map<K,byte[]> next=new LinkedHashMap<>();
        for(K target:targets){
            try{
                byte[] bytes=output.apply(target);
                if(bytes==null||bytes.length==0)throw new IllegalArgumentException("Empty delayed output");
                next.put(target,bytes.clone());
            }catch(RuntimeException ex){failure.accept(target,ex);}
        }
        return next;
    }
}
