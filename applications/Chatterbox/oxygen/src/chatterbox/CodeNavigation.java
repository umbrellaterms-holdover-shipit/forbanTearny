package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Explicit read-only code-folder capability. Inventory is frozen at authorization. */
final class CodeNavigation {
    static final int MAX_SCAN_FILES=128,MAX_SCAN_BYTES=8*1024*1024;
    record Search(List<EvidencePassage> passages,int nextOffset,int total){}
    private final Path root;
    private final List<String> paths;
    private final Set<String> allowed;
    CodeNavigation(Path root,List<String> paths){
        this.root=root;this.paths=List.copyOf(paths);this.allowed=Set.copyOf(paths);
    }
    static CodeNavigation authorize(Path requested)throws IOException{
        Path root=requested.toRealPath();
        if(!Files.isDirectory(root))throw new IOException("Choose a code directory");
        return new CodeNavigation(root,InvestigationPlan.codeFiles(root));
    }
    Path root(){return root;}
    List<String> paths(){return paths;}
    private void checkRoot()throws IOException{
        if(!root.isAbsolute()||!root.toRealPath().equals(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Authorized code root unavailable or redirected");
    }
    String read(String path)throws IOException{
        checkRoot();
        if(!allowed.contains(path))throw new IOException("Code path outside authorized inventory");
        return InvestigationPlan.codeRead(root,path);
    }
    ArchiveNavigation.Read passage(String path,String heading,int offset,int limit)throws IOException{
        String raw=read(path);var range=EvidencePassage.range(raw,heading,offset,limit);
        return new ArchiveNavigation.Read(EvidencePassage.of(path,raw,Vault.hash(raw),range.start(),range.end(),true),range.headingFound());
    }
    /** Literal content search across bounded pages of the original inventory. */
    Search search(String query,int offset,int limit,int width)throws IOException{
        checkRoot();
        var pattern=Pattern.compile(query,Pattern.LITERAL|Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
        var result=new ArrayList<EvidencePassage>();int i=Math.min(offset,paths.size()),scanned=0,bytes=0;
        while(i<paths.size()&&scanned<MAX_SCAN_FILES&&bytes<MAX_SCAN_BYTES&&result.size()<limit){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Code search interrupted");
            String path=paths.get(i++);scanned++;
            String raw;
            try{raw=read(path);}catch(IOException unavailable){continue;}
            bytes+=raw.length()*2;
            var match=pattern.matcher(raw);
            if(!match.find())continue;
            int start=Math.max(0,Math.min(Math.max(0,raw.length()-width),match.start()-width/3));
            var range=EvidencePassage.range(raw,"",start,width);
            result.add(EvidencePassage.of(path,raw,Vault.hash(raw),range.start(),range.end(),true));
        }
        return new Search(List.copyOf(result),i,paths.size());
    }
}
