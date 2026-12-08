package capabilities;
import java.nio.charset.StandardCharsets;
import java.security.*;

/** Exact UTF-8 revision identity, never normalized search text. */
public final class TextIdentity {
    private TextIdentity(){}
    public static String sha256(String text){return sha256(text.getBytes(StandardCharsets.UTF_8));}
    public static String sha256(byte[] bytes){
        try{return hex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable",e);}
    }
    public static String hex(byte[] bytes){
        char[] chars="0123456789abcdef".toCharArray(),out=new char[bytes.length*2];
        for(int i=0;i<bytes.length;i++){int v=bytes[i]&255;out[i*2]=chars[v>>>4];out[i*2+1]=chars[v&15];}
        return new String(out);
    }
    /** A passage is evidence only at its recorded revision and exact UTF-16 range. */
    public static boolean matches(String raw,String revision,int start,int end,int total,String text){
        return raw.length()==total&&start>=0&&end>=start&&end<=total&&end-start==text.length()
            &&sha256(raw).equals(revision)&&raw.regionMatches(start,text,0,text.length());
    }
}
