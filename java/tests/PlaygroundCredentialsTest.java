package shared;
import java.nio.file.*;
import java.util.*;

public final class PlaygroundCredentialsTest {
    static void check(boolean condition){if(!condition)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("playground-credentials-test").toRealPath();
        try{
            check(PlaygroundCredentials.source(root,null)==PlaygroundCredentials.Source.MISSING);
            Files.writeString(root.resolve("config.toml"),"[llm]\nkey_file = 'legacy.key'\n");
            Files.writeString(root.resolve("legacy.key"),"fixture-legacy\n");
            check(PlaygroundCredentials.openRouterKey(root,null).equals("fixture-legacy"));
            PlaygroundCredentials.saveOpenRouterKey(root," fixture-shared ".toCharArray());
            check(PlaygroundCredentials.source(root,null)==PlaygroundCredentials.Source.PLAYGROUND);
            check(PlaygroundCredentials.openRouterKey(root,null).equals("fixture-shared"));
            check(PlaygroundCredentials.openRouterKey(root,"fixture-env").equals("fixture-env"));
            try{PlaygroundCredentials.saveOpenRouterKey(root,"bad key value".toCharArray());throw new AssertionError();}
            catch(IllegalArgumentException expected){}
            check(PlaygroundCredentials.openRouterKey(root,null).equals("fixture-shared"));
            PlaygroundCredentials.saveOpenRouterKey(root,"fixture-new".toCharArray());
            check(PlaygroundCredentials.openRouterKey(root,null).equals("fixture-new"));
            if(Files.getFileStore(root).supportsFileAttributeView("posix"))
                check(Files.getPosixFilePermissions(PlaygroundCredentials.savedPath(root)).equals(
                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
        }finally{
            try(var paths=Files.walk(root)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
        }
        System.out.println("PlaygroundCredentialsTest passed");
    }
}
