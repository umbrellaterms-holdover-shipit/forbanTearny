package toys;

import shared.PythonToy;
import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Map;

public final class CorpusPlayground {
    private final PythonToy toy = new PythonToy("Corpus / Text Repository", "corpus");
    private final JLabel inventory = Theme.caption("Connect to the local index.");
    private final JLabel progress = Theme.caption("Choose a folder or file to index.");
    private final JTextField query = new JTextField(28);
    private final DefaultListModel<String> results = new DefaultListModel<>();
    private final JList<String> list = new JList<>(results);
    private final JTextArea text = new JTextArea();
    private final JComboBox<String> roots = new JComboBox<>();
    private List<?> hits = List.of();
    private boolean scanning;
    private final Timer poll = new Timer(800,e->poll());

    public static void main(String[] args){SwingUtilities.invokeLater(CorpusPlayground::show);}
    public static void show(){Theme.install();new CorpusPlayground().build();}

    private void stats(){
        toy.use("Inspecting repository...",()->toy.worker().call("toy","stats"),r->showStats((Map<?,?>)r));
    }
    private void showStats(Map<?,?> m){
        inventory.setText(m.get("files")+" files / "+m.get("passages")+" passages / "+m.get("source_bytes")+" source bytes");
        inventory.setToolTipText(String.valueOf(m.get("database")));
        roots.removeAllItems();
        for(Object item:(List<?>)m.get("roots"))roots.addItem(String.valueOf(((Map<?,?>)item).get("root")));
    }
    private void scan(String path){
        toy.use("Starting scan...",()->toy.worker().call("toy","scan",path),r->{scanning=true;showProgress((Map<?,?>)r);poll.start();});
    }
    private void choose(){
        if(!toy.ready()){toy.status.setText("Connect first");return;}
        JFileChooser c=new JFileChooser();c.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        c.setDialogTitle("Choose text files or a folder to index locally");
        if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION)scan(c.getSelectedFile().getAbsolutePath());
    }
    private void poll(){
        if(!scanning){poll.stop();return;}
        if(!toy.ready())return;
        toy.use("Reading scan progress...",()->toy.worker().call("toy","progress"),r->showProgress((Map<?,?>)r));
    }
    private void showProgress(Map<?,?> m){
        scanning=Boolean.TRUE.equals(m.get("running"));
        progress.setText((scanning?"Indexing":String.valueOf(m.get("outcome")))+": "+m.get("indexed")+" indexed / "+m.get("unchanged")+" unchanged / "+m.get("skipped")+" skipped / "+m.get("errors")+" errors");
        progress.setToolTipText(String.valueOf(m.get("current"))+" | "+String.valueOf(m.get("last_error")));
        if(!scanning){poll.stop();stats();}
    }
    private void search(){
        String q=query.getText();
        toy.use("Searching...",()->toy.worker().call("toy","search",q,40),r->{
            hits=(List<?>)r;results.clear();
            for(Object item:hits){
                Map<?,?> m=(Map<?,?>)item;
                String path=String.valueOf(m.get("source"));String name=new java.io.File(path).getName();
                String preview=String.valueOf(m.get("preview")).replaceAll("\\s+"," ");
                results.addElement(name+"  |  "+preview);
            }
            text.setText(hits.isEmpty()?"No matching passages. Index a folder or try another search.":"Select a passage to read it.");
        });
    }
    private void read(){
        int i=list.getSelectedIndex();if(i<0||i>=hits.size())return;
        Object id=((Map<?,?>)hits.get(i)).get("id");
        toy.use("Reading passage...",()->toy.worker().call("toy","passage",id),r->{
            Map<?,?> m=(Map<?,?>)r;text.setText(m.get("source")+"\n"+m.get("locator")+"\n\n"+m.get("body"));text.setCaretPosition(0);
        });
    }
    private void sample(){
        String q=query.getText();
        toy.use("Sampling vocabulary...",()->toy.worker().call("toy","words",q,32),r->{
            StringBuilder out=new StringBuilder("Words from "+(q.isBlank()?"the whole corpus":"matching passages")+"\n\n");
            for(Object word:(List<?>)r)out.append(word).append('\n');
            text.setText(out.toString());text.setCaretPosition(0);
        });
    }
    private void forget(){
        Object root=roots.getSelectedItem();if(root==null)return;
        if(JOptionPane.showConfirmDialog(toy.frame,"Remove indexed copies from this root? Original files are untouched.\n"+root,"Forget source",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        toy.use("Removing indexed copies...",()->toy.worker().call("toy","forget",root),r->{showStats((Map<?,?>)r);search();});
    }
    private void build(){
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        top.add(toy.connectionBar());
        JPanel buttons=Theme.row();
        buttons.add(Theme.action("Add folder / file...",this::choose));
        buttons.add(Theme.action("Stop scan",()->toy.use("Cancelling...",()->toy.worker().call("toy","stop"),r->{})));
        buttons.add(Theme.action("Refresh",this::stats));buttons.add(inventory);top.add(buttons);
        JPanel sources=Theme.row();roots.setPrototypeDisplayValue("C:\\Users\\...\\Documents\\My text collection");
        sources.add(roots);sources.add(Theme.action("Rescan",()->{if(roots.getSelectedItem()!=null)scan(String.valueOf(roots.getSelectedItem()));}));
        sources.add(Theme.action("Forget source",this::forget));top.add(sources);top.add(progress);
        JPanel search=Theme.row();search.add(new JLabel("Find text"));search.add(query);
        query.addActionListener(e->search());search.add(Theme.action("Search",this::search));
        search.add(Theme.action("Sample words",this::sample));top.add(search);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addListSelectionListener(e->{if(!e.getValueIsAdjusting())read();});
        text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);
        text.setText("Add a folder containing your notes, books, conversations or code. Search once indexed. Other playgrounds can use this same local collection.");
        JPanel left=Theme.card();left.add(Theme.caption("Matching passages"),BorderLayout.NORTH);left.add(new JScrollPane(list),BorderLayout.CENTER);
        JPanel right=Theme.card();right.add(Theme.caption("Read / inspect"),BorderLayout.NORTH);right.add(new JScrollPane(text),BorderLayout.CENTER);
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,right);split.setResizeWeight(.42);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(split,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.onConnected(()->{scanning=false;poll.stop();stats();});
        toy.frame.addWindowListener(new java.awt.event.WindowAdapter(){public void windowClosed(java.awt.event.WindowEvent e){poll.stop();}});
        Theme.frame(toy.frame,"Corpus / text repository","Discover, collect and search your own text. Everything stays on this computer.");
        toy.frame.setSize(1160,720);toy.frame.setMinimumSize(new Dimension(800,530));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);
    }
}
