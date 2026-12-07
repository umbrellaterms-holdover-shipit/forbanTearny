package capabilities;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Small native-text editing protocol. All ranges address the same input snapshot. */
final class AntNativeEdit {
    private AntNativeEdit(){}
    private static final Pattern HEADER=Pattern.compile("@@ REPLACE ([1-9][0-9]{0,8}) ([1-9][0-9]{0,8}) @@");
    private static final String END="@@ END @@";
    record Hunk(int start,int end,String body){}
    static List<String> lines(String source){
        if(source.isEmpty())return List.of();
        var result=new ArrayList<>(Arrays.asList(source.split("(?<=\\n)",-1)));
        if(result.get(result.size()-1).isEmpty())result.remove(result.size()-1);
        return result;
    }
    static String numbered(String source){
        StringBuilder out=new StringBuilder();
        int line=1;
        for(String text:lines(source)){
            out.append(line++).append(" | ").append(text);
            if(!text.endsWith("\n"))out.append('\n');
        }
        out.append(line).append(" | [EOF; insertion permitted here]\n");
        return out.toString();
    }
    static String apply(String original,String reply){
        String normalized=reply.replace("\r\n","\n");
        if(normalized.strip().equals("NO_CHANGE"))return original;
        String[] rows=normalized.split("\n",-1);
        List<String> old=lines(original);
        List<Hunk> hunks=new ArrayList<>();
        int i=0,previousEnd=1,previousStart=0;
        String newline=original.contains("\r\n")?"\r\n":"\n";
        while(i<rows.length){
            if(rows[i].isBlank()){i++;continue;}
            var matcher=HEADER.matcher(rows[i++]);
            if(!matcher.matches())throw new IllegalArgumentException("Existing file: expected @@ REPLACE start end @@, not a complete file");
            int start=Integer.parseInt(matcher.group(1)),end=Integer.parseInt(matcher.group(2));
            if(start>end||end>old.size()+1||start<previousEnd||start==previousStart)
                throw new IllegalArgumentException("Edit ranges must be in bounds, ascending and nonoverlapping; use original line numbers");
            if(old.size()>20&&start==1&&end==old.size()+1)
                throw new IllegalArgumentException("Do not regenerate the existing file; replace only changed sections");
            StringBuilder body=new StringBuilder();
            while(i<rows.length&&!rows[i].equals(END)){
                if(HEADER.matcher(rows[i]).matches())throw new IllegalArgumentException("Missing @@ END @@ before next edit");
                body.append(rows[i++]).append(newline);
            }
            if(i==rows.length)throw new IllegalArgumentException("Incomplete edit: missing @@ END @@");
            i++;
            hunks.add(new Hunk(start,end,body.toString()));
            if(hunks.size()>64)throw new IllegalArgumentException("Too many edit ranges");
            previousStart=start;previousEnd=end;
        }
        if(hunks.isEmpty())throw new IllegalArgumentException("No edit ranges supplied");
        StringBuilder result=new StringBuilder();
        int cursor=1;
        for(Hunk h:hunks){
            for(;cursor<h.start();cursor++)result.append(old.get(cursor-1));
            if(h.start()==old.size()+1&&h.start()==h.end()&&result.length()>0&&result.charAt(result.length()-1)!='\n'&&!h.body().isEmpty())
                result.append(newline);
            result.append(h.body());
            cursor=h.end();
        }
        for(;cursor<=old.size();cursor++)result.append(old.get(cursor-1));
        if(result.toString().getBytes(StandardCharsets.UTF_8).length>AntWorkspace.MAX_FILE)
            throw new IllegalArgumentException("Edited file exceeds source size limit");
        return result.toString();
    }
}
