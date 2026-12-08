package capabilities;

import java.io.IOException;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.concurrent.CancellationException;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Read-only lexical retrieval. A backend retains its own ranking/query semantics.
 * Rows include id, source, locator, preview; revision-bound backends also supply
 * the exact body, revisionDigest, start/end/total and vault identity. */
@FunctionalInterface
public interface KnowledgeSearch {
    List<Map<String,Object>> search(String query,int limit,BooleanSupplier cancelled)throws IOException;
    /** Resolve actual passage text, never promote a synthetic preview to evidence. */
    default Map<String,Object> read(Map<String,Object> hit,BooleanSupplier cancelled)throws IOException{
        checkpoint(cancelled);
        if(!(hit.get("body") instanceof String body))throw new IOException("Exact passage unavailable; search again");
        var result=new LinkedHashMap<>(hit);result.put("text",body);return result;
    }
    static void checkpoint(BooleanSupplier cancelled){
        if(Thread.currentThread().isInterrupted()||(cancelled!=null&&cancelled.getAsBoolean()))throw new CancellationException();
    }
}
