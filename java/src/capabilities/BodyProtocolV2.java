package capabilities;

import java.io.*;
import java.util.*;

public final class BodyProtocolV2 {
    public static final int MAGIC = 0x47424932;
    public static final short VERSION = 2;
    public static final int HEADER_SIZE = 55;

    public enum Kind {
        RESET(0), FITNESS(1), REQUEST(2), REPLY(3);
        final int code;
        Kind(int code) { this.code = code; }
        static Kind fromCode(int code) throws IOException {
            for (Kind k : values()) if (k.code == code) return k;
            throw new IOException("Unknown message kind: " + code);
        }
    }

    public record Header(Kind kind, int channelId, byte[] session, int episode, long sequence) {
        public Header {
            if (session.length != 32) throw new IllegalArgumentException("Session must be 32 bytes");
        }
    }

    public record Reset(Header header) {}
    public record Fitness(Header header, float value) {}
    public record Request(Header header, int muscles, float[] sensors) {
        public Request {
            if (sensors.length < 1 || sensors.length > 256) throw new IllegalArgumentException("Sensors length out of bounds");
            if (muscles < 1 || muscles > 64) throw new IllegalArgumentException("Muscles count out of bounds");
            sensors = sensors.clone();
        }
        public float[] sensors() { return sensors.clone(); }
    }
    public record Reply(Header header, float[] muscles) {
        public Reply {
            if (muscles.length < 1 || muscles.length > 64) throw new IllegalArgumentException("Muscles length out of bounds");
            muscles = muscles.clone();
        }
        public float[] muscles() { return muscles.clone(); }
    }

    public static byte[] encode(Reset msg) throws IOException {
        var buf = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buf)) {
            writeHeader(out, msg.header());
        }
        return buf.toByteArray();
    }
    public static byte[] encode(Fitness msg) throws IOException {
        var buf = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buf)) {
            writeHeader(out, msg.header());
            out.writeFloat(msg.value());
        }
        return buf.toByteArray();
    }
    public static byte[] encode(Request msg) throws IOException {
        var buf = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buf)) {
            writeHeader(out, msg.header());
            out.writeInt(msg.muscles());
            out.writeInt(msg.sensors().length);
            for (float f : msg.sensors()) {
                if (!Float.isFinite(f)) throw new IOException("Nonfinite sensor");
                out.writeFloat(f);
            }
        }
        return buf.toByteArray();
    }
    public static byte[] encode(Reply msg) throws IOException {
        var buf = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buf)) {
            writeHeader(out, msg.header());
            out.writeInt(msg.muscles().length);
            for (float f : msg.muscles()) {
                if (!Float.isFinite(f)) throw new IOException("Nonfinite muscle");
                out.writeFloat(f);
            }
        }
        return buf.toByteArray();
    }

    private static void writeHeader(DataOutputStream out, Header h) throws IOException {
        out.writeInt(MAGIC);
        out.writeShort(VERSION);
        out.writeByte(h.kind().code);
        out.writeInt(h.channelId());
        out.write(h.session());
        out.writeInt(h.episode());
        out.writeLong(h.sequence());
    }

    public static Header decodeHeader(byte[] data) throws IOException {
        if (data.length < HEADER_SIZE) throw new IOException("Truncated header");
        try (var in = new DataInputStream(new ByteArrayInputStream(data))) {
            int magic = in.readInt();
            if (magic != MAGIC) throw new IOException("Bad magic");
            short version = in.readShort();
            if (version != VERSION) throw new IOException("Wrong version");
            Kind kind = Kind.fromCode(in.readByte());
            int channelId = in.readInt();
            byte[] session = new byte[32];
            in.readFully(session);
            int episode = in.readInt();
            long sequence = in.readLong();
            return new Header(kind, channelId, session, episode, sequence);
        }
    }

    public static Reset decodeReset(byte[] data) throws IOException {
        Header h = decodeHeader(data);
        if (h.kind() != Kind.RESET) throw new IOException("Not a reset message");
        if (data.length != HEADER_SIZE) throw new IOException("Invalid reset length");
        return new Reset(h);
    }

    public static Fitness decodeFitness(byte[] data) throws IOException {
        Header h = decodeHeader(data);
        if (h.kind() != Kind.FITNESS) throw new IOException("Not a fitness message");
        if (data.length != HEADER_SIZE + 4) throw new IOException("Invalid fitness length");
        try (var in = new DataInputStream(new ByteArrayInputStream(data))) {
            in.skipBytes(HEADER_SIZE);
            return new Fitness(h, in.readFloat());
        }
    }

    public static Request decodeRequest(byte[] data) throws IOException {
        Header h = decodeHeader(data);
        if (h.kind() != Kind.REQUEST) throw new IOException("Not a request message");
        if (data.length < HEADER_SIZE + 8) throw new IOException("Truncated request");
        try (var in = new DataInputStream(new ByteArrayInputStream(data))) {
            in.skipBytes(HEADER_SIZE);
            int muscles = in.readInt();
            int sensorsCount = in.readInt();
            if (muscles < 1 || muscles > 64 || sensorsCount < 1 || sensorsCount > 256) throw new IOException("Invalid request dimensions");
            if (data.length != HEADER_SIZE + 8 + sensorsCount * 4) throw new IOException("Invalid request length");
            float[] sensors = new float[sensorsCount];
            for (int i = 0; i < sensorsCount; i++) {
                float f = in.readFloat();
                if (!Float.isFinite(f)) throw new IOException("Nonfinite sensor");
                sensors[i] = f;
            }
            return new Request(h, muscles, sensors);
        }
    }

    public static Reply decodeReply(byte[] data) throws IOException {
        Header h = decodeHeader(data);
        if (h.kind() != Kind.REPLY) throw new IOException("Not a reply message");
        if (data.length < HEADER_SIZE + 4) throw new IOException("Truncated reply");
        try (var in = new DataInputStream(new ByteArrayInputStream(data))) {
            in.skipBytes(HEADER_SIZE);
            int musclesCount = in.readInt();
            if (musclesCount < 1 || musclesCount > 64) throw new IOException("Invalid reply muscles count");
            if (data.length != HEADER_SIZE + 4 + musclesCount * 4) throw new IOException("Invalid reply length");
            float[] muscles = new float[musclesCount];
            for (int i = 0; i < musclesCount; i++) {
                float f = in.readFloat();
                if (!Float.isFinite(f)) throw new IOException("Nonfinite muscle");
                muscles[i] = f;
            }
            return new Reply(h, muscles);
        }
    }
}