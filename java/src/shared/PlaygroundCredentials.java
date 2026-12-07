package shared;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.regex.Pattern;

/** One shared local credential store, independent of window, JVM, and Python. */
public final class PlaygroundCredentials {
    private static final int MAX_KEY=8192;
    private PlaygroundCredentials(){}
    static Path savedPath(Path root){return root.resolve(".local-secrets/openrouter.key");}
    public enum Source { ENVIRONMENT, PLAYGROUND, LEGACY, MISSING }
    public static Source source(Path root)throws IOException{
        return source(root,System.getenv("OPENROUTER_API_KEY"));
    }
    static Source source(Path root,String env)throws IOException{
        if(env!=null&&!env.isBlank())return Source.ENVIRONMENT;
        if(!readFile(savedPath(root)).isBlank())return Source.PLAYGROUND;
        return readFile(legacyPath(root)).isBlank()?Source.MISSING:Source.LEGACY;
    }
    public static String openRouterKey(Path root)throws IOException{
        return openRouterKey(root,System.getenv("OPENROUTER_API_KEY"));
    }
    static String openRouterKey(Path root,String env)throws IOException{
        if(env!=null&&!env.isBlank())return env.strip();
        String saved=readFile(savedPath(root));
        return saved.isBlank()?readFile(legacyPath(root)):saved;
    }
    private static String readFile(Path p)throws IOException{
        if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS))return "";
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>MAX_KEY)
            throw new IOException("Invalid local OpenRouter credential file");
        try(InputStream in=Files.newInputStream(p)){
            byte[] b=in.readNBytes(MAX_KEY+1);
            try{
                if(b.length>MAX_KEY)throw new IOException("OpenRouter credential file too large");
                return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString().strip();
            }finally{Arrays.fill(b,(byte)0);}
        }
    }
    static Path legacyPath(Path root)throws IOException{
        String name="openrouter.key";Path config=root.resolve("config.toml");
        if(Files.isRegularFile(config)){
            if(Files.size(config)>256000)throw new IOException("Configuration too large");
            boolean llm=false;
            for(String line:Files.readAllLines(config,StandardCharsets.UTF_8)){
                line=line.strip();
                if(line.startsWith("[")){llm=line.matches("\\[llm\\]\\s*(?:#.*)?");continue;}
                if(llm&&line.matches("key_file\\s*=.*")){
                    var m=Pattern.compile("key_file\\s*=\\s*(['\"])(.*?)\\1\\s*(?:#.*)?").matcher(line);
                    if(!m.matches())throw new IOException("Unsupported llm.key_file setting");
                    name=m.group(2);break;
                }
            }
        }
        return root.resolve(name).normalize();
    }
    public static void saveOpenRouterKey(Path root,char[] secret)throws IOException{
        // Validate a pasted token without materializing it in UI strings, logs or exceptions.
        if(secret==null)throw new IllegalArgumentException("Enter an OpenRouter key");
        int start=0,end=secret.length;
        while(start<end&&Character.isWhitespace(secret[start]))start++;
        while(end>start&&Character.isWhitespace(secret[end-1]))end--;
        if(end-start<8||end-start>MAX_KEY)throw new IllegalArgumentException("Enter a valid nonempty key");
        byte[] bytes=new byte[end-start];
        Path temp=null;
        try{
            for(int i=start;i<end;i++){
                char c=secret[i];
                if(c<33||c>126)throw new IllegalArgumentException("Key must be a single token without spaces");
                bytes[i-start]=(byte)c;
            }
            Path target=savedPath(root),dir=target.getParent();
            Files.createDirectories(dir);
            if(Files.isSymbolicLink(dir)||!dir.toRealPath().startsWith(root.toRealPath()))
                throw new IOException("Local credential directory is not safe");
            if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Local credential file is not safe");
            boolean posix=Files.getFileStore(dir).supportsFileAttributeView("posix");
            if(posix)temp=Files.createTempFile(dir,"openrouter-",".key",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            else temp=Files.createTempFile(dir,"openrouter-",".key");
            try(FileChannel ch=FileChannel.open(temp,StandardOpenOption.WRITE)){
                ByteBuffer b=ByteBuffer.wrap(bytes);
                while(b.hasRemaining())ch.write(b);
                ch.force(true);
            }
            Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            temp=null;
        }finally{
            Arrays.fill(bytes,(byte)0);
            if(temp!=null)Files.deleteIfExists(temp);
        }
    }
}
