import capabilities.NativeSpeech;
import capabilities.NativeAudio;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import javax.sound.sampled.*;

public class NativeSpeechTest {
    public static void main(String[] args) throws Exception {
        testDiscoverExecutables();
        testDiscoverModels();
        testBuildCommand();
        testBuildCommandWithSpaces();
        testSynthesizeValidation();
        testWavConversion();
        System.out.println("All NativeSpeech tests passed");
    }

    static void testDiscoverExecutables() {
        List<Map<String, Object>> execs = NativeSpeech.discoverExecutables();
        assert execs != null : "discoverExecutables returned null";
        for (Map<String, Object> e : execs) {
            assert e.containsKey("executable") : "Missing executable key";
            assert e.containsKey("available") : "Missing available key";
            assert e.containsKey("path") : "Missing path key";
        }
    }

    static void testDiscoverModels() throws IOException {
        Path tempDir = Files.createTempDirectory("models-test-");
        try {
            List<Map<String, Object>> models = NativeSpeech.discoverModels(tempDir);
            assert models != null : "discoverModels returned null";
            for (Map<String, Object> m : models) {
                assert "piper".equals(m.get("engine")) : "Non-piper model returned: " + m.get("engine");
            }
        } finally {
            deleteRecursive(tempDir);
        }
    }

    static void testBuildCommand() {
        Path exec = Path.of("/usr/bin/piper");
        Path model = Path.of("/models/en_US-lessac-medium.onnx");
        Path config = Path.of("/models/en_US-lessac-medium.onnx.json");
        Path output = Path.of("/tmp/output.wav");
        List<String> cmd = NativeSpeech.buildCommand(exec, model, config, output);
        assert cmd.size() == 7 : "Expected 7 arguments, got " + cmd.size();
        assert cmd.get(0).equals(exec.toString()) : "First arg should be executable";
        assert cmd.get(1).equals("--model") : "Second arg should be --model";
        assert cmd.get(2).equals(model.toString()) : "Third arg should be model path";
        assert cmd.get(3).equals("--config") : "Fourth arg should be --config";
        assert cmd.get(4).equals(config.toString()) : "Fifth arg should be config path";
        assert cmd.get(5).equals("--output-file") : "Sixth arg should be --output-file";
        assert cmd.get(6).equals(output.toString()) : "Seventh arg should be output path";
    }

    static void testBuildCommandWithSpaces() {
        Path exec = Path.of("/usr/local/bin/piper");
        Path model = Path.of("/models/my model.onnx");
        Path config = Path.of("/models/my model.onnx.json");
        Path output = Path.of("/tmp/my output.wav");
        List<String> cmd = NativeSpeech.buildCommand(exec, model, config, output);
        assert cmd.size() == 7 : "Expected 7 arguments";
        assert cmd.get(2).equals(model.toString()) : "Model path with spaces should be preserved";
        assert cmd.get(4).equals(config.toString()) : "Config path with spaces should be preserved";
        assert cmd.get(6).equals(output.toString()) : "Output path with spaces should be preserved";
    }

