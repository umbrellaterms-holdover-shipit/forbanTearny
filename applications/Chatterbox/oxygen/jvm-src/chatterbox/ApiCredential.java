package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.HexFormat;
import static java.nio.file.StandardOpenOption.*;

/** Separate API bearer capability, never an inference-provider credential. */
final class ApiCredential {
    static String loadOrCreate(Path profile)throws IOException{
        Files.createDirectories(profile);
        Path path=profile.resolve("oxygen-api.key");
        if(Files.isSymbolicLink(path))throw new IOException("Linked API credential excluded");
        if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS)){
            byte[] random=new byte[32];new SecureRandom().nextBytes(random);
            String token=HexFormat.of().formatHex(random);
            // Set POSIX permissions at creation, not after writing the secret.
            if(Files.getFileStore(profile).supportsFileAttributeView("posix"))
                Files.createFile(path,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            else Files.createFile(path);
            try(var channel=FileChannel.open(path,WRITE,LinkOption.NOFOLLOW_LINKS)){
                var data=ByteBuffer.wrap(token.getBytes(StandardCharsets.US_ASCII));
                while(data.hasRemaining())channel.write(data);
                channel.force(true);
            }
        }
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>128)throw new IOException("Invalid API credential file");
        if(Files.getFileStore(profile).supportsFileAttributeView("posix")){
            var mode=Files.getPosixFilePermissions(path,LinkOption.NOFOLLOW_LINKS);
            if(mode.stream().anyMatch(x->x.name().startsWith("GROUP_")||x.name().startsWith("OTHERS_")))
                throw new IOException("API credential requires owner-only permissions");
        }
        String token=Files.readString(path,StandardCharsets.US_ASCII).strip();
        if(!token.matches("[0-9a-f]{64}"))throw new IOException("Invalid API credential; replace only while Oxygen is stopped");
        return token;
    }
}
