package shared;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

// Shared lifecycle, not a generic toy UI. One background job at a time.
public final class PythonToy {
    public final JFrame frame;
    public final JLabel status=new JLabel("Not connected. Choose Connect to use an existing Python environment.");
    private final JButton connect=Theme.action("Connect",()->{});
    private final JButton select=Theme.action("Choose Python...",()->{});
    private final JButton stop=Theme.action("Disconnect",()->{});
    private final String capability;
    private volatile PythonWorker worker;
    private volatile boolean disposed;
    private Path selected;
    private boolean busy;
    private Runnable onConnected=()->{};

    public PythonToy(String title,String capability){
        this.capability=capability;frame=new JFrame(title);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter(){@Override public void windowClosed(WindowEvent e){
            disposed=true;PythonWorker p=worker;if(p!=null)p.close();
        }});
        connect.addActionListener(e->connect());
        select.addActionListener(e->{
            JFileChooser c=new JFileChooser();
            if(c.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION){
                selected=c.getSelectedFile().toPath();status.setText("Selected "+selected);
            }
        });
        stop.addActionListener(e->{PythonWorker p=worker;if(p!=null)p.close();worker=null;status.setText("Disconnected");controls();});
        controls();
    }
    public JPanel connectionBar(){
        JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT));p.add(connect);p.add(select);p.add(stop);return p;
    }
    public void onConnected(Runnable action){onConnected=action;}
    public boolean ready(){return !busy&&worker!=null&&worker.alive();}
    public PythonWorker worker(){PythonWorker p=worker;if(p==null||!p.alive())throw new IllegalStateException("Connect first");return p;}
    private void controls(){connect.setEnabled(!busy&&!ready());select.setEnabled(!busy&&!ready());stop.setEnabled(worker!=null);}
    private void connect(){
        Path explicit=selected;
        run("Connecting...",()->{
            Path root=PythonWorker.projectRoot();
            PythonWorker p=new PythonWorker(root,explicit!=null?explicit:PythonWorker.discover(root));
            worker=p;
            if(disposed){p.close();throw new IllegalStateException("Window closed");}
            try{
                Object hello=p.request("hello",Map.of());
                if(!(hello instanceof Map<?,?> m)||!Long.valueOf(1).equals(m.get("version")))throw new IllegalStateException("Protocol mismatch");
                p.open(capability,"toy");
                return hello;
            }catch(Exception ex){p.close();if(worker==p)worker=null;throw ex;}
        },hello->{status.setText("Connected: "+((Map<?,?>)hello).get("executable"));onConnected.run();});
    }
    public <T> void run(String message,Callable<T> action,Consumer<T> result){
        if(busy||disposed)return;busy=true;controls();status.setText(message);
        new SwingWorker<T,Void>(){
            @Override protected T doInBackground() throws Exception{return UsageTelemetry.job(frame,message,action);}
            @Override protected void done(){
                busy=false;controls();if(disposed)return;
                try{
                    T value=get();status.setText("Ready");
                    try{result.accept(value);}catch(RuntimeException ex){UsageTelemetry.reportFailure(frame,"ui-result",ex);throw ex;}
                }catch(Exception ex){Throwable cause=ex.getCause()==null?ex:ex.getCause();status.setText("Error: "+cause.getMessage());}
            }
        }.execute();
    }
    public <T> void use(String message,Callable<T> task,Consumer<T> display){
        if(!ready()){if(!busy)status.setText("Connect first");return;}
        run(message,task,display);
    }
}
