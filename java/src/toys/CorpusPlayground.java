package toys;

import shared.NativeToy;
import capabilities.NativeCorpusSession;
import capabilities.NativeLatestWork;
import capabilities.KnowledgeSearch;
import capabilities.OxygenKnowledge;
import shared.Theme;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

public final class CorpusPlayground {
    private static final Color BG = new Color(18,24,29), SURFACE = new Color(25,33,39),
            INSET = new Color(20,28,34), BORDER = new Color(48,61,69),
            TEXT = new Color(232,237,235), MUTED = new Color(151,171,173),
            MINT = new Color(159,217,192), GOLD = new Color(224,194,137);
    private final NativeToy toy = new NativeToy("Corpus / Text Repository");
    private final NativeCorpusSession corpus = new NativeCorpusSession();
    private OxygenKnowledge oxygen;
    private final JLabel searchMode=label("Playground index",12,MINT,true);
    private final JButton backend=action("Chatterbox…",false,this::chooseBackend);
    private final JButton localBackend=action("Playground index",false,()->selectBackend(null));
    private final JLabel files = metricValue(), passages = metricValue(), size = metricValue();
    private final JLabel scanState = label("Ready to collect", 13, MINT, true);
    private final JLabel scanDetail = label("Choose a folder or file to begin.", 12, MUTED, false);
    private final JLabel scanPath = label(" ", 11, MUTED, false);
    private final JLabel resultCount = label("Your collection", 13, MUTED, false);
    private final JLabel documentTitle = label("A place for your words.", 25, TEXT, true);
    private final JTextArea provenance = new JTextArea(2, 20);
    private final JTextField query = new JTextField();
    private final DefaultListModel<Map<?,?>> results = new DefaultListModel<>();
    private final JList<Map<?,?>> list = new JList<>(results);
    private final JTextPane reader = new JTextPane();
    private final DefaultListModel<String> sources = new DefaultListModel<>();
    private final JList<String> roots = new JList<>(sources);
    private final JProgressBar activity = new JProgressBar();
    private final JButton add = action("Add folder / file", true, this::choose);
    private final JButton rescan = action("Rescan", false, this::rescan);
    private final JButton forget = action("Forget", false, this::forget);
    private final JButton optimize = action("Optimize index", false, this::optimize);
    private final JButton stop = action("Stop scan", false, this::stopScan);
    private final JButton copy = action("Copy text", false, () -> reader.copy());
    private final JButton source = action("Open source", false, this::openSource);
    private final Timer poll = new Timer(800,e->poll());
    private boolean scanning,refreshPending;
    // Three independent NativeLatestWork queues: one per operation type.
    // Each ensures only the latest request is processed; stale results never overwrite latest.
    private final NativeLatestWork searchQueue = new NativeLatestWork();
    private final NativeLatestWork readQueue = new NativeLatestWork();
    private String queuedQuery;
    private volatile long searchVersion;
    private final Timer searchTimer=new Timer(100,e->flushSearch());
    private String selectedPath;
    private Map<?,?> displayed;
    private volatile long readVersion;
    private boolean replacingResults;
    private boolean pendingRead;
    private final Timer selectionTimer = new Timer(150,e->flushRead());

    public static void main(String[] args){SwingUtilities.invokeLater(CorpusPlayground::show);}
    public static void show(){Theme.install();new CorpusPlayground().build();}

