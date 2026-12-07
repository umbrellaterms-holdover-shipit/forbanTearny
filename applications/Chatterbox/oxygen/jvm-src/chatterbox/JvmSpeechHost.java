package chatterbox;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/** Existing Windows/process and Java Sound implementation, chosen explicitly by the JVM host. */
final class JvmSpeechHost implements SpeechHost {
    public boolean available(){return true;}
    public void validate(Map<String,Object> profile)throws IOException{Speech.validate(profile);}
    public void render(Map<String,Object> profile,String text,Path output)throws Exception{Speech.render(profile,text,output);}
}
