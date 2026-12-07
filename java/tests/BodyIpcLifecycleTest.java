package capabilities;

import java.nio.file.*;
import java.util.*;

/**
 * Tests BodyIpc lifecycle: connection, exchange, timeout, reconnection.
 */
public final class BodyIpcLifecycleTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("body-ipc-lifecycle-");
        try {
            var server = new BodyIpc.Server(root);
            if (!server.status.equals("Waiting for Genefall")) {
                throw new AssertionError("Initial server status: " + server.status);
            }
            if (!server.session().isEmpty()) {
                throw new AssertionError("Initial session not empty: " + server.session());
            }

            try (var client = new BodyIpc.Client(root)) {
                // Wait for client to connect (poll server)
                long deadline = System.nanoTime() + 5_000_000_000L;
                BodyIpc.Request req = null;
                float[] motors = new float[2];
                while (System.nanoTime() < deadline) {
                    client.exchange(new float[]{0.5f, 0.5f}, motors);
                    req = server.poll();
                    if (req != null) break;
                    Thread.sleep(10);
                }
                if (req == null) throw new AssertionError("No request from client after connect");
                if (req.muscles() != 2 || !Arrays.equals(req.sensors(), new float[]{0.5f, 0.5f})) {
                    throw new AssertionError("First request mismatch");
                }
                server.respond(req, new float[]{0.3f, 0.7f});

                // Wait for client to receive response
                motors[0] = motors[1] = -1f;
                deadline = System.nanoTime() + 2_000_000_000L;
                while (System.nanoTime() < deadline) {
                    client.exchange(new float[]{0.5f, 0.5f}, motors);
                    if (Arrays.equals(motors, new float[]{0.3f, 0.7f})) break;
                    Thread.sleep(10);
                }
                if (!Arrays.equals(motors, new float[]{0.3f, 0.7f})) {
                    throw new AssertionError("First response not received");
                }

                // Wait for timeout (DEADLINE = 600ms) + some margin
                Thread.sleep(800);

                // Exchange after timeout should yield zero motors (stale)
                client.exchange(new float[]{0.5f, 0.5f}, motors);
                if (!Arrays.equals(motors, new float[]{0, 0})) {
                    throw new AssertionError("Stale motors after timeout: " + Arrays.toString(motors));
                }

                // The asynchronous client may still have an expired request queued.
                // Keep serving actual new requests until a fresh response arrives.
                deadline = System.nanoTime() + 5_000_000_000L;
                while (System.nanoTime() < deadline) {
                    client.exchange(new float[]{0.5f, 0.5f}, motors);
                    req = server.poll();
                    if (req != null) server.respond(req, new float[]{0.9f, 0.1f});
                    if (Arrays.equals(motors, new float[]{0.9f, 0.1f})) break;
                    Thread.sleep(10);
                }
                if (!Arrays.equals(motors, new float[]{0.9f, 0.1f})) {
                    throw new AssertionError("Second response not received");
                }

                // Verify server status
                if (!server.status.equals("Genefall connected")) {
                    throw new AssertionError("Server status after exchange: " + server.status);
                }
                if (server.session().length() != 32) {
                    throw new AssertionError("Server session malformed: " + server.session());
                }

                // Client close is automatic via try-with-resources
            }

            System.out.println("BodyIpcLifecycleTest passed");
        } finally {
            try (var files = Files.walk(root)) {
                for (Path p : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }
}
