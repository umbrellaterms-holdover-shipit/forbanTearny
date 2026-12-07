package chatterbox;

import java.util.Map;

/** The modifier reverses the normal reading navigation preference. */
enum LinkOpening {
    CURRENT, NEW_FOREGROUND, NEW_BACKGROUND;
    static final String KEY="ctrl_click_opens_new_tab";
    static boolean ctrlOpensNew(Map<String,Object> config){return Boolean.TRUE.equals(config.get(KEY));}
    static LinkOpening choose(boolean ctrlOpensNew,boolean ctrlDown){
        if(ctrlOpensNew)return ctrlDown?NEW_BACKGROUND:CURRENT;
        return ctrlDown?CURRENT:NEW_FOREGROUND;
    }
    static LinkOpening choose(Map<String,Object> config,boolean ctrlDown){return choose(ctrlOpensNew(config),ctrlDown);}
    boolean background(){return this==NEW_BACKGROUND;}
}
