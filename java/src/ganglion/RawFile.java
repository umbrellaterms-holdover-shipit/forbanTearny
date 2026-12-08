package ganglion;

import java.io.*;
final class RawFile implements AutoCloseable {
    final String path;final RandomAccessFile input;
    RawFile(String path)throws IOException{
        this.path=path;if(path.isBlank())throw new IOException("Choose a file");
        input=new RandomAccessFile(path,"r");
        if(input.length()==0){input.close();throw new IOException("Empty file");}
    }
    float[] next(int n)throws IOException{
        float[] result=new float[n];byte[] buffer=new byte[n];int done=0;
        while(done<n){int count=input.read(buffer,done,n-done);if(count<0){if(input.length()==0)throw new IOException("File became empty");input.seek(0);}else done+=count;}
        for(int i=0;i<n;i++)result[i]=(buffer[i]&255)/127.5f-1;
        return result;
    }
    public void close(){try{input.close();}catch(IOException ignored){}}
}
