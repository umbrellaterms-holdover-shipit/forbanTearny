package chatterbox;

import java.io.IOException;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.HashSet;
import java.util.Set;

/** One live Oxygen/legacy Engine writer per real vault. Never unlink the lock file. */
final class VaultLease implements AutoCloseable {
    // On POSIX, closing another descriptor for the same inode can drop process locks.
    // Reject same-JVM contenders before opening any descriptor.
    private static final Set<Path> OWNED=new HashSet<>();
    private final Path path;
    private final FileChannel channel;
    private final FileLock lock;
    private VaultLease(Path path,FileChannel channel,FileLock lock){this.path=path;this.channel=channel;this.lock=lock;}
    static synchronized VaultLease acquire(Vault vault)throws IOException{
        Path meta=vault.meta;
        if(Files.isSymbolicLink(meta)||!meta.toRealPath().startsWith(vault.root))
            throw new IOException("Unsafe vault metadata directory");
        Path path=meta.toRealPath().resolve("oxygen.lock");
        if(OWNED.contains(path))throw new IOException("Vault is already owned by a running Oxygen or Chatterbox instance");
        FileChannel channel=FileChannel.open(path,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
        try{
            FileLock lock;
            try{lock=channel.tryLock();}catch(OverlappingFileLockException ex){throw new IOException("Vault is already owned by a running Oxygen or Chatterbox instance",ex);}
            if(lock==null)throw new IOException("Vault is already owned by a running Oxygen or Chatterbox instance");
            OWNED.add(path);return new VaultLease(path,channel,lock);
        }catch(IOException|RuntimeException|Error ex){
            try{channel.close();}catch(IOException cleanup){ex.addSuppressed(cleanup);}
            throw ex;
        }
    }
    @Override public void close()throws IOException{
        synchronized(VaultLease.class){
            if(!channel.isOpen())return;
            try{if(lock.isValid())lock.release();}finally{channel.close();OWNED.remove(path);}
        }
    }
}
