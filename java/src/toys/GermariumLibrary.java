package toys;

import capabilities.CorpusExploration;
import capabilities.NativeCorpus;
import capabilities.NativeLatestWork;
import capabilities.KnowledgeSearch;
import capabilities.OxygenKnowledge;
import shared.KnowledgeSourcePicker;
import shared.Theme;
import shared.UsageTelemetry;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** A reading room on the same native index as Corpus Playground, no copied index. */
final class GermariumLibrary extends JPanel implements AutoCloseable {
    record Passage(String title,String source,String locator,String body){}
    private final JFrame frame;
    private final NativeCorpus corpus=new NativeCorpus();
    private KnowledgeSearch selected=corpus;
    private final JLabel sourceMode=Theme.caption("Playground index");
    private final JTextField query=new JTextField(18);
    private final JLabel state=Theme.caption("Checking the shared library…");
    private final JLabel provenance=Theme.caption("Choose a word in the constellation.");
    private final DefaultListModel<Map<String,Object>> results=new DefaultListModel<>();
    private final JList<Map<String,Object>> matches=new JList<>(results);
    private final JTextArea reader=new JTextArea();
    private final JButton neighbors, grow, feed, parentA,parentB;
    private final Consumer<Passage> growAction,feedAction,aAction,bAction;
    private List<String> nearby=List.of();
    private Passage passage;
    private volatile long version;
    private volatile boolean closed;
    private boolean changing;
    private final NativeLatestWork latestWork=new NativeLatestWork();

    // Exception used internally to signal that a task was superseded or cancelled.
    private static final class CancellationException extends RuntimeException {}

