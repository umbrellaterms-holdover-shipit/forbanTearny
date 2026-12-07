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
    private final PythonToy toy=new PythonToy("Ant Colony","ant-colony");
    private final JSpinner parallel=new JSpinner(new SpinnerNumberModel(4,1,16,1));
    private final JSpinner budget=new JSpinner(new SpinnerNumberModel(.25,0.,10.,.05));
    private final JTextField model=new JTextField("deepseek/deepseek-v4-flash",24);
    private final JCheckBox apply=new JCheckBox("Apply authorized jobs",true);
    private final JLabel compiler=Theme.caption("Compiler: auto-detect");
    private final JLabel summary=Theme.caption("Connect to the existing Python environment.");
    private final DefaultTableModel rows=new DefaultTableModel(new Object[]{"Job","Kind","State","Objective"},0){
        @Override public boolean isCellEditable(int r,int c){return false;}
    };
    private final JTable table=new JTable(rows);
    private final JTextArea events=new JTextArea();
    private final JTextArea receipt=new JTextArea();
    private final Field field=new Field();
    private final Timer poll=new Timer(1000,e->refresh());
    private final Timer animation=new Timer(80,e->field.repaint());
    private String javac="";
    private boolean armed=false;
    private long lastError=0;
    private List<?> jobs=List.of();

    public static void main(String[] args){SwingUtilities.invokeLater(AntColonyPlayground::show);}
    public static void show(){Theme.install();new AntColonyPlayground().build();}
    private void command(String operation,Object... args){
        toy.use("Colony: "+operation,()->toy.worker().call("toy",operation,args),v->display((Map<?,?>)v));
    }
    private void refresh(){
        if(toy.ready())toy.use("Reading ant activity...",()->toy.worker().call("toy","ant-info"),v->display((Map<?,?>)v));
    }
    private void begin(){
        if(!toy.ready()||armed)return;
        // The initial arm is explicit. No paid calls merely by opening the toy.
        double cap=((Number)budget.getValue()).doubleValue();
        int workers=((Number)parallel.getValue()).intValue();
        if(cap>0 && JOptionPane.showConfirmDialog(toy.frame,
            "Run the local job board using OpenRouter? Scoped committed source and job instructions will be sent to the configured model. Full conversations stay in local telemetry. The USD allowance is an estimate, not a guaranteed provider limit.",
            "Authorize this run",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        command("ant-start",workers,model.getText().trim(),cap,apply.isSelected()?"yes":"no",javac);
    }
    private void chooseCompiler(){
        JFileChooser chooser=new JFileChooser();chooser.setDialogTitle("Select installed javac executable");
        if(chooser.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION){
            javac=chooser.getSelectedFile().getAbsolutePath();compiler.setText("Compiler: "+chooser.getSelectedFile().getName());
        }
    }
    private void openArchives(){
        try{
            Path p=PythonWorker.projectRoot().resolve("telemetry/conversations");
            java.nio.file.Files.createDirectories(p);
            if(!Desktop.isDesktopSupported())throw new IllegalStateException("Desktop file browser unavailable");
            Desktop.getDesktop().open(p.toFile());
        }catch(Exception ex){UsageTelemetry.reportFailure(toy.frame,"ant-archives",ex);toy.status.setText("Cannot open local archives: "+ex.getMessage());}
    }
    private void build(){
        poll.setRepeats(true);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));top.add(toy.connectionBar());
        JPanel config=Theme.row();
        config.add(new JLabel("Parallel"));config.add(parallel);config.add(new JLabel("Run allowance $"));config.add(budget);
        config.add(model);config.add(apply);top.add(config);
        JPanel actions=Theme.row();
        actions.add(Theme.action("Wake colony",this::begin));actions.add(Theme.action("Pause colony",()->command("ant-pause")));
        actions.add(Theme.action("Resume colony",()->command("ant-resume")));
        actions.add(Theme.action("Drain colony",()->command("ant-stop")));
        actions.add(Theme.action("Set parallelism",()->command("ant-limit",parallel.getValue())));
        actions.add(Theme.action("Compiler…",this::chooseCompiler));actions.add(compiler);
        actions.add(Theme.action("Conversations…",this::openArchives));top.add(actions);
        top.add(summary);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting())showReceipt();});
        for(JTextArea a:new JTextArea[]{events,receipt}){a.setEditable(false);a.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));a.setLineWrap(true);a.setWrapStyleWord(true);}
        JTabbedPane tabs=new JTabbedPane();tabs.addTab("Activity",new JScrollPane(events));tabs.addTab("Selected job receipt",new JScrollPane(receipt));
        JSplitPane lower=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(table),tabs);lower.setResizeWeight(.57);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,field,lower);split.setResizeWeight(.57);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(split,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.onConnected(()->{lastError=0;refresh();});
        // UI polling continues while minimized; no inference runs on the EDT.
        toy.frame.addWindowListener(new WindowAdapter(){
            @Override public void windowClosed(WindowEvent e){poll.stop();animation.stop();}
        });
        // Minimize while working. Closing drains only if the user used Drain first;
        // shared worker shutdown otherwise terminates it and recovery handles the journal.
        toy.frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        toy.frame.addWindowListener(new WindowAdapter(){
            @Override public void windowClosing(WindowEvent e){
                if(armed){
                    toy.status.setText("Colony is active. Minimizing; Drain colony before closing.");
                    toy.frame.setState(Frame.ICONIFIED);
                }else toy.frame.dispose();
            }
        });
        Theme.frame(toy.frame,"Ant colony / repository workshop","Local mechanics, scoped DeepSeek decisions, durable receipts. Minimize and keep playing elsewhere.");
        toy.frame.setSize(1250,800);toy.frame.setMinimumSize(new Dimension(930,580));toy.frame.setLocationByPlatform(true);
        toy.frame.setVisible(true);poll.start();animation.start();
    }
    private static List<?> list(Object x){return x instanceof List<?> l?l:List.of();}
    private static long number(Object x){return x instanceof Number n?n.longValue():0;}
    private static String text(Map<?,?> m,String key){Object v=m.get(key);return v==null?"":String.valueOf(v);}
    private void display(Map<?,?> m){
        String state=text(m,"state");armed=!(state.equals("idle")||state.equals("blocked"));
        Map<?,?> b=m.get("budget") instanceof Map<?,?> map?map:Map.of();
        List<?> active=list(m.get("active"));long thinking=active.stream().filter(x->x instanceof Map<?,?> a&&"thinking".equals(a.get("phase"))).count();
        summary.setText(String.format(Locale.ROOT,"%s%s  |  %d workers  /  %d thinking  /  limit %s  |  $%.4f charged  +  $%.4f reserved  /  $%.2f allowance  |  %d unknown charges",
            state.toUpperCase(Locale.ROOT),Boolean.TRUE.equals(m.get("paused"))?" (paused)":"",active.size(),thinking,m.get("limit"),
            number(b.get("spent"))/1e6,number(b.get("reserved"))/1e6,number(b.get("cap"))/1e6,number(b.get("unknown"))));
        String selected=table.getSelectedRow()>=0?String.valueOf(rows.getValueAt(table.getSelectedRow(),0)):null;
        List<?> next=list(m.get("jobs"));
        if(!next.equals(jobs)){
            jobs=next;rows.setRowCount(0);
            int idx=-1;
            for(Object o:jobs)if(o instanceof Map<?,?> j){
                if(Objects.equals(selected,j.get("id")))idx=rows.getRowCount();
                rows.addRow(new Object[]{j.get("id"),j.get("kind"),j.get("status"),j.get("objective")});
            }
            if(idx>=0)table.setRowSelectionInterval(idx,idx);
        }
        StringBuilder log=new StringBuilder();
        for(Object o:list(m.get("events")))if(o instanceof Map<?,?> e)
            log.append(text(e,"seq")).append("  ").append(text(e,"job")).append("  /  ").append(text(e,"phase")).append("  ").append(text(e,"detail")).append('\n');
        String s=log.toString();if(!s.equals(events.getText())){events.setText(s);events.setCaretPosition(events.getDocument().getLength());}
        for(Object o:list(m.get("errors")))if(o instanceof Map<?,?> e){
            long seq=number(e.get("seq"));
            if(seq>lastError){UsageTelemetry.reportPythonFailure(toy.frame,"ant-background",e.get("diagnostic"));lastError=seq;}
        }
        field.active=active;field.jobs=jobs;field.repaint();
        if(number(b.get("unknown"))>0)toy.status.setText("Unknown charge: paid requests paused. Local mechanics remain available.");
    }
    private void showReceipt(){
        int i=table.getSelectedRow();
        if(i<0||i>=jobs.size()){receipt.setText("");return;}
        if(jobs.get(i) instanceof Map<?,?> j)receipt.setText(text(j,"objective")+"\n\n"+text(j,"status")+"\n\n"+text(j,"report"));
    }
    private static Color phase(String p){return switch(p){
        case "thinking"->Theme.VIOLET;case "verify"->new Color(244,188,92);
        case "integrate"->new Color(113,224,138);case "mechanical","tool"->Theme.ACCENT;
        default->Theme.MUTED;
    };}
    private static final class Field extends JPanel{
        List<?> active=List.of(),jobs=List.of();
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
            if(n==0){g.setColor(Theme.MUTED);g.drawString("No active ants",(int)cx-38,(int)(cy+r*.45));}
            int x=16;String[] names={"thinking","mechanical","verify","integrate"};
            for(String name:names){g.setColor(phase(name));g.fillOval(x,h-23,8,8);g.setColor(Theme.MUTED);g.drawString(name,x+13,h-15);x+=110;}
            g.dispose();
        }
    }
}
