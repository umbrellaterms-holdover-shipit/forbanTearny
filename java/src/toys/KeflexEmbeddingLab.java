package toys;

import shared.NativeToy;
import shared.PythonWorker;
import capabilities.NativeKeflex;
import capabilities.NativeEmbeddings;
import java.nio.file.Path;
import shared.Theme;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Map;
import java.util.Locale;

public final class KeflexEmbeddingLab {
    private final NativeToy toy = new NativeToy("Keflex Embedding Lab");
    private final NativeKeflex keflex = new NativeKeflex();
    private final JTextArea words = new JTextArea("water\nocean\nriver\nlake\nfire\nflame\nwaterfall\nwaters\nWater\nlove\nwater", 12, 17);
    private final JSpinner dimensions = new JSpinner(new SpinnerNumberModel(128, 1, 512, 1));
    private final JSpinner offset = new JSpinner(new SpinnerNumberModel(0, 0, 268435455, 1));
    private final JComboBox<String> metric = new JComboBox<>(new String[]{"Euclidean", "Cosine chord"});
    private final JLabel source = Theme.caption("Built-in genome");
    private final JLabel summary = Theme.caption("No map yet");
    private final JTextArea detail = new JTextArea(5, 25);
    private final JList<String> selection = new JList<>();
    private final Plot plot = new Plot();
    private final Strip strip = new Strip();
    private final JTable table = new JTable();
    private List<?> labels = List.of(), points = List.of(), distances = List.of(), vectors = List.of();
    private int selected = -1;

    public static void main(String[] args) { SwingUtilities.invokeLater(KeflexEmbeddingLab::show); }
    public static void show() { Theme.install(); new KeflexEmbeddingLab().build(); }

    private static double number(Object obj) { return ((Number)obj).doubleValue(); }
    private static String fmt(double v) { return String.format(Locale.ROOT, "%.5f", v); }
    private static double value(List<?> rows, int i, int j) { return number(((List<?>)rows.get(i)).get(j)); }

    private void showSource(Map<?,?> m) {
        source.setText(m.get("source") + " / " + m.get("original_bytes") + " bytes");
        SpinnerNumberModel model = (SpinnerNumberModel)offset.getModel();
        int maximum = ((Number)m.get("original_bytes")).intValue() - 1;
        if ((Integer)offset.getValue() > maximum) offset.setValue(0);
        model.setMaximum(maximum);
    }

    private void changeSource(String op, Object... args) {
        toy.use("Loading genome...", () -> op.equals("sample")?keflex.sample(args[0]):keflex.load(Path.of((String)args[0]),args[1]), result -> {
            showSource((Map<?,?>)result);
            generate();
        });
    }

    private void corpusWords() {
        String q=JOptionPane.showInputDialog(toy.frame,"Find words in passages about what? Leave blank for random corpus words.","");
        if(q==null)return;
        toy.use("Sampling the text repository...",()->{
            // Temporary compatibility path only for access to the existing SQLite FTS5 corpus.
            Path root=PythonWorker.projectRoot();
            try(PythonWorker worker=new PythonWorker(root,PythonWorker.discover(root))){
                worker.open("corpus","corpus");
                return worker.call("corpus","words",q,24);
            }
        },r->{
            List<?> found=(List<?>)r;
            if(found.isEmpty()){toy.status.setText("No words found. Index text in the Corpus Playground first, or change the search.");return;}
            StringBuilder input=new StringBuilder();
            for(Object word:found)input.append(word).append('\n');
            words.setText(input.toString());generate();
        });
    }

    private void generate() {
        String input = words.getText();
        int count = (Integer)dimensions.getValue(), start = (Integer)offset.getValue();
        String mode = metric.getSelectedIndex() == 0 ? "euclidean" : "cosine";
        toy.use("Building independent vectors...", () -> NativeEmbeddings.map(keflex,input,count,start,mode),
            result -> display((Map<?,?>)result));
    }

