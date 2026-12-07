package chatterbox;

import java.util.Map;
import static chatterbox.Json.*;

/** Automatic selection search is independent of selection, copying and explicit search. */
record SelectionSearchPolicy(boolean enabled,boolean limited,int maximum) {
    static final int DEFAULT_MAXIMUM=52;
    SelectionSearchPolicy {if(maximum<1)throw new IllegalArgumentException("Selection search maximum must be a positive whole number.");}
    static SelectionSearchPolicy from(Map<String,Object> config){
        return new SelectionSearchPolicy(!Boolean.FALSE.equals(config.get("selection_search_enabled")),
            !Boolean.FALSE.equals(config.get("selection_search_limited")),
            Math.max(1,n(config,"selection_search_max_chars",DEFAULT_MAXIMUM)));
    }
    boolean allows(String selected){
        return enabled&&selected!=null&&!selected.isBlank()&&(!limited||selected.codePointCount(0,selected.length())<=maximum);
    }
    void apply(Map<String,Object> config){
        config.put("selection_search_enabled",enabled);config.put("selection_search_limited",limited);config.put("selection_search_max_chars",maximum);
    }
}
