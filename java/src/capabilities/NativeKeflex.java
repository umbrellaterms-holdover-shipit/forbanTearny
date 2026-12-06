package capabilities;

import java.io.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

public final class NativeKeflex {
    public static final int MAX_GENOME=256*1024*1024;
    public static final byte[] SAMPLE="Chop wood, carry water.\n".repeat(8).getBytes(StandardCharsets.UTF_8);
    private byte[] original=SAMPLE, data=SAMPLE;
    private String source="built-in text", mode="fixed";
    private int start, pointer, buffered, ingestions;
    private long consumed;
    private BigInteger buffer=BigInteger.ZERO;
    private Map<String,Object> material;

    public static byte[] readGenome(Path path) throws IOException {
        try (var in=Files.newInputStream(path)) {
            long size=Files.size(path);
            if(size<1||size>MAX_GENOME)throw new IOException("Genome must contain 1 byte to 256 MiB");
            byte[] bytes=in.readNBytes((int)size);
            if(bytes.length!=size||in.read()!=-1)throw new IOException("Genome changed while reading");
            return bytes;
        }
    }
    public static String hash(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    public static int at(byte[] a,int i){return i<a.length?a[i]&255:0;}
    public Map<String,Object> load(Path p,Object offset) throws IOException{return install(readGenome(p),p.getFileName().toString(),offset);}
    public Map<String,Object> sample(Object offset){return install(SAMPLE,"built-in text",offset);}
    public Map<String,Object> install(byte[] bytes,String name,Object offset){
        if(bytes.length<1||bytes.length>MAX_GENOME)throw new IllegalArgumentException("Genome must contain 1 byte to 256 MiB");
        boolean clock="clock".equals(offset);
        Instant now=Instant.now();
        long epochNanos=now.getEpochSecond()*1_000_000_000L+now.getNano();
        int at=clock?Math.floorMod(epochNanos,bytes.length):((Number)offset).intValue();
        if(at<0||at>=bytes.length)throw new IllegalArgumentException("Start byte outside genome");
        original=bytes;source=name;start=at;mode=clock?"clock":"fixed";return rewind();
    }
    public Map<String,Object> rewind(){
        data=original;pointer=start;buffer=BigInteger.ZERO;buffered=0;consumed=0;ingestions=0;material=null;
        return info();
    }
    // Explicit, deterministic pickle protocol 4 Unicode-string representation.
    // This is encoding only; no deserialization or object execution.
    public static byte[] strand(String text){
        byte[] utf=text.getBytes(StandardCharsets.UTF_8);
        if(utf.length>8192)throw new IllegalArgumentException("Text exceeds 8192 UTF-8 bytes");
        ByteArrayOutputStream payload=new ByteArrayOutputStream();
        if(utf.length<=255){payload.write(0x8c);payload.write(utf.length);}
        else{payload.write(0x58);little(payload,utf.length,4);}
        payload.writeBytes(utf);payload.write(0x94);payload.write('.');
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(0x80);out.write(4);out.write(0x95);little(out,payload.size(),8);out.writeBytes(payload.toByteArray());
        return out.toByteArray();
    }
    private static void little(ByteArrayOutputStream out,long value,int bytes){for(int i=0;i<bytes;i++)out.write((int)(value>>>(8*i))&255);}
    public Map<String,Object> ingest(String text){
        byte[] other=strand(text);int n=Math.max(data.length,other.length);
        byte[] next=new byte[n];
        for(int i=0;i<n;i++)next[i]=(byte)(at(data,Math.floorMod(i-pointer,n))^at(other,i));
        data=next;ingestions++;material=null;return info();
    }
    public BigInteger bits(int count){
        if(count<1||count>256)throw new IllegalArgumentException("Bit count must be 1–256");
        while(buffered<count){
            buffer=buffer.or(BigInteger.valueOf(data[pointer]&255).shiftLeft(buffered));buffered+=8;
            if(++pointer==data.length)pointer=0;
        }
        BigInteger value=buffer.and(BigInteger.ONE.shiftLeft(count).subtract(BigInteger.ONE));
        buffer=buffer.shiftRight(count);buffered-=count;consumed+=count;return value;
    }
    public double random(){return Math.scalb(bits(53).longValueExact(),-53);}
    public Map<String,Object> draw(int count){
        if(count<1||count>4096)throw new IllegalArgumentException("Invalid draw count");
        List<Double> values=new ArrayList<>();int[] bins=new int[20];
        for(int i=0;i<count;i++){double v=random();values.add(v);bins[Math.min(19,(int)(v*20))]++;}
        return Map.of("values",values,"bins",Arrays.stream(bins).boxed().toList(),"state",info());
    }
    public Map<String,Object> drawBits(int count){
        BigInteger value=bits(count);String binary=value.toString(2);
        return Map.of("hex","0x"+value.toString(16),"binary","0".repeat(count-binary.length())+binary,"state",info());
    }
    public Map<String,Object> info(){
        if(material==null){
            long[] bins=new long[16];for(byte b:data)bins[(b&255)>>>4]++;
            material=Map.of("sha256",hash(data),"prefix",HexFormat.ofDelimiter(" ").formatHex(data,0,Math.min(64,data.length)),
                "byte_bins",Arrays.stream(bins).boxed().toList());
        }
        Map<String,Object> out=new LinkedHashMap<>(material);
        out.put("source",source);out.put("bytes",data.length);out.put("original_bytes",original.length);out.put("offset_mode",mode);
        out.put("start_offset",start);out.put("next_byte",pointer);out.put("buffered_bits",buffered);out.put("bit_buffer","0x"+buffer.toString(16));
        out.put("consumed_bits",consumed);out.put("ingestions",ingestions);return out;
    }
    public byte[] original(){return original;}
    public String source(){return source;}
    public static double[] vector(byte[] genome,String word,int count,int offset){
        if(count<1||count>512||offset<0||offset>=genome.length)throw new IllegalArgumentException("Invalid embedding dimensions or offset");
        byte[] strand=strand(word);int n=Math.max(genome.length,strand.length);
        byte[] window=new byte[(53*count+7)/8];
        for(int i=0;i<window.length;i++){
            int index=(offset+i)%n;
            window[i]=(byte)(at(genome,Math.floorMod(index-offset,n))^at(strand,index));
        }
        NativeKeflex stream=new NativeKeflex();stream.data=window;
        double[] result=new double[count];for(int i=0;i<count;i++)result[i]=stream.random();return result;
    }
}
