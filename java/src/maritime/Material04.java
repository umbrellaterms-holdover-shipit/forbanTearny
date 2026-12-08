package maritime;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Names and actual tuning-fork spectra; no dependency or additional file scan. */
final class Material04 implements AutoCloseable {
    static final String[] EMOTIONS=("happy angry anxious calm cheerful curious solemn hopeful joyful tender melancholy jealous proud shy brave weary peaceful restless ecstatic lonely serene bitter startled amused grateful nervous playful eager wistful dreamy gloomy patient furious excited timid relieved content fond grumpy delighted worried surprised bored bashful moody radiant pensive gentle mournful").split(" ");
    static final String[] NAMES=("smith baker carpenter fletcher potter miller taylor cooper mason fisher cook hunter weaver farmer brewer wright shepherd archer turner clark walker porter reed stone wood bell green brown white black gray fox wolfe finch rose king knight lane hill brook ford west east frost snow lake ash field moore shaw grant hayes watts young price ward cross banks wells rivers accountant architect engineer doctor nurse teacher librarian sailor captain pilot physicist artist musician writer poet dancer designer programmer mechanic electrician plumber painter gardener florist surveyor scientist analyst astronomer geologist biologist chemist dentist pharmacist surgeon therapist tailor jeweler barber butcher merchant grocer cashier lawyer judge historian translator editor reporter photographer conductor composer sculptor actor director paramedic courier driver technician researcher cartographer shipwright locksmith beekeeper botanist welder roofer miner stonemason astronomer").split(" ");
    static String name(Genome g){
        long a=Long.parseUnsignedLong(g.hash.substring(0,16),16),b=Long.parseUnsignedLong(g.hash.substring(16,32),16);
        return EMOTIONS[(int)Long.remainderUnsigned(a,EMOTIONS.length)]+"-"+NAMES[(int)Long.remainderUnsigned(b,NAMES.length)];
    }
    final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"material-spectra");t.setDaemon(true);return t;});
    final LinkedHashMap<String,BufferedImage> cache=new LinkedHashMap<>(64,.75f,true);
    Future<BufferedImage> pending;String pendingHash;
    final Set<String> failed=new HashSet<>();
    BufferedImage image(Genome g,int millis){
        String key=g.hash+":"+millis;
        if(pending!=null&&pending.isDone()){
            try{cache.put(pendingHash,pending.get());while(cache.size()>128)cache.remove(cache.keySet().iterator().next());}
            catch(InterruptedException e){Thread.currentThread().interrupt();}
            catch(ExecutionException e){failed.add(pendingHash);System.err.println("Spectrogram failed: "+e.getCause());}
            pending=null;pendingHash=null;
        }
        var image=cache.get(key);
        if(image==null&&pending==null&&!failed.contains(key)){pendingHash=key;pending=worker.submit(()->spectrum(g.sound(millis)));}
        return image;
    }
    static BufferedImage spectrum(byte[] pcm){return MaterialSpectrum.render(pcm);}
    public void close(){worker.shutdownNow();}
}
