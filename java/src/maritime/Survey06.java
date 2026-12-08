package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.concurrent.CancellationException;

/** Source boundaries and cooperative startup cancellation, independent of the game. */
final class Survey06 {
    static final class Cancel {
        private volatile boolean requested;
        void request(){requested=true;}
        boolean requested(){return requested;}
        void check(){if(requested)throw new CancellationException("Survey cancelled");}
    }
    static void check(Cancel cancel){if(cancel!=null)cancel.check();}
    static boolean inside(Path path,Path root,Path excluded){
        Path p=path.toAbsolutePath().normalize();
        return p.startsWith(root)&&!p.startsWith(excluded);
    }
    static void validateEntry(Path path,long size,Path root,Path excluded)throws IOException{
        if(!path.isAbsolute()||!path.equals(path.normalize())||size<0||!inside(path,root,excluded))
            throw new IOException("Invalid catalogue entry");
    }
    static boolean available(Path path,long size,Path root,Path excluded)throws IOException{
        validateEntry(path,size,root,excluded);
        // Recheck the real path: a directory may have become a junction or link
        // since the survey. Never intentionally follow it out of the source.
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))return false;
        if(!path.toRealPath().equals(path))return false;
        return Files.size(path)==size;
    }
}
