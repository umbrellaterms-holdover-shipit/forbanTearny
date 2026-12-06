package toys;

import shared.Theme;
import shared.PythonToy;
import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Map;
import java.util.Locale;

public final class RandomnessLaboratory {
    private final PythonToy toy = new PythonToy("Randomness Laboratory", "randomness");
    private final JComboBox<String> sample = new JComboBox<>(new String[]{"text", "zero", "ramp", "alternating"});
    private final JSpinner count = new JSpinner(new SpinnerNumberModel(1024, 2, 4096, 1));
    private final JSpinner bins = new JSpinner(new SpinnerNumberModel(32, 4, 128, 1));
    private final JSpinner seed = new JSpinner(new SpinnerNumberModel(0, 0, Integer.MAX_VALUE, 1));
    private final JSpinner offset = new JSpinner(new SpinnerNumberModel(0, 0, 0, 1));
    private final JTextField ingest = new JTextField(19);
    private final JLabel source = Theme.caption("Connect to inspect the built-in genome.");
    private final JLabel leftStats = Theme.caption("No results yet"), rightStats = Theme.caption("No results yet");
    private final Plot left = new Plot(Theme.ACCENT), right = new Plot(Theme.VIOLET);

    public static void main(String[] args) { SwingUtilities.invokeLater(RandomnessLaboratory::show); }
    public static void show() { Theme.install(); new RandomnessLaboratory().build(); }

    private void setSource(Map<?, ?> m) {
        int n = ((Number)m.get("bytes")).intValue();
        offset.setModel(new SpinnerNumberModel(0, 0, Math.max(0,n-1), 1));
        source.setText(m.get("source") + "  /  " + n + " bytes");
        left.data = Map.of(); right.data = Map.of(); left.repaint(); right.repaint();
        leftStats.setText("Ready to compare"); rightStats.setText("Ready to compare");
    }

    private void load(String op, Object value) {
        toy.use("Loading genome...", () -> toy.worker().call("toy", op, value),
                result -> { setSource((Map<?,?>)result); compare(); });
    }

    private void compare() {
        Object n=count.getValue(), b=bins.getValue(), s=seed.getValue(), o=offset.getValue();
        String text=ingest.getText();
        toy.use("Comparing fresh streams...", () -> toy.worker().call("toy", "compare", n,b,s,o,text), result -> {
            Map<?,?> r=(Map<?,?>)result;
            left.data=(Map<?,?>)r.get("keflex"); right.data=(Map<?,?>)r.get("standard");
            leftStats.setText(stats(left.data)); rightStats.setText(stats(right.data));
            left.repaint(); right.repaint();
        });
    }

    private static String stats(Map<?,?> m) {
        Object corr=m.get("lag1");
        return String.format(Locale.ROOT, "<html>Mean %.4f &nbsp; · &nbsp; SD %.4f<br>Lag 1: %s &nbsp; · &nbsp; Unique: %s</html>",
                ((Number)m.get("mean")).doubleValue(), ((Number)m.get("stddev")).doubleValue(),
                corr==null?"undefined":String.format(Locale.ROOT,"%.4f",((Number)corr).doubleValue()),m.get("unique"));
    }

    private JPanel instrument(String name, String subtitle, Plot plot, JLabel stats) {
        JPanel card=Theme.card(), header=new JPanel(new GridLayout(0,1,0,3));
        header.setOpaque(false);
        JLabel title=new JLabel(name); title.setForeground(plot.color); title.setFont(title.getFont().deriveFont(Font.BOLD,18f));
        header.add(title); header.add(Theme.caption(subtitle)); header.add(stats);
        card.add(header,BorderLayout.NORTH);card.add(plot,BorderLayout.CENTER);return card;
    }

