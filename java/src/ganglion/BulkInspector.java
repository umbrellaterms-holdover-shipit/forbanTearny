package ganglion;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

/** Selection inspector. Each edit changes only the named property, never other mixed values. */
final class BulkInspector {
    static JPanel card(Color accent){
        JPanel p=new JPanel();p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));p.setBackground(Ganglion.PANEL);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,3,0,0,accent),new EmptyBorder(10,10,10,10)));p.setAlignmentX(0);return p;
    }
    static void addCard(JPanel parent,JPanel card){card.setMaximumSize(new Dimension(Integer.MAX_VALUE,card.getPreferredSize().height));parent.add(card);parent.add(Box.createVerticalStrut(9));}
    static void field(JPanel parent,String name,JComponent c){
        JLabel label=new JLabel(name);label.setFont(new Font("Dialog",Font.BOLD,10));label.setForeground(Ganglion.MUTED);label.setAlignmentX(0);parent.add(label);parent.add(Box.createVerticalStrut(3));
        c.setAlignmentX(0);c.setMaximumSize(new Dimension(Integer.MAX_VALUE,Math.max(30,c.getPreferredSize().height)));parent.add(c);parent.add(Box.createVerticalStrut(10));
    }
    static void title(JPanel p,String title,Color color){JLabel l=new JLabel(title);l.setFont(new Font("Dialog",Font.BOLD,15));l.setForeground(color);l.setAlignmentX(0);p.add(l);p.add(Box.createVerticalStrut(8));}
    static void action(JPanel p,String name,Runnable action){JButton b=Ganglion.button(name);b.setAlignmentX(0);b.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));b.addActionListener(e->action.run());p.add(b);p.add(Box.createVerticalStrut(5));}
    static List<Engine.Node> selection(Ganglion app){return app.nodes.stream().filter(n->app.selectedNodes.isEmpty()||app.selectedNodes.contains(n.id())).toList();}
    static void build(Ganglion app){
        var selected=selection(app);if(selected.isEmpty()){title(app.inspector,"Empty graph",Ganglion.MUTED);return;}
        JPanel summary=card(Ganglion.TEAL);title(summary,app.selectedNodes.isEmpty()?"Graph · "+selected.size()+" nodes":selected.size()+" selected",Ganglion.INK);
        JLabel hint=new JLabel("<html>Edits apply to the indicated group.<br>Mixed settings stay unchanged until applied.</html>");hint.setForeground(Ganglion.MUTED);summary.add(hint);summary.add(Box.createVerticalStrut(9));
        action(summary,"Increase connectivity",app::increaseConnectivity);action(summary,"Fit in canvas",()->app.canvas.fit(selected));if(!app.selectedNodes.isEmpty())action(summary,"Clear selection",()->app.choose(null));addCard(app.inspector,summary);
        List<Engine.Node> learners=selected.stream().filter(n->Engine.trainable(n.kind())).toList();
        if(!learners.isEmpty()){JPanel p=card(Ganglion.MINT);title(p,"Learning · "+learners.size(),Ganglion.MINT);learning(app,p,learners);addCard(app.inspector,p);}
        Map<String,List<Engine.Node>> groups=new TreeMap<>();for(var n:selected)groups.computeIfAbsent(n.kind(),k->new ArrayList<>()).add(n);
        for(var group:groups.entrySet()){
            String kind=group.getKey();var members=group.getValue();JPanel p=card(Ganglion.color(kind));title(p,Ganglion.displayKind(kind)+"  ·  "+members.size(),Ganglion.color(kind));
            action(p,"Select this type",()->app.chooseNodes(members.stream().map(Engine.Node::id).toList()));
            if(Engine.trainable(kind)||Set.of("Gain","Keflex","File","Delay","GRU","Body Sensors","Muscle Output").contains(kind)){
                int min=Set.of("Keflex","File").contains(kind)?0:1;
                int max=Engine.trainable(kind)?Integer.MAX_VALUE:kind.equals("Keflex")||kind.equals("File")?8192:1024;
                number(app,p,members,kind.equals("Gain")?"Gain (%)":kind.equals("Conv2D")?"Output channels":"Units",n->n.units(),min,max,true,(n,v)->n.config(v.intValue(),n.activation(),n.file(),n.ingest()));
            }
            if(kind.equals("Conv2D"))surface(app,p,members);
            if(kind.equals("Delay"))number(app,p,members,"Delay (ms)",n->DelayMemory.requested(n,app.engine.interval),1,10000,true,(n,v)->n.config(n.units(),n.activation(),DelayMemory.setting(v.intValue()),n.ingest()));
            if(kind.equals("Repeat")){
                number(app,p,members,"Record milliseconds",n->RepeatMemory.Config.parse(n.file()).millis(),1,10000,true,(n,v)->RepeatMemory.configure(n,new RepeatMemory.Config(v.intValue(),RepeatMemory.Config.parse(n.file()).repeats())));
                number(app,p,members,"Play count",n->RepeatMemory.Config.parse(n.file()).repeats(),1,100,true,(n,v)->RepeatMemory.configure(n,new RepeatMemory.Config(RepeatMemory.Config.parse(n.file()).millis(),v.intValue())));
            }
            if(kind.equals("Keflex")){
                choice(app,p,members,"Ingest each tick",n->n.ingest(),new Boolean[]{true,false},(n,v)->n.config(n.units(),n.activation(),n.file(),v));
                choice(app,p,members,"Callable ingestion",n->n.scalarFunction(),new Boolean[]{true,false},(n,v)->n.scalar(v));
                action(p,"Reroll independently",()->apply(app,members,n->n.config(n.units(),n.activation(),Engine.randomSpec(Engine.randomFolder(n.file())),n.ingest())));
                action(p,"Choose random file pool",()->{JFileChooser fc=new JFileChooser();fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);if(fc.showOpenDialog(app)==JFileChooser.APPROVE_OPTION)apply(app,members,n->n.config(n.units(),n.activation(),Engine.randomSpec(fc.getSelectedFile().getAbsolutePath()),n.ingest()));});
            }
            if(kind.equals("Microphone")){var devices=Ganglion.nodeMicSelector(members.get(0).file(),app.engine.defaultMicrophone);devices.setSelectedIndex(-1);JButton set=Ganglion.button("Apply");set.addActionListener(e->{var d=(Microphones.Device)devices.getSelectedItem();if(d!=null)apply(app,members,n->n.config(n.units(),n.activation(),d.id(),n.ingest()));});field(p,"Input device",Ganglion.pair(devices,set));}
            if(kind.equals("Mixer")){var devices=Ganglion.outputSelector(members.get(0).file());devices.setSelectedIndex(-1);JButton set=Ganglion.button("Apply");set.addActionListener(e->{var d=(OutputDevices.Device)devices.getSelectedItem();if(d!=null)apply(app,members,n->n.config(n.units(),n.activation(),d.id(),n.ingest()));});field(p,"Output device",Ganglion.pair(devices,set));}
            if(kind.equals("Webcam"))action(p,"Set capture mapping",()->{var c=Ganglion.chooseWebcam(app,Webcam.Config.parse(members.get(0).file()));if(c!=null)apply(app,members,n->n.config(n.units(),n.activation(),c.encode(),n.ingest()));});
            if(Set.of("Keflex","File","WAV").contains(kind))action(p,"Choose shared file",()->{var fc=new JFileChooser();if(fc.showOpenDialog(app)==JFileChooser.APPROVE_OPTION)apply(app,members,n->n.config(n.units(),n.activation(),fc.getSelectedFile().getAbsolutePath(),n.ingest()));});
            number(app,p,members,"Box width",n->n.width(),154,1600,true,(n,v)->n.resize(v.intValue(),n.height()));
            number(app,p,members,"Box height",n->n.height(),100,1200,true,(n,v)->n.resize(n.width(),v.intValue()));
            if(Engine.trainable(kind))learning(app,p,members);
            addCard(app.inspector,p);
        }
    }
    static void learning(Ganglion app,JPanel p,List<Engine.Node> nodes){
        choice(app,p,nodes,"Learning enabled",n->n.learning().enabled(),new Boolean[]{true,false},(n,v)->n.learn(n.learning().config(v,n.learning().rate(),n.learning().every())));
        number(app,p,nodes,"Mutation step",n->n.learning().rate(),.0001,1,false,(n,v)->n.learn(n.learning().config(n.learning().enabled(),v.doubleValue(),n.learning().every())));
        number(app,p,nodes,"Learn every N ticks",n->n.learning().every(),1,1000,true,(n,v)->n.learn(n.learning().config(n.learning().enabled(),n.learning().rate(),v.intValue())));
    }
    static void surface(Ganglion app,JPanel p,List<Engine.Node> nodes){
        number(app,p,nodes,"Pixel width",n->SurfaceArt.config(n).width(),1,Integer.MAX_VALUE,true,(n,v)->surface(n,c->new SurfaceArt.Config(v.intValue(),c.height(),c.mode(),c.range(),c.palette(),c.channel(),c.gain(),c.bias(),c.gamma(),c.smooth())));
        number(app,p,nodes,"Pixel height",n->SurfaceArt.config(n).height(),1,Integer.MAX_VALUE,true,(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),v.intValue(),c.mode(),c.range(),c.palette(),c.channel(),c.gain(),c.bias(),c.gamma(),c.smooth())));
        choice(app,p,nodes,"Color mode",n->SurfaceArt.config(n).mode(),SurfaceArt.Mode.values(),(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),c.height(),v,c.range(),c.palette(),c.channel(),c.gain(),c.bias(),c.gamma(),c.smooth())));
        choice(app,p,nodes,"Range",n->SurfaceArt.config(n).range(),SurfaceArt.Range.values(),(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),c.height(),c.mode(),v,c.palette(),c.channel(),c.gain(),c.bias(),c.gamma(),c.smooth())));
        choice(app,p,nodes,"Palette",n->SurfaceArt.config(n).palette(),SurfaceArt.Palette.values(),(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),c.height(),c.mode(),c.range(),v,c.channel(),c.gain(),c.bias(),c.gamma(),c.smooth())));
        number(app,p,nodes,"Channel (1-based)",n->SurfaceArt.config(n).channel()+1,1,Integer.MAX_VALUE,true,(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),c.height(),c.mode(),c.range(),c.palette(),v.intValue()-1,c.gain(),c.bias(),c.gamma(),c.smooth())));
        number(app,p,nodes,"Color gain",n->SurfaceArt.config(n).gain(),-Double.MAX_VALUE,Double.MAX_VALUE,false,(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),c.height(),c.mode(),c.range(),c.palette(),c.channel(),v.doubleValue(),c.bias(),c.gamma(),c.smooth())));
        number(app,p,nodes,"Color bias",n->SurfaceArt.config(n).bias(),-Double.MAX_VALUE,Double.MAX_VALUE,false,(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),c.height(),c.mode(),c.range(),c.palette(),c.channel(),c.gain(),v.doubleValue(),c.gamma(),c.smooth())));
        number(app,p,nodes,"Gamma",n->SurfaceArt.config(n).gamma(),Double.MIN_VALUE,Double.MAX_VALUE,false,(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),c.height(),c.mode(),c.range(),c.palette(),c.channel(),c.gain(),c.bias(),v.doubleValue(),c.smooth())));
        choice(app,p,nodes,"Smooth preview",n->SurfaceArt.config(n).smooth(),new Boolean[]{true,false},(n,v)->surface(n,c->new SurfaceArt.Config(c.width(),c.height(),c.mode(),c.range(),c.palette(),c.channel(),c.gain(),c.bias(),c.gamma(),v)));
    }
    static Engine.Node surface(Engine.Node n,UnaryOperator<SurfaceArt.Config> edit){return n.config(n.units(),n.activation(),edit.apply(SurfaceArt.config(n)).encode(),n.ingest());}
    static <T> T common(List<Engine.Node> ns,Function<Engine.Node,T> get){T value=get.apply(ns.get(0));return ns.stream().allMatch(n->Objects.equals(value,get.apply(n)))?value:null;}
    static void number(Ganglion app,JPanel p,List<Engine.Node> ns,String label,Function<Engine.Node,Number> get,double min,double max,boolean integer,BiFunction<Engine.Node,Number,Engine.Node> edit){
        Number initial=common(ns,get);JTextField value=new JTextField(initial==null?"":initial.toString());value.setToolTipText(initial==null?"Mixed values; enter a new value":"Current shared value");JButton set=Ganglion.button("Apply");
        Runnable action=()->{try{double d=Double.parseDouble(value.getText().strip());if(!Double.isFinite(d)||d<min||d>max||integer&&d!=Math.rint(d))throw new IllegalArgumentException("Invalid value");Number v=integer?Integer.valueOf((int)d):Double.valueOf(d);apply(app,ns,n->edit.apply(n,v));}catch(Exception ex){app.notifyAction(label+": enter a valid value");}};
        set.addActionListener(e->action.run());value.addActionListener(e->action.run());field(p,label+(initial==null?" · mixed":""),Ganglion.pair(value,set));
    }
    static <T> void choice(Ganglion app,JPanel p,List<Engine.Node> ns,String label,Function<Engine.Node,T> get,T[] options,BiFunction<Engine.Node,T,Engine.Node> edit){
        T initial=common(ns,get);JComboBox<T> value=new JComboBox<>(options);value.setSelectedItem(initial);JButton set=Ganglion.button("Apply");
        set.addActionListener(e->{int i=value.getSelectedIndex();if(i>=0)apply(app,ns,n->edit.apply(n,options[i]));});field(p,label+(initial==null?" · mixed":""),Ganglion.pair(value,set));
    }
    static void apply(Ganglion app,List<Engine.Node> members,UnaryOperator<Engine.Node> edit){
        Set<String> ids=new HashSet<>();for(var n:members)ids.add(n.id());var next=new ArrayList<Engine.Node>();
        try{for(var n:app.nodes){var changed=ids.contains(n.id())?edit.apply(n):n;if(changed.kind().equals("Conv2D"))SurfaceArt.config(changed).validate(changed.units(),1);next.add(changed);}}
        catch(Exception ex){app.notifyAction("Bulk edit rejected: "+ex.getMessage());return;}
        if(!ConnectionEdits.cables(next).containsAll(app.lockedCables)){app.notifyAction("Bulk edit would remove a locked connection");return;}
        app.nodes.clear();app.nodes.addAll(next);app.publish();app.recoveryArmed=true;app.refreshInspector();app.notifyAction("Updated "+ids.size()+" nodes");
    }
}
