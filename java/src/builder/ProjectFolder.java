package builder;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Project ownership: design and one generated file, independent handwritten source tree. */
public final class ProjectFolder {
    private ProjectFolder(){}
    public static final String DESIGN="design/application.builder.json";
    private static final String GENERATED="generated/DesignedApp.java", HASH="generated/.builder-sha256";
    public static Path initialize(Path selected)throws IOException{
        Path root=selected.toAbsolutePath().normalize();
        if(!Files.exists(root))Files.createDirectories(root);
        if(Files.isSymbolicLink(root)||!Files.isDirectory(root))throw new IOException("Choose a real project directory");
        root=root.toRealPath();
        for(String name:List.of("design","generated","src","resources","tests","build")){
            Path p=root.resolve(name);
            if(Files.isSymbolicLink(p))throw new IOException("Symbolic links not allowed in project: "+name);
            Files.createDirectories(p);
        }
        return root;
    }
    public static Path open(Path root)throws IOException{
        root=root.toRealPath();
        check(root,DESIGN);
        if(!Files.isRegularFile(root.resolve(DESIGN)))throw new IOException("Not a Builder project");
        return root;
    }
    static Path check(Path root,String relative)throws IOException{
        Path p=root.resolve(relative).normalize();
        if(!p.startsWith(root))throw new IOException("Path escapes project");
        Path current=root;
        for(Path part:root.relativize(p)){
            current=current.resolve(part);
            if(Files.isSymbolicLink(current))throw new IOException("Symbolic link in project: "+relative);
        }
        return p;
    }
    public static void save(Path root,BuilderProject project)throws IOException{
        Path design=check(root,DESIGN);
        ProjectIO.save(design,project);
    }
    public static BuilderProject load(Path root)throws IOException{return ProjectIO.load(check(root,DESIGN));}
    public static void generate(Path root,BuilderProject project)throws IOException{
        Path file=check(root,GENERATED),hash=check(root,HASH);
        byte[] code=ProjectGenerator.generate(project).getBytes(StandardCharsets.UTF_8);
        String desired=digest(code);
        if(Files.exists(file)){
            String actual=digest(read(file,2_000_000));
            if(!Files.isRegularFile(hash)||!new String(read(hash,128),StandardCharsets.UTF_8).equals(actual))
                throw new IOException("Generated Java was edited or ownership marker is missing. Preserve it elsewhere before regenerating.");
            if(actual.equals(desired))return;
        } else if(Files.exists(hash))throw new IOException("Generated source missing but ownership marker exists.");
        write(file,code);write(hash,desired.getBytes(StandardCharsets.UTF_8));
    }
    public static JavaBuild.Spec spec(Path root,BuilderProject project)throws Exception{
        if(!project.missingInputs().isEmpty())throw new IllegalArgumentException("Connect required inputs before building.");
        generate(root,project);
        LinkedHashMap<String,String> source=new LinkedHashMap<>();
        source.put(ProjectGenerator.FILE,new String(read(check(root,GENERATED),2_000_000),StandardCharsets.UTF_8));
        Path handwritten=check(root,"src");
        try(var walk=Files.walk(handwritten)){
            for(Path path:walk.sorted().toList()){
                if(Files.isSymbolicLink(path))throw new IOException("Symbolic link in handwritten sources");
                if(!Files.isRegularFile(path)||!path.toString().endsWith(".java"))continue;
                if(source.size()>=128)throw new IOException("Too many Java sources in project");
                String name=handwritten.relativize(path).toString().replace('\\','/');
                if(source.putIfAbsent(name,new String(read(path,2_000_000),StandardCharsets.UTF_8))!=null)
                    throw new IOException("Handwritten source collides with generated Java: "+name);
            }
        }
        if(project.nodes().stream().anyMatch(n->n.kind()==BuilderProject.Kind.CUSTOM)&&!source.containsKey("UserFunctions.java"))
            throw new IOException("Implement src/UserFunctions.java: static double transform(double value).");
        return new JavaBuild.Spec(check(root,"build"),source,List.of(BuilderExample.runtimeClasspath()),"DesignedApp");
    }
    private static byte[] read(Path p,int limit)throws IOException{
        try(InputStream in=Files.newInputStream(p)){byte[] bytes=in.readNBytes(limit+1);if(bytes.length>limit)throw new IOException("File exceeds size limit");return bytes;}
    }
    private static String digest(byte[] data){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}
        catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    private static void write(Path path,byte[] bytes)throws IOException{
        Path temp=Files.createTempFile(path.getParent(),".builder-",".tmp");
        try{
            Files.write(temp,bytes);
            try{Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(temp);}
    }
}
