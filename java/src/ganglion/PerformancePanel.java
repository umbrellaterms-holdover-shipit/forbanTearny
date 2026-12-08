package ganglion;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;

/** Inclusive wall-clock counters: overlapping categories deliberately not summed. */
final class PerformancePanel extends JPanel {
    final Engine engine;final Timer timer;
    PerformancePanel(Engine engine){
        this.engine=engine;setBackground(Ganglion.BG);
        timer=new Timer(250,e->{if(isShowing())repaint();});
        addHierarchyListener(e->{if(isShowing())timer.start();else timer.stop();});
    }
    protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
        Engine.Perf p=engine.perf;int y=22;g.setColor(Ganglion.INK);g.drawString("LAST COMPLETED TICK",12,y);y+=24;
        double[] ms={p.tickMs(),p.pythonMs(),p.localMs(),p.learnMs(),p.callableMs(),engine.renderMs,engine.artRenderMs,engine.auraRenderMs};
        String[] labels={"Tick total","Python round trips ("+p.requests()+")","Local linear layers ("+p.localCalls()+")","Learning ("+p.trials()+" trials)","Functions ("+p.calls()+" calls)","Canvas paint (UI thread)","Surface preview (worker)","Aura field (worker)"};
        for(int i=0;i<labels.length;i++){
            g.setColor(Ganglion.MUTED);g.drawString(String.format(Locale.ROOT,"%s: %.1f ms",labels[i],ms[i]),12,y);y+=9;
            int width=Math.max(1,getWidth()-24);g.setColor(Ganglion.PANEL);g.fillRect(12,y,width,6);
            g.setColor(i==0?Ganglion.VIOLET:Ganglion.TEAL);g.fillRect(12,y,(int)(width*Math.min(1,ms[i]/Math.max(1,p.tickMs()))),6);y+=25;
        }
        g.setColor(Ganglion.MUTED);Engine.Adaptation a=engine.adaptation;g.drawString(engine.adaptiveLearning?"Adaptive learning: "+a.throttled()+" throttled · "+a.skippedThisTick()+" deferred this tick":"Adaptive learning off",12,y);y+=17;
        g.drawString("Learning speed: "+engine.learningSpeed+"× · deferred: "+a.skippedTotal(),12,y);y+=20;
        g.drawString("Inclusive times overlap; do not add them.",12,y);g.drawString("Learning includes its Python/function calls.",12,y+17);Engine.Worker worker=engine.worker;g.drawString(worker==null?"Local engine · no Python worker":Boolean.TRUE.equals(worker.binary)?"Binary float32 transport":"Legacy text transport",12,y+34);g.dispose();
    }
}
