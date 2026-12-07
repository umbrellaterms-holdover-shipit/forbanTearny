package genefallnative;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import capabilities.Genefall.*;
import capabilities.GenefallBrain.*;
import static org.lwjgl.opengl.GL33.*;

/** In-world UI, extracted from MaritimeGPU HUD and adapted to Genefall.
 * Only implemented tools are shown. No external Swing inventory. */
final class GenefallHud implements AutoCloseable {
    static final int HUD_W=1280,HUD_H=800,GRID_X=320,GRID_Y=220,SLOT=64,BAG_BAR_Y=470;
    static final Color WHITE=Color.WHITE,MINT=new Color(182,226,213),MUTED=new Color(170,192,195),GOLD=new Color(240,189,94);
    static final String HUD_VERTEX = """
        #version 330 core
        uniform vec2 extent;
        out vec2 uv;
        void main() {
            vec2 p=vec2(float(gl_VertexID & 1),float(gl_VertexID >> 1));
            uv=p;
            gl_Position=vec4(-1.0+2.0*p.x*extent.x,1.0-2.0*p.y*extent.y,0,1);
        }
        """;
    static final String HUD_FRAGMENT = """
        #version 330 core
        uniform sampler2D panel;
        in vec2 uv;
        out vec4 pixel;
        void main() { pixel=texture(panel,uv); }
        """;


