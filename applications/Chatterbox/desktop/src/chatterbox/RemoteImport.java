package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Explicit client-selected Markdown upload, never a server-side path or recursive scan. */
final class RemoteImport {
    static final int MAX_BYTES=1_000_000;
    static Map<String,Object> markdown(Path file,String destination)throws IOException{
        if(!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md")||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Select one regular Markdown file");
        RemoteNote.create(destination);
        byte[] bytes;
        try(var stream=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){bytes=stream.readNBytes(MAX_BYTES+1);}
        if(bytes.length>MAX_BYTES)throw new IOException("Markdown upload exceeds 1 MB");
        String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        var body=obj("path",destination,"revision","missing","text",text);
        if(stringify(body).getBytes(StandardCharsets.UTF_8).length>2*1024*1024)throw new IOException("Encoded import exceeds API request limit");
        return body;
    }
}
