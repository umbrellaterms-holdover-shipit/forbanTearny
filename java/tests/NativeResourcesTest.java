import capabilities.NativeResources;
import java.nio.file.*;
import java.util.*;

public final class NativeResourcesTest{
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("native-resources-");
        try{
            Path config=root.resolve("config.toml");
            Files.writeString(config,"[paths]\nmodels = 'my models #1' # comment\nassets = \"custom assets\"\n[llm]\nkey_file = 'private.key'\n");
            var paths=NativeResources.resolve(root,Map.of("FORBANTEARNY_MODELS","override"));
            check(paths.get("models").equals(root.resolve("override")),"environment precedence");
            check(paths.get("assets").equals(root.resolve("custom assets")),"basic string");
            check(NativeResources.readPaths(config).get("models").equals("my models #1"),"literal hash");
            check(paths.get("ipc").equals(root.resolve("apex-ignore/runtime/ipc")),"default");
            Path dir=root.resolve("override");Files.createDirectories(dir);
            Files.write(dir.resolve("voices-v1.0.bin"),new byte[]{1});Files.write(dir.resolve("kokoro-v1.0.onnx"),new byte[]{1});
            var row=NativeResources.models(dir).stream().filter(m->m.get("engine").equals("kokoro")&&m.get("model").equals("fp32")).findFirst().orElseThrow();
            check(row.get("available").equals("Yes"),"model presence");
            check(NativeResources.models(dir).stream().anyMatch(m->m.get("available").equals("Not checked")),"package status honest");
        }finally{try(var paths=Files.walk(root)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("Native resources test passed");
    }
}
