package chatterbox;

import java.io.IOException;
import java.net.URI;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Explicit host capabilities. Disabled hosts permit local note lookup but never fetch or decode. */
final class WikipediaHost {
    static final int MAX_ARTICLE_BYTES=4_000_000,MAX_IMAGE_BYTES=1_500_000;
    interface Transport {byte[] get(URI uri,int limit)throws Exception;}
    interface Markup {WikipediaMarkup.Result convert(String html)throws IOException;String plain(String html);}
    interface ImageValidator {String extension(byte[] bytes)throws IOException;}
    private final Transport transport;
    private final Markup markup;
    private final ImageValidator images;
    private final BooleanSupplier metered;
    private WikipediaHost(Transport transport,Markup markup,ImageValidator images,BooleanSupplier metered){
        this.transport=transport;this.markup=markup;this.images=images;this.metered=Objects.requireNonNull(metered);
    }
    static WikipediaHost of(Transport transport,Markup markup,ImageValidator images,BooleanSupplier metered){
        return new WikipediaHost(Objects.requireNonNull(transport),Objects.requireNonNull(markup),images,metered);
    }
    static WikipediaHost offline(){return new WikipediaHost(null,null,null,()->true);}
    boolean available(){return transport!=null&&markup!=null;}
    boolean imagesAvailable(){return available()&&images!=null;}
    boolean metered(){return metered.getAsBoolean();}
    static boolean uploadUri(URI uri){
        return uri!=null&&"https".equals(uri.getScheme())&&"upload.wikimedia.org".equals(uri.getHost())&&uri.getPort()==-1&&uri.getRawUserInfo()==null&&uri.getRawPath()!=null&&uri.getRawPath().startsWith("/wikipedia/commons/");
    }
    static boolean allowed(URI uri){
        if(uri==null||!"https".equals(uri.getScheme())||uri.getRawUserInfo()!=null||uri.getPort()!=-1)return false;
        String host=uri.getHost();
        return uploadUri(uri)||("en.wikipedia.org".equals(host)||"commons.wikimedia.org".equals(host))&&"/w/api.php".equals(uri.getPath());
    }
    byte[] get(URI uri,int limit)throws Exception{
        if(!available())throw new IOException("Wikipedia network unavailable in this host mode");
        if(!allowed(uri))throw new IOException("Disallowed network destination");
        int ceiling=uploadUri(uri)?MAX_IMAGE_BYTES:MAX_ARTICLE_BYTES;
        if(limit<1||limit>ceiling)throw new IOException("Invalid Wikimedia response limit");
        if(uploadUri(uri)&&!imagesAvailable())throw new IOException("Wikipedia image support unavailable");
        byte[] bytes=transport.get(uri,limit);
        if(bytes==null||bytes.length>limit)throw new IOException("Invalid or oversized Wikimedia response");
        return bytes;
    }
    WikipediaMarkup.Result convert(String html)throws IOException{
        if(!available())throw new IOException("Wikipedia HTML conversion unavailable");
        return markup.convert(html);
    }
    String plain(String html){return available()?markup.plain(html):"";}
    String imageExtension(byte[] bytes)throws IOException{
        if(!imagesAvailable()||bytes==null||bytes.length>MAX_IMAGE_BYTES)return "";
        String ext=images.extension(bytes);
        return "png".equals(ext)||"jpg".equals(ext)?ext:"";
    }
}
