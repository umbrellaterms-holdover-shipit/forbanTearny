package ganglion;

import javax.swing.*;
import java.awt.*;
import java.util.*;
/** Wall-clock diagnostics only; rendering never drives execution. */
final class StreamMonitor extends JPanel {
    final ArrayDeque<Engine.StreamStats> history=new ArrayDeque<>();
    Engine current;long last=-1;Engine.StreamStats latest;
    StreamMonitor(){setBackground(Ganglion.BG);setPreferredSize(new Dimension(320,360));}
    void update(Engine engine){
        if(current!=engine){history.clear();last=-1;current=engine;}
        latest=engine.streamStats;
        if(latest.blocks()!=last){last=latest.blocks();history.addLast(latest);while(history.size()>180)history.removeFirst();}
        if(isShowing())repaint();
    }
    protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        int w=getWidth(),h=getHeight();g.setColor(Ganglion.INK);g.drawString("STREAM CLOCKS · 48 kHz",12,20);
        if(latest==null){g.drawString("Run a graph to measure it",12,42);g.dispose();return;}
        g.setColor(Ganglion.MUTED);g.drawString(String.format(Locale.ROOT,"Block %.1f ms · work %.1f ms",latest.blockMs(),latest.workMs()),12,38);
        g.drawString(String.format(Locale.ROOT,"Capture backlog %.1f ms",latest.queued()*1000.0/48000),12,56);
        g.drawString("Lost capture samples: "+latest.captureDropped(),12,74);
        g.drawString("Late blocks: "+latest.lateBlocks()+" · Playback drops: "+latest.playbackDropped(),12,92);
        if(current!=null){AudioOutput audio=current.audio;g.drawString(String.format(Locale.ROOT,"Playback pending %.1f ms%s",Math.max(audio.pendingFrames(),current.mixerOutputs.pendingFrames())*1000.0/48000,audio.paced||current.mixerOutputs.paced()?" · pacing graph":""),12,110);}
        int panel=Math.max(35,(h-134)/3);
        chart(g,"Execution / available time",12,122,w-24,panel,s->s.blockMs()==0?0:s.workMs()/s.blockMs(),1,Ganglion.VIOLET);
        chart(g,"Capture backlog (ms)",12,122+panel,w-24,panel,s->s.queued()*1000.0/48000,Math.max(100,latest.blockMs()),Ganglion.TEAL);
        chart(g,"Cumulative lost capture samples",12,122+2*panel,w-24,panel,s->s.captureDropped(),1,Ganglion.RED);
        g.dispose();
    }
    void chart(Graphics2D g,String name,int x,int y,int w,int h,java.util.function.ToDoubleFunction<Engine.StreamStats> fn,double floor,Color c){
        if(w<20||h<25)return;g.setColor(Ganglion.MUTED);g.drawString(name,x,y+12);
        int top=y+17,bottom=y+h-5;g.setColor(Ganglion.PANEL);g.fillRect(x,top,w,bottom-top);
        double max=floor;for(var s:history)max=Math.max(max,fn.applyAsDouble(s));g.setColor(c);
        int i=0,px=0,py=0;for(var s:history){int tx=x+(int)((w-1.0)*i/Math.max(1,history.size()-1)),ty=bottom-(int)((bottom-top-1)*fn.applyAsDouble(s)/Math.max(1e-9,max));if(i>0)g.drawLine(px,py,tx,ty);else g.fillOval(tx,ty,3,3);i++;px=tx;py=ty;}
    }
}
