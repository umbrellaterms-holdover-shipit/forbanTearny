package chatterbox;

import java.util.*;

/** Human-readable Windows-safe paths. The title, not an implementation ID, is the filename. */
final class NoteNames {
    static String stem(String title){
        String name=title.replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*#%\\[\\]]"," ").replaceAll("\\s+"," ").strip().replaceAll("[. ]+$","");
        if(name.isBlank()||name.startsWith("."))name="Untitled note";
        if(name.matches("(?i)^(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\\..*)?$"))name="_"+name;
        if(name.length()>80){int end=80;if(Character.isHighSurrogate(name.charAt(end-1)))end--;name=name.substring(0,end).strip().replaceAll("[. ]+$","");}
        return name.isBlank()?"Untitled note":name;
    }
    static String unique(String folder,String title,Collection<String> existing){
        var occupied=new HashSet<String>();for(String path:existing)occupied.add(path.toLowerCase(Locale.ROOT));
        String prefix=folder.isBlank()?"":folder+"/",base=stem(title),candidate=prefix+base+".md";
        for(int i=2;occupied.contains(candidate.toLowerCase(Locale.ROOT));i++)candidate=prefix+base+" ("+i+").md";
        return candidate;
    }
    static String parent(String id){int slash=id.lastIndexOf('/');return slash<0?"":id.substring(0,slash);}
}
