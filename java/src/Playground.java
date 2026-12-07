import javax.swing.*;
import java.awt.*;
import shared.Theme;
import shared.UsageHistory;
import shared.UsageTelemetry;
import shared.PythonWorker;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import toys.*;

public final class Playground {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            Theme.install();
            JFrame frame=new JFrame("forbanTearny / Playground");
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            JPanel content=new JPanel(new BorderLayout(12,12));
            JPanel grid=new JPanel(new GridLayout(0,2,12,12));
            grid.add(tile("file-bytes","01 / MATERIAL","File Byte Explorer","Look inside files, byte by byte.",FileByteExplorer::show));
            grid.add(tile("resources","02 / ENVIRONMENT","Resource Inspector","Discover the machinery already installed.",ResourceInspector::show));
            grid.add(tile("file-channel","03 / TRANSPORT","FileChannel Playground","Follow a message through its lifecycle.",IpcPlayground::show));
            grid.add(tile("keflex","04 / RANDOMNESS","Keflex Playground","Turn file material into a living bitstream.",KeflexPlayground::show));
            grid.add(tile("genetics","05 / INHERITANCE","Genetics Playground","Breed files and inspect the offspring.",GeneticsPlayground::show));
            grid.add(tile("randomness","06 / DISTRIBUTIONS","Randomness Laboratory","Compare distributions and temporal patterns.",RandomnessLaboratory::show));
            grid.add(tile("file-creature","07 / MORPHOGENESIS","File Creature","Stir a living pond of file-derived creatures.",FileCreaturePlayground::show));
            grid.add(tile("wav-inspector","08 / AUDIO","WAV Inspector","Inspect sound as sample material.",WavInspector::show));
            grid.add(tile("audio-transform","09 / TRANSFORM","Audio Transform Lab","Gain, channels and resampling.",AudioTransformLab::show));
            grid.add(tile("audio-devices","10 / DEVICES","Audio Device Lab","Record and monitor local devices.",AudioDeviceLab::show));
            grid.add(tile("keflex-embedding","11 / GEOMETRY","Keflex Embedding Lab","Give words a file-derived geometry.",KeflexEmbeddingLab::show));
            grid.add(tile("oscillator","12 / OSCILLATORS","Oscillator Playground","Sine waves, panning and phase.",OscillatorPlayground::show));
            grid.add(tile("tone-mixer","13 / MIXING","Tone Mixer","Layer tones and tune them live.",ToneMixerPlayground::show));
            grid.add(tile("spectrum-pitch","14 / SPECTRUM","Spectrum and Pitch","Find frequency and periodicity.",SpectrumPitchLab::show));
            grid.add(tile("wavelets","15 / WAVELETS","Wavelet Laboratory","See sound change across time and scale.",WaveletPlayground::show));
            grid.add(tile("centroid","16 / CENTROID","Centroid Trail","Follow the angular center of sound.",CentroidPlayground::show));
            grid.add(tile("composition","17 / COMPOSITION","Sample Composition","Blend two clips into one.",CompositionPlayground::show));
            grid.add(tile("corpus","18 / CORPUS","Text Repository","Discover and search your local text collection.",CorpusPlayground::show));
            grid.add(tile("genefall","19 / GENETIC WORLD","Genefall","Explore an evolving terrestrial world.",GenefallPlayground::show));
            grid.add(tile("ant-colony","20 / AGENTS","Ant Colony","Watch worker ants remodel the repository.",AntColonyPlayground::show));
            JScrollPane scroll=new JScrollPane(grid);
            scroll.setBorder(null);scroll.getVerticalScrollBar().setUnitIncrement(20);
            content.add(scroll,BorderLayout.CENTER);
            JLabel historyStatus=Theme.caption(grid.getComponentCount()+" instruments  /  Reading local usage history…");
            content.add(historyStatus,BorderLayout.SOUTH);
            frame.setContentPane(content);
            Theme.frame(frame,"forbanTearny","A cabinet of computational curiosities.");
            trackHistory(frame,grid,historyStatus);
            frame.setSize(800,660);frame.setMinimumSize(new Dimension(610,440));frame.setLocationByPlatform(true);frame.setVisible(true);
        });
    }
    private static void trackHistory(JFrame frame,JPanel grid,JLabel status){
        List<InstrumentTile> tiles=new ArrayList<>();
        for(Component c:grid.getComponents())if(c instanceof InstrumentTile tile)tiles.add(tile);
        final UsageHistory[] history={null};
        final boolean[] busy={false};
        Runnable update=()->{
            if(busy[0]||!frame.isDisplayable())return;
            busy[0]=true;
            new SwingWorker<UsageHistory.Snapshot,Void>(){
                @Override protected UsageHistory.Snapshot doInBackground()throws Exception{
                    var root=PythonWorker.projectRoot();
                    if("0".equals(System.getenv("FORBANTEARNY_TELEMETRY"))||java.nio.file.Files.exists(root.resolve(".telemetry-off")))
                        return null;
                    if(history[0]==null)history[0]=new UsageHistory(root.resolve("telemetry/sessions"));
                    return history[0].load(System.currentTimeMillis());
                }
                @Override protected void done(){
                    busy[0]=false;if(!frame.isDisplayable())return;
                    try{
                        var snapshot=get();long now=System.currentTimeMillis();
                        for(InstrumentTile tile:tiles)tile.update(snapshot,now);
                        if(snapshot==null)status.setText(tiles.size()+" instruments  /  Usage history disabled");
                        else if(!snapshot.hasHistory())status.setText(tiles.size()+" instruments  /  No recorded instrument use yet");
                        else status.setText(tiles.size()+" instruments  /  Recent use glows; older use fades"+
                            (snapshot.approximateSessions()>0?"  /  Older dates estimated":"")+
                            (snapshot.unreadable()>0?"  /  Partial history":""));
                    }catch(Exception ex){
                        for(InstrumentTile tile:tiles)tile.update(null,System.currentTimeMillis());
                        status.setText(tiles.size()+" instruments  /  Usage history unavailable");
                        UsageTelemetry.reportFailure(frame,"usage-history",ex);
                    }
                }
            }.execute();
        };
        Timer timer=new Timer(15000,e->update.run());
        frame.addWindowListener(new WindowAdapter(){
            @Override public void windowOpened(WindowEvent e){update.run();timer.start();}
            @Override public void windowClosed(WindowEvent e){timer.stop();}
        });
        frame.addWindowFocusListener(new WindowAdapter(){@Override public void windowGainedFocus(WindowEvent e){update.run();}});
    }
    static JPanel tile(String id,String category,String title,String detail,Runnable launch){
        return new InstrumentTile(id,category,title,detail,launch);
    }
    private static Color mix(Color a,Color b,double t){
        t=Math.max(0,Math.min(1,t));
        return new Color((int)Math.round(a.getRed()+(b.getRed()-a.getRed())*t),
            (int)Math.round(a.getGreen()+(b.getGreen()-a.getGreen())*t),
            (int)Math.round(a.getBlue()+(b.getBlue()-a.getBlue())*t));
    }
    private static final class InstrumentTile extends JPanel{
        final String id;
        final JLabel tag,name,detail,usage;
        final JButton open;
        double glow=0, freshness=1;
        boolean unused=false, observed=false;
        InstrumentTile(String id,String category,String title,String description,Runnable launch){
            super(new BorderLayout(8,8));this.id=id;setOpaque(false);
            setBorder(Theme.inset(14));
            tag=Theme.caption(category);tag.setForeground(Theme.ACCENT);
            name=new JLabel(title);name.setFont(name.getFont().deriveFont(Font.BOLD,17f));
            detail=Theme.caption(description);usage=Theme.caption(" ");
            usage.setFont(usage.getFont().deriveFont(11f));
            JPanel labels=new JPanel(new GridLayout(0,1,0,4));labels.setOpaque(false);
            labels.add(tag);labels.add(name);labels.add(detail);labels.add(usage);
            add(labels,BorderLayout.CENTER);
            open=Theme.action("Open instrument",launch);add(open,BorderLayout.SOUTH);
            setPreferredSize(new Dimension(350,154));update(null,System.currentTimeMillis());
        }
        void update(UsageHistory.Snapshot history,long now){
            var u=history==null?new UsageHistory.Use(0,0,0):history.use(id);
            observed=u.observed();unused=history!=null&&history.hasHistory()&&!observed;
            freshness=observed?history.freshness(id,now):unused?0:1;
            glow=observed?history.glow(id,now):0;
            name.setForeground(mix(new Color(151,158,164),Theme.TEXT,.25+.75*freshness));
            tag.setForeground(mix(new Color(119,126,131),Theme.ACCENT,observed?freshness:unused?0:1));
            detail.setForeground(mix(new Color(127,134,140),Theme.MUTED,freshness));
            usage.setForeground(mix(new Color(126,134,139),Theme.ACCENT,glow));
            if(observed){
                long mins=u.activeMs()/UsageHistory.MINUTE;
                usage.setText(u.opens()+" visits  /  "+(mins>0?mins+" min active": "under 1 min active"));
                setToolTipText("Recorded use only. Brightness combines recency and cumulative use.");
            }else{
                usage.setText(unused?"Not yet observed":" ");
                setToolTipText(unused?"No recorded use. Still fully available.":null);
            }
            // The same action stays available and legible even on dormant tiles.
            open.setForeground(mix(new Color(183,191,196),Theme.TEXT,freshness));
            repaint();
        }
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();
            Color dormant=new Color(34,36,39);
            Color fill=mix(dormant,Theme.PANEL,freshness);
            fill=mix(fill,new Color(37,86,79),glow*.8);
            g.setColor(fill);g.fillRoundRect(3,3,w-6,h-6,18,18);
            if(glow>0.015){
                for(int k=5;k>=1;k--){
                    int alpha=(int)(glow*18*(6-k));
                    g.setColor(new Color(100,220,196,Math.min(255,alpha)));
                    g.setStroke(new BasicStroke(k*1.4f));
                    g.drawRoundRect(5,5,w-10,h-10,16,16);
                }
                g.setPaint(new GradientPaint(5,4,new Color(100,220,196,(int)(glow*160)),
                    w*.8f,4,new Color(100,220,196,0)));
                g.fillRoundRect(14,4,w-28,3,3,3);
            }
            g.setStroke(new BasicStroke(1f));
            g.setColor(mix(new Color(62,65,68),Theme.ACCENT,glow));
            g.drawRoundRect(4,4,w-8,h-8,16,16);g.dispose();
        }
    }
}
