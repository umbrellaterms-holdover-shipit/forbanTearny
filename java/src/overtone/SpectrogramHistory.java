package overtone;

import java.awt.*;
import java.awt.image.*;
import java.util.Arrays;

/** EDT-owned indexed raster. Time is columns, high frequencies are at the top.
 * The ring is drawn as at most two spans, independent of history size.
 * At 32k frames the backing pixels occupy 16 MiB, not a full RGB image. */
final class SpectrogramHistory {
    private static final int B=SpectrogramAnalysis.BANDS;
    static final IndexColorModel PALETTE=palette();
    BufferedImage image;
    byte[] pixels;
    int capacity,size,next;
    SpectrogramHistory(int capacity){resize(capacity);}
    private static IndexColorModel palette(){
        byte[] r=new byte[256],g=new byte[256],b=new byte[256];
        Color bg=Overtone.BG;r[0]=(byte)bg.getRed();g[0]=(byte)bg.getGreen();b[0]=(byte)bg.getBlue();
        for(int i=1;i<256;i++){
            Color color=PitchbenchView.heatColor(i/255.,1);
            r[i]=(byte)color.getRed();g[i]=(byte)color.getGreen();b[i]=(byte)color.getBlue();
        }
        return new IndexColorModel(8,256,r,g,b);
    }
    void resize(int requested){
        int cap=Math.max(1,Math.min(AnalyzerHistory.MAX_FRAMES,requested));
        if(capacity==cap)return;
        BufferedImage replacement=new BufferedImage(cap,B,BufferedImage.TYPE_BYTE_INDEXED,PALETTE);
        byte[] dest=((DataBufferByte)replacement.getRaster().getDataBuffer()).getData();
        int keep=Math.min(size,cap);
        if(keep>0){
            int start=Math.floorMod(next-keep,capacity),first=Math.min(keep,capacity-start);
            for(int y=0;y<B;y++){
                System.arraycopy(pixels,y*capacity+start,dest,y*cap,first);
                if(first<keep)System.arraycopy(pixels,y*capacity,dest,y*cap+first,keep-first);
            }
        }
        image=replacement;pixels=dest;capacity=cap;size=keep;next=keep%cap;
    }
    void clear(){size=next=0;}
    void append(byte[] spectrum){
        if(spectrum.length!=B)throw new IllegalArgumentException("Spectrum band count");
        for(int i=0;i<B;i++)pixels[(B-1-i)*capacity+next]=spectrum[i];
        next=(next+1)%capacity;size=Math.min(capacity,size+1);
    }
    /** Skipped time is represented as empty columns, never invented spectra. */
    void gap(long frames){
        if(frames<=0)return;
        if(frames>=capacity){Arrays.fill(pixels,(byte)0);size=capacity;next=0;return;}
        int n=(int)frames,first=Math.min(n,capacity-next);
        for(int y=0;y<B;y++){
            Arrays.fill(pixels,y*capacity+next,y*capacity+next+first,(byte)0);
            if(first<n)Arrays.fill(pixels,y*capacity,y*capacity+n-first,(byte)0);
        }
        next=(next+n)%capacity;size=Math.min(capacity,size+n);
    }
    int value(int ageIndex,int band){
        if(ageIndex<0||ageIndex>=size||band<0||band>=B)throw new IndexOutOfBoundsException();
        int x=Math.floorMod(next-size+ageIndex,capacity);
        return Byte.toUnsignedInt(pixels[(B-1-band)*capacity+x]);
    }
    void draw(Graphics2D g,int width,int height){
        if(size==0||width<1||height<1)return;
        int oldest=Math.floorMod(next-size,capacity),first=Math.min(size,capacity-oldest);
        int left=(int)Math.round(width*(capacity-size)/(double)capacity);
        int middle=(int)Math.round(width*(capacity-size+first)/(double)capacity);
        // Accessing the DataBuffer makes the image untrackable to Java2D caches;
        // each paint sees the current ring pixels rather than a stale texture.
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        if(middle>left)g.drawImage(image,left,0,middle,height,oldest,0,oldest+first,B,null);
        if(first<size&&width>middle)g.drawImage(image,middle,0,width,height,0,0,size-first,B,null);
    }
}
