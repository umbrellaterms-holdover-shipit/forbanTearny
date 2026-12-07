package chatterbox;

import java.util.*;
import static chatterbox.Json.*;

/** Semantic application colors and independently selectable ocean palettes. */
final class Appearance {
    record Theme(String background,String surface,String raised,String border,String text,String muted,String accent,String selection){
        Theme{for(String c:List.of(background,surface,raised,border,text,muted,accent,selection))validate(c);}
        Map<String,Object> json(){return obj("background",background,"surface",surface,"raised",raised,"border",border,"text",text,"muted",muted,"accent",accent,"selection",selection);}
        static Theme read(Object raw,Theme fallback){
            try{var m=map(raw);return new Theme(s(m,"background"),s(m,"surface"),s(m,"raised"),s(m,"border"),s(m,"text"),s(m,"muted"),s(m,"accent"),s(m,"selection"));}
            catch(RuntimeException ex){return fallback;}
        }
        String css(){return "-cb-bg:"+background+";-cb-surface:"+surface+";-cb-raised:"+raised+";-cb-border:"+border+";-cb-text:"+text+";-cb-muted:"+muted+";-cb-accent:"+accent+";-cb-selection:"+selection+";-cb-selected-text:"+contrasting(selection)+";";}
        double textContrast(){return Math.min(Math.min(contrast(text,background),contrast(text,surface)),contrast(text,raised));}
    }
    record Ocean(String background,String low,String high,String speaker,String player,String text){
        Ocean{for(String c:List.of(background,low,high,speaker,player,text))validate(c);}
        Map<String,Object> json(){return obj("background",background,"low",low,"high",high,"speaker",speaker,"player",player,"text",text);}
        static Ocean read(Object raw,Ocean fallback){
            try{var m=map(raw);return new Ocean(s(m,"background"),s(m,"low"),s(m,"high"),s(m,"speaker"),s(m,"player"),s(m,"text"));}
            catch(RuntimeException ex){return fallback;}
        }
    }
    static final Map<String,Theme> THEMES;
    static final Map<String,Ocean> OCEANS;
    static{
        var themes=new LinkedHashMap<String,Theme>();
        themes.put("Bioluminescence",new Theme("#101c24","#192b34","#263c46","#415b65","#e3f3f3","#a6c2c8","#79dfce","#31665f"));
        themes.put("Nebula",new Theme("#191526","#262037","#392e4c","#5e5077","#f0e9fa","#c2b3d8","#c5a1fa","#59437c"));
        themes.put("Embers",new Theme("#21191a","#322326","#463136","#72504f","#fff0e6","#d9b8a8","#ffc08a","#784739"));
        themes.put("Japanese garden",new Theme("#18241e","#26382e","#374c3d","#58725f","#f2efe2","#c1cfb7","#e9b8c0","#516c50"));
        themes.put("Ink and paper",new Theme("#e8e5df","#faf7ef","#dedbd3","#ada79c","#272824","#565b55","#225c57","#b7d1c8"));
        THEMES=Collections.unmodifiableMap(themes);
        var oceans=new LinkedHashMap<String,Ocean>();
        oceans.put("Bioluminescence",new Ocean("#081e2b","#196e8f","#66ebd2","#537c89","#ffe2a3","#e7ffff"));
        oceans.put("Nebula",new Ocean("#141026","#6840a0","#f2a4f5","#78628d","#f7e8ab","#f1e6ff"));
        oceans.put("Embers",new Ocean("#201416","#a13b43","#ffb65d","#9c655b","#fff1bb","#fff0e8"));
        oceans.put("Japanese garden",new Ocean("#172520","#547c68","#efb6c3","#88a68d","#eee2b3","#fff7e5"));
        oceans.put("Ink and paper",new Ocean("#efebe1","#9bb7b5","#387c7d","#626d68","#633f39","#283a38"));
        OCEANS=Collections.unmodifiableMap(oceans);
    }
    static Theme defaultTheme(){return THEMES.get("Bioluminescence");}
    static Ocean defaultOcean(){return OCEANS.get("Bioluminescence");}
    static void validate(String color){if(color==null||!color.matches("#[0-9a-fA-F]{6}"))throw new IllegalArgumentException("Expected #RRGGBB color");}
    static int rgb(String color){validate(color);return Integer.parseInt(color.substring(1),16);}
    static String contrasting(String color){return contrast(color,"#ffffff")>=contrast(color,"#151515")?"#ffffff":"#151515";}
    static double contrast(String a,String b){double x=luminance(rgb(a)),y=luminance(rgb(b));return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
    private static double channel(int n){double c=n/255.;return c<=.04045?c/12.92:Math.pow((c+.055)/1.055,2.4);}
    private static double luminance(int rgb){return .2126*channel((rgb>>16)&255)+.7152*channel((rgb>>8)&255)+.0722*channel(rgb&255);}
}
