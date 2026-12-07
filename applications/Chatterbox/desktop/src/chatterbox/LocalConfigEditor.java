package chatterbox;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Changes only the explicitly selected local configuration, never vault or provider state. */
final class LocalConfigEditor {
    record Draft(Path path,String revision,Map<String,Object> raw){
        Map<String,Object> engine(){return raw.get("engine") instanceof Map<?,?>?copy(map(raw.get("engine"))):obj();}
    }
    static Draft open(Path file)throws IOException{
        Path path=file.toAbsolutePath().normalize();
        if(Files.isSymbolicLink(path))throw new IOException("Linked configuration excluded");
        if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))return new Draft(path,"missing",obj("vault","","profile",Path.of(System.getProperty("user.home"),".oxygen").toString(),"engine",obj()));
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>1024*1024)throw new IOException("Invalid configuration file");
        String source=Files.readString(path);var raw=map(parse(source));OxygenConfig.validate(path,raw);return new Draft(path,RemoteNote.hash(source),raw);
    }
    static void save(Draft draft,String vault,String profile,String model,ConcurrencySettings concurrency)throws IOException{
        var path=draft.path();var row=copy(draft.raw());
        if(vault.isBlank()||profile.isBlank())throw new IOException("Vault and machine profile are required");
        row.put("vault",vault);row.put("profile",profile);var engine=draft.engine();concurrency.apply(engine);
        if(model.isBlank())engine.remove("model");else engine.put("model",model.strip());row.put("engine",engine);
        OxygenConfig.validate(path,row);
        // No claim of hot reload or lock against independent file editors. Check immediately before atomic write.
        if(Files.isSymbolicLink(path))throw new IOException("Linked configuration excluded");
        String actual=Files.exists(path,LinkOption.NOFOLLOW_LINKS)?RemoteNote.hash(Files.readString(path)):"missing";
        if(!actual.equals(draft.revision()))throw new IOException("Configuration changed; reopen before saving");
        write(path,row);
    }
}
