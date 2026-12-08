package capabilities;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Read-only lexical retrieval. A backend retains its own ranking/query semantics.
 * Rows include id, source, locator, preview; revision-bound backends also supply
 * the exact body, revisionDigest, start/end/total and vault identity. */
@FunctionalInterface
public interface KnowledgeSearch {
    List<Map<String,Object>> search(String query,int limit,BooleanSupplier cancelled)throws IOException;
}
