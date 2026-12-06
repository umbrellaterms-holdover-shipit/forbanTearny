import capabilities.*;
import java.nio.file.*;
import java.util.*;

public final class NativeAudioIpcTest{
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception{
        try(NativeAudio a=new NativeAudio()){
            var original=a.current();check(original.frames()==44100&&original.channels()==2,"sample");
            a.transform(2,"mono","16000");check(a.current().channels()==1&&a.current().frames()==32000,"transform");
            check(original.samples().length==88200,"source retained");
            Path dir=Files.createTempDirectory("native-audio-test");Path wav=dir.resolve("test.wav");
            try{
                a.save(wav);var read=NativeAudio.read(wav);check(read.rate()==16000&&read.channels()==1,"wav metadata");
                for(int i=0;i<read.samples().length;i++)check(Math.abs(read.samples()[i]-a.current().samples()[i])<1.0/32768,"PCM roundtrip");
                try{a.save(wav);throw new AssertionError("overwrite accepted");}catch(FileAlreadyExistsException expected){}
            }finally{Files.deleteIfExists(wav);Files.deleteIfExists(dir);}
        }
        var trace=NativeFileChannel.roundtrip("水 / water");
        check(trace.get("received").equals("水 / water"),"UTF-8 IPC");
        check(((Map<?,?>)trace.get("published")).get("ready").equals(1),"published");
        check(((Map<?,?>)trace.get("claimed")).get("reading").equals(1),"claimed");
        check(((Map<?,?>)trace.get("after")).get("empty").equals(2),"released");
        System.out.println("Native audio and IPC regression passed");
    }
}
