package maritime;

import java.nio.file.*;
import java.util.*;

public final class World06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    interface Action{void run()throws Exception;}
    static void rejects(Action a)throws Exception{
        try{a.run();throw new AssertionError("Expected rejection");}catch(java.io.IOException|IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("maritime-world06-");
        Path home=temp.resolve("MaritimeAge").resolve("habitation");
        System.setProperty("maritime.launcherHome",home.toString());
        Path a=Files.createDirectory(temp.resolve("source-a")),b=Files.createDirectory(temp.resolve("source-b"));
        Path old=Files.createDirectories(home.getParent().resolve("build03"));
        Files.writeString(old.resolve("current"),"legacy");
        try(var channel=World06.lockChannel();var lock=channel.tryLock()){
            check(lock!=null,"launcher lock");
            var first=World06.create("Harbor",a);var second=World06.create("Harbor",b);
            check(!first.directory().equals(second.directory()),"unique world IDs");
            check(World06.read(first.directory()).equals(first),"metadata round trip");
            var props=new Properties();try(var in=Files.newBufferedReader(first.directory().resolve(World06.META))){props.load(in);}
            check("0.25".equals(props.getProperty("metresPerCell")),"scale recorded");
            World06.configure(first);check(Path.of(System.getProperty("maritime.root")).equals(a.toRealPath()),"root");
            check(Path.of(System.getProperty("maritime.data")).equals(first.directory()),"data");
            Files.writeString(first.directory().resolve("current"),"0");
            var copy=World06.duplicate(first,"Backup");
            check(!copy.directory().equals(first.directory())&&copy.source().equals(first.source()),"duplicate identity and source");
            check(World06.read(copy.directory()).equals(copy),"duplicate metadata");
            Files.writeString(copy.directory().resolve("current"),"1");
            check(Files.readString(first.directory().resolve("current")).equals("0"),"duplicate stock independent");
            var renamed=World06.rename(first,"New Harbor");check(renamed.directory().equals(first.directory()),"rename keeps ID");
            var archived=World06.archive(renamed,true);rejects(()->World06.configure(archived));
            var restored=World06.archive(archived,false);World06.configure(restored);
            var incompatible=new World06.World(restored.directory(),restored.name(),restored.source(),"6-preview-1",restored.created(),false);
            World06.write(incompatible);rejects(()->World06.configure(World06.read(restored.directory())));
            var errors=new ArrayList<String>();check(World06.list(errors).size()==3&&errors.isEmpty(),"list worlds");
            // Incompatible worlds must still be deletable, without touching
            // sources, sibling worlds, or historical saves.
            Path original=Files.writeString(a.resolve("original.txt"),"source");
            var stale=World06.read(incompatible.directory());
            Files.createDirectories(stale.directory().resolve("genomes"));
            Files.writeString(stale.directory().resolve("genomes/old-copy"),"source");
            try{Files.createSymbolicLink(stale.directory().resolve("source-link"),a);}catch(java.io.IOException|UnsupportedOperationException|SecurityException unavailable){}
            var outsider=new World06.World(a,"Outside",b,World06.FORMAT,stale.created(),false);
            rejects(()->World06.delete(outsider));
            rejects(()->World06.delete(restored));
            World06.delete(stale);
            check(!Files.exists(stale.directory())&&Files.readString(original).equals("source"),"delete incompatible world; original preserved");
            check(Files.exists(copy.directory())&&Files.exists(second.directory()),"other worlds preserved");
            check(World06.list(errors).size()==2,"deleted world no longer listed");
            var archivedCopy=World06.archive(copy,true);
            World06.delete(archivedCopy);check(!Files.exists(copy.directory()),"delete archived world");
            rejects(()->World06.create("",a));rejects(()->World06.create("Bad",old));
            System.setProperty("maritime.bundledRoot",a.toString());rejects(()->World06.configure(second));
            World06.configure(World06.create("Packaged",a));
            check(Files.readString(old.resolve("current")).equals("legacy"),"legacy world unchanged");
        }
        System.out.println("World06 tests passed; fixtures: "+temp);
    }
}
