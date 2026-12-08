package shared;

import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

/** One-click launches from the existing grid. All source copying and compilation
 * run away from the event dispatch thread; child JVMs own their own lifecycle. */
public final class IntegratedApplicationLauncher {
    private static final Map<IntegratedApplications.App,Process> running=new EnumMap<>(IntegratedApplications.App.class);
    private static final Set<IntegratedApplications.App> starting=EnumSet.noneOf(IntegratedApplications.App.class);
    private static final Preferences preferences=Preferences.userNodeForPackage(IntegratedApplicationLauncher.class);
    private IntegratedApplicationLauncher(){}
    private static String operation(IntegratedApplications.App app){
        return switch(app){case OVERTONE->"overtone-launch";case GANGLION->"ganglion-launch";case MARITIME->"maritime-age-launch";case CHATTERBOX->"chatterbox-launch";};
    }
    public static void open(JFrame owner,IntegratedApplications.App app){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(()->open(owner,app));return;}
        Process prior=running.get(app);
        if(prior!=null&&prior.isAlive()){
            JOptionPane.showMessageDialog(owner,app.folder+" is already running.");return;
        }
        if(!starting.add(app))return;
        Path jdk=Path.of(preferences.get(app.name()+".jdk",System.getProperty("java.home")));
        start(owner,app,jdk);
    }
    private static void start(JFrame owner,IntegratedApplications.App app,Path jdk){
        JDialog dialog=new JDialog(owner,"Opening "+app.folder,false);
        JLabel message=new JLabel("Checking consolidated source and compiled files…");
        JProgressBar progress=new JProgressBar();progress.setIndeterminate(true);
        JPanel panel=new JPanel(new BorderLayout(10,10));
        panel.setBorder(BorderFactory.createEmptyBorder(16,16,16,16));
        panel.add(message,BorderLayout.NORTH);panel.add(progress,BorderLayout.CENTER);
        dialog.setContentPane(panel);dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        dialog.pack();dialog.setLocationRelativeTo(owner);dialog.setVisible(true);
        long begin=System.nanoTime();
        new SwingWorker<IntegratedApplications.Launch,Void>(){
            @Override protected IntegratedApplications.Launch doInBackground()throws Exception{
                var layout=IntegratedApplications.prepare(RepositoryRoot.find(),app,jdk);
                var result=IntegratedApplications.open(layout);
                if(result.process().waitFor(1500,TimeUnit.MILLISECONDS)&&result.process().exitValue()!=0)
                    throw new java.io.IOException("Application exited with code "+result.process().exitValue()+". See "+result.log());
                return result;
            }
            @Override protected void done(){
                starting.remove(app);dialog.dispose();
                try{
                    var result=get();running.put(app,result.process());
                    UsageTelemetry.nativeOperation(owner,operation(app),false,true,(System.nanoTime()-begin)/1_000_000);
                    result.process().onExit().thenAccept(p->SwingUtilities.invokeLater(()->{
                        if(running.get(app)==p)running.remove(app);
                        if(p.exitValue()!=0&&owner.isDisplayable()){
                            UsageTelemetry.nativeOperation(owner,operation(app),true,false,0);
                            JOptionPane.showMessageDialog(owner,app.folder+" exited with code "+p.exitValue()+".\nLocal log: "+result.log(),"Application stopped",JOptionPane.WARNING_MESSAGE);
                        }
                    }));
                }catch(Exception ex){
                    UsageTelemetry.nativeOperation(owner,operation(app),false,false,(System.nanoTime()-begin)/1_000_000);
                    if(!owner.isDisplayable())return;
                    Throwable cause=ex.getCause()==null?ex:ex.getCause();
                    Object[] options={"Choose installed JDK…","Close"};
                    int choice=JOptionPane.showOptionDialog(owner,app.folder+" could not open.\n"+cause.getMessage()+"\nNo libraries were downloaded.",
                        "Application launch",JOptionPane.DEFAULT_OPTION,JOptionPane.ERROR_MESSAGE,null,options,options[1]);
                    if(choice==0){
                        JFileChooser chooser=new JFileChooser(jdk.toFile());chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                        chooser.setDialogTitle("Choose installed JDK for "+app.folder);
                        if(chooser.showOpenDialog(owner)==JFileChooser.APPROVE_OPTION){
                            Path selected=chooser.getSelectedFile().toPath();preferences.put(app.name()+".jdk",selected.toString());
                            if(starting.add(app))start(owner,app,selected);
                        }
                    }
                }
            }
        }.execute();
    }
}
