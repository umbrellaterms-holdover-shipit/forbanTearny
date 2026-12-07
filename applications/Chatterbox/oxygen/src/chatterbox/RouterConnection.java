package chatterbox;
import java.net.URI;
import java.time.Duration;
import java.io.IOException;
import java.util.Map;
import static chatterbox.Json.*;

final class RouterConnection {
    static final URI ENDPOINT=URI.create("https://openrouter.ai/api/v1/key");
    record Result(int status,boolean valid,String message){}
    static Result check(ProviderTransport http,String key,URI endpoint)throws IOException,InterruptedException{
        if(key.isBlank())return new Result(0,false,"No API key saved.");
        if(!http.available())throw new IOException("Provider unavailable in offline host mode");
        var response=http.prepare(endpoint,Duration.ofSeconds(20),Map.of("Authorization","Bearer "+key),null).text();int code=response.statusCode();
        if(code==200){var body=map(parse(response.body()));if(!(body.get("data") instanceof Map<?,?>))return new Result(code,false,"Unexpected OpenRouter verification response.");var data=map(body.get("data"));String limit=data.get("limit_remaining") instanceof Number x?String.format(java.util.Locale.ROOT," · Key limit remaining $%.4f",x.doubleValue()):"";return new Result(code,true,"API key verified (HTTP 200)"+limit+". Model availability is checked on actual requests.");}
        String message=switch(code){case 401->"API key rejected (HTTP 401). Check the key.";case 403->"Access denied (HTTP 403).";case 429->"Rate limited (HTTP 429).";default->"Connection check failed (HTTP "+code+").";};return new Result(code,false,message);
    }
}
