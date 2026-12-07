package chatterbox;

import java.util.*;
import java.util.regex.Pattern;
import static chatterbox.Json.*;

/** Exact UTF-16 range of one observed source revision. Presentation is separate. */
record EvidencePassage(String path,String revision,int start,int end,int total,String text,boolean code){
    EvidencePassage{
        Objects.requireNonNull(path);Objects.requireNonNull(revision);Objects.requireNonNull(text);
        if(path.isBlank()||!revision.matches("[0-9a-f]{64}")||start<0||end<start||end>total||end-start!=text.length())
            throw new IllegalArgumentException("Invalid evidence locator");
    }
    Map<String,Object> json(){return obj("path",path,"revision",revision,"start",start,"end",end,"total",total,"text",text,"code",code);}
    static EvidencePassage fromJson(Object value){
        var row=map(value);return new EvidencePassage(s(row,"path"),s(row,"revision"),n(row,"start",-1),
                n(row,"end",-1),n(row,"total",-1),s(row,"text"),b(row,"code"));
    }
    static EvidencePassage of(String path,String raw,String hash,int start,int end,boolean code){
        return new EvidencePassage(path,hash,start,end,raw.length(),raw.substring(start,end),code);
    }
    static EvidencePassage sample(String path,String raw,String hash,int maximum,int seed,String anchor,boolean code){
        var p=Passages.sample(raw,maximum,seed,anchor);
        return new EvidencePassage(path,hash,p.start(),p.end(),p.total(),p.text(),code);
    }
    boolean matches(String raw){return raw.length()==total&&Vault.hash(raw).equals(revision)&&raw.substring(start,end).equals(text);}
    record Range(int start,int end,boolean headingFound){}
    private static final Pattern HEADING=Pattern.compile("(?m)^ {0,3}(#{1,6})[ \\t]+([^\\r\\n]+)");
    /** Find a real heading or a bounded offset. Missing heading falls back to beginning,
        explicitly indicated by the caller; no fabricated marker is part of evidence. */
    static Range range(String raw,String heading,int offset,int maximum){
        int start=Math.min(Math.max(0,offset),raw.length()),sectionEnd=raw.length();
        boolean found=heading==null||heading.isBlank();
        if(!found){
            start=0;int level=0;
            var match=HEADING.matcher(DocumentGraph.maskFences(raw));
            while(match.find()){
                if(found&&match.group(1).length()<=level){sectionEnd=match.start();break;}
                if(!found&&MarkdownNote.slug(match.group(2).replaceFirst("\\s+#+\\s*$","")).equals(MarkdownNote.slug(heading.replace('_',' ')))){
                    found=true;start=match.start();level=match.group(1).length();
                }
            }
        }
        if(start<raw.length()&&Character.isLowSurrogate(raw.charAt(start)))start++;
        int limit=Math.max(0,maximum),end=(int)Math.min(sectionEnd,(long)start+limit);
        if(end>start&&end<raw.length()&&Character.isLowSurrogate(raw.charAt(end)))end--;
        if(end< sectionEnd&&end>start){
            int line=raw.lastIndexOf('\n',end-1);
            if(line>start+limit*3L/4)end=line;
        }
        return new Range(start,Math.max(start,end),found);
    }
    static String exactOrWhitespace(String text,String quote){
        if(text.contains(quote))return quote;
        // Collapse only whitespace, then map the match back to its original source offsets.
        var needle=normalizeWhitespace(quote);if(needle.text().isBlank())return null;
        var hay=normalizeWhitespace(text);int at=hay.text().indexOf(needle.text());
        if(at<0||hay.text().indexOf(needle.text(),at+1)>=0)return null;
        return text.substring(hay.starts().get(at),hay.ends().get(at+needle.text().length()-1));
    }
    private record Normalized(String text,List<Integer> starts,List<Integer> ends){}
    private static Normalized normalizeWhitespace(String text){
        var out=new StringBuilder();var starts=new ArrayList<Integer>();var ends=new ArrayList<Integer>();
        for(int i=0;i<text.length();){
            int cp=text.codePointAt(i),end=i+Character.charCount(cp);
            if(Character.isWhitespace(cp)||Character.isSpaceChar(cp)){
                while(end<text.length()){int next=text.codePointAt(end);if(!Character.isWhitespace(next)&&!Character.isSpaceChar(next))break;end+=Character.charCount(next);}
                out.append(' ');starts.add(i);ends.add(end);
            }else{
                for(int k=i;k<end;k++){out.append(text.charAt(k));starts.add(k);ends.add(k+1);}
            }
            i=end;
        }
        return new Normalized(out.toString(),starts,ends);
    }
}
