package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;

/** User-local credential, deliberately outside the repository and vault. */
final class Credentials {
    final Path file;
    Credentials(Path file){this.file=file;}
    static Credentials local(){return new Credentials(Path.of(System.getProperty("user.home"),".chatterbox","openrouter.key"));}
    String load() throws IOException {return Files.isRegularFile(file)?PortableFiles.readString(file).strip():"";}
    void save(String key)throws IOException{
        if(key.isBlank())throw new IOException("API key is empty");
        Json.atomic(file,key.strip());
        if(Files.getFileStore(file).supportsFileAttributeView("posix"))Files.setPosixFilePermissions(file,PosixFilePermissions.fromString("rw-------"));
    }
}
