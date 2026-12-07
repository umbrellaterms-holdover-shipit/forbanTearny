package chatterbox;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** JVM host adapter. HttpClient construction and response handlers stay outside the core. */
final class JvmProviderTransport implements ProviderTransport {
    private final HttpClient http;
    JvmProviderTransport(HttpClient http){this.http=Objects.requireNonNull(http);}
    @Override public void shutdownNow(){http.shutdownNow();}
    @Override public Prepared prepare(URI endpoint,Duration timeout,Map<String,String> headers,String body){
        var builder=HttpRequest.newBuilder(endpoint).timeout(timeout);
        headers.forEach(builder::header);
        var request=(body==null?builder.GET():builder.POST(HttpRequest.BodyPublishers.ofString(body,StandardCharsets.UTF_8))).build();
        return new Prepared(){
            private final AtomicBoolean dispatched=new AtomicBoolean();
            private void claim()throws IOException{
                if(!dispatched.compareAndSet(false,true))throw new IOException("Prepared provider request already dispatched");
            }
            @Override public TextResponse text()throws IOException,InterruptedException{
                claim();
                var response=http.send(request,HttpResponse.BodyHandlers.ofString());
                return new TextResponse(response.statusCode(),response.body());
            }
            @Override public StreamResponse stream()throws IOException,InterruptedException{
                claim();
                var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
                return new StreamResponse(response.statusCode(),response.body());
            }
        };
    }
}
