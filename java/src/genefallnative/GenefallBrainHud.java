package genefallnative;

import capabilities.GenefallBrain.*;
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
    int randomCount=8;
    static final double AURA_GAIN=100,AURA_PAD=12*50;
    GenefallBrainHud(GenefallNative game){this.game=game;}
    void sync(){
        GenefallTrial t=game.trial;
        if(t==null){owner=null;policy=null;positions.clear();selected=-1;return;}
        if(owner!=t){positions.clear();selected=-1;owner=t;policy=null;zoom=1;ox=oy=0;}
        if(policy==t.policy)return;
        cancel();policy=t.policy;int size=policy.regions.size()+1;
        while(positions.size()>size)positions.remove(positions.size()-1);
        while(positions.size()<size){int i=positions.size();positions.add(new Point2D.Double(i==0?0:220+((i-1)/4)*210,i==0?220:((i-1)%4)*140));}
        if(selected>=size)selected=-1;
        if(positions.size()==size&&zoom==1&&ox==0&&oy==0)fit();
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
    float[] signal(int i){return i==0?owner.sensors:policy.activity[i-1];}
    String title(int i){return i==0?"Body sensors":i==positions.size()-1?"Muscle output":(policy.regions.get(i-1).taps()==3?"Conv1D ":"Dense ")+i;}
    Color color(int i){return i==0?TEAL:i==positions.size()-1?GOLD:VIOLET;}
    void connect(Graphics2D g,int a,int b,boolean extra){var p=positions.get(a);var q=positions.get(b);cable(g,p.x+NW,p.y+44,q.x,q.y+(extra?74:44),color(a));}
    void draw(Graphics2D g){
        sync();g.setColor(BG);g.fillRect(0,0,1280,800);
        box(g,8,8,1264,58,PANEL);label(g,"◉  BRAIN WORKSHOP",24,43,21,VIOLET);
        boolean exists=owner!=null;
        button(g,"Random Graph",265,20,132,34,exists);button(g,"Run learning",405,20,132,34,exists);button(g,"Pause",545,20,80,34,exists);
        button(g,"Replay best",633,20,116,34,exists);button(g,"Save brain",757,20,112,34,exists);button(g,"Open brain",877,20,112,34,true);button(g,"Back to creature",1054,20,204,34,true);
        box(g,8,76,164,654,PANEL);label(g,"NODE LIBRARY",20,102,14,MUTED);
        button(g,aura?"Signal aura: on":"Signal aura: off",20,118,140,34,true);
        button(g,"+ Dense",20,160,140,34,exists);button(g,"+ Conv1D",20,200,140,34,exists);label(g,"Physical interfaces",20,252,13,MUTED);
        label(g,"Body sensors",20,273,15,TEAL);label(g,"Muscle output",20,295,15,GOLD);label(g,"Feedback: 1 tick",20,317,13,MUTED);
        label(g,"GRAPH TOOLS",20,350,14,MUTED);
        button(g,"Grow Graph",20,360,140,38,exists&&policy.regions.size()<25);
        button(g,"Prune Graph",20,405,140,38,exists&&policy.regions.size()>2);
        button(g,"Genetic reset",20,450,140,34,exists);
        label(g,"Random nodes: "+randomCount,20,505,13,MUTED);
        button(g,"−",20,516,65,30,randomCount>1);button(g,"+",95,516,65,30,randomCount<24);
        button(g,"Fit canvas",20,554,140,34,exists);label(g,"Drag nodes / ports",20,610,13,MUTED);label(g,"Wheel zoom · RMB pan",20,630,12,MUTED);
        button(g,exists&&owner.evolveBody?"Evolve body: on":"Evolve body: off",20,650,140,34,exists);
        box(g,X,Y,W,H,new Color(0x141b26));box(g,988,76,284,654,PANEL);
        label(g,"INSPECTOR",1004,103,14,MUTED);
        if(!exists){label(g,"Grow a creature first.",X+35,Y+65,20,INK);return;}
        Graphics2D q=(Graphics2D)g.create();
        try{
            q.clipRect(X,Y,W,H);q.translate(X+ox,Y+oy);q.scale(zoom,zoom);
            if(zoom>=.3){q.setColor(new Color(0x2b3545));int sx=(int)Math.floor(-ox/zoom/20)*20,sy=(int)Math.floor(-oy/zoom/20)*20;for(int x=sx;x<sx+W/zoom+20;x+=20)for(int y=sy;y<sy+H/zoom+20;y+=20)q.fillOval(x,y,2,2);}
            int last=positions.size()-1;
            if(aura)drawAura(q);
            for(int i=1;i<last;i++){Region n=policy.regions.get(i-1);connect(q,n.parent()+1,i,false);if(n.extra()>=0)connect(q,n.extra()+1,i,true);}
            for(int i=0;i<last;i++)connect(q,i,last,false);
            if(wire>=0){var p=positions.get(wire);var target=point();cable(q,p.x+NW,p.y+44,target.x,target.y,TEAL);}
            for(int i=0;i<positions.size();i++){
                var p=positions.get(i);int x=(int)p.x,y=(int)p.y;Color c=color(i);float[] v=signal(i);
                box(q,x,y,NW,NH,PANEL);q.setColor(i==selected?c:EDGE);q.setStroke(new BasicStroke(i==selected?2:1));q.drawRoundRect(x,y,NW,NH,12,12);
                q.setColor(c);q.fillRoundRect(x+1,y+1,NW-2,4,4,4);label(q,title(i),x+12,y+23,14,INK);
                String detail=i==0?policy.sensors+" channels + feedback":i==last?policy.muscles+" contractions":policy.regions.get(i-1).width()+" · "+policy.regions.get(i-1).activation();
                label(q,detail,x+12,y+38,11,MUTED);
                if(i!=0){q.setColor(c);q.fillOval(x-5,y+39,10,10);if(i!=last)q.fillOval(x-5,y+69,10,10);}
                if(i!=last){q.setColor(c);q.fillOval(x+NW-5,y+39,10,10);}
                if(v!=null&&v.length>0)plot(q,v,x+10,y+51,NW-20,38,c);else label(q,"Waiting for signal",x+12,y+74,11,MUTED);
            }
        }finally{q.dispose();}
        label(g,String.format(Locale.ROOT,"%.0f%% · %d regions",zoom*100,policy.regions.size()-1),X+12,Y+H-12,13,MUTED);
        if(selected<0){label(g,"Select a node to inspect.",1004,138,16,INK);}
        else{
            label(g,title(selected),1004,137,21,color(selected));float[] v=signal(selected);
            if(editable()){
                Spec n=policy.specs().get(selected-1);
                label(g,(n.taps()==3?"Filters: ":"Units: ")+n.width(),1004,171,16,INK);button(g,"−",1130,151,52,32,true);button(g,"+",1190,151,52,32,true);
                label(g,"Activation: "+n.activation(),1004,213,15,INK);button(g,"Change activation",1004,226,252,34,true);
                label(g,"Primary input: "+(n.parent()<0?"Sensors + feedback":title(n.parent()+1)),1004,291,14,MUTED);
                label(g,"Second input: "+(n.extra()<0?"None":title(n.extra()+1)),1004,316,14,MUTED);button(g,"Clear second input",1004,333,252,34,n.extra()>=0);
                label(g,n.taps()==3?"3-tap causal temporal convolution":"Drag cables from earlier nodes.",1004,389,12,MUTED);
            }else{label(g,selected==0?"Measured physical signals":"All regions drive muscles.",1004,174,14,MUTED);}
            label(g,"SELECTED OUTPUT",1004,430,14,MUTED);
            if(v!=null&&v.length>0){plot(g,v,1004,448,252,160,color(selected));label(g,v.length+" values · current tick",1004,633,14,MUTED);}
            else label(g,"No signal yet. Run learning.",1004,475,14,MUTED);
        }
        label(g,(owner.paused?"PAUSED":owner.training?"LEARNING":"REPLAY")+"   ·   trials "+owner.search.trials+"   ·   improvements "+owner.search.accepted+"   ·   "+policy.weights.length+" weights",20,765,15,INK);
        label(g,owner.parent!=null?"Testing mutated body · edits locked":"Edits pause learning and reset the score.",929,765,13,MUTED);
    }
    static double rms(float[] values){
        if(values==null||values.length==0)return 0;double sum=0;for(float v:values)if(Float.isFinite(v))sum+=v*v;return Math.sqrt(sum/values.length);
    }
    void drawAura(Graphics2D g){
        // Bright, wide fields rendered behind all nodes and cables. 100x old
        // linear gain, 50x old 12 px padding; alpha saturates at display range.
        for(int i=0;i<positions.size();i++){
            double signal=rms(signal(i));if(signal<=1e-8)continue;
            var p=positions.get(i);Color c=color(i);float power=(float)Math.min(.98,signal*.22*AURA_GAIN);
            float radius=(float)(AURA_PAD+NW*.5);float cx=(float)(p.x+NW*.5),cy=(float)(p.y+NH*.5);
            Color bright=new Color(Math.min(255,c.getRed()+55),Math.min(255,c.getGreen()+55),Math.min(255,c.getBlue()+55));
            Color[] stops={new Color(bright.getRed(),bright.getGreen(),bright.getBlue(),Math.round(power*255)),new Color(c.getRed(),c.getGreen(),c.getBlue(),Math.round(power*190)),new Color(c.getRed(),c.getGreen(),c.getBlue(),Math.round(power*65)),new Color(c.getRed(),c.getGreen(),c.getBlue(),0)};
            g.setPaint(new RadialGradientPaint(cx,cy,radius,new float[]{0,.18f,.55f,1},stops));
            g.fill(new Ellipse2D.Float(cx-radius,cy-radius,radius*2,radius*2));
        }
    }
    boolean editable(){return policy!=null&&selected>0&&selected<positions.size()-1;}
    boolean edit(List<Spec> specs,boolean preserve){return edit(specs,preserve,null);}
    boolean edit(List<Spec> specs,boolean preserve,int[] mapping){
        if(owner.parent!=null){game.say("Pause body evolution before editing the champion brain.");return false;}
        try{owner.editBrain(specs,preserve,mapping);game.trialClock=0;sync();game.report("brain-edit",false,true,0);game.say("Brain changed. Run learning to evaluate it.");return true;}
        catch(RuntimeException ex){game.report("brain-edit",false,false,0);game.say("Brain edit rejected: "+ex.getMessage());return false;}
    }
    void prepareGraphAction(){
        if(owner.parent!=null){owner.cancelMorph();owner.paused=true;sync();}
    }
    void randomGraph(boolean genetic){
        prepareGraphAction();var graph=genetic?Policy.genetic(owner.genome):capabilities.GenefallBrain.randomGraph(game.freshKeflex(),randomCount);
        boolean ok=edit(graph,false);game.report(genetic?"genetic-graph":"random-graph",false,ok,0);
        if(ok){selected=-1;positions.clear();policy=null;zoom=1;ox=oy=0;sync();fit();}
    }
    void add(int count,int taps){
        prepareGraphAction();var old=policy.specs();if(old.size()>=24){game.say("Graph already has 24 regions.");return;}
        var specs=capabilities.GenefallBrain.growGraph(old,game.freshKeflex(),count,taps);
        boolean ok=edit(specs,true);game.report("grow-graph",false,ok,0);if(ok){selected=old.size()+1;fit();}
    }
    void prune(){
        prepareGraphAction();if(policy.specs().size()==1){game.say("Keep at least one neural region.");return;}
        int remove=editable()?selected-1:0;
        if(!editable()){double weakest=Double.POSITIVE_INFINITY;for(int i=0;i<policy.specs().size();i++){double power=rms(policy.activity[i]);if(power<=weakest){weakest=power;remove=i;}}}
        var pruned=capabilities.GenefallBrain.pruneGraph(policy.specs(),remove);
        boolean ok=edit(pruned.graph(),true,pruned.oldIndices());game.report("prune-graph",false,ok,0);if(ok){selected=-1;fit();}
    }
    void revise(int units,int activation,boolean clear){
        if(!editable())return;var specs=new ArrayList<>(policy.specs());int i=selected-1;Spec s=specs.get(i);
        int width=Math.max(1,Math.min(64,s.width()+units));
        String act=activation==0?s.activation():ACTIVATIONS[(Arrays.asList(ACTIVATIONS).indexOf(s.activation())+1)%ACTIVATIONS.length];
        specs.set(i,new Spec(s.parent(),clear?-1:s.extra(),width,act,s.taps()));edit(specs,true);
    }
    boolean press(boolean right,boolean middle){
        sync();lastX=game.mouseX;lastY=game.mouseY;
        if(!right&&!middle){
            if(in(1054,20,204,34)){game.openScreen(3);return true;}
            if(in(877,20,112,34)){game.loadChampion();return true;}
            if(in(20,118,140,34)){aura=!aura;game.report("brain-aura",false,true,0);return true;}
        }
        if(owner==null)return true;
        if(in(X,Y,W,H)){
            if(right||middle){panning=true;return true;}
            var p=point();int i=hit(p);if(i>=0&&i<positions.size()-1&&port(p,i,false,false)){wire=i;return true;}
            selected=i;moving=i;return true;
        }
        if(right||middle)return true;
        if(in(265,20,132,34))randomGraph(false);
        else if(in(405,20,132,34)){owner.train();game.trialClock=0;game.report("train",false,true,0);}
        else if(in(545,20,80,34)){owner.paused=true;game.report("trial-pause",false,true,0);}
        else if(in(633,20,116,34)){owner.replay();game.trialClock=0;game.report("replay",false,true,0);}
        else if(in(757,20,112,34))game.saveChampion();
        else if(in(20,160,140,34))add(1,1);
        else if(in(20,200,140,34))add(1,3);
        else if(in(20,360,140,38))add(3,0);
        else if(in(20,405,140,38))prune();
        else if(in(20,450,140,34))randomGraph(true);
        else if(in(20,516,65,30)){randomCount=Math.max(1,randomCount-1);game.report("graph-size",false,true,0);}
        else if(in(95,516,65,30)){randomCount=Math.min(24,randomCount+1);game.report("graph-size",false,true,0);}
        else if(in(20,554,140,34))fit();
        else if(in(20,650,140,34)){owner.setEvolveBody(!owner.evolveBody);sync();game.report("body-evolution",false,true,0);}
        else if(in(1130,151,52,32))revise(-1,0,false);
        else if(in(1190,151,52,32))revise(1,0,false);
        else if(in(1004,226,252,34))revise(0,1,false);
        else if(in(1004,333,252,34))revise(0,0,true);
        return true;
    }
    void drag(){
        if(panning){ox+=game.mouseX-lastX;oy+=game.mouseY-lastY;}
        else if(moving>=0&&moving<positions.size()){var p=positions.get(moving);p.x+=(game.mouseX-lastX)/zoom;p.y+=(game.mouseY-lastY)/zoom;}
        lastX=game.mouseX;lastY=game.mouseY;
    }
    void release(){
        if(wire>=0&&policy!=null){
            var p=point();int i=hit(p);boolean extra=i>=0&&port(p,i,true,true);
            if(i>0&&i<positions.size()-1&&(extra||port(p,i,true,false))){
                int from=wire-1,to=i-1;
                if(from>=to||extra&&from<0)game.say("Use an earlier region for this input; feedback is already delayed.");
                else{var specs=new ArrayList<>(policy.specs());Spec s=specs.get(to);int a=extra?s.parent():from,b=extra?from:s.extra();if(a==b)b=-1;specs.set(to,new Spec(a,b,s.width(),s.activation(),s.taps()));edit(specs,true);}
            }
        }
        cancel();
    }
    void cancel(){moving=-1;wire=-1;panning=false;}
    void scroll(double delta){
        if(!in(X,Y,W,H))return;var p=point();zoom=Math.max(.12,Math.min(2.5,zoom*Math.pow(1.12,delta)));ox=game.mouseX-X-p.x*zoom;oy=game.mouseY-Y-p.y*zoom;
    }
}
