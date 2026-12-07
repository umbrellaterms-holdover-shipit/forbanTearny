package chatterbox;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/** Local synthesis capability; profile identity and cached playback do not require a synthesizer. */
interface SpeechHost {
    boolean available();
    default String engine(Map<String,Object> profile){return SpeechProfile.engine(profile);}
    default String fingerprint(Map<String,Object> profile){return SpeechProfile.fingerprint(profile);}
    default String description(Map<String,Object> profile){return SpeechProfile.description(profile);}
    void validate(Map<String,Object> profile)throws IOException;
    void render(Map<String,Object> profile,String text,Path output)throws Exception;
    static SpeechHost cachedOnly(){
        return new SpeechHost(){
            public boolean available(){return false;}
            public void validate(Map<String,Object> profile)throws IOException{throw new IOException("Local speech synthesis unavailable");}
            public void render(Map<String,Object> profile,String text,Path output)throws IOException{
                throw new IOException("Local speech synthesis unavailable");
            }
        };
    }
}
