package overtone;

import javax.swing.*;import java.awt.*;import java.awt.event.InputEvent;
public class WorkspaceTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static Overtone o; static JFrame f;
 public static void main(String[] args)throws Exception{
 SwingUtilities.invokeAndWait(()->{o=new Overtone();o.timer.stop();f=new JFrame();f.setContentPane(o);f.setSize(900,600);f.setVisible(true);});
 try{Robot robot=new Robot();robot.setAutoDelay(35);robot.waitForIdle();final Point[] points=new Point[3];
 SwingUtilities.invokeAndWait(()->{Overtone.ProcessorPane a=o.active,b=o.addProcessor(Overtone.Side.CENTER);check(a.group==b.group&&a.group.getTabCount()==2);check(o.sources.defaultMic().users==2);o.place(b,a.group,Overtone.Side.LEFT,0);check(o.groups.size()==2&&o.root instanceof JSplitPane);o.place(b,a.group,Overtone.Side.CENTER,0);check(o.groups.size()==1&&o.root==a.group&&a.group.getComponentAt(0)==b);o.place(a,a.group,Overtone.Side.CENTER,0);check(a.group.getComponentAt(0)==a);o.close(b);check(o.sources.defaultMic().users==1);o.addProcessor(Overtone.Side.CENTER);});robot.waitForIdle();
 SwingUtilities.invokeAndWait(()->{Overtone.Group g=o.active.group;Component grip=((JPanel)g.getTabComponentAt(1)).getComponent(0);points[0]=grip.getLocationOnScreen();points[0].translate(5,5);points[1]=g.getLocationOnScreen();points[1].translate(g.getWidth()-25,g.getHeight()/2);});
 robot.mouseMove(points[0].x,points[0].y);robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);robot.mouseMove(points[1].x,points[1].y);robot.waitForIdle();SwingUtilities.invokeAndWait(()->check(o.preview!=null&&o.preview.side()==Overtone.Side.RIGHT));robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);robot.waitForIdle();
 SwingUtilities.invokeAndWait(()->{check(o.groups.size()==2&&o.root instanceof JSplitPane);check(o.sources.defaultMic().users==2);o.close(o.active);check(o.groups.size()==1&&o.root instanceof Overtone.Group);o.close(o.active);check(o.groups.isEmpty()&&o.root==null);check(o.sources.defaultMic().users==0);});System.out.println("Workspace structure and real mouse drag passed");
 }finally{SwingUtilities.invokeAndWait(()->{o.disposeWorkspace();f.dispose();});}System.exit(0);
 }
}
