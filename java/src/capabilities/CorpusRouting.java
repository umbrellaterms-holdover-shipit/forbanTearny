package capabilities;

import java.util.Collection;

/** Compact per-segment Bloom filters. False positives cost a read, never a missed hit. */
final class CorpusRouting {
    private CorpusRouting(){}
    static byte[] build(Collection<String> terms){
        int size=16;long desired=Math.min(131072L,Math.max(16L,(terms.size()*12L+7)/8));
        while(size<desired)size<<=1;
        byte[] filter=new byte[size];
        for(String term:terms)put(filter,term);
        return filter;
    }
    private static long hash(String term){
        long h=0xcbf29ce484222325L;
        for(int i=0;i<term.length();i++){h^=term.charAt(i);h*=0x100000001b3L;}
        h^=h>>>33;h*=0xff51afd7ed558ccdL;h^=h>>>33;return h;
    }
    private static void put(byte[] f,String term){
        long h=hash(term),step=(h>>>32)|1;int mask=f.length*8-1;
        for(int i=0;i<5;i++){int bit=(int)(h+i*step)&mask;f[bit>>>3]|=(byte)(1<<(bit&7));}
    }
    static boolean mightContain(byte[] f,String term){
        if(f.length<16||(f.length&(f.length-1))!=0)return true;
        long h=hash(term),step=(h>>>32)|1;int mask=f.length*8-1;
        for(int i=0;i<5;i++){int bit=(int)(h+i*step)&mask;if((f[bit>>>3]&(1<<(bit&7)))==0)return false;}
        return true;
    }
}
