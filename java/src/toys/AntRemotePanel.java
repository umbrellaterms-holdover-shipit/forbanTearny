package toys;

import capabilities.AntColonyRemote;
import shared.Json;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.Callable;

/** Optional remote control inside the existing colony window; no local fallback.
 * Poll only when explicitly enabled, at most once every 10 seconds. */
final class AntRemotePanel extends JDialog {
    private final JTextField address=new JTextField("http://127.0.0.1:8741",24);
    private final JPasswordField token=new JPasswordField(24);
    private final JTextField model=new JTextField("deepseek/deepseek-v4-flash",24);
    private final JSpinner workers=new JSpinner(new SpinnerNumberModel(4,1,16,1));
    private final JSpinner compilers=new JSpinner(new SpinnerNumberModel(4,1,8,1));
    private final JSpinner output=new JSpinner(new SpinnerNumberModel(8192,512,131072,512));
    private final JSpinner budget=new JSpinner(new SpinnerNumberModel(.25,0.,10.,.05));
    private final JCheckBox apply=new JCheckBox("Apply verified code",true),nativeWriting=new JCheckBox("Native writing",true),
        reasoning=new JCheckBox("Writer reasoning",true),acceptance=new JCheckBox("Authorize reviewed test execution",false),
        autoPoll=new JCheckBox("Poll every 10 seconds",false);
    private final JTextArea status=new JTextArea(14,48);
    private final JLabel notice=new JLabel("Disconnected. Connect does not wake the server.");
    private AntColonyRemote remote;
    private AntColonyRemote.Command pending;
    private boolean busy;
    private final javax.swing.Timer timer=new javax.swing.Timer(10000,e->{if(isShowing()&&autoPoll.isSelected()&&!busy&&remote!=null&&pending==null)refresh();});
    AntRemotePanel(Frame owner){
        super(owner,"Remote ant colony",false);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        top.add(row(new JLabel("Endpoint"),address,new JLabel("Control token"),token));
        top.add(row(button("Connect",this::connect),button("Refresh",this::refresh),autoPoll));
        top.add(row(new JLabel("Model"),model,new JLabel("Allowance $"),budget));
        top.add(row(new JLabel("Workers"),workers,new JLabel("Compilers"),compilers,new JLabel("Output tokens"),output));
        top.add(row(apply,nativeWriting,reasoning));top.add(row(acceptance));
        top.add(row(button("Wake",this::wake),button("Pause",()->command("pause",Map.of())),button("Resume",()->command("resume",Map.of())),
            button("Drain",()->command("drain",Map.of())),button("Resume unfinished",()->command("retry",Map.of()))));
        top.add(row(button("Set parallelism",()->command("limit",Map.of("workers",workers.getValue()))),
            button("Retry same command",this::retry),button("Abandon uncertain command",this::abandon)));
        status.setEditable(false);status.setLineWrap(true);status.setWrapStyleWord(true);
        add(top,BorderLayout.NORTH);add(new JScrollPane(status),BorderLayout.CENTER);add(notice,BorderLayout.SOUTH);
        addWindowListener(new WindowAdapter(){
            public void windowClosing(WindowEvent e){
                if(busy){notice.setText("Request in flight; wait for its outcome before closing.");return;}
                if(pending!=null){notice.setText("Resolve or explicitly abandon the pending command before closing.");return;}
                dispose();
            }
            public void windowClosed(WindowEvent e){timer.stop();token.setText("");}
        });
        pack();setLocationRelativeTo(owner);timer.start();
    }
    private static JPanel row(Component... components){JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT));for(Component c:components)p.add(c);return p;}
    private static JButton button(String text,Runnable action){JButton b=new JButton(text);b.addActionListener(e->action.run());return b;}
    private <T> void run(Callable<T> task,java.util.function.Consumer<T> finish){
        if(busy||!isDisplayable())return;
        busy=true;notice.setText("Contacting server…");
        new SwingWorker<T,Void>(){
            protected T doInBackground()throws Exception{return task.call();}
            protected void done(){
                busy=false;if(!isDisplayable())return;
                try{finish.accept(get());}
                catch(Exception ex){autoPoll.setSelected(false);notice.setText(pending==null?"Request failed; manual refresh or reconnect.":"Command outcome not confirmed; retry the same command or reconcile. No automatic retry.");}
            }
        }.execute();
    }
    private void connect(){
        if(busy)return;
        if(pending!=null){notice.setText("Resolve the pending command before reconnecting.");return;}
        try{
            char[] chars=token.getPassword();String key;
            try{key=new String(chars);}finally{Arrays.fill(chars,'\0');}
            AntColonyRemote candidate=new AntColonyRemote(URI.create(address.getText().trim()),key);
            remote=null;status.setText("");
            run(candidate::refresh,result->{remote=candidate;showStatus(result);notice.setText("Connected. Server remains idle unless explicitly woken.");});
        }catch(RuntimeException ex){notice.setText("Invalid endpoint or control token.");}
    }
    private void refresh(){
        if(remote==null){notice.setText("Connect first.");return;}
        AntColonyRemote current=remote;run(current::refresh,this::showStatus);
    }
    private void showStatus(Map<String,Object> result){
        Object raw=result.get("status");
        if(raw instanceof Map<?,?> row){
            StringBuilder text=new StringBuilder("Server state: ").append(row.get("state")).append('\n');
            text.append("Revision: ").append(row.get("revision")).append('\n');
            text.append("Inference slots: ").append(row.get("inference_active")).append(" / ").append(row.get("limit")).append('\n');
            text.append("Compiler slots: ").append(row.get("compiler_active")).append(" / ").append(row.get("compiler_limit")).append("\n\n");
            text.append("Jobs: ").append(Json.write(row.get("jobs"))).append("\n\n");
            if(row.get("budget") instanceof Map<?,?> b){
                text.append(String.format(Locale.ROOT,"Confirmed $%.4f; reserved $%.4f; estimated $%.4f; allowance $%.2f%n",
                    dollars(b.get("spent")),dollars(b.get("reserved")),dollars(b.get("estimated")),dollars(b.get("cap"))));
            }
            text.append("\nActive workers:\n");
            if(row.get("active") instanceof java.util.List<?> list)for(Object a:list)text.append(Json.write(a)).append('\n');
            status.setText(text.toString());status.setCaretPosition(0);
        }
        notice.setText(pending==null?"Status received. No source or full archives transferred.":"Status received; pending command still requires reconciliation.");
    }
    private static double dollars(Object n){return n instanceof Number x?x.doubleValue()/1e6:0;}
    private void wake(){
        if(remote==null||busy||pending!=null)return;
        if(JOptionPane.showConfirmDialog(this,"Authorize a remote Wake with the displayed allowance? Source and model traffic stay on the server. Reviewed tests, if authorized, execute with server OS permissions; they are not an OS sandbox.","Authorize remote colony",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        command("wake",Map.of("authorize",true,"workers",workers.getValue(),"model",model.getText().trim(),"budget",budget.getValue(),
            "apply",apply.isSelected(),"compilers",compilers.getValue(),"output_tokens",output.getValue(),"native_writing",nativeWriting.isSelected(),
            "writer_reasoning",reasoning.isSelected(),"execute_acceptance",acceptance.isSelected()));
    }
    private void command(String action,Map<String,Object> body){
        if(busy)return;
        if(remote==null||pending!=null){notice.setText("Connect and resolve any pending command first.");return;}
        try{pending=remote.prepare(action,body);retry();}catch(RuntimeException ex){notice.setText("Invalid command settings.");}
    }
    private void retry(){
        if(busy||remote==null||pending==null)return;
        AntColonyRemote current=remote;AntColonyRemote.Command cmd=pending;
        run(()->{current.execute(cmd);return true;},ok->{pending=null;notice.setText("Command accepted. Refresh for current status.");});
    }
    private void abandon(){
        if(busy||pending==null)return;
        if(JOptionPane.showConfirmDialog(this,"The server may already have accepted this command. Check its status and accounting before issuing another Wake. Abandon the local command key?","Uncertain command",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){
            pending=null;notice.setText("Local key abandoned. Refresh and reconcile before issuing another command.");
        }
    }
}
