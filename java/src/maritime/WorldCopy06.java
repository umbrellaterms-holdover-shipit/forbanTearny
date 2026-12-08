package maritime;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;

/** Copy a closed world's ordinary files, never follow links. */
final class WorldCopy06 {
    static void copy(Path from,Path to)throws IOException{
        Path source=from.toRealPath(LinkOption.NOFOLLOW_LINKS),target=to.toAbsolutePath().normalize();
        if(!Files.isDirectory(source,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(source)||Files.exists(target,LinkOption.NOFOLLOW_LINKS)||target.startsWith(source))
            throw new IOException("Invalid world copy paths");
        Files.createDirectory(target);
        boolean done=false;
        try{
            Files.walkFileTree(source,new SimpleFileVisitor<Path>(){
                public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes a)throws IOException{
                    if(a.isSymbolicLink()||a.isOther()||!p.toRealPath().startsWith(source))throw new IOException("Linked directory in world");
                    if(!p.equals(source))Files.createDirectory(target.resolve(source.relativize(p)));
                    return FileVisitResult.CONTINUE;
                }
                public FileVisitResult visitFile(Path p,BasicFileAttributes a)throws IOException{
                    if(!a.isRegularFile()||a.isSymbolicLink()||!p.toRealPath().startsWith(source))throw new IOException("Nonregular file in world");
                    Files.copy(p,target.resolve(source.relativize(p)),LinkOption.NOFOLLOW_LINKS);
                    return FileVisitResult.CONTINUE;
                }
            });
            done=true;
        }finally{if(!done)remove(target);}
    }
    static void remove(Path directory)throws IOException{remove(directory,null);}
    static void remove(Path directory,Path last)throws IOException{
        Path root=directory.toRealPath(LinkOption.NOFOLLOW_LINKS);
        if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)||!root.equals(root.toRealPath()))
            throw new IOException("Refusing to remove a linked directory");
        var entries=new java.util.ArrayList<Path>();
        // Preflight the entire tree before deleting anything. In particular,
        // do not traverse junctions that a Windows provider exposes as directories.
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes a)throws IOException{
                if(a.isSymbolicLink()||a.isOther()||!p.toRealPath().equals(p))
                    throw new IOException("Linked directory: "+p);
                return FileVisitResult.CONTINUE;
            }
            public FileVisitResult visitFile(Path p,BasicFileAttributes a)throws IOException{
                if(!p.equals(last))entries.add(p);return FileVisitResult.CONTINUE;
            }
            public FileVisitResult postVisitDirectory(Path p,IOException e)throws IOException{
                if(e!=null)throw e;if(!p.equals(root))entries.add(p);return FileVisitResult.CONTINUE;
            }
        });
        for(Path p:entries){
            if(!p.getParent().toRealPath().equals(p.getParent()))throw new IOException("Directory changed during deletion");
            Files.delete(p);
        }
        // Preserve the metadata until the rest of a world has been removed,
        // allowing the launcher to list it again if deletion is interrupted.
        if(last!=null)Files.deleteIfExists(last);
        Files.delete(root);
    }
    private WorldCopy06(){}
}
