package shared;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class IntegratedApplicationsTest {
    static void check(boolean condition,String detail){if(!condition)throw new AssertionError(detail);}
    static void write(Path base,String path,String content)throws Exception{
        Path target=base.resolve(path);Files.createDirectories(target.getParent());Files.writeString(target,content,StandardCharsets.UTF_8);
    }
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("playground apps ");
        try{
            Path root=base.resolve("forbanTearny"),ganglion=base.resolve("Ganglion"),maritime=base.resolve("MaritimeAge"),chatterbox=base.resolve("Chatterbox");
            Files.createDirectories(root);
            write(root,"java/src/capabilities/KeflexBits.java","package capabilities; public class KeflexBits {}");
            write(root,"java/src/capabilities/Pcm16.java","package capabilities; public class Pcm16 {}");
            write(root,"java/src/capabilities/AudioMath.java","package capabilities; public class AudioMath {}");
            write(root,"java/src/capabilities/NativeFft.java","package capabilities; public class NativeFft {}");
            write(root,"java/src/capabilities/TextIdentity.java","package capabilities; public class TextIdentity {}");
            write(root,"java/src/capabilities/TextTokens.java","package capabilities; public class TextTokens {}");
            write(root,"java/src/capabilities/GenomeMaskBlend.java","package capabilities; public class GenomeMaskBlend {}");
            Path jdk=Path.of(System.getProperty("java.home"));
            write(root,"applications/MaritimeAge/src/MaritimeGPU.java","class MaritimeGPU {}");
            write(root,"applications/MaritimeAge/PLAYGROUND-SOURCE.txt","fixture");
            write(root,"lib/lwjgl.jar","fixture");write(root,"lib/joml.jar","fixture");write(root,"lib/jolt-jni.jar","fixture");
            write(root,"lib/lwjgl-natives-windows.jar","fixture");
            write(root,"lib/javafx/javafx.controls.jar","fixture");
            write(root,"lib/javafx/javafx.graphics.jar","fixture");
            write(root,"lib/javafx/bin/glass.dll","fixture");
            write(root,"lib/lwjgl-sources.jar","fixture");
            var m=IntegratedApplications.prepare(root,IntegratedApplications.App.MARITIME,jdk);
            var runtime=IntegratedApplications.libraries(m,false);
            check(runtime.size()==4&&runtime.stream().allMatch(p->p.startsWith(root.resolve("lib"))),"merged Maritime runtime only");
            check(IntegratedApplications.libraries(m,true).size()==3,"native jars not on compile classpath");

            write(root,"applications/Chatterbox/oxygen/src/chatterbox/OxygenMain.java","package chatterbox; class OxygenMain {}");
            write(root,"applications/Chatterbox/oxygen/jvm-src/chatterbox/Host.java","package chatterbox; class Host {}");
            write(root,"applications/Chatterbox/desktop/src/chatterbox/Main.java","package chatterbox; class Main {}");
            write(root,"applications/Chatterbox/desktop/resources/chatterbox.css","fixture");
            write(root,"applications/Chatterbox/desktop/resources/private.txt","not a UI resource");
            write(root,"applications/Chatterbox/PLAYGROUND-SOURCE.txt","fixture");
            var c=IntegratedApplications.prepare(root,IntegratedApplications.App.CHATTERBOX,jdk);
            check(c.oxygen()&&c.adopted(),"Consolidated Oxygen layout selected");
            check(IntegratedApplications.resourceFiles(c).size()==1,"only UI CSS compiled");
            var argv=IntegratedApplications.launchArgs(c,root.resolve("classes"),IntegratedApplications.libraries(c,false));
            check(argv.contains("--oxygen-client")&&argv.contains("--ide-backend=true"),"Oxygen entry point");
            String modules=argv.get(argv.indexOf("--module-path")+1);
            check(modules.contains("javafx.controls.jar")&&!modules.contains("lwjgl.jar"),"JavaFX module path isolation");
            String cp=argv.get(argv.indexOf("-classpath")+1);
            check(cp.contains("lwjgl.jar")&&!cp.contains("javafx.controls.jar")&&!cp.contains("jolt-jni.jar"),"Chatterbox classpath isolation");
            check(argv.stream().anyMatch(s->s.startsWith("-Djava.library.path=")&&s.contains(root.resolve("lib/javafx/bin").toString())),"merged native library path");
            check(IntegratedApplications.sources(m).size()==6&&IntegratedApplications.sources(m).contains(root.resolve("java/src/capabilities/KeflexBits.java"))&&IntegratedApplications.sources(m).contains(root.resolve("java/src/capabilities/GenomeMaskBlend.java")),"Maritime shares Keflex without Ganglion IPC");
            check(m.original().equals(m.sources()),"no sibling checkout required");
            check(c.original().equals(c.sources()),"no Chatterbox sibling checkout required");
            check(IntegratedApplications.sources(c).contains(root.resolve("java/src/capabilities/Pcm16.java")),"Chatterbox shares PCM source");
            check(Arrays.stream(IntegratedApplications.App.values()).map(Enum::name).collect(java.util.stream.Collectors.toSet()).equals(Set.of("MARITIME","CHATTERBOX")),"only native graphics/JavaFX apps still use child launcher");
            System.out.println("IntegratedApplicationsTest passed");
        }finally{IntegratedApplications.remove(base);}
    }
}
