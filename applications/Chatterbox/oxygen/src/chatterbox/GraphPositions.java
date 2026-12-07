package chatterbox;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import static chatterbox.Json.*;

/** Workspace-local layout, independent of the search index and document contents. */
final class GraphPositions {
    static Map<String,DocumentGraph.Point> load(Path file)throws IOException{
        var out=new LinkedHashMap<String,DocumentGraph.Point>();if(!Files.exists(file))return out;
        for(var e:read(file).entrySet())if(e.getValue() instanceof Map<?,?> m&&m.get("x") instanceof Number x&&m.get("y") instanceof Number y&&Double.isFinite(x.doubleValue())&&Double.isFinite(y.doubleValue()))out.put(e.getKey(),new DocumentGraph.Point(x.doubleValue(),y.doubleValue()));return out;
    }
    static void save(Path file,Map<String,DocumentGraph.Point> positions)throws IOException{var out=obj();positions.forEach((p,pos)->out.put(p,obj("x",pos.x(),"y",pos.y())));write(file,out);}
}
