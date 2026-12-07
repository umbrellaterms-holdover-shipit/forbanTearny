import capabilities.SoundTerrarium;
import capabilities.TerrariumMix;
import capabilities.NativeAudio;

public class TerrariumMixTest {
    public static void main(String[] args) {
        // Test 1: Silence when no creatures within range
        SoundTerrarium terr = new SoundTerrarium(42);
        TerrariumMix mix = new TerrariumMix(terr);
        NativeAudio.Clip silent = mix.mix(2000, 2000);
        if (silent.frames() != 0) {
            throw new AssertionError("Expected silent clip with 0 frames, got " + silent.frames());
        }
        if (silent.channels() != 2) {
            throw new AssertionError("Expected stereo clip, got " + silent.channels() + " channels");
        }

        // Test 2: Left/right orientation - listener at far left, all creatures have x >= 0 => pan right
        NativeAudio.Clip leftMix = mix.mix(0, SoundTerrarium.HEIGHT / 2.0);
        if (leftMix.frames() == 0) {
            throw new AssertionError("Expected non-silent clip when listener at left edge");
        }
        double leftRMS = 0, rightRMS = 0;
        int n = leftMix.frames();
        for (int i = 0; i < n; i++) {
            float l = leftMix.samples()[2 * i];
            float r = leftMix.samples()[2 * i + 1];
            leftRMS += l * l;
            rightRMS += r * r;
        }
        leftRMS = Math.sqrt(leftRMS / n);
        rightRMS = Math.sqrt(rightRMS / n);
        if (rightRMS <= leftRMS) {
            throw new AssertionError("Expected right channel louder than left when listener at left edge; leftRMS=" + leftRMS + " rightRMS=" + rightRMS);
        }

        // Test 3: Near/far - listener at first creature's position
        var creatures = terr.getInhabitants();
        var first = creatures.get(0);
        NativeAudio.Clip nearMix = mix.mix(first.x, first.y);
        if (nearMix.frames() == 0) {
            throw new AssertionError("Expected non-silent clip when listener at creature position");
        }
        double peak = 0;
        for (float s : nearMix.samples()) {
            peak = Math.max(peak, Math.abs(s));
        }
        if (peak < 0.001) {
            throw new AssertionError("Expected significant output when listener at creature position, peak=" + peak);
        }

        // Test 4: Multiple overlapping sounds - mix at center
        NativeAudio.Clip centerMix = mix.mix(SoundTerrarium.WIDTH / 2.0, SoundTerrarium.HEIGHT / 2.0);
        if (centerMix.frames() == 0) {
            throw new AssertionError("Expected non-silent clip at center");
        }
        double centerPeak = 0;
        for (float s : centerMix.samples()) {
            centerPeak = Math.max(centerPeak, Math.abs(s));
        }
        if (centerPeak > 1.0) {
            throw new AssertionError("Clip should not clip, peak=" + centerPeak);
        }
        if (centerMix.channels() != 2) {
            throw new AssertionError("Expected stereo");
        }

        // Test 5: Voice limit (if possible, at least 8 creatures within range) - just ensure no exception
        NativeAudio.Clip limited = mix.mix(SoundTerrarium.WIDTH / 2.0, SoundTerrarium.HEIGHT / 2.0);
        if (limited.frames() == 0) {
            throw new AssertionError("Expected non-silent clip at center (voice limit test)");
        }

        System.out.println("All TerrariumMix tests passed.");
    }
}
