package chatterbox;

import java.util.*;

/** Map an indexed raw-source occurrence to a rendered Markdown block and highlight. */
final class SearchFocus {
    record Target(int block,int start,int end){}
    static String compact(String s){var out=new StringBuilder(s.length());for(int i=0;i<s.length();i++){char c=s.charAt(i);if(!Character.isWhitespace(c))out.append(c);}return out.toString();}
    static int compactOffset(String s,int offset){int n=0;for(int i=0;i<Math.min(s.length(),Math.max(0,offset));i++)if(!Character.isWhitespace(s.charAt(i)))n++;return n;}
    static int nearest(String text,String needle,int preferred){if(needle.isEmpty())return -1;int best=-1;for(int at=text.indexOf(needle);at>=0;at=text.indexOf(needle,at+1)){if(best<0||Math.abs((long)at-preferred)<Math.abs((long)best-preferred))best=at;}return best;}
    static Target locate(String raw,List<MarkdownNote.Block> blocks,int offset,String match,String excerpt){
        if(blocks.isEmpty())return null;
        int at=Math.max(0,Math.min(offset,raw.length()));
        // If the file was edited since indexing, use the recorded surrounding excerpt when possible.
        String context=excerpt.replaceFirst("^…","").replaceFirst("…$","");
        if(!match.isEmpty()&&!raw.regionMatches(true,at,match,0,match.length())){
            int within=context.toLowerCase(Locale.ROOT).indexOf(match.toLowerCase(Locale.ROOT));
            int found=nearest(raw,context,Math.max(0,at-Math.max(0,within)));
            if(found>=0&&within>=0)at=found+within;
            else {int token=nearest(raw.toLowerCase(Locale.ROOT),match.toLowerCase(Locale.ROOT),at);if(token>=0)at=token;}
        }
        String compact=compact(raw);int position=compactOffset(raw,at),cursor=0,best=0,bestStart=0,bestLength=1;long distance=Long.MAX_VALUE;
        for(int i=0;i<blocks.size();i++){
            String part=compact(blocks.get(i).text());if(part.isEmpty())continue;
            int start=compact.indexOf(part,cursor);if(start<0)continue;int end=start+part.length();cursor=end;
            long d=position<start?start-position:position>=end?position-end+1:0;
            if(d<distance){best=i;bestStart=start;bestLength=part.length();distance=d;if(d==0)break;}
        }
        String visible=ReadingSelection.visible(blocks.get(best));String needle=match.replaceAll("\\s+"," ");
        int preferred=(int)Math.round((double)Math.max(0,position-bestStart)/bestLength*visible.length());
        int hit=nearest(visible.toLowerCase(Locale.ROOT),needle.toLowerCase(Locale.ROOT),preferred);
        if(hit>=0)return new Target(best,hit,Math.min(visible.length(),hit+needle.length()));
        // Markdown syntax or hidden URL may prevent a literal match; still show the passage.
        return new Target(best,0,visible.length());
    }
}
