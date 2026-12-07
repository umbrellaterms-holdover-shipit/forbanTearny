package capabilities;

/** In-place complex radix-2 FFT plus Bluestein for arbitrary sample counts. */
public final class NativeFft {
    private NativeFft(){}
    /** Symmetric Hann window, used by both signal analysis and material spectra. */
    public static double hann(int i,int length){return .5-.5*Math.cos(2*Math.PI*i/(length-1));}
    public static int powerOfTwo(int n){if(n<1||n>1<<27)throw new IllegalArgumentException("FFT length");return n==1?1:Integer.highestOneBit(n-1)<<1;}
    public static void transform(double[] re,double[] im,boolean inverse){
        int n=re.length;if(n!=im.length||n<1)throw new IllegalArgumentException("FFT shape");
        if(inverse){for(int i=0;i<n;i++)im[i]=-im[i];transform(re,im,false);for(int i=0;i<n;i++){re[i]/=n;im[i]=-im[i]/n;}return;}
        if((n&(n-1))!=0){bluestein(re,im);return;}
        for(int i=1,j=0;i<n;i++){
            int b=n>>>1;while((j&b)!=0){j^=b;b>>>=1;}j^=b;
            if(i<j){double r=re[i],v=im[i];re[i]=re[j];im[i]=im[j];re[j]=r;im[j]=v;}
        }
        for(int len=2;len<=n;len<<=1){
            double a=-2*Math.PI/len,wr=Math.cos(a),wi=Math.sin(a);
            for(int p=0;p<n;p+=len){double c=1,s=0;
                for(int j=0;j<len/2;j++){
                    int k=p+j,l=k+len/2;
                    double r=re[l]*c-im[l]*s,v=re[l]*s+im[l]*c;
                    re[l]=re[k]-r;im[l]=im[k]-v;re[k]+=r;im[k]+=v;
                    double next=c*wr-s*wi;s=c*wi+s*wr;c=next;
                }
            }
            if(len==n)break;
        }
    }
    private static void bluestein(double[] re,double[] im){
        int n=re.length,m=powerOfTwo(2*n-1);
        double[] ar=new double[m],ai=new double[m],br=new double[m],bi=new double[m];
        for(int k=0;k<n;k++){
            double angle=Math.PI*((long)k*k%(2L*n))/n,c=Math.cos(angle),s=Math.sin(angle);
            ar[k]=re[k]*c+im[k]*s;ai[k]=im[k]*c-re[k]*s;
            br[k]=c;bi[k]=s;if(k!=0){br[m-k]=c;bi[m-k]=s;}
        }
        transform(ar,ai,false);transform(br,bi,false);multiply(ar,ai,br,bi);transform(ar,ai,true);
        for(int k=0;k<n;k++){
            double angle=Math.PI*((long)k*k%(2L*n))/n,c=Math.cos(angle),s=Math.sin(angle);
            re[k]=ar[k]*c+ai[k]*s;im[k]=ai[k]*c-ar[k]*s;
        }
    }
    public static void multiply(double[] a,double[] b,double[] c,double[] d){
        for(int i=0;i<a.length;i++){double r=a[i]*c[i]-b[i]*d[i];b[i]=a[i]*d[i]+b[i]*c[i];a[i]=r;}
    }
    /** Linear convolution via FFT for nontrivial lengths. */
    public static double[] convolve(double[] a, double[] b) {
        if (a == null || b == null) throw new NullPointerException("Inputs must not be null");
        int aLen = a.length, bLen = b.length;
        if (aLen == 0 || bLen == 0) return new double[0];
        int n = aLen + bLen - 1;
        int L = powerOfTwo(n);
        double[] re1 = new double[L], im1 = new double[L];
        double[] re2 = new double[L], im2 = new double[L];
        System.arraycopy(a, 0, re1, 0, aLen);
        System.arraycopy(b, 0, re2, 0, bLen);
        transform(re1, im1, false);
        transform(re2, im2, false);
        multiply(re1, im1, re2, im2);
        transform(re1, im1, true);
        double[] result = new double[n];
        System.arraycopy(re1, 0, result, 0, n);
        return result;
    }
}
