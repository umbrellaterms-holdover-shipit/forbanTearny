package maritime;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Path2D;
import java.nio.file.Path;
import java.util.*;
import java.util.List;

/** Live, read-only filesystem survey; Swing paints independently of the scan. */
final class StartupSurvey implements AutoCloseable {
    static final String[] BINS={"0 B","1–99 B","100 B–1 KB","1–10 KB","10–100 KB","100 KB–1 MB","1–10 MB","10–100 MB","100 MB–1 GB","1 GB+"};
    record Group(String name,long files){}
    record Snapshot(String phase,String path,long files,long dirs,long errors,long bytes,long total,long elapsed,long[] sizes,List<Group> groups,boolean scanning){}
    static final class Stats {
        final Path root;
        final Survey06.Cancel cancel=new Survey06.Cancel();
        final long start=System.nanoTime();
        final long[] sizes=new long[BINS.length];
        final Map<String,Long> groups=new HashMap<>();
        String phase="Preparing survey",path="";
        long files,dirs,errors,bytes,total=-1;
        boolean scanning;
        Stats(Path root){this.root=root;}
        synchronized void phase(String value,long expected,boolean scan){
            phase=value;total=expected;scanning=scan;path="";
        }
        synchronized void reset(){
            files=dirs=errors=bytes=0;Arrays.fill(sizes,0);groups.clear();
        }
        synchronized void directory(Path p){dirs++;path=p.toString();}
        synchronized void error(){errors++;}
        synchronized void file(Path p,long size){
            files++;bytes+=Math.max(0,size);
            int bin=0;
            if(size>0){bin=1;long bound=100;while(bin<BINS.length-1&&size>=bound){bin++;bound*=10;}}
            sizes[bin]++;
            Path rel=root.relativize(p);
            String group=rel.getNameCount()>1?rel.getName(0).toString():"(root files)";
            groups.merge(group,1L,Long::sum);
            if((files&127)==1)path=p.toString();
        }
        synchronized Snapshot snapshot(){
            List<Group> top=groups.entrySet().stream().map(e->new Group(e.getKey(),e.getValue()))
                .sorted(Comparator.comparingLong(Group::files).reversed().thenComparing(Group::name)).limit(8).toList();
            return new Snapshot(phase,path,files,dirs,errors,bytes,total,(System.nanoTime()-start)/1_000_000_000L,sizes.clone(),top,scanning);
        }
    }
    static final Color BG=HarborUI06.BG,PANEL=HarborUI06.PANEL,LINE=HarborUI06.LINE,
        WHITE=HarborUI06.WHITE,MUTED=HarborUI06.MUTED,AQUA=HarborUI06.AQUA,GOLD=HarborUI06.GOLD;
    final Stats stats;
    JFrame frame;
    javax.swing.Timer timer;
    StartupSurvey(Path root)throws Exception{
        stats=new Stats(root);
        SwingUtilities.invokeAndWait(()->{
            frame=new JFrame("Maritime Age | Filesystem survey");
            Dashboard dash=new Dashboard(stats);
            frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            JButton cancelButton=HarborUI06.button("Cancel startup",false);
            Runnable requestCancel=()->{
                if(stats.cancel.requested())return;
                if(HarborUI06.confirm(frame,"Cancel survey","Stop surveying? Your world remains available in the launcher.","Stop survey")){
                    stats.cancel.request();cancelButton.setEnabled(false);
                }
            };
            cancelButton.addActionListener(e->requestCancel.run());
            frame.addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent event){requestCancel.run();}});
            JPanel page=new JPanel(new BorderLayout());page.setBackground(BG);page.add(dash,BorderLayout.CENTER);
            JPanel footer=new JPanel(new FlowLayout(FlowLayout.RIGHT));footer.setBackground(BG);footer.setBorder(BorderFactory.createEmptyBorder(0,28,14,28));footer.add(cancelButton);page.add(footer,BorderLayout.SOUTH);
            frame.setContentPane(page);frame.setSize(1100,760);frame.setMinimumSize(new Dimension(850,620));
            frame.setLocationRelativeTo(null);frame.setVisible(true);
            timer=new javax.swing.Timer(250,e->{dash.tick();dash.repaint();});timer.start();
        });
    }
    void failed(Throwable failure)throws Exception{
        SwingUtilities.invokeAndWait(()->HarborUI06.alert(frame,"Maritime Age | Startup failed",String.valueOf(failure.getMessage())));
    }
    public void close(){
        try{SwingUtilities.invokeAndWait(()->{timer.stop();frame.dispose();});}
        catch(Exception e){throw new IllegalStateException("Close startup survey",e);}
    }
    static String count(long n){return String.format(Locale.ROOT,"%,d",n);}
    static String bytes(long n){
        double v=n;String[] units={"B","KiB","MiB","GiB","TiB","PiB"};
        int i=0;while(v>=1024&&i<units.length-1){v/=1024;i++;}
        return String.format(Locale.ROOT,i==0?"%.0f %s":"%.1f %s",v,units[i]);
    }
    static final class Dashboard extends JPanel {
        final Stats stats;
        final ArrayDeque<Double> rates=new ArrayDeque<>();
        long lastFiles,lastNano=System.nanoTime();
        double rate;
        Dashboard(Stats stats){this.stats=stats;setBackground(BG);}
        void tick(){
            long now=System.nanoTime(),files=stats.snapshot().files();
            rate=Math.max(0,(files-lastFiles)*1e9/Math.max(1,now-lastNano));
            lastFiles=files;lastNano=now;
            rates.addLast(rate);while(rates.size()>120)rates.removeFirst();
        }
        static void text(Graphics2D g,String s,int x,int y,int size,Color c){
            g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,size));g.setColor(c);g.drawString(s,x,y);
        }
        static void card(Graphics2D g,int x,int y,int w,int h){
            g.setColor(PANEL);g.fillRoundRect(x,y,w,h,14,14);
            g.setColor(LINE);g.drawRoundRect(x,y,w,h,14,14);
        }
        static String fit(Graphics2D g,String s,int max){
            if(g.getFontMetrics().stringWidth(s)<=max)return s;
            int lo=0,hi=s.length();
            while(lo<hi){int mid=(lo+hi+1)/2;if(g.getFontMetrics().stringWidth("…"+s.substring(s.length()-mid))<=max)lo=mid;else hi=mid-1;}
            return "…"+s.substring(s.length()-lo);
        }
        static void stat(Graphics2D g,String label,String value,int x,int y,int w){
            card(g,x,y,w,76);text(g,label,x+14,y+21,12,MUTED);text(g,value,x+14,y+53,27,WHITE);
        }
        protected void paintComponent(Graphics original){
            super.paintComponent(original);Graphics2D g=(Graphics2D)original.create();
            try{
                g.scale(getWidth()/1100.0,getHeight()/720.0);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                Snapshot s=stats.snapshot();
                text(g,"MARITIME AGE  /  CARTOGRAPHY",28,39,15,AQUA);
                text(g,stats.cancel.requested()?"Cancelling safely…":s.phase(),28,78,29,WHITE);
                text(g,"Mapping local information into matter",28,102,14,MUTED);
                text(g,String.format(Locale.ROOT,"%02d:%02d elapsed",s.elapsed()/60,s.elapsed()%60),925,45,16,MUTED);
                stat(g,"FILES CATALOGUED",count(s.files()),28,126,250);
                stat(g,"BYTES REPRESENTED",bytes(s.bytes()),292,126,250);
                stat(g,s.scanning()?"DIRECTORIES VISITED":"ENTRIES SKIPPED",count(s.scanning()?s.dirs():s.errors()),556,126,250);
                stat(g,"FILES / SECOND",count(Math.round(rate)),820,126,252);
                card(g,28,218,512,292);card(g,554,218,518,292);
                text(g,"FILE SIZE DISTRIBUTION",46,245,15,WHITE);
                text(g,"Number of files by size",46,265,12,MUTED);
                long max=1;for(long v:s.sizes())max=Math.max(max,v);
                for(int i=0;i<BINS.length;i++){
                    int y=282+i*21;long value=s.sizes()[i];
                    text(g,BINS[i],46,y+12,11,MUTED);
                    g.setColor(LINE);g.fillRoundRect(163,y,264,12,6,6);
                    g.setColor(AQUA);int w=(int)(264*value/(double)max);if(value>0)g.fillRoundRect(163,y,Math.max(1,w),12,6,6);
                    text(g,count(value),437,y+11,11,WHITE);
                }
                text(g,"DIRECTORY LANDSCAPE",572,245,15,WHITE);
                text(g,"Largest top-level groups by file count",572,265,12,MUTED);
                long groupMax=s.groups().isEmpty()?1:s.groups().get(0).files();
                for(int i=0;i<s.groups().size();i++){
                    var group=s.groups().get(i);int y=285+i*25;
                    text(g,fit(g,group.name(),143),572,y+13,12,MUTED);
                    g.setColor(LINE);g.fillRoundRect(724,y,244,15,6,6);
                    g.setColor(i==0?GOLD:AQUA);g.fillRoundRect(724,y,Math.max(1,(int)(244*group.files()/(double)groupMax)),15,6,6);
                    text(g,count(group.files()),978,y+13,12,WHITE);
                }
                if(s.groups().isEmpty())text(g,"Waiting for the first files…",572,310,14,MUTED);
                card(g,28,524,1044,124);
                text(g,"SURVEY ACTIVITY  /  LAST 30 SECONDS",46,549,13,WHITE);
                double peak=1;for(double v:rates)peak=Math.max(peak,v);
                for(int k=0;k<3;k++){g.setColor(LINE);g.drawLine(46,568+k*24,1048,568+k*24);}
                Path2D line=new Path2D.Double();int i=0;
                for(double v:rates){double x=46+(120-rates.size()+i)*1002.0/119,y=616-48*v/peak;if(i++==0)line.moveTo(x,y);else line.lineTo(x,y);}
                if(!rates.isEmpty()){g.setColor(AQUA);g.setStroke(new BasicStroke(2));g.draw(line);}
                text(g,count(Math.round(peak))+" / s peak",922,567,11,MUTED);
                // Only show percentages for a known entry count. Unknown-length
                // discovery uses an indeterminate stripe rather than a fake ETA.
                g.setColor(LINE);g.fillRoundRect(28,664,1044,8,8,8);g.setColor(AQUA);
                if(s.total()>0){double ratio=Math.max(0,Math.min(1,s.files()/(double)s.total()));g.fillRoundRect(28,664,(int)(1044*ratio),8,8,8);}
                else if(s.total()==0)g.fillRoundRect(28,664,1044,8,8,8);
                else{int x=(int)((System.nanoTime()/10_000_000L)%844);g.fillRoundRect(28+x,664,200,8,8,8);}
                String status=s.path().isEmpty()?stats.root.toString():s.path();
                text(g,fit(g,status,1018),28,694,12,MUTED);
                if(s.errors()>0)text(g,count(s.errors())+" skipped / inaccessible",845,102,12,GOLD);
            }finally{g.dispose();}
        }
    }
    public static void main(String[] args){
        Path root=Path.of("fixture").toAbsolutePath();Stats stats=new Stats(root);
        stats.phase("Survey",3,true);stats.directory(root);stats.file(root.resolve("a"),0);
        stats.file(root.resolve("dir/b"),100);stats.file(root.resolve("dir/c"),1_000_000_000);stats.error();
        Snapshot s=stats.snapshot();
        if(s.files()!=3||s.dirs()!=1||s.errors()!=1||s.bytes()!=1_000_000_100L||s.sizes()[0]!=1||s.sizes()[2]!=1||s.sizes()[9]!=1||s.groups().get(0).files()!=2)
            throw new AssertionError("Survey statistics");
        var panel=new Dashboard(stats);panel.setSize(1100,720);panel.tick();
        var image=new java.awt.image.BufferedImage(1100,720,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();try{panel.paint(g);}finally{g.dispose();}
        stats.reset();if(stats.snapshot().files()!=0)throw new AssertionError("Survey reset");
        System.out.println("Startup survey statistics and headless dashboard paint passed.");
    }
}
