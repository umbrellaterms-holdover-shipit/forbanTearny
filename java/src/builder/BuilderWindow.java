package builder;

import shared.Theme;
import shared.UsageTelemetry;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.table.DefaultTableModel;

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
        JButton run,stop,again,buildOnly,jdkButton;
        final JCheckBox traceEnabled=new JCheckBox("Trace enabled",true),freeze=new JCheckBox("Freeze display");
        final DefaultListModel<CompilerDiagnostics.Entry> diagnosticModel=new DefaultListModel<>();
        final JList<CompilerDiagnostics.Entry> diagnostics=new JList<>(diagnosticModel);
        final DefaultTableModel portModel=new DefaultTableModel(new String[]{"Port / edge","Kind","Count","Approx. Hz","Last activity (ms)","Last duration (ms)","Max duration (ms)"},0){
            @Override public boolean isCellEditable(int row,int col){return false;}
        };
        final JTable ports=new JTable(portModel);
        JTabbedPane tabs,workspace;
        JSplitPane split;
        JButton toolsButton;
        boolean toolsVisible;
        TimelinePanel timeline;
        boolean replaying;
        DesignPanel design;
        boolean visual=true;
        String lastGoodSource="",lastGoodFile="";
        BuilderProject lastGoodDesign;
        String diagnosticSource="";
        Path selectedJavac;
        Map<String,TraceModel.PortDetail> displayed=Map.of();
        long displayNanos;
        String lastConsole="";
        void open(){
            frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            frame.setLayout(new BorderLayout(8,8));
            JPanel bar=new JPanel(new FlowLayout(FlowLayout.LEFT,5,4));bar.setOpaque(false);
            run=BuilderChrome.button("Build and run",()->start(false,true));
            buildOnly=BuilderChrome.button("Build only",()->start(false,false));
            again=BuilderChrome.button("Run last build",()->start(true,true));
            jdkButton=BuilderChrome.button("Choose JDK",this::chooseJdk);
            traceEnabled.addActionListener(e->UsageTelemetry.nativeOperation(frame,"builder-trace",false,true,0));
            freeze.addActionListener(e->{
                graph.frozen=freeze.isSelected();
                if(!freeze.isSelected()&&replaying){replaying=false;timeline.live();}
                UsageTelemetry.nativeOperation(frame,"builder-freeze",false,true,0);
            });
            stop=BuilderChrome.button("Stop",this::stop);
            stop.setEnabled(false);again.setEnabled(false);
            bar.add(run);bar.add(stop);
            JButton buildMenu=BuilderChrome.button("Build ▾",()->{});JPopupMenu menu=new JPopupMenu();menu.add(buildOnly);menu.add(again);menu.add(jdkButton);menu.add(traceEnabled);menu.add(freeze);buildMenu.addActionListener(e->menu.show(buildMenu,0,buildMenu.getHeight()));bar.add(buildMenu);
            toolsButton=BuilderChrome.button("Tools ▾",()->setToolsVisible(!toolsVisible));bar.add(toolsButton);
            bar.add(Theme.caption("Design · compile · observe"));
            frame.add(bar,BorderLayout.NORTH);
            source.setFont(new Font(Font.MONOSPACED,Font.PLAIN,13));
            console.setFont(source.getFont());console.setEditable(false);
            tabs=new JTabbedPane();
            tabs.addTab("Generated Java",new JScrollPane(source));
            tabs.addTab("Compiler / process output",new JScrollPane(console));
            tabs.addTab("Diagnostics",new JScrollPane(diagnostics));
            tabs.addTab("Ports",new JScrollPane(ports));
            timeline=new TimelinePanel(frame,()->model,this::replayFrame,()->{replaying=false;freeze.setSelected(false);graph.frozen=false;displayed=Map.of();refresh();});
            tabs.addTab("Timing / replay",timeline);BuilderChrome.tabs(tabs);
            ports.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            diagnostics.addListSelectionListener(e->{if(!e.getValueIsAdjusting())jumpToDiagnostic();});
            graph.onSelect=id->{
                setToolsVisible(true);tabs.setSelectedIndex(3);
                for(int i=0;i<portModel.getRowCount();i++)if(id.equals(portModel.getValueAt(i,0))){
                    ports.setRowSelectionInterval(i,i);ports.scrollRectToVisible(ports.getCellRect(i,0,true));break;
                }
                UsageTelemetry.nativeOperation(frame,"builder-inspect",false,true,0);
            };
            design=new DesignPanel(frame,p->{
                if(visual){replaying=false;freeze.setSelected(false);graph.frozen=false;timeline.clear();model=null;graph.model=null;displayed=Map.of();portModel.setRowCount(0);graph.snapshot=Map.of();design.setSnapshot(Map.of(),0);
                    source.setText(ProjectGenerator.generate(p));source.setCaretPosition(0);
                    status.setText(p.missingInputs().isEmpty()?"Design ready to build.":"Connect required inputs before building.");}
                updateRunLast();
            },graph.onSelect,status::setText,id->{UsageTelemetry.nativeOperation(frame,"builder-experiment-open",false,true,0);ExperimentPanel.show(frame,id,selectedJavac);});
            workspace=new JTabbedPane();
            workspace.addTab("Design application",design);
            workspace.addTab("Trace example",graph);BuilderChrome.tabs(workspace);
            source.setEditable(false);source.setText(ProjectGenerator.generate(design.project()));source.setCaretPosition(0);
            workspace.addChangeListener(e->{
                if(control!=null)return;
                visual=workspace.getSelectedIndex()==0;
                source.setEditable(!visual);
                source.setText(visual?ProjectGenerator.generate(design.project()):BuilderExample.SOURCE);
                source.setCaretPosition(0);updateRunLast();
                replaying=false;freeze.setSelected(false);graph.frozen=false;timeline.clear();model=null;displayed=Map.of();portModel.setRowCount(0);graph.snapshot=Map.of();design.setSnapshot(Map.of(),0);
                status.setText(visual?"Design an application, then build and run.":"Editable compiler / trace example.");
            });
            split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,workspace,tabs);BuilderChrome.split(split);
            split.setResizeWeight(1);split.setOneTouchExpandable(false);tabs.setVisible(false);split.setDividerSize(0);
            frame.add(split,BorderLayout.CENTER);frame.add(status,BorderLayout.SOUTH);
            frame.getRootPane().setBorder(Theme.inset(6));frame.getContentPane().setBackground(Theme.BG);bar.add(BuilderChrome.button("Settings",()->shared.PlaygroundSettings.show(frame)));
            UsageTelemetry.register(frame);
            Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(Math.min(1450,screen.width),Math.min(850,screen.height));frame.setLocationByPlatform(true);
            frame.addWindowListener(new WindowAdapter(){
                @Override public void windowClosing(WindowEvent e){if(design.confirmDiscard())frame.dispose();}
                @Override public void windowClosed(WindowEvent e){
                closed=true;refresh.stop();timeline.clear();JavaBuild.Control c=control;if(c!=null)c.cancel();worker.shutdownNow();
            }});
            frame.setVisible(true);setToolsVisible(false);refresh.start();
        }
        void setToolsVisible(boolean visible){
            if(split==null)return;toolsVisible=visible;tabs.setVisible(visible);split.setDividerSize(visible?5:0);
            split.setDividerLocation(visible?Math.max(200,split.getWidth()-390):split.getWidth());
            toolsButton.setText(visible?"Hide tools":"Tools ▾");
            split.revalidate();split.repaint();
        }
        void updateRunLast(){
            if(again==null||control!=null)return;
            again.setEnabled(lastGood!=null&&lastGoodFile.equals(visual?ProjectGenerator.FILE:"PulseGarden.java")&&
                    (!visual||design.folder()==null&&lastGoodDesign!=null&&lastGoodDesign.equals(design.project())));
        }
        void chooseJdk(){
            Object[] options={"Choose javac","Automatic","Cancel"};
            int answer=JOptionPane.showOptionDialog(frame,"Use an installed JDK. No download is needed.",
                    "Compiler",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,options,options[0]);
            if(answer==1){selectedJavac=null;status.setText("Compiler: automatic");}
            else if(answer==0){
                JFileChooser chooser=new JFileChooser();chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
                if(chooser.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return;
                try{selectedJavac=JavaBuild.selected(chooser.getSelectedFile().toPath()).javac();status.setText("Compiler: "+selectedJavac);}
                catch(Exception e){status.setText(e.getMessage());return;}
            }else return;
            UsageTelemetry.nativeOperation(frame,"builder-jdk",false,true,0);
        }
        void jumpToDiagnostic(){
            var d=diagnostics.getSelectedValue();
            if(d==null||!(d.file().endsWith("PulseGarden.java")||d.file().endsWith(ProjectGenerator.FILE)))return;
            if(!source.getText().equals(diagnosticSource)){
                status.setText("Source changed after compilation; rebuild to navigate errors.");return;
            }
            try{
                int line=Math.min(source.getLineCount()-1,Math.max(0,d.line()-1));
                int start=source.getLineStartOffset(line),end=source.getLineEndOffset(line);
                int position=Math.min(end, start+Math.max(0,d.column()-1));
                tabs.setSelectedIndex(0);source.requestFocusInWindow();source.setCaretPosition(position);
                source.moveCaretPosition(Math.min(end,position+1));
                UsageTelemetry.nativeOperation(frame,"builder-diagnostic",false,true,0);
            }catch(javax.swing.text.BadLocationException ignored){}
        }
        void start(boolean reuse,boolean launch){
            if(control!=null || reuse&&lastGood==null)return;
            boolean visualRun=visual;
            BuilderProject project=visualRun?design.project():null;
            Path projectRoot=visualRun?design.folder():null;
            if(projectRoot!=null&&reuse){status.setText("Build project again to include current handwritten sources.");return;}
            if(visualRun&&!project.missingInputs().isEmpty()){status.setText("Connect all required input ports before building.");return;}
            String file=visualRun?ProjectGenerator.FILE:"PulseGarden.java";
            String text=reuse?lastGoodSource:source.getText();
            workspace.setEnabledAt(0,visualRun);workspace.setEnabledAt(1,!visualRun);design.setLocked(true);source.setEditable(false);
            diagnosticSource=text;diagnosticModel.clear();
            JavaBuild.Build prior=lastGood;
            Path compiler=selectedJavac;
            boolean tracing=traceEnabled.isSelected();
            freeze.setSelected(false);graph.frozen=false;replaying=false;timeline.clear();
            displayed=Map.of();portModel.setRowCount(0);
            var task=new JavaBuild.Control();control=task;
            String token=UUID.randomUUID().toString().replace("-","");
            model=new TraceModel(token);graph.model=model;
            if(visualRun&&launch)design.showWiring();
            synchronized(log){log.setLength(0);}
            status.setText(reuse?"Starting last successful build…":"Compiling Java…");
            run.setEnabled(false);buildOnly.setEnabled(false);again.setEnabled(false);jdkButton.setEnabled(false);traceEnabled.setEnabled(false);stop.setEnabled(true);
            worker.submit(()->{
                long began=System.nanoTime();boolean ok=false;
                String operation=reuse?"builder-run":"builder-build";
                try{
                    JavaBuild.Build build=prior;
                    if(!reuse){
                        Path root=Path.of(System.getProperty("user.home"),".forbantearny","builder","builds");
                        var spec=visualRun?(projectRoot==null?ProjectGenerator.spec(root,project):ProjectFolder.spec(projectRoot,project)):BuilderExample.spec(root,text);
                        var result=JavaBuild.compile(spec,compiler==null?JavaBuild.discover():JavaBuild.selected(compiler),task,prior);
                        SwingUtilities.invokeLater(()->{
                            if(closed||control!=task)return;
                            for(var entry:result.entries())diagnosticModel.addElement(entry);
                            if(!result.success()){setToolsVisible(true);tabs.setSelectedIndex(diagnosticModel.isEmpty()?1:2);}
                        });
                        JavaBuild.append(log,result.diagnostics());
                        if(!result.success()){finish(task,"Compilation failed. Last successful build preserved.",null);return;}
                        build=result.build();
                        JavaBuild.Build completed=build;
                        SwingUtilities.invokeLater(()->{if(!closed){lastGood=completed;lastGoodSource=text;lastGoodFile=file;lastGoodDesign=project;}});
                    }
                    if(!launch){ok=true;finish(task,"Build successful. Ready to run.",null);return;}
                    TraceModel session=model;
                    process=JavaBuild.launch(build,tracing?token:"",line->{if(!session.accept(line))JavaBuild.append(log,line);},task);
                    SwingUtilities.invokeLater(()->{if(!closed && control==task)status.setText(tracing?"Running independent JVM · live activity":"Running independent JVM · tracing disabled");});
                    int exit=process.waitFor(); process=null;ok=exit==0||task.cancelled();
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
                control=null;status.setText(text);if(text.startsWith("Build/run failed")||text.startsWith("Process exited: ")&&!text.endsWith(": 0")){setToolsVisible(true);tabs.setSelectedIndex(1);}run.setEnabled(true);buildOnly.setEnabled(true);jdkButton.setEnabled(true);traceEnabled.setEnabled(true);stop.setEnabled(false);
                workspace.setEnabledAt(0,true);workspace.setEnabledAt(1,true);design.setLocked(false);source.setEditable(!visual);updateRunLast();
            });
        }
        void stop(){
            JavaBuild.Control c=control;
            if(c!=null){c.cancel();status.setText("Stopping…");stop.setEnabled(false);UsageTelemetry.nativeOperation(frame,"builder-stop",false,true,0);}
        }
        static String durationText(long n){return n<0?"—":String.format(Locale.ROOT,"%.3f",n/1e6);}
        void replayFrame(TracePlayback.Frame frame){
            replaying=true;freeze.setSelected(true);graph.frozen=true;
            graph.snapshot=frame.readings();graph.snapshotNanos=frame.now();design.setSnapshot(graph.snapshot,frame.now());graph.repaint();
            displayed=Map.of();portModel.setRowCount(0);
            frame.readings().forEach((id,r)->{
                var timing=frame.timing().get(id);
                portModel.addRow(new Object[]{id,r.kind(),r.count(),"—",r.count()==0?"—":r.nanos()/1_000_000,timing==null?"—":durationText(timing.lastNanos()),timing==null?"—":durationText(timing.maxNanos())});
            });
        }
        void refresh(){
            timeline.checkSource();
            if(replaying&&!freeze.isSelected())replaying=false;
            if(!freeze.isSelected()){
                var next=model==null?Map.<String,TraceModel.PortDetail>of():model.details();
                if(!next.equals(displayed)){
                    String selected=ports.getSelectedRow()<0?null:String.valueOf(portModel.getValueAt(ports.getSelectedRow(),0));
                    displayed=next;portModel.setRowCount(0);
                    var timings=model==null?Map.<String,TraceModel.Timing>of():model.timing();
                    next.forEach((id,d)->{
                        var r=d.reading();
                        portModel.addRow(new Object[]{id,r.kind(),r.count(),Double.isNaN(d.approximateRate())?"—":String.format(Locale.ROOT,"%.1f",d.approximateRate()),r.count()==0?"—":r.nanos()/1_000_000,timings.containsKey(id)?durationText(timings.get(id).lastNanos()):"—",timings.containsKey(id)?durationText(timings.get(id).maxNanos()):"—"});
                    });
                    if(selected!=null)for(int i=0;i<portModel.getRowCount();i++)if(selected.equals(portModel.getValueAt(i,0))){ports.setRowSelectionInterval(i,i);break;}
                }
                displayNanos=System.nanoTime();
                graph.snapshot=model==null?Map.of():model.readings();graph.snapshotNanos=displayNanos;
                design.setSnapshot(graph.snapshot,displayNanos);
            }
            graph.repaint();
            String text=JavaBuild.read(log);
            if(!lastConsole.equals(text)){lastConsole=text;console.setText(text);console.setCaretPosition(console.getDocument().getLength());}
        }
    }
    private record Point(String id,int x,int y,String label){}
    private record Wire(String id,int x1,int y1,int x2,int y2){}
    private static final class Graph extends JPanel {
        volatile TraceModel model;
        Map<String,TraceModel.Reading> snapshot=Map.of();
        long snapshotNanos;
        boolean frozen;
        java.util.function.Consumer<String> onSelect=id->{};
        final Point[] ports={
            new Point("source.value",170,107,"value"),new Point("source.idle",170,159,"idle"),
            new Point("transform.in",300,107,"in"),new Point("transform.out",430,107,"out"),
            new Point("sink.in",520,107,"in"),new Point("reject.in",300,260,"reject")
        };
        final Wire[] wires={new Wire("edge.a",170,107,300,107),new Wire("edge.b",170,107,300,260),new Wire("edge.c",430,107,520,107)};
        Graph(){
            setBackground(Theme.FIELD);setPreferredSize(new Dimension(620,440));
            addMouseListener(new MouseAdapter(){@Override public void mousePressed(MouseEvent e){
                double s=Math.min(getWidth()/660.0,getHeight()/400.0);if(s<=0)return;
                double x=(e.getX()-(getWidth()-660*s)/2)/s,y=(e.getY()-(getHeight()-400*s)/2)/s;
                for(Point p:ports)if(Math.hypot(x-p.x,y-p.y)<18){onSelect.accept(p.id);return;}
            }});
        }
        double glow(TraceModel.Reading r,long now){
            return r==null||r.count()==0?0:Math.exp(-Math.max(0,now-r.receivedNanos())/290_000_000.0);
        }
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            double scale=Math.min(getWidth()/660.0,getHeight()/400.0);
            g.translate((getWidth()-660*scale)/2,(getHeight()-400*scale)/2);g.scale(scale,scale);
            Map<String,TraceModel.Reading> values=snapshot;long now=snapshotNanos;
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
            g.drawString(model==null?"Awaiting a compiled run.":(frozen?"FROZEN · ":"")+"Gaps: "+model.gaps()+"  ·  Rejected: "+model.discarded()+"  ·  Evicted: "+model.evicted(),25,372);
            g.dispose();
        }
        void box(Graphics2D g,int x,int y,int w,int h,String name){
            g.setStroke(new BasicStroke(1));g.setColor(Theme.PANEL);g.fillRoundRect(x,y,w,h,14,14);
            g.setColor(Theme.BORDER);g.drawRoundRect(x,y,w,h,14,14);g.setColor(Theme.TEXT);g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,13));g.drawString(name,x+12,y+22);
        }
    }
}