    static void testSynthesizeValidation() {
        // Test null executable
        try {
            NativeSpeech.synthesize(null, Path.of("model.onnx"), Path.of("config.json"), "hello");
            throw new AssertionError("Expected IllegalArgumentException for null executable");
        } catch (IllegalArgumentException e) {
            // expected
        } catch (Exception e) {
            throw new AssertionError("Unexpected exception for null executable: " + e);
        }

        // Test null model
        try {
            NativeSpeech.synthesize(Path.of("piper"), null, Path.of("config.json"), "hello");
            throw new AssertionError("Expected IllegalArgumentException for null model");
        } catch (IllegalArgumentException e) {
            // expected
        } catch (Exception e) {
            throw new AssertionError("Unexpected exception for null model: " + e);
        }

        // Test null config
        try {
            NativeSpeech.synthesize(Path.of("piper"), Path.of("model.onnx"), (Path) null, "hello");
            throw new AssertionError("Expected IllegalArgumentException for null config");
        } catch (IllegalArgumentException e) {
            // expected
        } catch (Exception e) {
            throw new AssertionError("Unexpected exception for null config: " + e);
        }

        // Test blank text
        try {
            NativeSpeech.synthesize(Path.of("piper"), Path.of("model.onnx"), Path.of("config.json"), "   ");
            throw new AssertionError("Expected IllegalArgumentException for blank text");
        } catch (IllegalArgumentException e) {
            // expected
        } catch (Exception e) {
            throw new AssertionError("Unexpected exception for blank text: " + e);
        }

        // Test null text
        try {
            NativeSpeech.synthesize(Path.of("piper"), Path.of("model.onnx"), Path.of("config.json"), null);
            throw new AssertionError("Expected IllegalArgumentException for null text");
        } catch (IllegalArgumentException e) {
            // expected
        } catch (Exception e) {
            throw new AssertionError("Unexpected exception for null text: " + e);
        }

        // Test model name convenience method with null name
        try {
            NativeSpeech.synthesize(Path.of("piper"), Path.of("/models"), (String) null, "hello");
            throw new AssertionError("Expected IllegalArgumentException for null model name");
        } catch (IllegalArgumentException e) {
            // expected
        } catch (Exception e) {
            throw new AssertionError("Unexpected exception for null model name: " + e);
        }

        // Test model name convenience method with blank name
        try {
            NativeSpeech.synthesize(Path.of("piper"), Path.of("/models"), "", "hello");
            throw new AssertionError("Expected IllegalArgumentException for blank model name");
        } catch (IllegalArgumentException e) {
            // expected
        } catch (Exception e) {
            throw new AssertionError("Unexpected exception for blank model name: " + e);
        }
    }

    static void testWavConversion() throws Exception {
        // Create a synthetic WAV file using NativeAudio.encode and AudioSystem.write
        int rate = 22050;
        int channels = 1;
        int frames = rate; // 1 second
        float[] samples = new float[frames];
        for (int i = 0; i < frames; i++) {
            samples[i] = (float) Math.sin(2 * Math.PI * 440 * i / rate) * 0.5f;
        }
        NativeAudio.Clip original = new NativeAudio.Clip(samples, rate, channels);

        Path tempWav = Files.createTempFile("test-", ".wav");
        try {
            byte[] data = NativeAudio.encode(original, 0, frames, 1.0);
            AudioFormat format = NativeAudio.format(rate, channels);
            try (AudioInputStream stream = new AudioInputStream(
                    new ByteArrayInputStream(data), format, frames)) {
                AudioSystem.write(stream, AudioFileFormat.Type.WAVE, tempWav.toFile());
            }

            // Read it back with NativeAudio.read
            NativeAudio.Clip decoded = NativeAudio.read(tempWav);
            assert decoded.rate() == rate : "Rate mismatch: " + decoded.rate() + " vs " + rate;
            assert decoded.channels() == channels : "Channels mismatch: " + decoded.channels() + " vs " + channels;
            assert decoded.frames() == frames : "Frames mismatch: " + decoded.frames() + " vs " + frames;

            // Verify samples are close (PCM encoding introduces quantization error)
            float[] decodedSamples = decoded.samples();
            double maxError = 0.0;
            for (int i = 0; i < frames; i++) {
                double err = Math.abs(decodedSamples[i] - samples[i]);
                if (err > maxError) maxError = err;
            }
            assert maxError < 0.002 : "Max sample error too large: " + maxError;
        } finally {
            Files.deleteIfExists(tempWav);
        }
    }

    private static void deleteRecursive(Path dir) throws IOException {
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                for (Path entry : stream) {
                    deleteRecursive(entry);
                }
            }
        }
        Files.deleteIfExists(dir);
    }
}
