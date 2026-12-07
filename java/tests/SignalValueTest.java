package capabilities;

import java.util.*;

public class SignalValueTest {
    public static void main(String[] args) {
        testValidConstruction();
        testInvalidShape();
        testNonFinite();
        testMaxSamples();
        testDefensiveCopy();
        testFromClipRoundTrip();
        testToClipInvalidMetadata();
        testToClipInvalidDimensions();
        testMetadataPreserved();
        System.out.println("All SignalValue tests passed.");
    }

    static void testValidConstruction() {
        int[] shape = {3, 2};
        float[] data = {0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f};
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("unit", "amplitude");
        SignalValue sv = new SignalValue(shape, data, meta);
        assert Arrays.equals(sv.shape(), shape) : "shape mismatch";
        assert Arrays.equals(sv.data(), data) : "data mismatch";
        assert sv.metadata().equals(meta) : "metadata mismatch";
    }

    static void testInvalidShape() {
        try {
            new SignalValue(new int[0], new float[0], Map.of());
            assert false : "should reject empty shape";
        } catch (IllegalArgumentException e) { /* expected */ }

        try {
            new SignalValue(new int[]{-1, 2}, new float[2], Map.of());
            assert false : "should reject negative dimension";
        } catch (IllegalArgumentException e) { /* expected */ }

        try {
            new SignalValue(new int[]{2, 3}, new float[5], Map.of());
            assert false : "should reject product mismatch";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testNonFinite() {
        try {
            new SignalValue(new int[]{2}, new float[]{1.0f, Float.NaN}, Map.of());
            assert false : "should reject NaN";
        } catch (IllegalArgumentException e) { /* expected */ }

        try {
            new SignalValue(new int[]{2}, new float[]{1.0f, Float.POSITIVE_INFINITY}, Map.of());
            assert false : "should reject Inf";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testMaxSamples() {
        int big = SignalValue.MAX_SAMPLES + 1;
        try {
            new SignalValue(new int[]{big}, new float[big], Map.of());
            assert false : "should reject exceeding max samples";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testDefensiveCopy() {
        int[] shape = {2, 1};
        float[] data = {0.1f, 0.2f};
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("key", "value");
        SignalValue sv = new SignalValue(shape, data, meta);
        shape[0] = 99;
        data[0] = 99f;
        meta.put("key", "changed");
        assert Arrays.equals(sv.shape(), new int[]{2, 1}) : "shape should be copied";
        assert Arrays.equals(sv.data(), new float[]{0.1f, 0.2f}) : "data should be copied";
        assert sv.metadata().get("key").equals("value") : "metadata should be copied";
    }

    static void testFromClipRoundTrip() {
        int rate = 22050;
        int channels = 1;
        int frames = 100;
        float[] samples = new float[frames];
        for (int i = 0; i < frames; i++) samples[i] = (float) Math.sin(2 * Math.PI * 220 * i / rate);
        NativeAudio.Clip clip = new NativeAudio.Clip(samples, rate, channels);
        SignalValue sv = SignalValue.fromClip(clip);
        NativeAudio.Clip round = SignalValue.toClip(sv);
        assert Arrays.equals(round.samples(), clip.samples()) : "samples differ after round trip";
        assert round.rate() == clip.rate() : "rate differs";
        assert round.channels() == clip.channels() : "channels differ";
        assert round.frames() == clip.frames() : "frames differ";
    }

    static void testToClipInvalidMetadata() {
        SignalValue sv = new SignalValue(new int[]{10, 1}, new float[10], Map.of("unit", "amplitude"));
        try {
            SignalValue.toClip(sv);
            assert false : "should reject missing rate";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testToClipInvalidDimensions() {
        SignalValue sv = new SignalValue(new int[]{10, 1, 1}, new float[10], Map.of("rate", "22050"));
        try {
            SignalValue.toClip(sv);
            assert false : "should reject 3D shape";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testMetadataPreserved() {
        NativeAudio.Clip clip = new NativeAudio.Clip(new float[100], 44100, 2);
        SignalValue sv = SignalValue.fromClip(clip);
        Map<String, String> meta = sv.metadata();
        assert meta.get("unit").equals("amplitude") : "unit missing";
        assert meta.get("dim0").equals("samples") : "dim0 missing";
        assert meta.get("dim1").equals("channels") : "dim1 missing";
        assert meta.get("rate").equals("44100") : "rate missing";
    }
}
