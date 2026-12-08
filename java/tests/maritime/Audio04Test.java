package maritime;

import java.util.*;
public class Audio04Test {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        var g=Genome.bytes(new byte[]{3,9,21,32,4});var setting=new Audio04();check(setting.millis()==400,"default");
        for(int ms:Audio04.LENGTHS){var pcm=g.sound(ms);check(pcm.length==2*(22050*ms/1000),"exact length");check(Arrays.equals(pcm,g.sound(ms)),"determinism");check(pcm[0]==0&&pcm[1]==0&&pcm[pcm.length-1]==0&&pcm[pcm.length-2]==0,"fade");check(Material04.spectrum(pcm).getHeight()==96,"spectrogram");}
        setting.change(-1);check(new Audio04().millis()==250,"persistence");
        check(setting.windPercent==65,"default wind volume");
        setting.changeWind(-1);var restored=new Audio04();check(restored.windPercent==60&&restored.millis()==250,"wind volume and duration persistence");
        restored.change(1);check(new Audio04().windPercent==60,"duration change preserves wind volume");
        restored.changeWind(-100);check(new Audio04().windPercent==0,"wind mute");
        System.out.println("All eight audio durations, fades, deterministic waveforms, spectra and independent audio preferences passed.");
    }
}
