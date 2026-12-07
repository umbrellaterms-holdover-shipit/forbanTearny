package chatterbox;

import java.io.IOException;
import java.util.Map;
import static chatterbox.Json.*;

/** Immutable, verified artifact identity. Producer profile is opaque, not a portability promise. */
record VoiceArtifact(String textHash,String profile,String engine,String recipe,String digest,
                     int bytes,int channels,int rate,int frames){
    static final int MAX_BYTES=16*1024*1024;
    VoiceArtifact{
        for(String hash:new String[]{textHash,profile,digest})
            if(!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid artifact hash");
        if(!engine.matches("[a-zA-Z0-9_-]{1,80}")||!recipe.matches("[a-zA-Z0-9_-]{1,80}")||
           bytes<44||bytes>MAX_BYTES||channels<1||channels>32||rate<8000||rate>192000||frames<1||
           (long)frames*channels*2>bytes)throw new IllegalArgumentException("Invalid voice manifest");
    }
    Map<String,Object> fields(){
        return obj("version",1,"format","wav-pcm16le","text_sha256",textHash,"profile",profile,
                "engine",engine,"recipe",recipe,"sha256",digest,"bytes",bytes,"channels",channels,"rate",rate,"frames",frames);
    }
    String id(){return PortableHost.sha256(stringify(fields()));}
    Map<String,Object> json(){var row=fields();row.put("artifact_id",id());return row;}
    static VoiceArtifact from(Map<String,Object> row)throws IOException{
        try{
            if(n(row,"version",0)!=1||!s(row,"format").equals("wav-pcm16le"))throw new IllegalArgumentException();
            var a=new VoiceArtifact(s(row,"text_sha256"),s(row,"profile"),s(row,"engine"),s(row,"recipe"),s(row,"sha256"),
                n(row,"bytes",0),n(row,"channels",0),n(row,"rate",0),n(row,"frames",0));
            if(!a.id().equals(s(row,"artifact_id")))throw new IllegalArgumentException();
            return a;
        }catch(RuntimeException ex){throw new IOException("Invalid voice artifact manifest",ex);}
    }
    static VoiceArtifact describe(String text,String profile,String engine,String recipe,byte[] wav)throws IOException{
        var format=inspect(wav);
        return new VoiceArtifact(PortableHost.sha256(text),profile,engine,recipe,PortableHost.sha256(wav),
                wav.length,format.channels,format.rate,format.frames);
    }
    void verify(byte[] wav)throws IOException{
        if(wav.length!=bytes||!PortableHost.sha256(wav).equals(digest))throw new IOException("Voice bytes do not match manifest");
        var f=inspect(wav);
        if(f.channels!=channels||f.rate!=rate||f.frames!=frames)throw new IOException("Voice format does not match manifest");
    }
    double seconds(){return frames/(double)rate;}
    record Format(int channels,int rate,int frames,int offset,int length){}
    static Format inspect(byte[] wav)throws IOException{
        if(wav.length<44||wav.length>MAX_BYTES||!tag(wav,0,"RIFF")||!tag(wav,8,"WAVE")||u32(wav,4)!=wav.length-8L)
            throw new IOException("Invalid bounded RIFF WAV");
        int channels=0,rate=0,alignment=0,data=-1,length=0;boolean fmt=false;
        for(int at=12;at<wav.length;){
            if(at>wav.length-8)throw new IOException("Truncated WAV chunk");
            long size=u32(wav,at+4),end=at+8L+size,next=end+(size&1);
            if(end>wav.length||next>wav.length)throw new IOException("Truncated WAV chunk data");
            int p=at+8;
            if(tag(wav,at,"fmt ")){
                if(fmt||size<16||u16(wav,p)!=1||u16(wav,p+14)!=16)throw new IOException("Only PCM16 WAV is supported");
                fmt=true;channels=u16(wav,p+2);long r=u32(wav,p+4);alignment=u16(wav,p+12);
                if(channels<1||channels>32||r<8000||r>192000||alignment!=channels*2||u32(wav,p+8)!=r*alignment)
                    throw new IOException("Invalid WAV format");
                rate=(int)r;
            }else if(tag(wav,at,"data")){
                if(data>=0)throw new IOException("Duplicate WAV data");
                data=p;length=(int)size;
            }
            at=(int)next;
        }
        if(!fmt||data<0||length<=0||length%alignment!=0)throw new IOException("Missing or unaligned WAV data");
        return new Format(channels,rate,length/alignment,data,length);
    }
    private static boolean tag(byte[] a,int p,String tag){for(int i=0;i<4;i++)if(a[p+i]!=(byte)tag.charAt(i))return false;return true;}
    private static int u16(byte[] a,int p){return (a[p]&255)|((a[p+1]&255)<<8);}
    private static long u32(byte[] a,int p){return u16(a,p)|((long)u16(a,p+2)<<16);}
}
