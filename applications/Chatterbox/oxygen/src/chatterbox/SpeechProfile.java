package chatterbox;

import java.nio.file.Path;
import java.util.Map;
import static chatterbox.Json.*;

/** Legacy profile identity is independent of the synthesis implementation. */
final class SpeechProfile {
    private SpeechProfile(){}
    static String engine(Map<String,Object> c){if(b(c,"mock"))return "mock";String mode=s(c,"tts_engine",!s(c,"piper_exe").isBlank()?"piper":!s(c,"sherpa_exe").isBlank()?"kokoro":!s(c,"sapi_voice").isBlank()?"sapi":BundledPiper.MODE);return mode.equals(BundledPiper.MODE)?"piper":mode;}
    static Path model(Map<String,Object> c,String engine){if(engine.equals("piper")&&BundledPiper.selected(c))return BundledPiper.model();String name=engine.equals("piper")?s(c,"piper_model","en_US-lessac-medium.onnx"):s(c,"kokoro_model","kokoro-v1.0.int8.onnx");return Path.of(s(c,"models_dir")).resolve(name).toAbsolutePath().normalize();}
    static String piperExecutable(Map<String,Object> c){return BundledPiper.selected(c)?BundledPiper.executable().toString():s(c,"piper_exe");}
    static int piperSpeaker(Map<String,Object> c){return BundledPiper.selected(c)?0:n(c,"piper_speaker",0);}
    static String fingerprint(Map<String,Object> c){String type=engine(c);return PortableHost.sha256(switch(type){case "mock"->"mock";case "sapi"->"sapi|"+s(c,"sapi_voice");case "piper"->"piper|"+piperExecutable(c)+"|"+model(c,type)+"|"+piperSpeaker(c);case "kokoro"->"kokoro|"+s(c,"sherpa_exe")+"|"+model(c,type)+"|"+s(c,"kokoro_bundle")+"|"+n(c,"speaker_id",0);default->type;});}
    static String description(Map<String,Object> c){return switch(engine(c)){case "mock"->"Test fixture";case "sapi"->"Windows SAPI · "+s(c,"sapi_voice","Default voice");case "piper"->BundledPiper.selected(c)?"Built-in Piper · LJ Speech":"Piper · "+model(c,"piper").getFileName()+" · speaker "+piperSpeaker(c);case "kokoro"->"Kokoro · "+model(c,"kokoro").getFileName()+" · speaker "+n(c,"speaker_id",0);default->"Unknown speech engine";};}
}
