package ganglion;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;

public final class Ganglion extends JPanel {
    static final Color BG=new Color(0x10151f),PANEL=new Color(0x1b2331),EDGE=new Color(0x344054),INK=new Color(0xe4e9f2),MUTED=new Color(0x93a2b7),TEAL=new Color(0x54dfce),VIOLET=new Color(0xb19aff),GOLD=new Color(0xf3c66d),RED=new Color(0xff8e91);
    static final String[] KINDS={"Body Sensors","Muscle Output","Sine","Microphone","Webcam","WAV","Dense","Conv1D","Conv2D","GRU","Gain","Keflex","Delay","Observe","Function Input","File","Concatenate","Audio Fit","Audio Mix","Mixer","RMS","Repeat","Self Sense","Mutation Vote"};
    static final List<String> PALETTE_KINDS=List.of("Body Sensors","Muscle Output","Concatenate","Microphone","Webcam","WAV","Keflex","Conv1D","Conv2D","Dense","Observe","Mixer","Gain","Delay","Repeat","Self Sense","Mutation Vote");
    final Engine engine=new Engine();
    final ArrayList<Engine.Node> nodes=new ArrayList<>();
    final GraphHistory history=new GraphHistory(),redoHistory=new GraphHistory();
    volatile boolean autoCondenseEnabled;boolean autoCondenseBusy,compressionDialog;
    JCheckBox evolutionToggle;JLabel globalRewardStatus=new JLabel("Global reward: not installed");
    final GraphEvolution.Policy evolutionPolicy=new GraphEvolution.Policy();
    record EvolutionTrial(GraphEvolution.Observation baseline,GraphHistory.Entry checkpoint,List<Engine.Node> candidate,GraphEvolution.Mutation mutation,String description,double budget,List<GraphEvolution.Credit> credits){}
    EvolutionTrial evolutionTrial;long evolutionAttempt=-1;long evolutionAttemptTick;boolean evolutionRollback;
    JCheckBox autoCondenseToggle;JLabel autoCondenseStatus=new JLabel("Automatic compression off");
    double tickBudget=50,smoothedTickMs;long autoLastCheck,autoLastFrame=-1,autoLastAttemptTick;int autoCursor;
    final ArrayDeque<Map<String,GraphCondense.Sample>> condensationSamples=new ArrayDeque<>();
    long condensationTick=-1;
    Set<ConnectionEdits.Cable> publishedLocks=Set.of();
    boolean historyReady,historyMuted,dragHistory;
    List<Engine.Node> previousWiring=List.of();
    List<Engine.Node> previousLayout=List.of();
    Set<ConnectionEdits.Cable> lockedCables=new HashSet<>(),previousLocks=Set.of();
    ConnectionEdits.Cable selectedCable;
    final Canvas canvas=new Canvas();
    final SignalAura signalAura=new SignalAura();
    volatile java.awt.image.BufferedImage auraImage;
    long lastHeatmap;double heatZoom,heatX,heatY;int heatWidth,heatHeight;
    boolean showSignalAura=true;
    int auraSensitivity;
    double monitorPixels=6,minimumZoomPercent=.01;
    final JPanel inspector=new JPanel();
    final JTabbedPane instruments=new JTabbedPane();
    final StreamMonitor streamMonitor=new StreamMonitor();
    final JLabel notice=new JLabel(" "),status=new JLabel("Ready"),detail=new JLabel(" "),backend=new JLabel("Python starts on demand");
    final JLabel materialLabel=new JLabel("Random file not yet selected");
    final JLabel learningLabel=new JLabel("No trials yet");
    static final Color PINK=new Color(0xf09aca),MINT=new Color(0x78e5b6);
    final JButton run=button("▶ Run"),pause=button("Ⅱ Pause"),randomGraphButton=button("✦ Random Graph…");
    final java.util.prefs.Preferences prefs=java.util.prefs.Preferences.userRoot().node("Ganglion");
    final javax.swing.Timer timer;
    JSpinner blockInterval;
    JSplitPane bodySplit,centerSplit;JTabbedPane libraryTabs;JButton focusButton;boolean canvasOnly;int leftDivider=205,rightDivider=-1;
    final Recovery recovery=Recovery.local();
    final JButton resume=button("Resume last graph");
    final JLabel recoveryStatus=new JLabel("Autosave idle");
    javax.swing.Timer autosaveTimer;
    Properties lastLayout;
    boolean recoveryArmed,checkpointBusy,restoring,closing;
    long lastCheckpointAt,lastCheckpointTick=-1;
    String selected;
    final LinkedHashSet<String> selectedNodes=new LinkedHashSet<>();
    GraphFixer.Result repairReport;
    final Map<String,Scope> pinned=new LinkedHashMap<>();
    Scope current=new Scope(null);
    Ganglion(){
        super(new BorderLayout(0,0));setBackground(BG);engine.defaultMicrophone=prefs.get("microphone.default","");showSignalAura=prefs.getBoolean("view.signalAura",true);auraSensitivity=Math.max(-24,Math.min(24,prefs.getInt("view.auraSensitivity",0)));engine.captureCallableActivity=showSignalAura;engine.adaptiveLearning=prefs.getBoolean("learning.adaptive.v2",false);engine.learningSpeed=validViewSetting(prefs.getDouble("learning.speed",5),5,false);monitorPixels=validViewSetting(prefs.getDouble("view.monitorPixels",6),6,true);minimumZoomPercent=validViewSetting(prefs.getDouble("view.minimumZoomPercent",.01),.01,false);
        JPanel bar=new JPanel(new FlowLayout(FlowLayout.LEFT,5,5));bar.setBackground(PANEL);
        JLabel logo=new JLabel("◉  GANGLION");logo.setFont(new Font("Dialog",Font.BOLD,15));logo.setForeground(VIOLET);bar.add(logo);
        randomGraphButton.setForeground(GOLD);randomGraphButton.addActionListener(e->randomGraph());JButton bodyGraph=button("Body graph");bodyGraph.addActionListener(e->bodyGraph());
        JButton fix=button("Rewire");fix.setToolTipText("New stochastic anatomy on every click; hold to keep rewiring");fix.addActionListener(e->rewireGraph());javax.swing.Timer shuffle=new javax.swing.Timer(650,e->rewireGraph());shuffle.setInitialDelay(650);fix.getModel().addChangeListener(e->{if(fix.getModel().isPressed()&&fix.getModel().isArmed()){if(!shuffle.isRunning())shuffle.start();}else shuffle.stop();});bar.add(fix);JButton reflow=button("Reflow");reflow.setToolTipText("New left-to-right layout; leaves connections and weights alone (F5)");reflow.addActionListener(e->reflowGraph());bar.add(reflow);JButton increase=button("Increase connectivity");increase.setToolTipText("Add incoming connections to selected nodes, or all nodes if none selected");increase.addActionListener(e->increaseConnectivity());bar.add(increase);JButton undoLayout=button("Undo reflow");undoLayout.addActionListener(e->undoReflow());JButton repair=button("Repair");repair.addActionListener(e->fixGraph());JButton undo=button("Undo wiring");undo.addActionListener(e->undoWiring());bar.add(undo);JButton undoGeneral=button("Undo");undoGeneral.setToolTipText("Undo the last graph edit (Ctrl+Z), including learned weights for structural edits");undoGeneral.addActionListener(e->undoGraph());bar.add(undoGeneral);JButton redo=button("Redo");redo.setToolTipText("Redo the last undone graph edit (Ctrl+Y)");redo.addActionListener(e->redoGraph());bar.add(redo);bar.add(run);bar.add(pause);
        JButton save=button("Save"),saveLayout=button("Save layout…"),open=button("Open"),settings=button("Backend…"),clear=button("New");saveLayout.setToolTipText("Save graph, positions and settings without neural weights");saveLayout.addActionListener(e->save(true));
        JButton micSettings=button("Default mic…");micSettings.setToolTipText("Application-wide default microphone");micSettings.addActionListener(e->defaultMicrophoneSettings(this));JButton project=menuButton("Project ▾",clear,open,resume,save,saveLayout);bar.add(project);JButton graph=menuButton("Graph ▾",randomGraphButton,bodyGraph,repair,undoLayout);bar.add(graph);JButton options=menuButton("Setup ▾",settings,micSettings);bar.add(options);
        bar.add(new JLabel("ms"));JSpinner interval=new JSpinner(new SpinnerNumberModel(100,10,5000,10));blockInterval=interval;interval.addChangeListener(e->engine.interval=(Integer)interval.getValue());interval.setToolTipText("Audio block duration in milliseconds");bar.add(interval);
        focusButton=button("Canvas only");focusButton.setToolTipText("F3: hide or restore side panels");focusButton.addActionListener(e->toggleCanvasOnly());bar.add(focusButton);
        resume.setEnabled(recovery.available());resume.setToolTipText("Restore the latest automatic recovery save, including compatible neural weights");resume.addActionListener(e->resumeGraph(interval,true));
        run.addActionListener(e->{if(!recoveryArmed)lastLayout=null;recoveryArmed=true;engine.running=true;});pause.addActionListener(e->engine.pause());
        settings.addActionListener(e->settings());save.addActionListener(e->save());open.addActionListener(e->open(interval));clear.addActionListener(e->{if(JOptionPane.showConfirmDialog(this,"Clear the graph?","New graph",JOptionPane.YES_NO_OPTION)==0){engine.pause();if(engine.audio.recording!=null)finishRecording(engine.audio.recording);nodes.clear();for(Scope s:pinned.values())instruments.remove(s);pinned.clear();selectOnly(null);publish();refreshInspector();}});
        JScrollPane toolbar=new JScrollPane(bar,JScrollPane.VERTICAL_SCROLLBAR_NEVER,JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);toolbar.setBorder(null);toolbar.getHorizontalScrollBar().setUnitIncrement(35);add(toolbar,BorderLayout.NORTH);
        JPanel palette=new JPanel();palette.setBackground(PANEL);palette.setLayout(new BoxLayout(palette,BoxLayout.Y_AXIS));palette.setBorder(new EmptyBorder(14,10,10,10));palette.add(heading("VIEW SETTINGS"));JCheckBox auraToggle=new JCheckBox("Signal aura",showSignalAura);auraToggle.setOpaque(false);auraToggle.setForeground(INK);auraToggle.setToolTipText("Graph-relative RMS activity: red to violet-white. Automatic exposure; adjust sensitivity below.");auraToggle.setAlignmentX(0);auraToggle.addActionListener(e->{showSignalAura=auraToggle.isSelected();engine.captureCallableActivity=showSignalAura;prefs.putBoolean("view.signalAura",showSignalAura);if(!showSignalAura)signalAura.clear();canvas.repaint();});palette.add(auraToggle);
        JLabel sensitivityLabel=new JLabel("Aura exposure");sensitivityLabel.setForeground(MUTED);sensitivityLabel.setAlignmentX(0);palette.add(sensitivityLabel);
        JSlider sensitivity=new JSlider(-24,24,auraSensitivity);sensitivity.setOpaque(false);sensitivity.setAlignmentX(0);sensitivity.setMaximumSize(new Dimension(Integer.MAX_VALUE,25));
        sensitivity.setToolTipText("Sensitivity relative to automatic graph-wide activity. Right = brighter; center = auto.");
        sensitivity.addChangeListener(e->{auraSensitivity=sensitivity.getValue();prefs.putInt("view.auraSensitivity",auraSensitivity);lastHeatmap=0;canvas.repaint();});palette.add(sensitivity);
        palette.add(Box.createVerticalStrut(12));palette.add(heading("CANVAS VIEW"));
        viewSpinner(palette,"Monitor cutoff (px)",monitorPixels,0,.5,"Minimum on-screen short side of a node. Set 0 to always draw monitors.",v->{monitorPixels=v;prefs.putDouble("view.monitorPixels",v);canvas.repaint();});
        viewSpinner(palette,"Minimum zoom (%)",minimumZoomPercent,Double.MIN_VALUE,.01,"Lowest allowed wheel zoom. Smaller values reveal larger graphs.",v->{minimumZoomPercent=v;prefs.putDouble("view.minimumZoomPercent",v);canvas.repaint();});
        JButton fit=button("Fit entire graph");fit.setAlignmentX(0);fit.setMaximumSize(new Dimension(Integer.MAX_VALUE,34));fit.addActionListener(e->canvas.fit(nodes));palette.add(fit);
        palette.add(Box.createVerticalStrut(12));
        JPanel viewPanel=palette;palette=sidebarPanel();palette.add(heading("GROWTH"));
        JLabel countLabel=new JLabel("Node count");countLabel.setForeground(MUTED);countLabel.setAlignmentX(0);palette.add(countLabel);
        JSpinner growCount=new JSpinner(new SpinnerNumberModel(prefInt("growth.count",20,1,500),1,500,1));
        growCount.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));growCount.setAlignmentX(0);
        growCount.addChangeListener(ev->prefs.putInt("growth.count",(Integer)growCount.getValue()));palette.add(growCount);
        JButton grow=button("Grow graph");grow.setForeground(GOLD);grow.setAlignmentX(0);grow.setMaximumSize(new Dimension(Integer.MAX_VALUE,34));
        grow.setToolTipText("Grow randomly connected Dense, Conv1D, Delay and Repeat nodes in all directions. Existing nodes and weights remain.");
        grow.addActionListener(ev->{try{growCount.commitEdit();growGraph((Integer)growCount.getValue());}catch(Exception ex){error(ex);}});palette.add(Box.createVerticalStrut(5));palette.add(grow);
        JButton prune=button("Prune unused / redundant");prune.setForeground(RED);prune.setAlignmentX(0);prune.setMaximumSize(new Dimension(Integer.MAX_VALUE,34));
        prune.setToolTipText("Remove unused neural branches or validated redundant layers; never rank nodes by signal flatness.");
        prune.addActionListener(ev->{try{growCount.commitEdit();pruneGraph((Integer)growCount.getValue(),false);}catch(Exception ex){error(ex);}});
        palette.add(Box.createVerticalStrut(5));palette.add(prune);
        JButton condense=button("Condense graph…");condense.setForeground(MINT);condense.setAlignmentX(0);condense.setMaximumSize(new Dimension(Integer.MAX_VALUE,34));condense.setToolTipText("Fuse, bypass, distill and factor layers with validation");condense.addActionListener(e->condenseGraph());palette.add(condense);
        palette.add(Box.createVerticalStrut(12));palette.add(heading("STRUCTURAL LEARNING"));
        JButton rewardInstall=button("Wire global reward");rewardInstall.setAlignmentX(0);rewardInstall.setMaximumSize(new Dimension(Integer.MAX_VALUE,34));
        rewardInstall.setToolTipText("Add a microphone-fed reward mixer to every neural layer; retain existing reward sources.");
        rewardInstall.addActionListener(e->installGlobalReward());palette.add(rewardInstall);
        evolutionToggle=new JCheckBox("Self-improvement",false);evolutionToggle.setOpaque(false);evolutionToggle.setForeground(MUTED);evolutionToggle.setAlignmentX(0);
        evolutionToggle.setToolTipText("Run live architectural experiments; compare interaction and survival reward over at least 96 ticks.");
        evolutionToggle.addActionListener(e->{if(evolutionToggle.isSelected()){if(!installGlobalReward()){evolutionToggle.setSelected(false);return;}autoCondenseEnabled=false;autoCondenseToggle.setSelected(false);evolutionAttempt=-1;}else if(evolutionTrial!=null)cancelEvolution();});palette.add(evolutionToggle);
        JButton journalButton=button("Evolution journal");journalButton.setAlignmentX(0);journalButton.setMaximumSize(new Dimension(Integer.MAX_VALUE,34));journalButton.addActionListener(e->{JTextArea report=new JTextArea(evolutionPolicy.report(),18,55);report.setEditable(false);JOptionPane.showMessageDialog(this,new JScrollPane(report),"Evolution journal",JOptionPane.PLAIN_MESSAGE);});palette.add(journalButton);
        JButton controllerButton=button("Add self-improvement circuit");controllerButton.setAlignmentX(0);controllerButton.setMaximumSize(new Dimension(Integer.MAX_VALUE,34));controllerButton.setToolTipText("Wire Self Sense → Dense → Mutation Vote; its output biases the next experiment.");controllerButton.addActionListener(e->addEvolutionCircuit());palette.add(controllerButton);
        globalRewardStatus.setForeground(MUTED);globalRewardStatus.setAlignmentX(0);palette.add(globalRewardStatus);
        autoCondenseToggle=new JCheckBox("Auto-condense while running",false);autoCondenseToggle.setOpaque(false);autoCondenseToggle.setForeground(MUTED);autoCondenseToggle.setAlignmentX(0);
        autoCondenseToggle.setToolTipText("Replay a recorded block and accept only a measured speedup. Each rewrite is undoable. Never deletes unused branches automatically.");
        autoCondenseToggle.addActionListener(e->{autoCondenseEnabled=autoCondenseToggle.isSelected();if(autoCondenseEnabled&&evolutionToggle.isSelected()){autoCondenseEnabled=false;autoCondenseToggle.setSelected(false);notifyAction("Self-improvement already manages condensation");return;}autoLastCheck=System.nanoTime();autoCondenseStatus.setText(autoCondenseEnabled?"Watching tick budget":"Automatic compression off");});palette.add(autoCondenseToggle);
        tickBudget=prefs.getDouble("condense.budget.ms",50);if(!Double.isFinite(tickBudget)||tickBudget<1||tickBudget>5000)tickBudget=50;
        JSpinner budget=new JSpinner(new SpinnerNumberModel(tickBudget,1.0,5000.0,5.0));budget.setAlignmentX(0);budget.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));budget.setToolTipText("Target tick duration in milliseconds. Over budget, compression checks occur more often.");budget.addChangeListener(e->{tickBudget=((Number)budget.getValue()).doubleValue();prefs.putDouble("condense.budget.ms",tickBudget);});palette.add(new JLabel("Target tick (ms)"));palette.add(budget);
        autoCondenseStatus.setForeground(MUTED);autoCondenseStatus.setAlignmentX(0);palette.add(autoCondenseStatus);
        JCheckBox adapt=new JCheckBox("Adaptive learning",engine.adaptiveLearning);adapt.setOpaque(false);adapt.setForeground(MUTED);adapt.setAlignmentX(0);
        adapt.setToolTipText("Spend fewer trials on persistently unsuccessful learning. All nodes still compute every tick, and periodic probes can restore normal cadence.");
        adapt.addActionListener(ev->{engine.adaptiveLearning=adapt.isSelected();prefs.putBoolean("learning.adaptive.v2",engine.adaptiveLearning);});palette.add(adapt);palette.add(Box.createVerticalStrut(12));palette.add(heading("LEARNING TEMPO"));viewSpinner(palette,"Learning speed (×)",engine.learningSpeed,Double.MIN_VALUE,1,"5× turns a five-tick cadence into every tick. 1× uses each node’s original cadence.",v->{engine.learningSpeed=v;prefs.putDouble("learning.speed",v);});JButton wake=button("Learn every tick");wake.setAlignmentX(0);wake.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));wake.addActionListener(e->{for(int i=0;i<nodes.size();i++){Engine.Node n=nodes.get(i);if(Engine.trainable(n.kind())&&n.learning().enabled())nodes.set(i,n.learn(n.learning().config(true,n.learning().rate(),1)));}publish();refreshInspector();recoveryArmed=true;notifyAction("All enabled learners now have a one-tick cadence");});palette.add(wake);
        palette.add(Box.createVerticalGlue());
        libraryTabs=new JTabbedPane();libraryTabs.addTab("Nodes",sideScroll(nodeLibrary()));libraryTabs.addTab("Grow",sideScroll(palette));libraryTabs.addTab("View",sideScroll(viewPanel));libraryTabs.setPreferredSize(new Dimension(205,500));libraryTabs.setMinimumSize(new Dimension(0,0));
        inspector.setLayout(new BoxLayout(inspector,BoxLayout.Y_AXIS));inspector.setBackground(BG);inspector.setBorder(new EmptyBorder(14,12,14,12));
        JScrollPane inspection=new JScrollPane(inspector);inspection.setPreferredSize(new Dimension(260,300));inspection.setBorder(null);inspection.getVerticalScrollBar().setUnitIncrement(20);inspection.setMinimumSize(new Dimension(0,0));
        instruments.setBackground(PANEL);instruments.addTab("Selected output",current);instruments.addTab("Stream clocks",streamMonitor);instruments.addTab("Performance",new PerformancePanel(engine));
        JSplitPane right=split(JSplitPane.VERTICAL_SPLIT,inspection,instruments,.48);right.setPreferredSize(new Dimension(290,600));
        JSplitPane center=split(JSplitPane.HORIZONTAL_SPLIT,canvas,right,.76);
        JSplitPane body=split(JSplitPane.HORIZONTAL_SPLIT,libraryTabs,center,.0);body.setDividerLocation(205);bodySplit=body;centerSplit=center;
        add(body,BorderLayout.CENTER);
        JPanel foot=new JPanel(new BorderLayout());foot.setBackground(PANEL);foot.setBorder(new EmptyBorder(7,12,7,12));JPanel readout=new JPanel(new GridLayout(2,1,0,3));readout.setOpaque(false);notice.setForeground(GOLD);readout.add(status);readout.add(notice);foot.add(readout,BorderLayout.WEST);recoveryStatus.setForeground(MUTED);recoveryStatus.setToolTipText(recovery.layout.toString());foot.add(recoveryStatus,BorderLayout.CENTER);foot.add(backend,BorderLayout.EAST);add(foot,BorderLayout.SOUTH);
        Engine.Node a=make("Microphone",45,120);nodes.add(a);selected=a.id();publish();historyReady=true;refreshInspector();
        installShortcuts();timer=new javax.swing.Timer(40,e->{run.setEnabled(!engine.running);pause.setEnabled(engine.running);streamMonitor.update(engine);canvas.repaint();if(current.isShowing())current.repaint();for(Scope p:pinned.values())if(p.isShowing())p.repaint();Engine.Frame f=engine.frame;recordCondensationSample(f);updateEvolution(f);automaticCondensation(f);String err=f.errors().get("runtime");status.setForeground(engine.running&&f.millis()>engine.interval?GOLD:engine.running?MINT:MUTED);status.setText(String.format(Locale.ROOT,"%s   •   %d nodes   •   tick %d   •   %.1f / %d ms%s",engine.running?"LIVE":"PAUSED",nodes.size(),f.ticks(),f.millis(),engine.interval,err==null?"   •   "+engine.audio.status:"   •   "+err));Engine.Worker w=engine.worker;backend.setText(w!=null&&w.alive()?"Python: "+w.executable.getParent().getParent().getFileName():"Virtualenv starts on demand");backend.setToolTipText(w!=null&&w.alive()?w.executable.toString():"Uses an existing forbanTearny virtual environment");if(selected!=null){float[] v=f.values().get(selected);String s=f.errors().get(selected);String warning=f.warnings().get(selected);SampleStream.Stamp stamp=engine.publishedStamps.get(selected);detail.setText(s!=null?"Error: "+s:warning!=null?warning:v!=null?Arrays.toString(f.shapes().get(selected))+(stamp==null?" · tensor":" · "+stamp.sampleRate()+" Hz"):"No output yet");detail.setToolTipText(detail.getText());detail.setForeground(s!=null?RED:warning!=null?GOLD:MUTED);Engine.Node n=find(selected);if(n!=null&&n.kind().equals("Keflex"))updateMaterialLabel(n);if(n!=null&&Engine.trainable(n.kind()))updateLearningLabel(n);if(n!=null&&n.kind().equals("Repeat"))repeatProgress.setText(engine.repeatStatus.getOrDefault(n.id(),"Waiting to record"));if(n!=null&&n.kind().equals("Mixer")){String outputStatus=engine.mixerOutputs.status(n.file());mixerOutputStatus.setText(outputStatus);mixerOutputStatus.setToolTipText(outputStatus);}}});timer.start();
    }
    static JPanel sidebarPanel(){JPanel p=new JPanel();p.setBackground(PANEL);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));p.setBorder(new EmptyBorder(12,10,10,10));return p;}
    static JScrollPane sideScroll(JPanel panel){JScrollPane s=new JScrollPane(panel,JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);s.setBorder(null);s.getVerticalScrollBar().setUnitIncrement(24);s.getViewport().setBackground(PANEL);return s;}
    static JButton menuButton(String title,JButton... actions){JButton b=button(title);b.addActionListener(e->{JPopupMenu menu=new JPopupMenu();for(JButton action:actions){JMenuItem item=new JMenuItem(action.getText());item.setEnabled(action.isEnabled());item.setToolTipText(action.getToolTipText());item.addActionListener(x->action.doClick());menu.add(item);}menu.show(b,0,b.getHeight());});return b;}
    static final String[][] NODE_GROUPS={{"SOURCES","Microphone","Webcam","WAV","Sine","File","Body Sensors"},{"NEURAL","Dense","Conv1D","Conv2D","Keflex"},{"SIGNAL","Concatenate","Gain","Delay","Repeat","Mixer","Audio Fit","RMS"},{"OUTPUT","Observe","Muscle Output","Function Input"},{"SELF-IMPROVEMENT","Self Sense","Mutation Vote"}};
    JPanel nodeLibrary(){
        JPanel panel=sidebarPanel();panel.add(heading("ADD A NODE"));JTextField query=new JTextField();query.setToolTipText("Filter the node library");query.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));query.setAlignmentX(0);panel.add(query);panel.add(Box.createVerticalStrut(8));
        JPanel results=sidebarPanel();results.setBorder(null);results.setAlignmentX(0);panel.add(results);
        Runnable refresh=()->{results.removeAll();String q=query.getText().strip().toLowerCase(Locale.ROOT);for(String[] group:NODE_GROUPS){boolean shown=false;for(int i=1;i<group.length;i++){String kind=group[i];if(!displayKind(kind).toLowerCase(Locale.ROOT).contains(q)&&!kind.toLowerCase(Locale.ROOT).contains(q))continue;if(!shown){results.add(heading(group[0]));results.add(Box.createVerticalStrut(4));shown=true;}JButton b=button("+  "+displayKind(kind));b.setForeground(color(kind));b.setHorizontalAlignment(SwingConstants.LEFT);b.setAlignmentX(0);b.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));b.addActionListener(e->addNode(kind));results.add(b);results.add(Box.createVerticalStrut(4));}if(shown)results.add(Box.createVerticalStrut(8));}results.revalidate();results.repaint();};
        query.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){public void insertUpdate(javax.swing.event.DocumentEvent e){refresh.run();}public void removeUpdate(javax.swing.event.DocumentEvent e){refresh.run();}public void changedUpdate(javax.swing.event.DocumentEvent e){refresh.run();}});refresh.run();panel.add(Box.createVerticalGlue());return panel;
    }
    void shortcut(String key,String name,Runnable action){getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key),name);getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}});}
    void installShortcuts(){shortcut("ctrl S","save",this::save);shortcut("ctrl O","open",()->open(blockInterval));shortcut("ctrl F","find",this::findNodeDialog);shortcut("ctrl Z","undoGraph",this::undoGraph);shortcut("ctrl Y","redoGraph",this::redoGraph);shortcut("ctrl shift Z","redoGraphAlt",this::redoGraph);shortcut("F2","fit",()->canvas.fit(nodes));shortcut("F3","focus",this::toggleCanvasOnly);shortcut("F5","reflow",this::reflowGraph);shortcut("shift F5","undoReflow",this::undoReflow);shortcut("F4","runPause",()->{if(engine.running)pause.doClick();else run.doClick();});}
    void toggleCanvasOnly(){if(bodySplit==null)return;canvasOnly=!canvasOnly;if(canvasOnly){leftDivider=bodySplit.getDividerLocation();rightDivider=centerSplit.getDividerLocation();libraryTabs.setVisible(false);centerSplit.getRightComponent().setVisible(false);bodySplit.setDividerSize(0);centerSplit.setDividerSize(0);bodySplit.setDividerLocation(0);centerSplit.setDividerLocation(1.0);}else{libraryTabs.setVisible(true);centerSplit.getRightComponent().setVisible(true);bodySplit.setDividerSize(6);centerSplit.setDividerSize(6);bodySplit.setDividerLocation(Math.max(120,leftDivider));if(rightDivider>0)centerSplit.setDividerLocation(rightDivider);else centerSplit.setDividerLocation(.76);}focusButton.setText(canvasOnly?"Show panels":"Canvas only");revalidate();repaint();canvas.requestFocusInWindow();}
    void focusNode(Engine.Node n){choose(n.id());canvas.fit(List.of(n));}
    void findNodeDialog(){
        if(nodes.isEmpty())return;JTextField query=new JTextField();DefaultListModel<Engine.Node> model=new DefaultListModel<>();JList<Engine.Node> list=new JList<>(model);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object value,int index,boolean sel,boolean focus){super.getListCellRendererComponent(l,value,index,sel,focus);Engine.Node n=(Engine.Node)value;setText("#"+(nodes.indexOf(n)+1)+"  "+displayKind(n.kind())+"   "+n.x()+", "+n.y());if(!sel)setForeground(color(n.kind()));return this;}});
        Runnable refresh=()->{model.clear();String q=query.getText().strip().toLowerCase(Locale.ROOT);for(int i=0;i<nodes.size();i++){Engine.Node n=nodes.get(i);if(("#"+(i+1)+" "+displayKind(n.kind())+" "+n.id()).toLowerCase(Locale.ROOT).contains(q))model.addElement(n);}if(!model.isEmpty())list.setSelectedIndex(0);};
        query.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){public void insertUpdate(javax.swing.event.DocumentEvent e){refresh.run();}public void removeUpdate(javax.swing.event.DocumentEvent e){refresh.run();}public void changedUpdate(javax.swing.event.DocumentEvent e){refresh.run();}});refresh.run();JPanel p=new JPanel(new BorderLayout(5,5));p.add(query,BorderLayout.NORTH);p.add(new JScrollPane(list),BorderLayout.CENTER);p.setPreferredSize(new Dimension(360,300));if(JOptionPane.showConfirmDialog(this,p,"Find node",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION&&list.getSelectedValue()!=null)focusNode(list.getSelectedValue());
    }
    void notifyAction(String message){notice.setText(message);notice.setToolTipText(message);}
    static double validViewSetting(double value,double fallback,boolean zeroAllowed){return Double.isFinite(value)&&(zeroAllowed?value>=0:value>0)?value:fallback;}
    void viewSpinner(JPanel panel,String label,double value,double min,double step,String help,java.util.function.DoubleConsumer update){JLabel title=new JLabel(label);title.setAlignmentX(0);title.setForeground(MUTED);title.setToolTipText(help);panel.add(title);JSpinner spinner=new JSpinner(new SpinnerNumberModel(Double.valueOf(value),Double.valueOf(min),null,Double.valueOf(step)));JSpinner.NumberEditor editor=new JSpinner.NumberEditor(spinner,"0.##########");spinner.setEditor(editor);spinner.setToolTipText(help);editor.getTextField().setToolTipText(help);spinner.setAlignmentX(0);spinner.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));spinner.addChangeListener(e->{double v=((Number)spinner.getValue()).doubleValue();if(Double.isFinite(v)&&v>=min)update.accept(v);});panel.add(spinner);panel.add(Box.createVerticalStrut(5));}
    static boolean monitorVisible(Engine.Node node,double zoom,double pixels){return pixels==0||Math.min(node.width(),node.height())*zoom>=pixels;}
    static boolean detailedNode(Engine.Node node,double zoom){return zoom>=.55&&Math.min(node.width(),node.height())*zoom>=45;}
    static JSplitPane split(int direction,Component a,Component b,double weight){JSplitPane p=new JSplitPane(direction,a,b);p.setBorder(null);p.setContinuousLayout(true);p.setResizeWeight(weight);p.setDividerSize(6);p.setBackground(BG);return p;}
    static JButton button(String name){JButton b=new JButton(name);b.setBackground(PANEL);b.setForeground(INK);b.setFocusPainted(false);b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EDGE),new EmptyBorder(6,9,6,9)));return b;}
    static JLabel heading(String s){JLabel l=new JLabel(s);l.setForeground(MUTED);l.setFont(new Font("Dialog",Font.BOLD,11));l.setAlignmentX(0);return l;}
    static Color color(String k){return switch(k){case "Body Sensors","Sine","Microphone","Webcam","WAV","Function Input","File"->TEAL;case "Muscle Output","Mutation Vote"->GOLD;case "Self Sense"->MINT;case "Keflex"->GOLD;case "Delay","Repeat"->new Color(0xf0a6db);case "Observe"->TEAL;default->VIOLET;};}
    static String displayKind(String k){return k.equals("WAV")?"Audio File":k.equals("Audio Fit")?"Sonify":k;}
    static final String SONIFY_DESCRIPTION="Convert arbitrary numerical output into playable mono audio. Average channels if needed, then interpolate the values to fill one audio block at 48 kHz. Changes the sample count, not the upstream tensor.";
    static boolean source(String k){return Set.of("Body Sensors","Sine","Microphone","Webcam","Function Input","File","Self Sense").contains(k);}
    static boolean keras(String k){return Set.of("Dense","Conv1D","Conv2D","GRU").contains(k);}
    Engine.Node make(String k,int x,int y){int units=switch(k){case "Microphone","Webcam"->4800;case "Sine","WAV","File"->512;case "Gain"->100;case "Conv2D"->3;case "Self Sense"->GraphEvolution.SENSE_SIZE;case "Mutation Vote"->GraphEvolution.Mutation.values().length;default->32;};return new Engine.Node(UUID.randomUUID().toString(),k,x,y,units,k.equals("GRU")?"tanh":"linear",k.equals("Conv2D")?new SurfaceArt.Config(64,64,SurfaceArt.Mode.RGB,SurfaceArt.Range.AUTO,SurfaceArt.Palette.SPECTRUM,0,1,0,1,false).encode():"",false,null);}
    Engine.Node find(String id){for(Engine.Node n:nodes)if(Objects.equals(id,n.id()))return n;return null;}
    void replace(Engine.Node n){for(var c:lockedCables)if(c.dest().equals(n.id())&&!ConnectionEdits.cables(n).contains(c)){notifyAction("Connection locked · unlock it before changing this port");return;}for(int i=0;i<nodes.size();i++)if(nodes.get(i).id().equals(n.id())){nodes.set(i,n);break;}publish();}
    void publish(){if(!historyMuted&&GraphReward.installed(engine.graph)&&nodes.stream().anyMatch(n->Engine.trainable(n.kind()))){try{var normalized=GraphReward.install(List.copyOf(nodes),new Random());nodes.clear();nodes.addAll(normalized);}catch(Exception ex){nodes.clear();nodes.addAll(engine.graph);notifyAction(ex.getMessage());return;}}if(!recordEdit())return;selectedNodes.retainAll(nodes.stream().map(Engine.Node::id).toList());if(selected!=null&&!selectedNodes.contains(selected)){selectedNodes.clear();if(find(selected)!=null)selectedNodes.add(selected);else selected=null;}else if(selected==null&&!selectedNodes.isEmpty())selected=lastSelectedNode();previewRenderer.retain(nodes.stream().map(Engine.Node::id).collect(java.util.stream.Collectors.toSet()));if(!lockedCables.isEmpty()||selectedCable!=null){var edges=ConnectionEdits.cables(nodes);lockedCables.retainAll(edges);if(!edges.contains(selectedCable))selectedCable=null;}engine.graph=List.copyOf(nodes);publishedLocks=Set.copyOf(lockedCables);signalAura.retain(new HashSet<>(nodes.stream().map(Engine.Node::id).toList()));if(repairReport!=null&&!repairReport.nodes().equals(engine.graph))repairReport=null;canvas.repaint();}
    void bodyGraph(){
        if(!nodes.isEmpty()&&JOptionPane.showConfirmDialog(this,"Replace the current patch with a Genefall body graph? Save first if needed.","Body graph",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        engine.pause();nodes.clear();for(Scope s:pinned.values())instruments.remove(s);pinned.clear();
        for(int i=0;i<2;i++){Engine.Node a=make("Body Sensors",50,70+i*200),b=make(i==0?"Dense":"Conv1D",300,70+i*200).wire(a.id());b=b.config(16,"tanh","",false).learn(b.learning().config(false,.01,5));Engine.Node c=make("Muscle Output",550,70+i*200).wire(b.id());nodes.add(a);nodes.add(b);nodes.add(c);selected=b.id();}
        blockInterval.setValue(50);publish();refreshInspector();canvas.fit(nodes);recoveryArmed=true;notifyAction("Run graph, then connect Genefall. "+engine.bodyStatus);
    }
    void addNode(String k){addNodeAt(k,canvas.world(new Point(canvas.getWidth()/2,canvas.getHeight()/2)));}
    void addNodeAt(String k,Point2D p){if(nodes.size()>=500){JOptionPane.showMessageDialog(this,"Graph has reached the 500-node limit.");return;}String audioPath=k.equals("WAV")?chooseAudioFile(this,""):null;if(k.equals("WAV")&&audioPath==null)return;Engine.Node n=make(k,0,0);n=n.move((int)p.getX()-n.width()/2,(int)p.getY()-n.height()/2);if(!GraphGrowth.free(n.x(),n.y(),nodes,n.width(),n.height())){Engine.Node anchor=find(selected);if(anchor==null&&!nodes.isEmpty())anchor=nodes.get(nodes.size()-1);if(anchor!=null)n=GraphGrowth.place(n,anchor,nodes,new Random());}if(k.equals("WAV"))n=n.config(n.units(),"linear",audioPath,false);if(k.equals("Delay"))n=DelayMemory.randomize(n,new Random());if(k.equals("Repeat"))n=RepeatMemory.configure(n,RepeatMemory.random(new Random()));nodes.add(n);selected=n.id();selectedCable=null;publish();refreshInspector();recoveryArmed=true;double sx=canvas.ox+(n.x()+n.width()/2.0)*canvas.zoom,sy=canvas.oy+(n.y()+n.height()/2.0)*canvas.zoom;if(sx<0||sy<0||sx>canvas.getWidth()||sy>canvas.getHeight())canvas.fit(List.of(n));notifyAction("Added "+displayKind(k));}
    int prefInt(String key,int fallback,int low,int high){return Math.max(low,Math.min(high,prefs.getInt(key,fallback)));}
    record InputChoice(String kind,String path){
        public String toString(){return displayKind(kind)+(kind.equals("Microphone")?" · "+Microphones.nodeLabel(path):kind.equals("Webcam")?" · "+Webcam.Config.parse(path).label():path.isBlank()?"":" · "+new File(path).getName());}
    }
    static String chooseAudioFile(Component parent,String initial){
        JFileChooser fc=new JFileChooser();
        fc.setDialogTitle("Choose local audio file");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Audio (WAV, MP3, FLAC, OGG, AIFF, M4A, AAC, OPUS)","wav","mp3","flac","ogg","oga","aiff","aif","m4a","aac","opus"));
        if(initial!=null&&!initial.isBlank())fc.setSelectedFile(new File(initial));
        if(fc.showOpenDialog(parent)!=JFileChooser.APPROVE_OPTION)return null;
        File file=fc.getSelectedFile();
        if(!file.isFile()){JOptionPane.showMessageDialog(parent,"Choose an existing local audio file.");return null;}
        return file.getAbsolutePath();
    }
    static final Set<String> RANDOM_INPUT_KINDS=Set.of("Microphone","WAV");
    DefaultListModel<InputChoice> rememberedInputs(){
        DefaultListModel<InputChoice> list=new DefaultListModel<>();
        int count=prefInt("inputs.count",0,0,480);
        for(int i=0;i<count;i++){String kind=prefs.get("inputs."+i+".kind","Sine");if(RANDOM_INPUT_KINDS.contains(kind))list.addElement(new InputChoice(kind,prefs.get("inputs."+i+".path","")));}
        if(list.isEmpty())list.addElement(new InputChoice("Microphone",""));
        return list;
    }
    void rememberInputs(List<InputChoice> choices){
        prefs.putInt("inputs.count",choices.size());
        for(int i=0;i<choices.size();i++){prefs.put("inputs."+i+".kind",choices.get(i).kind());prefs.put("inputs."+i+".path",choices.get(i).path());}
    }
    static JComboBox<Microphones.Device> micSelector(String id){
        ArrayList<Microphones.Device> devices=new ArrayList<>(Microphones.devices());
        if(devices.stream().noneMatch(d->d.id().equals(id)))devices.add(new Microphones.Device(id,Microphones.label(id)+" (unavailable)",null));
        JComboBox<Microphones.Device> combo=new JComboBox<>(devices.toArray(Microphones.Device[]::new));
        for(int i=0;i<devices.size();i++)if(devices.get(i).id().equals(id)){combo.setSelectedIndex(i);break;}
        return combo;
    }
    final JLabel mixerOutputStatus=new JLabel(),repeatProgress=new JLabel();
    static JComboBox<OutputDevices.Device> outputSelector(String id){
        DefaultComboBoxModel<OutputDevices.Device> model=new DefaultComboBoxModel<>();for(var d:OutputDevices.devices())model.addElement(d);
        OutputDevices.Device chosen=null;for(int i=0;i<model.getSize();i++)if(model.getElementAt(i).id().equals(id))chosen=model.getElementAt(i);
        if(chosen==null){chosen=new OutputDevices.Device(id,"Unavailable · "+OutputDevices.label(id),null);model.addElement(chosen);}
        JComboBox<OutputDevices.Device> combo=new JComboBox<>(model);combo.setSelectedItem(chosen);return combo;
    }
    static JComboBox<Microphones.Device> nodeMicSelector(String id,String appDefault){
        ArrayList<Microphones.Device> devices=new ArrayList<>();
        devices.add(new Microphones.Device("",Microphones.nodeLabel("",appDefault),null));
        devices.add(new Microphones.Device(Microphones.SYSTEM_OVERRIDE,"System default (override)",null));
        for(Microphones.Device d:Microphones.devices())if(!d.id().isBlank())devices.add(d);
        if(devices.stream().noneMatch(d->d.id().equals(id)))devices.add(new Microphones.Device(id,Microphones.nodeLabel(id)+" (unavailable)",null));
        JComboBox<Microphones.Device> combo=new JComboBox<>(devices.toArray(Microphones.Device[]::new));
        for(int i=0;i<devices.size();i++)if(devices.get(i).id().equals(id)){combo.setSelectedIndex(i);break;}
        return combo;
    }
    boolean defaultMicrophoneSettings(Component parent){
        JComboBox<Microphones.Device> combo=micSelector(engine.defaultMicrophone);
        JPanel panel=new JPanel(new BorderLayout(5,8));panel.add(new JLabel("Used by every microphone set to Ganglion default"),BorderLayout.NORTH);panel.add(combo,BorderLayout.CENTER);
        if(JOptionPane.showConfirmDialog(parent,panel,"Default microphone",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return false;
        Microphones.Device device=(Microphones.Device)combo.getSelectedItem();if(device==null)return false;
        engine.defaultMicrophone=device.id();prefs.put("microphone.default",device.id());refreshInspector();return true;
    }
    static String chooseMicrophone(Component parent,String id,String appDefault){
        JComboBox<Microphones.Device> selector=nodeMicSelector(id,appDefault);
        if(JOptionPane.showConfirmDialog(parent,selector,"Select microphone",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return null;
        return ((Microphones.Device)selector.getSelectedItem()).id();
    }
    static Webcam.Config chooseWebcam(Component parent,Webcam.Config initial){
        JSpinner index=new JSpinner(new SpinnerNumberModel(initial.index(),0,63,1));
        JComboBox<String> channel=new JComboBox<>(Webcam.CHANNELS.toArray(String[]::new));channel.setSelectedItem(initial.channel());
        JComboBox<String> scan=new JComboBox<>(Webcam.SCANS.toArray(String[]::new));scan.setSelectedItem(initial.scan());
        JPanel panel=new JPanel(new GridLayout(0,2,6,6));panel.add(new JLabel("Camera index (0 = first)"));panel.add(index);panel.add(new JLabel("Color stream"));panel.add(channel);panel.add(new JLabel("Scan pattern"));panel.add(scan);
        if(JOptionPane.showConfirmDialog(parent,panel,"Webcam audio source",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return null;
        return new Webcam.Config((Integer)index.getValue(),(String)channel.getSelectedItem(),(String)scan.getSelectedItem());
    }
    JPanel inputEditor(DefaultListModel<InputChoice> list){
        JPanel panel=new JPanel(new BorderLayout(4,4));JList<InputChoice> items=new JList<>(list);items.setVisibleRowCount(5);
        panel.add(new JScrollPane(items),BorderLayout.CENTER);
        JPanel controls=new JPanel(new GridLayout(0,2,4,4));
        JButton add=button("Add microphone"),audioFile=button("Add audio file…"),duplicate=button("Duplicate"),remove=button("Remove"),device=button("Change source…");
        controls.add(add);controls.add(audioFile);controls.add(duplicate);controls.add(remove);controls.add(device);
        audioFile.addActionListener(ev->{if(list.size()>=480)return;String path=chooseAudioFile(this,"");if(path!=null){list.addElement(new InputChoice("WAV",path));items.setSelectedIndex(list.size()-1);}});
        device.addActionListener(ev->{int i=items.getSelectedIndex();if(i>=0){InputChoice choice=list.get(i);String id=choice.kind().equals("WAV")?chooseAudioFile(this,choice.path()):chooseMicrophone(this,choice.path(),engine.defaultMicrophone);if(id!=null)list.set(i,new InputChoice(choice.kind(),id));}});
        panel.add(controls,BorderLayout.SOUTH);
        add.addActionListener(ev->{if(list.size()>=480)return;String id=chooseMicrophone(this,"",engine.defaultMicrophone);if(id!=null){list.addElement(new InputChoice("Microphone",id));items.setSelectedIndex(list.size()-1);}});
        duplicate.addActionListener(ev->{InputChoice choice=items.getSelectedValue();if(choice!=null&&list.size()<480){list.addElement(choice);items.setSelectedIndex(list.size()-1);}});
        remove.addActionListener(ev->{int[] selected=items.getSelectedIndices();for(int i=selected.length-1;i>=0;i--)list.remove(selected[i]);});
        return panel;
    }
    List<Engine.Node> inputNodes(List<InputChoice> choices,RandomGraph random)throws IOException{
        ArrayList<Engine.Node> inputs=new ArrayList<>();
        for(InputChoice choice:choices){
            String kind=choice.kind(),path=choice.path();
            if(!RANDOM_INPUT_KINDS.contains(kind))throw new IOException("Unsupported Random Graph input: "+kind);
            if(kind.equals("WAV")&&(path.isBlank()||!Files.isRegularFile(Path.of(path))))throw new IOException("Choose an existing audio file: "+path);
            int units=4800;
            inputs.add(random.node(kind,units,"linear").config(units,"linear",path,false));
        }
        return inputs;
    }
    void randomGraph(){
        JSpinner count=new JSpinner(new SpinnerNumberModel(prefInt("random.count",6,1,24),1,24,1)),branch=new JSpinner(new SpinnerNumberModel(prefInt("random.branch",40,0,100),0,100,5)),function=new JSpinner(new SpinnerNumberModel(prefInt("random.slotFill",100,0,100),0,100,5));
        DefaultListModel<InputChoice> inputs=rememberedInputs();
        JCheckBox learning=new JCheckBox("Include learning",prefs.getBoolean("random.learning",true)),replaceGraph=new JCheckBox("Replace existing patch (discards its session state)",prefs.getBoolean("random.replace",false)),recurrent=new JCheckBox("Recurrent feedback loop",prefs.getBoolean("random.recurrent",true));

        JPanel box=new JPanel();box.setLayout(new BoxLayout(box,BoxLayout.Y_AXIS));
        box.add(new JLabel("Input sources · duplicates allowed"));box.add(inputEditor(inputs));
        box.add(new JLabel("Number of processing nodes"));box.add(count);box.add(new JLabel("Branch chance (%)"));box.add(branch);
        box.add(new JLabel("Function slot fill (%)"));box.add(function);box.add(learning);box.add(recurrent);box.add(replaceGraph);
        if(JOptionPane.showConfirmDialog(this,box,"Random Graph",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        if(replaceGraph.isSelected()&&!nodes.isEmpty()&&JOptionPane.showConfirmDialog(this,"Replace the existing graph? Save it first if you need it. Session weights and state will be lost.","Replace graph",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        RandomGraph.Options options=new RandomGraph.Options((Integer)count.getValue(),(Integer)branch.getValue(),(Integer)function.getValue(),learning.isSelected(),"Microphone",recurrent.isSelected());
        List<InputChoice> choices=Collections.list(inputs.elements());if(choices.isEmpty()){JOptionPane.showMessageDialog(this,"Add at least one input.");return;}rememberInputs(choices);
        boolean replace=replaceGraph.isSelected();
        if(engine.audio.recording!=null&&replace){JOptionPane.showMessageDialog(this,"Stop recording before replacing the graph.");return;}
        prefs.putInt("random.count",options.processors());prefs.putInt("random.branch",options.branchPercent());prefs.putInt("random.slotFill",options.functionPercent());prefs.putBoolean("random.learning",options.learning());prefs.putBoolean("random.replace",replace);prefs.putBoolean("random.recurrent",recurrent.isSelected());
        List<Engine.Node> previous=List.copyOf(nodes);
        randomGraphButton.setEnabled(false);randomGraphButton.setText("Generating…");
        engine.clock.execute(()->{
            try{
                RandomGraph generator=new RandomGraph(new Random()::nextDouble);
                RandomGraph.Patch patch=generator.generate(options,inputNodes(choices,generator));
                SwingUtilities.invokeLater(()->{
                    try{
                        if(replace&&!List.copyOf(nodes).equals(previous)){JOptionPane.showMessageDialog(this,"Graph changed while generating. Nothing replaced; generate again.");return;}
                        if(replace&&engine.audio.recording!=null){JOptionPane.showMessageDialog(this,"Recording started while generating. Nothing replaced.");return;}
                        applyRandomGraph(patch,replace);randomGraphButton.setToolTipText("Last graph: system randomness");
                    }catch(Exception ex){error(ex);}finally{randomGraphButton.setText("✦ Random Graph…");randomGraphButton.setEnabled(true);}
                });
            }catch(Exception ex){
                SwingUtilities.invokeLater(()->{randomGraphButton.setText("✦ Random Graph…");randomGraphButton.setEnabled(true);error(ex);});
            }
        });
    }
    void applyRandomGraph(RandomGraph.Patch patch,boolean replace)throws IOException{
        if((replace?0:nodes.size())+patch.nodes().size()>500)throw new IOException("Graph would exceed 500 nodes; use a smaller patch");
        if(replace){
            engine.pause();nodes.clear();
            for(Scope s:pinned.values())instruments.remove(s);pinned.clear();
        }
        int offset=nodes.isEmpty()?0:nodes.stream().mapToInt(Engine.Node::x).max().orElse(0)+230;
        ArrayList<Engine.Node> added=new ArrayList<>();
        for(Engine.Node n:patch.nodes())added.add(n.move(n.x()+offset,n.y()));
        nodes.addAll(added);selected=patch.output();publish();refreshInspector();canvas.fit(added);
    }
    String lastSelectedNode(){String last=null;for(String id:selectedNodes)last=id;return last;}
    void choose(String id){if(Objects.equals(selected,id)&&selectedCable==null&&selectedNodes.size()==(id==null?0:1))return;selectOnly(id);refreshInspector();canvas.repaint();}
    void chooseNodes(Collection<String> ids){selectedNodes.clear();selectedNodes.addAll(ids);selected=lastSelectedNode();selectedCable=null;refreshInspector();canvas.repaint();}
    void toggleNode(String id){var next=new LinkedHashSet<>(selectedNodes);if(!next.remove(id))next.add(id);chooseNodes(next);}
    void selectOnly(String id){selectedNodes.clear();if(id!=null)selectedNodes.add(id);selected=id;selectedCable=null;}
    void chooseCable(ConnectionEdits.Cable c){selectedNodes.clear();selectedCable=c;selected=null;refreshInspector();canvas.repaint();}
    void toggleCableLock(){if(selectedCable==null)return;if(!lockedCables.remove(selectedCable))lockedCables.add(selectedCable);publish();recoveryArmed=true;refreshInspector();canvas.repaint();}
    void deleteCable(){var c=selectedCable;if(c==null)return;if(lockedCables.contains(c)){notifyAction("Unlock the selected connection before deleting it");return;}Engine.Node n=find(c.dest());if(n==null)return;lockedCables=ConnectionEdits.afterDelete(lockedCables,c);selectedCable=null;replace(ConnectionEdits.remove(n,c));recoveryArmed=true;refreshInspector();}
    String cableLabel(ConnectionEdits.Cable c){Engine.Node a=find(c.source()),b=find(c.dest());return (a==null?c.source():displayKind(a.kind()))+" → "+(b==null?c.dest():displayKind(b.kind()))+" · "+c.port()+(c.occurrence()>0?" #"+(c.occurrence()+1):"");}
    void changeCableRole(ConnectionEdits.Cable c,GraphFixer.Port port){if(lockedCables.contains(c)){notifyAction("Unlock the connection before changing its role");return;}var changed=GraphConnectivity.changeRole(nodes,c,port);if(changed==null||!ConnectionEdits.cables(changed).containsAll(lockedCables.stream().filter(a->a.dest().equals(c.dest())).toList())){notifyAction("That port is occupied, incompatible or locked");refreshInspector();return;}previousWiring=List.copyOf(nodes);previousLocks=Set.copyOf(lockedCables);selectedCable=null;replace(changed);for(var next:ConnectionEdits.cables(changed))if(next.source().equals(c.source())&&next.port()==port){chooseCable(next);break;}recoveryArmed=true;}
    void cableInspector(){var c=selectedCable;inspector.add(heading("CONNECTION"));JLabel label=new JLabel(cableLabel(c));label.setForeground(GOLD);field("SIGNAL PATH",label);boolean locked=lockedCables.contains(c);JButton lock=button(locked?"Unlock connection":"Lock connection");lock.addActionListener(e->toggleCableLock());field("REWIRING",lock);JComboBox<GraphFixer.Port> role=new JComboBox<>(new GraphFixer.Port[]{GraphFixer.Port.DATA,GraphFixer.Port.REWARD,GraphFixer.Port.MUTATION});role.setSelectedItem(c.port());role.setEnabled(!locked);role.addActionListener(e->{var p=(GraphFixer.Port)role.getSelectedItem();if(p!=c.port())changeCableRole(c,p);});field("CONNECTION ROLE",role);JButton del=button("Delete connection");del.setEnabled(!locked);del.addActionListener(e->deleteCable());field("EDIT",del);}
    void listCables(Engine.Node n){List<ConnectionEdits.Cable> list=ConnectionEdits.cables(nodes).stream().filter(c->c.dest().equals(n.id())||c.source().equals(n.id())).toList();if(list.isEmpty())return;inspector.add(heading("CONNECTIONS"));for(var c:list){JButton edge=button((lockedCables.contains(c)?"🔒 ":"")+cableLabel(c));edge.setToolTipText(cableLabel(c));edge.addActionListener(e->chooseCable(c));edge.setAlignmentX(0);edge.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));inspector.add(edge);}}
    void wire(String a,String b){
        Engine.Node n=find(b),from=find(a);
        if(n==null||from==null||source(n.kind())||from.kind().equals("Muscle Output")){Toolkit.getDefaultToolkit().beep();return;}
        String input=a;
        if(!Engine.canWire(nodes,a,b)){
            // Explicitly insert a visible Delay instead of permitting instantaneous recursion.
            if(nodes.size()>=500){Toolkit.getDefaultToolkit().beep();return;}
            Engine.Node delay=make("Delay",0,0).wire(a).config(32,"linear","",false);
            delay=GraphGrowth.place(delay,from,nodes,new Random());nodes.add(delay);input=delay.id();notifyAction("Inserted one-tick feedback delay");
        }
        if((GraphFixer.multi(n)||Engine.trainable(n.kind()))&&n.input()!=null){ArrayList<String> ids=new ArrayList<>(n.extraInputs());if(Engine.trainable(n.kind())&&(ids.contains(input)||n.input().equals(input))){notifyAction("That input is already connected");return;}ids.add(input);replace(n.extras(ids));}else replace(n.wire(input));
        recoveryArmed=true;choose(b);
    }
    
    void wireLearning(String a,String b,boolean reward){if(Engine.canLearningFunction(nodes,a,b)){Engine.Node n=find(b);replace(n.learn(reward?n.learning().reward(a):n.learning().mutation(a)));choose(b);}else notifyAction("Incompatible learning connection");}
    void remove(String id){if(ConnectionEdits.endpoints(lockedCables).contains(id)){JOptionPane.showMessageDialog(this,"Unlock this node’s connections before removing it.");return;}applyPrune(GraphPrune.remove(List.copyOf(nodes),Set.of(id)));}
    void pruneGraph(int count,boolean ignored){
        if(autoCondenseBusy||compressionDialog){notifyAction("Compression already in progress");return;}
        compressionDialog=true;
        try{runCompression(Set.of(),.99,"Prune",Math.min(count,GraphCondense.MAX_PASSES));}
        catch(Exception ex){error(ex);}finally{compressionDialog=false;}
    }
    void applyPrune(GraphPrune.Result result){
        Set<String> removed=result.removed();
        String recording=engine.audio.recording,listening=engine.audio.listening;
        if(recording!=null&&removed.contains(recording))finishRecording(recording);
        if(listening!=null&&removed.contains(listening))engine.audio.stopListening();
        for(String id:removed){Scope p=pinned.remove(id);if(p!=null)instruments.remove(p);}
        selectedNodes.removeAll(removed);if(selected!=null&&removed.contains(selected))selected=lastSelectedNode();
        nodes.clear();nodes.addAll(result.nodes());publish();refreshInspector();
    }
    static JPanel pair(JComponent a,JComponent b){JPanel p=new JPanel(new GridLayout(1,2,5,0));p.setOpaque(false);p.add(a);p.add(b);return p;}
    void field(String name,JComponent c){BulkInspector.field(inspector,name,c); }
    boolean recordEdit(){
        if(!historyReady||historyMuted)return true;
        if(autoCondenseBusy){nodes.clear();nodes.addAll(engine.graph);lockedCables=new HashSet<>(publishedLocks);notifyAction("Compression in progress · edit not applied");return false;}
        List<Engine.Node> old=engine.graph,next=List.copyOf(nodes);
        Set<ConnectionEdits.Cable> oldLocks=publishedLocks;
        if(old.equals(next)&&oldLocks.equals(lockedCables))return true;
        boolean layout=GraphHistory.layoutOnly(old,next);
        boolean dragging=layout&&(canvas.moving!=null||canvas.resizing!=null);
        if(dragging&&dragHistory)return true;
        try{
            GraphHistory.Model model=layout?null:engine.clock.submit(()->GraphHistory.capture(engine)).get();
            history.push(new GraphHistory.Entry(old,oldLocks,model));redoHistory.clear();
            if(dragging)dragHistory=true;
            if(!layout){condensationSamples.clear();condensationTick=engine.frame.ticks();}
            return true;
        }catch(Exception ex){
            nodes.clear();nodes.addAll(old);lockedCables=new HashSet<>(oldLocks);
            selectOnly(null);notifyAction("Edit cancelled: cannot preserve undo weights · "+GraphArchive.explanation(ex));return false;
        }
    }
    void undoGraph(){traverseHistory(history,redoHistory,"Undo");}
    void redoGraph(){traverseHistory(redoHistory,history,"Redo");}
    void traverseHistory(GraphHistory from,GraphHistory to,String label){
        if(autoCondenseBusy){notifyAction("Compression in progress");return;}
        GraphHistory.Entry old=from.peek();
        if(old==null){notifyAction("Nothing to "+label.toLowerCase(Locale.ROOT));return;}
        autoCondenseEnabled=false;if(autoCondenseToggle!=null)autoCondenseToggle.setSelected(false);autoCondenseStatus.setText("Automatic compression off after history edit");if(!evolutionRollback){evolutionTrial=null;if(evolutionToggle!=null)evolutionToggle.setSelected(false);}
        try{
            var current=List.copyOf(nodes);var locks=Set.copyOf(lockedCables);
            GraphHistory.Model reverse=null;
            if(old.model()!=null){
                reverse=archiveTask("Restoring learned weights",()->{
                    var snapshot=GraphHistory.capture(engine);
                    try{GraphHistory.restore(engine,old.model());engine.graph=old.nodes();engine.globalReward.clearWindow();return snapshot;}
                    catch(Exception ex){snapshot.close();throw ex;}
                });
            }
            historyMuted=true;nodes.clear();nodes.addAll(old.nodes());lockedCables=new HashSet<>(old.locks());
            selectedCable=null;selectedNodes.retainAll(GraphFixer.index(nodes).keySet());
            if(find(selected)==null)selectOnly(null);
            for(String id:new ArrayList<>(pinned.keySet()))if(find(id)==null)instruments.remove(pinned.remove(id));
            previousWiring=List.of();previousLayout=List.of();previousLocks=Set.of();
            publish();from.pop();to.push(new GraphHistory.Entry(current,locks,reverse));condensationSamples.clear();condensationTick=engine.frame.ticks();
            refreshInspector();recoveryArmed=true;notifyAction(label+" · "+from.entries.size()+" remaining");
        }catch(Exception ex){error(ex);}finally{historyMuted=false;}
    }
    void recordCondensationSample(Engine.Frame f){
        if(f.ticks()==condensationTick||f.ticks()==0)return;
        condensationTick=f.ticks();
        // Keep only inputs of neural layers; cap memory even in large graphs.
        Set<String> inputs=new HashSet<>();
        for(var n:nodes)if(Engine.trainable(n.kind())&&n.input()!=null)inputs.add(n.input());
        var samples=GraphCondense.sample(f,inputs);
        long size=0;var it=samples.entrySet().iterator();
        while(it.hasNext()){var entry=it.next();size+=entry.getValue().rows().length;if(size>131072)it.remove();}
        condensationSamples.addLast(Map.copyOf(samples));while(condensationSamples.size()>12)condensationSamples.removeFirst();
    }
    record CondensationEdit(GraphCondense.Batch result,GraphHistory.Entry undo,GraphRace.Measurement race){}
    volatile String compressionReport="";
    void condenseGraph(){
        if(autoCondenseBusy||compressionDialog){notifyAction("Compression already in progress");return;}
        compressionDialog=true;try{condenseDialog();}finally{compressionDialog=false;}
    }
    void condenseDialog(){
        JSpinner similarity=new JSpinner(new SpinnerNumberModel(99.0,80.0,100.0,.5));
        JComboBox<String> optimize=new JComboBox<>(new String[]{"Runtime","Compute","Parameters","Nodes"});
        JSpinner passes=new JSpinner(new SpinnerNumberModel(8,1,GraphCondense.MAX_PASSES,1));
        passes.setEnabled(false);optimize.addActionListener(e->passes.setEnabled(!"Runtime".equals(optimize.getSelectedItem())));passes.setToolTipText("Runtime mode benchmarks one rewrite per invocation");
        JComboBox<String> scopeChoice=new JComboBox<>(new String[]{"Entire graph","Selected nodes"});
        if(selectedNodes.size()>1)scopeChoice.setSelectedIndex(1);scopeChoice.setEnabled(!selectedNodes.isEmpty());
        JPanel options=new JPanel(new GridLayout(0,1,4,4));
        options.add(new JLabel("Scope"));options.add(scopeChoice);
        options.add(new JLabel("Minimum output similarity (%)"));options.add(similarity);
        options.add(new JLabel("Optimize for"));options.add(optimize);
        options.add(new JLabel("Maximum reductions"));options.add(passes);
        options.add(new JLabel("Runtime replays the changed region and requires a measured speedup."));
        options.add(new JLabel("Compute estimates operations; all similarity checks are local."));
        if(JOptionPane.showConfirmDialog(this,options,"Condense graph",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        try{
            similarity.commitEdit();passes.commitEdit();int limit=((Number)passes.getValue()).intValue();
            Set<String> scope=scopeChoice.getSelectedIndex()==1?Set.copyOf(selectedNodes):Set.of();
            runCompression(scope,((Number)similarity.getValue()).doubleValue()/100,(String)optimize.getSelectedItem(),limit);
        }catch(Exception ex){error(ex);}
    }
    Set<String> compressionProtection(boolean automatic){
        Set<String> protect=new HashSet<>(ConnectionEdits.endpoints(lockedCables));
        protect.addAll(pinned.keySet());
        if(automatic)protect.addAll(selectedNodes);
        if(engine.audio.listening!=null)protect.add(engine.audio.listening);
        if(engine.audio.recording!=null)protect.add(engine.audio.recording);
        return Set.copyOf(protect);
    }
    CondensationEdit compress(List<Engine.Node> original,Set<ConnectionEdits.Cable> locks,Set<String> scope,
                              Set<String> protect,List<Map<String,GraphCondense.Sample>> samples,double threshold,String target,int limit,boolean automatic)throws Exception{
        if(!engine.graph.equals(original)||automatic&&(!engine.running||!autoCondenseEnabled))return null;
        compressionReport="No candidate passed structural validation";
        boolean runtime=target.equals("Runtime");
        GraphCondense.Batch result=null;GraphRace.Measurement race=null;
        Set<String> excluded=new HashSet<>(protect);
        // A rejected expensive candidate should not monopolize structural
        // learning. Try another region, within a bounded number of replays.
        for(int attempt=0;attempt<(runtime?3:1);attempt++){
            result=GraphCondense.batch(original,engine.localLayers,scope,excluded,samples,threshold,runtime?"Compute":target,runtime?1:limit);
            if(result==null||automatic&&(!engine.running||!autoCondenseEnabled))return null;
            if(!runtime)break;
            race=GraphRace.compare(original,engine.localLayers,result,engine.frame,threshold);
            compressionReport=GraphRace.describe(race);
            if(race.accepted())break;
            excluded.addAll(result.removed());excluded.addAll(result.weights().keySet());
            result=null;
        }
        if(result==null)return null;
        if(GraphReward.installed(original))result=new GraphCondense.Batch(GraphReward.install(result.nodes(),new Random()),result.weights(),result.removed(),result.savedOps(),result.savedParameters(),result.minimumSimilarity(),result.reductions());
        var undo=new GraphHistory.Entry(original,locks,GraphHistory.capture(engine));
        if(automatic&&(!engine.running||!autoCondenseEnabled)){undo.close();return null;}
        engine.localLayers.putAll(result.weights());for(String id:result.removed())engine.localLayers.remove(id);
        engine.graph=result.nodes();return new CondensationEdit(result,undo,race);
    }
    void applyCondensation(CondensationEdit edit){
        history.push(edit.undo());redoHistory.clear();historyMuted=true;
        try{
            nodes.clear();nodes.addAll(edit.result().nodes());publish();refreshInspector();recoveryArmed=true;
            condensationSamples.clear();condensationTick=engine.frame.ticks();
            var result=edit.result();notifyAction(String.format(Locale.ROOT,"%d reductions · %d → %d nodes · %,d weights and %,d MACs/row saved · %.2f%% minimum local similarity",result.reductions(),edit.undo().nodes().size(),result.nodes().size(),result.savedParameters(),result.savedOps(),100*result.minimumSimilarity())+(edit.race()==null?"":" · "+GraphRace.describe(edit.race())));
        }finally{historyMuted=false;}
    }
    void runCompression(Set<String> scope,double threshold,String target,int limit)throws Exception{
        var original=List.copyOf(nodes);var locks=Set.copyOf(lockedCables);var samples=List.copyOf(condensationSamples);
        var protect=compressionProtection(false);
        CondensationEdit edit=archiveTask("Testing smaller network",()->compress(original,locks,scope,protect,samples,threshold,target,limit,false));
        if(edit==null){notifyAction(compressionReport);return;}
        applyCondensation(edit);
    }
    static Set<String> automaticScope(List<Engine.Node> nodes,int cursor){
        if(nodes.size()<=24)return Set.of();
        Set<String> result=new HashSet<>();
        for(int i=0;i<12;i++){
            var n=nodes.get(Math.floorMod(cursor+i,nodes.size()));result.add(n.id());if(n.input()!=null)result.add(n.input());
        }
        return Set.copyOf(result);
    }
    void automaticCondensation(Engine.Frame f){
        if(evolutionToggle!=null&&evolutionToggle.isSelected())return;
        if(f.ticks()==autoLastFrame)return;autoLastFrame=f.ticks();
        if(f.ticks()==0||!engine.running||f.errors().containsKey("runtime"))return;
        smoothedTickMs=smoothedTickMs==0?f.millis():.85*smoothedTickMs+.15*f.millis();
        if(!autoCondenseEnabled||autoCondenseBusy||compressionDialog||restoring||closing||checkpointBusy||canvas.moving!=null||canvas.resizing!=null)return;
        for(Window window:Window.getWindows())if(window instanceof Dialog d&&d.isModal()&&d.isVisible())return;
        boolean pressure=smoothedTickMs>tickBudget;long now=System.nanoTime();
        autoCondenseStatus.setText(String.format(Locale.ROOT,"%.0f / %.0f ms · %s",smoothedTickMs,tickBudget,pressure?"over budget":"watching"));
        if(now-autoLastCheck<(pressure?5L:15L)*1_000_000_000L||f.ticks()-autoLastAttemptTick<(pressure?8:24)||nodes.size()<2)return;
        autoLastCheck=now;autoLastAttemptTick=f.ticks();autoCondenseBusy=true;autoCondenseStatus.setText("Testing cheaper structure…");
        var original=List.copyOf(nodes);var locks=Set.copyOf(lockedCables);var samples=List.copyOf(condensationSamples);
        var protect=compressionProtection(true);var scope=automaticScope(original,autoCursor);autoCursor+=12;
        engine.clock.execute(()->{
            CondensationEdit edit=null;Exception failure=null;
            try{edit=compress(original,locks,scope,protect,samples,.999,"Runtime",1,true);}catch(Exception ex){failure=ex;}
            var result=edit;var error=failure;
            SwingUtilities.invokeLater(()->{
                try{
                    if(result!=null){applyCondensation(result);autoCondenseStatus.setText("Faster structure accepted");autoCondenseStatus.setToolTipText(compressionReport);}
                    else if(error!=null){autoCondenseEnabled=false;autoCondenseToggle.setSelected(false);autoCondenseStatus.setText("Compression stopped: "+GraphArchive.explanation(error));}
                    else{autoCondenseStatus.setText("No faster structure found");autoCondenseStatus.setToolTipText(compressionReport);notifyAction(compressionReport);}
                }finally{autoCondenseBusy=false;}
            });
        });
    }

    boolean installGlobalReward(){
        if(autoCondenseBusy||compressionDialog)return false;
        try{
            var next=GraphReward.install(List.copyOf(nodes),new Random());
            nodes.clear();nodes.addAll(next);publish();refreshInspector();recoveryArmed=true;
            notifyAction("Microphone reward mixers connected to every neural layer");return true;
        }catch(Exception ex){error(ex);return false;}
    }
    void addEvolutionCircuit(){
        if(autoCondenseBusy||evolutionTrial!=null||nodes.size()>493){notifyAction("Finish the current experiment or free graph space first");return;}
        var random=new Random();var next=new ArrayList<>(nodes);
        var sensor=make("Self Sense",40,40);if(!next.isEmpty())sensor=GraphGrowth.place(sensor,next.get(next.size()-1),next,random);next.add(sensor);
        var controller=make("Dense",sensor.x()+220,sensor.y()).config(GraphEvolution.Mutation.values().length,"tanh","",false).wire(sensor.id());
        controller=GraphGrowth.place(controller,sensor,next,random);next.add(controller);
        var vote=make("Mutation Vote",controller.x()+220,controller.y()).wire(controller.id());vote=GraphGrowth.place(vote,controller,next,random);next.add(vote);
        try{var rewarded=GraphReward.install(next,random);nodes.clear();nodes.addAll(rewarded);publish();refreshInspector();recoveryArmed=true;canvas.fit(nodes);notifyAction("Self-improvement circuit added · enable Self-improvement to use its votes");}catch(Exception ex){error(ex);}
    }
    void cancelEvolution(){
        var trial=evolutionTrial;if(trial==null)return;evolutionTrial=null;
        if(history.peek()!=trial.checkpoint()||!GraphHistory.layoutOnly(trial.candidate(),engine.graph))return;
        evolutionRollback=true;try{traverseHistory(history,redoHistory,"Undo");}finally{evolutionRollback=false;}
        notifyAction("Unfinished evolutionary trial cancelled");
    }
    void reinforceEvolution(List<GraphEvolution.Credit> credits,GraphEvolution.Mutation mutation,double gain){
        if(credits.isEmpty())return;
        var expected=List.copyOf(engine.graph);
        engine.clock.execute(()->{if(!GraphHistory.layoutOnly(expected,engine.graph))return;var index=GraphFixer.index(engine.graph);
            for(var c:credits){var n=index.get(c.controller().id());if(n==null||!n.learning().enabled()||!Objects.equals(n.input(),c.controller().input())||n.units()!=c.controller().units()||!n.kind().equals(c.controller().kind()))continue;
                GraphEvolution.reinforce(engine.localLayers.get(n.id()),c.input(),mutation,gain,n.learning().rate());}
        });
    }
    void updateEvolution(Engine.Frame f){
        if(evolutionToggle==null)return;
        var epoch=engine.globalReward.current;
        var observation=engine.globalReward.observation;
        engine.evolutionHistory=evolutionPolicy.signals();engine.evolutionBudget=tickBudget;
        globalRewardStatus.setText(String.format(Locale.ROOT,"Age %,d ticks · reward %.1f",epoch.ticks(),epoch.total()));
        globalRewardStatus.setToolTipText(String.format(Locale.ROOT,"Interaction %.2f · healthy %,d ticks · fitness %.3f · %.1f ms · %s",epoch.interaction(),epoch.healthy(),observation.fitness(tickBudget),observation.millis(),evolutionTrial==null?"Baseline":evolutionTrial.description()));
        if(!evolutionToggle.isSelected()||!engine.running||autoCondenseBusy||compressionDialog||restoring||closing||checkpointBusy)return;
        for(Window w:Window.getWindows())if(w instanceof Dialog d&&d.isModal()&&d.isVisible())return;
        if(evolutionTrial!=null){
            var trial=evolutionTrial;
            if(history.peek()!=trial.checkpoint()||!GraphHistory.layoutOnly(trial.candidate(),engine.graph)){
                evolutionTrial=null;evolutionPolicy.record(trial.mutation(),trial.description(),"Interrupted by edit",0);return;
            }
            if(observation.epoch()==trial.baseline().epoch()||observation.ticks()<GraphEvolution.WINDOW)return;
            evolutionTrial=null;
            double delta=observation.fitness(trial.budget())-trial.baseline().fitness(trial.budget());
            boolean wins=GraphEvolution.wins(trial.baseline(),observation,trial.budget());
            evolutionPolicy.record(trial.mutation(),trial.description(),wins?"Retained":"Rejected",wins?delta:Math.min(-.002,delta));
            if(wins){
                reinforceEvolution(trial.credits(),trial.mutation(),delta);
                notifyAction("Architecture retained · global reward improved");return;
            }
            evolutionRollback=true;
            try{traverseHistory(history,redoHistory,"Undo");}
            finally{evolutionRollback=false;}
            if(history.peek()!=trial.checkpoint())reinforceEvolution(trial.credits(),trial.mutation(),Math.min(-.002,delta));
            notifyAction("Architecture rejected · global reward did not improve");evolutionAttempt=-1;return;
        }
        if(observation.ticks()<GraphEvolution.WINDOW||epoch.id()==evolutionAttempt&&f.ticks()-evolutionAttemptTick<GraphEvolution.WINDOW
            ||canvas.moving!=null||canvas.resizing!=null||nodes.size()<2)return;
        evolutionAttempt=epoch.id();evolutionAttemptTick=f.ticks();autoCondenseBusy=true;
        var original=List.copyOf(nodes);var locks=Set.copyOf(lockedCables);var protect=compressionProtection(true);var samples=List.copyOf(condensationSamples);
        double budget=tickBudget;
        var mutation=evolutionPolicy.choose(observation.millis()<budget*.8&&nodes.size()<497,new Random(),GraphEvolution.votes(original,f));
        var credits=GraphEvolution.credits(original,f);
        engine.clock.execute(()->{
            GraphEvolution.Candidate candidate=null;GraphHistory.Entry checkpoint=null;Exception failure=null;
            var baseline=engine.globalReward.observation;
            try{
                if(engine.running&&engine.graph.equals(original)){
                    if(mutation==GraphEvolution.Mutation.CONDENSE){
                        var reduction=GraphCondense.batch(original,engine.localLayers,Set.of(),protect,samples,.999,"Compute",1);
                        if(reduction!=null&&GraphRace.compare(original,engine.localLayers,reduction,engine.frame,.999).accepted()){
                            candidate=new GraphEvolution.Candidate(GraphReward.install(reduction.nodes(),new Random()),reduction.weights(),"Explore a faster architecture");
                        }
                    }
                    if(candidate==null&&mutation!=GraphEvolution.Mutation.CONDENSE)candidate=GraphEvolution.propose(original,engine.localLayers,engine.frame,protect,mutation,new Random());
                    if(candidate!=null&&!ConnectionEdits.cables(candidate.nodes()).containsAll(locks))candidate=null;
                    if(candidate!=null){
                        checkpoint=new GraphHistory.Entry(original,locks,GraphHistory.capture(engine));
                        engine.localLayers.putAll(candidate.weights());engine.graph=candidate.nodes();engine.localLayers.keySet().retainAll(GraphFixer.index(candidate.nodes()).keySet());engine.globalReward.clearWindow();
                    }
                }
            }catch(Exception ex){failure=ex;}
            var proposal=candidate;var undo=checkpoint;var problem=failure;
            SwingUtilities.invokeLater(()->{
                try{
                    if(problem!=null){evolutionToggle.setSelected(false);notifyAction("Evolution stopped: "+GraphArchive.explanation(problem));return;}
                    if(proposal==null||undo==null){evolutionPolicy.record(mutation,"No legal proposal","Unavailable",-.01);reinforceEvolution(credits,mutation,-.01);notifyAction("No legal "+mutation+" mutation found");return;}
                    history.push(undo);redoHistory.clear();historyMuted=true;
                    try{nodes.clear();nodes.addAll(proposal.nodes());publish();refreshInspector();recoveryArmed=true;}
                    finally{historyMuted=false;}
                    evolutionTrial=new EvolutionTrial(baseline,undo,proposal.nodes(),mutation,proposal.description(),budget,credits);
                    condensationSamples.clear();notifyAction(proposal.description()+" · measuring global reward");
                }finally{autoCondenseBusy=false;if(!evolutionToggle.isSelected())cancelEvolution();}
            });
        });
    }
    void growGraph(int count){
        GraphGrowth.Result result=GraphGrowth.grow(List.copyOf(nodes),count,SampleStream.RATE*engine.interval/1000,new Random());
        nodes.clear();nodes.addAll(result.nodes());selected=result.added().get(result.added().size()-1).id();
        publish();refreshInspector();recoveryArmed=true;canvas.fit(nodes);
    }
    void increaseConnectivity(){var before=List.copyOf(nodes);var result=GraphConnectivity.increase(before,Set.copyOf(selectedNodes),engine.frame.errors().keySet(),new Random());if(result.added()==0){notifyAction("No additional compatible incoming connections available");return;}previousWiring=before;previousLocks=Set.copyOf(lockedCables);nodes.clear();nodes.addAll(result.nodes());publish();refreshInspector();recoveryArmed=true;notifyAction("Added "+result.added()+" connections across "+result.targets()+" target nodes");}
    void reflowGraph(){if(nodes.size()<2)return;previousLayout=List.copyOf(nodes);var result=GraphReflow.arrange(previousLayout,new Random());nodes.clear();nodes.addAll(result.nodes());publish();recoveryArmed=true;canvas.fit(nodes);notifyAction(result.style()+" reflow · "+result.columns()+" columns · cables unchanged");}
    void undoReflow(){if(previousLayout.isEmpty())return;var old=GraphFixer.index(previousLayout);if(!old.keySet().equals(GraphFixer.index(nodes).keySet())){notifyAction("Graph membership changed since reflow");return;}var current=List.copyOf(nodes);for(int i=0;i<nodes.size();i++){var n=nodes.get(i);var p=old.get(n.id());nodes.set(i,n.move(p.x(),p.y()));}previousLayout=current;publish();recoveryArmed=true;canvas.fit(nodes);notifyAction("Restored previous layout");}
    void rewireGraph(){previousWiring=List.copyOf(nodes);previousLocks=Set.copyOf(lockedCables);GraphRewire.Result result=GraphRewire.rewire(previousWiring,new Random(),lockedCables);lockedCables=new HashSet<>(result.locked());nodes.clear();nodes.addAll(result.nodes());selectedCable=null;publish();refreshInspector();recoveryArmed=true;notifyAction(result.law()+" · "+result.changed()+" organs rewired");}
    void undoWiring(){if(previousWiring.isEmpty()||!new HashSet<>(previousWiring.stream().map(Engine.Node::id).toList()).equals(new HashSet<>(nodes.stream().map(Engine.Node::id).toList())))return;List<Engine.Node> current=List.copyOf(nodes);List<Engine.Node> restored=new ArrayList<>();for(var old:previousWiring){var n=find(old.id());restored.add(n.wire(old.input()).extras(old.extraInputs()).learn(n.learning().reward(old.learning().reward()).mutation(old.learning().mutation())));}if(!ConnectionEdits.cables(restored).containsAll(lockedCables)){Toolkit.getDefaultToolkit().beep();return;}Set<ConnectionEdits.Cable> currentLocks=Set.copyOf(lockedCables);lockedCables.addAll(previousLocks);nodes.clear();nodes.addAll(restored);previousWiring=current;previousLocks=currentLocks;publish();refreshInspector();recoveryArmed=true;}
    void fixGraph(){fixGraph(false);}
    void fixGraph(boolean diversifyExisting){
        GraphFixer.Result result=GraphFixer.fixWithRepeat(List.copyOf(nodes),diversifyExisting,engine.frame.errors().keySet(),new Random());
        if(!ConnectionEdits.cables(result.nodes()).containsAll(lockedCables)){JOptionPane.showMessageDialog(this,"Repair would remove a locked cable. Unlock it first.");return;}nodes.clear();nodes.addAll(result.nodes());publish();repairReport=result;refreshInspector();
        recoveryArmed=true;
    }
    void repairInspector(){
        if(repairReport==null)return;
        inspector.add(heading("GRAPH REPAIR"));
        JLabel summary=new JLabel(repairReport.added()+" connections added · "+repairReport.issues().size()+" unresolved");
        summary.setForeground(repairReport.issues().isEmpty()?MINT:RED);summary.setAlignmentX(0);inspector.add(summary);
        if(repairReport.removed()>0){JLabel removed=new JLabel(repairReport.removed()+" connections removed or replaced");removed.setAlignmentX(0);inspector.add(removed);}
        for(GraphFixer.Issue issue:repairReport.issues()){
            Engine.Node node=find(issue.node());if(node==null)continue;
            int ordinal=nodes.indexOf(node)+1;
            JButton focus=button("#"+ordinal+" "+displayKind(node.kind())+" · "+issue.port());focus.setForeground(RED);focus.setAlignmentX(0);
            focus.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));focus.addActionListener(e->{choose(issue.node());canvas.ox=canvas.getWidth()/2.0-(node.x()+Canvas.W/2.0)*canvas.zoom;canvas.oy=canvas.getHeight()/2.0-(node.y()+Canvas.H/2.0)*canvas.zoom;canvas.repaint();});inspector.add(focus);
            JTextArea text=new JTextArea(issue.message());text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);text.setOpaque(false);text.setForeground(MUTED);text.setAlignmentX(0);text.setRows(3);text.setMaximumSize(new Dimension(Integer.MAX_VALUE,72));inspector.add(text);inspector.add(Box.createVerticalStrut(6));
        }
        JButton diversify=button("Diversify repeated inputs");diversify.setToolTipText("Replace redundant function connections with distinct existing outputs when possible; keep data connections and other wiring");diversify.setAlignmentX(0);diversify.addActionListener(e->fixGraph(true));inspector.add(diversify);inspector.add(Box.createVerticalStrut(6));
        JButton dismiss=button("Dismiss repair report");dismiss.setAlignmentX(0);dismiss.addActionListener(e->{repairReport=null;refreshInspector();});inspector.add(dismiss);inspector.add(Box.createVerticalStrut(12));
    }
    void surfaceInspector(Engine.Node n){
        SurfaceArt.Config c=SurfaceArt.config(n);
        JSpinner w=new JSpinner(new SpinnerNumberModel(Integer.valueOf(c.width()),Integer.valueOf(1),null,Integer.valueOf(1))),h=new JSpinner(new SpinnerNumberModel(Integer.valueOf(c.height()),Integer.valueOf(1),null,Integer.valueOf(1))),filters=new JSpinner(new SpinnerNumberModel(Integer.valueOf(n.units()),Integer.valueOf(1),null,Integer.valueOf(1)));
        field("COMPUTE WIDTH × HEIGHT (PX)",pair(w,h));field("OUTPUT FILTERS / CHANNELS",filters);
        JComboBox<String> preset=new JComboBox<>(new String[]{"Custom size","32 × 32","64 × 64","128 × 128","256 × 256","512 × 512","320 × 180","1024 × 1024","2048 × 2048"});
        preset.addActionListener(e->{int[] sizes={0,32,64,128,256,512,320,1024,2048};int i=preset.getSelectedIndex();if(i>0){w.setValue(sizes[i]);h.setValue(i==6?180:sizes[i]);}});field("RESOLUTION PRESETS",preset);
        JLabel cost=new JLabel();Runnable estimate=()->{long pixels=(long)(Integer)w.getValue()*(Integer)h.getValue();double values=(double)pixels*(Integer)filters.getValue();cost.setText(String.format(Locale.ROOT,"%,d px · %,.1f MiB output",pixels,values*4/1048576));cost.setForeground(MUTED);};
        w.addChangeListener(e->estimate.run());h.addChangeListener(e->estimate.run());filters.addChangeListener(e->estimate.run());estimate.run();field("SURFACE COST (BEFORE LEARNING)",cost);
        JButton apply=button("Apply resolution / filters");apply.addActionListener(e->{try{
            for(JSpinner s:List.of(w,h,filters))s.commitEdit();
            Engine.Node a=find(n.id());if(a==null)return;
            int units=(Integer)filters.getValue();
            SurfaceArt.Config old=SurfaceArt.config(a);SurfaceArt.Config next=new SurfaceArt.Config((Integer)w.getValue(),(Integer)h.getValue(),old.mode(),old.range(),old.palette(),old.channel(),old.gain(),old.bias(),old.gamma(),old.smooth());
            next.validate(units,1);replace(a.config(units,a.activation(),next.encode(),a.ingest()));recoveryArmed=true;current.repaint();
        }catch(Exception ex){error(ex);}});field("COMPUTE SETTINGS",apply);
        inspector.add(heading("LIVE COLOR · NO RECOMPUTE REQUIRED"));JComboBox<SurfaceArt.Mode> mode=new JComboBox<>(SurfaceArt.Mode.values());mode.setSelectedItem(c.mode());field("COLOR MODE",mode);
        JComboBox<SurfaceArt.Palette> palette=new JComboBox<>(SurfaceArt.Palette.values());palette.setSelectedItem(c.palette());field("ART PALETTE",palette);
        JComboBox<SurfaceArt.Range> range=new JComboBox<>(SurfaceArt.Range.values());range.setSelectedItem(c.range());range.setToolTipText("AUTO stretches each channel independently; FIXED maps -1…+1");field("COLOR RANGE",range);
        JSpinner channel=new JSpinner(new SpinnerNumberModel(Integer.valueOf(c.channel()+1),Integer.valueOf(1),null,Integer.valueOf(1)));field("SINGLE CHANNEL (1-based)",channel);
        JSpinner gain=new JSpinner(new SpinnerNumberModel(Double.valueOf(c.gain()),null,null,Double.valueOf(.1))),bias=new JSpinner(new SpinnerNumberModel(Double.valueOf(c.bias()),null,null,Double.valueOf(.05))),gamma=new JSpinner(new SpinnerNumberModel(Double.valueOf(c.gamma()),Double.valueOf(Double.MIN_VALUE),null,Double.valueOf(.1)));
        field("GAIN  /  BIAS",pair(gain,bias));field("GAMMA",gamma);
        JCheckBox smooth=new JCheckBox("Smooth enlarged pixels",c.smooth());smooth.setOpaque(false);field("DISPLAY INTERPOLATION",smooth);
        JPanel swatch=new JPanel(){protected void paintComponent(Graphics graphics){super.paintComponent(graphics);SurfaceArt.Palette p=(SurfaceArt.Palette)palette.getSelectedItem();for(int i=0;i<getWidth();i++){graphics.setColor(new Color(SurfaceArt.palette(p,(double)i/Math.max(1,getWidth()-1))));graphics.drawLine(i,0,i,getHeight());}}};field("PALETTE PREVIEW",swatch);
        Runnable live=()->{Engine.Node a=find(n.id());if(a==null)return;SurfaceArt.Config old=SurfaceArt.config(a);try{SurfaceArt.Config next=new SurfaceArt.Config(old.width(),old.height(),(SurfaceArt.Mode)mode.getSelectedItem(),(SurfaceArt.Range)range.getSelectedItem(),(SurfaceArt.Palette)palette.getSelectedItem(),(Integer)channel.getValue()-1,((Number)gain.getValue()).doubleValue(),((Number)bias.getValue()).doubleValue(),((Number)gamma.getValue()).doubleValue(),smooth.isSelected());if(!next.equals(old)){replace(a.config(a.units(),a.activation(),next.encode(),a.ingest()));recoveryArmed=true;current.repaint();}swatch.repaint();}catch(IllegalArgumentException ex){notifyAction(ex.getMessage());}};
        for(JComboBox<?> combo:List.of(mode,palette,range))combo.addActionListener(e->live.run());for(JSpinner spin:List.of(channel,gain,bias,gamma))spin.addChangeListener(e->live.run());smooth.addActionListener(e->live.run());
        JButton shuffle=button("Shuffle palette");shuffle.addActionListener(e->{int i=palette.getSelectedIndex(),len=palette.getItemCount();palette.setSelectedIndex((i+1+new Random().nextInt(len-1))%len);mode.setSelectedItem(SurfaceArt.Mode.PALETTE);});JButton reset=button("Reset colors");reset.addActionListener(e->{mode.setSelectedItem(SurfaceArt.Mode.RGB);range.setSelectedItem(SurfaceArt.Range.AUTO);gain.setValue(1.0);bias.setValue(0.0);gamma.setValue(1.0);channel.setValue(1);});field("COLOR PLAY",pair(shuffle,reset));
        JButton export=button("Export current surface PNG…");export.addActionListener(e->exportSurface(n.id()));field("ART EXPORT",export);
    }
    void openPreview(String id){Engine.Node n=find(id);if(n==null)return;JDialog window=new JDialog(SwingUtilities.getWindowAncestor(this),displayKind(n.kind())+" · live output",Dialog.ModalityType.MODELESS);Scope scope=new Scope(id);JPanel bar=new JPanel(new FlowLayout(FlowLayout.LEFT));bar.setBackground(PANEL);if(n.kind().equals("Conv2D")){JButton png=button("Export PNG");png.addActionListener(e->exportSurface(id));bar.add(png);}JButton focus=button("Locate node");focus.addActionListener(e->{Engine.Node a=find(id);if(a!=null)focusNode(a);});bar.add(focus);window.add(bar,BorderLayout.NORTH);window.add(scope,BorderLayout.CENTER);javax.swing.Timer refresh=new javax.swing.Timer(40,e->scope.repaint());window.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){refresh.stop();}});window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);window.setSize(720,560);window.setLocationRelativeTo(this);window.setVisible(true);refresh.start();}
    final PreviewRenderer previewRenderer=new PreviewRenderer();
    java.awt.image.BufferedImage surfaceImage(Engine.Node n,float[] v,int[] dims,int w,int h){return previewRenderer.preview(n.id(),v,dims,SurfaceArt.config(n),w,h);}
    void exportSurface(String id){
        Engine.Node n=find(id);Engine.Frame f=engine.frame;if(n==null)return;float[] values=f.values().get(id);int[] dims=f.shapes().get(id);SurfaceArt.Config config=SurfaceArt.config(n);if(values==null||dims==null||dims.length!=3){JOptionPane.showMessageDialog(this,"Run the graph until this surface has an output.");return;}
        JFileChooser chooser=new JFileChooser();chooser.setDialogTitle("Export native-resolution PNG");chooser.setSelectedFile(new File("ganglion-art.png"));if(chooser.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        File file=chooser.getSelectedFile();if(!file.getName().toLowerCase(Locale.ROOT).endsWith(".png"))file=new File(file.getParentFile(),file.getName()+".png");if(file.exists()&&JOptionPane.showConfirmDialog(this,"Replace "+file.getName()+"?","Export PNG",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        File destination=file;notifyAction("Rendering full-resolution PNG…");new SwingWorker<Dimension,Void>(){protected Dimension doInBackground()throws Exception{var image=SurfaceArt.image(values,dims,config);if(image==null)throw new IOException("No spatial output");javax.imageio.ImageIO.write(image,"png",destination);return new Dimension(image.getWidth(),image.getHeight());}protected void done(){try{Dimension d=get();notifyAction("Exported "+d.width+" × "+d.height+" PNG");}catch(Exception ex){error(ex);}}}.execute();
    }
    void refreshInspector(){inspector.removeAll();JLabel header=new JLabel("Inspector");header.setForeground(INK);header.setFont(new Font("Dialog",Font.BOLD,17));header.setAlignmentX(0);inspector.add(header);inspector.add(Box.createVerticalStrut(12));repairInspector();Engine.Node n=find(selected);if(selectedCable!=null){cableInspector();}else if(selectedNodes.size()>1||n==null){BulkInspector.build(this);}else{
        JLabel title=new JLabel("#"+(nodes.indexOf(n)+1)+"  "+displayKind(n.kind()));title.setForeground(color(n.kind()));title.setFont(new Font("Dialog",Font.BOLD,19));inspector.add(title);inspector.add(Box.createVerticalStrut(6));JButton locate=button("Focus node");locate.addActionListener(e->focusNode(n));JButton previewOutput=button("View output");previewOutput.addActionListener(e->openPreview(n.id()));JPanel quick=new JPanel(new GridLayout(1,2,4,0));quick.setOpaque(false);quick.add(locate);quick.add(previewOutput);quick.setAlignmentX(0);quick.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));inspector.add(quick);inspector.add(Box.createVerticalStrut(8));
        if(n.kind().equals("Self Sense")){JTextArea labels=new JTextArea("Age · health · interaction · compute/budget · node count · local weights · fitness · window progress\nThen attempt count and average gain for each mutation, in vote order.");labels.setEditable(false);labels.setLineWrap(true);labels.setWrapStyleWord(true);field("TELEMETRY CHANNELS",labels);}
        if(n.kind().equals("Mutation Vote")){JTextArea labels=new JTextArea("One channel per mutation:\n"+String.join("\n",Arrays.stream(GraphEvolution.Mutation.values()).map(Enum::name).toList())+"\nPositive favors, negative discourages. Only active in Self-improvement mode.");labels.setEditable(false);labels.setLineWrap(true);labels.setWrapStyleWord(true);field("CONTROL CHANNELS",labels);}
        if(n.kind().equals("Webcam")){
            Webcam.Config cfg=Webcam.Config.parse(n.file());
            JButton settings=button(cfg.label());settings.setToolTipText("Select camera index, color channel and spatial scan");
            settings.addActionListener(ev->{Webcam.Config next=chooseWebcam(this,cfg);if(next!=null){Engine.Node a=find(n.id());if(a!=null)replace(a.config(a.units(),a.activation(),next.encode(),a.ingest()));refreshInspector();}});
            field("CAMERA / AUDIO MAPPING",settings);
            JButton retry=button("Retry camera");retry.addActionListener(ev->engine.retryCamera(cfg.index()));field("CAPTURE",retry);
            JButton rgb=button("Add other RGB streams");rgb.addActionListener(ev->{
                for(String channel:List.of("Red","Green","Blue"))if(!channel.equals(cfg.channel())&&nodes.size()<500){
                    int offset=nodes.size()%5;Engine.Node a=make("Webcam",n.x()-25+offset*25,n.y()+125+offset*75);
                    nodes.add(a.config(a.units(),"linear",new Webcam.Config(cfg.index(),channel,cfg.scan()).encode(),false));
                }publish();
            });field("MULTIPLE STREAMS",rgb);
            JButton preview=button("Test / view camera");preview.addActionListener(ev->{
                // Explicit test may open the camera when paused, but never starts a second capture for a running graph.
                Webcam existing=engine.camera(cfg.index());boolean owned=existing==null&&!engine.running;
                Webcam test=owned?new Webcam(cfg.index(),engine.root,engine.python):existing;
                JDialog dialog=new JDialog(SwingUtilities.getWindowAncestor(this),"Camera "+cfg.index(),Dialog.ModalityType.APPLICATION_MODAL);
                JLabel status=new JLabel("Opening camera…");status.setBorder(new EmptyBorder(8,8,8,8));
                JTextArea diagnostics=new JTextArea(7,52);diagnostics.setEditable(false);diagnostics.setLineWrap(true);diagnostics.setWrapStyleWord(true);diagnostics.setFont(new Font("Monospaced",Font.PLAIN,11));
                JPanel view=new JPanel(){protected void paintComponent(Graphics graphics){
                    super.paintComponent(graphics);Webcam active=owned?test:engine.camera(cfg.index());Webcam.Frame frame=active==null?null:active.latest;
                    if(frame==null)return;
                    java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(frame.width(),frame.height(),java.awt.image.BufferedImage.TYPE_INT_RGB);
                    byte[] bytes=frame.rgb();for(int y=0;y<frame.height();y++)for(int x=0;x<frame.width();x++){int i=(y*frame.width()+x)*3;image.setRGB(x,y,((bytes[i]&255)<<16)|((bytes[i+1]&255)<<8)|(bytes[i+2]&255));}
                    double scale=Math.min(getWidth()/(double)image.getWidth(),getHeight()/(double)image.getHeight());int iw=(int)(image.getWidth()*scale),ih=(int)(image.getHeight()*scale);graphics.drawImage(image,(getWidth()-iw)/2,(getHeight()-ih)/2,iw,ih,null);
                }};
                JPanel panel=new JPanel(new BorderLayout());panel.add(view,BorderLayout.CENTER);
                JPanel footer=new JPanel(new BorderLayout());footer.add(status,BorderLayout.NORTH);footer.add(new JScrollPane(diagnostics),BorderLayout.CENTER);panel.add(footer,BorderLayout.SOUTH);
                javax.swing.Timer refresh=new javax.swing.Timer(150,ev2->{Webcam active=owned?test:engine.camera(cfg.index());String message=active==null?engine.cameraStatus(cfg.index()):active.status();status.setText(message.length()>90?message.substring(0,87)+"…":message);status.setToolTipText(message);String log=active==null?message:active.diagnostics();if(!diagnostics.getText().equals(log)){diagnostics.setText(log);diagnostics.setCaretPosition(log.length());}view.repaint();});
                dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.addWindowListener(new java.awt.event.WindowAdapter(){public void windowClosed(java.awt.event.WindowEvent e){refresh.stop();if(owned)test.close();}});
                dialog.setContentPane(panel);dialog.setSize(740,570);dialog.setLocationRelativeTo(this);refresh.start();try{dialog.setVisible(true);}finally{refresh.stop();if(owned)test.close();}
            });field("LIVE IMAGE / CAPTURE LOG",preview);
        }
        if(n.kind().equals("Body Sensors")||n.kind().equals("Muscle Output")){field("BODY LINK",new JLabel("Automatic channel assignment"));field("STATUS",new JLabel(engine.bodyStatus));}
        if(n.kind().equals("Microphone")){
            JComboBox<Microphones.Device> devices=nodeMicSelector(n.file(),engine.defaultMicrophone);
            devices.setToolTipText("Choose a recording device; capture opens only when running");
            devices.addActionListener(ev->{Engine.Node a=find(n.id());Microphones.Device d=(Microphones.Device)devices.getSelectedItem();if(a!=null&&d!=null){replace(a.config(a.units(),a.activation(),d.id(),a.ingest()));}});
            field("INPUT DEVICE",devices);
            JLabel rate=new JLabel("48,000 samples/s · mono");rate.setToolTipText("Capture uses 48 kHz or 44.1 kHz resampled to 48 kHz. Complete consecutive blocks enter the graph.");field("AUDIO STREAM RATE",rate);
            JButton refresh=button("Refresh devices / retry");refresh.addActionListener(ev->{Engine.Node a=find(n.id());if(a!=null)engine.retryMicrophone(a.file());refreshInspector();});field("MICROPHONE",refresh);
        }
        if(n.kind().equals("Conv2D"))surfaceInspector(n);
        if(!Set.of("Observe","Function Input","Microphone","Webcam","Sine","WAV","Audio Fit","Audio Mix","Mixer","RMS","Concatenate","Repeat","Conv2D").contains(n.kind())){
            Integer max=Engine.trainable(n.kind())?null:n.kind().equals("Microphone")?96000:source(n.kind())||n.kind().equals("WAV")?8192:n.kind().equals("Keflex")?8192:1024;
            JSpinner units=new JSpinner(new SpinnerNumberModel(Integer.valueOf(n.units()),Integer.valueOf(Set.of("File","Keflex").contains(n.kind())?0:1),max,Integer.valueOf(1)));units.addChangeListener(e->{Engine.Node a=find(n.id());if(a!=null)replace(a.config((Integer)units.getValue(),a.activation(),a.file(),a.ingest()));});
            field(n.kind().equals("Gain")?"GAIN (%)":n.kind().equals("Microphone")?"GRAPH WINDOW (SAMPLES)":(source(n.kind())||n.kind().equals("WAV"))?"WINDOW (SAMPLES)":n.kind().equals("Delay")?"INITIAL LENGTH":"OUTPUT UNITS",units);
        }
        if(Set.of("Microphone","Webcam","Sine","WAV").contains(n.kind())&&n.input()==null){
            field("BLOCK SIZE",new JLabel("Follows Block duration in toolbar"));
        }
        if(n.kind().equals("Repeat")){
            RepeatMemory.Config cfg=RepeatMemory.Config.parse(n.file());
            JSpinner duration=new JSpinner(new SpinnerNumberModel(cfg.millis()/1000.0,.001,10.0,.1));
            JSpinner repeats=new JSpinner(new SpinnerNumberModel(cfg.repeats(),1,100,1));
            Runnable update=()->{Engine.Node a=find(n.id());if(a!=null)replace(RepeatMemory.configure(a,new RepeatMemory.Config((int)Math.round(((Number)duration.getValue()).doubleValue()*1000),(Integer)repeats.getValue())));};
            duration.addChangeListener(ev->update.run());repeats.addChangeListener(ev->update.run());
            field("RECORD SECONDS",duration);field("PLAY COUNT",repeats);
            repeatProgress.setText(engine.repeatStatus.getOrDefault(n.id(),"Waiting to record"));field("LOOP STATUS",repeatProgress);
            JButton reroll=button("Randomize clip");reroll.addActionListener(ev->{RepeatMemory.Config c=RepeatMemory.random(new Random());duration.setValue(c.millis()/1000.0);repeats.setValue(c.repeats());});field("REPEAT",reroll);
            field("CAPTURE",new JLabel("Sonify → record → repeat → recapture"));
        }
        if(n.kind().equals("Delay")){
            JSpinner duration=new JSpinner(new SpinnerNumberModel(DelayMemory.requested(n,engine.interval),1,10000,10));
            duration.addChangeListener(ev->{Engine.Node a=find(n.id());if(a!=null)replace(a.config(a.units(),a.activation(),DelayMemory.setting((Integer)duration.getValue()),a.ingest()));});
            field("DELAY (ms)",duration);
            JLabel effective=new JLabel("Effective: "+(DelayMemory.blocks(n,engine.interval)*engine.interval)+" ms");
            duration.addChangeListener(ev->{Engine.Node a=find(n.id());if(a!=null)effective.setText("Effective: "+(DelayMemory.blocks(a,engine.interval)*engine.interval)+" ms");});
            field("BLOCK-QUANTIZED MEMORY",effective);
            JButton reroll=button("Randomize delay");reroll.addActionListener(ev->duration.setValue(1+new Random().nextInt(10000)));field("DURATION",reroll);
        }
        if(n.kind().equals("Audio Fit")){
            JTextArea explanation=new JTextArea(SONIFY_DESCRIPTION);explanation.setEditable(false);explanation.setLineWrap(true);explanation.setWrapStyleWord(true);explanation.setOpaque(false);explanation.setForeground(INK);explanation.setRows(5);
            explanation.setMaximumSize(new Dimension(Integer.MAX_VALUE,120));field("TENSOR → AUDIO",explanation);
            field("EXAMPLE",new JLabel("<html>32 values → 4,800 samples<br>at a 100 ms block duration</html>"));
        }
        if(Set.of("File","Keflex").contains(n.kind()))field("OUTPUT SIZE",new JLabel("0 = follow audio block size"));
        if(n.kind().equals("Audio Mix"))field("CHANNEL MIX",new JLabel("One mono sample per time step"));
        if(n.kind().equals("Mixer")){
            JComboBox<OutputDevices.Device> output=outputSelector(n.file());
            output.setToolTipText("Play this Mixer through the selected device while the graph runs. Disabled keeps it internal.");
            output.addActionListener(ev->{Engine.Node a=find(n.id());OutputDevices.Device d=(OutputDevices.Device)output.getSelectedItem();if(a!=null&&d!=null){if(Objects.equals(engine.audio.listening,a.id()))engine.audio.stopListening();replace(a.config(a.units(),a.activation(),d.id(),a.ingest()));recoveryArmed=true;refreshInspector();}});field("OUTPUT DEVICE",output);
            JButton retryOutput=button("Retry output");retryOutput.addActionListener(ev->engine.mixerOutputs.retry(n.file()));if(!n.file().isBlank())field("PLAYBACK",retryOutput);
            mixerOutputStatus.setText(engine.mixerOutputs.status(n.file()));field("OUTPUT STATUS",mixerOutputStatus);
            field("INPUTS",new JLabel((n.input()==null?0:1+n.extraInputs().size())+" · activity-weighted mix"));
            JTextArea mapping=new JTextArea("Automatically sonifies each input. Silent branches do not dilute active ones. Activity weights fade in over 30 ms and out over 120 ms; a lone active input is not boosted. Failed inputs fade out of normalization.");
            mapping.setEditable(false);mapping.setLineWrap(true);mapping.setWrapStyleWord(true);mapping.setOpaque(false);mapping.setForeground(INK);mapping.setRows(5);mapping.setMaximumSize(new Dimension(Integer.MAX_VALUE,120));field("AUTOMATIC SONIFICATION",mapping);
        }
        if(n.kind().equals("RMS"))field("OUTPUT",new JLabel("Root mean square · one value"));
        if(n.kind().equals("Observe")){JLabel pass=new JLabel("Pass-through · inherits input");pass.setToolTipText("No fixed sample count. Playback requires timed mono samples; Use Sonify for arbitrary tensors or Audio Mix for timed channels.");field("OUTPUT",pass);
        }
        if(n.kind().equals("GRU")){JComboBox<String> act=new JComboBox<>(new String[]{"linear","relu","tanh","sigmoid","softmax"});act.setSelectedItem(n.activation());act.addActionListener(e->{Engine.Node current=find(n.id());if(current!=null)replace(current.config(current.units(),Objects.toString(act.getSelectedItem()),current.file(),current.ingest()));});field("INTERNAL GRU ACTIVATION",act);}
        if(n.kind().equals("Keflex")){
            JComboBox<String> mode=new JComboBox<>(new String[]{"Whole tensor","Each value (scalar)"});mode.setSelectedIndex(n.scalarFunction()?1:0);
            mode.addActionListener(e->{Engine.Node a=find(n.id());if(a!=null)replace(a.scalar(mode.getSelectedIndex()==1));});field("CALLABLE INGESTION MODE",mode);
        }
        if(n.kind().equals("WAV")||n.kind().equals("Keflex")||n.kind().equals("File")){
            boolean keflex=n.kind().equals("Keflex");
            JButton browse=button(keflex?"Choose specific file…":n.file().isBlank()?"Choose file…":new File(n.file()).getName());
            browse.addActionListener(e->{if(n.kind().equals("WAV")){String path=chooseAudioFile(this,n.file());if(path!=null){Engine.Node a=find(n.id());if(a!=null)replace(a.config(a.units(),a.activation(),path,a.ingest()).wire(null));recoveryArmed=true;refreshInspector();}return;}JFileChooser fc=new JFileChooser();if(fc.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){Engine.Node a=find(n.id());if(a!=null)replace(a.config(a.units(),a.activation(),fc.getSelectedFile().getAbsolutePath(),a.ingest()));refreshInspector();}});
            if(keflex){
                boolean random=Engine.randomMaterial(n.file());JLabel mode=new JLabel(random?"Random file":"Specific file");mode.setForeground(GOLD);field("MATERIAL MODE",mode);
                JButton randomFile=button(random?"↻ Reroll random file":"Use random file");randomFile.addActionListener(e->{Engine.Node a=find(n.id());if(a!=null)replace(a.config(a.units(),a.activation(),Engine.randomSpec(Engine.randomFolder(a.file())),a.ingest()));refreshInspector();});field("RANDOM MATERIAL",randomFile);
                JButton folder=button("Choose random file pool…");folder.addActionListener(e->{JFileChooser fc=new JFileChooser();fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);if(fc.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){Engine.Node a=find(n.id());if(a!=null)replace(a.config(a.units(),a.activation(),Engine.randomSpec(fc.getSelectedFile().getAbsolutePath()),a.ingest()));refreshInspector();}});field("FILE POOL",folder);
                if(random){String pool=Engine.randomFolder(n.file());JLabel poolLabel=new JLabel(pool.isBlank()?"forbanTearny / src":new File(pool).getName());poolLabel.setToolTipText(pool.isBlank()?engine.defaultPool().toString():pool);field("RANDOM SEARCH ROOT",poolLabel);}
                updateMaterialLabel(n);field("CURRENT MATERIAL",materialLabel);
            }
            field(keflex||n.kind().equals("File")?"SOURCE MATERIAL":"AUDIO FILE · WAV / MP3 / FLAC",browse);
            if(n.kind().equals("WAV")){browse.setToolTipText(n.file());field("PLAYBACK",new JLabel("Loop file · 48 kHz mono · local"));}
        }
        if(n.kind().equals("Keflex")){JCheckBox ingest=new JCheckBox("Ingest input each tick",n.ingest());ingest.setOpaque(false);ingest.addActionListener(e->{Engine.Node a=find(n.id());if(a!=null)replace(a.config(a.units(),a.activation(),a.file(),ingest.isSelected()));});field("STATEFUL TRANSFORMATION",ingest);}
        if(n.kind().equals("Function Input"))field("ARGUMENT",new JLabel("Receives the caller’s tensor"));
        if(Engine.trainable(n.kind())){
            Engine.Learning l=n.learning();
            JCheckBox enabled=new JCheckBox("Learn by reward-guided mutation",l.enabled());enabled.setOpaque(false);
            enabled.addActionListener(e->{Engine.Node a=find(n.id());if(a!=null)replace(a.learn(a.learning().config(enabled.isSelected(),a.learning().rate(),a.learning().every())));});field("LEARNING",enabled);
            JSpinner rate=new JSpinner(new SpinnerNumberModel(l.rate(),.0001,1.0,.005));rate.addChangeListener(e->{Engine.Node a=find(n.id());if(a!=null)replace(a.learn(a.learning().config(a.learning().enabled(),((Number)rate.getValue()).doubleValue(),a.learning().every())));});field("MUTATION STEP",rate);
            JSpinner cadence=new JSpinner(new SpinnerNumberModel(l.every(),1,1000,1));cadence.addChangeListener(e->{Engine.Node a=find(n.id());if(a!=null)replace(a.learn(a.learning().config(a.learning().enabled(),a.learning().rate(),(Integer)cadence.getValue())));});field("LEARN EVERY N TICKS",cadence);
            Engine.Node reward=find(Engine.refNode(l.reward())),mutation=find(Engine.refNode(l.mutation()));
            JButton rb=button(reward==null?"Default · target RMS 0.25":reward.kind()+(Engine.signalRef(l.reward())?" · graph/signal":" ƒ")+" · disconnect");rb.setForeground(PINK);rb.addActionListener(e->{if(l.reward()!=null){Engine.Node a=find(n.id());if(a!=null)replace(a.learn(a.learning().reward(null)));refreshInspector();}});field("REWARD FUNCTION · pink R port",rb);
            JButton mb=button(mutation==null?"Default · random perturbation":mutation.kind()+(Engine.signalRef(l.mutation())?" · graph/signal":" ƒ")+" · disconnect");mb.setForeground(MINT);mb.addActionListener(e->{if(l.mutation()!=null){Engine.Node a=find(n.id());if(a!=null)replace(a.learn(a.learning().mutation(null)));refreshInspector();}});field("MUTATION FUNCTION · green M port",mb);
            updateLearningLabel(n);field("WEIGHT UPDATES",learningLabel);
            JButton report=button("Learning details");report.addActionListener(e->{Engine.LearningStats s=engine.learningStats.get(n.id());JOptionPane.showMessageDialog(this,s==null?"No trials yet":String.format(Locale.ROOT,"Trials: %d / accepted: %d%nBaseline reward: %.7f%nCandidate reward: %.7f%nProposed delta RMS: %.7f%n%s",s.trials(),s.accepted(),s.baseline(),s.candidate(),s.deltaRms(),s.status()),"Learning",JOptionPane.INFORMATION_MESSAGE);});field("LEARNING DIAGNOSTICS",report);
        }
        detail.setText("No output yet");detail.setForeground(MUTED);field("LIVE OUTPUT",detail);
        JButton explanation=button("View full output details");explanation.addActionListener(e->{Engine.Frame f=engine.frame;String message=f.errors().get(n.id());String warning=f.warnings().get(n.id());SampleStream.Stamp stamp=engine.publishedStamps.get(n.id());JTextArea text=new JTextArea(warning!=null?warning+"\n\nOutput shape: "+Arrays.toString(f.shapes().get(n.id())):message==null?"Output shape: "+Arrays.toString(f.shapes().get(n.id()))+"\n"+(stamp==null?"Untimed tensor":"Audio block "+stamp.sequence()+" · first sample "+stamp.firstSample()+" · "+stamp.frames()+" frames at "+stamp.sampleRate()+" Hz"):message,6,42);text.setLineWrap(true);text.setWrapStyleWord(true);text.setEditable(false);JOptionPane.showMessageDialog(this,new JScrollPane(text),"Node details",JOptionPane.INFORMATION_MESSAGE);});field("DIAGNOSTICS",explanation);
        if(PALETTE_KINDS.contains(n.kind())||n.kind().equals("Observe")||n.kind().equals("WAV")){
            boolean sonify=Engine.trainable(n.kind())||Set.of("Keflex","Gain","Delay").contains(n.kind());
            JButton listen=button(sonify?"Listen (sonify) / stop":"Listen / stop listening");listen.setToolTipText(sonify?"Audition the numerical output by averaging channels and resampling to one audio block. The graph signal is unchanged.":"Listen to timed mono audio.");listen.addActionListener(e->{if(Objects.equals(engine.audio.listening,n.id()))engine.audio.stopListening();else{engine.audio.listen(n.id(),sonify);}});if(!n.kind().equals("Mixer")||n.file().isBlank())field("AUDIO MONITOR · use headphones",listen);
            JButton record=button(sonify?"Record sonified WAV…":"Record to WAV…");record.addActionListener(e->{if(Objects.equals(engine.audio.recording,n.id())){finishRecording(n.id());return;}JFileChooser fc=new JFileChooser();fc.setSelectedFile(new File("ganglion-recording.wav"));if(fc.showSaveDialog(this)==JFileChooser.APPROVE_OPTION){try{engine.audio.startRecording(n.id(),fc.getSelectedFile().toPath(),sonify);refreshInspector();}catch(Exception ex){error(ex);}}});if(Objects.equals(engine.audio.recording,n.id()))record.setText("■ Stop and save recording");field("RECORD",record);
            if(n.kind().equals("WAV")&&n.input()!=null){JLabel mode=new JLabel("Connected: passes input through");mode.setForeground(TEAL);field("MODE",mode);}
        }
        JButton pin=button("＋ Pin output instrument");pin.addActionListener(e->{Scope p=pinned.get(n.id());if(p==null){p=new Scope(n.id());pinned.put(n.id(),p);instruments.addTab(n.kind()+" "+(pinned.size()),p);}instruments.setSelectedComponent(p);});field("OBSERVE",pin);
        JButton disconnect=button("Disconnect input");disconnect.addActionListener(e->{Engine.Node a=find(n.id());if(a!=null)replace(a.wire(null).extras(List.of()));});if(!source(n.kind()))field("CONNECTION",disconnect);
        listCables(n);
        JButton delete=button("Remove node");delete.addActionListener(e->remove(n.id()));field("NODE",delete);
    }inspector.add(Box.createVerticalGlue());inspector.revalidate();inspector.repaint();}
    void updateLearningLabel(Engine.Node n){
        Engine.LearningStats s=engine.learningStats.get(n.id());
        learningLabel.setText(s==null?"No trials yet":s.status().startsWith("Learning error")?"Learning error · see details":s.accepted()+" accepted / "+s.trials()+" trials");
        learningLabel.setForeground(s!=null&&s.status().startsWith("Learning error")?RED:n.learning().enabled()?MINT:MUTED);
        AdaptiveLearning policy=engine.learningPolicies.get(n.id());
        if(n.learning().enabled())learningLabel.setText(learningLabel.getText()+" · every "+Engine.effectiveCadence(n,engine.learningSpeed)+" ticks");if(engine.adaptiveLearning&&n.learning().enabled()&&policy!=null&&policy.multiplier>1)learningLabel.setText(learningLabel.getText()+" · "+policy.multiplier+"× slower trials");
        learningLabel.setToolTipText((s==null?"Enable learning and run the graph":s.toString())+(policy!=null?" · Deferred trials: "+policy.skipped:""));
    }
    void updateMaterialLabel(Engine.Node n){
        Engine.Material m=engine.material(n);String pinned=Engine.randomPinned(n.file());
        String path=m!=null&&m.path()!=null?m.path().toString():Engine.randomMaterial(n.file())?pinned:n.file();
        String message=m!=null&&m.error()!=null?m.error():path.isBlank()?"Selected on first use":path;
        materialLabel.setText(m!=null&&m.error()!=null?"Material unavailable":path.isBlank()?message:new File(path).getName());
        materialLabel.setToolTipText(message);materialLabel.setForeground(m!=null&&m.error()!=null?RED:GOLD);
    }
    void finishRecording(String id){try{Path p=engine.audio.stopRecording();Engine.Node n=find(id);if(p!=null&&n!=null&&n.kind().equals("WAV"))replace(n.config(n.units(),n.activation(),p.toString(),n.ingest()));refreshInspector();}catch(Exception ex){error(ex);}}
    void settings(){JTextField r=new JTextField(engine.root,35),p=new JTextField(engine.python,35);JPanel box=new JPanel(new GridLayout(0,1,4,4));box.add(new JLabel("forbanTearny directory"));box.add(r);box.add(new JLabel("Virtualenv or its Python executable (blank = detect)"));box.add(p);if(JOptionPane.showConfirmDialog(this,box,"Backend settings",JOptionPane.OK_CANCEL_OPTION)==0){try{Path exe=Engine.detectPython(Path.of(r.getText().trim()),p.getText().trim());engine.root=r.getText().trim();engine.python=p.getText().trim();backend.setText("Python: "+exe.getParent().getParent().getFileName());backend.setToolTipText(exe.toString());}catch(Exception ex){error(ex);}}}
    Properties currentLayout(List<Engine.Node> snapshot){
        Properties layout=graphProperties(snapshot,engine.interval);ConnectionEdits.save(layout,snapshot,lockedCables);
        layout.setProperty("view.zoom",Double.toString(canvas.zoom));layout.setProperty("view.x",Double.toString(canvas.ox));layout.setProperty("view.y",Double.toString(canvas.oy));
        int selection=-1;for(int i=0;i<snapshot.size();i++)if(snapshot.get(i).id().equals(selected))selection=i;
        layout.setProperty("selected.index",Integer.toString(selection));evolutionPolicy.save(layout);return layout;
    }
    void startRecovery(JSpinner interval){
        // Do not let the starter graph overwrite the previous session before the user chooses.
        lastLayout=currentLayout(List.copyOf(nodes));recoveryArmed=!recovery.available();
        if(recovery.available()&&JOptionPane.showConfirmDialog(this,"Resume the last automatically saved graph?","Resume last graph",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)resumeGraph(interval,false);
        autosaveTimer=new javax.swing.Timer(5000,e->autosave(false));autosaveTimer.start();
    }
    void autosave(boolean finalLayout){
        if(restoring||(!finalLayout&&closing))return;
        List<Engine.Node> snapshot=List.copyOf(nodes);Properties layout=currentLayout(snapshot);
        if(!layout.equals(lastLayout))recoveryArmed=true;
        if(!recoveryArmed)return;
        if(!layout.equals(lastLayout)||!recovery.available()){
            try{recovery.saveLayout(layout,snapshot);lastLayout=layout;resume.setEnabled(true);recoveryStatus.setText("Layout autosaved");}
            catch(Exception ex){recoveryStatus.setText("Autosave failed");recoveryStatus.setToolTipText(GraphArchive.explanation(ex));return;}
        }
        if(finalLayout||checkpointBusy||System.currentTimeMillis()-lastCheckpointAt<60000||(engine.worker==null&&engine.localLayers.isEmpty())||engine.frame.ticks()==lastCheckpointTick)return;
        // Ensure the latest layout is durable before attempting the slower weight export.
        try{recovery.saveLayout(layout,snapshot);lastLayout=layout;}catch(Exception ex){recoveryStatus.setText("Autosave failed: "+GraphArchive.explanation(ex));return;}
        checkpointBusy=true;lastCheckpointAt=System.currentTimeMillis();
        // Serial with evaluation/learning; never export weights while they are being updated.
        engine.clock.execute(()->{
            long tick=engine.frame.ticks();String message;
            try{
                var saved=recovery.checkpoint(layout,snapshot,engine);
                message="Autosaved · "+saved.weights()+" weight checkpoints";
                lastCheckpointTick=tick;
            }catch(Exception ex){message="Layout saved · weights unavailable: "+GraphArchive.explanation(ex);}
            String status=message;SwingUtilities.invokeLater(()->{checkpointBusy=false;recoveryStatus.setText(status);recoveryStatus.setToolTipText(status);});
        });
    }
    void resumeGraph(JSpinner interval,boolean confirm){
        if(checkpointBusy){JOptionPane.showMessageDialog(this,"A recovery checkpoint is currently being written. Try Resume after it completes.");return;}
        if(!recovery.available()){JOptionPane.showMessageDialog(this,"No autosave yet.");return;}
        if(engine.audio.recording!=null){JOptionPane.showMessageDialog(this,"Stop recording before resuming a graph.");return;}
        if(confirm&&JOptionPane.showConfirmDialog(this,"Replace the current graph with the last autosave?","Resume last graph",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        try{
            Recovery.Saved saved=recovery.read();
            LoadedGraph loaded=decodeGraph(saved.graph(),true);
            try{restoreGraph(loaded,saved.weightSource(),interval);}
            catch(Exception ex){
                if(saved.weightSource()==null)throw ex;
                if(JOptionPane.showConfirmDialog(this,"Weights could not be restored: "+GraphArchive.explanation(ex)+"\nRestore the layout without weights?","Resume last graph",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
                restoreGraph(decodeGraph(GraphArchive.layoutProperties(saved.graph()),true),null,interval);
                saved=new Recovery.Saved(saved.graph(),null,"Layout restored; weight recovery failed.");
            }
            recoveryArmed=true;lastLayout=currentLayout(List.copyOf(nodes));lastCheckpointAt=0;lastCheckpointTick=-1;
            recoveryStatus.setText("Resumed · paused");recoveryStatus.setToolTipText(saved.notice());if(saved.weightSource()==null)recoveryStatus.setText("Resumed layout · paused");
        }catch(Exception ex){error(ex);}
    }
    void closeSession(){
        if(autoCondenseBusy){autoCondenseEnabled=false;autoCondenseToggle.setSelected(false);notifyAction("Compression stopping · close again after it finishes");return;}
        if(closing||restoring)return;closing=true;if(autosaveTimer!=null)autosaveTimer.stop();
        engine.pause();autosave(true);
        // Last layout is already durable. A clean exit also attempts the final weight checkpoint.
        if(recoveryArmed&&(engine.worker!=null||!engine.localLayers.isEmpty())&&recovery.available()){
            List<Engine.Node> snapshot=List.copyOf(nodes);Properties layout=currentLayout(snapshot);
            try{recovery.saveLayout(layout,snapshot);lastLayout=layout;archiveTask("Saving recovery weights",()->recovery.checkpoint(layout,snapshot,engine));}
            catch(Exception ex){JOptionPane.showMessageDialog(this,"Final recovery checkpoint failed: "+GraphArchive.explanation(ex),"Recovery weights",JOptionPane.WARNING_MESSAGE);}
        }
        timer.stop();previewRenderer.close();history.clear();redoHistory.clear();engine.close();Window window=SwingUtilities.getWindowAncestor(this);if(window!=null)window.dispose();
    }
    Properties graphProperties(List<Engine.Node> snapshot,int ms){return graphProperties(snapshot,ms,engine);}
    static Properties graphProperties(List<Engine.Node> snapshot,int ms,Engine engine){
        Properties p=new Properties();p.setProperty("format","ganglion-2");p.setProperty("count",""+snapshot.size());p.setProperty("interval",""+ms);for(int i=0;i<snapshot.size();i++){Engine.Node n=snapshot.get(i);String k=i+".";p.setProperty(k+"id",n.id());p.setProperty(k+"kind",n.kind());p.setProperty(k+"x",""+n.x());p.setProperty(k+"y",""+n.y());p.setProperty(k+"width",""+n.width());p.setProperty(k+"height",""+n.height());p.setProperty(k+"units",""+n.units());p.setProperty(k+"activation",n.activation());p.setProperty(k+"file",n.kind().equals("Keflex")&&engine!=null?engine.materialForSave(n):n.file());p.setProperty(k+"ingest",""+n.ingest());p.setProperty(k+"input",Objects.toString(n.input(),""));p.setProperty(k+"extraInputs",String.join(",",n.extraInputs()));p.setProperty(k+"scalarFunction",Boolean.toString(n.scalarFunction()));p.setProperty(k+"reward",Objects.toString(n.learning().reward(),""));p.setProperty(k+"mutation",Objects.toString(n.learning().mutation(),""));p.setProperty(k+"learn",Boolean.toString(n.learning().enabled()));p.setProperty(k+"rate",Double.toString(n.learning().rate()));p.setProperty(k+"every",Integer.toString(n.learning().every()));}
        return p;
    }
    record LoadedGraph(Properties properties,List<Engine.Node> nodes,int interval){}
    static LoadedGraph decodeGraph(Properties p)throws IOException{return decodeGraph(p,false);}
    static LoadedGraph decodeGraph(Properties p,boolean retainIds)throws IOException{
        int count=Integer.parseInt(p.getProperty("count"));if(count<0||count>500)throw new IOException("Invalid node count");ArrayList<Engine.Node> loaded=new ArrayList<>();Map<String,String> ids=new HashMap<>();for(int i=0;i<count;i++){String k=i+".";String kind=p.getProperty(k+"kind"),id=p.getProperty(k+"id");if(!List.of(KINDS).contains(kind)||id==null||ids.containsKey(id))throw new IOException("Invalid node");String newId=retainIds&&id.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")?id:UUID.randomUUID().toString();ids.put(id,newId);int units=Integer.parseInt(p.getProperty(k+"units"));if(units<(Set.of("File","Keflex").contains(kind)?0:1)||!Engine.trainable(kind)&&units>(kind.equals("Microphone")?96000:source(kind)||kind.equals("WAV")||kind.equals("Keflex")?8192:1024))throw new IOException("Invalid units");if(kind.equals("Conv2D"))try{SurfaceArt.Config.parse(p.getProperty(k+"file","")).validate(units,1);}catch(IllegalArgumentException ex){throw new IOException("Invalid surface configuration",ex);}if(kind.equals("Repeat"))try{RepeatMemory.Config.parse(p.getProperty(k+"file",""));}catch(IllegalArgumentException ex){throw new IOException("Invalid Repeat configuration",ex);}if(kind.equals("Delay"))try{DelayMemory.requested(new Engine.Node(id,kind,0,0,units,"linear",p.getProperty(k+"file",""),false,null),100);}catch(IllegalArgumentException ex){throw new IOException("Invalid delay configuration",ex);}if(kind.equals("Webcam"))try{Webcam.Config.parse(p.getProperty(k+"file",""));}catch(IllegalArgumentException ex){throw new IOException("Invalid webcam configuration",ex);}String act=p.getProperty(k+"activation","tanh");if(!(kind.equals("GRU")?List.of("linear","relu","tanh","sigmoid","softmax"):List.of("linear","relu","tanh","sigmoid","softmax","sin","cos","abs","square","softplus","swish")).contains(act))throw new IOException("Invalid activation");loaded.add(new Engine.Node(newId,kind,Integer.parseInt(p.getProperty(k+"x")),Integer.parseInt(p.getProperty(k+"y")),units,act,p.getProperty(k+"file",""),Boolean.parseBoolean(p.getProperty(k+"ingest")),p.getProperty(k+"input",""),Boolean.parseBoolean(p.getProperty(k+"scalarFunction","false"))).learn(new Engine.Learning(p.getProperty(k+"reward",""),p.getProperty(k+"mutation",""),Boolean.parseBoolean(p.getProperty(k+"learn",Boolean.toString(Engine.trainable(kind)))),Double.parseDouble(p.getProperty(k+"rate",".01")),Integer.parseInt(p.getProperty(k+"every","5")))));}for(int i=0;i<loaded.size();i++){Engine.Node n=loaded.get(i);try{n=n.resize(Integer.parseInt(p.getProperty(i+".width",Integer.toString(n.width()))),Integer.parseInt(p.getProperty(i+".height",Integer.toString(n.height()))));}catch(NumberFormatException e){throw new IOException("Invalid node size",e);}Engine.Learning l=n.learning();if(!Double.isFinite(l.rate())||l.rate()<.0001||l.rate()>1||l.every()<1||l.every()>1000)throw new IOException("Invalid learning settings");List<String> extras=new ArrayList<>();String encoded=p.getProperty(i+".extraInputs","");if(!encoded.isBlank())for(String extra:encoded.split(",")){String mapped=ids.get(extra);if(mapped==null||!(GraphFixer.multi(n)||Engine.trainable(n.kind())))throw new IOException("Invalid extra input");extras.add(mapped);}loaded.set(i,n.wire(ids.get(n.input())).learn(new Engine.Learning(Engine.remapRef(l.reward(),ids),Engine.remapRef(l.mutation(),ids),l.enabled(),l.rate(),l.every())).extras(extras));}for(Engine.Node n:loaded)for(String extra:n.extraInputs())if(!Engine.canWire(loaded,extra,n.id()))throw new IOException("Invalid extra connection");for(Engine.Node n:loaded)if(n.input()!=null&&!Engine.canWire(loaded,n.input(),n.id()))throw new IOException("Invalid connection");
        for(Engine.Node n:loaded){if(n.learning().reward()!=null&&!Engine.canLearningFunction(loaded,n.learning().reward(),n.id())||n.learning().mutation()!=null&&!Engine.canLearningFunction(loaded,n.learning().mutation(),n.id()))throw new IOException("Invalid learning connection");}int ms=Integer.parseInt(p.getProperty("interval","100"));if(ms<10||ms>5000)throw new IOException("Invalid interval");
        return new LoadedGraph(p,List.copyOf(loaded),ms);
    }
    <T> T archiveTask(String title,java.util.concurrent.Callable<T> operation)throws Exception{
        JDialog dialog=new JDialog(SwingUtilities.getWindowAncestor(this),title,Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel panel=new JPanel(new BorderLayout(8,8));panel.setBorder(new EmptyBorder(18,22,18,22));
        panel.add(new JLabel(title+"…"),BorderLayout.NORTH);JProgressBar progress=new JProgressBar();progress.setIndeterminate(true);panel.add(progress,BorderLayout.CENTER);
        dialog.setContentPane(panel);dialog.pack();dialog.setLocationRelativeTo(this);
        SwingWorker<T,Void> task=new SwingWorker<>(){
            protected T doInBackground()throws Exception{return engine.clock.submit(operation).get();}
            protected void done(){dialog.dispose();}
        };
        task.execute();dialog.setVisible(true);
        try{return task.get();}catch(java.util.concurrent.ExecutionException ex){throw new IOException(ex.getCause().toString(),ex.getCause());}
    }
    void save(){save(false);}
    void save(boolean layoutOnly){
        JFileChooser fc=new JFileChooser();fc.setSelectedFile(new File(prefs.get("project.last","experiment.ganglion")));
        fc.setDialogTitle(layoutOnly?"Save layout without neural weights":"Save graph and neural weights");
        if(fc.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        Path path=fc.getSelectedFile().toPath().toAbsolutePath();if(!path.toString().toLowerCase(Locale.ROOT).endsWith(".ganglion"))path=Path.of(path+".ganglion");
        if(Files.exists(path)&&JOptionPane.showConfirmDialog(this,"Replace "+path.getFileName()+"?"+(layoutOnly?"\nThis save will not contain learned weights.":""),"Save project",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        Path target=path;List<Engine.Node> snapshot=List.copyOf(nodes);int ms=engine.interval;
        Properties layout=currentLayout(snapshot);
        try{
            GraphArchive.Saved saved=layoutOnly?GraphArchive.saveLayout(target,layout,snapshot):archiveTask("Saving project",()->GraphArchive.save(target,layout,snapshot,engine));
            prefs.put("project.last",target.toString());
            JOptionPane.showMessageDialog(this,layoutOnly?"Saved layout: "+target.getFileName()+"\nNode positions, connections and settings preserved. No neural weights.":"Saved "+target.getFileName()+"\n"+saved.weights()+" layer checkpoints; "+saved.uninitialized()+" layers without compatible initialized weights.");
        }catch(Exception ex){
            if(layoutOnly){error(ex);return;}
            try{
                Path recovery=GraphArchive.rescueLayout(target,layout,snapshot);
                prefs.put("project.last",recovery.toString());
                JOptionPane.showMessageDialog(this,"Weight export failed.\n"+GraphArchive.explanation(ex)+"\n\nYour layout, connections and settings were recovered to:\n"+recovery+"\n\nThis recovery file contains no learned weights. The original destination was not replaced.","Layout recovered",JOptionPane.WARNING_MESSAGE);
            }catch(Exception rescue){JOptionPane.showMessageDialog(this,"Save failed: "+GraphArchive.explanation(ex)+"\nLayout recovery also failed: "+GraphArchive.explanation(rescue)+"\nYour current graph is still open.","Save failed",JOptionPane.ERROR_MESSAGE);}
        }
    }
    static double[] savedView(Properties p){
        try{
            double zoom=Double.parseDouble(p.getProperty("view.zoom")),x=Double.parseDouble(p.getProperty("view.x")),y=Double.parseDouble(p.getProperty("view.y"));
            if(!Double.isFinite(zoom)||zoom<=0||zoom>5||!Double.isFinite(x)||!Double.isFinite(y))return null;
            return new double[]{zoom,x,y};
        }catch(RuntimeException ex){return null;}
    }
    void open(JSpinner interval){
        JFileChooser fc=new JFileChooser();String last=prefs.get("project.last","");if(!last.isBlank())fc.setSelectedFile(new File(last));
        if(fc.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        Path path=fc.getSelectedFile().toPath().toAbsolutePath();
        if(engine.audio.recording!=null){JOptionPane.showMessageDialog(this,"Stop recording before opening a different graph.");return;}
        if(!nodes.isEmpty()&&JOptionPane.showConfirmDialog(this,"Replace current graph? Save any changes first.","Open project",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        try{
            LoadedGraph loaded=decodeGraph(GraphArchive.readGraph(path));
            restoreGraph(loaded,path,interval);
            prefs.put("project.last",path.toString());recoveryArmed=true;autosave(false);
        }catch(Exception ex){error(ex);}
    }
    void restoreGraph(LoadedGraph loaded,Path weightSource,JSpinner interval)throws Exception{
        if(autoCondenseBusy)throw new IOException("Compression in progress");
        evolutionTrial=null;evolutionAttempt=-1;evolutionPolicy.clear();if(evolutionToggle!=null)evolutionToggle.setSelected(false);
        autoCondenseEnabled=false;if(autoCondenseToggle!=null)autoCondenseToggle.setSelected(false);autoCondenseStatus.setText("Automatic compression off");autoLastFrame=-1;autoLastAttemptTick=0;smoothedTickMs=0;
        boolean wasRunning=engine.running;restoring=true;engine.pause();
        try{
            String root=engine.root,python=engine.python;
            archiveTask("Restoring project",()->{
                Engine.Worker restored=weightSource==null?null:GraphArchive.restore(weightSource,loaded.properties(),loaded.nodes(),root,python);
                Engine.Worker oldWorker=engine.worker;if(oldWorker!=null)oldWorker.close();
                engine.worker=restored;engine.pythonNodes.clear();engine.localLayers.clear();engine.learningStats.clear();engine.learningPolicies.clear();engine.totalSkippedLearning=0;engine.adaptation=new Engine.Adaptation(0,0,0);
                for(int i=0;i<loaded.nodes().size();i++)if(loaded.properties().containsKey(i+".weightKey"))engine.pythonNodes.add(loaded.nodes().get(i).id());
                engine.localLayers.putAll(GraphArchive.restoreSurfaces(loaded.properties(),loaded.nodes()));
                for(AudioFile audio:engine.wavs.values())audio.close();engine.wavs.clear();for(RawFile f:engine.rawFiles.values())f.close();engine.rawFiles.clear();
                engine.genomes.clear();engine.genomePaths.clear();engine.materials.clear();engine.delayMemory.clear();engine.activityMixers.clear();engine.repeatMemory.clear();engine.repeatStatus=Map.of();
                engine.frame=new Engine.Frame(Map.of(),Map.of(),Map.of(),0,0);engine.publishedStamps=Map.of();engine.ticks=0;engine.globalReward.reset();return null;
            });
            history.clear();redoHistory.clear();historyMuted=true;evolutionPolicy.load(loaded.properties());engine.evolutionHistory=evolutionPolicy.signals();signalAura.clear();nodes.clear();nodes.addAll(loaded.nodes());lockedCables=ConnectionEdits.load(loaded.properties(),loaded.nodes());selectedCable=null;previousWiring=List.of();previousLayout=List.of();previousLocks=Set.of();for(Scope s:pinned.values())instruments.remove(s);pinned.clear();
            int selection=0;try{selection=Integer.parseInt(loaded.properties().getProperty("selected.index","0"));}catch(NumberFormatException ignored){}
            selectOnly(selection>=0&&selection<nodes.size()?nodes.get(selection).id():null);
            interval.setValue(loaded.interval());publish();refreshInspector();double[] view=savedView(loaded.properties());if(view==null)canvas.fit(nodes);else{canvas.zoom=view[0];canvas.ox=view[1];canvas.oy=view[2];canvas.repaint();}
            lastCheckpointTick=-1;lastCheckpointAt=0;
        }catch(Exception ex){engine.running=wasRunning;throw ex;}finally{restoring=false;historyMuted=false;}
    }

    void error(Exception e){if(SwingUtilities.getWindowAncestor(this) instanceof JFrame f)shared.UsageTelemetry.reportFailure(f,"ganglion-action",e);JOptionPane.showMessageDialog(this,e.toString(),"Ganglion",JOptionPane.ERROR_MESSAGE);}
    final class Canvas extends JPanel{
        static final int W=154,H=100;int width(Engine.Node n){return n.width();}int height(Engine.Node n){return n.height();}double zoom=1,ox=0,oy=0;Point last,press,regionEnd;String moving,wire,resizing;Point pointer;boolean panning,regionSelecting,middlePanning,dragged;int gestureButton;Map<String,Engine.Node> moveOrigins=Map.of();Set<String> regionBase=Set.of();
        Canvas(){setBackground(BG);setMinimumSize(new Dimension(100,100));setFocusable(true);getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DELETE"),"deleteCable");getActionMap().put("deleteCable",new AbstractAction(){public void actionPerformed(ActionEvent e){deleteCable();}});getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("L"),"lockCable");getActionMap().put("lockCable",new AbstractAction(){public void actionPerformed(ActionEvent e){toggleCableLock();}});getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ESCAPE"),"clearSelection");getActionMap().put("clearSelection",new AbstractAction(){public void actionPerformed(ActionEvent e){wire=null;choose(null);}});MouseAdapter m=new MouseAdapter(){
            public void mousePressed(MouseEvent e){
                requestFocusInWindow();dragHistory=false;last=press=e.getPoint();dragged=false;gestureButton=e.getButton();moving=null;resizing=null;panning=false;regionSelecting=false;regionEnd=null;middlePanning=false;moveOrigins=Map.of();
                if(SwingUtilities.isMiddleMouseButton(e)){middlePanning=true;panning=true;return;}
                Point2D p=world(e.getPoint());Engine.Node n=hit(p);
                if(SwingUtilities.isRightMouseButton(e)){
                    var edge=n==null?hitCable(p):null;
                    if(edge!=null){wire=null;chooseCable(edge);JPopupMenu menu=new JPopupMenu();JMenuItem lock=new JMenuItem(lockedCables.contains(edge)?"Unlock connection":"Lock connection");lock.addActionListener(a->toggleCableLock());menu.add(lock);
                        JMenu roles=new JMenu("Connection role");for(var role:List.of(GraphFixer.Port.DATA,GraphFixer.Port.REWARD,GraphFixer.Port.MUTATION)){JMenuItem item=new JMenuItem(role.toString());item.setEnabled(!lockedCables.contains(edge)&&GraphConnectivity.changeRole(nodes,edge,role)!=null);item.addActionListener(a->changeCableRole(edge,role));roles.add(item);}menu.add(roles);JMenuItem del=new JMenuItem("Delete connection");del.setEnabled(!lockedCables.contains(edge));del.addActionListener(a->deleteCable());menu.add(del);menu.show(Canvas.this,e.getX(),e.getY());return;}
                    JPopupMenu menu=new JPopupMenu();if(n!=null){JMenuItem remove=new JMenuItem("Remove "+n.kind());remove.addActionListener(a->Ganglion.this.remove(n.id()));menu.add(remove);JMenuItem dis=new JMenuItem("Disconnect input");dis.addActionListener(a->replace(n.wire(null).extras(List.of())));menu.add(dis);}
                    else for(String[] group:NODE_GROUPS){JMenu sub=new JMenu(group[0]);for(int i=1;i<group.length;i++){String kind=group[i];JMenuItem item=new JMenuItem(displayKind(kind));item.addActionListener(a->addNodeAt(kind,p));sub.add(item);}menu.add(sub);}menu.show(Canvas.this,e.getX(),e.getY());return;
                }
                if(!SwingUtilities.isLeftMouseButton(e))return;
                if(e.isShiftDown()){wire=null;regionSelecting=true;regionBase=new LinkedHashSet<>(selectedNodes);regionEnd=press;repaint();return;}
                if(e.getClickCount()==2&&n!=null&&!port(p,n,false)){choose(n.id());if(n.kind().equals("Conv2D"))openPreview(n.id());else focusNode(n);return;}
                if(n!=null&&wire!=null&&(learningPort(p,n)!=0||port(p,n,true))){connect(n,p);repaint();return;}
                if(n!=null&&resizeHit(p,n)){wire=null;choose(n.id());resizing=n.id();return;}
                if(n!=null&&port(p,n,false)){wire=n.id();pointer=e.getPoint();repaint();return;}
                wire=null;
                if(n!=null){if(!selectedNodes.contains(n.id()))choose(n.id());moving=n.id();var origins=new LinkedHashMap<String,Engine.Node>();for(var a:nodes)if(selectedNodes.contains(a.id()))origins.put(a.id(),a);moveOrigins=origins;}
                else panning=true;
                repaint();
            }
            public void mouseDragged(MouseEvent e){
                if(last==null||gestureButton==MouseEvent.BUTTON3)return;
                if(press.distance(e.getPoint())>=4)dragged=true;
                if(regionSelecting){regionEnd=e.getPoint();}
                else if(panning){ox+=e.getX()-last.x;oy+=e.getY()-last.y;}
                else if(resizing!=null){Engine.Node n=find(resizing);if(n!=null){Point2D p=world(e.getPoint());replace(n.resize((int)Math.round(p.getX()-n.x()),(int)Math.round(p.getY()-n.y())));recoveryArmed=true;}}
                else if(wire!=null){pointer=e.getPoint();}
                else if(moving!=null){int dx=(int)Math.round((e.getX()-press.x)/zoom),dy=(int)Math.round((e.getY()-press.y)/zoom);for(int i=0;i<nodes.size();i++){var n=nodes.get(i);var origin=moveOrigins.get(n.id());if(origin!=null)nodes.set(i,n.move(origin.x()+dx,origin.y()+dy));}publish();recoveryArmed=true;}
                last=e.getPoint();repaint();
            }
            public void mouseReleased(MouseEvent e){
                if(e.getButton()!=gestureButton)return;
                if(middlePanning){middlePanning=false;}
                else if(gestureButton==MouseEvent.BUTTON1){
                    Point2D p=world(e.getPoint());Engine.Node n=hit(p);
                    if(regionSelecting){if(dragged){var chosen=new LinkedHashSet<>(regionBase);Rectangle2D area=regionBounds(press,e.getPoint());for(var a:nodes)if(area.intersects(a.x(),a.y(),a.width(),a.height()))chosen.add(a.id());chooseNodes(chosen);}else if(n!=null)toggleNode(n.id());}
                    else if(wire!=null){if(n!=null&&(learningPort(p,n)!=0||port(p,n,true)))connect(n,p);}
                    else if(panning&&!dragged){var edge=hitCable(p);if(edge!=null)chooseCable(edge);else choose(null);}
                }
                moving=null;resizing=null;panning=false;regionSelecting=false;regionEnd=null;dragHistory=false;last=null;press=null;moveOrigins=Map.of();gestureButton=0;repaint();
            }
            public void mouseMoved(MouseEvent e){Point2D p=world(e.getPoint());Engine.Node n=hit(p);setCursor(Cursor.getPredefinedCursor(n!=null&&resizeHit(p,n)?Cursor.SE_RESIZE_CURSOR:n==null&&hitCable(p)!=null?Cursor.HAND_CURSOR:Cursor.DEFAULT_CURSOR));if(wire!=null){pointer=e.getPoint();repaint();}}
            public void mouseWheelMoved(MouseWheelEvent e){Point2D p=world(e.getPoint());double next=zoom*Math.pow(1.12,-e.getPreciseWheelRotation());double floor=Math.min(zoom,minimumZoomPercent/100);zoom=Math.max(Math.max(Double.MIN_NORMAL,floor),Math.min(2.5,next));ox=e.getX()-p.getX()*zoom;oy=e.getY()-p.getY()*zoom;repaint();}
        };addMouseListener(m);addMouseMotionListener(m);addMouseWheelListener(m);}
        Rectangle2D regionBounds(Point a,Point b){Point2D p=world(a),q=world(b);return new Rectangle2D.Double(Math.min(p.getX(),q.getX()),Math.min(p.getY(),q.getY()),Math.abs(p.getX()-q.getX()),Math.abs(p.getY()-q.getY()));}
        void fit(List<Engine.Node> patch){
            if(patch.isEmpty()||getWidth()<1||getHeight()<1)return;
            int left=patch.stream().mapToInt(Engine.Node::x).min().orElse(0),top=patch.stream().mapToInt(Engine.Node::y).min().orElse(0);
            int right=patch.stream().mapToInt(n->n.x()+width(n)).max().orElse(left+W),bottom=patch.stream().mapToInt(n->n.y()+height(n)).max().orElse(top+H);
            zoom=Math.max(Double.MIN_NORMAL,Math.min(1.2,Math.min(Math.max(1,getWidth()-40.0)/Math.max(1.0,(double)right-left),Math.max(1,getHeight()-50.0)/Math.max(1.0,(double)bottom-top))));
            ox=(getWidth()-(right-left)*zoom)/2-left*zoom;oy=(getHeight()-(bottom-top)*zoom)/2-top*zoom;repaint();
        }
        Point2D world(Point p){return new Point2D.Double((p.x-ox)/zoom,(p.y-oy)/zoom);}
        Engine.Node hit(Point2D p){for(int i=nodes.size()-1;i>=0;i--){Engine.Node n=nodes.get(i);if(new Rectangle(n.x()-10,n.y(),width(n)+20,height(n)).contains(p))return n;}return null;}
        void connect(Engine.Node n,Point2D p){int role=learningPort(p,n);Engine.Node supplier=find(wire);String ref=supplier!=null&&Engine.providesFunction(supplier.kind())&&(supplier.kind().equals("Keflex")||supplier.input()==null)?wire:Engine.signal(wire);if(role!=0)Ganglion.this.wireLearning(ref,n.id(),role==1);else Ganglion.this.wire(wire,n.id());wire=null;}
        int learningPort(Point2D p,Engine.Node n){if(!detailedNode(n,zoom)||!Engine.trainable(n.kind()))return 0;if(p.distance(n.x(),n.y()+106)<12)return 1;if(p.distance(n.x(),n.y()+135)<12)return 2;return 0;}
        boolean port(Point2D p,Engine.Node n,boolean input){return detailedNode(n,zoom)&&(!input||!source(n.kind()))&&p.distance(n.x()+(input?0:width(n)),n.y()+44)<14;}
        boolean resizeHit(Point2D p,Engine.Node n){if(!detailedNode(n,zoom))return false;double size=Math.max(14,10/zoom);return p.getX()>=n.x()+width(n)-size&&p.getY()>=n.y()+height(n)-size;}
        CubicCurve2D curve(ConnectionEdits.Cable edge,Map<String,Engine.Node> index){Engine.Node a=index.get(edge.source()),b=index.get(edge.dest());if(a==null||b==null)return null;double x=a.x()+width(a),y=a.y()+44,xx=b.x(),yy=b.y()+switch(edge.port()){case DATA->44;case REWARD->106;case MUTATION->135;};double bend=Math.max(35,Math.abs(xx-x)*.45),offset=edge.occurrence()*20;return new CubicCurve2D.Double(x,y,x+bend,y+offset,xx-bend,yy+offset,xx,yy);}
        ConnectionEdits.Cable hitCable(Point2D p){Map<String,Engine.Node> index=GraphFixer.index(nodes);ConnectionEdits.Cable best=null;double dist=7/zoom;for(var c:ConnectionEdits.cables(nodes)){var path=curve(c,index);if(path==null)continue;PathIterator it=path.getPathIterator(null,Math.max(.5,2/zoom));double[] xy=new double[6];double x=0,y=0;while(!it.isDone()){int type=it.currentSegment(xy);if(type==PathIterator.SEG_LINETO){double d=Line2D.ptSegDist(x,y,xy[0],xy[1],p.getX(),p.getY());if(d<dist){dist=d;best=c;}}x=xy[0];y=xy[1];it.next();}}return best;}
        void drawCable(Graphics2D g,ConnectionEdits.Cable edge,Map<String,Engine.Node> index){var path=curve(edge,index);if(path==null)return;boolean chosen=edge.equals(selectedCable),locked=lockedCables.contains(edge);Color c=switch(edge.port()){case DATA->color(index.get(edge.source()).kind());case REWARD->PINK;case MUTATION->MINT;};if(chosen){g.setColor(Color.WHITE);g.setStroke(new BasicStroke(6f));g.draw(path);}g.setColor(c);g.setStroke(new BasicStroke(locked?3.6f:2f));g.draw(path);if(locked){double x=(path.getX1()+3*path.getCtrlX1()+3*path.getCtrlX2()+path.getX2())/8,y=(path.getY1()+3*path.getCtrlY1()+3*path.getCtrlY2()+path.getY2())/8;double size=Math.max(9,9/zoom);g.setColor(BG);g.fill(new RoundRectangle2D.Double(x-size,y-size,size*2,size*2,5,5));g.setColor(GOLD);g.setStroke(new BasicStroke((float)Math.max(1,1/zoom)));g.draw(new Arc2D.Double(x-size*.43,y-size*.65,size*.86,size*.8,0,180,Arc2D.OPEN));g.fill(new RoundRectangle2D.Double(x-size*.55,y-size*.08,size*1.1,size*.8,2,2));}}
        void compactMonitor(Graphics2D g,Engine.Node n,Engine.Frame f,Color color){
            float[] v=f.values().get(n.id());if(v==null)v=f.callableOutputs().get(n.id());if(v==null||v.length==0)return;
            // Draw in screen pixels, not world coordinates: the preview gets the full
            // available box and waveforms use only as many samples as can be seen.
            Graphics2D preview=(Graphics2D)g.create();preview.scale(1/zoom,1/zoom);
            double x=n.x()*zoom,y=n.y()*zoom,w=width(n)*zoom,h=height(n)*zoom;
            int pad=Math.min(3,(int)(Math.min(w,h)*.08));
            int px=(int)Math.round(x)+pad,py=(int)Math.round(y)+pad,pw=Math.max(1,(int)Math.round(w)-2*pad),ph=Math.max(1,(int)Math.round(h)-2*pad);
            int[] shape=f.shapes().get(n.id());
            if(n.kind().equals("Conv2D"))SurfaceArt.draw(preview,surfaceImage(n,v,shape,pw,ph),SurfaceArt.config(n),px,py,pw,ph);
            else if(pw>=2&&ph>=4)plot(preview,v,px,py,pw,ph,color);
            else{preview.setColor(color);preview.fillRect(px,py,pw,ph);}
            preview.dispose();
        }
        void cable(Graphics2D g,double x,double y,double a,double b,Color c){double bend=Math.max(35,Math.abs(a-x)*.45);g.setColor(c);g.setStroke(new BasicStroke(2f));g.draw(new CubicCurve2D.Double(x,y,x+bend,y,a-bend,b,a,b));}
        protected void paintComponent(Graphics graphics){long paintStart=System.nanoTime();super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.translate(ox,oy);g.scale(zoom,zoom);g.setColor(new Color(0x2b3545));int spacing=20*Math.max(1,(int)Math.ceil(12/(20*zoom)));if(zoom>=.30){int sx=(int)Math.floor(-ox/zoom/spacing)*spacing,sy=(int)Math.floor(-oy/zoom/spacing)*spacing;g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_OFF);for(int x=sx;x<sx+getWidth()/zoom+spacing;x+=spacing)for(int y=sy;y<sy+getHeight()/zoom+spacing;y+=spacing)g.fillRect(x,y,2,2);g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);}
            Engine.Frame f=engine.frame;long auraNow=System.nanoTime();
            if(showSignalAura){
                ArrayList<SignalAura.Emitter> emitters=new ArrayList<>();
                long hold=(long)(Math.max(3000,Math.max(engine.interval,f.millis())*4)*1e6);
                for(Engine.Node n:nodes){
                    float[] values=f.values().get(n.id());if(values==null)values=f.callableOutputs().get(n.id());
                    SignalAura.State state=signalAura.state(n.id());state.observe(values,engine.running&&!f.errors().containsKey(n.id()),auraNow,hold);
                }
                double exposure=signalAura.calibrate(auraNow,auraSensitivity);
                for(Engine.Node n:nodes){
                    double x=ox+(n.x()+width(n)/2.0)*zoom,y=oy+(n.y()+height(n)/2.0)*zoom;
                    double radius=Math.max(SignalAura.SCREEN_RADIUS,Math.hypot(width(n),height(n))*.70*zoom);
                    if(x+radius<0||x-radius>getWidth()||y+radius<0||y-radius>getHeight())continue;
                    SignalAura.State state=signalAura.state(n.id());state.colorize(exposure,auraNow);
                    emitters.add(new SignalAura.Emitter(state,x,y,radius));
                }
                // Field is drawn in screen coordinates: zooming out does not shrink the heatmap.
                boolean changed=heatWidth!=getWidth()||heatHeight!=getHeight()||heatZoom!=zoom||heatX!=ox||heatY!=oy;
                if(changed||auraNow-lastHeatmap>=100_000_000L){lastHeatmap=auraNow;heatWidth=getWidth();heatHeight=getHeight();heatZoom=zoom;heatX=ox;heatY=oy;int aw=heatWidth,ah=heatHeight;var snapshot=new ArrayList<SignalAura.Emitter>();for(var e:emitters){var state=new SignalAura.State();state.profile=e.state().profile;state.available=e.state().available;state.level=e.state().level;state.pulses.addAll(e.state().pulses);snapshot.add(new SignalAura.Emitter(state,e.x(),e.y(),e.radius()));}previewRenderer.submit("aura",()->{long start=System.nanoTime();auraImage=new SignalAura.Heatmap().render(snapshot,aw,ah,auraNow);engine.auraRenderMs=(System.nanoTime()-start)/1e6;});}
                Graphics2D field=(Graphics2D)graphics.create();field.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);if(auraImage!=null)field.drawImage(auraImage,0,0,getWidth(),getHeight(),null);field.dispose();
            }
            Map<String,Engine.Node> cableIndex=GraphFixer.index(nodes);for(var edge:ConnectionEdits.cables(nodes))if(!edge.equals(selectedCable))drawCable(g,edge,cableIndex);if(selectedCable!=null)drawCable(g,selectedCable,cableIndex);
            if(wire!=null&&pointer!=null){Engine.Node a=find(wire);Point2D p=world(pointer);if(a!=null)cable(g,a.x()+width(a),a.y()+44,p.getX(),p.getY(),TEAL);}
            for(Engine.Node n:nodes){if(n.x()*zoom+ox>getWidth()+12|| (n.x()+width(n))*zoom+ox< -12||n.y()*zoom+oy>getHeight()+12||(n.y()+height(n))*zoom+oy< -12)continue;Color c=color(n.kind());boolean active=selectedNodes.contains(n.id());SignalAura.State aura=showSignalAura?signalAura.states.get(n.id()):null;g.setColor(aura==null?PANEL:SignalAura.body(PANEL,aura));g.fillRoundRect(n.x(),n.y(),width(n),height(n),12,12);g.setColor(active?c:aura==null?EDGE:SignalAura.blend(EDGE,SignalAura.activityColor(aura.level),.25+.60*aura.level));g.setStroke(new BasicStroke((float)(active?Math.max(2,1.8/zoom):1)));g.drawRoundRect(n.x(),n.y(),width(n),height(n),12,12);g.setColor(c);g.fillRoundRect(n.x()+1,n.y()+1,width(n)-2,4,4,4);if(!detailedNode(n,zoom)){if(monitorVisible(n,zoom,monitorPixels))compactMonitor(g,n,f,c);continue;}g.setFont(new Font("Dialog",Font.BOLD,13));g.setColor(INK);g.drawString("#"+(nodes.indexOf(n)+1)+" "+displayKind(n.kind()),n.x()+12,n.y()+23);g.setFont(new Font("Dialog",Font.PLAIN,10));g.setColor(MUTED);g.drawString(keras(n.kind())?Integer.toString(n.units())+" units":n.kind().equals("Keflex")?(Engine.randomMaterial(n.file())?"random file ƒ":"file interpreter"):n.kind().equals("Observe")?(f.values().containsKey(n.id())?f.values().get(n.id()).length+" values · pass-through":"Inherits input"):Set.of("Microphone","Webcam","Sine","WAV").contains(n.kind())&&n.input()==null?(48000*engine.interval/1000)+" samples · 48 kHz":n.kind().equals("Audio Fit")?"Tensor → playable audio":n.kind().equals("Audio Mix")?"Mix channels":n.kind().equals("Mixer")?(n.input()==null?0:1+n.extraInputs().size())+" inputs · auto-sonify":n.kind().equals("RMS")?"Scalar RMS":n.kind().equals("Gain")?n.units()+"% gain":n.kind().equals("Delay")?(DelayMemory.blocks(n,engine.interval)*engine.interval)+" ms delay":n.kind().equals("Repeat")?String.format(Locale.ROOT,"%.2f s × %d",RepeatMemory.Config.parse(n.file()).millis()/1000.0,RepeatMemory.Config.parse(n.file()).repeats()):n.units()+" samples",n.x()+12,n.y()+38);
                g.setColor(c);if(!source(n.kind()))g.fillOval(n.x()-5,n.y()+39,10,10);g.fillOval(n.x()+width(n)-5,n.y()+39,10,10);
                float[] v=f.values().get(n.id());if(v==null)v=f.callableOutputs().get(n.id());if(!monitorVisible(n,zoom,monitorPixels)){}else if(v!=null){if(n.kind().equals("Conv2D"))SurfaceArt.draw(g,surfaceImage(n,v,f.shapes().get(n.id()),(int)Math.ceil((width(n)-24)*zoom),(int)Math.ceil((height(n)-169)*zoom)),SurfaceArt.config(n),n.x()+12,n.y()+155,width(n)-24,height(n)-169);else {int top=Engine.trainable(n.kind())&&height(n)>195?153:51;int ph=top==153?height(n)-top-14:Engine.trainable(n.kind())||Engine.providesFunction(n.kind())?38:height(n)-65;plot(g,v,n.x()+10,n.y()+top,width(n)-20,ph,c);}}else{g.setColor(f.errors().containsKey(n.id())?RED:MUTED);g.drawString(f.errors().containsKey(n.id())?"! See inspector":Engine.providesFunction(n.kind())?"Callable ƒ":"Waiting",n.x()+12,n.y()+75);}
                if(Engine.trainable(n.kind())){g.setColor(PINK);g.fillOval(n.x()-5,n.y()+101,10,10);g.drawString("R  Reward",n.x()+9,n.y()+110);g.setColor(MINT);g.fillOval(n.x()-5,n.y()+130,10,10);g.drawString("M  Mutation",n.x()+9,n.y()+139);Engine.LearningStats s=engine.learningStats.get(n.id());if(n.learning().enabled()){g.drawString(s==null?"Learn":s.accepted()+"/"+s.trials(),n.x()+105,n.y()+139);}}g.setColor(active?INK:MUTED);g.setStroke(new BasicStroke(1.3f));int rx=n.x()+width(n)-4,ry=n.y()+height(n)-4;g.drawLine(rx-12,ry,rx,ry-12);g.drawLine(rx-6,ry,rx,ry-6);}
            g.dispose();Graphics2D hud=(Graphics2D)graphics.create();if(regionSelecting&&press!=null&&regionEnd!=null){int x=Math.min(press.x,regionEnd.x),y=Math.min(press.y,regionEnd.y),w=Math.abs(press.x-regionEnd.x),h=Math.abs(press.y-regionEnd.y);hud.setColor(new Color(110,170,255,45));hud.fillRect(x,y,w,h);hud.setColor(new Color(130,190,255));hud.drawRect(x,y,w,h);}hud.setColor(MUTED);hud.drawString(String.format(Locale.ROOT,"%.4g%%  •  wheel zoom · drag pan · Shift select · F2 fit",zoom*100),12,getHeight()-12);hud.dispose();engine.renderMs=(System.nanoTime()-paintStart)/1e6;engine.artRenderMs=previewRenderer.imageMs;}
    }
    static void plot(Graphics2D g,float[] v,int x,int y,int w,int h,Color c){if(v.length==0||w<2||h<2)return;g.setColor(new Color(0x111722));g.fillRoundRect(x,y,w,h,6,6);float max=1e-6f;int sampled=Math.min(v.length,Math.max(1,w*2));for(int i=0;i<sampled;i++)max=Math.max(max,Math.abs(v[(int)((long)i*v.length/sampled)]));g.setColor(EDGE);g.drawLine(x,y+h/2,x+w,y+h/2);g.setColor(c);g.setStroke(new BasicStroke(1.2f));Path2D p=new Path2D.Double();int count=Math.min(v.length,w*2);for(int i=0;i<count;i++){float val=v[(int)((long)i*v.length/count)];double px=x+i*(w-1.0)/Math.max(1,count-1),py=y+h/2.0-val/max*(h/2.0-2);if(i==0)p.moveTo(px,py);else p.lineTo(px,py);}if(count==1)g.fillOval(x+w/2,(int)(y+h/2.0-v[0]/max*(h/2.0-2)),4,4);else g.draw(p);}
    final class Scope extends JPanel{
        final String id;Scope(String id){this.id=id;setBackground(BG);}
        protected void paintComponent(Graphics graphics){super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);String key=id==null?selected:id;Engine.Node n=find(key);Engine.Frame f=engine.frame;float[] v=key==null?null:f.values().get(key);g.setColor(INK);g.setFont(new Font("Dialog",Font.BOLD,14));g.drawString(n==null?"No node selected":n.kind()+" · live tensor",12,22);if(v!=null){if(n!=null&&n.kind().equals("Conv2D"))SurfaceArt.draw(g,previewRenderer.preview(n.id()+"#scope",v,f.shapes().get(key),SurfaceArt.config(n),getWidth()-24,Math.max(25,getHeight()-60)),SurfaceArt.config(n),12,34,getWidth()-24,Math.max(25,getHeight()-60));else plot(g,v,12,34,getWidth()-24,Math.max(25,getHeight()/2-32),n==null?TEAL:color(n.kind()));int top=getHeight()/2+8,h=getHeight()-top-24,w=getWidth()-24;if(n!=null&&n.kind().equals("Conv2D")){g.setColor(MUTED);g.drawString(Arrays.toString(f.shapes().get(key))+" · "+SurfaceArt.config(n).mode(),12,getHeight()-7);}else if(h>5&&w>5){int cols=Math.max(1,w/6),rows=Math.max(1,h/6),count=Math.min(v.length,cols*rows);float max=1e-6f;for(float x:v)max=Math.max(max,Math.abs(x));for(int i=0;i<count;i++){float a=v[i]/max;g.setColor(a<0?new Color(0.30f,0.26f+0.35f*Math.abs(a),0.7f):new Color(0.10f,0.25f+0.65f*a,0.35f+0.4f*a));g.fillRect(12+i%cols*6,top+i/cols*6,5,5);}g.setColor(MUTED);g.drawString(Arrays.toString(f.shapes().get(key))+" · "+v.length+" values",12,getHeight()-7);}}else{g.setColor(MUTED);g.drawString("Run the graph to observe output",12,48);}g.dispose();}
    }
    static void theme(){try{UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());}catch(Exception ignored){}for(String k:List.of("Panel.background","control","ScrollPane.background","Viewport.background","TabbedPane.background","PopupMenu.background","MenuItem.background","OptionPane.background","TextField.background","ComboBox.background","Spinner.background","CheckBox.background","List.background"))UIManager.put(k,PANEL);for(String k:List.of("Label.foreground","Button.foreground","TextField.foreground","TextField.caretForeground","ComboBox.foreground","TabbedPane.foreground","MenuItem.foreground","CheckBox.foreground","OptionPane.messageForeground","List.foreground"))UIManager.put(k,INK);UIManager.put("TabbedPane.selected",EDGE);}
    private static JFrame window;
    public static void main(String[] args){SwingUtilities.invokeLater(Ganglion::openWindow);}
    public static void openWindow(){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(Ganglion::openWindow);return;}
        if(window!=null&&window.isDisplayable()){window.setExtendedState(window.getExtendedState()&~Frame.ICONIFIED);window.toFront();return;}
        shared.Theme.install();
        Ganglion app=new Ganglion();JFrame f=new JFrame("Ganglion | Neural patchwork");window=f;
        f.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);f.setContentPane(app);
        f.setSize(1250,760);f.setMinimumSize(new Dimension(780,480));f.setLocationRelativeTo(null);
        f.addWindowListener(new WindowAdapter(){
            public void windowClosing(WindowEvent e){app.closeSession();}
            public void windowClosed(WindowEvent e){if(window==f)window=null;}
        });
        shared.UsageTelemetry.register(f);f.setVisible(true);app.startRecovery(app.blockInterval);
    }
}