    static final class Hud implements AutoCloseable {
        final int program=GenefallNative.program(HUD_VERTEX,HUD_FRAGMENT);
        final int vao=glGenVertexArrays(), texture=glGenTextures();
        final int extent=glGetUniformLocation(program,"extent");
        final HudDamage06 damage=new HudDamage06(HUD_W,HUD_H);
        long uploadedBytes;
        int uploadRects;
        final ByteBuffer rgba=BufferUtils.createByteBuffer(HUD_W*HUD_H*4);
        Hud() {
            glBindTexture(GL_TEXTURE_2D,texture);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,HUD_W,HUD_H,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
            glUseProgram(program); glUniform1i(glGetUniformLocation(program,"panel"),0);
        }
        void update(List<HudDamage06.Layer> layers) {
            var changed=damage.update(layers);uploadRects=changed.size();uploadedBytes=0;
            if(changed.isEmpty())return;
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture);
            for(var r:changed){
                rgba.clear();
                for(int y=r.y;y<r.y+r.height;y++)for(int x=r.x;x<r.x+r.width;x++){
                    int c=damage.pixels[y*HUD_W+x];
                    rgba.put((byte)(c>>16)).put((byte)(c>>8)).put((byte)c).put((byte)(c>>24));
                }
                rgba.flip();glTexSubImage2D(GL_TEXTURE_2D,0,r.x,r.y,r.width,r.height,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
                uploadedBytes+=4L*r.width*r.height;
            }
        }
        void draw(int w,int h) {
            glDisable(GL_DEPTH_TEST); glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
            glUseProgram(program); glUniform2f(extent,1f,1f);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture);
            glBindVertexArray(vao);glDrawArrays(GL_TRIANGLE_STRIP,0,4);
            glDisable(GL_BLEND);glEnable(GL_DEPTH_TEST);
        }
        public void close() {glDeleteTextures(texture);glDeleteVertexArrays(vao);glDeleteProgram(program);}
    }


    static void panel(Graphics2D g,int x,int y,int w,int h){
        g.setColor(new Color(12,23,30,225));g.fillRoundRect(x,y,w,h,14,14);
        g.setColor(new Color(150,180,183,160));g.drawRoundRect(x,y,w,h,14,14);
    }
    static void text(Graphics2D g,String text,int x,int y,int size,Color color){
        g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,size));g.setColor(color);g.drawString(text,x,y);
    }
    static void center(Graphics2D g,String text,int x,int y,int size,Color color){
        g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,size));g.setColor(color);
        g.drawString(text,x-g.getFontMetrics().stringWidth(text)/2,y);
    }
    static void menuButton(Graphics2D g,String label,int x,int y,int w,int h,int fontSize,int baseline){
        g.setColor(new Color(51,76,82));
        g.fillRoundRect(x,y,w,h,8,8);
        center(g,label,x+w/2,y+baseline,fontSize,Color.WHITE);
    }
    static void toolIcon(Graphics2D original,int tool,int x,int y,int size){
        Graphics2D g=(Graphics2D)original.create();
        try{
            g.translate(x,y);g.scale(size/48.0,size/48.0);
            g.setStroke(new BasicStroke(5,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            if(tool==1||tool==2){
                int hx=tool==2?30:32,hy=tool==2?15:12;
                g.setColor(new Color(75,46,30));g.drawLine(12,41,hx,hy);
                g.setStroke(new BasicStroke(3,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                g.setColor(new Color(190,143,89));g.drawLine(12,41,hx,hy);
                g.setColor(new Color(196,212,215));
                if(tool==1){
                    // Draw the blade in its own frame, aligned with the shaft.
                    g.translate(32,12);g.rotate(Math.atan2(20,29));
                    var blade=new java.awt.geom.Path2D.Double();
                    blade.moveTo(-8,5);blade.lineTo(-9,-2);
                    blade.curveTo(-9,-7,-5,-11,0,-13);
                    blade.curveTo(5,-11,9,-7,9,-2);blade.lineTo(8,5);
                    blade.quadTo(0,3,-8,5);blade.closePath();
                    g.setColor(new Color(192,211,216));g.fill(blade);
                    g.setStroke(new BasicStroke(1.2f));g.setColor(new Color(82,111,121));g.draw(blade);
                    g.setColor(new Color(225,237,239));g.drawLine(0,-10,0,0);
                    g.setColor(new Color(104,128,136));g.fillRoundRect(-2,1,4,8,2,2);
                }else{
                    // Center the crossbar and middle tine on the actual shaft endpoint.
                    g.translate(hx,hy);g.rotate(Math.atan2(hx-12,41-hy));
                    g.setStroke(new BasicStroke(3f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                    g.drawLine(-8,0,8,0);
                    g.drawLine(-8,0,-8,-10);
                    g.drawLine(0,0,0,-12);
                    g.drawLine(8,0,8,-10);
                }
            }else if(tool==4||tool==5){
                g.setColor(new Color(151,109,70));g.drawLine(12,41,32,13);
                g.translate(32,13);g.rotate(Math.atan2(20,28));
                if(tool==4){g.setColor(new Color(167,184,193));g.fillRoundRect(-14,-10,28,12,3,3);g.setColor(new Color(212,225,226));g.fillRect(-13,-10,4,12);}
                else{g.setColor(new Color(111,208,221));g.drawOval(-9,-15,18,18);g.fillOval(-4,-10,8,8);}
            }else{
                g.setColor(new Color(69,79,85));g.fillRoundRect(7,8,34,34,6,6);
                g.setColor(new Color(169,185,185));g.fillRoundRect(9,6,30,30,5,5);
                g.setColor(new Color(34,56,62));g.fillRect(13,11,9,10);g.fillRect(26,11,9,10);
                g.setColor(new Color(91,144,110));g.fillOval(20,25,9,8);
                g.setColor(new Color(223,187,108));g.fillRect(13,36,22,4);
            }
        }finally{g.dispose();}
    }

    final GenefallNative game;final GenefallInventory bag;final Hud texture=new Hud();final GenefallBrainHud brain;
    GenefallHud(GenefallNative game){this.game=game;bag=game.bag;brain=new GenefallBrainHud(game);}
    static int toolBarX(){return GRID_X+(GenefallInventory.SUPPLIES-GenefallInventory.TOOLS)*SLOT/2;}
    Color materialColor(int id){double t=game.world.pool.genes.get(id).trait(19);return new Color((int)(105+t*100),(int)(85+t*65),(int)(65+t*45));}
    void icon(Graphics2D g,GenefallInventory.Item item,int x,int y,int size){
        if(item.kind()==GenefallInventory.TOOL){toolIcon(g,item.a(),x,y,size);return;}
        Color c=materialColor(item.a());int n=size;
        if(item.kind()==GenefallInventory.MATERIAL){
            g.setColor(c.brighter());g.fillPolygon(new int[]{x+n/2,x+n-3,x+n/2,x+3},new int[]{y+3,y+n/4,y+n/2,y+n/4},4);
            g.setColor(c);g.fillPolygon(new int[]{x+3,x+n/2,x+n/2,x+3},new int[]{y+n/4,y+n/2,y+n-3,y+n*3/4},4);
            g.setColor(c.darker());g.fillPolygon(new int[]{x+n/2,x+n-3,x+n-3,x+n/2},new int[]{y+n/2,y+n/4,y+n*3/4,y+n-3},4);
        }else{g.setColor(new Color(218,194,134));g.fillOval(x+n/6,y+n/6,n*2/3,n*2/3);g.setColor(c);g.fillOval(x+n/3,y+n/3,n/3,n/3);}
    }
    String name(GenefallInventory.Item i){return i.kind()==GenefallInventory.TOOL?(i.a()==1?"Shovel":"Pitchfork"):(i.kind()==GenefallInventory.SEED?"Seed ":"Material ")+i.a();}
    void stack(Graphics2D g,GenefallInventory.Stack s,int x,int y){
        if(s==null)return;icon(g,s.item(),x+9,y+8,46);
        if(s.count()>1){String count=Integer.toString(s.count());g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,15));int dx=x+59-g.getFontMetrics().stringWidth(count);g.setColor(Color.BLACK);g.drawString(count,dx+1,y+58);g.setColor(WHITE);g.drawString(count,dx,y+57);}
    }
    void slot(Graphics2D g,int i,int x,int y,boolean hot){
        var s=bag.slots.get(i);g.setColor(new Color(32,47,53,220));g.fillRoundRect(x+2,y+2,60,60,5,5);
        boolean selected=hot&&i==bag.selected,active=s!=null&&s.item().kind()==GenefallInventory.TOOL&&s.item().a()==bag.tool;
        g.setColor(selected?GOLD:active?new Color(116,212,174):new Color(105,128,133));g.setStroke(new BasicStroke(selected||active?3:1));g.drawRoundRect(x+2,y+2,60,60,5,5);g.setStroke(new BasicStroke(1));stack(g,s,x,y);
        if(hot&&i<GenefallInventory.TOOLS)text(g,Integer.toString(i+1),x+7,y+16,12,MUTED);
    }
    void bar(Graphics2D g,int y){
        panel(g,toolBarX()-6,y-6,GenefallInventory.TOOLS*SLOT+12,SLOT+10);panel(g,GRID_X-6,y+SLOT-2,640+12,SLOT+8);
        for(int i=0;i<5;i++)slot(g,i,toolBarX()+i*SLOT,y,true);
        for(int i=0;i<10;i++)slot(g,5+i,GRID_X+i*SLOT,y+SLOT,true);
    }
    int slotAt(int x,int y){
        if(x<GRID_X||x>=GRID_X+640)return -1;int col=(x-GRID_X)/SLOT;
        if(y>=GRID_Y&&y<GRID_Y+3*SLOT)return GenefallInventory.HOTBAR+bag.page*GenefallInventory.PAGE+(y-GRID_Y)/SLOT*10+col;
        if(y>=BAG_BAR_Y&&y<BAG_BAR_Y+SLOT){int i=(x-toolBarX())/SLOT;return x>=toolBarX()&&i<5?i:-1;}
        if(y>=BAG_BAR_Y+SLOT&&y<BAG_BAR_Y+2*SLOT)return 5+col;return -1;
    }
    void button(Graphics2D g,String label,int x,int y,int w,int h,boolean enabled){
        if(enabled){menuButton(g,label,x,y,w,h,18,h/2+6);if(in(x,y,w,h)){g.setColor(MINT);g.drawRoundRect(x,y,w,h,8,8);}}
        else{g.setColor(new Color(39,48,52));g.fillRoundRect(x,y,w,h,8,8);center(g,label,x+w/2,y+h/2+6,18,MUTED);}
    }
    boolean in(int x,int y,int w,int h){return game.mouseX>=x&&game.mouseX<x+w&&game.mouseY>=y&&game.mouseY<y+h;}
    void inventory(Graphics2D g){
        panel(g,300,112,680,620);text(g,"Inventory",320,151,28,WHITE);
        text(g,"Click move / swap   Right click split / place one   Shift click quick move",320,178,15,WHITE);
        text(g,"Tools above · Ctrl + wheel selects tool · Wheel selects supply",320,201,14,MUTED);
        for(int i=0;i<30;i++)slot(g,15+bag.page*30+i,GRID_X+i%10*SLOT,GRID_Y+i/10*SLOT,false);
        button(g,"< Previous",320,420,126,35,bag.page>0);center(g,"Page "+(bag.page+1)+" / "+bag.pages(),640,443,16,WHITE);
        button(g,"Next >",834,420,126,35,bag.page+1<bag.pages());bar(g,BAG_BAR_Y);
        int s=slotAt(game.mouseX,game.mouseY);var item=s<0?null:bag.slots.get(s);
        text(g,item==null?"Scroll the supply bar or Ctrl-click a stack to select it.":name(item.item())+" × "+item.count(),320,625,16,MINT);
        button(g,"Creature Management",320,650,235,48,true);button(g,"Combine seeds",565,650,185,48,true);button(g,"Return to world",760,650,200,48,true);
        if(bag.cursor!=null)stack(g,bag.cursor,game.mouseX-22,game.mouseY-22);
    }
    void playing(Graphics2D g){
        bar(g,650);String label=bag.tool==1?"Shovel  |  Left dig · Right build · M brush "+new int[]{1,8,32}[game.brushMode]:"Pitchfork  |  Left plant · Right collect fruit";
        center(g,label,640,627,16,WHITE);center(g,"E Inventory   ·   C Crafting   ·   Esc Menu   ·   1/2 tools   ·   Wheel supplies",640,605,14,MUTED);
        g.setColor(WHITE);g.drawLine(633,400,647,400);g.drawLine(640,393,640,407);
    }
    void menu(Graphics2D g){
        g.setColor(new Color(0,0,0,145));g.fillRect(0,0,HUD_W,HUD_H);
        switch(game.screen){
            case 1->{panel(g,430,200,420,400);center(g,"Game paused",640,250,30,WHITE);
                button(g,"Resume",460,280,360,50,true);button(g,"Inventory",460,340,360,50,true);button(g,"Controls",460,400,360,50,true);button(g,"Leave world…",460,460,360,50,true);
                center(g,"World is not saved. Resume to keep playing.",640,560,15,GOLD);}
            case 2->inventory(g);
            case 3->creature(g);
            case 6->crafting(g);
            case 7->brain.draw(g);
            case 8->evolution(g);
            case 4->{panel(g,380,245,520,260);center(g,"Leave this world?",640,295,28,WHITE);center(g,"All terrain edits, trees and inhabitants will be lost.",640,334,17,GOLD);
                center(g,"A world save is not implemented yet.",640,361,15,MUTED);button(g,"Keep playing",410,410,220,50,true);button(g,"Discard world",650,410,220,50,true);}
            case 5->{panel(g,350,180,580,440);center(g,"Controls",640,230,30,WHITE);String[] rows={"WASD / mouse: move and look","Shift / Space: sprint and jump","E: inventory   Esc: pause   Tab: flight","1 Shovel   2 Pitchfork   Ctrl + wheel: tools","Wheel: supplies   M: brush   F: plant   H: collect","J: direct creature   V: follow creature","- / =: mouse sensitivity"};
                for(int i=0;i<rows.length;i++)text(g,rows[i],380,270+i*35,17,WHITE);button(g,"Back",460,550,360,48,true);}
        }
    }
    void creature(Graphics2D g){
        panel(g,70,70,1140,660);text(g,"Creature Management",96,111,30,WHITE);
        center(g,"Choose genetics → grow → learn → release into your landscape",640,142,17,MUTED);
        button(g,"<",95,162,46,44,true);button(g,">",365,162,46,44,true);
        center(g,"Keflex "+game.world.selected().id,253,190,20,MINT);button(g,"Grow creature",95,215,220,44,true);button(g,"Random creature",325,215,250,44,true);
        var t=game.trial!=null?game.trial:game.inhabitant;boolean exists=t!=null,training=game.trial!=null;
        panel(g,95,280,480,316);text(g,exists?"Physical anatomy":"Body preview",113,312,20,MINT);
        if(exists)body(g,t,115,325,440,222);else center(g,"Choose a Keflex and grow a creature.",335,435,17,MUTED);
        text(g,orbit?"Drag to inspect · automatic orbit":"Drag to inspect · fixed view",115,582,14,MUTED);button(g,orbit?"Hold":"Orbit",456,557,100,34,true);
        panel(g,595,162,590,434);text(g,"Brain",614,195,25,MINT);
        if(exists){String state=t==game.inhabitant?"Living in world":t.paused?"Training paused":t.training?"Learning":"Champion replay";
            text(g,t.policy.processingCount()+" neural regions · "+t.policy.sensors+" sensory channels",615,246,19,WHITE);
            text(g,t.policy.muscles+" muscle outputs · "+t.policy.weights.length+" weights",615,282,19,WHITE);
            text(g,state+" · "+String.format(Locale.ROOT,"%+.2f m toward goal",t.progress),615,330,18,MUTED);
            if(training)text(g,"Trials "+game.trial.search.trials+"   Improvements "+game.trial.search.accepted,615,368,18,MUTED);
        }else text(g,"Grow a creature to develop its brain.",615,246,18,MUTED);
        button(g,game.ganglionConnected()?"Disconnect Ganglion":"Connect Ganglion",615,420,265,65,exists);button(g,"Evolution history",890,420,275,65,training&&!game.ganglionConnected());
        text(g,game.ganglionConnected()?game.ganglionStatus():"Run Ganglion separately · use its Body graph preset.",615,510,16,MUTED);
        if(training&&!game.ganglionConnected()){button(g,game.trial.evolveBody?"Body evolution: ON":"Body evolution: OFF",615,528,260,45,true);
            text(g,"Accepted bodies: "+game.trial.morphAccepted+" / "+game.trial.morphAttempts,890,546,15,MINT);
            text(g,game.trial.parent==null?"Brain training phase":"Testing mutated anatomy "+game.trial.morphEpisodes+" / 4",890,570,13,MUTED);}
        if(training&&!game.ganglionConnected())button(g,"Local brain (legacy)",615,577,260,32,true);
        button(g,"Back to inventory",95,620,200,42,true);button(g,"Watch in world",310,620,220,42,exists);
        button(g,game.ganglionConnected()?(game.ganglionTarget().paused?"Resume body":"Pause body"):training&&game.trial.training&&!game.trial.paused?"Pause learning":"Train creature",545,620,200,42,training);
        button(g,game.inhabitant==null?"Release into world":"Recall inhabitant",760,620,205,42,training);
        button(g,"Replay best",980,620,205,42,training);
        text(g,game.inhabitant==null?"Release places the best brain in your world.":"A released creature is living in your world.",95,698,14,MUTED);
        button(g,"Train here",545,674,150,36,training);button(g,"Speed "+game.speed+"×",705,674,150,36,training);button(g,"Save brain",865,674,150,36,training);button(g,"Load brain",1025,674,160,36,true);
    }
    static String scoreLabel(double value){return Double.isFinite(value)?String.format(Locale.ROOT,"%+.3f",value):"not measured";}
    void evolution(Graphics2D g){
        panel(g,70,70,1140,660);text(g,"Evolution history",96,112,30,WHITE);
        GenefallTrial t=game.trial;
        if(t==null){text(g,"Grow a creature first.",96,150,18,MUTED);button(g,"Back to creature",95,665,240,44,true);return;}
        var champion=t.champion();
        panel(g,95,132,530,116);text(g,"Accepted specimen",112,160,19,MINT);
        text(g,champion.body().bones().size()+" bones · "+champion.body().muscles().size()+" muscles",112,189,17,WHITE);
        text(g,"Best return: "+scoreLabel(champion.search().best),112,219,16,WHITE);
        panel(g,640,132,545,116);text(g,t.parent==null?"Current learning":"Anatomical candidate",657,160,19,GOLD);
        if(t.parent==null)text(g,"Brain training · "+t.brainEpisodes+" / 6 before next body test",657,189,17,WHITE);
        else text(g,t.body.bones().size()+" bones · "+t.body.muscles().size()+" muscles · episode "+t.morphEpisodes+" / 4",657,189,16,WHITE);
        text(g,t.parent==null?"Completed episodes: "+t.totalEpisodes:"Inherited "+t.inheritedMuscles+" muscles · "+t.inheritedWeights+" weights",657,219,16,MUTED);
        panel(g,95,262,1090,178);text(g,"Episode return",112,289,19,MINT);
        var values=new ArrayList<>(t.returns);double min=0,max=0;
        for(double v:values)if(Double.isFinite(v)){min=Math.min(min,v);max=Math.max(max,v);}
        double span=Math.max(.001,max-min);int x=120,y=310,w=1035,h=100;
        g.setColor(new Color(49,76,85));int zero=y+(int)(max/span*h);g.drawLine(x,zero,x+w,zero);
        int lastX=-1,lastY=-1;for(int i=0;i<values.size();i++){
            double v=values.get(i);int px=x+(int)(i*w/(double)Math.max(1,values.size()-1));
            if(!Double.isFinite(v)){g.setColor(new Color(218,100,105));g.drawLine(px-3,y+h-6,px+3,y+h);g.drawLine(px+3,y+h-6,px-3,y+h);lastX=-1;continue;}
            int py=y+(int)((max-v)/span*h);g.setColor(v>=0?MINT:GOLD);if(lastX>=0)g.drawLine(lastX,lastY,px,py);g.fillOval(px-2,py-2,4,4);lastX=px;lastY=py;
        }
        text(g,values.isEmpty()?"No completed episodes yet.":"Latest "+values.size()+" episodes · range "+scoreLabel(min)+" to "+scoreLabel(max),112,429,13,MUTED);
        panel(g,95,452,1090,198);text(g,"Anatomical experiments",112,479,19,MINT);
        String[] headings={"Attempt","Bones / muscles","Parent return","Candidate return","Inherited weights","Result"};
        int[] columns={112,218,405,582,765,970};for(int i=0;i<headings.length;i++)text(g,headings[i],columns[i],505,14,MUTED);
        var iterator=t.evolutionHistory.descendingIterator();int row=0;
        while(iterator.hasNext()&&row<5){var v=iterator.next();int yy=530+row++*23;
            String[] cells={Long.toString(v.attempt()),v.bones()+" / "+v.muscles(),scoreLabel(v.parentScore()),scoreLabel(v.childScore()),Integer.toString(v.inherited()),v.accepted()?"ACCEPTED":"Rejected"};
            for(int i=0;i<cells.length;i++)text(g,cells[i],columns[i],yy,15,i==5?(v.accepted()?MINT:GOLD):WHITE);
        }
        if(row==0)text(g,"Body experiments appear here after their four evaluation episodes.",112,545,16,MUTED);
        button(g,"Back to creature",95,665,240,44,true);button(g,t.training&&!t.paused?"Pause learning":"Run learning",345,665,250,44,true);
        button(g,t.evolveBody?"Body evolution: ON":"Body evolution: OFF",605,665,250,44,true);button(g,"Training speed "+game.speed+"×",865,665,320,44,true);
    }
    double previewYaw=.45,previewPitch=.28,lastOrbit;boolean orbit=true,dragging;
    int dragX,dragY;
    boolean beginDrag(){if(game.screen!=3||!in(115,325,440,222))return false;dragging=true;orbit=false;dragX=game.mouseX;dragY=game.mouseY;game.report("preview-drag",false,true,0);return true;}
    void drag(){if(!dragging)return;previewYaw+=(game.mouseX-dragX)*.012;previewPitch=Math.max(-1.45,Math.min(1.45,previewPitch+(game.mouseY-dragY)*.012));dragX=game.mouseX;dragY=game.mouseY;game.hudDirty=true;}
    void endDrag(){dragging=false;}
    V cameraPoint(V p,V center){
        V v=p.sub(center);double cy=Math.cos(previewYaw),sy=Math.sin(previewYaw),cx=Math.cos(previewPitch),sx=Math.sin(previewPitch);
        double a=v.x()*cy-v.z()*sy,z=v.x()*sy+v.z()*cy;
        return new V(a,v.y()*cx-z*sx,v.y()*sx+z*cx);
    }
    record PreviewFace(V a,V b,V c,int color,double depth){}
    void body(Graphics2D g,GenefallTrial t,int x,int y,int w,int h){
        V center=t.center();ArrayList<Face> geometry=new ArrayList<>();t.bodyFaces(geometry);
        ArrayList<PreviewFace> projected=new ArrayList<>();double extent=.5;
        for(Face f:geometry){V a=cameraPoint(f.a(),center),b=cameraPoint(f.b(),center),c=cameraPoint(f.c(),center);
            if(!Double.isFinite(a.length()+b.length()+c.length()))continue;
            extent=Math.max(extent,Math.max(a.length(),Math.max(b.length(),c.length())));
            V normal=b.sub(a).cross(c.sub(a)).unit();double light=.55+.45*Math.abs(normal.dot(new V(.35,.70,.62).unit()));
            int rgb=f.rgb(),color=((int)(((rgb>>16)&255)*light)<<16)|((int)(((rgb>>8)&255)*light)<<8)|(int)((rgb&255)*light);
            projected.add(new PreviewFace(a,b,c,color,(a.z()+b.z()+c.z())/3));
        }
        double scale=Math.min(w,h)*.45/extent;
        projected.sort(Comparator.comparingDouble(PreviewFace::depth));
        Graphics2D p=(Graphics2D)g.create();try{
            p.clipRect(x,y,w,h);p.setColor(new Color(21,36,43));p.fillRoundRect(x,y,w,h,9,9);
            p.setColor(new Color(52,74,79));p.drawLine(x+12,y+h/2,x+w-12,y+h/2);p.drawLine(x+w/2,y+12,x+w/2,y+h-12);
            for(PreviewFace f:projected){int[] xs={(int)(x+w*.5+f.a.x()*scale),(int)(x+w*.5+f.b.x()*scale),(int)(x+w*.5+f.c.x()*scale)};
                int[] ys={(int)(y+h*.5-f.a.y()*scale),(int)(y+h*.5-f.b.y()*scale),(int)(y+h*.5-f.c.y()*scale)};
                p.setColor(new Color(f.color));p.fillPolygon(xs,ys,3);}
            text(p,t.ids.length+" bones · "+t.body.joints().size()+" joints · "+t.outputs.length+" muscles",x+12,y+20,15,MINT);
        }finally{p.dispose();}
    }
    int[] parents={-1,-1};int mask=0,role=0;
    void resetCraft(){Arrays.fill(parents,-1);mask=0;role=0;}
    int craftMax(){return game.world.seedCraftMaximum(parents[0],parents[1]);}
    void crafting(Graphics2D g){
        panel(g,20,95,270,610);text(g,"Crafting",40,132,27,WHITE);
        button(g,"Combine seeds",30,150,250,44,true);
        text(g,"Keflex crossover",40,230,18,MINT);
        text(g,"Two seed parents become",40,263,15,WHITE);text(g,"one new genetic seed.",40,285,15,WHITE);
        text(g,"Mask controls which bits",40,323,15,WHITE);text(g,"come from each parent.",40,345,15,WHITE);
        text(g,"The mask is not consumed.",40,383,14,MUTED);
        text(g,"A small mutation introduces",40,421,14,MUTED);text(g,"new genetic variation.",40,443,14,MUTED);
        panel(g,300,112,680,620);text(g,"Available inventory",320,151,25,WHITE);
        text(g,"Select a role on the right, then click a seed stack.",320,178,15,WHITE);
        text(g,"Same parent twice requires two seeds.",320,201,14,MUTED);
        for(int i=0;i<30;i++)slot(g,15+bag.page*30+i,GRID_X+i%10*SLOT,GRID_Y+i/10*SLOT,false);
        button(g,"< Previous",320,420,126,35,bag.page>0);center(g,"Page "+(bag.page+1)+" / "+bag.pages(),640,443,16,WHITE);
        button(g,"Next >",834,420,126,35,bag.page+1<bag.pages());bar(g,BAG_BAR_Y);
        int i=slotAt(game.mouseX,game.mouseY);var s=i<0?null:bag.slots.get(i);
        if(s!=null)text(g,name(s.item())+" × "+s.count(),320,625,16,MINT);
        button(g,"Back to inventory",320,650,300,48,true);
        panel(g,988,95,272,635);center(g,"Combine seeds",1124,136,23,WHITE);
        text(g,"Click role · right-click clears",1000,162,13,MUTED);
        for(int k=0;k<3;k++){int yy=180+k*100,id=k<2?parents[k]:mask;
            g.setColor(role==k?new Color(87,117,99):new Color(40,59,66));g.fillRoundRect(996,yy,256,90,6,6);
            text(g,k==0?"Parent A × 1":k==1?"Parent B × 1":"Reusable mask",1008,yy+22,15,WHITE);
            if(id>=0){icon(g,new GenefallInventory.Item(GenefallInventory.SEED,id),1005,yy+29,46);text(g,"Keflex "+id,1060,yy+58,16,MINT);}
            else text(g,"Empty · choose seed",1008,yy+58,15,MUTED);
        }
        center(g,"Can craft: "+craftMax(),1124,499,19,WHITE);
        button(g,"Craft one",996,520,256,48,craftMax()>0);
        button(g,"Craft all ("+Math.min(512,craftMax())+")",996,580,256,48,craftMax()>0);
        text(g,"Output goes to inventory.",1004,660,14,MUTED);
        text(g,"Parents are consumed on craft.",1004,683,13,MUTED);
    }
    void craftClick(boolean right){
        for(int i=0;i<3;i++)if(in(996,180+i*100,256,90)){
            role=i;if(right){if(i<2)parents[i]=-1;else mask=0;}game.report("seed-role",false,true,0);return;
        }
        int slot=slotAt(game.mouseX,game.mouseY);if(slot>=0){
            var s=bag.slots.get(slot);if(s!=null&&s.item().kind()==GenefallInventory.SEED){
                if(role<2){parents[role]=s.item().a();role=Math.min(2,role+1);}else mask=s.item().a();
                game.report("seed-role",false,true,0);
            }return;
        }
        if(right)return;
        if(in(320,420,126,35))bag.page=Math.max(0,bag.page-1);
        else if(in(834,420,126,35))bag.page=Math.min(bag.pages()-1,bag.page+1);
        else if(in(320,650,300,48))game.openScreen(2);
        else if(in(996,520,256,48)||in(996,580,256,48)){
            int n=game.world.craftSeeds(parents[0],parents[1],mask,in(996,520,256,48)?1:craftMax());
            bag.sync(game.world);if(n>0)bag.choose(new GenefallInventory.Item(GenefallInventory.SEED,game.world.selected().id));
            game.report("seed-craft",false,n>0,0);game.say(n>0?"Created "+n+" genetic seed"+(n==1?".":"s."):"Choose two available parent seeds.");
        }
    }
    void network(Graphics2D g,GenefallTrial t,int x,int y,int w,int h){
        int count=t.policy.regions.size(),n=count-1;int[] px=new int[count],py=new int[count];int rootX=x+90,rootY=y+h/2;
        for(int i=0;i<n;i++){px[i]=x+180+(i%2)*125;py[i]=y+38+(i/2)*67;}px[n]=x+w-100;py[n]=rootY;
        text(g,"Sensors",x,y+14,14,MINT);text(g,"Muscles",x+w-73,y+14,14,GOLD);
        for(int i=0;i<count;i++){Region a=t.policy.regions.get(i);g.setColor(new Color(126,153,167,150));
            if(a.parent()==-2){for(int j=0;j<i;j++)g.drawLine(px[j],py[j],px[i],py[i]);g.drawLine(rootX,rootY,px[i],py[i]);}
            else{g.drawLine(a.parent()<0?rootX:px[a.parent()],a.parent()<0?rootY:py[a.parent()],px[i],py[i]);if(a.extra()>=0)g.drawLine(px[a.extra()],py[a.extra()],px[i],py[i]);}
        }
        for(int i=0;i<Math.min(12,t.sensors.length);i++){int yy=y+30+i*18;g.setColor(new Color(43,70,76));g.fillRect(x,yy,75,10);g.setColor(MINT);g.fillRect(x,yy,(int)(75*Math.min(1,Math.abs(t.sensors[i]))),10);}
        for(int i=0;i<count;i++){float[] a=t.policy.activity[i];double rms=0;if(a!=null){for(float v:a)rms+=v*v;rms=Math.sqrt(rms/a.length);}
            int glow=(int)(90+Math.min(1,rms)*140);g.setColor(new Color(glow,100,220));g.fillOval(px[i]-24,py[i]-24,48,48);center(g,"R"+(i+1),px[i],py[i]+5,15,WHITE);}
        for(int i=0;i<t.outputs.length;i++){int yy=y+25+i*Math.max(8,Math.min(16,250/t.outputs.length));g.setColor(new Color(65,60,53));g.fillRect(x+w-72,yy,66,7);g.setColor(GOLD);g.fillRect(x+w-72,yy,(int)(66*t.outputs[i]),7);}
    }
    void click(boolean right,boolean shift,boolean ctrl){
        int s=game.screen;
        if(s==1&&!right){if(in(460,280,360,50))game.openScreen(0);else if(in(460,340,360,50))game.openScreen(2);else if(in(460,400,360,50))game.openScreen(5);else if(in(460,460,360,50))game.openScreen(4);}
        else if(s==4&&!right){if(in(410,410,220,50))game.openScreen(1);else if(in(650,410,220,50)){game.report("discard-world",false,true,0);game.confirmExit();}}
        else if(s==5&&!right&&in(460,550,360,48))game.openScreen(1);
        else if(s==2){int i=slotAt(game.mouseX,game.mouseY);if(i>=0){
                if(ctrl&&bag.cursor==null){var stack=bag.slots.get(i);if(stack!=null){if(i<5)bag.selectTool(i);else bag.choose(stack.item());game.applySupply();game.report(i<5?"tool":"material",false,true,0);}}
                else{bag.click(i,right,shift);game.report("inventory-slot",false,true,0);}
            }else if(!right){if(in(320,420,126,35))bag.page=Math.max(0,bag.page-1);else if(in(834,420,126,35))bag.page=Math.min(bag.pages()-1,bag.page+1);else if(in(320,650,235,48))game.openScreen(3);else if(in(565,650,185,48))game.openScreen(6);else if(in(760,650,200,48))game.openScreen(0);}}
        else if(s==6){craftClick(right);}
        else if(s==8&&!right){if(in(95,665,240,44))game.openScreen(3);else if(game.trial!=null){if(in(345,665,250,44)){if(game.trial.training&&!game.trial.paused)game.trial.paused=true;else game.trial.train();game.report(game.trial.paused?"trial-pause":"train",false,true,0);}
            else if(in(605,665,250,44)){game.trial.setEvolveBody(!game.trial.evolveBody);game.report("body-evolution",false,true,0);}else if(in(865,665,320,44)){game.speed=game.speed==1?4:game.speed==4?16:1;game.report("speed",false,true,0);}}}
        else if(s==3&&!right){
            if(in(456,557,100,34)){orbit=!orbit;game.report("preview-orbit",false,true,0);}
            else if(in(95,162,46,44)){game.world.selected--;game.report("select",false,true,0);}
            else if(in(365,162,46,44)){game.world.selected++;game.report("select",false,true,0);}
            else if(in(95,215,220,44)){game.grow(game.world.selected().bytes(),null,false);}
            else if(in(325,215,250,44)){game.randomCreature();}
            else if(in(615,420,265,65))game.toggleGanglion();
            else if(in(615,577,260,32)&&game.trial!=null&&!game.ganglionConnected())game.openScreen(7);
            else if(in(890,420,275,65)&&game.trial!=null&&!game.ganglionConnected())game.openScreen(8);
            else if(in(615,528,260,45)&&game.trial!=null&&!game.ganglionConnected()){game.trial.setEvolveBody(!game.trial.evolveBody);game.report("body-evolution",false,true,0);}
            else if(in(95,620,200,42)){game.report("inventory-back",false,true,0);game.openScreen(2);}
            else if(in(310,620,220,42)&&game.displayCreature()!=null){game.follow=true;game.report("follow",false,true,0);game.openScreen(0);}
            else if(in(545,620,200,42)&&game.trial!=null){if(game.ganglionConnected()){var target=game.ganglionTarget();target.paused=!target.paused;game.report("trial-pause",false,true,0);}else if(game.trial.training&&!game.trial.paused){game.trial.paused=true;game.report("trial-pause",false,true,0);}else{game.trial.train();game.trialClock=0;game.report("train",false,true,0);}}
            else if(in(760,620,205,42)&&game.trial!=null){if(game.inhabitant==null)game.releaseCreature();else game.recallCreature();}
            else if(in(980,620,205,42)&&game.trial!=null){game.trial.replay();game.trialClock=0;game.report("replay",false,true,0);}
            else if(in(545,674,150,36)&&game.trial!=null)game.trainHere();
            else if(in(705,674,150,36)&&game.trial!=null){game.speed=game.speed==1?4:game.speed==4?16:1;game.report("speed",false,true,0);}
            else if(in(865,674,150,36)&&game.trial!=null)game.saveChampion();
            else if(in(1025,674,160,36))game.loadChampion();
        }game.hudDirty=true;
    }
    void update(){
        double now=org.lwjgl.glfw.GLFW.glfwGetTime();if(game.screen==3&&orbit&&!dragging)previewYaw+=Math.min(.1,Math.max(0,now-lastOrbit))*.65;lastOrbit=now;
        var layers=new ArrayList<HudDamage06.Layer>();
        if(game.screen==0){
            Object key=Arrays.asList(new ArrayList<>(bag.slots.subList(0,15)),bag.tool,bag.selected,game.brushMode);
            layers.add(new HudDamage06.Layer("hotbar",key,new Rectangle(0,590,HUD_W,210),this::playing));
            layers.add(new HudDamage06.Layer("crosshair",1,new Rectangle(630,390,20,20),g->{g.setColor(WHITE);g.drawLine(633,400,647,400);g.drawLine(640,393,640,407);}));
        }else{
            // Menu is refreshed at a bounded rate. Inventory/paused panels remain static unless dirty.
            Object key=game.screen==3||game.screen==6||game.screen==7||game.screen==8?++serial:Arrays.asList(game.screen,game.mouseX,game.mouseY,bag.page,bag.cursor,new ArrayList<>(bag.slots),bag.selected,bag.tool);
            layers.add(new HudDamage06.Layer("menu",key,new Rectangle(0,0,HUD_W,HUD_H),this::menu));
        }
        if(!game.message.isEmpty()&&game.screen!=4)layers.add(new HudDamage06.Layer("message",game.message,new Rectangle(190,12,900,48),g->{panel(g,190,12,900,48);center(g,game.message.length()>105?game.message.substring(0,105):game.message,640,42,16,WHITE);}));
        texture.update(layers);
    }
    long serial;
    void draw(int w,int h){texture.draw(w,h);}
    public void close(){texture.close();}
}
