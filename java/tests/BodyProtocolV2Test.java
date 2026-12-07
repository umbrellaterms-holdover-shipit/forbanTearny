package capabilities;

import java.io.IOException;
import java.util.Arrays;

public final class BodyProtocolV2Test {
    public static void main(String[] args) throws Exception {
        byte[] session = new byte[32];
        Arrays.fill(session, (byte)0xAB);
        var header = new BodyProtocolV2.Header(BodyProtocolV2.Kind.RESET, 0, session, 1, 42);
        var reset = new BodyProtocolV2.Reset(header);
        byte[] encoded = BodyProtocolV2.encode(reset);
        if (encoded.length != 55) throw new AssertionError("Reset length wrong: " + encoded.length);
        var decoded = BodyProtocolV2.decodeReset(encoded);
        if (decoded.header().sequence() != 42) throw new AssertionError("Reset sequence mismatch");
        if (decoded.header().kind() != BodyProtocolV2.Kind.RESET) throw new AssertionError("Reset kind mismatch");
        if (!Arrays.equals(decoded.header().session(), session)) throw new AssertionError("Reset session mismatch");

        var fitness = new BodyProtocolV2.Fitness(header, 0.5f);
        encoded = BodyProtocolV2.encode(fitness);
        if (encoded.length != 55 + 4) throw new AssertionError("Fitness length wrong");
        var decodedFit = BodyProtocolV2.decodeFitness(encoded);
        if (decodedFit.value() != 0.5f) throw new AssertionError("Fitness value mismatch");

        float[] sensors = {0.1f, 0.2f, 0.3f};
        var req = new BodyProtocolV2.Request(header, 10, sensors);
        encoded = BodyProtocolV2.encode(req);
        int expectedLen = 55 + 4 + 4 + 3 * 4;
        if (encoded.length != expectedLen) throw new AssertionError("Request length wrong: " + encoded.length);
        var decodedReq = BodyProtocolV2.decodeRequest(encoded);
        if (decodedReq.muscles() != 10) throw new AssertionError("Request muscles mismatch");
        if (!Arrays.equals(decodedReq.sensors(), sensors)) throw new AssertionError("Request sensors mismatch");
        float[] originalSensors = decodedReq.sensors();
        decodedReq.sensors()[0] = 999f;
        if (decodedReq.sensors()[0] != 999f) throw new AssertionError("sensors() not mutable");
        float[] secondCall = decodedReq.sensors();
        if (secondCall[0] != 0.1f) throw new AssertionError("sensors() not defensive");

        float[] muscles = {0.8f, 0.9f};
        var reply = new BodyProtocolV2.Reply(header, muscles);
        encoded = BodyProtocolV2.encode(reply);
        expectedLen = 55 + 4 + 2 * 4;
        if (encoded.length != expectedLen) throw new AssertionError("Reply length wrong: " + encoded.length);
        var decodedRep = BodyProtocolV2.decodeReply(encoded);
        if (!Arrays.equals(decodedRep.muscles(), muscles)) throw new AssertionError("Reply muscles mismatch");

        byte[] badMagic = encoded.clone();
        badMagic[0] = 0x00;
        try {
            BodyProtocolV2.decodeHeader(badMagic);
            throw new AssertionError("Should have thrown on bad magic");
        } catch (IOException e) {
            if (!e.getMessage().equals("Bad magic")) throw new AssertionError("Wrong exception: " + e.getMessage());
        }

        byte[] badVersion = encoded.clone();
        badVersion[4] = 0x01;
        try {
            BodyProtocolV2.decodeHeader(badVersion);
            throw new AssertionError("Should have thrown on wrong version");
        } catch (IOException e) {
            if (!e.getMessage().equals("Wrong version")) throw new AssertionError("Wrong exception: " + e.getMessage());
        }

        byte[] truncated = Arrays.copyOf(encoded, 30);
        try {
            BodyProtocolV2.decodeHeader(truncated);
            throw new AssertionError("Should have thrown on truncated header");
        } catch (IOException e) {
            if (!e.getMessage().equals("Truncated header")) throw new AssertionError("Wrong exception: " + e.getMessage());
        }

        try {
            BodyProtocolV2.decodeFitness(encoded);
            throw new AssertionError("Should have thrown on wrong kind");
        } catch (IOException e) {
            if (!e.getMessage().equals("Not a fitness message")) throw new AssertionError("Wrong exception: " + e.getMessage());
        }

        var header2 = new BodyProtocolV2.Header(BodyProtocolV2.Kind.REQUEST, 1, session, 0, 0);
        var req2 = new BodyProtocolV2.Request(header2, 5, new float[]{0.5f});
        encoded = BodyProtocolV2.encode(req2);
        var decodedReq2 = BodyProtocolV2.decodeRequest(encoded);
        if (decodedReq2.header().sequence() != 0) throw new AssertionError("Sequence zero not preserved");

        try {
            new BodyProtocolV2.Request(header, 5, new float[]{Float.NaN});
            throw new AssertionError("Should have thrown on NaN sensor");
        } catch (IllegalArgumentException e) {}

        try {
            BodyProtocolV2.encode(new BodyProtocolV2.Request(header, 5, new float[]{Float.POSITIVE_INFINITY}));
            throw new AssertionError("Should have thrown on nonfinite sensor in encode");
        } catch (IOException e) {
            if (!e.getMessage().equals("Nonfinite sensor")) throw new AssertionError("Wrong exception: " + e.getMessage());
        }

        System.out.println("All BodyProtocolV2 tests passed.");
    }
}