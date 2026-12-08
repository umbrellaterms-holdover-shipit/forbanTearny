package overtone;

import javax.swing.*;
import javax.sound.sampled.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.*;

final class MixerPanel extends JPanel {
    static final int RATE=48000, BLOCK=480;
    static final Color[] COLORS={new Color(0x55D9DF),new Color(0xB090F9),new Color(0xE9BB77),new Color(0xE98CB5)};
    final AudioSources sources;final AudioSources.Source output;
    final CopyOnWriteArrayList<Channel> channels=new CopyOnWriteArrayList<>();
    final JPanel strips=new JPanel(); final Meter masterMeter;
    final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"mixer-clock");t.setDaemon(true);return t;});
    volatile ArrayBlockingQueue<byte[]> playback=new ArrayBlockingQueue<>(6);
    volatile float masterDb=0;volatile float peakL,peakR,rms;volatile boolean clipped,closed,monitor;volatile String monitorStatus="Monitoring off";
    volatile SourceDataLine speaker;volatile int monitorGeneration;
    Mixer.Info monitorDevice;
    final JButton monitorDeviceButton=Overtone.button("Output: System default");
    final JLabel status=new JLabel("Monitoring off");final JToggleButton listen=new JToggleButton("Monitor");
    MixerPanel(AudioSources sources,String name){super(new BorderLayout(8,8));this.sources=sources;output=sources.mixOutput(name+" output");setBackground(Overtone.BG);setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        JPanel tools=new JPanel(new FlowLayout(FlowLayout.LEFT,8,0));tools.setOpaque(false);JButton add=Overtone.button("+ Channel");add.addActionListener(e->sourceMenu(add,null));tools.add(add);Chrome.style(listen);listen.setToolTipText("Use headphones to avoid microphone feedback");listen.addActionListener(e->setMonitor(listen.isSelected()));tools.add(listen);monitorDeviceButton.addActionListener(e->monitorDeviceMenu());tools.add(monitorDeviceButton);status.setForeground(Overtone.MUTED);tools.add(status);add(tools,BorderLayout.NORTH);
        strips.setLayout(new BoxLayout(strips,BoxLayout.X_AXIS));strips.setBackground(Overtone.BG);JScrollPane scroll=new JScrollPane(strips,JScrollPane.VERTICAL_SCROLLBAR_NEVER,JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);scroll.setBorder(null);scroll.getHorizontalScrollBar().setUnitIncrement(30);add(scroll,BorderLayout.CENTER);
        JPanel master=new JPanel(new BorderLayout(3,8));master.setBackground(Overtone.PANEL);master.setBorder(BorderFactory.createEmptyBorder(10,8,8,8));JLabel label=new JLabel("MASTER",SwingConstants.CENTER);label.setForeground(Overtone.INK);master.add(label,BorderLayout.NORTH);masterMeter=new Meter(null,new Color(0xB8C7F5));master.add(masterMeter,BorderLayout.CENTER);JButton reset=Overtone.button("Clear clip");reset.addActionListener(e->clipped=false);master.add(reset,BorderLayout.SOUTH);master.setPreferredSize(new Dimension(132,0));add(master,BorderLayout.EAST);
        addChannel(sources.defaultMic());clock.scheduleAtFixedRate(()->{if(!closed)render();},0,10,TimeUnit.MILLISECONDS);
    }
    void sourceMenu(JComponent anchor,Channel channel){sources.discover();JPopupMenu menu=new JPopupMenu();for(AudioSources.Source s:sources.available())if(AudioSources.canRoute(output,s))Overtone.item(menu,s.name,()->{if(channel==null)addChannel(s);else channel.change(s);});menu.addSeparator();Overtone.item(menu,"Open WAV…",()->{JFileChooser chooser=new JFileChooser();chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("WAV audio","wav","wave"));if(chooser.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){AudioSources.Source s=sources.wav(chooser.getSelectedFile());if(channel==null)addChannel(s);else channel.change(s);}});Overtone.item(menu,"Open material shelf…",()->ShelfAudio.open(this,sources,s->{if(channel==null)addChannel(s);else if(channels.contains(channel))channel.change(s);}));Overtone.item(menu,"Share mix as WAV…",()->ShelfAudio.share(this,output));menu.show(anchor,0,anchor.getHeight());}
    void addChannel(AudioSources.Source s){if(!AudioSources.canRoute(output,s))return;Channel c=new Channel(s,COLORS[channels.size()%COLORS.length]);channels.add(c);updateDependencies();strips.add(c.panel);strips.add(Box.createHorizontalStrut(6));strips.revalidate();strips.repaint();}
    void remove(Channel c){channels.remove(c);c.release();updateDependencies();int i=Arrays.asList(strips.getComponents()).indexOf(c.panel);if(i>=0){strips.remove(i);if(i<strips.getComponentCount())strips.remove(i);}strips.revalidate();strips.repaint();}
    void updateDependencies(){output.dependencies.clear();for(Channel c:channels)if(c.source!=null)output.dependencies.add(c.source);}
    static float gain(float db){return db<=-60?0:(float)Math.pow(10,db/20);}
    static float panGain(float pan,boolean right){return (float)Math.cos((right?1-pan:1+pan)*Math.PI/4);}
    synchronized void render(){if(closed)return;float[] l=new float[BLOCK],r=new float[BLOCK];boolean solo=false;for(Channel c:channels)solo|=c.solo;for(Channel c:channels){float[] samples=c.read();float g=c.mute||solo&&!c.solo?0:gain(c.db);float gl=g*panGain(c.pan,false),gr=g*panGain(c.pan,true);float pl=0,pr=0,sum=0;for(int i=0;i<BLOCK;i++){float a=samples[i]*gl,b=samples[i]*gr;l[i]+=a;r[i]+=b;pl=Math.max(pl,Math.abs(a));pr=Math.max(pr,Math.abs(b));sum+=(a*a+b*b)*.5f;}c.peakL=Math.max(pl,c.peakL*.92f);c.peakR=Math.max(pr,c.peakR*.92f);c.rms=(float)Math.sqrt(sum/BLOCK);if(pl>1||pr>1)c.clipped=true;}
        float g=gain(masterDb),pl=0,pr=0,sum=0;for(int i=0;i<BLOCK;i++){l[i]*=g;r[i]*=g;pl=Math.max(pl,Math.abs(l[i]));pr=Math.max(pr,Math.abs(r[i]));sum+=(l[i]*l[i]+r[i]*r[i])*.5f;}peakL=Math.max(pl,peakL*.92f);peakR=Math.max(pr,peakR*.92f);rms=(float)Math.sqrt(sum/BLOCK);if(pl>1||pr>1)clipped=true;output.appendMix(l,r);if(monitor){byte[] bytes=new byte[BLOCK*4];for(int i=0;i<BLOCK;i++){short a=pcm(l[i]),b=pcm(r[i]);bytes[4*i]=(byte)a;bytes[4*i+1]=(byte)(a>>8);bytes[4*i+2]=(byte)b;bytes[4*i+3]=(byte)(b>>8);}ArrayBlockingQueue<byte[]> queue=playback;if(!queue.offer(bytes)){queue.poll();queue.offer(bytes);}}}
    static short pcm(float a){return (short)Math.round(Math.max(-1,Math.min(32767f/32768,a))*32768);}
    static String deviceKey(Mixer.Info info){return info==null?"default":info.getName()+"|"+info.getVendor()+"|"+info.getDescription()+"|"+info.getVersion();}
    static java.util.List<Mixer.Info> monitorDevices(){
        java.util.List<Mixer.Info> result=new java.util.ArrayList<>();
        for(Mixer.Info info:AudioSystem.getMixerInfo())try{
            for(Line.Info line:AudioSystem.getMixer(info).getSourceLineInfo())
                if(SourceDataLine.class.isAssignableFrom(line.getLineClass())){result.add(info);break;}
        }catch(RuntimeException ignored){}
        return result;
    }
    String selectedMonitorKey="default";
    void monitorDeviceMenu(){
        JPopupMenu menu=new JPopupMenu();ButtonGroup group=new ButtonGroup();
        java.util.List<Mixer.Info> devices=monitorDevices();devices.add(0,null);
        for(Mixer.Info info:devices){
            JRadioButtonMenuItem item=new JRadioButtonMenuItem(info==null?"System default":info.getName(),deviceKey(info).equals(selectedMonitorKey));
            if(info!=null)item.setToolTipText(info.getDescription()+" · "+info.getVendor());
            group.add(item);menu.add(item);item.addActionListener(e->selectMonitorDevice(deviceKey(info)));
        }
        menu.addSeparator();Overtone.item(menu,"Reconnect monitor",()->setMonitor(true));
        menu.show(monitorDeviceButton,0,monitorDeviceButton.getHeight());
    }
    synchronized void selectMonitorDevice(String key){
        selectedMonitorKey=key;monitorDevice=null;
        for(Mixer.Info info:monitorDevices())if(deviceKey(info).equals(key)){monitorDevice=info;break;}
        String name=key.equals("default")?"System default":monitorDevice==null?"Unavailable device":monitorDevice.getName();
        monitorDeviceButton.setText("Output: "+(name.length()>26?name.substring(0,25)+"…":name));
        monitorDeviceButton.setToolTipText(key.equals("default")?name:key);
        if(monitor)setMonitor(true);
    }
    synchronized void setMonitor(boolean on){
        monitor=on&&!closed;int ticket=++monitorGeneration;
        ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(6);playback=queue;
        SourceDataLine old=speaker;speaker=null;
        if(old!=null){Thread closer=new Thread(old::close,"close-monitor");closer.setDaemon(true);closer.start();}
        if(!monitor){monitorStatus="Monitoring off";return;}
        Mixer.Info device=null;
        if(!selectedMonitorKey.equals("default")){
            for(Mixer.Info info:monitorDevices())if(deviceKey(info).equals(selectedMonitorKey)){device=info;break;}
            if(device==null){monitor=false;monitorStatus="Selected output unavailable";return;}
        }
        final Mixer.Info target=device;monitorStatus="Opening output…";
        Thread worker=new Thread(()->{
            SourceDataLine line=null;
            try{
                AudioFormat fmt=new AudioFormat(RATE,16,2,true,false);
                line=target==null?AudioSystem.getSourceDataLine(fmt):AudioSystem.getSourceDataLine(fmt,target);
                line.open(fmt,BLOCK*4*4);
                synchronized(this){
                    if(ticket!=monitorGeneration||closed)return;
                    speaker=line;line.start();monitorStatus="Monitoring on";
                }
                while(monitor&&ticket==monitorGeneration&&!closed){
                    byte[] bytes=queue.poll(100,TimeUnit.MILLISECONDS);
                    if(bytes!=null&&ticket==monitorGeneration)line.write(bytes,0,bytes.length);
                }
            }catch(Exception ex){
                synchronized(this){if(ticket==monitorGeneration){monitor=false;monitorStatus="Output unavailable";}}
            }finally{
                if(line!=null)line.close();
                synchronized(this){if(speaker==line)speaker=null;}
            }
        },"mixer-monitor");
        worker.setDaemon(true);worker.start();
    }
    void refresh(){status.setText(monitorStatus);if(listen.isSelected()!=monitor)listen.setSelected(monitor);masterMeter.repaint();for(Channel c:channels){c.meter.repaint();if(c.source!=null)c.sourceButton.setToolTipText(c.source.status);}}
    synchronized void close(){closed=true;setMonitor(false);clock.shutdownNow();for(Channel c:channels)c.release();channels.clear();sources.removeMix(output);}
    final class Channel {
        volatile AudioSources.Source source;double cursor=-1;int generation=-1;volatile float db=0,pan,peakL,peakR,rms;volatile boolean mute,solo,clipped;final JPanel panel=new JPanel(new BorderLayout(2,7));final JButton sourceButton=Overtone.button("Source");final Meter meter;final JToggleButton m=new JToggleButton("M"),so=new JToggleButton("S");final JSlider panSlider=new JSlider(-100,100,0);
        Channel(AudioSources.Source s,Color color){panel.setBackground(Overtone.PANEL);panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(3,0,0,0,color),BorderFactory.createEmptyBorder(8,7,7,7)));panel.setPreferredSize(new Dimension(146,0));panel.setMinimumSize(new Dimension(146,100));panel.setMaximumSize(new Dimension(146,Integer.MAX_VALUE));
            JPanel top=new JPanel();top.setOpaque(false);top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));JPanel row=new JPanel(new BorderLayout(3,0));row.setOpaque(false);sourceButton.addActionListener(e->sourceMenu(sourceButton,this));row.add(sourceButton,BorderLayout.CENTER);JButton x=Overtone.button("×");x.addActionListener(e->remove(this));row.add(x,BorderLayout.EAST);top.add(row);JSlider p=panSlider;p.setOpaque(false);p.setToolTipText("Stereo pan · double-click to center");p.addChangeListener(e->pan=p.getValue()/100f);p.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()==2)p.setValue(0);}});top.add(p);JLabel panLabel=new JLabel("PAN",SwingConstants.CENTER);panLabel.setForeground(Overtone.MUTED);panLabel.setAlignmentX(.5f);top.add(panLabel);panel.add(top,BorderLayout.NORTH);
            meter=new Meter(this,color);panel.add(meter,BorderLayout.CENTER);JPanel buttons=new JPanel(new FlowLayout(FlowLayout.CENTER,4,0));buttons.setOpaque(false);Chrome.style(m);Chrome.style(so);m.setToolTipText("Mute");so.setToolTipText("Solo");m.addActionListener(e->mute=m.isSelected());so.addActionListener(e->solo=so.isSelected());buttons.add(m);buttons.add(so);JButton clear=Overtone.button("C");clear.setToolTipText("Clear clipping indicator");clear.addActionListener(e->clipped=false);buttons.add(clear);panel.add(buttons,BorderLayout.SOUTH);change(s);}
        void restoreControls(float gain,float balance,boolean muted,boolean soloed){db=gain;panSlider.setValue(Math.round(balance*100));pan=balance;m.setSelected(muted);so.setSelected(soloed);mute=muted;solo=soloed;}
        synchronized void change(AudioSources.Source s){if(source==s||!AudioSources.canRoute(output,s))return;if(source!=null)source.release();source=s;s.retain();cursor=-1;generation=-1;String n=s.name;sourceButton.setText(n.length()>13?n.substring(0,12)+"…":n);sourceButton.setToolTipText(n);updateDependencies();}
        synchronized void release(){if(source!=null){source.release();source=null;}}
        synchronized float[] read(){float[] a=new float[BLOCK];AudioSources.Source s=source;if(s==null||s.retired)return a;double step=s.rate/RATE;if(s.live){synchronized(s){if(s.count<2)return a;long oldest=s.totalSamples-s.count;if(generation!=s.generation||cursor<oldest||cursor<s.totalSamples-s.rate*.25){generation=s.generation;cursor=Math.max(oldest,s.totalSamples-s.rate*.06);}for(int i=0;i<BLOCK;i++){long pos=(long)cursor;if(pos+1>=s.totalSamples)break;int idx=(int)((s.write-(s.totalSamples-pos)+s.ring.length)%s.ring.length);double frac=cursor-pos;a[i]=(float)(s.ring[idx]*(1-frac)+s.ring[(idx+1)%s.ring.length]*frac);cursor+=step;}}}else{float[] f=s.frame;if(f.length==0)return a;if(cursor<0)cursor=0;for(int i=0;i<BLOCK;i++){int pos=(int)cursor;double frac=cursor-pos;a[i]=(float)(f[pos]*(1-frac)+f[(pos+1)%f.length]*frac);cursor=(cursor+step)%f.length;}}return a;}
    }
    final class Meter extends JComponent {
        final Channel c;final Color color;Meter(Channel c,Color color){this.c=c;this.color=color;setMinimumSize(new Dimension(80,85));setToolTipText("Drag fader · double-click for 0 dB");MouseAdapter m=new MouseAdapter(){void adjust(MouseEvent e){int top=12,bottom=Math.max(top+1,getHeight()-56);float db=Math.max(-60,Math.min(6,6-66f*(e.getY()-top)/(bottom-top)));if(c==null)masterDb=db;else c.db=db;repaint();}public void mousePressed(MouseEvent e){if(e.getClickCount()==2){if(c==null)masterDb=0;else c.db=0;repaint();}else adjust(e);}public void mouseDragged(MouseEvent e){adjust(e);}};addMouseListener(m);addMouseMotionListener(m);}
        float db(float a){return 20*(float)Math.log10(Math.max(.000001,a));}
        @Override protected void paintComponent(Graphics graphics){Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);int w=getWidth(),top=12,bottom=getHeight()-56,h=bottom-top;if(h<12){g.dispose();return;}float gain=c==null?masterDb:c.db,pl=c==null?peakL:c.peakL,pr=c==null?peakR:c.peakR,rr=c==null?rms:c.rms;boolean clip=c==null?clipped:c.clipped;int rail=15,mx=w-30;
            g.setColor(Overtone.BG);g.fillRoundRect(rail,top,5,h,4,4);g.setFont(new Font("Dialog",Font.PLAIN,10));for(int d:new int[]{6,0,-12,-24,-36,-48,-60}){int y=top+Math.round((6-d)*h/66f);g.setColor(new Color(0x46516A));g.drawLine(rail+12,y,rail+17,y);g.setColor(Overtone.MUTED);g.drawString(Integer.toString(d),rail+20,y+3);}for(int i=0;i<2;i++){float p=i==0?pl:pr;int x=mx+i*10;g.setColor(new Color(0x242C40));g.fillRoundRect(x,top,7,h,3,3);int y=top+Math.round((6-Math.max(-60,Math.min(6,db(p))))*h/66f);if(p>0){g.setPaint(new GradientPaint(0,bottom,new Color(0x35C8AA),0,top,new Color(0xF5A964)));g.fillRoundRect(x,y,7,bottom-y,3,3);}}
            int fy=top+Math.round((6-gain)*h/66);g.setPaint(new GradientPaint(0,fy-7,new Color(0xE3E9F8),0,fy+7,new Color(0x8391B0)));g.fillRoundRect(rail-8,fy-7,21,14,5,5);g.setColor(new Color(0x46516A));g.drawLine(rail-4,fy,rail+9,fy);g.setColor(color);g.setFont(new Font("Dialog",Font.BOLD,13));g.drawString(String.format(Locale.ROOT,"%+.1f dB",gain),6,bottom+21);g.setFont(new Font("Dialog",Font.PLAIN,10));g.setColor(Overtone.MUTED);g.drawString(String.format(Locale.ROOT,"RMS %.0f dB",db(rr)),6,bottom+37);if(clip){g.setColor(new Color(0xFF727E));g.fillOval(w-13,bottom+10,7,7);}g.dispose();}
    }
}
