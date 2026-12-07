package chatterbox;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;

final class Json {
    static Map<String,Object> obj(Object... pairs) { var m=new LinkedHashMap<String,Object>(); for(int i=0;i<pairs.length;i+=2)m.put((String)pairs[i],pairs[i+1]); return m; }
    @SuppressWarnings("unchecked") static Map<String,Object> map(Object x) { if(!(x instanceof Map))throw new IllegalArgumentException("Expected JSON object"); return (Map<String,Object>)x; }
    @SuppressWarnings("unchecked") static List<Object> list(Object x) { if(!(x instanceof List))throw new IllegalArgumentException("Expected JSON array"); return (List<Object>)x; }
    static List<Object> arr(Object... x){return new ArrayList<>(Arrays.asList(x));}
    static String s(Map<String,Object> m,String k){return s(m,k,"");}
    static String s(Map<String,Object> m,String k,String d){return m.get(k) instanceof String x?x:d;}
    static int n(Map<String,Object> m,String k,int d){return m.get(k) instanceof Number x?x.intValue():d;}
    static boolean b(Map<String,Object> m,String k){return Boolean.TRUE.equals(m.get(k));}
    static String quote(String s){var b=new StringBuilder("\""); for(char c:s.toCharArray()){switch(c){case '\\'->b.append("\\\\");case '"'->b.append("\\\"");case '\n'->b.append("\\n");case '\r'->b.append("\\r");case '\t'->b.append("\\t");default->{if(c<32)b.append(String.format("\\u%04x",(int)c));else b.append(c);}}}return b.append('"').toString();}
    static String stringify(Object o){if(o==null)return "null";if(o instanceof String s)return quote(s);if(o instanceof Number||o instanceof Boolean)return o.toString();if(o instanceof Map<?,?> m){var j=new StringJoiner(",","{","}");m.forEach((k,v)->j.add(quote(k.toString())+":"+stringify(v)));return j.toString();}if(o instanceof Iterable<?> l){var j=new StringJoiner(",","[","]");for(Object v:l)j.add(stringify(v));return j.toString();}throw new IllegalArgumentException("Not JSON: "+o);}
    static Object parse(String s){var p=new Parser(s);Object o=p.value();p.ws();if(p.i!=s.length())throw p.err();return o;}
    static Map<String,Object> read(Path p)throws IOException{return map(parse(PortableFiles.readString(p)));}
    static void write(Path p,Object o)throws IOException{atomic(p,stringify(o));}
    static void atomic(Path p,String s)throws IOException{Path a=p.toAbsolutePath();Files.createDirectories(a.getParent());Path t=Files.createTempFile(a.getParent(),".cb-",".tmp");try{PortableFiles.writeString(t,s,StandardCharsets.UTF_8);try(var f=FileChannel.open(t,StandardOpenOption.WRITE)){f.force(true);}Files.move(t,a,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(t);}}
    static Map<String,Object> copy(Map<String,Object> m){return map(parse(stringify(m)));}
    private static final class Parser {final String s;int i;Parser(String s){this.s=s;}void ws(){while(i<s.length()&&Character.isWhitespace(s.charAt(i)))i++;}RuntimeException err(){return new IllegalArgumentException("Invalid JSON at "+i);}boolean take(char c){ws();if(i<s.length()&&s.charAt(i)==c){i++;return true;}return false;}void need(char c){if(!take(c))throw err();}Object value(){ws();if(i>=s.length())throw err();char c=s.charAt(i);if(c=='"')return string();if(c=='{'){i++;var m=obj();if(take('}'))return m;do{String k=string();need(':');m.put(k,value());}while(take(','));need('}');return m;}if(c=='['){i++;var a=arr();if(take(']'))return a;do{a.add(value());}while(take(','));need(']');return a;}for(String t:List.of("true","false","null"))if(s.startsWith(t,i)){i+=t.length();return t.equals("null")?null:t.equals("true");}int start=i;while(i<s.length()&&"-+0123456789.eE".indexOf(s.charAt(i))>=0)i++;if(i==start)throw err();String n=s.substring(start,i);try{if(n.contains(".")||n.contains("e")||n.contains("E"))return Double.parseDouble(n);return Long.parseLong(n);}catch(NumberFormatException e){throw err();}}String string(){need('"');var b=new StringBuilder();while(i<s.length()){char c=s.charAt(i++);if(c=='"')return b.toString();if(c=='\\'){if(i>=s.length())throw err();c=s.charAt(i++);switch(c){case '"','\\','/'->b.append(c);case 'n'->b.append('\n');case 'r'->b.append('\r');case 't'->b.append('\t');case 'b'->b.append('\b');case 'f'->b.append('\f');case 'u'->{if(i+4>s.length())throw err();b.append((char)Integer.parseInt(s.substring(i,i+4),16));i+=4;}default->throw err();}}else{if(c<32)throw err();b.append(c);}}throw err();}}
}
