package chatterbox;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;
import static chatterbox.Json.*;

/** Strict first-source allowlist. No arbitrary URLs are fetched by the native browser. */
final class WikipediaLinks {
    static final String HOST="en.wikipedia.org", DIRECTORY="Wikipedia";
    record Article(String title,String anchor){}
    static Article article(String raw){
        try{
            URI uri=URI.create(raw);
            if(!"https".equalsIgnoreCase(uri.getScheme())||!HOST.equalsIgnoreCase(uri.getHost())||uri.getRawUserInfo()!=null||uri.getPort()!=-1||uri.getRawQuery()!=null)return null;
            String path=uri.getRawPath();if(path==null||!path.startsWith("/wiki/"))return null;
            String title=normalize(decode(path.substring(6)));
            if(title.isBlank()||title.length()>240||title.contains(":")||title.codePoints().anyMatch(Character::isISOControl))return null;
            return new Article(title,uri.getRawFragment()==null?"":decode(uri.getRawFragment()));
        }catch(RuntimeException ex){return null;}
    }
    static String decode(String value){return URLDecoder.decode(value.replace("+","%2B"),StandardCharsets.UTF_8);}
    static String normalize(String title){
        String t=Normalizer.normalize(title.replace('_',' ').strip().replaceAll("\\s+"," "),Normalizer.Form.NFC);
        if(t.isEmpty())return t;int first=t.codePointAt(0);return new String(Character.toChars(Character.toUpperCase(first)))+t.substring(Character.charCount(first));
    }
    static String encode(String text){return URLEncoder.encode(text,StandardCharsets.UTF_8).replace("+","%20").replace("(","%28").replace(")","%29");}
    static String url(String title){return "https://"+HOST+"/wiki/"+encode(normalize(title).replace(' ','_'));}
    static String path(String title){
        String canonical=normalize(title);String slug=canonical.replaceAll("[^\\p{L}\\p{N} _-]","_").strip();
        if(slug.length()>55){int end=55;if(Character.isHighSurrogate(slug.charAt(end-1)))end--;slug=slug.substring(0,end);}
        if(slug.isBlank())slug="Article";
        return DIRECTORY+"/"+slug+"--"+PortableHost.sha256(canonical).substring(0,24)+".md";
    }
    static Path aliasesFile(Path root){return root.resolve(".chatterbox/wikipedia-aliases.json");}
    static Map<String,String> aliases(Path root){
        var out=new HashMap<String,String>();
        try{for(var e:Json.read(aliasesFile(root)).entrySet())if(e.getValue() instanceof String path&&safePath(path))out.put(e.getKey(),path);}catch(Exception ignored){}
        return out;
    }
    static boolean safePath(String path){return path.startsWith(DIRECTORY+"/")&&path.endsWith(".md")&&path.indexOf('/',DIRECTORY.length()+1)<0&&!path.contains("\\")&&!path.contains("..");}
    static String resolve(Article article,Collection<String> known,Map<String,String> aliases){
        String path=aliases.getOrDefault(article.title(),path(article.title()));
        return safePath(path)&&known.contains(path)?path:null;
    }
    /** Link from article HTML: allow internal article URLs, safe external web links and local headings. */
    static String href(String raw){
        if(raw==null||raw.isBlank())return "";
        try{
            if(raw.startsWith("#"))return "#"+encode(decode(raw.substring(1)));
            URI uri=URI.create("https://"+HOST+"/wiki/").resolve(raw);
            if(!Set.of("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null)return "";
            String value=uri.toASCIIString().replace("(","%28").replace(")","%29");
            Article a=article(value);return a==null?value:url(a.title())+(a.anchor().isBlank()?"":"#"+encode(a.anchor()));
        }catch(RuntimeException ex){return "";}
    }
}
