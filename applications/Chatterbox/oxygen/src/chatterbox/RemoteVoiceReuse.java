package chatterbox;

import java.io.*;
import java.nio.file.Path;
import java.util.*;
import static chatterbox.Json.*;

/** Exact remote artifact preparation for native local playback. Never synthesizes.
 * Caller must supply a trusted previously bound scope, and an admitted transport for explicit download. */
final class RemoteVoiceReuse {
    static final int METADATA_LIMIT=16*1024;
    interface Transfer {
        Map<String,Object> describe(Map<String,?> query,int limit)throws IOException;
        byte[] download(Map<String,?> query,int limit)throws IOException;
    }
    record Result(VoiceArtifact artifact,boolean reused){}
    private final VoiceCache cache;
    RemoteVoiceReuse(Path root,String scope,long quota){
        if(scope==null||!scope.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid remote cache scope");
        cache=new VoiceCache(root.resolve(scope),quota);
    }
    VoiceCache cache(){return cache;}
    /** No transport method is called on a verified alias hit or when downloads are forbidden.
     * Returns only persisted artifacts because native playback reads the cache again. */
    Result prepare(Map<String,Object> row,boolean allowDownload,long maxAudioBytes,Transfer transfer)throws IOException{
        String binding=OfflineListenCatalog.bindingKey(row);
        String textHash=PortableHost.sha256(s(row,"question"));
        var hit=cache.boundManifest(binding,textHash);
        if(hit!=null&&cache.get(hit)!=null)return new Result(hit,true);
        if(!allowDownload||transfer==null)throw new IOException("Exact remote voice not cached; download not authorized");
        var meta=map(row.get("speech"));
        Object raw=meta.get("bytes");
        if(!(raw instanceof Number size)||size.doubleValue()!=size.longValue()||size.longValue()<44||
            size.longValue()>Math.min(maxAudioBytes,VoiceArtifact.MAX_BYTES))
            throw new IOException("Remote voice size unknown or exceeds allowance");
        int expected=size.intValue();
        var query=Map.of("id",s(meta,"id"),"revision",s(meta,"revision"),"cache_key",s(meta,"cache_key"));
        var descriptor=transfer.describe(query,METADATA_LIMIT);
        var a=VoiceArtifact.from(descriptor);
        if(!s(descriptor,"question_id").equals(query.get("id"))||!s(descriptor,"revision").equals(query.get("revision"))||
            !s(descriptor,"cache_key").equals(query.get("cache_key"))||!a.textHash().equals(textHash)||a.bytes()!=expected)
            throw new IOException("Remote artifact identity or size changed");
        try{
            byte[] bytes=cache.acquire(a,true,()->transfer.download(query,expected));
            a.verify(bytes);
            if(!cache.rememberBinding(binding,a))throw new IOException("Remote voice could not be persisted within quota");
            return new Result(a,false);
        }catch(IOException e){throw e;}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("Voice download interrupted");}
        catch(Exception e){throw new IOException("Remote voice preparation failed",e);}
    }
}
