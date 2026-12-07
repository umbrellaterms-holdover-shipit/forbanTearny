package chatterbox;
import java.util.*;

/** Selection coordinates are document-relative, independent of recycled reader cells. */
final class ReadingSelection {
    record Point(int block,int offset) implements Comparable<Point>{public int compareTo(Point p){int c=Integer.compare(block,p.block);return c==0?Integer.compare(offset,p.offset):c;}}
    record Range(int start,int end){}
    Point anchor,focus;
    void start(Point p){anchor=focus=p;}
    void extend(Point p){if(anchor!=null)focus=p;}
    void clear(){anchor=focus=null;}
    boolean selected(){return anchor!=null&&focus!=null&&!anchor.equals(focus);}
    Point first(){return anchor.compareTo(focus)<=0?anchor:focus;}
    Point last(){return anchor.compareTo(focus)<=0?focus:anchor;}
    Range range(int block,int length){if(!selected())return new Range(0,0);Point a=first(),b=last();if(block<a.block||block>b.block)return new Range(0,0);return new Range(block==a.block?Math.min(length,Math.max(0,a.offset)):0,block==b.block?Math.min(length,Math.max(0,b.offset)):length);}
    static String linkLabel(String label){if(label.toLowerCase(Locale.ROOT).endsWith(".md"))try{return MarkdownNote.displayName(label);}catch(RuntimeException ignored){}return label;}
    static String marker(MarkdownNote.Block b){return b.marker().isEmpty()?"":"  ".repeat(b.level())+b.marker()+"  ";}
    static String runText(MarkdownNote.Run r){return r.target()==null?r.text():linkLabel(r.text());}
    static String visible(MarkdownNote.Block b){var s=new StringBuilder(marker(b));for(var r:b.runs())s.append(runText(r));return s.toString();}
    String text(List<MarkdownNote.Block> blocks){if(!selected())return "";var s=new StringBuilder();for(int i=first().block;i<=last().block&&i<blocks.size();i++){if(i<0)continue;String t=visible(blocks.get(i));Range r=range(i,t.length());if(i>first().block)s.append('\n');s.append(t,r.start,r.end);}return s.toString();}
    static String linkAt(MarkdownNote.Block b,int index){int at=marker(b).length();for(var r:b.runs()){int end=at+runText(r).length();if(index>=at&&index<end)return r.target();at=end;}return null;}
    static String query(String text){return text.replaceAll("\\s+"," ").strip();}
}