    private void display(Map<?,?> result) {
        labels = (List<?>)result.get("words");
        points = (List<?>)result.get("points");
        distances = (List<?>)result.get("distances");
        vectors = (List<?>)result.get("vectors");
        summary.setText(String.format(Locale.ROOT, "%s / %d words / %s dimensions / offset %s / %s / 2D variance %.1f%% / stress %.3f",
            result.get("source"), labels.size(), result.get("dimensions"), result.get("offset"), result.get("metric"),
            100 * number(result.get("retained")), number(result.get("stress"))));
        summary.setToolTipText("Genome SHA-256: " + result.get("genome_sha256") + ". Stress near zero means a more faithful map.");
        String[] names = new String[labels.size()];
        for (int i=0; i<names.length; i++) names[i] = (i+1) + "  " + labels.get(i);
        selection.setListData(names);
        table.setModel(new AbstractTableModel() {
            public int getRowCount() { return labels.size(); }
            public int getColumnCount() { return labels.size()+1; }
            public String getColumnName(int c) { return c==0 ? "Word" : names[c-1]; }
            public Object getValueAt(int r,int c) { return c==0 ? names[r] : fmt(value(distances,r,c-1)); }
        });
        for (int i=0; i<table.getColumnCount(); i++) table.getColumnModel().getColumn(i).setPreferredWidth(i==0?125:100);
        selected = -1;
        selection.setSelectedIndex(0);
        select(0);
    }

    private void select(int i) {
        if (i<0 || i>=labels.size()) return;
        selected=i;
        if(selection.getSelectedIndex()!=i) selection.setSelectedIndex(i);
        selection.ensureIndexIsVisible(i);
        Integer[] order = new Integer[labels.size()-1];
        for(int j=0,k=0;j<labels.size();j++) if(j!=i) order[k++]=j;
        java.util.Arrays.sort(order, java.util.Comparator.comparingDouble(j->value(distances,i,j)));
        StringBuilder out=new StringBuilder("Nearest to "+labels.get(i)+" (full-dimensional distance)\n");
        for(int j:order) out.append(j+1).append("  ").append(labels.get(j)).append("   ").append(fmt(value(distances,i,j))).append('\n');
        detail.setText(out.toString());detail.setCaretPosition(0);
        plot.repaint();strip.repaint();
    }

