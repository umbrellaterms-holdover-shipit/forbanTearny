package maritime;

import java.io.*;
import java.util.*;
import java.util.function.*;

/** Sparse 16³ terrain pages, addressed by the existing stable cell index. */
final class Cells06 {
    static final int PAGE=16, MASK=15, VOLUME=4096;
    final int w,h,d,length,nx,nz;
    static final class Page {final int[] data=new int[VOLUME];int used;}
    final Page[] pages;
    int occupiedPages;
    Cells06(int w,int h,int d){this.w=w;this.h=h;this.d=d;length=Math.multiplyExact(Math.multiplyExact(w,h),d);nx=(w+15)/16;nz=(d+15)/16;pages=new Page[nx*nz*((h+15)/16)];}
    int key(int x,int y,int z){return ((y/16)*nz+z/16)*nx+x/16;}
    int offset(int x,int y,int z){return ((y&MASK)*16+(z&MASK))*16+(x&MASK);}
    int get(int i){if(i<0||i>=length)throw new IndexOutOfBoundsException(i);int x=i%w,z=i/w%d,y=i/(w*d);var p=pages[key(x,y,z)];return p==null?0:p.data[offset(x,y,z)];}
    void set(int i,int value){
        if(i<0||i>=length||value<0)throw new IllegalArgumentException("Invalid terrain cell");
        int x=i%w,z=i/w%d,y=i/(w*d),k=key(x,y,z),o=offset(x,y,z);
        var p=pages[k];if(p==null){if(value==0)return;p=new Page();pages[k]=p;occupiedPages++;}
        int old=p.data[o];if(old==value)return;if(old==0)p.used++;if(value==0)p.used--;p.data[o]=value;if(p.used==0){pages[k]=null;occupiedPages--;}
    }
    void clear(){Arrays.fill(pages,null);occupiedPages=0;}
    int pageCount(){return occupiedPages;}
    int used(int px,int py,int pz){if(px<0||px>=nx||pz<0||pz>=nz||py<0||py>=(h+15)/16)return 0;var p=pages[(py*nz+pz)*nx+px];return p==null?0:p.used;}
    boolean needsSurface(int px,int py,int pz){
        int n=used(px,py,pz);if(n==0)return false;if(n<VOLUME)return true;
        // Conservative: all 26 neighboring pages must also be completely solid.
        for(int y=py-1;y<=py+1;y++)for(int z=pz-1;z<=pz+1;z++)for(int x=px-1;x<=px+1;x++)if(used(x,y,z)!=VOLUME)return true;
        return false;
    }
    void each(BiConsumer<Integer,Integer> action){
        for(int k=0;k<pages.length;k++){
            var p=pages[k];if(p==null)continue;
            int px=(k%nx)*16,pz=(k/nx%nz)*16,py=(k/(nx*nz))*16;
            for(int o=0;o<VOLUME;o++){int v=p.data[o];if(v!=0)action.accept(((py+o/256)*d+pz+(o/16)%16)*w+px+o%16,v);}
        }
    }
    int highest(int x,int z){
        for(int py=(h-1)/16;py>=0;py--){
            var p=pages[key(x,py*16,z)];if(p==null)continue;
            for(int y=Math.min(h-1,py*16+15);y>=py*16;y--)if(p.data[offset(x,y,z)]!=0)return y;
        }return -1;
    }
    int[] boundsY(int x0,int z0,int x1,int z1){
        int low=h,high=0;
        for(int k=0;k<pages.length;k++){if(pages[k]==null)continue;
            int x=(k%nx)*16,z=(k/nx%nz)*16,y=(k/(nx*nz))*16;
            if(x+16<=x0||x>=x1||z+16<=z0||z>=z1)continue;
            low=Math.min(low,y);high=Math.max(high,Math.min(h,y+16));
        }return new int[]{low,high};
    }
    boolean removeIf(IntPredicate predicate){boolean changed=false;for(int k=0;k<pages.length;k++){var p=pages[k];if(p==null)continue;for(int o=0;o<VOLUME;o++)if(p.data[o]!=0&&predicate.test(p.data[o])){p.data[o]=0;p.used--;changed=true;}if(p.used==0){pages[k]=null;occupiedPages--;}}return changed;}
    void sameDimensions(Cells06 c){if(w!=c.w||h!=c.h||d!=c.d)throw new IllegalArgumentException("Terrain dimensions");}
    Cells06 copy(){var c=new Cells06(w,h,d);c.replace(this);return c;}
    void replace(Cells06 c){
        sameDimensions(c);if(c==this)return;clear();
        for(int k=0;k<pages.length;k++)if(c.pages[k]!=null){
            var p=new Page();System.arraycopy(c.pages[k].data,0,p.data,0,VOLUME);p.used=c.pages[k].used;pages[k]=p;
        }
        occupiedPages=c.occupiedPages;
    }
    /** Consume a detached worker result, translating material IDs in place.
     * No boxing, cell-coordinate conversion or second voxel allocation. */
    void takeRemapped(Cells06 source,int[] ids){
        sameDimensions(source);if(source==this)throw new IllegalArgumentException("Cannot consume self");
        clear();
        for(int k=0;k<pages.length;k++){
            var p=source.pages[k];if(p==null)continue;
            for(int i=0;i<VOLUME;i++)if(p.data[i]!=0){int id=ids[p.data[i]];p.data[i]=id;if(id==0)p.used--;}
            if(p.used!=0){pages[k]=p;occupiedPages++;}
        }
        source.clear();
    }
    long count(IntPredicate predicate){long n=0;for(var p:pages)if(p!=null)for(int v:p.data)if(v!=0&&predicate.test(v))n++;return n;}
    @Override public boolean equals(Object other){if(!(other instanceof Cells06 c)||w!=c.w||h!=c.h||d!=c.d||occupiedPages!=c.occupiedPages)return false;for(int k=0;k<pages.length;k++){var a=pages[k];var b=c.pages[k];if(a==null||b==null){if(a!=b)return false;}else if(!Arrays.equals(a.data,b.data))return false;}return true;}
    @Override public int hashCode(){int n=1;for(int k=0;k<pages.length;k++)if(pages[k]!=null)n=31*n+k+Arrays.hashCode(pages[k].data);return n;}
    void write(DataOutputStream out)throws IOException{
        out.writeInt(occupiedPages);
        for(int k=0;k<pages.length;k++){
            if(pages[k]==null)continue;out.writeInt(k);int[] values=pages[k].data;
            for(int i=0;i<VOLUME;){int j=i+1;while(j<VOLUME&&values[j]==values[i])j++;
                out.writeShort(j-i);out.writeInt(values[i]);i=j;}
        }
    }
    static Cells06 read(DataInputStream in,int w,int h,int d,int max)throws IOException{
        var c=new Cells06(w,h,d);int count=in.readInt(),maxPages=c.nx*c.nz*((h+15)/16);
        if(count<0||count>maxPages)throw new IOException("Invalid terrain pages");
        for(int pageIndex=0;pageIndex<count;pageIndex++){
            int k=in.readInt();
            if(k<0||k>=maxPages||c.pages[k]!=null)throw new IOException("Invalid terrain page");
            int px=(k%c.nx)*16,pz=(k/c.nx%c.nz)*16,py=k/(c.nx*c.nz)*16;
            var p=new Page();
            for(int o=0;o<VOLUME;){int run=in.readUnsignedShort(),v=in.readInt();
                if(run<1||run>VOLUME-o||v<0||v>max)throw new IOException("Invalid terrain run");
                if(v!=0)for(int end=o+run,j=o;j<end;j++){
                    if(px+j%16>=w||pz+(j/16)%16>=d||py+j/256>=h)throw new IOException("Invalid sparse cell");
                    p.data[j]=v;p.used++;
                }
                o+=run;
            }
            if(p.used==0)throw new IOException("Empty saved page");c.pages[k]=p;c.occupiedPages++;
        }return c;
    }
}
