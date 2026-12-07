package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Remove only provenance-backed standalone link-list remnants from unchanged notes. */
final class LinkRemnants {
    private static final java.util.regex.Pattern ITEM=java.util.regex.Pattern.compile("^[-*+] [^\\r\\n]+\\r?$");
    private static final java.util.regex.Pattern LIST_HEADING=java.util.regex.Pattern.compile("(?i)^#{1,6}\\s+(?:related(?: notes| links)?|connections|links|references|see also)\\s*\\r?$");
    private static boolean linkedItem(String line){
        if(!ITEM.matcher(line).matches())return false;
        String value=line.substring(2).stripTrailing();
        return DocumentGraph.LINK.matcher(value).matches();
    }
    private static boolean listContext(String[] lines,int i){
        // No nested children or paragraph continuations.
        if(i+1<lines.length&&(lines[i+1].startsWith(" ")||lines[i+1].startsWith("\t")))return false;
        if(i>0&&linkedItem(lines[i-1])||i+1<lines.length&&linkedItem(lines[i+1]))return true;
        for(int k=i-1;k>=Math.max(0,i-32);k--){
            String line=lines[k];if(line.isBlank()||linkedItem(line))continue;
            return LIST_HEADING.matcher(line).matches();
        }
        return false;
    }
    static List<Object> capture(AntRemodel.Context context,AntRemodel.Plan plan){
        if(!Set.of("cut","nest").contains(plan.action()))return List.of();
        var records=new ArrayList<Object>();
        for(var entry:plan.before().entrySet()){
            String path=entry.getKey(),before=entry.getValue(),after=plan.after().get(path);
            if(before==null||after==null||before.equals(after))continue;
            String[] old=before.split("\n",-1),next=after.split("\n",-1);
            String masked=DocumentGraph.maskFences(before);
            for(var link:context.links()){
                if(!link.from().equals(path)||link.start()<0||link.end()>before.length()||link.end()<=link.start())continue;
                if(!masked.substring(link.start(),link.end()).equals(link.raw()))continue;
                int line=0,start=0;for(int k=0;k<link.start();k++)if(before.charAt(k)=='\n'){line++;start=k+1;}
                if(line>=old.length||line>=next.length||!linkedItem(old[line])||!listContext(old,line))continue;
                if(link.start()!=start+2||!old[line].substring(2).stripTrailing().equals(link.raw()))continue;
                String label=AntRemodel.plain(AntRemodel.readable(context,link));
                if(label.isBlank()||label.contains("\n")||label.contains("\r"))continue;
                String expected=old[line].substring(0,2)+label+old[line].substring(2+link.raw().length());
                if(!next[line].equals(expected))continue;
                records.add(obj("path",path,"line",line,"text",expected,"hash",Vault.hash(after)));
                if(records.size()>=128)return List.copyOf(records);
            }
        }
        return List.copyOf(records);
    }
    record Candidate(String path,String before,String after,int removed){}
    static Candidate candidate(String path,String current,List<Object> records){
        String hash=Vault.hash(current);String[] lines=current.split("\n",-1);var remove=new TreeSet<Integer>();
        for(Object raw:records){var r=map(raw);int line=n(r,"line",-1);
            if(s(r,"path").equals(path)&&s(r,"hash").equals(hash)&&line>=0&&line<lines.length&&lines[line].equals(s(r,"text"))&&ITEM.matcher(lines[line]).matches()&&!linkedItem(lines[line]))remove.add(line);
        }
        if(remove.isEmpty())return null;
        var retained=new ArrayList<String>();for(int i=0;i<lines.length;i++)if(!remove.contains(i))retained.add(lines[i]);
        return new Candidate(path,current,String.join("\n",retained),remove.size());
    }
    static String cleanOne(Vault vault)throws IOException{
        Path directory=vault.meta.resolve("ant-remodel");if(!Files.isDirectory(directory))return "No recorded link remnants";
        List<Path> files;try(var stream=Files.list(directory)){files=stream.filter(p->p.getFileName().toString().endsWith(".json")).sorted(Comparator.reverseOrder()).limit(128).toList();}
        for(Path file:files){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cleanup stopped");
            var record=Json.read(file);if(!s(record,"state").equals("applied")||!Set.of("cut","nest").contains(s(record,"action"))||!(record.get("remnants") instanceof List<?>))continue;
            List<Object> remnants=list(record.get("remnants"));var paths=new TreeSet<String>();for(Object raw:remnants)paths.add(s(map(raw),"path"));
            synchronized(vault){
                for(String path:paths){
                    if(!Files.isRegularFile(vault.path(path)))continue;
                    var c=candidate(path,vault.read(path),remnants);if(c==null)continue;
                    var before=Map.of(path,c.before());var after=Map.of(path,c.after());
                    var context=new AntRemodel.Context(before,List.of(),obj("task","cleanup"));
                    var plan=new AntRemodel.Plan("cleanup","Remove "+c.removed()+" provenance-backed obsolete link-list items",path,"","",before,after);
                    var result=AntRemodel.apply(vault,context,plan,0);
                    return "Removed "+c.removed()+" obsolete list items from "+path+" · journal "+result.journal();
                }
            }
        }
        return "No unchanged provenance-backed link-list remnants found";
    }
}