    GermariumLibrary(JFrame frame,Consumer<Passage> growAction,Consumer<Passage> feedAction,Consumer<Passage> aAction,Consumer<Passage> bAction){
        super(new BorderLayout(8,8));this.frame=frame;this.growAction=growAction;this.feedAction=feedAction;this.aAction=aAction;this.bAction=bAction;
        setBackground(Theme.PANEL);setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Theme.BORDER),new EmptyBorder(10,10,10,10)));
        JPanel header=new JPanel();header.setOpaque(false);header.setLayout(new BoxLayout(header,BoxLayout.Y_AXIS));
        JLabel title=Theme.title("Reading room");title.setFont(title.getFont().deriveFont(20f));header.add(title);
        header.add(Theme.caption("Your corpus, inside the constellation."));
        JPanel search=new JPanel(new BorderLayout(5,0));search.setOpaque(false);query.setToolTipText("Search indexed passages; quoted phrases are supported.");search.add(query,BorderLayout.CENTER);
        search.add(Theme.action("Search",this::search),BorderLayout.EAST);query.addActionListener(e->search());header.add(search);
        JPanel tools=Theme.row();neighbors=Theme.action("Search neighbors",this::searchNeighbors);neighbors.setEnabled(false);tools.add(neighbors);
        tools.add(Theme.action("Text Repository",CorpusPlayground::show));header.add(tools);
        JPanel modes=Theme.row();modes.add(sourceMode);modes.add(Theme.action("Chatterbox…",this::chooseBackend));
        modes.add(Theme.action("Local index",()->selectBackend(corpus)));header.add(modes);
        header.add(state);add(header,BorderLayout.NORTH);
        matches.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);matches.setFixedCellHeight(75);
        matches.setCellRenderer(new ResultRenderer());matches.addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&!changing)readSelected();});
        reader.setEditable(false);reader.setLineWrap(true);reader.setWrapStyleWord(true);reader.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,14));reader.setMargin(new Insets(8,8,8,8));
        reader.setText("Search here, or click a word in the field. Select a matching passage to read it, then use its actual text as material.");
        JPanel reading=new JPanel(new BorderLayout(0,5));reading.setOpaque(false);reading.add(provenance,BorderLayout.NORTH);reading.add(new JScrollPane(reader),BorderLayout.CENTER);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(matches),reading);split.setResizeWeight(.38);split.setContinuousLayout(true);add(split,BorderLayout.CENTER);
        JPanel actions=new JPanel(new GridLayout(2,2,5,5));actions.setOpaque(false);
        grow=Theme.action("Grow passage words",()->apply(this.growAction));
        feed=Theme.action("Feed passage",()->apply(this.feedAction));
        parentA=Theme.action("Passage → parent A",()->apply(this.aAction));parentB=Theme.action("Passage → parent B",()->apply(this.bAction));
        actions.add(grow);actions.add(feed);actions.add(parentA);actions.add(parentB);add(actions,BorderLayout.SOUTH);updateActions();
        SwingUtilities.invokeLater(this::checkIndex);
    }
    private void checkIndex(){
        if(closed||version!=0)return;
        submit("Checking shared library…","stats",corpus::stats,stats->{
            long count=((Number)stats.get("files")).longValue();
            state.setText(count==0?"Library empty. Add sources in Text Repository.":count+" indexed files · "+stats.get("passages")+" passages");
        });
    }
    void selectWord(String word,List<String> neighborhood){
        nearby=List.copyOf(neighborhood);neighbors.setEnabled(nearby.size()>1);
        query.setText("\""+word.replace("\"","")+"\"");search();
    }
    private void clearReader(String text){
        passage=null;provenance.setText(" ");provenance.setToolTipText(null);reader.setText(text);updateActions();
    }
    private void updateActions(){boolean has=passage!=null;grow.setEnabled(has);feed.setEnabled(has);parentA.setEnabled(has);parentB.setEnabled(has);}
    private void apply(Consumer<Passage> action){Passage selected=passage;if(selected!=null)action.accept(selected);}
    private void chooseBackend(){
        submit("Finding Chatterbox sessions…","knowledge-discover",()->OxygenKnowledge.discover(OxygenKnowledge.sessionRoot()),sessions->{
            var session=KnowledgeSourcePicker.choose(frame,sessions);
            if(session==null){state.setText("Search source unchanged");return;}
            long ticket=version+1;
            submit("Connecting to selected vault…","knowledge-connect",()->OxygenKnowledge.connect(session,()->closed||version!=ticket),this::selectBackend);
        });
    }
    private void selectBackend(KnowledgeSearch next){
        selected=next;sourceMode.setText(next==corpus?"Playground index":"Chatterbox · read-only");
        sourceMode.setToolTipText(next instanceof OxygenKnowledge oxygen?"Vault "+oxygen.vaultId():null);
        query.setToolTipText(next==corpus?"Search indexed passages; quoted phrases are supported.":"Search the running Chatterbox vault; exact retrieved passages are material.");
        search();
    }
    private void search(){
        String q=query.getText().strip();KnowledgeSearch backend=selected;beginSearch();long ticket=version+1;
        submit("Searching your library…","corpus-search",()->backend.search(q,30,()->closed||version!=ticket),rows->showResults(rows,q.isBlank()&&backend==corpus?"Recent passages":"Matching passages"));
    }
    private void searchNeighbors(){
        List<String> terms=nearby;if(terms.isEmpty())return;KnowledgeSearch backend=selected;beginSearch();long ticket=version+1;
        submit("Searching three nearby words…","corpus-search",()->CorpusExploration.neighborhood(backend,terms,30,()->closed||version!=ticket),rows->showResults(rows,"Lexical matches for "+String.join(" / ",terms)));
    }
    private void beginSearch(){
        changing=true;try{results.clear();matches.clearSelection();}finally{changing=false;}
        clearReader("Finding passages…");
    }
    private void showResults(List<Map<String,Object>> rows,String label){
        changing=true;try{results.clear();rows.forEach(results::addElement);if(!rows.isEmpty())matches.setSelectedIndex(0);}finally{changing=false;}
        state.setText(rows.size()+" "+label);state.setToolTipText(label);
        if(rows.isEmpty()){clearReader(selected==corpus?"No matching passages. Try another word, or add text sources in Text Repository.":"No matching passages in the selected Chatterbox vault. Try another word.");return;}
        readSelected();
    }
    private void readSelected(){
        Map<String,Object> hit=matches.getSelectedValue();if(hit==null){clearReader("Select a passage.");return;}
        KnowledgeSearch backend=selected;clearReader("Opening passage…");long ticket=version+1;
        submit("Opening passage…","corpus-passage",()->backend.read(hit,()->closed||version!=ticket),row->{
            String source=String.valueOf(row.get("source")),locator=String.valueOf(row.get("locator")),body=String.valueOf(row.get("body"));
            String title=row.get("path") instanceof String path?path:title(source,locator);
            passage=new Passage(title,source,locator,body);
            provenance.setText(title);provenance.setToolTipText(source+" | "+locator);
            reader.setText(body);reader.setCaretPosition(0);updateActions();
            state.setText(results.size()+" passages · selected "+(matches.getSelectedIndex()+1));
        });
    }
    private static String title(String source,String locator){
        String[] p=locator.split(" \\| ",4);
        if(p.length>=4)return p[1];
        try{return Path.of(source).getFileName().toString();}catch(RuntimeException e){return source;}
    }
    private static String elide(String text,int length){String flat=text.replaceAll("\\s+"," ");return flat.length()>length?flat.substring(0,length-1)+"…":flat;}

    // Submits a cancellable latest-work request via NativeLatestWork.
    // Only the most recent submission (by version) will dispatch its result.
    // CancellationException is used internally to silently discard stale tasks.
    private <T> void submit(String message,String operation,Callable<T> job,Consumer<T> success){
        if(closed)return;
        long ticket=++version;
        state.setText(message);
        latestWork.submit(()->{
            if(closed||version!=ticket)throw new CancellationException();
            long start=System.nanoTime();boolean ok=false;
            try{
                T result=job.call();
                ok=true;
                return result;
            }finally{
                if(!closed&&version==ticket)
                    UsageTelemetry.nativeOperation(frame,operation,false,ok,(System.nanoTime()-start)/1_000_000);
            }
        },result->{
            // Dispatcher runs on worker thread; forward to EDT.
            SwingUtilities.invokeLater(()->{
                if(!closed&&version==ticket)success.accept(result);
            });
        },error->{
            if(error instanceof CancellationException||error instanceof java.util.concurrent.CancellationException)return;
            SwingUtilities.invokeLater(()->{
                if(!closed&&version==ticket){
                    Throwable cause=error.getCause()==null?error:error.getCause();
                    state.setText("Library error: "+cause.getMessage());
                    clearReader("The shared index could not complete this request. Try Search again.");
                    UsageTelemetry.reportFailure(frame,"native-result",cause);
                }
            });
        });
    }

    public void close(){
        closed=true;
        version++; // invalidate any in-flight tasks
        latestWork.close();
    }

    private static final class ResultRenderer extends JPanel implements ListCellRenderer<Map<String,Object>> {
        private final JLabel heading=new JLabel(),detail=new JLabel(),preview=new JLabel();
        ResultRenderer(){
            super(new GridLayout(3,1,0,1));setBorder(new EmptyBorder(5,8,5,8));heading.setFont(heading.getFont().deriveFont(Font.BOLD,13f));
            detail.setFont(detail.getFont().deriveFont(11f));preview.setFont(preview.getFont().deriveFont(12f));
            add(heading);add(detail);add(preview);
        }
        public Component getListCellRendererComponent(JList<? extends Map<String,Object>> list,Map<String,Object> row,int i,boolean selected,boolean focus){
            String source=String.valueOf(row.get("source")),locator=String.valueOf(row.get("locator"));
            // Plain labels: avoid treating indexed text beginning with <html> as markup.
            heading.putClientProperty("html.disable",Boolean.TRUE);detail.putClientProperty("html.disable",Boolean.TRUE);preview.putClientProperty("html.disable",Boolean.TRUE);
            heading.setText(elide(row.get("path") instanceof String path?path:title(source,locator),50));detail.setText(elide(row.get("matched")==null?locator:"Matched: "+row.get("matched"),70));
            preview.setText(elide(String.valueOf(row.get("preview")),95));
            setBackground(selected?new Color(39,76,73):i%2==0?Theme.FIELD:Theme.PANEL);
            heading.setForeground(selected?Theme.ACCENT:Theme.TEXT);detail.setForeground(Theme.MUTED);preview.setForeground(Theme.TEXT);return this;
        }
    }
}