package capabilities;
import java.util.*;
import java.util.regex.*;
import java.text.Normalizer;

/** Keep index-specific token policies explicit; positional tokens refer to the
 * original UTF-16 text, never the accent-folded representation. */
public final class TextTokens {
    private TextTokens(){}
    public static final Pattern FOLDED_WORD=Pattern.compile("[\\p{L}\\p{N}\\p{M}]+");
    public static final Pattern POSITIONED_WORD=Pattern.compile("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)?");
    private static final Pattern MARKS=Pattern.compile("\\p{M}+");
    @FunctionalInterface public interface Sink {void token(String term,int start,int end);}
    private static void scan(String text,Pattern pattern,Sink sink){
        Matcher m=pattern.matcher(text);while(m.find())sink.token(m.group(),m.start(),m.end());
    }
    public static List<String> folded(String text){
        String normalized=MARKS.matcher(Normalizer.normalize(text.toLowerCase(Locale.ROOT),Normalizer.Form.NFD)).replaceAll("");
        List<String> out=new ArrayList<>();
        scan(normalized,FOLDED_WORD,(term,start,end)->{if(term.length()<=128)out.add(term);});
        return out;
    }
    public static void positioned(String text,Sink sink){
        scan(text,POSITIONED_WORD,(term,start,end)->sink.token(term.toLowerCase(Locale.ROOT),start,end));
    }
}
