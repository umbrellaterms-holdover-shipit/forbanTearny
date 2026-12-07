package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.zip.*;
import static chatterbox.Json.*;

/** Bounded, explicit client-side staging. No extraction or server filesystem paths. */
final class RemoteImportBatch {
    static final int MAX_FILES=1000,MAX_ENTRIES=20000,MAX_BYTES=32*1024*1024;
    record Entry(String path,String text,int bytes){
        OxygenClient.Command command(){return OxygenClient.Command.create("PUT","/v1/note",obj("path",path,"revision","missing","text",text));}
        @Override public String toString(){String title=text.lines().findFirst().orElse("");if(title.length()>100)title=title.substring(0,100)+"…";return (path.contains("ChatGPT-")?title+"\n":"")+path+" · "+bytes+" bytes";}
    }
    record Plan(List<Entry> entries,List<String> omitted,int bytes){
        Plan{entries=List.copyOf(entries);omitted=List.copyOf(omitted);}
    }
    private final String prefix;
    private final ArrayList<Entry> entries=new ArrayList<>();
    private final ArrayList<String> omitted=new ArrayList<>();
    private final Set<String> destinations=new HashSet<>();
    private int bytes,seen;
    private RemoteImportBatch(String prefix){
        this.prefix=prefix.isBlank()?"":prefix.strip()+"/";
        if(!safe(this.prefix+"probe.md"))throw new IllegalArgumentException("Invalid destination prefix");
        RemoteNote.create(this.prefix+"probe.md");
    }
    private void visit()throws IOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Import planning canceled");
        if(++seen>MAX_ENTRIES)throw new IOException("Archive has too many entries; select a smaller source");
    }
    private void omit(String name,String why){String safe=name.replaceAll("[\\p{Cntrl}]"," ");if(safe.length()>1024)safe=safe.substring(0,1024)+"…";omitted.add(safe+" · "+why);}
    private static boolean safe(String name){
        return !name.isBlank()&&!name.startsWith("/")&&!name.contains("\\")&&
            Arrays.stream(name.split("/",-1)).noneMatch(part->part.isBlank()||part.startsWith(".")||part.endsWith(".")||part.endsWith(" ")||
                part.codePoints().anyMatch(Character::isISOControl)||part.matches(".*[<>:\"|?*].*")||
                part.matches("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?$"));
    }
    private void add(String name,InputStream in)throws IOException{
        String dest=prefix+name;
        if(!safe(dest)||!dest.toLowerCase(Locale.ROOT).endsWith(".md")||dest.length()>1024){omit(name,"unsupported or unsafe path");return;}
        try{RemoteNote.create(dest);}catch(IllegalArgumentException ex){omit(name,"managed or invalid path");return;}
        byte[] raw=in.readNBytes(RemoteImport.MAX_BYTES+1);
        if(raw.length>RemoteImport.MAX_BYTES){omit(name,"over 1 MB");return;}
        String text;
        try{text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString();}
        catch(CharacterCodingException ex){omit(name,"invalid UTF-8");return;}
        if(stringify(obj("path",dest,"revision","missing","text",text)).getBytes(StandardCharsets.UTF_8).length>2*1024*1024){omit(name,"encoded request too large");return;}
        if(!destinations.add(dest.toLowerCase(Locale.ROOT))){omit(name,"duplicate destination");return;}
        if(entries.size()>=MAX_FILES||bytes+raw.length>MAX_BYTES)throw new IOException("Batch exceeds 1000 notes or 32 MiB; select a smaller source");
        entries.add(new Entry(dest,text,raw.length));bytes+=raw.length;
    }
    private Plan finish(){entries.sort(Comparator.comparing(Entry::path));return new Plan(entries,omitted,bytes);}
    static Plan folder(Path source,String prefix)throws IOException{
        if(Files.isSymbolicLink(source)||!Files.isDirectory(source,LinkOption.NOFOLLOW_LINKS))throw new IOException("Select a regular folder");
        Path root=source.toRealPath();var batch=new RemoteImportBatch(prefix);
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes attrs)throws IOException{
                batch.visit();if(!p.equals(root)&&p.getFileName().toString().startsWith(".")){batch.omit(root.relativize(p).toString(),"hidden folder");return FileVisitResult.SKIP_SUBTREE;}
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path p,BasicFileAttributes attrs)throws IOException{
                batch.visit();String name=root.relativize(p).toString().replace(File.separatorChar,'/');
                if(!attrs.isRegularFile()||!safe(name)||!name.toLowerCase(Locale.ROOT).endsWith(".md")){batch.omit(name,"not eligible Markdown");return FileVisitResult.CONTINUE;}
                try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){batch.add(name,in);}return FileVisitResult.CONTINUE;
            }
        });return batch.finish();
    }
    static Plan zip(Path source,String prefix)throws IOException{
        if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(source))throw new IOException("Select a regular ZIP");
        var batch=new RemoteImportBatch(prefix);
        try(var zip=new ZipFile(source.toFile())){
            if(zip.size()>MAX_ENTRIES)throw new IOException("ZIP has too many entries");
            var iterator=zip.entries();
            while(iterator.hasMoreElements()){
                batch.visit();var entry=iterator.nextElement();String name=entry.getName();if(entry.isDirectory())continue;
                if(!safe(name)||!name.toLowerCase(Locale.ROOT).endsWith(".md")){batch.omit(name,"not eligible Markdown");continue;}
                if(entry.getSize()>RemoteImport.MAX_BYTES){batch.omit(name,"over 1 MB");continue;}
                try(var in=zip.getInputStream(entry)){batch.add(name,in);}
            }
        }return batch.finish();
    }
    record ExportPlan(Plan plan,int examined,int next,boolean more){}
    private static final java.util.regex.Pattern CONVERSATIONS=java.util.regex.Pattern.compile("(?:^|/)conversations(?:[-_]\\d+)?\\.json$",java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final class WindowDone extends IOException{}
    /** Stable path by conversation ID, not mutable title. Render long conversations as ordered linked parts. */
    static ExportPlan chatExport(Path source,String prefix,int offset,int limit)throws IOException{
        if(offset<0||limit<1||limit>1000||Files.isSymbolicLink(source)||!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid export or range");
        var batch=new RemoteImportBatch(prefix);int[] examined={0},selected={0};var identities=new HashSet<String>();
        ChatExport.Conversation consume=c->{
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Export conversion canceled");
            if(examined[0]<offset){examined[0]++;return;}
            if(selected[0]>=limit)throw new WindowDone();
            examined[0]++;selected[0]++;var doc=ChatExport.render(c);
            if(doc==null){batch.omit("Conversation "+examined[0],"no visible text");return;}
            String identity=ChatExport.hash(doc.id());
            if(!identities.add(identity)){batch.omit("Conversation "+examined[0],"duplicate ID in this window");return;}
            if(doc.omitted()>0)batch.omit("Conversation "+examined[0],doc.omitted()+" non-text content parts omitted");
            String full=doc.text();var parts=new ArrayList<String>();
            // Split without dropping source characters, preferring line boundaries.
            for(int at=0;at<full.length();){
                int end=Math.min(full.length(),at+64000);
                if(end<full.length()){int line=full.lastIndexOf('\n',end-1);if(line>at+32000)end=line+1;if(Character.isHighSurrogate(full.charAt(end-1)))end--;}
                parts.add(full.substring(at,end));at=end;
            }
            String folder="ChatGPT-"+identity+"/"+ChatExport.hash(full);
            for(int i=0;i<parts.size();i++){
                String name=String.format(Locale.ROOT,"%s/part-%04d.md",folder,i+1);
                StringBuilder body=new StringBuilder();
                if(parts.size()>1){
                    body.append("# ").append(doc.title()).append(" · part ").append(i+1).append(" of ").append(parts.size()).append("\n\n");
                    if(i>0)body.append("[Previous](part-").append(String.format(Locale.ROOT,"%04d",i)).append(".md) ");
                    if(i+1<parts.size())body.append("[Next](part-").append(String.format(Locale.ROOT,"%04d",i+2)).append(".md)");
                    body.append("\n\n");
                }
                body.append(parts.get(i));
                int before=batch.entries.size();batch.add(name,new ByteArrayInputStream(body.toString().getBytes(StandardCharsets.UTF_8)));
                if(batch.entries.size()==before)throw new IOException("Cannot stage a complete conversation part; choose a different destination");
            }
        };
        boolean more=false;
        try{
            if(source.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")){
                try(var zip=new ZipFile(source.toFile())){
                    if(zip.size()>MAX_ENTRIES)throw new IOException("ZIP has too many entries");
                    var files=zip.stream().filter(e->!e.isDirectory()&&CONVERSATIONS.matcher(e.getName()).find()).sorted(Comparator.comparing(ZipEntry::getName)).toList();
                    if(files.isEmpty())throw new IOException("No conversation JSON files in export ZIP");
                    for(var entry:files)try(var reader=new BufferedReader(new InputStreamReader(zip.getInputStream(entry),StandardCharsets.UTF_8.newDecoder()))){ChatExport.readConversations(reader,16*1024*1024,consume);}
                }
            }else try(var reader=Files.newBufferedReader(source,StandardCharsets.UTF_8)){ChatExport.readConversations(reader,16*1024*1024,consume);}
        }catch(WindowDone stop){more=true;}
        return new ExportPlan(batch.finish(),selected[0],examined[0],more);
    }
    /** Sequential partial commits, with exact receipt replay after ambiguous failure. */
    static final class Upload {
        private final List<Entry> entries;
        private int index,added,conflicts;
        private OxygenClient.Command pending;
        Upload(List<Entry> entries){this.entries=List.copyOf(entries);}
        int index(){return index;}int added(){return added;}int conflicts(){return conflicts;}int size(){return entries.size();}
        boolean done(){return index==entries.size();}boolean unresolved(){return pending!=null;}
        String current(){return done()?"":entries.get(index).path();}
        void step(OxygenClient client)throws IOException,InterruptedException{
            if(done())return;var entry=entries.get(index);if(pending==null)pending=entry.command();
            try{
                var receipt=client.send(pending);
                if(!entry.path().equals(s(receipt,"path"))||!RemoteNote.hash(entry.text()).equals(s(receipt,"revision")))throw new IOException("Import receipt mismatch");
                added++;
            }catch(OxygenClient.Failure ex){
                if(ex.status==409&&ex.code.equals("revision_conflict"))conflicts++;
                else throw ex;
            }
            index++;pending=null;
        }
    }
}
