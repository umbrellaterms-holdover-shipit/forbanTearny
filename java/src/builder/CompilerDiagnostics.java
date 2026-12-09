package builder;

import java.util.*;
import java.util.regex.*;

/** Parse javac -XDrawDiagnostics records, leaving the original log available. */
public final class CompilerDiagnostics {
    private CompilerDiagnostics(){}
    public record Entry(String file,int line,int column,String code,String detail) {
        public String toString(){return file+":"+line+":"+column+"  "+code+(detail.isBlank()?"":"  "+detail);}
    }
    private static final Pattern LINE=Pattern.compile("^(.+\\.java):(\\d+):(\\d+): (compiler\\.[^: ]+)(?:: ?(.*))?$");
    public static List<Entry> parse(String log){
        ArrayList<Entry> out=new ArrayList<>();
        for(String line:log.split("\\R")){
            Matcher m=LINE.matcher(line);
            if(m.matches())try{
                out.add(new Entry(m.group(1),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)),m.group(4),Objects.toString(m.group(5),"")));
            }catch(NumberFormatException ignored){}
            if(out.size()>=1000)break;
        }
        return List.copyOf(out);
    }
}
