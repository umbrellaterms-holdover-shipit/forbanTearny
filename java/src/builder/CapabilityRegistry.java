package builder;

import capabilities.*;
import java.util.*;

/** Curated semantics for the supported node kinds. */
public final class CapabilityRegistry {
    private CapabilityRegistry(){}
    public record Card(String category,String symbol,String summary,String timing,String configuration,String output){}
    public static Card card(BuilderProject.Kind kind){
        return switch(kind){
            case SLIDER -> new Card("Controls","javax.swing.JSlider","Emits a selected number.","EDT; change and startup","20–12000 initial value","Number");
            case BUTTON -> new Card("Controls","javax.swing.JButton","Emits configured number when clicked.","EDT; action","0–12000","Number");
            case CONSTANT -> new Card("Data","generated literal","Emits one configured number.","Startup","0–12000","Number");
            case CLOCK -> new Card("Time","javax.swing.Timer","Emits increasing tick counts, not elapsed time.","EDT; coalescing timer","20–10000 ms","Tick count");
            case WORKER -> new Card("Time","DispatchQueue","Passes number across a bounded serial worker boundary.","Shared two-thread pool; FIFO, drop newest","16 waiting entries","Number");
            case DELAY -> new Card("Time","DispatchQueue / ScheduledThreadPoolExecutor","Delays each queued number before forwarding it. Delay is a minimum, not a deadline.","Serial delayed FIFO; drop newest","20–10000 ms; 8 waiting entries","Number");
            case OFFSET -> new Card("Math","Java addition","Adds an integer to the input.","On input","0–12000","Number");
            case GAIN -> new Card("Math","Java multiplication","Multiplies input by percentage / 100.","On input","0–1000 percent","Number");
            case CUSTOM -> new Card("Code","UserFunctions.transform(double)","Calls trusted handwritten code in project.","Serial worker; on input","Implement src/UserFunctions.java","Number");
            case OSCILLATOR -> new Card("Audio","NativeTones.mix","Renders 1024 stereo frames; preserves phase. No playback.","Serial worker; on input","20–12000 Hz; amplitude .7","PCM 44.1 kHz");
            case PCM_RMS -> new Card("Audio","CapabilityRegistry.rms","Root mean square over PCM samples.","Serial worker; on input","No configuration","Linear amplitude");
            case PCM_PITCH -> new Card("Audio","NativeSignal.pitch","Estimates pitch using at most 4096 mono frames. Fails on undetected pitch.","Serial worker; on input","65–1500 Hz detected range","Hz");
            case KEFLEX -> new Card("Genetics","NativeKeflex.ingest / random","Ingests numeric text into built-in genome and draws one value. Independent evolving state.","Serial worker; on input","Built-in sample; reset on restart","Number in [0,1)");
            case GL_VIEWPORT -> new Card("Graphics","shared.NativeScene.run","Real OpenGL 3.3 cube in a separate GLFW window. Input sets angular velocity; output counts swaps.","GLFW on child main thread; Swing controls on EDT","Input milliradians/sec; clamped ±12000; local LWJGL/JOML required","Rendered frame count");
            case WAVEFORM -> new Card("Visualization","Generated Swing Waveform","Draws first channel of incoming PCM.","EDT paint after input","Bounds","Visual output");
            case NUMBER -> new Card("Visualization","javax.swing.JLabel","Shows number to two decimals.","EDT; on input","Bounds","Visual output");
        };
    }
    public static double rms(NativeAudio.Clip clip){
        double sum=0;float[] values=clip.samples();for(float v:values)sum+=(double)v*v;
        return values.length==0?0:Math.sqrt(sum/values.length);
    }
    public static double pitch(NativeAudio.Clip clip){
        int frames=Math.min(4096,clip.frames());if(frames<16)throw new IllegalArgumentException("Pitch requires at least 16 frames");
        double[] mono=new double[frames];for(int i=0;i<frames;i++){
            int at=i*clip.channels();mono[i]=clip.channels()==1?clip.samples()[at]:(clip.samples()[at]+(double)clip.samples()[at+1])*.5;
        }
        Double hz=NativeSignal.pitch(mono,clip.rate()).hz();
        if(hz==null)throw new IllegalArgumentException("No periodic pitch detected");return hz;
    }
}
