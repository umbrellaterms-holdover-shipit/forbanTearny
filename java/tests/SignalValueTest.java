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

    static void testOverflowRejection() {
        try {
            new SignalValue(new int[]{65536, 65536, 1}, new float[0], Map.of("k", "v"));
            assert false : "should reject overflow shape";
        } catch (IllegalArgumentException e) { /* expected */ }
        try {
            new SignalValue(new int[]{65536, 65536, 2}, new float[0], Map.of("k", "v"));
            assert false : "should reject overflow shape 2";
        } catch (IllegalArgumentException e) { /* expected */ }
        try {
            new SignalValue(new int[]{46340, 46341}, new float[1], Map.of());
            assert false : "should reject overflow product";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testRankBound() {
        try {
            new SignalValue(new int[]{1, 1, 1, 1, 1, 1, 1}, new float[1], Map.of());
            assert false : "should reject rank > MAX_RANK";
        } catch (IllegalArgumentException e) { /* expected */ }
        new SignalValue(new int[]{1, 1, 1, 1, 1, 1}, new float[1], Map.of());
    }

    static void testMetadataSizeBound() {
        Map<String, String> bigMeta = new LinkedHashMap<>();
        for (int i = 0; i < 101; i++) bigMeta.put("k" + i, "v");
        try {
            new SignalValue(new int[]{1}, new float[1], bigMeta);
            assert false : "should reject metadata > MAX_METADATA_ENTRIES";
        } catch (IllegalArgumentException e) { /* expected */ }
        Map<String, String> nullKey = new LinkedHashMap<>();
        nullKey.put(null, "v");
        try {
            new SignalValue(new int[]{1}, new float[1], nullKey);
            assert false : "should reject null key";
        } catch (IllegalArgumentException e) { /* expected */ }
        Map<String, String> nullVal = new LinkedHashMap<>();
        nullVal.put("k", null);
        try {
            new SignalValue(new int[]{1}, new float[1], nullVal);
            assert false : "should reject null value";
        } catch (IllegalArgumentException e) { /* expected */ }
        Map<String, String> emptyKey = new LinkedHashMap<>();
        emptyKey.put("", "v");
        try {
            new SignalValue(new int[]{1}, new float[1], emptyKey);
            assert false : "should reject empty key";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testNonAudioUnitRejection() {
        SignalValue sv = new SignalValue(new int[]{10, 1}, new float[10], Map.of("rate", "44100", "unit", "frequency"));
        try {
            SignalValue.toClip(sv);
            assert false : "should reject non-amplitude unit";
        } catch (IllegalArgumentException e) { /* expected */ }
        sv = new SignalValue(new int[]{10, 1}, new float[10], Map.of("rate", "44100", "unit", "amplitude", "dim1", "channels"));
        try {
            SignalValue.toClip(sv);
            assert false : "should reject missing dim0";
        } catch (IllegalArgumentException e) { /* expected */ }
        sv = new SignalValue(new int[]{10, 1}, new float[10], Map.of("rate", "44100", "unit", "amplitude", "dim0", "samples", "dim1", "frequency"));
        try {
            SignalValue.toClip(sv);
            assert false : "should reject wrong dim1";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testMissingDimLabels() {
        SignalValue sv = new SignalValue(new int[]{10, 1}, new float[10], Map.of("rate", "44100", "unit", "amplitude"));
        try {
            SignalValue.toClip(sv);
            assert false : "should reject missing dim labels";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testStereoRoundTrip() {
        int rate = 48000;
        int channels = 2;
        int frames = 50;
        float[] samples = new float[frames * channels];
        for (int i = 0; i < frames * channels; i++) samples[i] = (float) Math.sin(2 * Math.PI * 440 * (i / channels) / rate);
        NativeAudio.Clip clip = new NativeAudio.Clip(samples, rate, channels);
        SignalValue sv = SignalValue.fromClip(clip);
        NativeAudio.Clip round = SignalValue.toClip(sv);
        assert Arrays.equals(round.samples(), clip.samples()) : "stereo samples differ";
        assert round.rate() == clip.rate() : "stereo rate differs";
        assert round.channels() == clip.channels() : "stereo channels differ";
        assert round.frames() == clip.frames() : "stereo frames differ";
    }

    static void testMonoRoundTrip() {
        int rate = 44100;
        int channels = 1;
        int frames = 100;
        float[] samples = new float[frames];
        for (int i = 0; i < frames; i++) samples[i] = (float) Math.sin(2 * Math.PI * 330 * i / rate);
        NativeAudio.Clip clip = new NativeAudio.Clip(samples, rate, channels);
        SignalValue sv = SignalValue.fromClip(clip);
        NativeAudio.Clip round = SignalValue.toClip(sv);
        assert Arrays.equals(round.samples(), clip.samples()) : "mono samples differ";
        assert round.rate() == clip.rate() : "mono rate differs";
        assert round.channels() == clip.channels() : "mono channels differ";
        assert round.frames() == clip.frames() : "mono frames differ";
    }

    static void testZeroFrameClip() {
        int rate = 44100;
        int channels = 1;
        int frames = 0;
        try {
            new NativeAudio.Clip(new float[0], rate, channels);
            assert false : "should reject zero frames";
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testFromClipInputIsolation() {
        float[] samples = new float[]{0.1f, 0.2f, 0.3f, 0.4f};
        NativeAudio.Clip clip = new NativeAudio.Clip(samples, 44100, 2);
        SignalValue sv = SignalValue.fromClip(clip);
        clip.samples()[0] = 99f;
        assert sv.data()[0] == 0.1f : "fromClip should copy samples";
    }

    static void testToClipInputIsolation() {
        SignalValue sv = new SignalValue(new int[]{2, 1}, new float[]{0.5f, 0.6f}, Map.of("rate", "44100", "unit", "amplitude", "dim0", "samples", "dim1", "channels"));
        NativeAudio.Clip clip = SignalValue.toClip(sv);
        sv.data()[0] = 99f;
        assert clip.samples()[0] == 0.5f : "toClip should copy data";
    }
}
