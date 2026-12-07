package capabilities;

import java.util.*;

public final class SignalValue {
    public static final int MAX_SAMPLES = 2_000_000;

    private final int[] shape;
    private final float[] data;
    private final Map<String, String> metadata;

    public SignalValue(int[] shape, float[] data, Map<String, String> metadata) {
        Objects.requireNonNull(shape, "shape must not be null");
        Objects.requireNonNull(data, "data must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
        if (shape.length == 0) throw new IllegalArgumentException("shape must have at least one dimension");
        for (int dim : shape) {
            if (dim <= 0) throw new IllegalArgumentException("shape dimensions must be positive: " + dim);
        }
        int total = 1;
        for (int dim : shape) total *= dim;
        if (total != data.length) throw new IllegalArgumentException("shape product " + total + " does not match data length " + data.length);
        if (total > MAX_SAMPLES) throw new IllegalArgumentException("total samples " + total + " exceeds maximum " + MAX_SAMPLES);
        for (float v : data) {
            if (!Float.isFinite(v)) throw new IllegalArgumentException("non-finite value: " + v);
        }
        this.shape = shape.clone();
        this.data = data.clone();
        this.metadata = new LinkedHashMap<>(metadata);
    }

    public int[] shape() { return shape.clone(); }
    public float[] data() { return data.clone(); }
    public Map<String, String> metadata() { return new LinkedHashMap<>(metadata); }

    public static SignalValue fromClip(NativeAudio.Clip clip) {
        Objects.requireNonNull(clip, "clip must not be null");
        int[] shape = {clip.frames(), clip.channels()};
        float[] data = clip.samples().clone();
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("unit", "amplitude");
        meta.put("dim0", "samples");
        meta.put("dim1", "channels");
        meta.put("rate", String.valueOf(clip.rate()));
        return new SignalValue(shape, data, meta);
    }

    public static NativeAudio.Clip toClip(SignalValue value) {
        Objects.requireNonNull(value, "value must not be null");
        int[] shape = value.shape();
        if (shape.length != 2) throw new IllegalArgumentException("SignalValue must have 2 dimensions for audio clip, got " + shape.length);
        int frames = shape[0];
        int channels = shape[1];
        if (channels < 1 || channels > 2) throw new IllegalArgumentException("channels must be 1 or 2, got " + channels);
        if (frames <= 0) throw new IllegalArgumentException("frames must be positive, got " + frames);
        String rateStr = value.metadata().get("rate");
        if (rateStr == null) throw new IllegalArgumentException("missing 'rate' in metadata");
        int rate = Integer.parseInt(rateStr);
        if (rate < 8000 || rate > 192000) throw new IllegalArgumentException("invalid rate: " + rate);
        return new NativeAudio.Clip(value.data().clone(), rate, channels);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SignalValue that)) return false;
        return Arrays.equals(shape, that.shape) && Arrays.equals(data, that.data) && metadata.equals(that.metadata);
    }

    @Override
    public int hashCode() {
        int result = Arrays.hashCode(shape);
        result = 31 * result + Arrays.hashCode(data);
        result = 31 * result + metadata.hashCode();
        return result;
    }

    @Override
    public String toString() {
        return "SignalValue{shape=" + Arrays.toString(shape) + ", metadata=" + metadata + "}";
    }
}
