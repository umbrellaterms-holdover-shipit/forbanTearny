package capabilities;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class NativeSpeech {
    private static final long TIMEOUT_SECONDS = 30;
    private static final int MAX_TEXT_LENGTH = 10_000;

    // Discover available Piper executables on PATH
    public static List<Map<String, Object>> discoverExecutables() {
        List<Map<String, Object>> result = new ArrayList<>();
        String[] candidates = {"piper", "piper.exe", "piper-tts", "piper-tts.exe"};
        for (String name : candidates) {
            Path exec = findOnPath(name);
            result.add(Map.of(
                "executable", name,
                "available", exec != null,
                "path", exec != null ? exec.toString() : ""
            ));
        }
        return result;
    }

    private static Path findOnPath(String name) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        for (String dir : pathEnv.split(File.pathSeparator)) {
            Path p = Path.of(dir, name);
            if (Files.isRegularFile(p) && Files.isExecutable(p)) {
                try { return p.toRealPath(); } catch (IOException e) { return p.toAbsolutePath().normalize(); }
            }
        }
        return null;
    }

    // Discover available Piper models in a directory (reuses NativeResources logic)
    public static List<Map<String, Object>> discoverModels(Path modelDir) {
        return NativeResources.models(modelDir).stream()
            .filter(m -> "piper".equals(m.get("engine")))
            .toList();
    }

    /** Build the command list for invoking Piper. */
    public static List<String> buildCommand(Path executable, Path modelPath, Path configPath, Path outputPath) {
        return List.of(
            executable.toString(),
            "--model", modelPath.toString(),
            "--config", configPath.toString(),
            "--output-file", outputPath.toString()
        );
    }

    // Synthesize speech using an external Piper executable
    public static NativeAudio.Clip synthesize(
            Path executable,
            Path modelPath,
            Path configPath,
            String text
    ) throws Exception {
        // Validate inputs
        if (executable == null || !Files.isRegularFile(executable) || !Files.isExecutable(executable))
            throw new IllegalArgumentException("Piper executable not found or not executable: " + executable);
        if (modelPath == null || !Files.isRegularFile(modelPath))
            throw new IllegalArgumentException("Model file not found: " + modelPath);
        if (configPath == null || !Files.isRegularFile(configPath))
            throw new IllegalArgumentException("Config file not found: " + configPath);
        if (text == null || text.isBlank())
            throw new IllegalArgumentException("Text must be nonempty");
        if (text.length() > MAX_TEXT_LENGTH)
            throw new IllegalArgumentException("Text too long (max " + MAX_TEXT_LENGTH + " characters)");

        // Create temp output file
        Path tempOutput = Files.createTempFile("piper-", ".wav");
        try {
            List<String> command = buildCommand(executable, modelPath, configPath, tempOutput);

            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(false);
            Process process = pb.start();

            // Send text via stdin
            try (OutputStream stdin = process.getOutputStream()) {
                stdin.write(text.getBytes(StandardCharsets.UTF_8));
                stdin.flush();
            }

            // Wait with timeout
            boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new TimeoutException("Piper synthesis timed out after " + TIMEOUT_SECONDS + " seconds");
            }

            int exitCode = process.exitValue();
            if (exitCode != 0) {
                String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
                throw new IOException("Piper exited with code " + exitCode + ": " + stderr);
            }

            // Read the WAV file
            if (!Files.isRegularFile(tempOutput) || Files.size(tempOutput) == 0)
                throw new IOException("Piper produced no output file");

            NativeAudio.Clip clip = NativeAudio.read(tempOutput);
            if (clip.frames() == 0)
                throw new IOException("Piper produced empty audio");
            return clip;
        } finally {
            // Clean up temp file
            try { Files.deleteIfExists(tempOutput); } catch (IOException ignored) {}
        }
    }

    // Convenience method using model name (assumes standard Piper layout)
    public static NativeAudio.Clip synthesize(
            Path executable,
            Path modelDir,
            String modelName,
            String text
    ) throws Exception {
        if (modelName == null || modelName.isBlank())
            throw new IllegalArgumentException("Model name must be nonempty");
        Path modelPath = modelDir.resolve(modelName + ".onnx");
        Path configPath = modelDir.resolve(modelName + ".onnx.json");
        return synthesize(executable, modelPath, configPath, text);
    }

    private NativeSpeech() {}
}
