package capabilities;

public final class AcousticObservationTest {
    public static void main(String[] args) {
        int rate = 22050, frames = 2048;
        // Fixture 1: sine tone 220 Hz stereo
        float[] toneSamples = new float[frames * 2];
        for (int i = 0; i < frames; i++) {
            double t = i / (double) rate;
            double s = 0.5 * Math.sin(2 * Math.PI * 220 * t);
            toneSamples[2*i] = (float)s;
            toneSamples[2*i+1] = (float)s;
        }
        NativeAudio.Clip toneClip = new NativeAudio.Clip(toneSamples, rate, 2);
        AcousticObservation.Observation toneObs = AcousticObservation.observe(toneClip);
        if (toneObs.features().silence()) throw new AssertionError("Tone not silent");
        if (toneObs.features().rms() <= 0) throw new AssertionError("RMS>0");
        Double pitch = toneObs.features().pitchHz();
        if (pitch == null || Math.abs(pitch - 220) > 10) throw new AssertionError("Pitch 220 Hz, got "+pitch);
        if (toneObs.controls().frequency() < 20 || toneObs.controls().frequency() > 12000) throw new AssertionError("Freq bounds");
        if (toneObs.controls().gain() <= 0) throw new AssertionError("Gain>0 for tone");
        double pan = toneObs.controls().pan();
        if (pan < 0 || pan > 1) throw new AssertionError("Pan [0,1]");

        // Fixture 2: silence
        float[] silentSamples = new float[frames * 2];
        NativeAudio.Clip silentClip = new NativeAudio.Clip(silentSamples, rate, 2);
        AcousticObservation.Observation silentObs = AcousticObservation.observe(silentClip);
        if (!silentObs.features().silence()) throw new AssertionError("Silent detected");
        if (silentObs.controls().gain() != 0.0) throw new AssertionError("Silence gain 0");

        // Fixture 3: mono 440 Hz
        float[] monoSamples = new float[frames];
        for (int i = 0; i < frames; i++) {
            monoSamples[i] = (float)(0.3 * Math.sin(2*Math.PI*440*i/(double)rate));
        }
        NativeAudio.Clip monoClip = new NativeAudio.Clip(monoSamples, rate, 1);
        AcousticObservation.Observation monoObs = AcousticObservation.observe(monoClip);
        if (monoObs.features().silence()) throw new AssertionError("Mono not silent");
        Double monoPitch = monoObs.features().pitchHz();
        if (monoPitch == null || Math.abs(monoPitch - 440) > 20) throw new AssertionError("Mono pitch 440");

        // Fixture 4: very quiet -> silence
        float[] quietSamples = new float[frames * 2];
        for (int i = 0; i < frames; i++) {
            double s = 0.005 * Math.sin(2*Math.PI*100*i/(double)rate);
            quietSamples[2*i] = (float)s;
            quietSamples[2*i+1] = (float)s;
        }
        NativeAudio.Clip quietClip = new NativeAudio.Clip(quietSamples, rate, 2);
        AcousticObservation.Observation quietObs = AcousticObservation.observe(quietClip);
        if (!quietObs.features().silence()) throw new AssertionError("Quiet->silence");

        // Fixture 5: null clip
        try {
            AcousticObservation.observe(null);
            throw new AssertionError("Expected NPE");
        } catch (NullPointerException e) { /* ok */ }

        // Controls validation
        try { new AcousticObservation.Controls(Double.NaN, 0.5, 0.5); throw new AssertionError("NaN freq"); }
        catch (IllegalArgumentException e) { /* ok */ }
        try { new AcousticObservation.Controls(1, Double.NaN, 0.5); throw new AssertionError("NaN gain"); }
        catch (IllegalArgumentException e) { /* ok */ }
        try { new AcousticObservation.Controls(1, 0.5, Double.NaN); throw new AssertionError("NaN pan"); }
        catch (IllegalArgumentException e) { /* ok */ }

        System.out.println("All AcousticObservationTest checks passed");
    }
}
