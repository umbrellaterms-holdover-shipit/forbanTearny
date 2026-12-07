package chatterbox;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.Map;

/** Fixed public static assets only. Every vault/API resource remains authenticated. */
final class BrowserAssets {
    private record Asset(String name,String mime){}
    private static final Map<String,Asset> ASSETS=Map.of(
        "/ui/",new Asset("index.html","text/html; charset=utf-8"),
        "/ui/style.css",new Asset("style.css","text/css; charset=utf-8"),
        "/ui/app.mjs",new Asset("app.mjs","text/javascript; charset=utf-8"),
        "/ui/oxygen.mjs",new Asset("oxygen.mjs","text/javascript; charset=utf-8"),
        "/ui/audio-placement.mjs",new Asset("audio-placement.mjs","text/javascript; charset=utf-8"),
        "/ui/offline-notes.mjs",new Asset("offline-notes.mjs","text/javascript; charset=utf-8"),
        "/ui/offline-shell.mjs",new Asset("offline-shell.mjs","text/javascript; charset=utf-8")
    );
    static boolean serve(HttpExchange x)throws IOException{
        var uri=x.getRequestURI();var asset=ASSETS.get(uri.getRawPath());
        if(asset==null||uri.getRawQuery()!=null||!x.getRequestMethod().equals("GET"))return false;
        byte[] data;
        try(var input=BrowserAssets.class.getResourceAsStream("/web/"+asset.name())){
            if(input==null)return false;
            data=input.readNBytes(1024*1024+1);if(data.length>1024*1024)throw new IOException("Static asset limit");
        }
        var h=x.getResponseHeaders();
        h.set("Content-Type",asset.mime());h.set("Cache-Control","no-store");
        h.set("X-Content-Type-Options","nosniff");h.set("X-Frame-Options","DENY");
        h.set("Referrer-Policy","no-referrer");
        h.set("Content-Security-Policy","default-src 'none'; script-src 'self'; worker-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; object-src 'none'");
        h.set("Permissions-Policy","camera=(), microphone=(), geolocation=()");
        x.sendResponseHeaders(200,data.length);x.getResponseBody().write(data);return true;
    }
}
