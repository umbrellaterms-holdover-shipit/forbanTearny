package builder;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Point2D;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Exercise actual editor canvas mouse events, not just graph model methods. */
public final class GraphInteractionTest {
    static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    static void mouse(Component target,int id,Point p,int button,int modifiers){
        target.dispatchEvent(new MouseEvent(target,id,System.currentTimeMillis(),modifiers,p.x,p.y,1,false,button));
    }
    static void click(Component target,Point p){
        mouse(target,MouseEvent.MOUSE_PRESSED,p,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
        mouse(target,MouseEvent.MOUSE_RELEASED,p,MouseEvent.BUTTON1,0);
    }
    static void drag(Component target,Point a,Point b,int button,int mask){
        mouse(target,MouseEvent.MOUSE_PRESSED,a,button,mask);
        mouse(target,MouseEvent.MOUSE_DRAGGED,b,MouseEvent.NOBUTTON,mask);
        mouse(target,MouseEvent.MOUSE_RELEASED,b,button,0);
    }
    public static void main(String[] args)throws Exception{
        if(GraphicsEnvironment.isHeadless())throw new IllegalStateException("Needs virtual or real display");
        SwingUtilities.invokeAndWait(()->{
            JFrame frame=new JFrame("Builder graph regression");
            try{
                AtomicReference<String> status=new AtomicReference<>("");
                var panel=new DesignPanel(frame,p->{},id->{},status::set,id->{});
                frame.setContentPane(panel);frame.setSize(1280,800);frame.setVisible(true);frame.validate();
                var graph=panel.wiring;graph.fit();
                check(graph.getWidth()>300&&graph.getHeight()>200,"usable graph");
                var frequency=panel.project().node("frequency");
                click(graph,graph.screen(graph.jackAt(frequency,false,52)));
                check(panel.selectedPortText().contains("Produced output")&&panel.selectedPortText().contains("Not observed"),"pre-run output inspector");
                graph.addAt(BuilderProject.Kind.NUMBER,new Point2D.Double(40,420));
                var sink=panel.project().nodes().get(panel.project().nodes().size()-1);graph.fit();
                int before=panel.project().wires().size();
                Point start=graph.screen(graph.jackAt(frequency,false,52)),end=graph.screen(graph.jackAt(sink,true,52));
                drag(graph,start,end,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
                check(panel.project().wires().size()==before+1,"drag actual output to input");
                check(panel.selectedPortText().contains("Accepted input"),"inspect connected input");
                click(graph,graph.screen(graph.jackAt(panel.project().node("waveform"),true,52)));
                check(panel.selectedPortText().contains("PCM"),"typed input");
                var old=(Point2D.Double)graph.positions.get("frequency").clone();var oldLayout=panel.project().node("frequency");
                Point body=graph.screen(new Point2D.Double(old.x+90,old.y+25));
                drag(graph,body,new Point(body.x+40,body.y+20),MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
                check(graph.positions.get("frequency").distance(old)>10,"free graph placement");
                check(panel.project().node("frequency").equals(oldLayout),"graph drag must not move UI layout");
                double ox=graph.ox;drag(graph,new Point(10,10),new Point(50,40),MouseEvent.BUTTON2,InputEvent.BUTTON2_DOWN_MASK);
                check(graph.ox!=ox,"middle pan");
                panel.setLocked(true);graph.fit();
                var port=panel.project().node("frequency").out();
                panel.setSnapshot(Map.of(port,new TraceModel.Reading(port,PortTrace.Kind.PRODUCED,7,1000,System.nanoTime())),System.nanoTime());
                click(graph,graph.screen(graph.jackAt(frequency,false,52)));
                check(panel.selectedPortText().contains("7 events"),"live port inspection during run");
                check(panel.project().wires().size()==before+1,"live inspection does not edit");
            }finally{frame.dispose();}
        });
        System.out.println("GraphInteractionTest passed");
    }
}
