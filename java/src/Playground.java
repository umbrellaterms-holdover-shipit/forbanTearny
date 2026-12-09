import javax.swing.*;
import java.awt.*;
import shared.Theme;
import shared.UsageHistory;
import shared.UsageTelemetry;
import shared.RepositoryRoot;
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
            grid.add(tile("genefall","01 / GENETIC WORLD","Genefall","Explore an evolving terrestrial world.",GenefallPlayground::show));
            grid.add(tile("ant-colony","02 / AGENTS","Ant Colony","Watch worker ants remodel the repository.",AntColonyPlayground::show));
            grid.add(tile("file-creature","03 / MORPHOGENESIS","File Creature","Stir a living pond of file-derived creatures.",FileCreaturePlayground::show));
            grid.add(tile("resonance","04 / SOUND GARDEN","Resonance","Grow sound into waveforms, spectra and orbital trails.",ResonancePlayground::show));
            grid.add(tile("keflex-atlas","NEW / INTERPRETATIONS","Keflex Atlas","Dock and compare many views of the same specimen.",KeflexAtlas::openWindow));
            grid.add(tile("germarium","05 / INHERITED GEOMETRY","Germarium","Breed files, touch their bytes, grow word constellations.",GermariumPlayground::show));
            grid.add(tile("corpus","06 / CORPUS","Text Repository","Discover and search your local text collection.",CorpusPlayground::show));
            grid.add(tile("overtone","APPLICATION / AUDIO WORKSPACE","Overtone","Open the original dockable audio processors and mixer.",()->openNative(frame,"overtone-launch",overtone.Overtone::openWindow)));
            grid.add(tile("ganglion","APPLICATION / NEURAL PATCHWORK","Ganglion","Open the full neural graph editor.",()->openNative(frame,"ganglion-launch",ganglion.Ganglion::openWindow)));
            grid.add(tile("maritime-age","APPLICATION / OCEAN WORLD","Maritime Age","Open the original world and sailing game.",()->maritime.MaritimeGPU.openWindow(frame)));
            grid.add(tile("playground-builder","NEW / CONSTRUCTION","Builder","Compile Java and watch individual ports compute.",builder.BuilderWindow::show));
            grid.add(tile("chatterbox","APPLICATION / KNOWLEDGE","Chatterbox","Open the complete vault and listening workspace.",()->shared.IntegratedApplicationLauncher.open(frame,shared.IntegratedApplications.App.CHATTERBOX)));
            addDiscovery(grid,"discovery-ripple-pond","Ripple Pond","Touch water and watch rings meet.","toys.RipplePond");
            addDiscovery(grid,"discovery-rule-tapestry","Rule Tapestry","Grow a tapestry from a tiny rule.","toys.RuleTapestry");
            addDiscovery(grid,"discovery-magnetic-ink","Magnetic Ink","Move magnets through a field of ink.","toys.MagneticInk");
            addDiscovery(grid,"discovery-gravity-orchard","Gravity Orchard","Plant attractors and watch seeds wander.","toys.GravityOrchard");
            addDiscovery(grid,"discovery-sand-table","Sand Table","Pour grains and sculpt slopes.","toys.SandTable");
            addDiscovery(grid,"discovery-moss-window","Moss Window","Plant cells and watch a colony bloom.","toys.MossWindow");
            addDiscovery(grid,"discovery-path-loom","Path Loom","Draw a maze and weave a route through it.","toys.PathLoom");
            addDiscovery(grid,"discovery-paper-river","Paper River","Sculpt terrain and watch water choose its way.","toys.PaperRiver");
            addDiscovery(grid,"discovery-crystal-table","Crystal Table","Grow competing crystals from seeds.","toys.CrystalTable");
            addDiscovery(grid,"discovery-ink-diffusion","Ink Diffusion","Paint pigment and watch it spread.","toys.InkDiffusion");
            addDiscovery(grid,"discovery-orbit-clock","Orbit Clock","Compose moving circles into a drawing.","toys.OrbitClock");
            addDiscovery(grid,"discovery-folded-light","Folded Light","Draw one line and let mirrors make a flower.","toys.FoldedLight");
            addDiscovery(grid,"discovery-bead-abacus","Bead Abacus","Play with carries in colorful beads.","toys.BeadAbacus");
            addDiscovery(grid,"discovery-strange-atlas","Strange Atlas","Watch nearby seeds diverge in a chaotic map.","toys.StrangeAtlas");
            addDiscovery(grid,"discovery-little-language","Little Language","Rewrite a tiny grammar and see it grow.","toys.LittleLanguage");
            addDiscovery(grid,"discovery-word-constellations","Word Constellations","Find unexpected neighbors among words.","toys.WordConstellations");
            addDiscovery(grid,"discovery-phrase-press","Phrase Press","Cut two phrases apart and weave them together.","toys.PhrasePress");
            addDiscovery(grid,"discovery-string-orchard","String Orchard","Breed little strings and see their family tree.","toys.StringOrchard");
            addDiscovery(grid,"discovery-color-mill","Color Mill","Mix colors and grow a palette.","toys.ColorMill");
            addDiscovery(grid,"discovery-tile-weaver","Tile Weaver","Make mosaics by copying local patterns.","toys.TileWeaver");
            addDiscovery(grid,"discovery-signal-garden","Signal Garden","Draw a signal and feed it through a filter.","toys.SignalGarden");
            addDiscovery(grid,"discovery-echo-mirror","Echo Mirror","Sculpt a pulse into a pattern of echoes.","toys.EchoMirror");
            addDiscovery(grid,"discovery-tiny-compass","Tiny Compass","Draw a route by turning a little compass.","toys.TinyCompass");
            addDiscovery(grid,"discovery-domino-garden","Domino Garden","Set up a chain and knock it over.","toys.DominoGarden");
            JScrollPane scroll=new JScrollPane(grid);
            scroll.setBorder(null);scroll.getVerticalScrollBar().setUnitIncrement(20);
            content.add(scroll,BorderLayout.CENTER);
            JLabel historyStatus=Theme.caption(grid.getComponentCount()+" instruments  /  Reading local usage history…");
            JPanel footer=new JPanel(new BorderLayout(8,0));footer.setOpaque(false);footer.add(historyStatus,BorderLayout.CENTER);
            JPopupMenu menu=new JPopupMenu();
            addTool(menu,"File Byte Explorer",FileByteExplorer::show);
            addTool(menu,"Resource Inspector",ResourceInspector::show);
            addTool(menu,"FileChannel Playground",IpcPlayground::show);
            addTool(menu,"Keflex Playground",KeflexPlayground::show);
            addTool(menu,"Genetics Playground",GeneticsPlayground::show);
            addTool(menu,"Randomness Laboratory",RandomnessLaboratory::show);
            addTool(menu,"WAV Inspector",WavInspector::show);
            addTool(menu,"Audio Transform Lab",AudioTransformLab::show);
            addTool(menu,"Audio Device Lab",AudioDeviceLab::show);
            addTool(menu,"Keflex Embedding Lab",KeflexEmbeddingLab::show);
            addTool(menu,"Oscillator Playground",OscillatorPlayground::show);
            addTool(menu,"Tone Mixer",ToneMixerPlayground::show);
            addTool(menu,"Spectrum and Pitch",SpectrumPitchLab::show);
            addTool(menu,"Wavelet Laboratory",WaveletPlayground::show);
            addTool(menu,"Centroid Trail",CentroidPlayground::show);
            addTool(menu,"Sample Composition",CompositionPlayground::show);
            JButton tools=Theme.action("Original instruments…",()->{});tools.addActionListener(e->menu.show(tools,0,-menu.getPreferredSize().height));footer.add(tools,BorderLayout.EAST);
            content.add(footer,BorderLayout.SOUTH);
            frame.setContentPane(content);
            Theme.frame(frame,"forbanTearny","A cabinet of computational curiosities.");
            trackHistory(frame,grid,historyStatus);
            frame.setSize(900,720);frame.setMinimumSize(new Dimension(610,440));frame.setLocationByPlatform(true);frame.setVisible(true);
        });
    }
    private static void openNative(JFrame owner,String operation,Runnable open){
        long start=System.nanoTime();
        try{open.run();UsageTelemetry.nativeOperation(owner,operation,false,true,(System.nanoTime()-start)/1_000_000);}
        catch(RuntimeException|LinkageError ex){
            UsageTelemetry.reportFailure(owner,operation,ex);
            JOptionPane.showMessageDialog(owner,"Application could not open: "+ex,"Playground",JOptionPane.ERROR_MESSAGE);
        }
    }
    // Fixed discovery inventory: pending ant implementations are omitted, not broken launch buttons.
    private static void addDiscovery(JPanel grid,String id,String title,String detail,String className){
        try{
            Class<?> type=Class.forName(className,false,Playground.class.getClassLoader());
            java.lang.reflect.Method show=type.getMethod("show");
            if(!java.lang.reflect.Modifier.isStatic(show.getModifiers()))return;
            grid.add(tile(id,"NEW / DISCOVERY",title,detail,()->{
                try{show.invoke(null);}catch(ReflectiveOperationException|LinkageError e){
                    UsageTelemetry.reportFailure((JFrame)SwingUtilities.getWindowAncestor(grid),"ui-result",e);
                    JOptionPane.showMessageDialog(grid,"This instrument could not open.","Playground",JOptionPane.ERROR_MESSAGE);
                }
            }));
        }catch(ClassNotFoundException|NoSuchMethodException|LinkageError pending){/* Not delivered yet. */}
    }
    private static void addTool(JPopupMenu menu,String title,Runnable launch){JMenuItem item=new JMenuItem(title);item.addActionListener(e->launch.run());menu.add(item);}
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
                    var root=RepositoryRoot.find();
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
            observed=u.observed();unused=history!=null&&history.hasHistory()&&!observed&&!id.equals("resonance")&&!id.equals("germarium");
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
