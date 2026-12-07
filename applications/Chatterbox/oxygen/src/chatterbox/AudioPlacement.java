package chatterbox;

import java.io.IOException;
import java.util.*;
import static chatterbox.ExecutionPlacement.*;

/** Passive session admission over the common execution profile. No probing, wake or dispatch.
 * FIELD/MIX select the computation site, AUDIO_ARTIFACT selects a transfer operation.
 * Split field/mix is refused until a verified scene transport exists. */
final class AudioPlacement {
    static final int PCM_WIRE_BITS_PER_SECOND=1932*50*8;
    static final long MAX_SESSION_BYTES=512L*1024*1024;
    enum Encoding { NONE, PCM_REFERENCE, OPUS }
    record Options(int seconds,boolean synthesize,boolean fetchArtifact,boolean authorizeRemote,
                   boolean authorizeWake,Encoding encoding,int maxBitrate,long maxSessionBytes){
        Options{
            Objects.requireNonNull(encoding);
            if(seconds<1||seconds>3600||maxBitrate<0||maxBitrate>2_000_000||
                maxSessionBytes<0||maxSessionBytes>MAX_SESSION_BYTES)
                throw new IllegalArgumentException("Invalid audio session limits");
        }
    }
    record Pair(Estimate local,Estimate server){
        Pair{Objects.requireNonNull(local);Objects.requireNonNull(server);}
    }
    record Facts(Pair field,Pair mix,Pair synthesis,Pair artifact,int verifiedStreamBitrate,
                 boolean sceneBridgeAvailable){
        Facts{
            Objects.requireNonNull(field);Objects.requireNonNull(mix);
            Objects.requireNonNull(synthesis);Objects.requireNonNull(artifact);
            if(verifiedStreamBitrate<0||verifiedStreamBitrate>2_000_000)
                throw new IllegalArgumentException("Invalid verified wire bitrate");
        }
    }
    record Plan(Decision field,Decision mix,Decision synthesis,Decision artifact,
                long transferBytes,long localMemoryBytes,String refusal){
        boolean available(){return refusal.isEmpty();}
    }
    private static final Estimate ABSENT=new Estimate(Candidate.unavailable("audio adapter unavailable"),0,0,false);
    private static final Decision NOT_NEEDED=new Decision(null,"not requested");
    private static Estimate restricted(Estimate e,Site site,Options o){
        if(e.candidate().paid())return new Estimate(Candidate.unavailable("paid audio not supported by this adapter"),0,0,false);
        if((site==Site.SERVER||e.candidate().usesNetwork())&&!o.authorizeRemote())return ABSENT;
        if(e.wakeRequired()&&!o.authorizeWake())return ABSENT;
        return e;
    }
    private static Decision chooseAudio(Profile profile,Capability cap,Conditions env,Pair pair,Options o){
        var scoped=new Conditions(env.link(),env.foreground(),env.explicitlyAuthorizeWake()&&o.authorizeWake(),false,env.availableLocalMemory());
        return choose(profile.rules().get(cap),scoped,restricted(pair.local(),Site.LOCAL,o),restricted(pair.server(),Site.SERVER,o));
    }
    private static Estimate selected(Pair p,Decision d){return d.site()==Site.LOCAL?p.local():p.server();}
    private static Plan fail(Decision f,Decision m,Decision s,Decision a,String why){
        return new Plan(f,m,s,a,0,0,why);
    }
    static Plan plan(Profile profile,Conditions env,Facts facts,Options options){
        var f=chooseAudio(profile,Capability.FIELD,env,facts.field(),options);
        var m=chooseAudio(profile,Capability.MIX,env,facts.mix(),options);
        var s=options.synthesize()?chooseAudio(profile,Capability.SYNTHESIS,env,facts.synthesis(),options):NOT_NEEDED;
        var a=options.fetchArtifact()?chooseAudio(profile,Capability.AUDIO_ARTIFACT,env,facts.artifact(),options):NOT_NEEDED;
        if(!f.available())return fail(f,m,s,a,"Field: "+f.reason());
        if(!m.available())return fail(f,m,s,a,"Mix: "+m.reason());
        if(options.synthesize()&&!s.available())return fail(f,m,s,a,"Synthesis: "+s.reason());
        if(options.fetchArtifact()&&!a.available())return fail(f,m,s,a,"Artifact: "+a.reason());
        if(f.site()!=m.site()&&!facts.sceneBridgeAvailable())
            return fail(f,m,s,a,"Split field/mix scene transport unavailable");
        long transfer=0,memory=0;
        try{
            var decisions=List.of(f,m,s,a);
            var pairs=List.of(facts.field(),facts.mix(),facts.synthesis(),facts.artifact());
            for(int i=0;i<decisions.size();i++){
                var d=decisions.get(i);if(!d.available())continue;
                var e=selected(pairs.get(i),d);
                if(d.site()==Site.SERVER||e.candidate().usesNetwork())transfer=Math.addExact(transfer,e.transferBytes());
                if(d.site()==Site.LOCAL)memory=Math.addExact(memory,e.memoryBytes());
            }
            if(m.site()==Site.SERVER){
                int bitrate=facts.verifiedStreamBitrate();
                if(options.encoding()==Encoding.NONE||bitrate<=0||bitrate>options.maxBitrate()||
                    options.encoding()==Encoding.PCM_REFERENCE&&bitrate<PCM_WIRE_BITS_PER_SECOND)
                    return fail(f,m,s,a,"Verified stream bitrate unavailable or exceeds allowance");
                // Mix adapter estimate must include the entire expected stream, not just startup.
                long streamBytes=(Math.multiplyExact((long)bitrate,options.seconds())+7)/8;
                if(selected(facts.mix(),m).transferBytes()<streamBytes)
                    return fail(f,m,s,a,"Mix estimate excludes full session stream");
            }else if(options.encoding()!=Encoding.NONE)
                return fail(f,m,s,a,"Local mix does not require a remote stream");
        }catch(ArithmeticException overflow){return fail(f,m,s,a,"Audio resource estimate overflow");}
        if(transfer>options.maxSessionBytes())return fail(f,m,s,a,"Combined audio transfer exceeds session allowance");
        if(memory>env.availableLocalMemory())return fail(f,m,s,a,"Combined local audio memory exceeds availability");
        return new Plan(f,m,s,a,transfer,memory,"");
    }
    /** Guard a known local adapter without binding it to the location of the knowledge replica. */
    static void requireLocal(Profile profile,Capability capability,Conditions env,long memory)throws IOException{
        if(capability!=Capability.FIELD&&capability!=Capability.MIX&&capability!=Capability.SYNTHESIS)
            throw new IllegalArgumentException("Not a local audio compute capability");
        var local=new Estimate(new Candidate(true,false,false,""),0,memory,false);
        var d=choose(profile.rules().get(capability),env,local,ABSENT);
        if(!d.available()||d.site()!=Site.LOCAL)throw new IOException("Local audio placement unavailable: "+d.reason());
    }
}
