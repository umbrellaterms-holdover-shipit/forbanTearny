package chatterbox;

import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** A single explicitly trusted previous connection, not a catalog discovery mechanism. */
final class DesktopListenSelection {
    private static final int MAX=4096;
    record Selection(String endpoint,String stream,String vault,String replica){
        Selection{
            if(endpoint.length()>2048||!OxygenClient.validate(URI.create(endpoint)).toString().equals(endpoint))
                throw new IllegalArgumentException("Invalid saved endpoint");
            for(String id:List.of(stream,vault,replica))if(!UUID.fromString(id).toString().equals(id))
                throw new IllegalArgumentException("Invalid saved identity");
            if(vault.equals(replica))throw new IllegalArgumentException("Replica identity collision");
        }
        String scope(){return PortableHost.sha256(endpoint+"\n"+stream);}
    }
    private final Path file;
    DesktopListenSelection(Path file){this.file=file.toAbsolutePath().normalize();}
    Optional<Selection> load()throws IOException{
        if(Files.isSymbolicLink(file.getParent())||Files.isSymbolicLink(file))throw new IOException("Linked selection storage");
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return Optional.empty();
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid selection storage");
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(MAX+1);
            if(bytes.length>MAX)throw new IOException("Selection exceeds limit");
            String raw=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            String[] fields=raw.split("\n",-1);
            if(fields.length!=5||!fields[0].equals("oxygen-listen-selection-v1"))throw new IOException("Unknown selection format");
            return Optional.of(new Selection(fields[1],fields[2],fields[3],fields[4]));
        }catch(RuntimeException ex){throw new IOException("Invalid saved Listen selection",ex);}
    }
    void save(Selection selection,String verifiedScope)throws IOException{
        if(!selection.scope().equals(verifiedScope))throw new IOException("Verified voice scope changed");
        if(Files.isSymbolicLink(file.getParent())||Files.isSymbolicLink(file))throw new IOException("Linked selection storage");
        String data=String.join("\n","oxygen-listen-selection-v1",selection.endpoint(),selection.stream(),selection.vault(),selection.replica());
        if(data.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IOException("Selection exceeds limit");
        atomic(file,data);
        if(!load().orElseThrow().equals(selection))throw new IOException("Selection write not confirmed");
    }
}
