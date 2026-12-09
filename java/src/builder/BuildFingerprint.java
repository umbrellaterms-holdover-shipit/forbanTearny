package builder;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Exact input identity, not just timestamps. Classpath order is significant. */
public final class BuildFingerprint {
    private BuildFingerprint() {}
    public static String compute(Map<String,String> sources,List<Path> classpath,String main,
                                 Path javac,Path java,BooleanSupplier cancelled) throws IOException,InterruptedException {
        MessageDigest digest;
        try { digest=MessageDigest.getInstance("SHA-256"); }
        catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        part(digest,"builder-javac-v2|-encoding UTF-8|-proc:none|-XDrawDiagnostics");part(digest,main);
        for(var e:new TreeMap<>(sources).entrySet()) {
            check(cancelled);part(digest,"source");part(digest,e.getKey());part(digest,e.getValue());
        }
        for(Path exe:List.of(javac,java)) {
            Path p=exe.toRealPath();part(digest,p.toString());file(digest,p,cancelled);
        }
        Path release=javac.toAbsolutePath().getParent().getParent().resolve("release");
        if(Files.isRegularFile(release))file(digest,release,cancelled);
        for(Path entry:classpath) {
            check(cancelled);Path root=entry.toRealPath();part(digest,"classpath");part(digest,root.toString());
            if(Files.isRegularFile(root))file(digest,root,cancelled);
            else if(Files.isDirectory(root)) {
                try(var walk=Files.walk(root)) {
                    for(Path path:walk.sorted().toList()) {
                        check(cancelled);
                        if(Files.isSymbolicLink(path))throw new IOException("Symlink inside classpath directory: "+path);
                        if(Files.isRegularFile(path)){part(digest,root.relativize(path).toString());file(digest,path,cancelled);}
                    }
                }
            } else throw new IOException("Unsupported classpath: "+entry);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static void part(MessageDigest d,String text) {
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);size(d,bytes.length);d.update(bytes);
    }
    private static void size(MessageDigest d,long size){for(int i=56;i>=0;i-=8)d.update((byte)(size>>>i));}
    private static void file(MessageDigest d,Path p,BooleanSupplier cancelled)throws IOException,InterruptedException {
        long expected=Files.size(p),actual=0;size(d,expected);
        try(InputStream in=Files.newInputStream(p)){byte[] b=new byte[65536];int n;
            while((n=in.read(b))!=-1){check(cancelled);d.update(b,0,n);actual+=n;}}
        if(actual!=expected)throw new IOException("Build input changed while reading: "+p);
    }
    private static void check(BooleanSupplier cancelled)throws InterruptedException {
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedException("Cancelled");
    }
}
