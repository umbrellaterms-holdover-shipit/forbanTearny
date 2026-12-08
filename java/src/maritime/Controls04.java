package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Local persistent control bindings. GLFW key codes are simple integers. */
final class Controls04 {
    static final String[] LABELS={"Forward","Backward","Left","Right","Jump / ascend","Descend","Sprint","Toggle flight","Inventory","Save","Debug overlay","Unload / rotate part","Paddle","Crafting","Operate lever","Cycle brush size"};
    static final int[] DEFAULTS={87,83,65,68,32,341,340,293,69,294,292,82,80,67,70,66};
    static final int FORWARD=0,BACK=1,LEFT=2,RIGHT=3,JUMP=4,DESCEND=5,SPRINT=6,FLIGHT=7,INVENTORY=8,SAVE=9,DEBUG=10,UNLOAD=11,PADDLE=12,CRAFT=13,LEVER=14,BRUSH=15;
    static Path file(){return Build03.DATA.resolve("controls.properties");}
    final int[] keys=DEFAULTS.clone();
    Controls04()throws IOException{
        if(!Files.exists(file()))return;var p=new Properties();try(var in=Files.newInputStream(file())){p.load(in);}
        int[] candidate=DEFAULTS.clone();var used=new HashSet<Integer>();
        try{for(int i=0;i<candidate.length;i++){int fallback=DEFAULTS[i];if(i>=CRAFT&&p.getProperty("key."+i)==null&&used.contains(fallback)){for(int alt:new int[]{75,77,78,79,85,89,298})if(!used.contains(alt)){fallback=alt;break;}}int k=Integer.parseInt(p.getProperty("key."+i,Integer.toString(fallback)));if(!valid(k)||!used.add(k))throw new IllegalArgumentException("Invalid control configuration");candidate[i]=k;}System.arraycopy(candidate,0,keys,0,keys.length);}
        catch(IllegalArgumentException e){System.err.println("Invalid control configuration; using defaults");}
    }
    static boolean valid(int k){return k>=32&&k<=348&&k!=256&&!(k>=48&&k<=57)&&k!=258;}
    int index(int key){for(int i=0;i<keys.length;i++)if(keys[i]==key)return i;return -1;}
    int key(int action){return keys[action];}
    void bind(int action,int k)throws IOException{
        if(!valid(k))throw new IllegalArgumentException("Esc, Tab and hotbar numbers are reserved");
        int other=index(k);if(other>=0&&other!=action)throw new IllegalArgumentException("Already assigned to "+LABELS[other]);
        int old=keys[action];keys[action]=k;try{save();}catch(IOException e){keys[action]=old;throw e;}
    }
    void defaults()throws IOException{int[] old=keys.clone();System.arraycopy(DEFAULTS,0,keys,0,keys.length);try{save();}catch(IOException e){System.arraycopy(old,0,keys,0,keys.length);throw e;}}
    void save()throws IOException{Files.createDirectories(Build03.DATA);var p=new Properties();for(int i=0;i<keys.length;i++)p.setProperty("key."+i,Integer.toString(keys[i]));
        Path tmp=file().resolveSibling("controls.tmp");try(var out=Files.newOutputStream(tmp)){p.store(out,"Maritime Age controls");}Build03.atomic(tmp,file());}
    static String name(int k){if(k>=290&&k<=314)return "F"+(k-289);if(k>=65&&k<=90)return Character.toString((char)k);return switch(k){case 32->"Space";case 340->"Left Shift";case 341->"Left Ctrl";case 344->"Right Shift";case 345->"Right Ctrl";case 262->"Right arrow";case 263->"Left arrow";case 264->"Down arrow";case 265->"Up arrow";default->"Key "+k;};}
}
