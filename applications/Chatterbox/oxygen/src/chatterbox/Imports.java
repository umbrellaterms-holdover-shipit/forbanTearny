package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import static chatterbox.Json.*;

/** Imports never replace existing notes. ChatGPT ZIPs are read in place, not extracted. */
final class Imports {
    record Result(int added, int skipped, int conflicts, int omitted) {
        public String toString() { return added+" added · "+skipped+" already present · "+conflicts+" conflicts kept · "+omitted+" omitted"; }
    }
    private static final class Count { int added, skipped, conflicts, omitted; Result result(){return new Result(added,skipped,conflicts,omitted);} }
    private static final Pattern CONVERSATIONS=Pattern.compile("(?:^|/)conversations(?:[-_]\\d+)?\\.json$",Pattern.CASE_INSENSITIVE);
    static String safeName(String name) {
        String x=name.replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*]","_").strip().replaceAll("[. ]+$", "");
        if(x.isBlank()||x.startsWith("."))x="Imported";
        if(x.matches("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?$"))x="_"+x;
        if(x.length()>80)x=x.substring(0,80).strip().replaceAll("[. ]+$", "");
        return x;
    }
    private static Path checkedPath(Path root,Path relative)throws IOException {
        if(relative.isAbsolute()||relative.getNameCount()==0)throw new IOException("Invalid import path");
        Path dest=root.resolve(relative).normalize();if(!dest.startsWith(root)||dest.equals(root))throw new IOException("Import path outside vault");
        for(Path p=dest;!p.equals(root);p=p.getParent())if(Files.isSymbolicLink(p)||(Files.exists(p)&&!p.toRealPath().startsWith(root)))throw new IOException("Linked import path: "+p);
        return dest;
    }
    /** User-selected paths are relative to the vault. Empty means merge into its root. */
    static Path destination(Vault target,String value)throws IOException {
        if(value.isBlank())return Path.of("");
        Path relative;
        try{relative=Path.of(value.strip());}catch(InvalidPathException ex){throw new IOException("Invalid destination",ex);}
        if(relative.isAbsolute())throw new IOException("Choose a path inside the vault");
        for(Path part:relative)if(part.toString().startsWith("."))throw new IOException("Hidden or parent folders are not import destinations");
        Path dest=checkedPath(target.root,relative);
        for(Path p=dest;!p.equals(target.root);p=p.getParent())
            if(Files.exists(p)&&!Files.isDirectory(p))throw new IOException("Destination is not a folder: "+p);
        return relative.normalize();
    }
    static String defaultVaultDestination(Path folder)throws IOException {
        Path source=folder.toRealPath();
        String name=safeName(source.getFileName()==null?"Vault":source.getFileName().toString());
        return "Imported/"+name+"-"+Vault.hash(source.toString()).substring(0,10);
    }
    static Result copyVault(Vault target,Path folder)throws IOException {
        return copyVault(target,folder,defaultVaultDestination(folder));
    }
    static Result copyVault(Vault target,Path folder,String destination)throws IOException {
        Path source=folder.toRealPath();if(!Files.isDirectory(source))throw new IOException("Choose a vault folder");
        if(source.startsWith(target.root)||target.root.startsWith(source))throw new IOException("Source and destination vaults must be separate folders");
        Path prefix=destination(target,destination); Count count=new Count();
        synchronized(target){try{Files.walkFileTree(source,new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes a){if(!p.equals(source)&&p.getFileName().toString().startsWith(".")){count.omitted++;return FileVisitResult.SKIP_SUBTREE;}return FileVisitResult.CONTINUE;}
            @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a)throws IOException {
                if(!a.isRegularFile()||p.getFileName().toString().startsWith(".")){count.omitted++;return FileVisitResult.CONTINUE;}
                Path dest=checkedPath(target.root,prefix.resolve(source.relativize(p)));
                if(Files.exists(dest)){if(Files.isRegularFile(dest)&&PortableFiles.mismatch(p,dest)==-1)count.skipped++;else count.conflicts++;return FileVisitResult.CONTINUE;}
                for(Path parent=dest.getParent();!parent.equals(target.root);parent=parent.getParent())if(Files.exists(parent)&&!Files.isDirectory(parent)){count.conflicts++;return FileVisitResult.CONTINUE;}
                Files.createDirectories(dest.getParent());Path temp=Files.createTempFile(dest.getParent(),".import-",".tmp");
                try{Files.copy(p,temp,StandardCopyOption.REPLACE_EXISTING);force(temp);try{Files.move(temp,dest);count.added++;}catch(FileAlreadyExistsException ex){count.conflicts++;}}finally{Files.deleteIfExists(temp);}return FileVisitResult.CONTINUE;
            }
        });}finally{target.reindex();}}
        return count.result();
    }
    private static void force(Path path)throws IOException{
        try(var channel=java.nio.channels.FileChannel.open(path,StandardOpenOption.WRITE)){channel.force(true);}
    }
    static Result chatGpt(Vault target,Path input)throws IOException {
        return chatGpt(target,input,"Conversations/ChatGPT");
    }
    static Result chatGpt(Vault target,Path input,String destination)throws IOException {
        Path prefix=destination(target,destination);
        Count count=new Count();synchronized(target){try{
            if(input.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")){
                try(ZipFile zip=new ZipFile(input.toFile())){var files=zip.stream().filter(e->!e.isDirectory()&&CONVERSATIONS.matcher(e.getName()).find()).sorted(Comparator.comparing(e->e.getName())).toList();
                    if(files.isEmpty())throw new IOException("No conversations.json or numbered conversation JSON files in ZIP");
                    for(var entry:files)try(var reader=new BufferedReader(new InputStreamReader(zip.getInputStream(entry),StandardCharsets.UTF_8))){readConversations(reader,c->saveConversation(target,c,count,prefix));}
                }
            }else try(var reader=Files.newBufferedReader(input,StandardCharsets.UTF_8)){readConversations(reader,c->saveConversation(target,c,count,prefix));}
        }finally{target.reindex();}}return count.result();
    }
    @FunctionalInterface interface Conversation {void accept(Map<String,Object> c)throws IOException;}
    static void readConversations(Reader r,Conversation consumer)throws IOException{ChatExport.readConversations(r,consumer::accept);}
    private static void saveConversation(Vault target,Map<String,Object> c,Count count,Path prefix)throws IOException {
        var rendered=ChatExport.render(c);if(rendered==null){count.omitted++;return;}
        String title=rendered.title(),id=rendered.id();count.omitted+=rendered.omitted();
        String suffix="--"+Vault.hash(id)+".md";Path dir=prefix.toString().isEmpty()?target.root:checkedPath(target.root,prefix);Files.createDirectories(dir);
        try(var paths=Files.newDirectoryStream(dir,"*"+suffix)){if(paths.iterator().hasNext()){count.skipped++;return;}}
        Path dest=checkedPath(target.root,prefix.resolve(safeName(title)+suffix));
        String out=rendered.text();
        // A new destination is committed without replacing any prior import or user edit.
        Path tmp=Files.createTempFile(dir,".chat-import-",".tmp");try{PortableFiles.writeString(tmp,out,StandardCharsets.UTF_8);force(tmp);try{Files.move(tmp,dest);count.added++;}catch(FileAlreadyExistsException ex){count.conflicts++;}}finally{Files.deleteIfExists(tmp);}
    }
}
