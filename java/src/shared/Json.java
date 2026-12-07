package shared;

import java.util.*;

// Small strict JSON codec for the local worker, not a general object serializer.
public final class Json {
    private Json() {}
    private static final java.util.regex.Pattern NUMBER=java.util.regex.Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");
    private static final List<String> LITERALS=List.of("true","false","null");
    public static String write(Object value) {
        StringBuilder s = new StringBuilder();
        emit(s, value);
        return s.toString();
    }
    private static void emit(StringBuilder s, Object v) {
        if (v == null) s.append("null");
        else if (v instanceof String text) {
            s.append('"');
            for (int i=0; i<text.length(); i++) {
                char c=text.charAt(i);
                switch(c) {
                    case '"' -> s.append("\\\"");
                    case '\\' -> s.append("\\\\");
                    case '\n' -> s.append("\\n");
                    case '\r' -> s.append("\\r");
                    case '\t' -> s.append("\\t");
                    default -> { if(c < 32 || Character.isSurrogate(c)) s.append(String.format("\\u%04x",(int)c)); else s.append(c); }
                }
            }
            s.append('"');
        } else if (v instanceof Boolean) s.append(v);
        else if (v instanceof Number n) {
            if ((n instanceof Double || n instanceof Float) && !Double.isFinite(n.doubleValue()))
                throw new IllegalArgumentException("Non-finite JSON number");
            s.append(n);
        } else if (v instanceof Map<?,?> m) {
            s.append('{'); boolean first=true;
            for(var e:m.entrySet()) {
                if(!(e.getKey() instanceof String)) throw new IllegalArgumentException("JSON key must be text");
                if(!first)s.append(','); first=false; emit(s,e.getKey()); s.append(':'); emit(s,e.getValue());
            }
            s.append('}');
        } else if(v instanceof Iterable<?> list) {
            s.append('['); boolean first=true;
            for(Object item:list){if(!first)s.append(','); first=false; emit(s,item);}
            s.append(']');
        } else throw new IllegalArgumentException("Unsupported JSON value");
    }
    public static Object read(String text) {
        Parser p=new Parser(text); Object value=p.value(0); p.space();
        if(p.i!=text.length())throw p.bad(); return value;
    }
    private static final class Parser {
        final String s; int i;
        Parser(String s){this.s=s;}
        IllegalArgumentException bad(){return new IllegalArgumentException("Malformed JSON at "+i);}
        void space(){while(i<s.length() && " \r\n\t".indexOf(s.charAt(i))>=0)i++;}
        boolean take(char c){space(); if(i<s.length()&&s.charAt(i)==c){i++;return true;}return false;}
        void need(char c){if(!take(c))throw bad();}
        Object value(int depth){
            if(depth>64)throw bad(); space(); if(i>=s.length())throw bad();
            char c=s.charAt(i);
            if(c=='"')return string();
            if(take('{')){
                Map<String,Object> out=new LinkedHashMap<>(); if(take('}'))return out;
                do {space(); String key=string(); need(':'); if(out.containsKey(key))throw bad();out.put(key,value(depth+1));}while(take(','));
                need('}');return out;
            }
            if(take('[')){
                List<Object> out=new ArrayList<>();if(take(']'))return out;
                do{out.add(value(depth+1));}while(take(','));need(']');return out;
            }
            for(String word:LITERALS){
                if(s.startsWith(word,i)){i+=word.length();return word.equals("null")?null:word.equals("true");}
            }
            int start=i;while(i<s.length()&&"-+0123456789.eE".indexOf(s.charAt(i))>=0)i++;
            String token=s.substring(start,i);
            if(!NUMBER.matcher(token).matches())throw bad();
            try{
                if(!token.contains(".")&&!token.toLowerCase(Locale.ROOT).contains("e"))return Long.parseLong(token);
                double n=Double.parseDouble(token);if(!Double.isFinite(n))throw bad();return n;
            }catch(NumberFormatException ex){throw bad();}
        }
        String string(){
            need('"');StringBuilder out=new StringBuilder();
            while(i<s.length()){
                char c=s.charAt(i++);if(c=='"')return out.toString();
                if(c<32)throw bad();
                if(c!='\\'){out.append(c);continue;}
                if(i>=s.length())throw bad();
                char e=s.charAt(i++);
                switch(e){
                    case '"','\\','/' -> out.append(e);
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> {if(i+4>s.length())throw bad();try{out.append((char)Integer.parseInt(s.substring(i,i+4),16));}catch(NumberFormatException ex){throw bad();}i+=4;}
                    default -> throw bad();
                }
            }
            throw bad();
        }
    }
}
