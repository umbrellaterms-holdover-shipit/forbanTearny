package shared;

import java.nio.file.*;
import java.io.File;
import java.io.IOException;
import java.util.*;

/** Bounded local JDK discovery. No downloading, launching or full disk scanning. */
public final class CompilerDiscovery {
    public record Choice(String label,String executable){
        @Override public String toString(){return label;}
    }
    public static final Choice AUTO=new Choice("Auto (running JDK / PATH)","");
    public static final Choice CHOOSE=new Choice("Choose file…",null);
    private CompilerDiscovery(){}
    public static boolean valid(Path p){
        return p!=null&&Files.isRegularFile(p)&&p.getFileName().toString().matches("(?i)javac(?:\\.exe)?");
    }
    private static void add(Map<Path,Choice> found,Path p,String label){
        try{
            if(!valid(p))return;
            Path key=p.toRealPath();if(found.containsKey(key))return;
            found.put(key,new Choice(label+" / "+p.toAbsolutePath().normalize(),p.toAbsolutePath().normalize().toString()));
        }catch(IOException|RuntimeException ignored){}
    }
    private static void home(Map<Path,Choice> found,Path p,String label){
        if(p==null)return;
        add(found,p.resolve("bin/javac.exe"),label);add(found,p.resolve("bin/javac"),label);
    }
    private static void children(Map<Path,Choice> found,Path parent){
        if(parent==null||!Files.isDirectory(parent))return;
        try(var children=Files.list(parent)){
            for(Path p:children.filter(Files::isDirectory).limit(100).toList()){
                home(found,p,p.getFileName().toString());
                home(found,p.resolve("Contents/Home"),p.getFileName().toString());
            }
        }catch(IOException|RuntimeException ignored){}
    }
    private static Path env(String name){
        try{String v=System.getenv(name);return v==null||v.isBlank()?null:Path.of(v);}catch(RuntimeException e){return null;}
    }
    public static List<Choice> discover(){
        Map<Path,Choice> found=new LinkedHashMap<>();
        home(found,Path.of(System.getProperty("java.home")),"Running JDK "+System.getProperty("java.version"));
        home(found,env("JAVA_HOME"),"JAVA_HOME");
        String path=System.getenv("PATH");
        if(path!=null)for(String entry:path.split(java.util.regex.Pattern.quote(File.pathSeparator))){
            try{if(!entry.isBlank()){Path p=Path.of(entry.replace("\"",""));add(found,p.resolve("javac.exe"),"PATH");add(found,p.resolve("javac"),"PATH");}}
            catch(RuntimeException ignored){}
        }
        Path user=Path.of(System.getProperty("user.home"));
        for(String dir:List.of(".jdks",".jenv/versions",".sdkman/candidates/java","AppData/Local/Programs/Eclipse Adoptium","AppData/Local/Programs/Microsoft"))
            children(found,user.resolve(dir));
        for(String variable:List.of("ProgramFiles","ProgramFiles(x86)")){
            Path program=env(variable);if(program==null)continue;
            for(String vendor:List.of("Java","Eclipse Adoptium","Microsoft","Amazon Corretto","BellSoft","Zulu","Semeru"))
                children(found,program.resolve(vendor));
        }
        children(found,Path.of("/usr/lib/jvm"));children(found,Path.of("/Library/Java/JavaVirtualMachines"));
        List<Choice> result=new ArrayList<>();result.add(AUTO);result.addAll(found.values());result.add(CHOOSE);return List.copyOf(result);
    }
}
