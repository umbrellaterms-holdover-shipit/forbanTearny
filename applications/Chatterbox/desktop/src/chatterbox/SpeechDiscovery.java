package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Bounded discovery only. No discovered executable is run. */
final class SpeechDiscovery {
    record Match(String type,Path executable,Path model,Path bundle){
        @Override public String toString(){return type+" · "+model.getFileName()+" · "+executable;}
    }
    record Result(List<Match> matches,boolean limited){}
    static List<Path> usualRoots(){
        var roots=new LinkedHashSet<Path>();
        String home=System.getProperty("user.home","");
        if(!home.isBlank()){
            Path p=Path.of(home);
            for(String name:List.of("Downloads","Documents","Desktop","scoop","AppData/Local/Programs"))roots.add(p.resolve(name));
        }
        for(String name:List.of("ProgramFiles","ProgramFiles(x86)","LOCALAPPDATA")){
            String value=System.getenv(name);if(value!=null&&!value.isBlank())roots.add(Path.of(value));
        }
        roots.add(Path.of(".").toAbsolutePath().normalize());
        return List.copyOf(roots);
    }
    static Result scan(Collection<Path> roots,BooleanSupplier cancelled)throws IOException {
        var piper=new LinkedHashSet<Path>();var sherpa=new LinkedHashSet<Path>();
        var piperModels=new LinkedHashSet<Path>();var kokoroModels=new LinkedHashSet<Path>();
        var seen=new HashSet<Path>();
        long deadline=System.nanoTime()+30_000_000_000L;int[] visited={0};boolean[] limited={false};
        BooleanSupplier stop=()->{
            if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())return true;
            if(visited[0]>=100_000||System.nanoTime()>=deadline){limited[0]=true;return true;}
            return false;
        };
        for(Path candidate:roots){
            if(stop.getAsBoolean())break;
            if(!Files.isDirectory(candidate))continue;
            Path root;try{root=candidate.toRealPath();}catch(IOException ex){continue;}
            if(!seen.add(root))continue;
            try{Files.walkFileTree(root,EnumSet.noneOf(FileVisitOption.class),9,new SimpleFileVisitor<Path>(){
                @Override public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attrs){
                    if(stop.getAsBoolean())return FileVisitResult.TERMINATE;visited[0]++;
                    String name=dir.getFileName()==null?"":dir.getFileName().toString();
                    if(!dir.equals(root)&&(name.equals(".git")||name.equals(".chatterbox")||name.equals("node_modules")||name.equals("Windows")||name.equals("$Recycle.Bin")))return FileVisitResult.SKIP_SUBTREE;
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attrs){
                    if(stop.getAsBoolean())return FileVisitResult.TERMINATE;visited[0]++;
                    if(!attrs.isRegularFile()||attrs.isSymbolicLink())return FileVisitResult.CONTINUE;
                    String name=file.getFileName().toString().toLowerCase(Locale.ROOT);
                    if(name.equals("piper.exe")||name.equals("piper"))piper.add(file);
                    if(name.equals("sherpa-onnx-offline-tts.exe")||name.equals("sherpa-onnx-offline-tts"))sherpa.add(file);
                    if(name.endsWith(".onnx")){
                        if(name.contains("kokoro")){Path dir=file.getParent();if(Files.isRegularFile(dir.resolve("voices.bin"))&&Files.isRegularFile(dir.resolve("tokens.txt"))&&Files.isDirectory(dir.resolve("espeak-ng-data")))kokoroModels.add(file);}
                        else if(Files.isRegularFile(Path.of(file+".json")))try{
                            var meta=Json.read(Path.of(file+".json"));
                            if(meta.containsKey("phoneme_id_map")||meta.containsKey("speaker_id_map"))piperModels.add(file);
                        }catch(Exception ignored){}
                    }
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFileFailed(Path path,IOException ex){return stop.getAsBoolean()?FileVisitResult.TERMINATE:FileVisitResult.CONTINUE;}
            });}catch(IOException|SecurityException ignored){}
        }
        if(cancelled.getAsBoolean())return new Result(List.of(),false);
        var matches=new ArrayList<Match>();
        pair(matches,"Piper",piper,piperModels,false);
        pair(matches,"Kokoro",sherpa,kokoroModels,true);
        return new Result(List.copyOf(matches),limited[0]);
    }
    private static void pair(List<Match> out,String type,Set<Path> exes,Set<Path> models,boolean bundle){
        for(Path model:models){
            // Prefer a nearby executable; present only a few choices per model.
            var ranked=exes.stream().sorted(Comparator.comparingInt((Path exe)->distance(exe.getParent(),model.getParent())).thenComparing(Path::toString)).limit(3).toList();
            for(Path exe:ranked){if(out.size()>=100)return;out.add(new Match(type,exe,model,bundle?model.getParent():null));}
        }
    }
    private static int distance(Path a,Path b){
        int common=0;while(common<Math.min(a.getNameCount(),b.getNameCount())&&a.getName(common).equals(b.getName(common)))common++;
        return a.getNameCount()+b.getNameCount()-2*common+(Objects.equals(a.getRoot(),b.getRoot())?0:100);
    }
}
