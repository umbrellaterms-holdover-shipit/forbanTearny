package builder;

import shared.Theme;
import shared.UsageTelemetry;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** B01: compiler bench with actual per-port computation activity. */
public final class BuilderWindow {
    private BuilderWindow(){}
    public static void show(){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(BuilderWindow::show);return;}
        Theme.install(); new Window().open();
    }
    private static final class Window {
        final JFrame frame=new JFrame("Playground Builder");
        final JTextArea source=new JTextArea(BuilderExample.SOURCE), console=new JTextArea();
        final JLabel status=new JLabel("Ready to compile real Java.");
        final StringBuilder log=new StringBuilder();
        final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"builder-compiler");t.setDaemon(true);return t;});
        final Graph graph=new Graph();
        final javax.swing.Timer refresh=new javax.swing.Timer(40,e->refresh());
        volatile TraceModel model;
        volatile JavaBuild.Control control;
        volatile Process process;
        volatile boolean closed;
        JavaBuild.Build lastGood;
        JButton run,stop,again;
        void open(){
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            frame.setLayout(new BorderLayout(8,8));
            JPanel bar=Theme.row();
            run=Theme.action("Build and run",()->start(false));
            again=Theme.action("Run last build",()->start(true));
            stop=Theme.action("Stop",this::stop);
            stop.setEnabled(false);again.setEnabled(false);
            bar.add(run);bar.add(again);bar.add(stop);
            frame.add(bar,BorderLayout.NORTH);
            source.setFont(new Font(Font.MONOSPACED,Font.PLAIN,13));
            console.setFont(source.getFont());console.setEditable(false);
            JTabbedPane tabs=new JTabbedPane();
            tabs.addTab("Generated Java",new JScrollPane(source));
            tabs.addTab("Compiler / process output",new JScrollPane(console));
            JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,graph,tabs);
            split.setResizeWeight(.58);split.setDividerLocation(620);
            frame.add(split,BorderLayout.CENTER);frame.add(status,BorderLayout.SOUTH);
            Theme.frame(frame,"Builder · Computational microscope","B01 / real Java compilation and live port activity");
            frame.setSize(1180,720);frame.setLocationByPlatform(true);
            frame.addWindowListener(new WindowAdapter(){@Override public void windowClosed(WindowEvent e){
                closed=true;refresh.stop();JavaBuild.Control c=control;if(c!=null)c.cancel();worker.shutdownNow();
            }});
            frame.setVisible(true);refresh.start();
        }
        void start(boolean reuse){
            if(control!=null || reuse&&lastGood==null)return;
            String text=source.getText();
            JavaBuild.Build prior=lastGood;
            var task=new JavaBuild.Control();control=task;
            String token=UUID.randomUUID().toString().replace("-","");
            model=new TraceModel(token);graph.model=model;
            synchronized(log){log.setLength(0);}
            status.setText(reuse?"Starting last successful build…":"Compiling Java…");
            run.setEnabled(false);again.setEnabled(false);stop.setEnabled(true);
            worker.submit(()->{
                long began=System.nanoTime();boolean ok=false;
                String operation=reuse?"builder-run":"builder-build";
                try{
                    JavaBuild.Build build=prior;
                    if(!reuse){
                        Path root=Path.of(System.getProperty("user.home"),".forbantearny","builder","builds");
                        var result=JavaBuild.compile(BuilderExample.spec(root,text),JavaBuild.discover(),task);
                        JavaBuild.append(log,result.diagnostics());
                        if(!result.success()){finish(task,"Compilation failed. Last successful build preserved.",null);return;}
                        build=result.build();
                        JavaBuild.Build completed=build;
                        SwingUtilities.invokeLater(()->{if(!closed)lastGood=completed;});
                    }
                    TraceModel session=model;
                    process=JavaBuild.launch(build,token,line->{if(!session.accept(line))JavaBuild.append(log,line);},task);
                    ok=true;
                    SwingUtilities.invokeLater(()->{if(!closed && control==task)status.setText("Running independent JVM · live activity");});
                    int exit=process.waitFor(); process=null;
                    finish(task,task.cancelled()?"Stopped.":"Process exited: "+exit,null);
                }catch(Exception e){
                    if(!task.cancelled()){JavaBuild.append(log,e.toString());UsageTelemetry.reportFailure(frame,operation,e);}
                    finish(task,task.cancelled()?"Stopped.":"Build/run failed. See output.",null);
                }finally{
                    UsageTelemetry.nativeOperation(frame,operation,false,ok,(System.nanoTime()-began)/1_000_000);
                }
            });
        }
        void finish(JavaBuild.Control task,String text,Void unused){
            SwingUtilities.invokeLater(()->{
                if(closed || control!=task)return;
                control=null;status.setText(text);run.setEnabled(true);again.setEnabled(lastGood!=null);stop.setEnabled(false);
            });
        }
        void stop(){
            JavaBuild.Control c=control;
            if(c!=null){c.cancel();status.setText("Stopping…");stop.setEnabled(false);UsageTelemetry.nativeOperation(frame,"builder-stop",false,true,0);}
        }
        void refresh(){
            graph.repaint();
            String text=JavaBuild.read(log);
            if(!console.getText().equals(text)){console.setText(text);console.setCaretPosition(console.getDocument().getLength());}
        }
    }
    private record Point(String id,int x,int y,String label){}
    private record Wire(String id,int x1,int y1,int x2,int y2){}
    private static final class Graph extends JPanel {
        volatile TraceModel model;
        final Point[] ports={
            new Point("source.value",170,107,"value"),new Point("source.idle",170,159,"idle"),
            new Point("transform.in",300,107,"in"),new Point("transform.out",430,107,"out"),
            new Point("sink.in",520,107,"in"),new Point("reject.in",300,260,"reject")
        };
        final Wire[] wires={new Wire("edge.a",170,107,300,107),new Wire("edge.b",170,107,300,260),new Wire("edge.c",430,107,520,107)};
        Graph(){setBackground(Theme.FIELD);setPreferredSize(new Dimension(620,440));}
        double glow(TraceModel.Reading r,long now){
            return r==null||r.count()==0?0:Math.exp(-Math.max(0,now-r.receivedNanos())/290_000_000.0);
        }
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            double scale=Math.min(getWidth()/660.0,getHeight()/400.0);
            g.translate((getWidth()-660*scale)/2,(getHeight()-400*scale)/2);g.scale(scale,scale);
            Map<String,TraceModel.Reading> values=model==null?Map.of():model.readings();long now=System.nanoTime();
            g.setColor(Theme.BORDER);for(int x=10;x<660;x+=20)for(int y=10;y<400;y+=20)g.fillOval(x,y,1,1);
            g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,16));g.setColor(Theme.TEXT);g.drawString("Live computation",25,35);
            for(Wire w:wires){
                double a=glow(values.get(w.id),now);g.setColor(a>.1?new Color(100,220,196,(int)(90+165*a)):Theme.BORDER);
                g.setStroke(new BasicStroke((float)(1.5+3*a)));
                var path=new java.awt.geom.CubicCurve2D.Double(w.x1,w.y1,(w.x1+w.x2)/2.0,w.y1,(w.x1+w.x2)/2.0,w.y2,w.x2,w.y2);g.draw(path);
            }
            box(g,30,65,140,125,"Producer");box(g,300,65,130,82,"Transform");box(g,520,65,110,82,"Sink");box(g,300,220,130,82,"Rejector");
            for(Point p:ports){
                TraceModel.Reading r=values.get(p.id);double a=glow(r,now);
                Color c=r!=null&&r.kind()==PortTrace.Kind.FAILED?new Color(255,120,115):Theme.ACCENT;
                if(a>.02){g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),(int)(90*a)));int radius=(int)(8+15*a);g.fillOval(p.x-radius,p.y-radius,radius*2,radius*2);}
                g.setColor(a>.1?c:Theme.MUTED);g.fillOval(p.x-5,p.y-5,10,10);
                g.setFont(new Font(Font.MONOSPACED,Font.PLAIN,11));
                String text=p.label+" "+(r==null?"—":r.count());
                int tx=p.x==170||p.x==430?p.x-10-g.getFontMetrics().stringWidth(text):p.x+10;
                g.drawString(text,tx,p.y+4);
            }
            g.setColor(Theme.MUTED);g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
            g.drawString("Green: observed activity   Red: actual failure   Gray: idle / not yet observed",25,350);
            g.drawString(model==null?"Awaiting a compiled run.":"Trace sequence gaps: "+model.gaps()+"  ·  Rejected records: "+model.discarded(),25,372);
            g.dispose();
        }
        void box(Graphics2D g,int x,int y,int w,int h,String name){
            g.setStroke(new BasicStroke(1));g.setColor(Theme.PANEL);g.fillRoundRect(x,y,w,h,14,14);
            g.setColor(Theme.BORDER);g.drawRoundRect(x,y,w,h,14,14);g.setColor(Theme.TEXT);g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,13));g.drawString(name,x+12,y+22);
        }
    }
}
