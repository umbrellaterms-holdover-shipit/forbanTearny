package shared;
import java.io.IOException;
import java.nio.file.*;

public final class RepositoryRoot {
    private RepositoryRoot(){}
    public static Path find()throws IOException{
        for(Path p=Path.of("").toAbsolutePath().normalize();p!=null;p=p.getParent())
            if(Files.isRegularFile(p.resolve("java/src/Playground.java"))&&Files.isRegularFile(p.resolve("pyproject.toml")))return p;
        throw new IOException("Open the forbanTearny repository root in IDEA");
    }
}