    private void build() {
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));top.add(toy.connectionBar());
        JPanel inputs=Theme.row();
        inputs.add(sample);inputs.add(Theme.action("Load sample",()->load("sample",sample.getSelectedItem())));
        inputs.add(Theme.action("Open file…",()->{
            if(!toy.ready()){toy.status.setText("Connect first");return;}
            JFileChooser c=new JFileChooser();
            if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION)load("load",c.getSelectedFile().getAbsolutePath());
        }));
        inputs.add(source);top.add(inputs);
        JPanel controls=Theme.row();
        controls.add(new JLabel("Draws"));controls.add(count);controls.add(new JLabel("Bins"));controls.add(bins);
        controls.add(new JLabel("MT seed"));controls.add(seed);controls.add(new JLabel("Keflex offset"));controls.add(offset);
        top.add(controls);
        JPanel actions=Theme.row();
        actions.add(new JLabel("Optional Keflex ingestion"));actions.add(ingest);
        actions.add(Theme.action("Compare / replay",this::compare));top.add(actions);
        JPanel plots=new JPanel(new GridLayout(1,2,12,0));
        plots.add(instrument("Keflex","File-derived, 53-bit random()",left,leftStats));
        plots.add(instrument("Mersenne Twister","Python standard random.Random",right,rightStats));
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(plots,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        toy.onConnected(()->toy.use("Reading sample...",()->toy.worker().call("toy","info"),result->{setSource((Map<?,?>)result);compare();}));
        Theme.frame(toy.frame,"Randomness / laboratory","Compare distributions, temporal structure and adjacent values. Each comparison starts fresh.");
        toy.frame.setSize(1140,760);toy.frame.setMinimumSize(new Dimension(820,640));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);
    }

    private static final class Plot extends JPanel {
        final Color color;
        Map<?,?> data=Map.of();
        Plot(Color color){this.color=color;setBackground(Theme.FIELD);}
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int x=38,w=Math.max(1,getWidth()-52),h=Math.max(1,(getHeight()-96)/3);
            if(!(data.get("values") instanceof List<?> values)){
                g.setColor(Theme.MUTED);g.drawString("No samples",14,28);g.dispose();return;
            }
            List<?> hist=(List<?>)data.get("histogram");
            int y=25;
            axes(g,"Distribution / counts",x,y,w,h);
            double peak=1;
            for(Object n:hist)peak=Math.max(peak,((Number)n).doubleValue());
            g.setColor(color);
            for(int i=0;i<hist.size();i++){
                int a=x+i*w/hist.size(),b=x+(i+1)*w/hist.size();
                int bar=(int)(((Number)hist.get(i)).doubleValue()/peak*h);
                g.fillRect(a,y+h-bar,Math.max(1,b-a-1),bar);
            }
            g.setColor(Theme.MUTED);g.drawString(Long.toString((long)peak),3,y+10);
            double expected=values.size()/(double)hist.size();
            int guide=y+h-(int)(expected/peak*h);
            g.setColor(new Color(240,192,112));g.drawLine(x,guide,x+w,guide);
            y+=h+32;
            axes(g,"Sequence / first 256 samples",x,y,w,h);
            int n=Math.min(256,values.size());
            g.setColor(color);
            for(int i=1;i<n;i++){
                int xa=x+(i-1)*w/(n-1), xb=x+i*w/(n-1);
                int ya=y+h-(int)(value(values,i-1)*h),yb=y+h-(int)(value(values,i)*h);
                g.drawLine(xa,ya,xb,yb);
            }
            y+=h+32;
            axes(g,"Lag plot / x[n] vs x[n+1]",x,y,w,h);
            g.setColor(new Color(color.getRed(),color.getGreen(),color.getBlue(),120));
            for(int i=1;i<values.size();i++){
                int px=x+(int)(value(values,i-1)*w),py=y+h-(int)(value(values,i)*h);
                g.fillOval(px-1,py-1,3,3);
            }
            g.dispose();
        }
        private static double value(List<?> values,int i){return ((Number)values.get(i)).doubleValue();}
        private static void axes(Graphics2D g,String title,int x,int y,int w,int h){
            g.setColor(Theme.MUTED);g.drawString(title,x,y-7);
            g.setColor(Theme.BORDER);
            for(int i=0;i<=4;i++){int yy=y+i*h/4;g.drawLine(x,yy,x+w,yy);}
            g.drawRect(x,y,w,h);
        }
    }
}
