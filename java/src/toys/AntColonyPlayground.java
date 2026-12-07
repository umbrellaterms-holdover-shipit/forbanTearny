package toys;

import shared.*;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import javax.swing.Timer;
import java.nio.file.Path;

public final class AntColonyPlayground {
    private final NativeToy toy=new NativeToy("Ant Colony");
    private volatile capabilities.AntColony colony;
    private final JSpinner parallel=new JSpinner(new SpinnerNumberModel(4,1,16,1));
    private final JSpinner compileParallel=new JSpinner(new SpinnerNumberModel(4,1,8,1));
    private final JSpinner budget=new JSpinner(new SpinnerNumberModel(.25,0.,10.,.05));
    private final JSpinner outputTokens=new JSpinner(new SpinnerNumberModel(8192,512,131072,512));
    private final JCheckBox nativeWriting=new JCheckBox("Native source writing",true);
    private final JCheckBox writerReasoning=new JCheckBox("Writer reasoning",true);
    private final java.util.prefs.Preferences prefs=java.util.prefs.Preferences.userNodeForPackage(AntColonyPlayground.class).node("ant-colony");
    private final JTextField model=new JTextField("deepseek/deepseek-v4-flash",24);
    private final JCheckBox apply=new JCheckBox("Apply authorized jobs",true);
    private final JComboBox<CompilerDiscovery.Choice> compiler=new JComboBox<>();
    private boolean changingCompiler;
    private CompilerDiscovery.Choice lastCompiler=CompilerDiscovery.AUTO;
    private final JLabel summary=Theme.caption("Reading local job board / Java native…");
    private final JLabel billingSummary=Theme.caption("");
    private final DefaultTableModel rows=new DefaultTableModel(new Object[]{"Job","Kind","State","Staged","In checkout","Blocker / objective"},0){
        @Override public boolean isCellEditable(int r,int c){return false;}
    };
    private final JTable table=new JTable(rows);
    private final JTextArea events=new JTextArea();
    private final JTextArea receipt=new JTextArea();
    private final Field field=new Field();
    private final Timer poll=new Timer(1000,e->refresh());
    private final Timer animation=new Timer(80,e->field.repaint());
    private String javac="";
    private boolean armed=false,closing=false;
    private List<?> jobs=List.of();
    private Map<?,?> lastAdmission=Map.of();

