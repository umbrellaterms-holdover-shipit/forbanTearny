package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.sound.sampled.*;
import static chatterbox.Json.*;

/** Explicit local TTS profile. No automatic fallback between engines. */
final class Speech {
    static String engine(Map<String,Object> c){return SpeechProfile.engine(c);}
    static Path model(Map<String,Object> c,String engine){return SpeechProfile.model(c,engine);}
    static String piperExecutable(Map<String,Object> c){return SpeechProfile.piperExecutable(c);}
    static int piperSpeaker(Map<String,Object> c){return SpeechProfile.piperSpeaker(c);}
    static String fingerprint(Map<String,Object> c){return SpeechProfile.fingerprint(c);}
    static String description(Map<String,Object> c){return SpeechProfile.description(c);}
    static void requireFile(Path p)throws IOException{if(!Files.isRegularFile(p))throw new IOException("Missing TTS file: "+p);}
    static void validate(Map<String,Object> c)throws IOException{switch(engine(c)){case "mock"->{}case "sapi"->{if(!System.getProperty("os.name").startsWith("Windows"))throw new IOException("Windows SAPI is only available on Windows");}case "piper"->{if(BundledPiper.selected(c))BundledPiper.validate();if(piperExecutable(c).isBlank())throw new IOException("Select piper.exe in Settings");requireFile(Path.of(piperExecutable(c)));requireFile(model(c,"piper"));requireFile(Path.of(model(c,"piper")+".json"));}case "kokoro"->{if(s(c,"sherpa_exe").isBlank()||s(c,"kokoro_bundle").isBlank())throw new IOException("Select Sherpa executable and Kokoro bundle in Settings");requireFile(model(c,"kokoro"));Path bundle=Path.of(s(c,"kokoro_bundle"));requireFile(bundle.resolve("voices.bin"));requireFile(bundle.resolve("tokens.txt"));if(!Files.isDirectory(bundle.resolve("espeak-ng-data")))throw new IOException("Missing Kokoro espeak-ng-data");}default->throw new IOException("Unknown TTS engine: "+engine(c));}}
    static Map<String,Integer> piperVoices(Path model)throws IOException{var c=Json.read(Path.of(model+".json"));var voices=new TreeMap<String,Integer>();if(c.get("speaker_id_map") instanceof Map<?,?> m)for(var e:m.entrySet())if(e.getValue() instanceof Number num)voices.put(e.getKey().toString(),num.intValue());if(voices.isEmpty())for(int i=0;i<Math.max(1,n(c,"num_speakers",1));i++)voices.put("Speaker "+i,i);return voices;}
    static List<String> sapiVoices()throws Exception{var p=new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command","[Console]::OutputEncoding=[Text.Encoding]::UTF8; Add-Type -AssemblyName System.Speech; $s=New-Object System.Speech.Synthesis.SpeechSynthesizer; $s.GetInstalledVoices() | ForEach-Object {$_.VoiceInfo.Name}; $s.Dispose()").redirectErrorStream(true).start();try{if(!p.waitFor(15,TimeUnit.SECONDS))throw new IOException("Voice enumeration timed out");if(p.exitValue()!=0)throw new IOException("Cannot enumerate SAPI voices");return new String(p.getInputStream().readAllBytes(),StandardCharsets.UTF_8).lines().map(String::strip).filter(x->!x.isBlank()).toList();}finally{if(p.isAlive())p.destroyForcibly();}}
    static void render(Map<String,Object> c,String q,Path output)throws Exception{validate(c);if(Files.exists(output))return;Files.createDirectories(output.getParent());Path temp=Files.createTempFile(output.getParent(),"speech-",".wav");Path log=Files.createTempFile(output.getParent(),"tts-",".tmp");try{
        if(engine(c).equals("mock")){byte[] samples=new byte[24000*2];try(var a=new AudioInputStream(new ByteArrayInputStream(samples),new AudioFormat(24000,16,1,true,false),24000)){AudioSystem.write(a,AudioFileFormat.Type.WAVE,temp.toFile());}}
        else{var args=new ArrayList<String>();boolean stdin=false;switch(engine(c)){
            case "piper"->{args.addAll(List.of(piperExecutable(c),"--model",model(c,"piper").toString(),"--speaker",Integer.toString(piperSpeaker(c)),"--output_file",temp.toString()));stdin=true;}
            case "kokoro"->{Path bundle=Path.of(s(c,"kokoro_bundle")).toAbsolutePath();args.addAll(List.of(s(c,"sherpa_exe"),"--kokoro-model="+model(c,"kokoro"),"--kokoro-voices="+bundle.resolve("voices.bin"),"--kokoro-tokens="+bundle.resolve("tokens.txt"),"--kokoro-data-dir="+bundle.resolve("espeak-ng-data"),"--sid="+n(c,"speaker_id",0),"--num-threads=2","--output-filename="+temp));if(Files.isRegularFile(bundle.resolve("lexicon-us-en.txt"))&&Files.isRegularFile(bundle.resolve("lexicon-zh.txt")))args.add("--kokoro-lexicon="+bundle.resolve("lexicon-us-en.txt")+","+bundle.resolve("lexicon-zh.txt"));args.add(q);}
            case "sapi"->{args.addAll(List.of("powershell.exe","-NoProfile","-NonInteractive","-Command","Add-Type -AssemblyName System.Speech; $s=New-Object System.Speech.Synthesis.SpeechSynthesizer; if($env:CB_VOICE){$s.SelectVoice($env:CB_VOICE)}; $s.SetOutputToWaveFile($env:CB_WAV); $s.Speak($env:CB_TEXT); $s.Dispose()"));}
        }var pb=new ProcessBuilder(args);if(engine(c).equals("piper")&&BundledPiper.selected(c))pb.directory(BundledPiper.root().toFile());pb.environment().put("CB_WAV",temp.toString());pb.environment().put("CB_TEXT",q);pb.environment().put("CB_VOICE",s(c,"sapi_voice"));pb.redirectErrorStream(true);pb.redirectOutput(log.toFile());Process p=pb.start();try{try(var out=p.getOutputStream()){if(stdin)out.write((q.replace('\n',' ').replace('\r',' ') +"\n").getBytes(StandardCharsets.UTF_8));}if(!p.waitFor(90,TimeUnit.SECONDS))throw new IOException("TTS timed out");if(p.exitValue()!=0)throw new IOException("TTS failed ("+engine(c)+", exit "+p.exitValue()+"). Verify the executable and selected model/voice.");}finally{if(p.isAlive())p.destroyForcibly();}}
        try(var a=AudioSystem.getAudioInputStream(temp.toFile())){if(a.getFrameLength()<=0)throw new IOException("Empty speech audio");}Files.move(temp,output,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }finally{Files.deleteIfExists(temp);Files.deleteIfExists(log);}}
}
