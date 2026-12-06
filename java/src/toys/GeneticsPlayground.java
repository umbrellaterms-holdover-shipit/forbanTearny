package toys;

import shared.NativeToy;
import capabilities.NativeGenetics;
import java.nio.file.Path;
import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Map;

public final class GeneticsPlayground {
    private final NativeToy toy=new NativeToy("Genetics Playground");
    private final NativeGenetics genetics=new NativeGenetics();
    private final JComboBox<String> mode=new JComboBox<>(new String[]{"file","random"});
    private final JSlider share=new JSlider(0,100,50);
    private final JSpinner seed=new JSpinner(new SpinnerNumberModel(0,0,Integer.MAX_VALUE,1));
    private final JSpinner count=new JSpinner(new SpinnerNumberModel(1,1,65536,1));
    private final JSpinner offset=new JSpinner(new SpinnerNumberModel(0,0,268435456,1));
    private final JLabel summary=Theme.caption("Sample parents ready.");
    private final JLabel shareLabel=Theme.caption("A share: 50%");
    private final Strands strands=new Strands();

    public static void main(String[] args){SwingUtilities.invokeLater(GeneticsPlayground::show);}
    public static void show(){Theme.install();new GeneticsPlayground().build();}
    private void call(String op,Object... args){
        int at=(Integer)offset.getValue();
        toy.use("Genetics: "+op+"...",()->{
            switch(op){
                case "sample" -> genetics.sample();
                case "load" -> genetics.load((String)args[0],Path.of((String)args[1]));
                case "breed" -> genetics.breed((String)args[0],(Integer)args[1],(Integer)args[2]);
                case "mutate" -> genetics.mutate((Integer)args[0],(Integer)args[1]);
                default -> throw new IllegalArgumentException("Unknown operation");
            }
            return genetics.info(at);
        },v->display((Map<?,?>)v));
    }
    private void refresh(){
        int at=(Integer)offset.getValue();
        toy.use("Inspecting...",()->genetics.info(at),v->display((Map<?,?>)v));
    }
    private void display(Map<?,?> m){
        strands.data=m;strands.repaint();
        if(m.get("child") instanceof Map<?,?> child){
            long total=((Number)m.get("total_bits")).longValue(), a=((Number)m.get("a_bits")).longValue();
            summary.setText(String.format(java.util.Locale.ROOT,"%,d offspring bytes   |   %.1f%% of mask bits select A   |   %,d mutated bits vs original offspring",
                ((Number)child.get("bytes")).longValue(),100.0*a/total,((Number)m.get("changed_bits")).longValue()));
        }else summary.setText("Load parents and a mask, then breed. No offspring yet.");
    }
    private void load(String role){
        if(!toy.ready())return;
        JFileChooser c=new JFileChooser();
        if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION)call("load",role,c.getSelectedFile().getAbsolutePath());
    }
    private void build(){
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        JPanel files=Theme.row();
        files.add(Theme.action("Parent A…",()->load("a")));files.add(Theme.action("Parent B…",()->load("b")));
        files.add(Theme.action("Soil / mask…",()->load("mask")));files.add(Theme.action("Samples",()->call("sample")));
        top.add(files);
        JPanel recipe=Theme.row();recipe.add(new JLabel("Mask"));recipe.add(mode);
        share.setPreferredSize(new Dimension(115,28));recipe.add(shareLabel);recipe.add(share);
        share.addChangeListener(e->shareLabel.setText("A share: "+share.getValue()+"%"));
        mode.addActionListener(e->share.setEnabled("random".equals(mode.getSelectedItem())));share.setEnabled(false);
        recipe.add(new JLabel("Seed"));recipe.add(seed);
        recipe.add(Theme.action("Breed",()->call("breed",mode.getSelectedItem(),seed.getValue(),share.getValue())));
        recipe.add(count);recipe.add(Theme.action("Flip bits",()->call("mutate",count.getValue(),seed.getValue())));
        top.add(recipe);
        JPanel nav=Theme.row();nav.add(new JLabel("Preview offset"));nav.add(offset);nav.add(Theme.action("Inspect",this::refresh));
        nav.add(Theme.action("Save offspring…",()->{
            if(!toy.ready())return;
            JFileChooser c=new JFileChooser();c.setSelectedFile(new java.io.File("offspring.bin"));
            if(c.showSaveDialog(toy.frame)==JFileChooser.APPROVE_OPTION){
                String path=c.getSelectedFile().getAbsolutePath();
                toy.use("Saving new binary file...",()->genetics.save(Path.of(path)),v->toy.status.setText("Saved: "+v));
            }
        }));
        top.add(nav);
        JPanel card=Theme.card();card.add(summary,BorderLayout.NORTH);card.add(strands,BorderLayout.CENTER);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(card,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        Theme.frame(toy.frame,"Genetics / crossover","Two files, one inheritance mask. See the actual bits passed to their offspring.");
        toy.frame.setSize(1100,660);toy.frame.setMinimumSize(new Dimension(900,500));toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);refresh();
    }
    private static final class Strands extends JPanel{
        Map<?,?> data=Map.of();
        Strands(){setBackground(Theme.FIELD);setToolTipText("Each square represents one bit. Leftmost bit of each byte is bit 7.");}
        @Override protected void paintComponent(Graphics g){
            super.paintComponent(g);
            Graphics2D p=(Graphics2D)g.create();
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            p.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
            Object parents=data.get("parents");
            Object a=parents instanceof List<?> l?l.get(0):data.get("a");
            Object b=parents instanceof List<?> l?l.get(1):data.get("b");
            Object mask=data.get("used_mask")!=null?data.get("used_mask"):data.get("mask");
            Object[] items={a,b,mask,data.get("child")};
            String[] names={"PARENT A","PARENT B","MASK","OFFSPRING"};
            Color[] colors={Theme.ACCENT,Theme.VIOLET,Theme.MUTED, new Color(246,197,112)};
            int h=Math.max(48,(getHeight()-16)/4);
            for(int r=0;r<4;r++){
                int y=8+r*h;p.setColor(colors[r]);p.drawString(names[r],10,y+15);
                if(!(items[r] instanceof Map<?,?> m)){p.setColor(Theme.MUTED);p.drawString("—",125,y+15);continue;}
                p.setColor(Theme.TEXT);
                String label=String.valueOf(m.get("name"));if(label.length()>55)label=label.substring(0,52)+"...";
                p.drawString(label+"  ·  "+m.get("bytes")+" bytes",125,y+15);
                List<?> preview=(List<?>)m.get("preview");
                int cols=32,cell=Math.max(1,Math.min(3,(getWidth()-20)/(cols*9))),dy=cell+3;
                for(int i=0;i<preview.size();i++){
                    int val=((Number)preview.get(i)).intValue();
                    int x=10+(i%cols)*9*cell,yy=y+26+(i/cols)*dy;
                    for(int bit=0;bit<8;bit++){
                        p.setColor((val&(1<<(7-bit)))!=0?colors[r]:Theme.BORDER);
                        p.fillRect(x+bit*cell,yy,Math.max(1,cell-1),Math.max(1,cell+1));
                    }
                }
                if(r==3&&data.get("offset")!=null){p.setColor(Theme.MUTED);p.drawString("Preview: up to 64 bytes at "+data.get("offset"),10,y+26+2*dy+15);}
            }
            p.dispose();
        }
    }
}
