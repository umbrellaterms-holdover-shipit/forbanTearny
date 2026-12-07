package chatterbox;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;

/** File conveniences absent from the Android SDK; strict encodings, ordinary NIO options. */
final class PortableFiles {
    private PortableFiles(){}
    static String readString(Path path)throws IOException{
        return readString(path,StandardCharsets.UTF_8);
    }
    static String readString(Path path,Charset charset)throws IOException{
        return charset.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(path))).toString();
    }
    static Path writeString(Path path,CharSequence text,OpenOption... options)throws IOException{
        return writeString(path,text,StandardCharsets.UTF_8,options);
    }
    static Path writeString(Path path,CharSequence text,Charset charset,OpenOption... options)throws IOException{
        ByteBuffer encoded=charset.newEncoder().encode(CharBuffer.wrap(text));
        byte[] bytes=new byte[encoded.remaining()];encoded.get(bytes);
        return Files.write(path,bytes,options);
    }
    /** First different byte or -1 for identical content; bounded memory for large imports. */
    static long mismatch(Path first,Path second)throws IOException{
        try(var a=Files.newInputStream(first);var b=Files.newInputStream(second)){
            byte[] left=new byte[8192],right=new byte[8192];long offset=0;
            while(true){
                int l=a.readNBytes(left,0,left.length),r=b.readNBytes(right,0,right.length);
                int common=Math.min(l,r);
                for(int i=0;i<common;i++)if(left[i]!=right[i])return offset+i;
                if(l!=r)return offset+common;
                if(l==0)return -1;
                offset+=l;
            }
        }
    }
}
