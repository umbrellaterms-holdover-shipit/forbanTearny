package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Private, bounded, temporary immutable blobs. Never applies content to the active vault. */
final class ReplicaBlobStage implements AutoCloseable{
    private final Path root;private final long quota;
    private final Map<RevisionManifest.Revision,Path> blobs=new HashMap<>();
    private long used;private boolean closed;
    interface Source{RevisionManifest.Chunk read(long offset,int length)throws IOException;}
    ReplicaBlobStage(Path privateDirectory,long quota)throws IOException{
        if(quota<0)throw new IllegalArgumentException("Negative quota");
        Files.createDirectories(privateDirectory);
        if(Files.isSymbolicLink(privateDirectory))throw new IOException("Linked stage parent");
        root=Files.createTempDirectory(privateDirectory,"replica-stage-");this.quota=quota;
    }
    private void active()throws IOException{if(closed)throw new IOException("Stage closed");}
    private static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }
    private static String hex(byte[] bytes){
        var s=new StringBuilder(bytes.length*2);for(byte b:bytes){int v=b&255;s.append("0123456789abcdef".charAt(v>>>4)).append("0123456789abcdef".charAt(v&15));}return s.toString();
    }
    /** Receive sequential chunks once, verify the assembled revision, then publish privately. */
    synchronized void receive(RevisionManifest.Revision expected,Source source)throws IOException{
        active();if(blobs.containsKey(expected))return;
        if(blobs.size()>=RevisionManifest.MAX_ENTRIES||expected.bytes()>quota-used)throw new IOException("Replication stage quota exceeded");
        Path temp=Files.createTempFile(root,".incoming-",".tmp");
        try{
            var hash=digest();long offset=0;
            try(var out=FileChannel.open(temp,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                while(offset<expected.bytes()){
                    int length=(int)Math.min(RevisionManifest.MAX_CHUNK,expected.bytes()-offset);
                    var chunk=source.read(offset,length);byte[] data=chunk.data();
                    if(chunk.offset()!=offset||data.length==0||data.length>length)throw new IOException("Invalid incoming chunk");
                    hash.update(data);var bytes=ByteBuffer.wrap(data);while(bytes.hasRemaining())out.write(bytes);
                    offset+=data.length;
                }
                out.force(true);
            }
            publish(expected,temp,hash);
        }finally{Files.deleteIfExists(temp);}
    }
    /** Sender copies and hashes actual file bytes once, without repeated scans per range. */
    synchronized void snapshot(Vault vault,RevisionManifest.Manifest manifest,String path)throws IOException{
        active();var expected=manifest.entries().get(path);if(expected==null)throw new IOException("Path outside manifest");
        if(blobs.containsKey(expected))return;
        if(blobs.size()>=RevisionManifest.MAX_ENTRIES||expected.bytes()>quota-used)throw new IOException("Replication stage quota exceeded");
        Path temp=Files.createTempFile(root,".outgoing-",".tmp");
        try{
            var hash=digest();long count=0;
            synchronized(vault){
                Path file=vault.path(path);
                if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Not a regular note");
                try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS);
                    var out=FileChannel.open(temp,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                    byte[] buf=new byte[8192];
                    for(int n;(n=in.read(buf))!=-1;){
                        if(n>expected.bytes()-count)throw new IOException("Source grew");
                        hash.update(buf,0,n);var bytes=ByteBuffer.wrap(buf,0,n);while(bytes.hasRemaining())out.write(bytes);count+=n;
                    }
                    out.force(true);
                }
            }
            publish(expected,temp,hash);
        }finally{Files.deleteIfExists(temp);}
    }
    private void publish(RevisionManifest.Revision expected,Path temp,MessageDigest hash)throws IOException{
        if(Files.size(temp)!=expected.bytes()||!hex(hash.digest()).equals(expected.sha256()))throw new IOException("Full blob revision mismatch");
        Path saved=root.resolve(expected.sha256()+"-"+expected.bytes());
        Files.move(temp,saved,StandardCopyOption.ATOMIC_MOVE);blobs.put(expected,saved);used+=expected.bytes();
    }
    synchronized RevisionManifest.Chunk chunk(RevisionManifest.Revision expected,long offset,int length)throws IOException{
        active();Path file=blobs.get(expected);
        if(file==null||offset<0||offset>expected.bytes()||length<=0||length>RevisionManifest.MAX_CHUNK)
            throw new IOException("Invalid staged range");
        byte[] bytes=new byte[(int)Math.min(length,expected.bytes()-offset)];
        try(var in=FileChannel.open(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
            if(in.size()!=expected.bytes())throw new IOException("Staged blob changed");
            in.position(offset);var dest=ByteBuffer.wrap(bytes);
            while(dest.hasRemaining())if(in.read(dest)<0)throw new EOFException("Truncated staged blob");
        }
        return new RevisionManifest.Chunk(offset,bytes,PortableHost.sha256(bytes));
    }
    synchronized long bytes(){return used;}
    @Override public synchronized void close()throws IOException{
        closed=true;
        try(var files=Files.newDirectoryStream(root)){for(Path file:files)Files.deleteIfExists(file);}
        Files.deleteIfExists(root);blobs.clear();used=0;
    }
}
