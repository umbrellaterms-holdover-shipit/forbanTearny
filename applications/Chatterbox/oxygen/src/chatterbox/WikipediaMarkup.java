package chatterbox;

import java.util.List;

/** Portable representation of sanitized article markup, with no HTML parser dependency. */
final class WikipediaMarkup {
    record Picture(String file,String alt){}
    record Result(String markdown,List<Picture> pictures){
        Result{pictures=List.copyOf(pictures);}
    }
    static String escape(String text){return text.replace("\\","\\\\").replace("[","\\[").replace("]","\\]").replace("*","\\*").replace(String.valueOf((char)96),"\\"+(char)96).replace("<","&lt;").replace(">","&gt;");}
}
