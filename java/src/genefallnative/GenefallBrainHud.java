package genefallnative;

import capabilities.GenefallBrain.*;
import capabilities.GenefallBrain;
import capabilities.GenefallGraph;
import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;

/** Ganglion's node canvas, palette, inspector and signal scope adapted to
 * the real Genefall dense controller. All edits happen on the native owner. */
final class GenefallBrainHud {
    static final Color BG=new Color(0x10151f),PANEL=new Color(0x1b2331),EDGE=new Color(0x344054),INK=new Color(0xe4e9f2),MUTED=new Color(0x93a2b7),TEAL=new Color(0x54dfce),VIOLET=new Color(0xb19aff),GOLD=new Color(0xf3c66d),RED=new Color(0xff8e91);
    static final int X=182,Y=76,W=796,H=654,NW=154,NH=100;
    static final String[] ACTIVATIONS={"tanh","sin","relu","sigmoid","linear"};
    final GenefallNative game;
    final ArrayList<Point2D.Double> positions=new ArrayList<>();
    GenefallTrial owner;Policy policy;
    double zoom=1,ox=0,oy=0;int selected=-1,moving=-1,wire=-1,lastX,lastY;boolean panning,aura=true;
    int randomCount=8;String placing=null;int wirePage;boolean[] reachable=new boolean[0];
    final SignalAura auraEngine=new SignalAura();final SignalAura.Heatmap heatmap=new SignalAura.Heatmap();
    final Map<Integer,float[]> samples=new HashMap<>();int sampledTick=-1;
    static final double AURA_GAIN=100,AURA_PAD=12*50;
    GenefallBrainHud(GenefallNative game){this.game=game;}
    void sync(){
        GenefallTrial t=game.trial;
        if(t==null){owner=null;policy=null;positions.clear();selected=-1;return;}
        if(owner!=t){positions.clear();selected=-1;owner=t;policy=null;zoom=1;ox=oy=0;}
        if(policy==t.policy)return;
        boolean firstLayout=positions.isEmpty();cancel();auraEngine.clear();samples.clear();sampledTick=-1;policy=t.policy;reachable=policy.explicit()?GenefallGraph.reachesMotor(policy.specs()):new boolean[0];int size=policy.explicit()?policy.regions.size():policy.regions.size()+1;
        while(positions.size()>size)positions.remove(positions.size()-1);
        while(positions.size()<size){int i=positions.size();positions.add(new Point2D.Double((i/4)*210,(i%4)*140));}
        if(selected>=size)selected=-1;
        if(firstLayout&&!legacy())arrange();else if(firstLayout)fit();
    }
    void arrange(){
        if(policy==null||legacy()){fit();return;}
        int[] depth=GenefallGraph.layoutDepth(policy.specs());Map<Integer,Integer> rows=new HashMap<>(),totals=new HashMap<>();
        for(int d:depth)totals.merge(d,1,Integer::sum);
        for(int i=0;i<depth.length;i++){int d=depth[i],row=rows.getOrDefault(d,0);rows.put(d,row+1);positions.get(i).setLocation(d*235,(row-(totals.get(d)-1)/2.0)*150);}
        fit();
    }
    void fit(){
        if(positions.isEmpty())return;
        double minX=Double.POSITIVE_INFINITY,minY=minX,maxX=Double.NEGATIVE_INFINITY,maxY=maxX;
        for(var p:positions){minX=Math.min(minX,p.x);minY=Math.min(minY,p.y);maxX=Math.max(maxX,p.x+NW);maxY=Math.max(maxY,p.y+NH);}
        zoom=Math.min(1.2,Math.min((W-44)/(maxX-minX),(H-50)/(maxY-minY)));
        ox=(W-(maxX-minX)*zoom)/2-minX*zoom;oy=(H-(maxY-minY)*zoom)/2-minY*zoom;
    }
    boolean in(int x,int y,int w,int h){return game.mouseX>=x&&game.mouseX<x+w&&game.mouseY>=y&&game.mouseY<y+h;}
    Point2D.Double point(){return new Point2D.Double((game.mouseX-X-ox)/zoom,(game.mouseY-Y-oy)/zoom);}
    int hit(Point2D p){for(int i=positions.size()-1;i>=0;i--){var q=positions.get(i);if(new Rectangle2D.Double(q.x-12,q.y,NW+24,NH).contains(p))return i;}return -1;}
    boolean port(Point2D p,int i,boolean input,boolean extra){
        if(i<0)return false;var q=positions.get(i);return p.distance(q.x+(input?0:NW),q.y+(extra?74:44))<14;
    }
    void box(Graphics2D g,int x,int y,int w,int h,Color c){g.setColor(c);g.fillRoundRect(x,y,w,h,9,9);}
    void label(Graphics2D g,String s,int x,int y,int size,Color c){g.setColor(c);g.setFont(new Font("Dialog",Font.PLAIN,size));g.drawString(s,x,y);}
    void button(Graphics2D g,String s,int x,int y,int w,int h,boolean enabled){
        box(g,x,y,w,h,enabled?new Color(0x344054):new Color(0x252d39));
        if(enabled&&in(x,y,w,h)){g.setColor(TEAL);g.drawRoundRect(x,y,w,h,9,9);}
        g.setFont(new Font("Dialog",Font.PLAIN,14));g.setColor(enabled?INK:MUTED);g.drawString(s,x+(w-g.getFontMetrics().stringWidth(s))/2,y+h/2+5);
    }
    void cable(Graphics2D g,double x,double y,double a,double b,Color c){double bend=Math.max(35,Math.abs(a-x)*.45);g.setColor(c);g.setStroke(new BasicStroke(2f));g.draw(new CubicCurve2D.Double(x,y,x+bend,y,a-bend,b,a,b));}
    static void plot(Graphics2D g,float[] v,int x,int y,int w,int h,Color c){if(v.length==0||w<2||h<2)return;g.setColor(new Color(0x111722));g.fillRoundRect(x,y,w,h,6,6);float max=1e-6f;int sampled=Math.min(v.length,Math.max(1,w*2));for(int i=0;i<sampled;i++)max=Math.max(max,Math.abs(v[(int)((long)i*v.length/sampled)]));g.setColor(EDGE);g.drawLine(x,y+h/2,x+w,y+h/2);g.setColor(c);g.setStroke(new BasicStroke(1.2f));Path2D p=new Path2D.Double();int count=Math.min(v.length,w*2);for(int i=0;i<count;i++){float val=v[(int)((long)i*v.length/count)];double px=x+i*(w-1.0)/Math.max(1,count-1),py=y+h/2.0-val/max*(h/2.0-2);if(i==0)p.moveTo(px,py);else p.lineTo(px,py);}if(count==1)g.fillOval(x+w/2,(int)(y+h/2.0-v[0]/max*(h/2.0-2)),4,4);else g.draw(p);}
    boolean legacy(){return policy!=null&&!policy.explicit();}
    boolean sensor(int i){return legacy()?i==0:policy.specs().get(i).activation().equals("sensor");}
    boolean motor(int i){return legacy()?i==positions.size()-1:policy.specs().get(i).activation().equals("muscle");}
    boolean editable(){return selected>=0&&selected<positions.size()&&!legacy()&&!sensor(selected)&&!motor(selected);}
    float[] signal(int i){return legacy()?i==0?owner.sensors:policy.activity[i-1]:policy.activity[i];}
    String title(int i){if(i<0)return "Unconnected";return (sensor(i)?"Sensor ":motor(i)?"Muscles ":policy.regions.get(legacy()?i-1:i).taps()==3?"Conv1D ":"Dense ")+(i+1);}
    Color color(int i){return sensor(i)?TEAL:motor(i)?GOLD:VIOLET;}
    void connect(Graphics2D g,int a,int b,boolean delayed){var p=positions.get(a);var q=positions.get(b);if(!delayed){cable(g,p.x+NW,p.y+44,q.x,q.y+44,color(a));return;}double x=p.x+NW,y=p.y+44,xx=q.x,yy=q.y+74,bend=Math.max(40,Math.abs(xx-x)*.4);g.setColor(GOLD);g.setStroke(new BasicStroke(2f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND,1,new float[]{7,5},0));g.draw(new CubicCurve2D.Double(x,y,x+bend,y,xx-bend,yy,xx,yy));g.setStroke(new BasicStroke(1));}
    void drawAura(Graphics2D g){
        long now=System.nanoTime();if(sampledTick!=owner.ticks){samples.clear();for(int i=0;i<positions.size();i++){float[] v=signal(i);if(v!=null)samples.put(i,v.clone());}sampledTick=owner.ticks;}
        Set<String> ids=new HashSet<>();ArrayList<SignalAura.Emitter> emitters=new ArrayList<>();
        for(int i=0;i<positions.size();i++){String id=Integer.toString(i);ids.add(id);auraEngine.state(id).observe(samples.get(i),true,now,3_000_000_000L);}
        auraEngine.retain(ids);double ref=auraEngine.calibrate(now,40);
        for(int i=0;i<positions.size();i++){var s=auraEngine.state(Integer.toString(i));s.colorize(ref,now);if(s.profile==null||s.profile.rms()<1e-8)continue;var p=positions.get(i);emitters.add(new SignalAura.Emitter(s,ox+(p.x+NW/2.0)*zoom,oy+(p.y+NH/2.0)*zoom,Math.max(150,(AURA_PAD+NW/2.0)*zoom)));}
        Graphics2D q=(Graphics2D)g.create();try{q.translate(X,Y);heatmap.paint(q,emitters,W,H,now);}finally{q.dispose();}
    }
    void draw(Graphics2D g){
        sync();g.setColor(BG);g.fillRect(0,0,1280,800);
        box(g,8,8,1264,58,PANEL);label(g,"◉  BRAIN WORKSHOP",24,43,21,VIOLET);
        boolean exists=owner!=null;
        button(g,"Random Graph",265,20,132,34,exists);button(g,"Run learning",405,20,132,34,exists);button(g,"Pause",545,20,80,34,exists);
        button(g,"Replay best",633,20,116,34,exists);button(g,"Save brain",757,20,112,34,exists);button(g,"Open brain",877,20,112,34,true);button(g,"Back to creature",1054,20,204,34,true);
        box(g,8,76,164,654,PANEL);label(g,"NODE LIBRARY",20,102,14,MUTED);
        button(g,aura?"Signal aura: on":"Signal aura: off",20,118,140,34,true);
        button(g,"+ Dense",20,158,140,34,exists);button(g,"+ Conv1D",20,196,140,34,exists);
        button(g,"+ Sensor block",20,234,140,34,exists);button(g,"+ Muscle block",20,272,140,34,exists);
        label(g,"Body assigns channels",20,326,12,MUTED);
        button(g,"Grow Graph",20,360,140,38,exists);button(g,"Prune Graph",20,405,140,38,exists);
        button(g,"Genetic reset",20,450,140,34,exists);
        label(g,"Random nodes: "+randomCount,20,505,13,MUTED);button(g,"−",20,516,65,30,randomCount>1);button(g,"+",95,516,65,30,randomCount<24);
        button(g,"Fit",20,554,65,34,exists);button(g,"Arrange",95,554,65,34,exists);label(g,"Top port: live signal",20,607,12,MUTED);label(g,"Lower port: delay 1 tick",20,625,12,GOLD);
        button(g,exists&&owner.evolveBody?"Evolve body: on":"Evolve body: off",20,650,140,34,exists);
        box(g,X,Y,W,H,new Color(0x141b26));box(g,988,76,284,654,PANEL);label(g,"INSPECTOR",1004,103,14,MUTED);
        if(!exists){label(g,"Grow a creature first.",X+35,Y+65,20,INK);return;}
        Graphics2D q=(Graphics2D)g.create();try{
            q.clipRect(X,Y,W,H);if(aura)drawAura(q);q.translate(X+ox,Y+oy);q.scale(zoom,zoom);
            if(zoom>=.3){q.setColor(new Color(0x39465a));int sx=(int)Math.floor(-ox/zoom/20)*20,sy=(int)Math.floor(-oy/zoom/20)*20;for(int x=sx;x<sx+W/zoom+20;x+=20)for(int y=sy;y<sy+H/zoom+20;y+=20)q.fillOval(x,y,2,2);}
            if(legacy()){int last=positions.size()-1;for(int i=1;i<last;i++){Region n=policy.regions.get(i-1);connect(q,n.parent()+1,i,false);if(n.extra()>=0)connect(q,n.extra()+1,i,true);}for(int i=0;i<last;i++)connect(q,i,last,false);}
            else for(int i=0;i<positions.size();i++)for(Wire link:policy.specs().get(i).wires())connect(q,link.source(),i,link.delayed());
            if(wire>=0&&wire<positions.size()){var p=positions.get(wire);var target=point();cable(q,p.x+NW,p.y+44,target.x,target.y,TEAL);}
            for(int i=0;i<positions.size();i++){
                var p=positions.get(i);int x=(int)p.x,y=(int)p.y;Color c=color(i);float[] v=signal(i);
                box(q,x,y,NW,NH,PANEL);q.setColor(i==selected?c:!legacy()&&!reachable[i]?new Color(0x885d56):EDGE);q.setStroke(new BasicStroke(i==selected?2:1));q.drawRoundRect(x,y,NW,NH,12,12);
                q.setColor(c);q.fillRoundRect(x+1,y+1,NW-2,4,4,4);label(q,title(i),x+12,y+23,14,INK);
                String detail=legacy()?(sensor(i)?policy.sensors+" channels":motor(i)?policy.muscles+" contractions":policy.regions.get(i-1).width()+" · "+policy.regions.get(i-1).activation()):sensor(i)||motor(i)?policy.channelCount(i)+" assigned channels":policy.regions.get(i).width()+" · "+policy.regions.get(i).activation();
                label(q,detail,x+12,y+38,11,MUTED);
                if(!legacy()&&!reachable[i]){q.setColor(RED);q.fillOval(x+NW-15,y+9,7,7);}
                if(!sensor(i)){q.setColor(c);q.fillOval(x-5,y+39,10,10);if(!legacy()||!motor(i)){q.setColor(GOLD);q.fillOval(x-5,y+69,10,10);}}
                if(!motor(i)){q.setColor(c);q.fillOval(x+NW-5,y+39,10,10);}
                if(v!=null&&v.length>0)plot(q,v,x+10,y+51,NW-20,38,c);else label(q,"Waiting for signal",x+12,y+74,11,MUTED);
            }
        }finally{q.dispose();}
        label(g,String.format(Locale.ROOT,"%.0f%% · %d blocks",zoom*100,positions.size()),X+12,Y+H-12,13,MUTED);
        if(placing!=null)label(g,"Click canvas to place "+placing+" · Esc leaves workshop",X+14,Y+22,15,GOLD);
        if(legacy())label(g,"Legacy controller. Random Graph replaces it with explicit blocks.",X+14,Y+44,14,GOLD);
        if(selected<0||selected>=positions.size())label(g,"Select a node to inspect.",1004,138,16,INK);
        else{
            label(g,title(selected),1004,137,21,color(selected));float[] v=signal(selected);
            if(!legacy()&&!reachable[selected])label(g,"No path to a muscle block",1004,263,13,RED);
            if(editable()){
                Spec n=policy.specs().get(selected);label(g,(n.taps()==3?"Filters: ":"Units: ")+n.width(),1004,171,16,INK);button(g,"−",1130,151,52,32,true);button(g,"+",1190,151,52,32,true);
                label(g,"Activation: "+n.activation(),1004,213,15,INK);button(g,"Change activation",1004,226,252,34,true);
            }else if(!legacy()){
                int first=policy.channelStart(selected),count=policy.channelCount(selected);label(g,count+" automatically assigned channels",1004,171,14,INK);
                label(g,sensor(selected)?"Measured physical signals":"Continuous pull · mean of inputs",1004,195,13,MUTED);
                for(int j=0;j<Math.min(count,3);j++)label(g,sensor(selected)?sensorName(first+j):"Muscle "+(first+j+1),1004,218+j*20,13,INK);
            }
            if(!legacy()&&!sensor(selected)){
                var wires=policy.specs().get(selected).wires();int pages=Math.max(1,(wires.size()+2)/3);wirePage=Math.min(wirePage,pages-1);
                label(g,"INPUT CABLES  ·  "+wires.size(),1004,280,13,MUTED);
                for(int j=0;j<3&&wirePage*3+j<wires.size();j++){Wire link=wires.get(wirePage*3+j);int yy=288+j*24;label(g,title(link.source())+(link.delayed()?" · delay":""),1004,yy+16,12,link.delayed()?GOLD:INK);button(g,"×",1220,yy,36,22,true);}
                button(g,"‹",1004,363,44,25,wirePage>0);label(g,(wirePage+1)+" / "+pages,1100,380,12,MUTED);button(g,"›",1212,363,44,25,wirePage+1<pages);
            }
            button(g,"Delete block",1004,400,252,34,!legacy());
            label(g,"SELECTED OUTPUT",1004,450,14,MUTED);if(v!=null&&v.length>0){plot(g,v,1004,468,252,160,color(selected));label(g,v.length+" values · current tick",1004,652,14,MUTED);}else label(g,"No signal yet. Run learning.",1004,486,14,MUTED);
        }
        label(g,(owner.paused?"PAUSED":owner.training?"LEARNING":"REPLAY")+"   ·   trials "+owner.search.trials+"   ·   improvements "+owner.search.accepted+"   ·   "+policy.weights.length+" weights",20,765,15,INK);
        label(g,"Edits pause learning and reset score.",944,765,13,MUTED);
    }
    String sensorName(int i){
        String[] names={"Forward velocity","Vertical velocity","Lateral velocity","Up X","Up Y","Up Z","Angular X","Angular Y","Angular Z"};
        if(i<9)return names[i];int end=9+2*(owner.body.bones().size()-1);
        return i<end?"Joint "+((i-9)/2+1)+((i-9)%2==0?" angle":" rate"):"Muscle "+(i-end+1)+" stretch";
    }
    void prepare(){if(owner.parent!=null){owner.cancelMorph();owner.paused=true;sync();}}
    boolean edit(List<Spec> graph,boolean preserve,int[] map){
        if(owner.parent!=null){game.say("Pause body evolution before editing the champion.");return false;}
        try{owner.editBrain(graph,preserve,map);game.trialClock=0;sync();game.report("brain-edit",false,true,0);game.say("Brain changed. Run learning to evaluate it.");return true;}
        catch(RuntimeException ex){game.report("brain-edit",false,false,0);game.say("Brain edit rejected: "+ex.getMessage());return false;}
    }
    void randomGraph(boolean genetic){
        prepare();var graph=GenefallGraph.random(genetic?owner.genome:game.freshKeflex(),randomCount);
        boolean ok=edit(graph,false,null);game.report(genetic?"genetic-graph":"random-graph",false,ok,0);
        if(ok){selected=-1;positions.clear();policy=null;zoom=1;ox=oy=0;sync();}
    }
    void beginPlace(String type){if(legacy()){game.say("Use Random Graph to replace the legacy controller first.");return;}prepare();placing=type;game.say("Drag onto canvas, or click a position to place "+type+".");}
    void place(Point2D.Double point){
        if(placing==null)return;String kind=placing;placing=null;
        var specs=new ArrayList<>(policy.specs());if(specs.size()>=GenefallGraph.LIMIT){game.say("128-block graph budget reached.");return;}
        specs.add(switch(kind){case "sensor"->new Spec(-1,-1,1,"sensor");case "muscle"->new Spec(-1,-1,1,"muscle");case "Conv1D"->new Spec(-1,-1,8,"tanh",3);default->new Spec(-1,-1,8,"tanh");});
        boolean ok=edit(specs,true,null);if(ok){selected=specs.size()-1;positions.get(selected).setLocation(point.x-NW*.5,point.y-NH*.5);}
        game.report("brain-add-block",false,ok,0);
    }
    void grow(){
        if(legacy()){game.say("Use Random Graph to upgrade the legacy graph first.");return;}prepare();
        var specs=new ArrayList<>(policy.specs());var bits=new capabilities.FileCreature.Bits(game.freshKeflex(),0);
        for(int k=0;k<3&&specs.size()<GenefallGraph.LIMIT;k++){
            ArrayList<Integer> sources=new ArrayList<>();for(int i=0;i<specs.size();i++)if(!specs.get(i).activation().equals("muscle"))sources.add(i);
            int source=sources.isEmpty()?-1:sources.get((int)(bits.next(16)%sources.size()));
            int index=specs.size();specs.add(new Spec(source,-1,8,"tanh",bits.next(1)==0?1:3));
            ArrayList<Integer> motors=new ArrayList<>();for(int i=0;i<index;i++)if(specs.get(i).activation().equals("muscle"))motors.add(i);
            if(!motors.isEmpty()){int m=motors.get((int)(bits.next(16)%motors.size()));Spec s=specs.get(m);var wires=new ArrayList<>(s.wires());wires.add(new Wire(index,false));specs.set(m,s.withWires(wires));}
        }
        boolean ok=edit(specs,true,null);game.report("grow-graph",false,ok,0);if(ok)fit();
    }
    static double rms(float[] values){if(values==null||values.length==0)return 0;double sum=0;for(float v:values)if(Float.isFinite(v))sum+=v*v;return Math.sqrt(sum/values.length);}
    void prune(){
        if(legacy()){game.say("Use Random Graph to upgrade the legacy graph first.");return;}prepare();
        if(selected<0){double low=Double.POSITIVE_INFINITY;for(int i=0;i<positions.size();i++)if(!sensor(i)&&!motor(i)&&rms(signal(i))<low){selected=i;low=rms(signal(i));}}
        if(selected<0||positions.size()<2)return;
        int remove=selected;var specs=new ArrayList<Spec>();int[] map=new int[positions.size()-1];List<Spec> old=policy.specs();
        for(int i=0;i<old.size();i++){if(i==remove)continue;Spec s=old.get(i);var wires=new ArrayList<Wire>();for(Wire link:s.wires())if(link.source()!=remove)wires.add(new Wire(link.source()>remove?link.source()-1:link.source(),link.delayed()));map[specs.size()]=i;specs.add(s.withWires(wires));}
        if(!GenefallBrain.explicit(specs)){game.say("Keep at least one physical block in an explicit graph.");return;}
        var layout=new ArrayList<>(positions);layout.remove(remove);boolean ok=edit(specs,true,map);game.report("prune-graph",false,ok,0);if(ok){positions.clear();positions.addAll(layout);selected=-1;}
    }
    void revise(int width,int act,int clear){
        if(legacy()||selected<0||selected>=positions.size()||sensor(selected))return;
        var specs=new ArrayList<>(policy.specs());Spec s=specs.get(selected);String activation=act==0?s.activation():ACTIVATIONS[(Arrays.asList(ACTIVATIONS).indexOf(s.activation())+1)%ACTIVATIONS.length];
        if((width!=0||act!=0)&&motor(selected))return;
        specs.set(selected,s.configure(Math.max(1,Math.min(64,s.width()+width)),activation,s.taps()));edit(specs,true,null);
    }
    void removeWire(int index){
        if(legacy()||selected<0||selected>=positions.size()||sensor(selected))return;
        var specs=new ArrayList<>(policy.specs());Spec s=specs.get(selected);var wires=new ArrayList<>(s.wires());if(index<0||index>=wires.size())return;wires.remove(index);specs.set(selected,s.withWires(wires));boolean ok=edit(specs,true,null);game.report("brain-wire",false,ok,0);
    }
    boolean press(boolean right,boolean middle){
        sync();lastX=game.mouseX;lastY=game.mouseY;if(!right&&!middle){
            if(in(1054,20,204,34)){game.openScreen(3);return true;}if(in(877,20,112,34)){game.loadChampion();return true;}if(in(20,118,140,34)){aura=!aura;game.report("brain-aura",false,true,0);return true;}
        }if(owner==null)return true;
        if(in(X,Y,W,H)){
            if(right||middle){panning=true;return true;}
            if(placing!=null){place(point());return true;}
            var p=point();int i=hit(p);if(!legacy()&&i>=0&&!motor(i)&&port(p,i,false,false)){wire=i;return true;}selected=i;wirePage=0;moving=i;return true;
        }
        if(right||middle)return true;
        if(in(265,20,132,34))randomGraph(false);
        else if(in(405,20,132,34)){owner.train();game.trialClock=0;game.report("train",false,true,0);}
        else if(in(545,20,80,34)){owner.paused=true;game.report("trial-pause",false,true,0);}
        else if(in(633,20,116,34)){owner.replay();game.trialClock=0;game.report("replay",false,true,0);}
        else if(in(757,20,112,34))game.saveChampion();
        else if(in(20,158,140,34))beginPlace("Dense");else if(in(20,196,140,34))beginPlace("Conv1D");else if(in(20,234,140,34))beginPlace("sensor");else if(in(20,272,140,34))beginPlace("muscle");
        else if(in(20,360,140,38))grow();else if(in(20,405,140,38)||in(1004,400,252,34))prune();else if(in(20,450,140,34))randomGraph(true);
        else if(in(20,516,65,30)){randomCount=Math.max(1,randomCount-1);game.report("graph-size",false,true,0);}
        else if(in(95,516,65,30)){randomCount=Math.min(24,randomCount+1);game.report("graph-size",false,true,0);}
        else if(in(20,554,65,34))fit();else if(in(95,554,65,34))arrange();else if(in(20,650,140,34)){owner.setEvolveBody(!owner.evolveBody);sync();game.report("body-evolution",false,true,0);}
        else if(in(1130,151,52,32))revise(-1,0,0);else if(in(1190,151,52,32))revise(1,0,0);else if(in(1004,226,252,34)&&editable())revise(0,1,0);
        else if(in(1004,363,44,25))wirePage=Math.max(0,wirePage-1);else if(in(1212,363,44,25)&&selected>=0&&!legacy())wirePage=Math.min(Math.max(0,(policy.specs().get(selected).wires().size()-1)/3),wirePage+1);
        else if(in(1220,288,36,72))removeWire(wirePage*3+(game.mouseY-288)/24);
        return true;
    }
    void drag(){if(panning){ox+=game.mouseX-lastX;oy+=game.mouseY-lastY;}else if(moving>=0&&moving<positions.size()){var p=positions.get(moving);p.x+=(game.mouseX-lastX)/zoom;p.y+=(game.mouseY-lastY)/zoom;}lastX=game.mouseX;lastY=game.mouseY;}
    void release(){
        if(placing!=null&&in(X,Y,W,H)){place(point());return;}
        if(wire>=0&&policy!=null&&!legacy()){
            var p=point();int i=hit(p);boolean delayed=i>=0&&port(p,i,true,true);
            if(i>=0&&!sensor(i)&&(delayed||port(p,i,true,false))){
                var specs=new ArrayList<>(policy.specs());Spec s=specs.get(i);var links=new ArrayList<>(s.wires());Wire link=new Wire(wire,delayed);
                if(links.contains(link)){game.say("This cable already exists.");}
                else{links.add(link);specs.set(i,s.withWires(links));boolean ok=edit(specs,true,null);game.report("brain-wire",false,ok,0);if(ok){selected=i;wirePage=(links.size()-1)/3;}}
            }
        }moving=-1;wire=-1;panning=false;
    }
    void cancel(){moving=-1;wire=-1;panning=false;placing=null;}
    void scroll(double delta){if(!in(X,Y,W,H))return;var p=point();zoom=Math.max(.12,Math.min(2.5,zoom*Math.pow(1.12,delta)));ox=game.mouseX-X-p.x*zoom;oy=game.mouseY-Y-p.y*zoom;}
}
