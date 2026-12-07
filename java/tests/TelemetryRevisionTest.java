package shared;

import java.util.Map;

public final class TelemetryRevisionTest {
    public static void main(String[] args) {
        Map<String, String> rev = TelemetryRevision.probe();
        String revision = rev.get("revision");
        String dirty = rev.get("dirty");
        if (revision == null || dirty == null) throw new AssertionError("missing keys");
        if (!revision.equals("unknown") && !(revision.length() >= 40 && revision.length() <= 64 && revision.matches("[0-9a-f]+")))
            throw new AssertionError("invalid revision: " + revision);
        if (!dirty.equals("clean") && !dirty.equals("dirty") && !dirty.equals("unknown"))
            throw new AssertionError("invalid dirty: " + dirty);
        System.out.println("TelemetryRevisionTest passed");
    }
}
