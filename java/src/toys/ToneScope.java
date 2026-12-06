package toys;

import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Map;

final class ToneScope extends JPanel {
    private Map<?,?> audio=Map.of();
    ToneScope(){setBackground(Theme.FIELD);setPreferredSize(new Dimension(600,240));}
    void data(Object value){audio=value instanceof Map<?,?> m?m:Map.of();repaint();}
    @Override protected void paintComponent(Graphics g){
        super.paintComponent(g);
        Graphics2D p=(Graphics2D)g.create();
        p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        int w=getWidth(),h=getHeight(),left=38,right=w-18;
        p.setColor(Theme.MUTED);p.drawString("OSCILLOSCOPE   /   FIRST 25 ms",14,19);
        if(audio.get("envelope") instanceof List<?> channels&&!channels.isEmpty()){
            int lane=Math.max(1,(h-45)/channels.size());
            for(int c=0;c<channels.size();c++){
                int mid=27+c*lane+lane/2,amp=Math.max(1,lane/2-8);
                p.setColor(Theme.BORDER);
                for(int i=0;i<=10;i++){int x=left+(right-left)*i/10;p.drawLine(x,mid-amp,x,mid+amp);}
                p.drawLine(left,mid,right,mid);
                p.setColor(c==0?Theme.ACCENT:Theme.VIOLET);p.drawString(c==0?"L":"R",14,mid);
                List<?> points=(List<?>)channels.get(c);
                for(int i=0;i<points.size();i++){
                    List<?> v=(List<?>)points.get(i);
                    double a=((Number)v.get(0)).doubleValue(),b=((Number)v.get(1)).doubleValue();
                    int x=left+i*(right-left)/Math.max(1,points.size()-1);
                    p.drawLine(x,mid-(int)(Math.max(-1,Math.min(1,b))*amp),x,mid-(int)(Math.max(-1,Math.min(1,a))*amp));
                }
            }
        }else p.drawString("Render a block to see its waveform.",14,48);
        p.dispose();
    }
}
