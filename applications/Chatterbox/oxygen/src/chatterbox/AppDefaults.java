package chatterbox;

import java.util.*;
import static chatterbox.Json.*;

/** Defaults for new or incomplete configurations. Never reset an explicit saved setting. */
final class AppDefaults {
    static final String MODEL="deepseek/deepseek-v4-flash-0731";
    static final int OUTPUT=10000,PASSAGE=8000,CONTEXT=36000;
    static Map<String,Object> apply(Map<String,Object> source){
        var c=new LinkedHashMap<>(source);
        if(s(c,"model").isBlank())c.put("model",MODEL);
        c.putIfAbsent("navigation_model","");c.putIfAbsent("novelty_model","");
        c.putIfAbsent("fast_wander",false);c.putIfAbsent("disable_reasoning",false);
        c.putIfAbsent("max_output_tokens",OUTPUT);c.putIfAbsent("retry_invalid_reply",false);c.putIfAbsent("retry_output_tokens",OUTPUT);
        c.putIfAbsent(LinkOpening.KEY,false);c.putIfAbsent("selection_search_enabled",true);c.putIfAbsent("selection_search_limited",true);c.putIfAbsent("selection_search_max_chars",SelectionSearchPolicy.DEFAULT_MAXIMUM);
        c.putIfAbsent("note_context_chars",PASSAGE);c.putIfAbsent("request_context_chars",CONTEXT);
        if(s(c,"tts_engine").isBlank()){
            // Preserve older explicitly configured external engines.
            c.put("tts_engine",!s(c,"piper_exe").isBlank()?"piper":!s(c,"sherpa_exe").isBlank()?"kokoro":!s(c,"sapi_voice").isBlank()?"sapi":"bundled_piper");
        }
        return c;
    }
}
