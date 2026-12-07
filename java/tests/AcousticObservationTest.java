package capabilities;

public final class AcousticObservationTest {
    public static void main(String[] args) {
        int rate = 22050, frames = 2048;

        // ===== Fixture 1: sine tone 220 Hz stereo =====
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
        if (toneObs.features().spectralCentroidHz() == null) throw new AssertionError("Spectral centroid available");
        Double pitch = toneObs.features().pitchHz();
        if (pitch == null || Math.abs(pitch - 220) > 10) throw new AssertionError("Pitch 220 Hz, got "+pitch);
        if (toneObs.controls().frequency() < 20 || toneObs.controls().frequency() > 12000) throw new AssertionError("Freq bounds");
        if (toneObs.controls().gain() <= 0) throw new AssertionError("Gain>0 for tone");
        double pan = toneObs.controls().pan();
        if (pan < 0 || pan > 1) throw new AssertionError("Pan [0,1]");

        // ===== Fixture 2: silence =====
        float[] silentSamples = new float[frames * 2];
        NativeAudio.Clip silentClip = new NativeAudio.Clip(silentSamples, rate, 2);
        AcousticObservation.Observation silentObs = AcousticObservation.observe(silentClip);
        if (!silentObs.features().silence()) throw new AssertionError("Silent detected");
        if (silentObs.controls().gain() != 0.0) throw new AssertionError("Silence gain 0");
        // centroid may be null or low value; not required to be null

        // ===== Fixture 3: mono 440 Hz =====
        float[] monoSamples = new float[frames];
        for (int i = 0; i < frames; i++) {
            monoSamples[i] = (float)(0.3 * Math.sin(2*Math.PI*440*i/(double)rate));
        }
        NativeAudio.Clip monoClip = new NativeAudio.Clip(monoSamples, rate, 1);
        AcousticObservation.Observation monoObs = AcousticObservation.observe(monoClip);
        if (monoObs.features().silence()) throw new AssertionError("Mono not silent");
        if (monoObs.features().spectralCentroidHz() == null) throw new AssertionError("Mono centroid available");
        Double monoPitch = monoObs.features().pitchHz();
        if (monoPitch == null || Math.abs(monoPitch - 440) > 20) throw new AssertionError("Mono pitch 440");

        // ===== Fixture 4: very quiet -> silence =====
        float[] quietSamples = new float[frames * 2];
        for (int i = 0; i < frames; i++) {
            double s = 0.005 * Math.sin(2*Math.PI*100*i/(double)rate);
            quietSamples[2*i] = (float)s;
            quietSamples[2*i+1] = (float)s;
        }
        NativeAudio.Clip quietClip = new NativeAudio.Clip(quietSamples, rate, 2);
        AcousticObservation.Observation quietObs = AcousticObservation.observe(quietClip);
        if (!quietObs.features().silence()) throw new AssertionError("Quiet->silence");

        // ===== Fixture 5: null clip =====
        try {
            AcousticObservation.observe(null);
            throw new AssertionError("Expected NPE");
        } catch (NullPointerException e) { /* ok */ }

        // ===== Fixture 6: empty clip (0 frames) =====
        NativeAudio.Clip emptyClip = new NativeAudio.Clip(new float[0], rate, 2);
        AcousticObservation.Observation emptyObs = AcousticObservation.observe(emptyClip);
        if (!emptyObs.features().silence()) throw new AssertionError("Empty clip silence");
        if (emptyObs.features().rms() != 0.0) throw new AssertionError("Empty clip RMS 0");
        if (emptyObs.features().pitchHz() != null) throw new AssertionError("Empty clip pitch null");
        if (emptyObs.features().spectralCentroidHz() != null) throw new AssertionError("Empty clip centroid null");
        if (Math.abs(emptyObs.controls().frequency() - 220.0) > 1e-9) throw new AssertionError("Empty clip default freq 220");
        if (emptyObs.controls().gain() != 0.0) throw new AssertionError("Empty clip gain 0");
        if (Math.abs(emptyObs.controls().pan() - 0.5) > 1e-9) throw new AssertionError("Empty clip default pan 0.5");

        // ===== Fixture 7: nonfinite/out-of-range samples =====
        float[] badSamples = {0.5f, Float.NaN, 1.5f, -2.0f, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
        NativeAudio.Clip badClip = new NativeAudio.Clip(badSamples, rate, 1);
        AcousticObservation.Observation badObs = AcousticObservation.observe(badClip);
        if (badObs.features().silence()) throw new AssertionError("Nonfinite clip not silent");
        if (!Double.isFinite(badObs.features().rms()) || badObs.features().rms() <= 0) throw new AssertionError("Finite positive RMS");
        // Expected normalized samples: 0.5, 0, 1.0, -1.0, 0, 0 => RMS = sqrt((0.25+0+1+1+0+0)/6) = sqrt(2.25/6) = 0.612...
        double expectedRms = Math.sqrt((0.5*0.5 + 0 + 1.0*1.0 + (-1.0)*(-1.0) + 0 + 0) / 6.0);
        if (Math.abs(badObs.features().rms() - expectedRms) > 1e-6) throw new AssertionError("Nonfinite RMS correct");

        // ===== Fixture 8: very short clip (1 frame stereo) =====
        float[] shortSamples = {0.2f, 0.3f};
        NativeAudio.Clip shortClip = new NativeAudio.Clip(shortSamples, rate, 2);
        AcousticObservation.Observation shortObs = AcousticObservation.observe(shortClip);
        if (shortObs.features().silence()) throw new AssertionError("Short clip not silent");
        if (shortObs.features().pitchHz() != null) throw new AssertionError("Short clip pitch null");
        if (shortObs.features().spectralCentroidHz() != null) throw new AssertionError("Short clip centroid null");
        double shortRms = Math.sqrt((0.2*0.2 + 0.3*0.3)/2.0);
        if (Math.abs(shortObs.features().rms() - shortRms) > 1e-6) throw new AssertionError("Short clip RMS");
        if (Math.abs(shortObs.controls().frequency() - 220.0) > 1e-9) throw new AssertionError("Short clip default freq");
        if (shortObs.controls().gain() != 1.0) throw new AssertionError("Short clip gain clamped to 1.0"); // rms*10 >1
        if (Math.abs(shortObs.controls().pan() - 0.5) > 1e-9) throw new AssertionError("Short clip default pan");

        // ===== Fixture 9: long clip (>MAX_SPECTRUM_FRAMES) =====
        int longFrames = 40000; // > 32768
        float[] longSamples = new float[longFrames];
        for (int i = 0; i < longFrames; i++) {
            longSamples[i] = (float)(0.4 * Math.sin(2*Math.PI*440*i/(double)rate));
        }
        NativeAudio.Clip longClip = new NativeAudio.Clip(longSamples, rate, 1);
        AcousticObservation.Observation longObs = AcousticObservation.observe(longClip);
        if (longObs.features().silence()) throw new AssertionError("Long clip not silent");
        Double longPitch = longObs.features().pitchHz();
        if (longPitch == null || Math.abs(longPitch - 440) > 20) throw new AssertionError("Long clip pitch 440, got "+longPitch);
        if (longObs.features().spectralCentroidHz() == null) throw new AssertionError("Long clip centroid available");
        if (longObs.controls().frequency() < 20 || longObs.controls().frequency() > 12000) throw new AssertionError("Long freq bounds");
        if (longObs.controls().gain() <= 0) throw new AssertionError("Long clip gain>0");

        // ===== Fixture 10: known tone 1000 Hz =====
        float[] tone1kSamples = new float[frames * 2];
        for (int i = 0; i < frames; i++) {
            double t = i / (double) rate;
            double s = 0.4 * Math.sin(2 * Math.PI * 1000 * t);
            tone1kSamples[2*i] = (float)s;
            tone1kSamples[2*i+1] = (float)s;
        }
        NativeAudio.Clip tone1kClip = new NativeAudio.Clip(tone1kSamples, rate, 2);
        AcousticObservation.Observation tone1kObs = AcousticObservation.observe(tone1kClip);
        if (tone1kObs.features().silence()) throw new AssertionError("1kHz not silent");
        Double pitch1k = tone1kObs.features().pitchHz();
        if (pitch1k == null || Math.abs(pitch1k - 1000) > 30) throw new AssertionError("Pitch 1000 Hz, got "+pitch1k);

        // ===== Controls validation: NaN checks (existing) =====
        try { new AcousticObservation.Controls(Double.NaN, 0.5, 0.5); throw new AssertionError("NaN freq"); }
        catch (IllegalArgumentException e) { /* ok */ }
        try { new AcousticObservation.Controls(1, Double.NaN, 0.5); throw new AssertionError("NaN gain"); }
        catch (IllegalArgumentException e) { /* ok */ }
        try { new AcousticObservation.Controls(1, 0.5, Double.NaN); throw new AssertionError("NaN pan"); }
        catch (IllegalArgumentException e) { /* ok */ }

        // ===== Controls validation: out-of-range =====
        // frequency < 20
        try { new AcousticObservation.Controls(0.0, 0.5, 0.5); throw new AssertionError("Freq too low"); }
        catch (IllegalArgumentException e) { /* ok */ }
        // frequency > 12000
        try { new AcousticObservation.Controls(20000.0, 0.5, 0.5); throw new AssertionError("Freq too high"); }
        catch (IllegalArgumentException e) { /* ok */ }
        // gain < 0
        try { new AcousticObservation.Controls(220, -0.1, 0.5); throw new AssertionError("Gain negative"); }
        catch (IllegalArgumentException e) { /* ok */ }
        // gain > 1
        try { new AcousticObservation.Controls(220, 1.1, 0.5); throw new AssertionError("Gain >1"); }
        catch (IllegalArgumentException e) { /* ok */ }
        // pan < 0
        try { new AcousticObservation.Controls(220, 0.5, -0.1); throw new AssertionError("Pan negative"); }
        catch (IllegalArgumentException e) { /* ok */ }
        // pan > 1
        try { new AcousticObservation.Controls(220, 0.5, 1.1); throw new AssertionError("Pan >1"); }
        catch (IllegalArgumentException e) { /* ok */ }
        // boundary values (should succeed)
        new AcousticObservation.Controls(20.0, 0.0, 0.0);
        new AcousticObservation.Controls(12000.0, 1.0, 1.0);

        System.out.println("All AcousticObservationTest checks passed");
    }
}