package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Machine-local registrations; vault folders and existing contents are never copied or deleted here. */
final class DesktopVaults {
    private final Path root;
    record Entry(Path vault,Path config,boolean mock){
        @Override public String toString(){return vault.toString()+(mock?"  [mock]":"");}
    }
    DesktopVaults(Path root){this.root=root.toAbsolutePath().normalize();}
    private Path directory()throws IOException{
        Files.createDirectories(root);
        if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid vault registry");
        return root.toRealPath();
    }
    private Entry readEntry(Path folder)throws IOException{
        if(Files.isSymbolicLink(folder)||!Files.isDirectory(folder,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid vault registration");
        Path config=folder.resolve("oxygen.json");
        if(Files.isSymbolicLink(config)||!Files.isRegularFile(config,LinkOption.NOFOLLOW_LINKS)||Files.size(config)>1024*1024)throw new IOException("Invalid registered configuration");
        var settings=OxygenConfig.load(config);
        if(!folder.getFileName().toString().equals(PortableHost.sha256(settings.vault().toString()))||
           !settings.profile().equals(folder.resolve("profile")))throw new IOException("Registration identity changed; review configuration");
        return new Entry(settings.vault(),config,b(settings.settings(),"mock"));
    }
    synchronized List<Entry> entries()throws IOException{
        var result=new ArrayList<Entry>();
        try(var children=Files.list(directory())){
            for(Path child:children.sorted().limit(1025).toList()){
                if(!child.getFileName().toString().matches("[0-9a-f]{64}"))continue;
                if(result.size()>=1024)throw new IOException("Vault registry limit exceeded");
                result.add(readEntry(child));
            }
        }
        return result.stream().sorted(Comparator.comparing(e->e.vault().toString(),String.CASE_INSENSITIVE_ORDER)).toList();
    }
    synchronized Entry register(Path selected)throws IOException{
        Path vault=selected.toRealPath(),base=directory();
        if(!Files.isDirectory(vault)||vault.startsWith(base)||base.startsWith(vault))throw new IOException("Choose a vault directory separate from the machine registry");
        Path folder=base.resolve(PortableHost.sha256(vault.toString()));
        Path config=folder.resolve("oxygen.json");
        if(Files.exists(folder,LinkOption.NOFOLLOW_LINKS)){
            var entry=readEntry(folder);
            if(!entry.vault().equals(vault))throw new IOException("Registered vault identity changed");
            return entry;
        }
        if(entries().size()>=1024)throw new IOException("Vault registry limit exceeded");
        Files.createDirectory(folder);
        try{
            var row=obj("vault",vault.toString(),"profile",folder.resolve("profile").toString(),
                "engine",obj("mock",true,"detailed_logs",false,"activity_workers",2,"activity_capacity",32,"inference_concurrency",1),"speech",obj());
            OxygenConfig.validate(config,row);
            Files.writeString(config,stringify(row),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
        }catch(IOException|RuntimeException ex){
            // Only remove an empty directory created by this call; preserve any partial config for diagnosis.
            try{Files.delete(folder);}catch(IOException cleanup){ex.addSuppressed(cleanup);}
            throw ex;
        }
        return readEntry(folder);
    }
    synchronized Entry create(Path parent,String name)throws IOException{
        String clean=name.strip();
        if(clean.isEmpty()||clean.equals(".")||clean.equals("..")||clean.contains("/")||clean.contains("\\")||clean.contains(":"))
            throw new IOException("Enter a single new folder name");
        Path folder=parent.toRealPath().resolve(clean);
        if(folder.startsWith(directory())||directory().startsWith(folder))throw new IOException("Choose a location outside the machine registry");
        Files.createDirectory(folder);
        return register(folder);
    }
    synchronized Entry mock()throws IOException{
        Path parent=directory().getParent().resolve("mock-vaults");
        Files.createDirectories(parent);
        if(Files.isSymbolicLink(parent))throw new IOException("Linked mock directory excluded");
        Path vault=Files.createTempDirectory(parent,"preview-");
        Files.writeString(vault.resolve("Welcome.md"),"# Desktop preview\n\nAn isolated mock vault. Explore [[Second note]].\n",StandardOpenOption.CREATE_NEW);
        Files.writeString(vault.resolve("Second note.md"),"# Second note\n\nA source for graph and workspace tests.\n",StandardOpenOption.CREATE_NEW);
        return register(vault);
    }
}
