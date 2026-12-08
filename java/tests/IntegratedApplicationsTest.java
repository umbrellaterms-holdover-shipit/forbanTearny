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
            String original="public class Ganglion { public static void main(String[] a) { System.out.println(capabilities.BodyIpc.value()); } }";
            write(root,"java/src/capabilities/NativeFileChannel.java","package capabilities; public class NativeFileChannel { public static String value(){return \"fixture\";} }");
            write(root,"java/src/capabilities/BodyIpc.java","package capabilities; public class BodyIpc { public static String value(){return NativeFileChannel.value();} }");
            write(root,"java/src/capabilities/KeflexBits.java","package capabilities; public class KeflexBits {}");
            write(root,"java/src/capabilities/NeuralKernels.java","package capabilities; public class NeuralKernels {}");
            write(root,"java/src/capabilities/GraphTraversal.java","package capabilities; public class GraphTraversal {}");
            write(root,"java/src/capabilities/NeuralWeights.java","package capabilities; public class NeuralWeights {}");
            write(root,"java/src/capabilities/Pcm16.java","package capabilities; public class Pcm16 {}");
            write(root,"java/src/capabilities/AudioMath.java","package capabilities; public class AudioMath {}");
            write(root,"java/src/capabilities/NativeFft.java","package capabilities; public class NativeFft {}");
            write(root,"java/src/capabilities/TextIdentity.java","package capabilities; public class TextIdentity {}");
            write(root,"java/src/capabilities/TextTokens.java","package capabilities; public class TextTokens {}");
            write(root,"java/src/capabilities/GenomeMaskBlend.java","package capabilities; public class GenomeMaskBlend {}");
            write(root,"applications/Ganglion/src/Ganglion.java",original);
            write(root,"applications/Ganglion/PLAYGROUND-SOURCE.txt","fixture");
            write(ganglion,"src/Ganglion.java",original);
            write(ganglion,"src/ignored.txt","private fixture");
            write(ganglion,"private.key","private fixture");
            Path jdk=Path.of(System.getProperty("java.home"));
            var layout=IntegratedApplications.prepare(root,IntegratedApplications.App.GANGLION,jdk);
            check(layout.adopted(),"must use committed consolidated source");
            check(layout.sources().equals(root.resolve("applications/Ganglion").toRealPath()),"source destination");
            check(layout.libraries().equals(root.resolve("lib")),"merged libraries");
            check(Files.readString(layout.sources().resolve("src/Ganglion.java")).equals(original),"actual source preserved");
            check(!Files.exists(layout.sources().resolve("private.key"))&&!Files.exists(layout.sources().resolve("src/ignored.txt")),"non-source excluded");
            write(ganglion,"src/Ganglion.java","changed original");
            check(Files.readString(layout.sources().resolve("src/Ganglion.java")).equals(original),"original changes do not overwrite adopted code");
            var first=IntegratedApplications.open(layout);
            check(first.rebuilt()&&first.process().waitFor(10,TimeUnit.SECONDS)&&first.process().exitValue()==0,"first local compilation and execution");
            check(Files.readString(first.log()).contains("fixture"),"real main executed");
            var next=IntegratedApplications.open(IntegratedApplications.prepare(root,IntegratedApplications.App.GANGLION,jdk));
            check(!next.rebuilt()&&next.process().waitFor(10,TimeUnit.SECONDS)&&next.process().exitValue()==0,"cached build");
            check(IntegratedApplications.sources(layout).contains(root.resolve("java/src/capabilities/BodyIpc.java")),"canonical IPC is an actual compiler input");
            write(root,"java/src/capabilities/Unrelated.java","not a valid Java class");
            var unchanged=IntegratedApplications.open(layout);
            check(!unchanged.rebuilt()&&unchanged.process().waitFor(10,TimeUnit.SECONDS)&&unchanged.process().exitValue()==0,"unrelated source must not enter build or invalidate cache");
            write(root,"java/src/capabilities/NativeFileChannel.java","package capabilities; public class NativeFileChannel { public static String value(){return \"changed shared source\";} }");
            var changed=IntegratedApplications.open(layout);
            check(changed.rebuilt()&&changed.process().waitFor(10,TimeUnit.SECONDS)&&changed.process().exitValue()==0,"shared source invalidates dependent build");
            check(Files.readString(changed.log()).contains("changed shared source"),"child JVM uses canonical implementation");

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
            write(root,"applications/Overtone/src/Overtone.java","public class Overtone { public static void main(String[] args){System.out.println(\"overtone fixture\");} }");
            write(root,"applications/Overtone/PLAYGROUND-SOURCE.txt","fixture");
            write(root,"java/src/capabilities/MaterialShelf.java","package capabilities; public class MaterialShelf {}");
            write(root,"java/src/capabilities/MaterialAudio.java","package capabilities; public class MaterialAudio {}");
            for(String name:List.of("UsageTelemetry","RepositoryRoot","ErrorDetails","Json","TelemetryRevision"))
                write(root,"java/src/shared/"+name+".java","package shared; public class "+name+" {}");
            var o=IntegratedApplications.prepare(root,IntegratedApplications.App.OVERTONE,jdk);
            check(o.original().equals(root.toRealPath()),"Overtone child working directory supports shared telemetry");
            check(IntegratedApplications.libraries(o,false).isEmpty()&&IntegratedApplications.libraries(o,true).isEmpty(),"Overtone must not load merged jars");
            check(IntegratedApplications.sources(o).size()==8&&IntegratedApplications.sources(o).contains(root.resolve("java/src/capabilities/MaterialAudio.java"))&&IntegratedApplications.sources(o).contains(root.resolve("java/src/capabilities/MaterialShelf.java")),"Overtone source, canonical telemetry and material exchange");
            var audio=IntegratedApplications.open(o);
            check(audio.rebuilt()&&audio.process().waitFor(10,TimeUnit.SECONDS)&&audio.process().exitValue()==0,"Overtone isolated fixture launch");
            check(Files.readString(audio.log()).contains("overtone fixture"),"Overtone main selected");
            var audioCached=IntegratedApplications.open(o);
            check(!audioCached.rebuilt()&&audioCached.process().waitFor(10,TimeUnit.SECONDS)&&audioCached.process().exitValue()==0,"Overtone cached compilation");
            System.out.println("IntegratedApplicationsTest passed");
        }finally{IntegratedApplications.remove(base);}
    }
}
