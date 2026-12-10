package builder;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;

/** Reuse installed Playground LWJGL/JOML classes and matching local native jars.
 * No downloads, no global classpath changes, no inclusion in ordinary Swing builds.
 */
public final class NativeClasspath {
    private NativeClasspath(){}
    public static List<Path> forProject(BuilderProject project)throws Exception{
        Path base=BuilderExample.runtimeClasspath();
        if(project.nodes().stream().noneMatch(n->n.kind()==BuilderProject.Kind.GL_VIEWPORT))return List.of(base);
        return resolve(base);
    }
    public static List<Path> resolve(Path base)throws Exception{
        String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT),arch=System.getProperty("os.arch","").toLowerCase(Locale.ROOT);
        String platform=os.startsWith("windows")?"windows":os.startsWith("linux")?"linux":null;
        if(platform==null||!Set.of("amd64","x86_64").contains(arch))throw new IOException("Native Builder scene requires Windows/Linux x64 and local LWJGL natives.");
        LinkedHashSet<Path> paths=new LinkedHashSet<>();paths.add(base.toRealPath());
        for(String type:List.of("shared.NativeScene","org.lwjgl.Version","org.lwjgl.glfw.GLFW","org.lwjgl.opengl.GL","org.joml.Matrix4f")){
            try{
                Class<?> c=Class.forName(type,false,NativeClasspath.class.getClassLoader());
                paths.add(Path.of(c.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath());
            }catch(ClassNotFoundException|LinkageError ex){throw new IOException("Missing compiled native scene or local library: "+type+". Use the existing Playground lib and rebuild.",ex);}
        }
        // Standard IDEA classpath plus the already configured sibling lib directory.
        LinkedHashSet<Path> candidates=new LinkedHashSet<>();
        for(String entry:System.getProperty("java.class.path","").split(java.util.regex.Pattern.quote(File.pathSeparator)))if(!entry.isBlank()){
            Path p=Path.of(entry).toAbsolutePath().normalize();if(Files.isRegularFile(p))candidates.add(p.toRealPath());
        }
        for(Path root=base.toAbsolutePath();root!=null;root=root.getParent()){
            Path dir=root.resolve("lib");
            if(Files.isDirectory(dir)){
                try(var list=Files.list(dir)){for(Path p:list.filter(Files::isRegularFile).sorted().toList())candidates.add(p.toRealPath());}
                break;
            }
        }
        for(Path p:List.copyOf(paths))if(Files.isRegularFile(p)&&p.getParent()!=null){
            try(var list=Files.list(p.getParent())){for(Path jar:list.filter(Files::isRegularFile).sorted().toList())candidates.add(jar.toRealPath());}
        }
        for(String module:List.of("lwjgl","lwjgl-glfw","lwjgl-opengl")){
            String marker=platform.equals("windows")?module.replace('-','_')+".dll":"lib"+module.replace('-','_')+".so";
            // Actual LWJGL natives use lwjgl.dll, glfw.dll and lwjgl_opengl.dll (Linux lib*.so).
            if(module.equals("lwjgl-glfw"))marker=platform.equals("windows")?"glfw.dll":"libglfw.so";
            final String suffix=marker;
            List<Path> matches=new ArrayList<>();
            for(Path p:candidates){
                String name=p.getFileName().toString().toLowerCase(Locale.ROOT);
                if(!name.matches(java.util.regex.Pattern.quote(module)+"(?:-[0-9][^-]*)?-natives-"+platform+"\\.jar"))continue;
                try(JarFile jar=new JarFile(p.toFile())){
                    if(jar.stream().anyMatch(entry->entry.getName().endsWith("/"+suffix)||entry.getName().equals(suffix)||entry.getName().contains("/"+suffix+".")))matches.add(p);
                }
            }
            if(matches.size()!=1)throw new IOException((matches.isEmpty()?"Missing":"Ambiguous")+" local "+module+" "+platform+" x64 native JAR; keep one matching installed version.");
            paths.add(matches.get(0));
        }
        return List.copyOf(paths);
    }
}
