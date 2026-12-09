package builder;

import shared.Theme;
import shared.Json;
import shared.UsageTelemetry;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/** Nonmodal experiment bench owned by Builder, not an independent launcher. */
final class ExperimentPanel {
    static void show(JFrame owner,String initial,Path javac){
        new ExperimentPanel(owner,initial,javac).open();
    }
    private final JFrame owner;
    private final JDialog dialog;
    private final Path javac;
    private final JComboBox<ExperimentCatalog.Recipe> recipes=new JComboBox<>(ExperimentCatalog.RECIPES.toArray(ExperimentCatalog.Recipe[]::new));
    private final JPanel fields=new JPanel(new GridBagLayout());
    private final ArrayList<JTextField> inputs=new ArrayList<>();
    private final JTextArea description=new JTextArea(4,40),output=new JTextArea();
    private final JLabel status=new JLabel("Ready · explicit invocation only");
    private final Plot plot=new Plot();
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"builder-experiment");t.setDaemon(true);return t;});
    private volatile ExperimentSession session;
    private volatile boolean closed;
    private JButton invoke,reset,saveFixture,replayFixture;
    private final ArrayList<ExperimentFixture.Step> observations=new ArrayList<>();
    private boolean historyComplete=true;
    ExperimentPanel(JFrame owner,String initial,Path javac){
        this.owner=owner;this.javac=javac;dialog=new JDialog(owner,"Builder · Function laboratory",false);
        if(initial!=null)recipes.setSelectedItem(ExperimentCatalog.get(initial));
    }
    void open(){
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel root=new JPanel(new BorderLayout(8,8));root.setBorder(Theme.inset(12));
        JPanel top=new JPanel(new BorderLayout(3,3));top.add(recipes,BorderLayout.NORTH);
        description.setEditable(false);description.setLineWrap(true);description.setWrapStyleWord(true);top.add(description,BorderLayout.CENTER);top.add(fields,BorderLayout.SOUTH);
        root.add(top,BorderLayout.NORTH);
        output.setEditable(false);output.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,plot,new JScrollPane(output));split.setResizeWeight(.42);root.add(split,BorderLayout.CENTER);
        JPanel bar=Theme.row();invoke=Theme.action("Invoke",this::invoke);reset=Theme.action("Reset experiment",this::reset);saveFixture=Theme.action("Save fixture",this::saveFixture);replayFixture=Theme.action("Replay fixture",this::replayFixture);saveFixture.setEnabled(false);
        bar.add(invoke);bar.add(reset);bar.add(saveFixture);bar.add(replayFixture);bar.add(status);root.add(bar,BorderLayout.SOUTH);
        recipes.addActionListener(e->{reset();configure();});
        configure();dialog.setContentPane(root);dialog.setSize(760,700);dialog.setLocationRelativeTo(owner);
        dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){closed=true;stopSession();worker.shutdownNow();}});
        dialog.setVisible(true);
    }
    void configure(){
        var recipe=(ExperimentCatalog.Recipe)recipes.getSelectedItem();if(recipe==null)return;
        description.setText(recipe.symbol()+"\n"+recipe.description()+"\n"+(recipe.stateful()?"State persists until Reset.":"Stateless operation."));
        fields.removeAll();inputs.clear();int row=0;
        for(var field:recipe.fields()){
            GridBagConstraints c=new GridBagConstraints();c.gridx=0;c.gridy=row;c.anchor=GridBagConstraints.WEST;c.insets=new Insets(3,3,3,3);
            fields.add(new JLabel(field.name()),c);JTextField in=new JTextField(field.initial(),25);in.setToolTipText(field.meaning());inputs.add(in);
            c.gridx=1;c.weightx=1;c.fill=GridBagConstraints.HORIZONTAL;fields.add(in,c);row++;
        }
        fields.revalidate();fields.repaint();
    }
    void invoke(){
        var recipe=(ExperimentCatalog.Recipe)recipes.getSelectedItem();if(recipe==null)return;
        List<String> values=inputs.stream().map(JTextField::getText).toList();
        invoke.setEnabled(false);recipes.setEnabled(false);saveFixture.setEnabled(false);replayFixture.setEnabled(false);status.setText("Compiling or invoking isolated experiment…");
        ExperimentSession existing=session;
        ExperimentSession target=existing==null?new ExperimentSession():existing;
        session=target;
        worker.submit(()->{
            long started=System.nanoTime();boolean ok=false;
            try{
                if(existing==null){
                    Path root=Path.of(System.getProperty("user.home"),".forbantearny","builder","experiments");
                    target.start(root,javac==null?JavaBuild.discover():JavaBuild.selected(javac));
                }
                var result=target.invoke(recipe.id(),values);ok=result.ok();
                SwingUtilities.invokeLater(()->{
                    if(closed||session!=target)return;
                    if(observations.size()<ExperimentFixture.MAX_STEPS)observations.add(ExperimentFixture.Step.observed(values,result));else historyComplete=false;
                    output.setText(result.ok()?format(result.value(),0):result.error());output.setCaretPosition(0);
                    plot.values=series(result.value());plot.repaint();
                    status.setText((result.ok()?"Completed":"Operation rejected")+" · "+String.format(Locale.ROOT,"%.3f ms",result.nanos()/1e6));
                    invoke.setEnabled(true);recipes.setEnabled(true);saveFixture.setEnabled(historyComplete&&!observations.isEmpty());replayFixture.setEnabled(true);
                });
            }catch(Exception ex){
                target.close();
                SwingUtilities.invokeLater(()->{if(closed||session!=target)return;session=null;observations.clear();historyComplete=true;output.setText(ex.toString());status.setText("Session failed; invoke to restart.");invoke.setEnabled(true);recipes.setEnabled(true);saveFixture.setEnabled(false);replayFixture.setEnabled(true);});
            }finally{UsageTelemetry.nativeOperation(owner,"builder-experiment-invoke",false,ok,(System.nanoTime()-started)/1_000_000);}
        });
    }
    void stopSession(){var old=session;session=null;if(old!=null)old.close();}
    void reset(){
        stopSession();observations.clear();historyComplete=true;output.setText("");plot.values=List.of();plot.repaint();invoke.setEnabled(true);recipes.setEnabled(true);saveFixture.setEnabled(false);replayFixture.setEnabled(true);
        status.setText("Reset · next invocation starts a fresh instance");
        UsageTelemetry.nativeOperation(owner,"builder-experiment-reset",false,true,0);
    }
    void saveFixture(){
        if(!historyComplete||observations.isEmpty())return;
        var recipe=(ExperimentCatalog.Recipe)recipes.getSelectedItem();if(recipe==null)return;
        JFileChooser chooser=new JFileChooser();chooser.setSelectedFile(new java.io.File(recipe.id()+".experiment.json"));
        if(chooser.showSaveDialog(dialog)!=JFileChooser.APPROVE_OPTION)return;
        try{
            new ExperimentFixture(recipe.id(),observations).save(chooser.getSelectedFile().toPath());
            status.setText("Saved "+observations.size()+" observed calls (includes entered values).");
            UsageTelemetry.nativeOperation(owner,"builder-fixture-save",false,true,0);
        }catch(Exception e){status.setText("Save failed: "+e.getMessage());}
    }
    void replayFixture(){
        JFileChooser chooser=new JFileChooser();if(chooser.showOpenDialog(dialog)!=JFileChooser.APPROVE_OPTION)return;
        final ExperimentFixture fixture;
        try{fixture=ExperimentFixture.load(chooser.getSelectedFile().toPath());}
        catch(Exception e){status.setText("Invalid fixture: "+e.getMessage());return;}
        reset();recipes.setSelectedItem(ExperimentCatalog.get(fixture.recipe()));
        invoke.setEnabled(false);recipes.setEnabled(false);replayFixture.setEnabled(false);saveFixture.setEnabled(false);
        status.setText("Replaying in a fresh isolated child…");
        ExperimentSession target=new ExperimentSession();session=target;
        worker.submit(()->{
            long began=System.nanoTime();boolean ok=false;
            try{
                Path root=Path.of(System.getProperty("user.home"),".forbantearny","builder","experiments");
                target.start(root,javac==null?JavaBuild.discover():JavaBuild.selected(javac));
                int mismatch=fixture.replay(target);ok=mismatch==0;
                SwingUtilities.invokeLater(()->{
                    if(closed||session!=target)return;
                    stopSession();
                    output.setText(mismatch==0?"All "+fixture.steps().size()+" observed results matched.":"Different result at call "+mismatch+".");
                    status.setText(mismatch==0?"Fixture passed":"Fixture mismatch");
                    invoke.setEnabled(true);recipes.setEnabled(true);replayFixture.setEnabled(true);
                });
            }catch(Exception e){
                SwingUtilities.invokeLater(()->{
                    if(closed||session!=target)return;
                    stopSession();output.setText(e.toString());status.setText("Replay failed");
                    invoke.setEnabled(true);recipes.setEnabled(true);replayFixture.setEnabled(true);
                });
            }finally{target.close();UsageTelemetry.nativeOperation(owner,"builder-fixture-replay",false,ok,(System.nanoTime()-began)/1_000_000);}
        });
    }
    static String format(Object value,int depth){
        if(value instanceof Map<?,?> m){
            StringBuilder s=new StringBuilder();m.forEach((k,v)->s.append("  ".repeat(depth)).append(k).append(": ").append(v instanceof Map<?,?>?"\n":"").append(format(v,depth+1)).append('\n'));return s.toString();
        }
        return Json.write(value);
    }
    static List<Double> series(Object value){
        if(!(value instanceof Map<?,?> m))return List.of();
        Object v=m.containsKey("samples")?m.get("samples"):m.get("values");
        if(!(v instanceof List<?> l))return List.of();
        ArrayList<Double> out=new ArrayList<>();for(Object x:l)if(x instanceof Number n&&Double.isFinite(n.doubleValue()))out.add(n.doubleValue());else return List.of();
        return List.copyOf(out);
    }
    static final class Plot extends JPanel{
        List<Double> values=List.of();
        Plot(){setBackground(Theme.FIELD);setPreferredSize(new Dimension(400,160));}
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth()-40,h=getHeight()-45;g.setColor(Theme.MUTED);g.drawString(values.isEmpty()?"Output preview":"Output samples · "+values.size()+" points",15,19);
            if(values.isEmpty()||w<1||h<1){g.dispose();return;}
            double lo=Math.min(0,Collections.min(values)),hi=Math.max(0,Collections.max(values));if(hi==lo)hi=lo+1;
            g.setColor(Theme.BORDER);int zero=30+(int)(hi/(hi-lo)*h);g.drawLine(20,zero,20+w,zero);
            g.setColor(Theme.ACCENT);g.setStroke(new BasicStroke(1.7f));int px=0,py=0;
            for(int i=0;i<values.size();i++){
                int x=20+(int)((long)i*w/Math.max(1,values.size()-1)),y=30+(int)((hi-values.get(i))/(hi-lo)*h);
                if(i>0)g.drawLine(px,py,x,y);g.fillOval(x-2,y-2,4,4);px=x;py=y;
            }g.dispose();
        }
    }
}
