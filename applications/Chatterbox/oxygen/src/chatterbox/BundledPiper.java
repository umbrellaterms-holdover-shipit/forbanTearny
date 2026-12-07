package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.util.Map;
import static chatterbox.Json.*;

/** Packaged read-only assets, independent of the writable vault and current directory. */
final class BundledPiper {
    static final String MODE="bundled_piper",VOICE="en_US-ljspeech-medium.onnx";
    static Path root(){return Path.of(System.getProperty("chatterbox.assets","."),"Lib","piper").toAbsolutePath().normalize();}
    static Path executable(){return root().resolve("piper.exe");}
    static Path model(){return root().resolve(VOICE);}
    static boolean selected(Map<String,Object> config){return MODE.equals(s(config,"tts_engine",!s(config,"piper_exe").isBlank()?"piper":!s(config,"sherpa_exe").isBlank()?"kokoro":!s(config,"sapi_voice").isBlank()?"sapi":MODE));}
    static boolean available(){return Files.isRegularFile(executable())&&Files.isRegularFile(model())&&Files.isRegularFile(Path.of(model()+".json"))&&Files.isDirectory(root().resolve("espeak-ng-data"));}
    static void validate()throws IOException{
        if(!available())throw new IOException("Built-in Piper voice is incomplete. A distribution must contain the full runtime, voice model and configuration in Lib/piper. For a source checkout, see PIPER-BUNDLE.md or choose an external voice in Advanced.");
    }
}
