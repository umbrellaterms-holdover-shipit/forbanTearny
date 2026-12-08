package toys;

import capabilities.FileCreature;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.Arrays;
import java.util.function.IntConsumer;

/** The native FileCreature motion model, with a local, interactive anatomical view. */
final class AtlasCreatureCanvas extends JPanel {
    private static final Color INK=new Color(219,244,233), SOFT=new Color(139,178,183), GOLD=new Color(255,212,141);
    private FileCreature.Motion motion;
    private byte[] genome;
    private int offset,selected;
    private double zoom=1,panX,panY;
    private boolean animate=true;
    private Point drag;
    private double[] sx=new double[0],sy=new double[0];
    private final IntConsumer poke;
    AtlasCreatureCanvas(IntConsumer poke){
        this.poke=poke;setOpaque(true);setBackground(new Color(5,24,32));setPreferredSize(new Dimension(270,220));
        setToolTipText("Click an organ to send a pulse; middle/right drag to pan; wheel zoom; double-click fits.");
        MouseAdapter m=new MouseAdapter(){
            public void mousePressed(MouseEvent e){
                if(SwingUtilities.isMiddleMouseButton(e)||SwingUtilities.isRightMouseButton(e)||e.isShiftDown()){drag=e.getPoint();return;}
                if(!SwingUtilities.isLeftMouseButton(e)||motion==null)return;
                if(e.getClickCount()==2){fit();return;}
                int hit=-1;double best=24*24;
                for(int i=0;i<sx.length;i++){double d=Point2D.distanceSq(sx[i],sy[i],e.getX(),e.getY());if(d<best){best=d;hit=i;}}
                if(hit>=0){selected=hit;motion.poke(hit);poke.accept(hit);repaint();}
            }
            public void mouseDragged(MouseEvent e){if(drag!=null){panX+=e.getX()-drag.x;panY+=e.getY()-drag.y;drag=e.getPoint();repaint();}}
            public void mouseReleased(MouseEvent e){drag=null;}
            public void mouseWheelMoved(MouseWheelEvent e){zoom=Math.max(.15,Math.min(16,zoom*Math.pow(1.16,-e.getPreciseWheelRotation())));repaint();}
        };addMouseListener(m);addMouseMotionListener(m);addMouseWheelListener(m);
    }
    void install(byte[] bytes,int at){
        if(offset==at&&genome!=null&&(genome==bytes||Arrays.equals(genome,bytes)))return;
        genome=bytes;offset=at;motion=new FileCreature.Motion(FileCreature.grow(bytes,at,FileCreature.MAX_NODES));
        motion.alive=animate;selected=0;sx=new double[motion.x.length];sy=new double[motion.y.length];repaint();
    }
    void clear(){motion=null;genome=null;sx=sy=new double[0];repaint();}
    void animate(boolean value){animate=value;if(motion!=null){motion.alive=value;motion.pose();}repaint();}
    void tick(){if(motion!=null&&animate&&isShowing()){for(int i=0;i<2;i++)motion.step();repaint();}}
    void fit(){zoom=1;panX=panY=0;repaint();}
    FileCreature.Motion motion(){return motion;}
    int selected(){return selected;}
    int offset(){return offset;}
    byte[] genome(){return genome;}
    FileCreature.Organ organ(){return motion==null?null:motion.body.organs().get(selected);}
    private static Color alpha(Color c,int a){return new Color(c.getRed(),c.getGreen(),c.getBlue(),Math.max(0,Math.min(255,a)));}
    private static Color mix(Color a,Color b,double t){return new Color((int)(a.getRed()+(b.getRed()-a.getRed())*t),(int)(a.getGreen()+(b.getGreen()-a.getGreen())*t),(int)(a.getBlue()+(b.getBlue()-a.getBlue())*t));}
    private static void halo(Graphics2D g,double x,double y,double r,Color c,int a){
        if(r<1)return;g.setPaint(new RadialGradientPaint(new Point2D.Double(x,y),(float)r,new float[]{0,.4f,1},new Color[]{alpha(c,a),alpha(c,a/3),alpha(c,0)}));g.fill(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
    }
    private static Shape tissue(double ax,double ay,double bx,double by,double width,double bend){
        double dx=bx-ax,dy=by-ay,len=Math.hypot(dx,dy);if(len<.001)return new Ellipse2D.Double(ax-width,ay-width,2*width,2*width);
        double nx=-dy/len,ny=dx/len,cx=(ax+bx)/2+nx*bend,cy=(ay+by)/2+ny*bend;
        Path2D p=new Path2D.Double();p.moveTo(ax+nx*width,ay+ny*width);p.quadTo(cx+nx*width,cy+ny*width,bx+nx*width*.4,by+ny*width*.4);
        p.lineTo(bx-nx*width*.4,by-ny*width*.4);p.quadTo(cx-nx*width,cy-ny*width,ax-nx*width,ay-ny*width);p.closePath();return p;
    }
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
        try{
            int w=getWidth(),h=getHeight();if(w<2||h<2)return;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0,0,new Color(6,24,34),w,h,new Color(15,47,49)));g.fillRect(0,0,w,h);
            for(int i=0;i<110;i++){
                double x=(i*137.508)%w,y=(i*73.37+9*Math.sin(i))%h;g.setColor(new Color(144,216,211,12+i%24));g.fill(new Ellipse2D.Double(x,y,1+i%3*.6,1+i%3*.6));
            }
            if(motion==null){g.setColor(SOFT);g.drawString("Waiting for material",16,24);return;}
            var organs=motion.body.organs();double xmin=0,xmax=0,ymin=0,ymax=0;
            for(int i=0;i<motion.x.length;i++){xmin=Math.min(xmin,motion.x[i]);xmax=Math.max(xmax,motion.x[i]);ymin=Math.min(ymin,motion.y[i]);ymax=Math.max(ymax,motion.y[i]);}
            double scale=Math.min(Math.max(1,w-52)/Math.max(65,xmax-xmin),Math.max(1,h-76)/Math.max(65,ymax-ymin))*zoom;
            for(int i=0;i<sx.length;i++){sx[i]=w/2.0+panX+(motion.x[i]-(xmin+xmax)/2)*scale;sy[i]=(h-24)/2.0+panY+(motion.y[i]-(ymin+ymax)/2)*scale;}
            float hue=(genome[offset]&255)/255f;
            Color body=Color.getHSBColor(hue,.46f,.76f),pearl=mix(body,INK,.7),shadow=mix(body,new Color(4,20,30),.76);
            halo(g,sx[0],sy[0],Math.min(70,30*scale+10),body,70);
            for(int i=1;i<organs.size();i++){
                var o=organs.get(i);int parent=o.parent();double ax=sx[parent],ay=sy[parent],bx=sx[i],by=sy[i],len=Math.hypot(bx-ax,by-ay);
                double r=Math.max(1.3,Math.min(18,(2+o.thickness()*.29)*scale));
                Shape shape=tissue(ax,ay,bx,by,r,Math.sin(motion.time*1.4+i*.77)*Math.min(8,len*.1));
                g.setColor(alpha(body,32));g.setStroke(new BasicStroke(8,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(shape);
                g.setPaint(new GradientPaint((float)ax,(float)ay,shadow,(float)bx,(float)by,body));g.fill(shape);g.setColor(alpha(pearl,120));g.setStroke(new BasicStroke(.8f));g.draw(shape);
                if(motion.energy[i]>.04){double t=.5+.38*Math.sin(motion.time*3.3-i*.4);double x=ax+(bx-ax)*t,y=ay+(by-ay)*t;g.setColor(alpha(pearl,(int)(motion.energy[i]*240)));g.fill(new Ellipse2D.Double(x-2,y-2,4,4));}
            }
            for(int i=organs.size()-1;i>=0;i--){
                var o=organs.get(i);double x=sx[i],y=sy[i],energy=motion.energy[i];
                double r=Math.max(3,Math.min(22,((i==0?8.5:2.1)+o.thickness()*.24+energy*2)*scale));
                if(i==0||o.children()==0||energy>.25)halo(g,x,y,r*3,body,38+(int)(energy*90));
                g.setPaint(new RadialGradientPaint(new Point2D.Double(x-r*.3,y-r*.35),(float)(r*1.4),new float[]{0,.48f,1},new Color[]{pearl,body,shadow}));
                g.fill(new Ellipse2D.Double(x-r,y-r,2*r,2*r));g.setColor(alpha(pearl,155));g.setStroke(new BasicStroke(.8f));g.draw(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
                if(i==0){g.setColor(shadow);g.fill(new Ellipse2D.Double(x-r*.28,y-r*.28,r*.56,r*.56));g.setColor(pearl);g.fill(new Ellipse2D.Double(x-r*.17,y-r*.22,r*.18,r*.18));}
                if(energy>.1){g.setColor(alpha(INK,(int)(energy*235)));g.fill(new Ellipse2D.Double(x-r*.32,y-r*.32,r*.64,r*.64));}
                if(i==selected){g.setColor(GOLD);g.setStroke(new BasicStroke(1.2f));g.draw(new Arc2D.Double(x-r-5,y-r-5,2*r+10,2*r+10,25,130,Arc2D.OPEN));g.draw(new Arc2D.Double(x-r-5,y-r-5,2*r+10,2*r+10,205,130,Arc2D.OPEN));}
            }
            var o=organ();g.setFont(AtlasChrome.SMALL);g.setColor(SOFT);g.drawString(organs.size()+" organs  ·  byte "+o.address()+"  ·  "+String.format(java.util.Locale.ROOT,"%.1f×",zoom),12,h-12);
            g.setColor(new Color(6,23,31,220));g.fillRoundRect(10,10,Math.min(w-20,186),24,10,10);g.setColor(INK);g.drawString("Touch an organ to wake it",19,26);
            int bw=Math.min(120,Math.max(0,w-25));g.setColor(new Color(36,71,72));g.fillRoundRect(w-bw-12,h-20,bw,4,4,4);g.setColor(GOLD);g.fillRoundRect(w-bw-12,h-20,(int)(bw*motion.energy[selected]),4,4,4);
        }finally{g.dispose();}
    }
}
