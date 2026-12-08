package overtone;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;
import java.util.Locale;

final class AmplitudeGraph extends JPanel {
    static final Color INK=Overtone.INK, MUTED=Overtone.MUTED, CYAN=new Color(0x36DFFF), VIOLET=new Color(0xA15AFF);
    static final float[] EMPTY={0};
    AudioSources.Source source;
    float[] lastFrame,cachedSamples,cachedPeaks;
    int cachedColumns;boolean fit=true;
    String lastStatus="";
    AmplitudeGraph(){setBackground(Overtone.BG);setMinimumSize(new Dimension(0,0));}
    static float[] extrema(float[] a,int columns) {
        float[] p=new float[columns*2];
        for(int x=0;x<columns;x++) {
            int lo=(int)((long)x*a.length/columns), hi=(int)((long)(x+1)*a.length/columns);
            hi=Math.max(lo+1,hi); float min=Float.POSITIVE_INFINITY,max=Float.NEGATIVE_INFINITY;
            for(int i=lo;i<hi;i++){min=Math.min(min,a[i]);max=Math.max(max,a[i]);}
            p[2*x]=min;p[2*x+1]=max;
        }return p;
    }
    static String time(double t,boolean live){if(live)return t>=-0.0001?"Now":String.format(Locale.ROOT,"%.0f s",t);if(t<60)return String.format(Locale.ROOT,"%.1f s",t);return String.format(Locale.ROOT,"%d:%02d",(int)t/60,(int)t%60);}
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics); Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w=getWidth(),h=getHeight(),left=w<350?55:78,top=34,right=w-18,bottom=h-42;
        g.setPaint(new GradientPaint(0,0,new Color(0x080B16),w,h,new Color(0x111025)));g.fillRect(0,0,w,h);
        
        String status=source==null?"No source":source.status;lastStatus=status;lastFrame=source==null?null:source.frame;g.setFont(new Font("Segoe UI",Font.PLAIN,11)); g.setColor(new Color(0x48DCC6));if(status.startsWith("Microphone unavailable")||status.startsWith("Could not"))g.setColor(new Color(0xE9AA67));g.fillOval(12,12,7,7);g.setColor(MUTED);g.drawString(status,24,19);
        if(right<=left||bottom<=top){g.dispose();return;}
        int pw=right-left,ph=bottom-top; double mid=(top+bottom)/2.0, half=ph/2.0;
        boolean scrolling=source!=null&&source.live;float[] a=lastFrame==null||lastFrame.length==0?EMPTY:lastFrame;
        double scale=1; if(fit){double peak=0;for(float v:a)peak=Math.max(peak,Math.abs(v));scale=Math.max(.01,Math.pow(10,Math.ceil(Math.log10(Math.max(.001,peak))*3)/3));}
        half/=scale;
        double duration=scrolling?AudioSources.SECONDS:(source==null||a==EMPTY?0:a.length/source.rate);
        int ticks=ph<180?4:10;for(int i=0;i<=ticks;i++){
            int y=top+ph*i/ticks;g.setColor(i==ticks/2?new Color(0x404C6A):new Color(0x1C2339));g.drawLine(left,y,right,y);
            String label=String.format(Locale.ROOT,scale<.1?"%.3f":"%.2f",scale*(1-i*2.0/ticks));g.setColor(MUTED);g.drawString(label,left-12-g.getFontMetrics().stringWidth(label),y+4);
            int x=left+pw*i/ticks;g.setColor(new Color(0x1C2339));g.drawLine(x,top,x,bottom);
            if(i==0||i==ticks||pw>=650||i%2==0&&pw>=280){String s=time(duration*i/ticks-(scrolling?duration:0),scrolling);g.setColor(MUTED);g.drawString(s,x-g.getFontMetrics().stringWidth(s)/2,bottom+18);}
        }
        g.setColor(new Color(0x4C5D7E));g.drawLine(left,top,left,bottom);g.drawLine(left,bottom,right,bottom);
        g.setColor(INK);g.drawString("Time",(left+right-g.getFontMetrics().stringWidth("Time"))/2,bottom+34);
        Graphics2D label=(Graphics2D)g.create();label.rotate(-Math.PI/2);if(w>=350)label.drawString("Amplitude",-(top+bottom+label.getFontMetrics().stringWidth("Amplitude"))/2,14);label.dispose();
        int columns=Math.max(2,(int)Math.ceil(pw*g.getTransform().getScaleX()));
        Shape clip=g.getClip();g.clipRect(left,top,pw+1,ph+1);
        if(a.length>=columns){
            float[] p;if(!scrolling&&a==cachedSamples&&columns==cachedColumns){p=cachedPeaks;}else{p=extrema(a,columns);if(!scrolling){cachedSamples=a;cachedColumns=columns;cachedPeaks=p;}}Path2D.Double outline=new Path2D.Double();
            for(int x=0;x<columns;x++){double xx=left+(double)x*pw/(columns-1), yy=mid-p[2*x+1]*half;if(x==0)outline.moveTo(xx,yy);else outline.lineTo(xx,yy);}
            for(int x=columns-1;x>=0;x--)outline.lineTo(left+(double)x*pw/(columns-1),mid-p[2*x]*half);outline.closePath();
            g.setPaint(new LinearGradientPaint(left,0,right,0,new float[]{0,.5f,1},new Color[]{CYAN,VIOLET,CYAN}));
            g.setComposite(AlphaComposite.SrcOver.derive(.09f));g.setStroke(new BasicStroke(9,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(outline);
            g.setComposite(AlphaComposite.SrcOver.derive(.19f));g.setStroke(new BasicStroke(3,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(outline);
            g.setComposite(AlphaComposite.SrcOver.derive(.78f));g.fill(outline);g.setComposite(AlphaComposite.SrcOver);g.setStroke(new BasicStroke(.7f));g.draw(outline);
        }else{
            Path2D.Double path=new Path2D.Double();for(int i=0;i<a.length;i++){double x=left+(double)i*pw/Math.max(1,a.length-1),y=mid-a[i]*half;if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}if(a.length==1)path.lineTo(right,mid-a[0]*half);
            g.setColor(CYAN);g.setStroke(new BasicStroke(1.3f));g.draw(path);
        }
        g.setClip(clip);g.dispose();
    }
}