    private void build() {
        JPanel controls=new JPanel();controls.setLayout(new BoxLayout(controls,BoxLayout.Y_AXIS));
        JPanel file=Theme.row();
        file.add(Theme.action("Sample",()->changeSource("sample",0)));
        file.add(Theme.action("Open genome...",()->{
            if(!toy.ready())return;
            JFileChooser c=new JFileChooser();
            if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION)changeSource("load",c.getSelectedFile().getAbsolutePath(),0);
        }));
        file.add(source);controls.add(file);
        JPanel settings=Theme.row();
        settings.add(new JLabel("Dimensions"));settings.add(dimensions);
        settings.add(new JLabel("Start byte"));settings.add(offset);
        settings.add(metric);settings.add(Theme.action("Generate map",this::generate));
        controls.add(settings);
        JPanel left=Theme.card();left.add(Theme.caption("One word or phrase per line (max 32)"),BorderLayout.NORTH);
        words.setLineWrap(true);words.setWrapStyleWord(true);
        left.add(new JScrollPane(words),BorderLayout.CENTER);
        left.add(Theme.action("Words from corpus (Python)...",this::corpusWords),BorderLayout.SOUTH);
        JPanel inspect=Theme.card();
        inspect.add(Theme.caption("Select a word / inspect its nearest neighbors"),BorderLayout.NORTH);
        selection.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        selection.addListSelectionListener(e->{if(!e.getValueIsAdjusting())select(selection.getSelectedIndex());});
        detail.setEditable(false);
        JSplitPane lists=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(selection),new JScrollPane(detail));
        lists.setResizeWeight(.45);inspect.add(lists,BorderLayout.CENTER);
        JSplitPane sidebar=new JSplitPane(JSplitPane.VERTICAL_SPLIT,left,inspect);sidebar.setResizeWeight(.45);
        JPanel map=Theme.card();map.add(Theme.caption("2D projection / click a word or use the list for overlapping points"),BorderLayout.NORTH);
        map.add(plot,BorderLayout.CENTER);
        JPanel vector=Theme.card();vector.add(Theme.caption("Selected vector / one cell per dimension, 0 to 1"),BorderLayout.NORTH);
        vector.add(strip,BorderLayout.CENTER);map.add(vector,BorderLayout.SOUTH);
        JTabbedPane tabs=new JTabbedPane();tabs.addTab("Word map",map);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setDefaultEditor(Object.class,null);
        table.setRowHeight(27);
        table.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){select(table.rowAtPoint(e.getPoint()));}});
        tabs.addTab("Exact distances",new JScrollPane(table));
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,sidebar,tabs);split.setResizeWeight(.26);
        JPanel center=new JPanel(new BorderLayout(0,7));center.add(summary,BorderLayout.NORTH);center.add(split,BorderLayout.CENTER);
        toy.frame.add(controls,BorderLayout.NORTH);toy.frame.add(center,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);

        Theme.frame(toy.frame,"Keflex / embedding lab","Each line inhabits the same untouched genome. No learned semantics, no model downloads.");
        toy.frame.setSize(1160,760);toy.frame.setMinimumSize(new Dimension(830,600));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);showSource(keflex.info());generate();
    }

    private final class Plot extends JPanel {
        Plot(){setBackground(Theme.FIELD);addMouseListener(new MouseAdapter(){
            public void mouseClicked(MouseEvent e){
                double best=18;int found=-1;
                for(int i=0;i<points.size();i++){
                    Point p=position(i);double d=p.distance(e.getPoint());
                    if(d<best){best=d;found=i;}
                }
                select(found);
            }
        });}
        Point position(int i){
            double extent=0;
            for(int j=0;j<points.size();j++)extent=Math.max(extent,Math.max(Math.abs(value(points,j,0)),Math.abs(value(points,j,1))));
            double scale=Math.max(1,Math.min(getWidth()-140,getHeight()-100))/2.0 / Math.max(extent,1e-12);
            return new Point((int)Math.round(getWidth()/2.0+value(points,i,0)*scale),(int)Math.round(getHeight()/2.0-value(points,i,1)*scale));
        }
        protected void paintComponent(Graphics g){
            super.paintComponent(g);Graphics2D p=(Graphics2D)g.create();
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            p.setColor(Theme.BORDER);
            for(int x=getWidth()/2%40;x<getWidth();x+=40)p.drawLine(x,0,x,getHeight());
            for(int y=getHeight()/2%40;y<getHeight();y+=40)p.drawLine(0,y,getWidth(),y);
            if(points.isEmpty()){p.setColor(Theme.MUTED);p.drawString("Generate a map.",20,30);}
            if(selected>=0&&selected<points.size()){
                Point a=position(selected);
                for(int i=0;i<points.size();i++)if(i!=selected){Point b=position(i);p.setColor(new Color(70,110,112,125));p.drawLine(a.x,a.y,b.x,b.y);}
            }
            java.util.ArrayList<Rectangle> occupied=new java.util.ArrayList<>();
            for(int i=0;i<points.size();i++){
                Point a=position(i);p.setColor(i==selected?Theme.ACCENT:Theme.VIOLET);
                p.fillOval(a.x-5,a.y-5,10,10);
                if(i==selected)p.drawOval(a.x-9,a.y-9,18,18);
                String name=(i+1)+" "+labels.get(i);if(name.length()>25)name=name.substring(0,22)+"...";
                int width=p.getFontMetrics().stringWidth(name)+8;
                int x=Math.max(2,Math.min(getWidth()-width-2,a.x+9)), y=Math.max(2,Math.min(getHeight()-18,a.y-9));
                Rectangle box=new Rectangle(x,y,width,18);
                for(int attempt=0;attempt<12;attempt++){
                    boolean collision=false;for(Rectangle old:occupied)if(old.intersects(box)){collision=true;break;}
                    if(!collision)break;
                    box.y=(box.y+19)%Math.max(19,getHeight()-18);
                }
                occupied.add(box);p.setColor(Theme.PANEL);p.fillRoundRect(box.x,box.y,box.width,box.height,7,7);
                p.setColor(i==selected?Theme.ACCENT:Theme.TEXT);p.drawString(name,box.x+4,box.y+13);
            }
            p.dispose();
        }
    }

    private final class Strip extends JPanel {
        Strip(){setBackground(Theme.FIELD);setPreferredSize(new Dimension(100,70));setToolTipText("Raw values, not normalized for distance");}
        protected void paintComponent(Graphics g){
            super.paintComponent(g);
            if(selected<0||selected>=vectors.size())return;
            List<?> row=(List<?>)vectors.get(selected);
            int columns=Math.min(row.size(),128), rows=(row.size()+columns-1)/columns;
            for(int i=0;i<row.size();i++){
                double v=number(row.get(i));
                g.setColor(Color.getHSBColor((float)(.72-.57*v),.72f,(float)(.25+.75*v)));
                int col=i%columns,r=i/columns,x=col*getWidth()/columns,y=r*getHeight()/rows;
                g.fillRect(x,y,Math.max(1,(col+1)*getWidth()/columns-x-1),Math.max(1,(r+1)*getHeight()/rows-y-1));
            }
        }
    }
}
