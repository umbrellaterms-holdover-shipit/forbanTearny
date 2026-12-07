package chatterbox;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Map;

/** Host boundary for provider calls. Preparation validates locally and MUST NOT perform I/O. */
interface ProviderTransport {
    record TextResponse(int statusCode,String body){}
    record StreamResponse(int statusCode,InputStream body){}
    interface Prepared {
        TextResponse text()throws IOException,InterruptedException;
        /** Caller owns the stream and must close it, including on non-2xx responses. */
        StreamResponse stream()throws IOException,InterruptedException;
    }
    /** A null body denotes GET; otherwise POST with UTF-8 content. No implicit retry. */
    Prepared prepare(URI endpoint,Duration timeout,Map<String,String> headers,String body)throws IOException;
    /** Release resources after the gateway drains; stateless hosts need no cleanup. */
    default void shutdownNow(){}
    /** Static host capability, not a network probe or proof of connectivity. */
    default boolean available(){return true;}
    static ProviderTransport disabled(){
        return new ProviderTransport(){
            @Override public boolean available(){return false;}
            @Override public Prepared prepare(URI endpoint,Duration timeout,Map<String,String> headers,String body)throws IOException{
                throw new IOException("Provider network unavailable in this host mode");
            }
        };
    }
}
