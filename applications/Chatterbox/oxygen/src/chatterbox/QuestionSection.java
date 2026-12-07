package chatterbox;

import java.io.IOException;
import java.util.regex.Pattern;

/** Locates the generated discovery's Question section without changing its sources. */
final class QuestionSection {
    private static final Pattern HEADING=Pattern.compile("(?m)^##[ \t]+Question[ \t]*\\r?$");
    private static final Pattern NEXT=Pattern.compile("(?m)^#{1,2}[ \t]+[^\\r\\n]+");
    record Range(int start,int end){}
    static Range range(String text)throws IOException{
        var head=HEADING.matcher(text);if(!head.find())throw new IOException("Discovery note must contain a ## Question section");int start=head.end();
        var next=NEXT.matcher(text);int end=next.find(start)?next.start():text.length();return new Range(start,end);
    }
    static String read(String text)throws IOException{var r=range(text);return text.substring(r.start(),r.end()).strip();}
    static String replace(String text,String question)throws IOException{var r=range(text);if(NEXT.matcher(question).find())throw new IOException("Question text cannot contain a level-one or level-two Markdown heading");return text.substring(0,r.start())+"\n\n"+question.strip()+"\n\n"+text.substring(r.end());}
}
