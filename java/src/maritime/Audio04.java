package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Independent local audio preferences. Does not overwrite generation settings. */
final class Audio04 {
    static final int[] LENGTHS={100,150,250,400,600,1000,1500,2000};
    static Path file(){return Build03.DATA.resolve("audio.properties");}
    int index=3,windPercent=65;
    Audio04()throws IOException{
        if(!Files.exists(file()))return;
        var p=new Properties();try(var in=Files.newInputStream(file())){p.load(in);}
        try{int n=Integer.parseInt(p.getProperty("tuneMillis","400"));for(int i=0;i<LENGTHS.length;i++)if(LENGTHS[i]==n)index=i;}
        catch(NumberFormatException ignored){}
        try{windPercent=Math.max(0,Math.min(100,Integer.parseInt(p.getProperty("windPercent","65"))));}catch(NumberFormatException ignored){}
    }
    int millis(){return LENGTHS[index];}
    void change(int delta)throws IOException{
        int next=Math.max(0,Math.min(LENGTHS.length-1,index+delta));
        save(next,windPercent);index=next;
    }
    void changeWind(int delta)throws IOException{
        int next=Math.max(0,Math.min(100,windPercent+delta*5));
        save(index,next);windPercent=next;
    }
    void save(int next,int wind)throws IOException{
        var p=new Properties();p.setProperty("tuneMillis",Integer.toString(LENGTHS[next]));p.setProperty("windPercent",Integer.toString(wind));
        Files.createDirectories(Build03.DATA);Path tmp=file().resolveSibling("audio.tmp");
        try(var out=Files.newOutputStream(tmp)){p.store(out,"Maritime Age audio");}
        Build03.atomic(tmp,file());
    }
}
