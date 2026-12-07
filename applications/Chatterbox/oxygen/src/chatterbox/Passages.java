package chatterbox;

/** Select bounded passages without changing the authoritative Markdown document. */
final class Passages {
    record Sample(String text,int start,int end,int total) {}
    static Sample sample(String text,int limit,int seed,String anchor){
        int len=text.length(),width=Math.max(1,limit);if(len<=width)return new Sample(text,0,len,len);
        int found=anchor==null||anchor.isBlank()?-1:text.indexOf(anchor);
        int start=found>=0?Math.max(0,Math.min(len-width,found-width/3)):Math.floorMod(seed,len-width+1);
        // Prefer nearby line boundaries without sacrificing much of the passage.
        if(start>0){int newline=text.indexOf('\n',start);if(newline>=0&&newline-start<Math.min(200,width/8)&&newline+1+width<=len)start=newline+1;}
        if(start>0&&Character.isLowSurrogate(text.charAt(start)))start++;
        int end=Math.min(len,start+width);if(end<len&&Character.isLowSurrogate(text.charAt(end)))end--;
        return new Sample(text.substring(start,end),start,end,len);
    }
}
