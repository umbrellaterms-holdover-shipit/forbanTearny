package chatterbox;

import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.*;
import javax.swing.text.html.parser.ParserDelegator;
import java.io.*;
import java.util.*;
import java.util.regex.*;

/** Convert permitted article HTML into inert Markdown; never execute scripts or load remote HTML. */
final class WikipediaMarkdown {
    static final int MAX_TEXT=1_200_000,MAX_IMAGES=4;
    static WikipediaMarkup.Result convert(String html)throws IOException{
        var parser=new Converter();new ParserDelegator().parse(new StringReader(articleHtml(html)),parser,true);
        parser.finishLink();return new WikipediaMarkup.Result(parser.out.toString().strip(),List.copyOf(parser.pictures));
    }
    // Swing's legacy HTML parser does not reliably recognize modern MediaWiki
    // style/script/template elements. Strip those before handing it any HTML.
    private static final Pattern RAW=Pattern.compile("(?is)<(style|script|template|noscript)\\b(?:\"[^\"]*\"|'[^']*'|[^'\">])*>.*?(?:</\\1\\s*>|\\z)");
    private static final Pattern TAG=Pattern.compile("(?s)<!--.*?(?:-->|\\z)|<![^>]*>|</?([A-Za-z][A-Za-z0-9:-]*)\\b(?:\"[^\"]*\"|'[^']*'|[^'\">])*>");
    private static final Pattern ATTRIBUTE=Pattern.compile("(?i)\\b(class|id|role|aria-hidden)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Set<String> VOID=Set.of("area","base","br","col","embed","hr","img","input","link","meta","param","source","track","wbr");
    private static final Set<String> CHROME=Set.of("infobox","toc","toclimit","mw-editsection","mw-editsection-like","mw-editsection-bracket","navbox","vertical-navbox","sidebar","metadata","shortdescription","noprint","mw-hidden-catlinks","catlinks","mw-jump-link","mw-indicators","sistersitebox","authority-control","mw-empty-elt","mw-collapsible-toggle","mw-cite-backlink","reference-backlink","mw-toc-heading");
    private static boolean chrome(String tag,String token){
        if(Set.of("head","nav","aside","footer","form","button","iframe","svg","math","audio","video").contains(tag))return true;
        var attr=ATTRIBUTE.matcher(token);
        while(attr.find()){
            String key=attr.group(1).toLowerCase(Locale.ROOT),value=Objects.toString(attr.group(2),Objects.toString(attr.group(3),Objects.toString(attr.group(4),""))).toLowerCase(Locale.ROOT);
            if(key.equals("aria-hidden")&&value.equals("true")||key.equals("role")&&value.equals("navigation"))return true;
            if(key.equals("id")&&Set.of("toc","catlinks","mw-navigation").contains(value))return true;
            if(key.equals("class"))for(String c:value.split("\\s+"))if(CHROME.contains(c)||c.startsWith("toclimit-"))return true;
        }
        return false;
    }
    static String articleHtml(String html){
        String raw=RAW.matcher(html).replaceAll("");
        var tokens=TAG.matcher(raw);var output=new StringBuilder(raw.length());
        var suppressed=new ArrayDeque<String>();int last=0;
        while(tokens.find()){
            if(suppressed.isEmpty())output.append(raw,last,tokens.start());
            String token=tokens.group(),name=tokens.group(1);last=tokens.end();
            if(name==null)continue;
            name=name.toLowerCase(Locale.ROOT);boolean end=token.startsWith("</"),single=VOID.contains(name)||token.endsWith("/>");
            if(!suppressed.isEmpty()){
                if(end){if(suppressed.contains(name)){while(!suppressed.removeLast().equals(name)){} }}
                else if(!single)suppressed.addLast(name);
                continue;
            }
            if(!end&&chrome(name,token)){if(!single)suppressed.addLast(name);continue;}
            output.append(token);
        }
        if(suppressed.isEmpty())output.append(raw,last,raw.length());
        return output.toString();
    }
    static String plain(String html){
        if(html==null)return "";
        var result=new StringBuilder();
        try{new ParserDelegator().parse(new StringReader(articleHtml(html)),new HTMLEditorKit.ParserCallback(){@Override public void handleText(char[] data,int pos){result.append(data).append(' ');}},true);}
        catch(IOException ignored){}
        return result.toString().strip().replaceAll("\\s+"," ");
    }
    static String escape(String text){return WikipediaMarkup.escape(text);}
    private static final class Converter extends HTMLEditorKit.ParserCallback {
        final StringBuilder out=new StringBuilder(),link=new StringBuilder();
        final List<WikipediaMarkup.Picture> pictures=new ArrayList<>();
        String target="",rawHref="";int suppressed=0;
        boolean inLink;
        private void emit(String value){if(out.length()+value.length()<=MAX_TEXT)out.append(value);}
        private void newline(){finishLink();int n=out.length();if(n>0&&!(n>=2&&out.charAt(n-1)=='\n'&&out.charAt(n-2)=='\n'))emit(out.charAt(n-1)=='\n'?"\n":"\n\n");}
        private boolean ignore(HTML.Tag tag){return tag==HTML.Tag.SCRIPT||tag==HTML.Tag.STYLE||tag==HTML.Tag.HEAD;}
        private String attr(MutableAttributeSet a,HTML.Attribute key){return Objects.toString(a.getAttribute(key),"");}
        @Override public void handleStartTag(HTML.Tag tag,MutableAttributeSet attrs,int pos){
            if(ignore(tag)){suppressed++;return;}if(suppressed>0)return;
            if(tag==HTML.Tag.A){finishLink();rawHref=attr(attrs,HTML.Attribute.HREF);target=rawHref.startsWith("#cite_note")||rawHref.startsWith("#cite_ref")?"":WikipediaLinks.href(rawHref);inLink=true;return;}
            if(tag==HTML.Tag.P||tag==HTML.Tag.DIV||tag==HTML.Tag.BLOCKQUOTE||tag==HTML.Tag.TABLE||tag==HTML.Tag.TR) newline();
            if(tag==HTML.Tag.LI){newline();emit("- ");}
            if(tag==HTML.Tag.TD||tag==HTML.Tag.TH){if(out.length()>0&&out.charAt(out.length()-1)!='\n')emit(" · ");}
            int level=heading(tag);if(level>0){newline();emit("#".repeat(level)+" ");}
        }
        @Override public void handleEndTag(HTML.Tag tag,int pos){
            if(ignore(tag)){suppressed=Math.max(0,suppressed-1);return;}if(suppressed>0)return;
            if(tag==HTML.Tag.A)finishLink();
            if(tag==HTML.Tag.P||tag==HTML.Tag.LI||tag==HTML.Tag.DIV||tag==HTML.Tag.TR||heading(tag)>0)newline();
        }
        @Override public void handleSimpleTag(HTML.Tag tag,MutableAttributeSet attrs,int pos){
            if(suppressed>0)return;
            if(tag==HTML.Tag.BR){emit("\n");return;}
            if(tag!=HTML.Tag.IMG||pictures.size()>=MAX_IMAGES)return;
            String file=rawHref;
            if(!file.contains("/wiki/File:")&&!file.contains("/wiki/File%3A"))return;
            try{
                file=WikipediaLinks.decode(file.substring(file.indexOf("/wiki/")+6).split("[?#]",2)[0]);
                if(!file.startsWith("File:")||file.length()>255)return;
                String alt=attr(attrs,HTML.Attribute.ALT).strip();if(alt.isBlank())alt=file.substring(5).replace('_',' ');
                if(alt.length()>200)alt=alt.substring(0,200);
                finishLink();newline();int i=pictures.size();pictures.add(new WikipediaMarkup.Picture(file,alt));emit("<!-- cb-image:"+i+" -->");newline();
            }catch(RuntimeException ignored){}
        }
        @Override public void handleText(char[] data,int pos){if(suppressed>0)return;String text=escape(new String(data).replaceAll("\\s+"," "));if(inLink){if(link.length()<4000)link.append(text);}else emit(text);}
        void finishLink(){
            if(!inLink)return;String label=link.toString();if(!label.isBlank())emit(target.isBlank()?label:"["+label+"]("+target+")");
            link.setLength(0);target="";rawHref="";inLink=false;
        }
        private int heading(HTML.Tag tag){if(tag==HTML.Tag.H1||tag==HTML.Tag.H2)return 2;if(tag==HTML.Tag.H3)return 3;if(tag==HTML.Tag.H4)return 4;if(tag==HTML.Tag.H5)return 5;if(tag==HTML.Tag.H6)return 6;return 0;}
    }
}