    private static JLabel label(String text,int point,Color color,boolean bold){
        JLabel l=new JLabel(text);l.setForeground(color);
        l.setFont(new Font(Font.SANS_SERIF,bold?Font.BOLD:Font.PLAIN,point));return l;
    }
    private static JLabel metricValue(){return label("—",25,TEXT,true);}
    private static JPanel vertical(){JPanel p=new JPanel();p.setOpaque(false);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));return p;}
    private static JPanel surface(int pad){
        JPanel p=new JPanel(new BorderLayout(10,10));p.setBackground(SURFACE);
        p.setBorder(BorderFactory.createCompoundBorder(new LineBorder(BORDER,1,true),new EmptyBorder(pad,pad,pad,pad)));return p;
    }
    private static JPanel row(){JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,7,0));p.setOpaque(false);return p;}
    private static JButton action(String name,boolean primary,Runnable task){
        JButton b=new JButton(name){
            @Override protected void paintComponent(Graphics g){
                Graphics2D p=(Graphics2D)g.create();p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                Color fill=!isEnabled()?SURFACE:primary?(getModel().isRollover()?new Color(185,235,211):MINT):
                    (getModel().isRollover()?new Color(43,57,63):INSET);
                p.setColor(fill);p.fillRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);
                p.setColor(isFocusOwner()?GOLD:BORDER);p.drawRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);
                p.setFont(getFont());FontMetrics fm=p.getFontMetrics();
                p.setColor(!isEnabled()?MUTED:primary?new Color(17,42,35):TEXT);
                p.drawString(getText(),(getWidth()-fm.stringWidth(getText()))/2,(getHeight()-fm.getHeight())/2+fm.getAscent());
                p.dispose();
            }
        };
        b.setFont(new Font(Font.SANS_SERIF,Font.BOLD,12));b.setBorder(new EmptyBorder(10,14,10,14));
        b.setContentAreaFilled(false);b.setBorderPainted(false);b.setOpaque(false);b.setRolloverEnabled(true);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));b.addActionListener(e->task.run());return b;
    }
    private static JScrollPane scroll(Component c){
        JScrollPane s=new JScrollPane(c);s.setBorder(null);s.getViewport().setBackground(INSET);
        s.getVerticalScrollBar().setUnitIncrement(20);return s;
    }
    private static String str(Map<?,?> m,String key){Object v=m.get(key);return v==null?"":String.valueOf(v);}
    private static String escaped(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");}
    private static String shorten(String s,int max){return s.length()>max?s.substring(0,max-1)+"…":s;}
    private static String filename(String path){return new File(path).getName();}
    private static String title(Map<?,?> m){
        if(m.containsKey("vault_id"))return str(m,"path");
        String[] parts=str(m,"locator").split(" \\| ",4);
        return parts.length>=4?parts[1]:filename(str(m,"source"));
    }
    private static String role(Map<?,?> m){
        if(m.containsKey("vault_id"))return "CHATTERBOX";
        String locator=str(m,"locator");
        return locator.contains("(user)")?"YOU":locator.contains("(assistant)")?"ASSISTANT":"DOCUMENT";
    }
    private static String humanBytes(long n){
        if(n<1024)return n+" B";double v=n;String[] units={"B","KiB","MiB","GiB","TiB"};int i=0;
        while(v>=1024&&i<units.length-1){v/=1024;i++;}
        return String.format(java.util.Locale.ROOT,"%.1f %s",v,units[i]);
    }
    private static JPanel metric(String name,JLabel value){
        JPanel p=surface(13);p.add(label(name,11,MUTED,true),BorderLayout.NORTH);p.add(value,BorderLayout.CENTER);return p;
    }
    private void stats(){if(!toy.ready()){refreshPending=true;poll.start();return;}refreshPending=false;toy.use("Inspecting repository…",corpus.repository::stats,r->showStats((Map<?,?>)r));}
    private void showStats(Map<?,?> m){
        files.setText(String.format("%,d",((Number)m.get("files")).longValue()));
        passages.setText(String.format("%,d",((Number)m.get("passages")).longValue()));
        size.setText(humanBytes(((Number)m.get("source_bytes")).longValue()));
        size.setToolTipText("Original source bytes; index: "+str(m,"database"));
        String prior=roots.getSelectedValue();sources.clear();
        for(Object item:(List<?>)m.get("roots"))sources.addElement(str((Map<?,?>)item,"root"));
        if(prior!=null)roots.setSelectedValue(prior,true);
        if(roots.getSelectedIndex()<0&&!sources.isEmpty())roots.setSelectedIndex(0);
        if(sources.isEmpty())roots.setToolTipText("Add a folder to build your collection.");
        updateActions();
    }
    private void updateActions(){
        boolean chosen=roots.getSelectedIndex()>=0;
        add.setEnabled(!scanning);rescan.setEnabled(chosen&&!scanning);forget.setEnabled(chosen&&!scanning);optimize.setEnabled(!scanning);
        stop.setEnabled(scanning);activity.setIndeterminate(scanning);
        source.setEnabled(selectedPath!=null);copy.setEnabled(displayed!=null);
    }
    private void scan(String path){
        try{showProgress(corpus.start(path));poll.start();}
        catch(RuntimeException e){toy.status.setText("Cannot start scan: "+e.getMessage());}
    }
    private void optimize(){
        try{showProgress(corpus.optimize());poll.start();}
        catch(RuntimeException e){toy.status.setText("Cannot optimize: "+e.getMessage());}
    }
    private void choose(){
        if(!toy.ready())return;
        JFileChooser c=new JFileChooser();c.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        c.setDialogTitle("Choose a folder, document or conversation export");
        if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION)scan(c.getSelectedFile().getAbsolutePath());
    }
    private void rescan(){String root=roots.getSelectedValue();if(root!=null)scan(root);}
    private void stopScan(){corpus.stop();scanState.setText("Stopping safely…");}
    private void poll(){
        // Progress is a volatile immutable map; no worker or disk operation.
        if(scanning)showProgress(corpus.progress());
        else if(refreshPending&&toy.ready())stats();
        if(!scanning&&!refreshPending)poll.stop();
    }
    private void showProgress(Map<?,?> m){
        scanning=Boolean.TRUE.equals(m.get("running"));
        String outcome=str(m,"outcome");
        scanState.setText(scanning?("optimize".equals(str(m,"mode"))?"Optimizing existing index…":"Collecting text…"):switch(outcome){case "complete"->"Scan complete";case "failed"->"Scan failed";case "cancelled"->"Scan stopped";default->"Ready";});
        scanState.setForeground(outcome.equals("failed")?GOLD:MINT);
        scanDetail.setText(str(m,"indexed")+" indexed  ·  "+str(m,"unchanged")+" unchanged  ·  "+str(m,"errors")+" errors  ·  "+str(m,"skipped")+" skipped");
        String current=str(m,"current"), error=str(m,"last_error");
        scanPath.setText(shorten(!current.isEmpty()?current:!error.isEmpty()?error:" ",42));
        scanPath.setToolTipText("<html>"+escaped(current)+"<br>"+escaped(error)+"</html>");
        updateActions();
        if(!scanning){stats();if(!refreshPending)poll.stop();}
    }
    private void chooseBackend(){
        toy.use("Finding running Chatterbox sessions…",()->OxygenKnowledge.discover(OxygenKnowledge.sessionRoot()),sessions->{
            if(sessions.isEmpty()){toy.status.setText("No running local Oxygen session. Open Chatterbox and start your vault first.");return;}
            Object chosen=JOptionPane.showInputDialog(toy.frame,"Choose the existing vault to search (read-only).",
                "Chatterbox search",JOptionPane.PLAIN_MESSAGE,null,sessions.toArray(),sessions.get(0));
            if(chosen instanceof OxygenKnowledge.Session session)
                toy.use("Connecting to selected Chatterbox vault…",()->OxygenKnowledge.connect(session,()->false),this::selectBackend);
        });
    }
    private void selectBackend(OxygenKnowledge next){
        oxygen=next;searchMode.setText(next==null?"Playground index":"Chatterbox vault · read-only");
        query.setToolTipText(next==null?"Search words or quoted phrases. Empty search shows recent passages.":"Chatterbox lexical search; enter words. No import or write access.");
        replacingResults=true;try{results.clear();}finally{replacingResults=false;}
        showEmpty("Search source changed","Enter a query to search the selected index.");
        search();
    }
    private record SearchResult(List<Map<String,Object>> rows,long elapsedMs){}
    private void search(){
        queuedQuery=query.getText().trim();searchVersion++;readVersion++;pendingRead=false;selectionTimer.stop();
        flushSearch();
    }
    private void flushSearch(){
        if(queuedQuery==null){searchTimer.stop();return;}
        if(!toy.ready()){searchTimer.start();return;}
        searchTimer.stop();String q=queuedQuery;queuedQuery=null;long version=searchVersion;
        KnowledgeSearch selected=oxygen==null?corpus.repository:oxygen;
        // Use searchQueue for cancellable search; stale results are discarded by version check.
        searchQueue.submit(() -> {
            long start=System.nanoTime();
            try{
                var rows=selected.search(q,40,()->version!=searchVersion);
                return new SearchResult(rows,(System.nanoTime()-start)/1_000_000);
            }catch(CancellationException ignored){
                return new SearchResult(List.of(),(System.nanoTime()-start)/1_000_000);
            }
        }, r -> {
            if(version!=searchVersion)return;
            SwingUtilities.invokeLater(() -> {
                if(version!=searchVersion)return;
                readVersion++;pendingRead=false;selectionTimer.stop();replacingResults=true;
                try{
                    results.clear();for(Map<String,Object> item:r.rows())results.addElement(item);
                }finally{replacingResults=false;}
                resultCount.setText(results.size()+(results.size()==40?"+":"")+(q.isEmpty()&&!(selected instanceof OxygenKnowledge)?" recent passages":" matching passages")+" · "+r.elapsedMs()+" ms");
                if(results.isEmpty())showEmpty("Nothing found",selected instanceof OxygenKnowledge?"Try another search in the selected Chatterbox vault.":"Try another search or add more text to your collection.");
                else list.setSelectedIndex(0);
            });
        },error->SwingUtilities.invokeLater(()->{if(version==searchVersion){results.clear();showEmpty("Search unavailable",String.valueOf(error.getMessage()));toy.status.setText("Search failed");}}));
    }
    private void showEmpty(String title,String message){
        readVersion++;displayed=null;selectedPath=null;documentTitle.setText(title);provenance.setText("");
        setBody(message);updateActions();
    }
    private void scheduleRead(){
        if(replacingResults)return;
        readVersion++;
        if(list.getSelectedIndex()<0){pendingRead=false;selectionTimer.stop();return;}
        pendingRead=true;selectionTimer.restart();
    }
    private void flushRead(){
        if(!pendingRead){selectionTimer.stop();return;}
        if(!toy.ready()||queuedQuery!=null)return;
        selectionTimer.stop();pendingRead=false;
        Map<?,?> hit=list.getSelectedValue();if(hit==null)return;
        long version=readVersion;Object id=hit.get("id");
        // Use readQueue for cancellable passage read; stale results are discarded by version check.
        readQueue.submit(() -> hit.containsKey("vault_id")?hit:corpus.repository.passage(id), r -> {
            if(version!=readVersion)return;
            SwingUtilities.invokeLater(() -> {
                if(version!=readVersion)return;
                Map<?,?> m=(Map<?,?>)r;displayed=m;selectedPath=m.containsKey("vault_id")?null:str(m,"source");
                documentTitle.setText(shorten(title(m),72));
                documentTitle.setToolTipText(title(m));
                provenance.setText(str(m,"source")+"\n"+str(m,"locator"));
                provenance.setCaretPosition(0);setBody(str(m,"body"));updateActions();
            });
        });
    }
    private void setBody(String value){
        reader.setText(value);
        StyledDocument doc=reader.getStyledDocument();
        SimpleAttributeSet style=new SimpleAttributeSet();
        StyleConstants.setFontFamily(style,Font.SANS_SERIF);StyleConstants.setFontSize(style,16);
        StyleConstants.setForeground(style,TEXT);StyleConstants.setLineSpacing(style,.27f);
        StyleConstants.setSpaceBelow(style,6);
        doc.setCharacterAttributes(0,doc.getLength(),style,true);
        doc.setParagraphAttributes(0,doc.getLength(),style,false);
        reader.setCaretPosition(0);
    }
    private void sample(){
        if(oxygen!=null){toy.status.setText("Vocabulary sampling is available for the Playground index only.");return;}
        String q=query.getText();
        toy.use("Sampling vocabulary…",()->corpus.repository.words(q,32),r->{
            StringBuilder out=new StringBuilder();for(Object word:(List<?>)r)out.append(word).append('\n');
            showEmpty(q.isBlank()?"Words from your library":"Words from matching passages",
                out.length()==0?"No words available. Try a different search.":out.toString());
            copy.setEnabled(out.length()>0);
        });
    }
    private void forget(){
        String root=roots.getSelectedValue();if(root==null)return;
        if(JOptionPane.showConfirmDialog(toy.frame,"Remove this source from the index?\nOriginal files are untouched.\n\n"+root,"Forget source",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        toy.use("Removing indexed copies…",()->corpus.repository.forget(root),r->{showStats((Map<?,?>)r);search();});
    }
    private void openSource(){
        if(selectedPath==null)return;
        try{if(!Desktop.isDesktopSupported()||!Desktop.getDesktop().isSupported(Desktop.Action.OPEN))throw new IllegalStateException("Desktop opening is unavailable");Desktop.getDesktop().open(new File(selectedPath));}
        catch(Exception e){toy.status.setText("Cannot open source: "+e.getMessage());}
    }
    private void build(){
        optimize.setToolTipText("Add fast term routing to older segments without re-indexing original files.");
        selectionTimer.setRepeats(true);
        JPanel content=new JPanel(new BorderLayout(12,12));content.setBackground(BG);content.setBorder(new EmptyBorder(18,18,12,18));
        JPanel header=new JPanel(new BorderLayout(10,10));header.setOpaque(false);
        JPanel heading=vertical();heading.add(label("F O R B A N T E A R N Y   /   L I B R A R Y",10,MINT,true));
        heading.add(Box.createVerticalStrut(5));heading.add(label("Text Repository",30,TEXT,true));
        heading.add(label("A shared collection of everything you've written, read and kept.",13,MUTED,false));
        header.add(heading,BorderLayout.CENTER);
        header.add(label("LOCAL  /  JAVA NATIVE",11,MINT,true),BorderLayout.EAST);
        content.add(header,BorderLayout.NORTH);
        JPanel sidebar=surface(14);sidebar.setPreferredSize(new Dimension(280,0));sidebar.setMinimumSize(new Dimension(235,0));
        JPanel top=vertical();top.add(label("COLLECTION",11,MINT,true));top.add(Box.createVerticalStrut(9));top.add(add);
        top.add(Box.createVerticalStrut(14));top.add(label("Indexed sources",16,TEXT,true));top.add(Box.createVerticalStrut(6));
        sidebar.add(top,BorderLayout.NORTH);
        roots.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);roots.setBackground(INSET);roots.setForeground(TEXT);
        roots.setFixedCellHeight(50);roots.addListSelectionListener(e->updateActions());
        roots.setCellRenderer((l,value,index,selected,focus)->{
            JPanel p=new JPanel(new BorderLayout(4,2));p.setBorder(new EmptyBorder(7,9,7,9));p.setBackground(selected?new Color(45,67,64):INSET);
            p.add(label(shorten(filename(value).isEmpty()?value:filename(value),30),13,selected?MINT:TEXT,true),BorderLayout.NORTH);
            p.add(label(shorten(value,38),11,MUTED,false),BorderLayout.CENTER);p.setToolTipText(value);return p;
        });
        sidebar.add(scroll(roots),BorderLayout.CENTER);
        JPanel foot=vertical();JPanel actions=row();actions.add(rescan);actions.add(forget);foot.add(actions);
        foot.add(Box.createVerticalStrut(18));foot.add(label("INDEX ACTIVITY",11,MUTED,true));foot.add(Box.createVerticalStrut(8));
        foot.add(scanState);foot.add(Box.createVerticalStrut(5));foot.add(scanDetail);foot.add(scanPath);
        activity.setForeground(MINT);activity.setBackground(INSET);activity.setPreferredSize(new Dimension(220,5));activity.setMaximumSize(new Dimension(Integer.MAX_VALUE,5));
        foot.add(Box.createVerticalStrut(9));foot.add(activity);foot.add(Box.createVerticalStrut(8));
        JPanel scanningActions=row();scanningActions.add(stop);scanningActions.add(action("Refresh",false,this::stats));foot.add(scanningActions);foot.add(optimize);sidebar.add(foot,BorderLayout.SOUTH);
        content.add(sidebar,BorderLayout.WEST);

        JPanel main=new JPanel(new BorderLayout(12,12));main.setOpaque(false);
        JPanel controls=vertical();JPanel metrics=new JPanel(new GridLayout(1,3,10,0));metrics.setOpaque(false);
        metrics.add(metric("SOURCE FILES",files));metrics.add(metric("SEARCHABLE PASSAGES",passages));metrics.add(metric("SOURCE MATERIAL",size));
        controls.add(metrics);controls.add(Box.createVerticalStrut(12));
        JPanel searchBox=surface(12);JPanel searchRow=new JPanel(new BorderLayout(9,0));searchRow.setOpaque(false);
        query.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,18));query.setForeground(TEXT);query.setBackground(INSET);query.setCaretColor(MINT);
        query.setBorder(BorderFactory.createCompoundBorder(new LineBorder(BORDER,1,true),new EmptyBorder(12,14,12,14)));
        query.putClientProperty("JTextField.placeholderText","Search your collection");
        query.setToolTipText("Search words or quoted phrases. Empty search shows recent passages.");
        query.addActionListener(e->search());searchRow.add(query,BorderLayout.CENTER);searchRow.add(action("Search",true,this::search),BorderLayout.EAST);
        JPanel mode=row();mode.add(searchMode);mode.add(backend);mode.add(localBackend);
        searchBox.add(mode,BorderLayout.NORTH);searchBox.add(searchRow,BorderLayout.CENTER);
        JPanel hint=new JPanel(new BorderLayout());hint.setOpaque(false);hint.add(label("Search source selected above. Collection controls manage only the Playground index.",11,MUTED,false),BorderLayout.CENTER);
        hint.add(action("Sample words",false,this::sample),BorderLayout.EAST);searchBox.add(hint,BorderLayout.SOUTH);controls.add(searchBox);main.add(controls,BorderLayout.NORTH);

        JPanel resultsPanel=surface(10);resultsPanel.add(resultCount,BorderLayout.NORTH);
        list.setBackground(INSET);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setFixedCellHeight(92);
        list.setCellRenderer(new ResultRenderer());list.addListSelectionListener(e->{if(!e.getValueIsAdjusting())scheduleRead();});
        resultsPanel.add(scroll(list),BorderLayout.CENTER);resultsPanel.setMinimumSize(new Dimension(230,0));
        JPanel reading=surface(18);JPanel readingHeader=vertical();readingHeader.add(label("READING ROOM",10,MINT,true));readingHeader.add(Box.createVerticalStrut(8));
        readingHeader.add(documentTitle);readingHeader.add(Box.createVerticalStrut(6));
        provenance.setEditable(false);provenance.setLineWrap(true);provenance.setWrapStyleWord(true);provenance.setOpaque(false);
        provenance.setForeground(MUTED);provenance.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,11));provenance.setBorder(null);
        readingHeader.add(provenance);reading.add(readingHeader,BorderLayout.NORTH);
        reader.setEditable(false);reader.setBackground(INSET);reader.setForeground(TEXT);reader.setCaretColor(MINT);reader.setMargin(new Insets(20,23,20,23));
        reading.add(scroll(reader),BorderLayout.CENTER);JPanel readingActions=row();readingActions.add(copy);readingActions.add(source);reading.add(readingActions,BorderLayout.SOUTH);
        reading.setMinimumSize(new Dimension(300,0));
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,resultsPanel,reading);split.setResizeWeight(.38);split.setDividerSize(9);split.setBorder(null);split.setContinuousLayout(true);main.add(split,BorderLayout.CENTER);
        content.add(main,BorderLayout.CENTER);toy.status.setForeground(MUTED);toy.status.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,11));content.add(toy.status,BorderLayout.SOUTH);
        toy.frame.setContentPane(content);shared.UsageTelemetry.register(toy.frame);
        showEmpty("A place for your words.","Add a folder of notes, documents or ChatGPT and Claude exports. Once indexed, search your own library or let other playgrounds draw from it.\n\nYour collection stays on this computer.\n\nIf you used the previous SQLite index, add the original sources again. The old database is preserved.");
        toy.frame.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){searchVersion++;poll.stop();selectionTimer.stop();searchTimer.stop();searchQueue.close();readQueue.close();corpus.close();}});
        toy.frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F,InputEvent.CTRL_DOWN_MASK),"find");
        toy.frame.getRootPane().getActionMap().put("find",new AbstractAction(){public void actionPerformed(ActionEvent e){query.requestFocusInWindow();query.selectAll();}});
        toy.frame.setSize(1350,850);toy.frame.setMinimumSize(new Dimension(950,650));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);
        query.requestFocusInWindow();updateActions();stats();
    }
    private static final class ResultRenderer implements ListCellRenderer<Map<?,?>>{
        public Component getListCellRendererComponent(JList<? extends Map<?,?>> list,Map<?,?> m,int index,boolean selected,boolean focus){
            JPanel p=new JPanel(new BorderLayout(5,5));p.setBackground(selected?new Color(42,65,62):index%2==0?INSET:SURFACE);
            p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,selected?3:0,1,0,selected?MINT:BORDER),new EmptyBorder(9,12,9,12)));
            JPanel titleRow=new JPanel(new BorderLayout(5,0));titleRow.setOpaque(false);
            titleRow.add(label(shorten(title(m),40),14,selected?MINT:TEXT,true),BorderLayout.CENTER);
            titleRow.add(label(role(m),9,GOLD,true),BorderLayout.EAST);p.add(titleRow,BorderLayout.NORTH);
            String preview=shorten(str(m,"preview").replaceAll("\\s+"," "),135);
            JLabel snippet=label("<html>"+escaped(preview)+"</html>",12,TEXT,false);
            p.add(snippet,BorderLayout.CENTER);
            p.add(label(shorten(filename(str(m,"source"))+"  ·  "+str(m,"locator"),48),10,MUTED,false),BorderLayout.SOUTH);
            return p;
        }
    }
}