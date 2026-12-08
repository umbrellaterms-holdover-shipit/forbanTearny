import shared.NativeGraphics;

public final class NativeGraphicsTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        check(NativeGraphics.acquire("maritime-age"));
        check(!NativeGraphics.acquire("maritime-age"));
        check(!NativeGraphics.acquire("genefall"));
        NativeGraphics.release("genefall");
        check(!NativeGraphics.acquire("genefall"));
        NativeGraphics.release("maritime-age");
        check(NativeGraphics.acquire("genefall"));
        NativeGraphics.release("genefall");
        check(NativeGraphics.acquire("maritime-age"));
        NativeGraphics.release("maritime-age");
        System.out.println("NativeGraphicsTest passed");
    }
}
