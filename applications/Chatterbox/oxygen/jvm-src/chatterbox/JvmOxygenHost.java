package chatterbox;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.Map;
import java.time.Duration;

/** JVM composition root; creates no network clients until a runtime explicitly opens. */
final class JvmOxygenHost {
    private JvmOxygenHost(){}
    static Engine engine(Vault vault,Map<String,Object> config)throws IOException{
        return engine(vault,config,URI.create("https://openrouter.ai/api/v1/chat/completions"));
    }
    static Engine engine(Vault vault,Map<String,Object> config,URI endpoint)throws IOException{
        return engine(vault,config,endpoint,Credentials.local(),Path.of(".model-catalog.json"));
    }
    static Engine engine(Vault vault,Map<String,Object> config,URI endpoint,Credentials credentials,Path catalog)throws IOException{
        return new Engine(vault,config,endpoint,credentials,catalog,create());
    }
    static OxygenRuntime open(OxygenConfig config)throws IOException{
        return OxygenRuntime.open(config,create());
    }
    static OxygenHost create(){
        return new OxygenHost(
            ()->new JvmProviderTransport(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()),
            new JvmSpeechHost(),Thread.ofVirtual().name("oxygen-activity-",0).factory(),
            JvmWikipediaHost::create);
    }
}
