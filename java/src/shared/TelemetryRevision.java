package shared;

import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class TelemetryRevision {
    private TelemetryRevision() {}

    public static Map<String, String> probe() {
        String revision = "unknown";
        String dirty = "unknown";
        try {
            ProcessBuilder pb = new ProcessBuilder("git", "rev-parse", "HEAD");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            if (p.waitFor(2, TimeUnit.SECONDS)) {
                String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
                if (out.length() >= 40 && out.length() <= 64 && out.matches("[0-9a-f]+")) {
                    revision = out;
                }
            } else {
                p.destroy();
            }
        } catch (Exception e) {
            // revision stays unknown
        }
        try {
            ProcessBuilder pb = new ProcessBuilder("git", "status", "--porcelain");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            if (p.waitFor(2, TimeUnit.SECONDS)) {
                String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
                dirty = out.isEmpty() ? "clean" : "dirty";
            } else {
                p.destroy();
            }
        } catch (Exception e) {
            // dirty stays unknown
        }
        return Map.of("revision", revision, "dirty", dirty);
    }
}