    public static void main(String[] args){SwingUtilities.invokeLater(AntColonyPlayground::show);}
    public static void show(){Theme.install();new AntColonyPlayground().build();}
    private void command(String operation,Object... args){
        if(closing)return;
        var c=colony;if(c==null){toy.status.setText("Local colony unavailable; refresh to retry");return;}
        if(!operation.equals("ant-start")){
            long began=System.nanoTime();boolean ok=false;
            try{
                var result=switch(operation){
                    case "ant-pause"->c.pause();case "ant-resume"->c.resume();
                    case "ant-stop"->c.stop();case "ant-retry"->c.retryUnfinished();case "ant-limit"->c.limit(((Number)args[0]).intValue());
                    default->throw new IllegalArgumentException("Unknown colony control");
                };
                display(result);ok=true;
            }catch(Exception e){UsageTelemetry.reportFailure(toy.frame,operation,e);toy.status.setText("Error: "+e.getMessage());}
            finally{UsageTelemetry.nativeOperation(toy.frame,operation,false,ok,(System.nanoTime()-began)/1_000_000);}
            return;
        }
        toy.use("Starting native colony…",()->{
            long began=System.nanoTime();boolean ok=false;
            try{
                var result=c.start(((Number)args[0]).intValue(),String.valueOf(args[1]),((Number)args[2]).doubleValue(),
                    "yes".equals(args[3]),String.valueOf(args[4]),((Number)args[5]).intValue(),((Number)args[6]).intValue(),Boolean.TRUE.equals(args[7]),Boolean.TRUE.equals(args[8]),Boolean.TRUE.equals(args[9]));ok=true;return result;
            }finally{UsageTelemetry.nativeOperation(toy.frame,operation,false,ok,(System.nanoTime()-began)/1_000_000);}
        },this::display);
    }
    private void refresh(){
        if(closing)return;
        if(!toy.ready())return;
        toy.use("Reading ant activity...",()->{
            if(colony==null)colony=new capabilities.AntColony(RepositoryRoot.find(),
                e->UsageTelemetry.reportBackgroundFailure(toy.frame,"ant-background",e),
                (op,ok)->UsageTelemetry.nativeOperation(toy.frame,op,true,ok,0));
            return colony.refresh();
        },this::display);
    }
    private boolean confirm(String title,String message){
        JTextArea body=new JTextArea(message,0,38);
        body.setEditable(false);body.setLineWrap(true);body.setWrapStyleWord(true);
        body.setOpaque(false);body.setFont(UIManager.getFont("Label.font"));
        body.setForeground(UIManager.getColor("Label.foreground"));body.setFocusable(false);
        int width=Math.min(420,Math.max(160,toy.frame.getGraphicsConfiguration().getBounds().width-180));
        body.setSize(width,Short.MAX_VALUE);
        body.setPreferredSize(new Dimension(width,body.getPreferredSize().height));
        return JOptionPane.showConfirmDialog(toy.frame,body,title,
            JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION;
    }
    private void retry(){
        if(closing||colony==null)return;
        if(!colony.isRunning()){
            toy.status.setText("Wake colony first; unfinished objectives resume automatically.");
            return;
        }
        if(confirm("Retry unfinished jobs","Resume unfinished objectives from saved files and context? Existing run allowance still applies; completed objectives are not repeated."))command("ant-retry");
    }
    private static int clamp(int value,int lo,int hi){return Math.max(lo,Math.min(hi,value));}
    private void restoreSettings(){
        try{
            parallel.setValue(clamp(prefs.getInt("inference",4),1,16));
            compileParallel.setValue(clamp(prefs.getInt("compilerSlots",4),1,8));
            outputTokens.setValue(clamp(prefs.getInt("outputTokens",8192),512,131072));
            double saved=prefs.getDouble("budget",.25);budget.setValue(Double.isFinite(saved)?Math.max(0,Math.min(10,saved)):.25);
            model.setText(prefs.get("model","deepseek/deepseek-v4-flash"));
            apply.setSelected(prefs.getBoolean("apply",true));nativeWriting.setSelected(prefs.getBoolean("nativeWriting",true));writerReasoning.setSelected(prefs.getBoolean("writerReasoning",true));
            String selected=prefs.get("javac","");
            if(!selected.isBlank()&&CompilerDiscovery.valid(Path.of(selected))){
                javac=selected;lastCompiler=new CompilerDiscovery.Choice("Saved / "+selected,selected);
            }
        }catch(RuntimeException e){toy.status.setText("Some saved settings could not be restored");}
    }
    private void saveSettings(){
        try{
            for(JSpinner spinner:List.of(parallel,compileParallel,outputTokens,budget))spinner.commitEdit();
            prefs.putInt("inference",((Number)parallel.getValue()).intValue());
            prefs.putInt("compilerSlots",((Number)compileParallel.getValue()).intValue());
            prefs.putInt("outputTokens",((Number)outputTokens.getValue()).intValue());
            prefs.putDouble("budget",((Number)budget.getValue()).doubleValue());
            prefs.put("model",model.getText().trim());prefs.putBoolean("apply",apply.isSelected());
            prefs.putBoolean("nativeWriting",nativeWriting.isSelected());prefs.putBoolean("writerReasoning",writerReasoning.isSelected());prefs.put("javac",javac);
            prefs.flush();
        }catch(Exception e){toy.status.setText("Could not save colony settings: "+e.getClass().getSimpleName());}
    }
    private AntRemotePanel remotePanel;
    private void openRemote(){
        if(closing||!toy.ready())return;
        if(colony!=null&&colony.isRunning()){toy.status.setText("Drain the local colony before opening remote controls.");return;}
        if(remotePanel!=null&&remotePanel.isDisplayable()){remotePanel.toFront();return;}
        remotePanel=new AntRemotePanel(toy.frame);remotePanel.setVisible(true);
    }
    private void begin(){
        if(remotePanel!=null&&remotePanel.isDisplayable()){toy.status.setText("Close remote controls and verify the remote colony is drained before local Wake.");return;}
        if(closing||!toy.ready()||colony==null||colony.isRunning())return;
        saveSettings();
        // The initial arm is explicit. No paid calls merely by opening the toy.
        double cap=((Number)budget.getValue()).doubleValue();
        int workers=((Number)parallel.getValue()).intValue();
        if(cap>0){
            try{
                if(PlaygroundCredentials.source(RepositoryRoot.find())==PlaygroundCredentials.Source.MISSING){
                    PlaygroundSettings.show(toy.frame);
                    if(PlaygroundCredentials.source(RepositoryRoot.find())==PlaygroundCredentials.Source.MISSING){toy.status.setText("Set OpenRouter key in Settings, or use a $0 mechanical-only run.");return;}
                }
            }catch(Exception e){UsageTelemetry.reportFailure(toy.frame,"settings-read",e);toy.status.setText("Credential configuration unavailable. Open Settings.");return;}
        }
        if(!confirm("Authorize this run",
            String.format(Locale.ROOT,"Wake colony with up to %d parallel inference calls and a $%.2f estimated allowance? Output tokens per request: %d.\n\nScoped local source and instructions go to OpenRouter. Full conversations remain local. Unfinished objectives resume from saved work. Historical unknown charges are separate; new unpriced requests are estimated at $0.01 each. The allowance is not a guaranteed provider limit.\n\nSupervisor acceptance tests execute candidate Java locally with your OS account permissions, in a temporary folder with a reduced environment, NOT an OS sandbox. Continue only if you authorize that execution.",workers,cap,((Number)outputTokens.getValue()).intValue())))return;
        command("ant-start",workers,model.getText().trim(),cap,apply.isSelected()?"yes":"no",javac,((Number)compileParallel.getValue()).intValue(),((Number)outputTokens.getValue()).intValue(),nativeWriting.isSelected(),writerReasoning.isSelected(),true);
    }
    private void discoverCompilers(){
        changingCompiler=true;
        compiler.setModel(new DefaultComboBoxModel<>(new CompilerDiscovery.Choice[]{CompilerDiscovery.AUTO,CompilerDiscovery.CHOOSE}));
        changingCompiler=false;
        new SwingWorker<List<CompilerDiscovery.Choice>,Void>(){
            protected List<CompilerDiscovery.Choice> doInBackground(){return CompilerDiscovery.discover();}
            protected void done(){
                if(!toy.frame.isDisplayable())return;
                try{
                    List<CompilerDiscovery.Choice> choices=new ArrayList<>(get());
                    if(lastCompiler.executable()!=null&&!lastCompiler.executable().isBlank()&&choices.stream().noneMatch(x->Objects.equals(x.executable(),lastCompiler.executable())))
                        choices.add(choices.size()-1,lastCompiler);
                    changingCompiler=true;
                    compiler.setModel(new DefaultComboBoxModel<>(choices.toArray(CompilerDiscovery.Choice[]::new)));
                    compiler.setSelectedItem(choices.stream().filter(x->Objects.equals(x.executable(),lastCompiler.executable())).findFirst().orElse(CompilerDiscovery.AUTO));
                }catch(Exception e){UsageTelemetry.reportFailure(toy.frame,"ant-compiler-discover",e);}
                finally{changingCompiler=false;}
            }
        }.execute();
    }
    private void selectCompiler(){
        if(changingCompiler)return;
        var selected=(CompilerDiscovery.Choice)compiler.getSelectedItem();
        if(selected==null)return;
        boolean ok=true;String operation="ant-compiler-select";
        try{
            if(selected.executable()==null){
                operation="ant-compiler-choose";
                JFileChooser chooser=new JFileChooser();chooser.setDialogTitle("Select installed javac executable");
                if(chooser.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION){
                    Path p=chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
                    if(!CompilerDiscovery.valid(p))throw new IllegalArgumentException("Choose javac or javac.exe");
                    selected=new CompilerDiscovery.Choice("Custom / "+p,p.toString());
                    var m=(DefaultComboBoxModel<CompilerDiscovery.Choice>)compiler.getModel();
                    changingCompiler=true;m.insertElementAt(selected,Math.max(0,m.getSize()-1));changingCompiler=false;
                }else selected=lastCompiler;
            }
            lastCompiler=selected;javac=selected.executable();
        }catch(Exception e){
            ok=false;UsageTelemetry.reportFailure(toy.frame,operation,e);toy.status.setText("Choose an installed javac executable");
        }finally{
            changingCompiler=true;compiler.setSelectedItem(lastCompiler);changingCompiler=false;
            UsageTelemetry.nativeOperation(toy.frame,operation,false,ok,0);
        }
    }
    private void openArchives(){
        try{
            Path p=RepositoryRoot.find().resolve("telemetry/conversations");
            java.nio.file.Files.createDirectories(p);
            if(!Desktop.isDesktopSupported())throw new IllegalStateException("Desktop file browser unavailable");
            Desktop.getDesktop().open(p.toFile());
        }catch(Exception ex){UsageTelemetry.reportFailure(toy.frame,"ant-archives",ex);toy.status.setText("Cannot open local archives: "+ex.getMessage());}
    }
    private void closeColony(){
        if(closing)return;
        saveSettings();closing=true;
        poll.stop();animation.stop();
        var c=colony;if(c!=null)c.requestClose();
    }
    private void build(){
        restoreSettings();poll.setRepeats(true);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));top.add(Theme.caption("JAVA NATIVE  /  No Python environment or connector required"));
        JPanel config=Theme.row();
        config.add(new JLabel("Inference slots"));config.add(parallel);config.add(new JLabel("Compiler slots"));config.add(compileParallel);
        compileParallel.setToolTipText("Independent compiler processes per Wake; final repository integration is serialized.");
        config.add(new JLabel("Run allowance $"));config.add(budget);
        top.add(config);
        JPanel writing=Theme.row();writing.add(new JLabel("Output tokens / request"));writing.add(outputTokens);
        outputTokens.setToolTipText("Provider output allowance, including reasoning when counted by the provider. Applied on next Wake; provider limits may be lower.");
        writerReasoning.setToolTipText("Uncheck to request no reasoning for native writing ants. Integration keeps low reasoning. Some provider endpoints require reasoning; re-enable if rejected. Takes effect on next Wake.");
        writing.add(model);writing.add(nativeWriting);writing.add(writerReasoning);writing.add(apply);top.add(writing);
        JPanel actions=Theme.row();
        actions.add(Theme.action("Wake colony",this::begin));actions.add(Theme.action("Pause colony",()->command("ant-pause")));
        actions.add(Theme.action("Resume colony",()->command("ant-resume")));
        actions.add(Theme.action("Drain colony",()->command("ant-stop")));actions.add(Theme.action("Resume unfinished",this::retry));
        actions.add(Theme.action("Set parallelism",()->command("ant-limit",parallel.getValue())));
        actions.add(new JLabel("Compiler"));compiler.setPrototypeDisplayValue(new CompilerDiscovery.Choice("Installed JDK / choose file…",""));compiler.addActionListener(e->selectCompiler());actions.add(compiler);
        actions.add(Theme.action("Conversations…",this::openArchives));actions.add(Theme.action("Remote…",this::openRemote));top.add(actions);
        top.add(summary);top.add(billingSummary);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting())showReceipt();});
        for(JTextArea a:new JTextArea[]{events,receipt}){a.setEditable(false);a.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));a.setLineWrap(true);a.setWrapStyleWord(true);}
        JTabbedPane tabs=new JTabbedPane();tabs.addTab("Activity",new JScrollPane(events));tabs.addTab("Selected job receipt",new JScrollPane(receipt));
        JSplitPane lower=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(table),tabs);lower.setResizeWeight(.57);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,field,lower);split.setResizeWeight(.57);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(split,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        // Dispose immediately on X. The colony owns its independent drain.
        toy.frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        toy.frame.addWindowListener(new WindowAdapter(){
            @Override public void windowClosing(WindowEvent e){closeColony();}
            @Override public void windowClosed(WindowEvent e){closeColony();}
        });
        Theme.frame(toy.frame,"Ant colony / repository workshop","Local mechanics, scoped DeepSeek decisions, durable receipts. Minimize to keep working; X closes and stops new work.");
        toy.frame.setSize(1250,800);toy.frame.setMinimumSize(new Dimension(930,580));toy.frame.setLocationByPlatform(true);
        toy.frame.setVisible(true);discoverCompilers();refresh();poll.start();animation.start();
    }
    private static List<?> list(Object x){return x instanceof List<?> l?l:List.of();}
    private static long number(Object x){return x instanceof Number n?n.longValue():0;}
    private static String text(Map<?,?> m,String key){Object v=m.get(key);return v==null?"":String.valueOf(v);}
    private void display(Map<?,?> m){
        if(closing)return;
        String state=text(m,"state");armed=!(state.equals("idle")||state.equals("blocked"));
        Map<?,?> b=m.get("budget") instanceof Map<?,?> map?map:Map.of();
        List<?> active=list(m.get("active"));long thinking=active.stream().filter(x->x instanceof Map<?,?> a&&"thinking".equals(a.get("phase"))).count();
        summary.setText(String.format(Locale.ROOT,"%s%s | %d workers | inference %s/%s | compiler %s/%s",
            state.toUpperCase(Locale.ROOT),Boolean.TRUE.equals(m.get("paused"))?" (paused)":"",active.size(),m.get("inference_active"),m.get("limit"),m.get("compiler_active"),m.get("compiler_limit")));
        billingSummary.setText(String.format(Locale.ROOT,"$%.4f confirmed + $%.4f estimated + $%.4f reserved / $%.2f new-run allowance | %d historical unresolved | %d new unpriced",
            number(b.get("spent"))/1e6,number(b.get("estimated"))/1e6,number(b.get("reserved"))/1e6,number(b.get("cap"))/1e6,
            number(b.get("prior_unknown")),number(b.get("unknown"))));
        long staged=0,matching=0,appliedJobs=0;
        for(Object o:list(m.get("jobs")))if(o instanceof Map<?,?> j){
            if(j.get("delivery") instanceof Map<?,?> d){staged+=number(d.get("staged"));matching+=number(d.get("matching_checkout"));}
            if("applied".equals(j.get("status")))appliedJobs++;
        }
        summary.setText(summary.getText()+"  |  "+appliedJobs+" applied jobs / "+matching+" of "+staged+" staged files match checkout");
        Map<?,?> admission=m.get("admission") instanceof Map<?,?> am?am:Map.of();
        if(!admission.isEmpty()){
            summary.setText(summary.getText()+" | "+number(admission.get("ready"))+" ready / "+number(admission.get("dependencies"))+
                " dependency-wait / "+number(admission.get("unfinished"))+" unfinished / "+number(admission.get("write_wait"))+" writer-wait");
            billingSummary.setText(billingSummary.getText()+" | "+number(b.get("calls"))+
                " requests; "+number(admission.get("slices"))+"/"+number(admission.get("slice_cap"))+" slices");
        }
        summary.setToolTipText(text(m,"checkout_status")+"; ants never commit or push. Ready excludes active and blocked work. Unfinished jobs require Resume unfinished or Wake.");
        billingSummary.setToolTipText("Management report: "+text(m,"management_report")+" / jobs/colony-management.json; raw archives remain local.");
        String selected=table.getSelectedRow()>=0?String.valueOf(rows.getValueAt(table.getSelectedRow(),0)):null;
        List<?> next=list(m.get("jobs"));
        if(!next.equals(jobs)||!admission.equals(lastAdmission)){
            jobs=next;lastAdmission=admission;rows.setRowCount(0);
            int idx=-1;
            for(Object o:jobs)if(o instanceof Map<?,?> j){
                if(Objects.equals(selected,j.get("id")))idx=rows.getRowCount();
                Map<?,?> d=j.get("delivery") instanceof Map<?,?> map?map:Map.of();
                Map<?,?> reasons=admission.get("reasons") instanceof Map<?,?> rm?rm:Map.of();
                String reason=text(j,"blocker");if(reason.isBlank()&&reasons.containsKey(j.get("id")))reason=String.valueOf(reasons.get(j.get("id")));
                rows.addRow(new Object[]{j.get("id"),j.get("kind"),j.get("status"),d.get("staged"),d.get("matching_checkout"),reason.isBlank()?j.get("objective"):reason});
            }
            if(idx>=0)table.setRowSelectionInterval(idx,idx);
            else if(table.getRowCount()>0){
                int first=0;for(int i=0;i<jobs.size();i++)if(jobs.get(i) instanceof Map<?,?> j&&!text(j,"blocker").isBlank()){first=i;break;}
                table.setRowSelectionInterval(first,first);
            }
            showReceipt();
        }
        StringBuilder log=new StringBuilder();
        for(Object o:list(m.get("events")))if(o instanceof Map<?,?> e)
            log.append(text(e,"seq")).append("  ").append(text(e,"job")).append("  /  ").append(text(e,"phase")).append("  ").append(text(e,"detail")).append('\n');
        String s=log.toString();if(!s.equals(events.getText())){events.setText(s);events.setCaretPosition(events.getDocument().getLength());}
        field.active=active;field.jobs=jobs;field.waitingReason=text(m,"waiting_reason");field.repaint();
        if("Report write failed".equals(m.get("management_report")))toy.status.setText("Management report write failed; local receipts retained");
        else if(state.equals("waiting"))toy.status.setText(text(m,"waiting_reason"));
        else if(m.get("paid_status") instanceof String reason&&!reason.isBlank())toy.status.setText(reason);
    }
    private void showReceipt(){
        int i=table.getSelectedRow();
        if(i<0||i>=jobs.size()){receipt.setText("");return;}
        if(jobs.get(i) instanceof Map<?,?> j)receipt.setText("Plan: "+text(j,"plan_ref")+"\n\n"+text(j,"objective")+"\n\n"+text(j,"status")+"\n\nDelivery: "+text(j,"delivery")+"\n\n"+text(j,"report"));
    }
    private static Color phase(String p){return switch(p){
        case "thinking"->Theme.VIOLET;case "waiting-slot"->Theme.MUTED;case "verify"->new Color(244,188,92);
        case "integrate"->new Color(113,224,138);case "mechanical","tool"->Theme.ACCENT;
        default->Theme.MUTED;
    };}
    private static final class Field extends JPanel{
        List<?> active=List.of(),jobs=List.of();
        String waitingReason="Reading board…";
        Field(){setBackground(Theme.FIELD);setPreferredSize(new Dimension(900,390));}
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();if(w<100||h<100){g.dispose();return;}
            double cx=w*.49,cy=h*.48,r=Math.min(w*.34,h*.32);
            g.setColor(Theme.BORDER);g.draw(new Ellipse2D.Double(cx-r,cy-r,2*r,2*r));
            g.draw(new Ellipse2D.Double(cx-r*.65,cy-r*.65,1.3*r,1.3*r));
            g.setFont(getFont().deriveFont(Font.BOLD,17f));g.setColor(Theme.TEXT);g.drawString("REPOSITORY", (int)cx-54,(int)cy);
            g.setFont(getFont().deriveFont(12f));g.setColor(Theme.MUTED);g.drawString(jobs.size()+" instructions",(int)cx-40,(int)cy+18);
            double clock=System.nanoTime()/1e9;
            int n=active.size();
            for(int i=0;i<n;i++){
                if(!(active.get(i) instanceof Map<?,?> ant))continue;
                String id=text(ant,"id"),p=text(ant,"phase");
                double a=2*Math.PI*i/Math.max(1,n)-Math.PI/2,rr=r*(1.1+.035*Math.sin(clock*2+i));
                double x=cx+rr*Math.cos(a),y=cy+rr*Math.sin(a);
                Color c=phase(p);g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),80));
                g.draw(new Line2D.Double(cx,cy,x,y));
                double t=(clock*.35+i*.13)%1;
                double dx=cx+(x-cx)*t,dy=cy+(y-cy)*t;
                g.setColor(c);g.fill(new Ellipse2D.Double(dx-2,dy-2,4,4));
                g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),35));g.fill(new Ellipse2D.Double(x-13,y-13,26,26));
                g.setColor(c);g.fill(new Ellipse2D.Double(x-5,y-5,10,10));
                g.setFont(getFont().deriveFont(11f));g.drawString(id,(int)x-40,(int)y-16);g.setColor(Theme.MUTED);g.drawString(p,(int)x-23,(int)y+20);
            }
            if(n==0){
                long done=jobs.stream().filter(o->o instanceof Map<?,?> j&&Set.of("passed","applied","reported","already-present").contains(j.get("status"))).count();
                long blocked=jobs.stream().filter(o->o instanceof Map<?,?> j&&Set.of("blocked","failed","interrupted","candidate","sleeping").contains(j.get("status"))).count();
                long queued=jobs.stream().filter(o->o instanceof Map<?,?> j&&Set.of("queued","yielded").contains(j.get("status"))).count();
                g.setColor(Theme.MUTED);String totals=done+" finished  /  "+blocked+" sleeping or blocked  /  "+queued+" queued";
                g.drawString(totals,(w-g.getFontMetrics().stringWidth(totals))/2,(int)(cy+r*.48));
                g.setColor(blocked>0?new Color(244,188,92):Theme.ACCENT);
                String reason=waitingReason.isBlank()?"No active ants":waitingReason;
                while(reason.length()>1&&g.getFontMetrics().stringWidth(reason)>w-32)reason=reason.substring(0,reason.length()-1);
                g.drawString(reason,(w-g.getFontMetrics().stringWidth(reason))/2,(int)(cy+r*.72));
            }
            int x=16;String[] names={"thinking","mechanical","verify","integrate"};
            for(String name:names){g.setColor(phase(name));g.fillOval(x,h-23,8,8);g.setColor(Theme.MUTED);g.drawString(name,x+13,h-15);x+=110;}
            g.dispose();
        }
    }
}
