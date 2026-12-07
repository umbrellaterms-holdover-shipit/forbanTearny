package chatterbox;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;

/** JVM implementation of article parsing, bounded HTTP and raster validation. */
final class JvmWikipediaHost {
    private JvmWikipediaHost(){}
    static WikipediaHost create(){return create(new HttpTransport(),NetworkCost::metered);}
    static WikipediaHost create(WikipediaHost.Transport transport,BooleanSupplier metered){
        return WikipediaHost.of(transport,new WikipediaHost.Markup(){
            public WikipediaMarkup.Result convert(String html)throws IOException{return WikipediaMarkdown.convert(html);}
            public String plain(String html){return WikipediaMarkdown.plain(html);}
        },JvmWikipediaHost::imageExtension,metered);
    }
    static String imageExtension(byte[] bytes)throws IOException{
        try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
            if(input==null)return "";var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())return "";
            var reader=readers.next();
            try{
                reader.setInput(input,true,true);String format=reader.getFormatName().toLowerCase(Locale.ROOT);
                if(!Set.of("png","jpeg","jpg").contains(format))return "";
                int w=reader.getWidth(0),h=reader.getHeight(0);
                if(w<=0||h<=0||w>1600||h>1600||(long)w*h>1_600_000)return "";
                return format.equals("png")?"png":"jpg";
            }finally{reader.dispose();}
        }
    }
    static final class HttpTransport implements WikipediaHost.Transport {
        private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(12)).followRedirects(HttpClient.Redirect.NEVER).build();
        @Override public byte[] get(URI uri,int limit)throws Exception{
            if(!WikipediaHost.allowed(uri))throw new IOException("Disallowed network destination");
            var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(25)).header("User-Agent","Chatterbox/0.1 (https://github.com/umbrellaterms-holdover-shipit/Chatterbox)").GET().build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
            try(InputStream in=response.body()){
                if(response.statusCode()!=200)throw new IOException("Wikimedia HTTP "+response.statusCode());
                if(response.headers().firstValueAsLong("Content-Length").orElse(0)>limit)throw new IOException("Response too large");
                // Closing the stream bounds the body-read deadline even after headers arrive.
                var finished=new AtomicBoolean();
                Thread watchdog=Thread.startVirtualThread(()->{try{Thread.sleep(25_000);if(!finished.get())in.close();}catch(Exception ignored){}});
                try{byte[] bytes=in.readNBytes(limit+1);if(bytes.length>limit)throw new IOException("Response too large");return bytes;}
                finally{finished.set(true);watchdog.interrupt();}
            }
        }
    }

}
