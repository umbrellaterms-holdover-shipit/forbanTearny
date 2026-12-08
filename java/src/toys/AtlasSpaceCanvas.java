package toys;

import capabilities.AtlasSpatial;
import capabilities.AtlasSculpt;
import capabilities.KeflexLenses;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.Comparator;

/** Local orthographic spatial instrument. Camera and display filters never alter output values. */
final class AtlasSpaceCanvas extends JPanel {
    final AtlasSpatial.Shape shape;
    private KeflexLenses.View view;
    double yaw=.7,pitch=-.38,zoom=1,panX,panY,threshold=.45;
    int slice=-1,selected=-1;
    boolean wire=false;
    private Point drag;
    private boolean panning,dragged;
    private final Runnable interaction;
    private final Runnable edited;
    private AtlasSculpt sculpt;
    private boolean stroke,erase;
    private int brushRadius=1,editSlice,strokePoint=-1,lastCell=-1;
    private double brushAmount=.15,paintDensity=1,pointUnits=1;
    private double fixedExtent=1,fixedX,fixedY,fixedZ;
    private Rectangle sliceRect;
    private final ArrayList<Dot> hits=new ArrayList<>();
    private static final Color INK=new Color(217,240,238),SOFT=new Color(135,173,187),TEAL=new Color(105,234,207),VIOLET=new Color(174,139,243),GOLD=new Color(250,205,127);
    private record Dot(double x,double y,double depth,int index,double value){}
    private record Face(double depth,Shape path,Color color){}
    AtlasSpaceCanvas(AtlasSpatial.Shape shape,Runnable interaction,Runnable edited){
        this.shape=shape;this.interaction=interaction;this.edited=edited;
        setBackground(new Color(7,14,25));setPreferredSize(new Dimension(270,220));
        setToolTipText("Drag to orbit · Shift/middle drag to pan · wheel zoom · click to inspect · double-click fit");
        MouseAdapter m=new MouseAdapter(){
            public void mousePressed(MouseEvent e){
                drag=e.getPoint();dragged=false;
                panning=e.isShiftDown()||SwingUtilities.isMiddleMouseButton(e)||(!isEditing()&&SwingUtilities.isRightMouseButton(e));
                if(!isEditing()||panning||e.isAltDown())return;
                erase=SwingUtilities.isRightMouseButton(e);stroke=SwingUtilities.isLeftMouseButton(e)||erase;lastCell=-1;
                if(!stroke)return;
                sculpt.begin();
                if(shape==AtlasSpatial.Shape.VOLUME)brush(e.getPoint());
                else{pick(e.getPoint());strokePoint=selected;if(shape==AtlasSpatial.Shape.TERRAIN)brush(e.getPoint());}
            }
            public void mouseDragged(MouseEvent e){
                if(drag==null)return;int dx=e.getX()-drag.x,dy=e.getY()-drag.y;if(dx!=0||dy!=0)dragged=true;
                if(stroke&&isEditing()){
                    if(shape==AtlasSpatial.Shape.WALK||shape==AtlasSpatial.Shape.CLOUD){
                        if(strokePoint>=0){double[] d=AtlasSculpt.worldDelta(dx*pointUnits,-dy*pointUnits,yaw,pitch);sculpt.translate(strokePoint,d[0],d[1],d[2]);sync();}
                    }else brush(e.getPoint());
                }else if(panning){panX+=dx;panY+=dy;}
                else{yaw+=dx*.012;pitch=Math.max(-1.55,Math.min(1.55,pitch+dy*.012));}
                drag=e.getPoint();repaint();
            }
            public void mouseReleased(MouseEvent e){
                if(drag==null)return;drag=null;interaction.run();
                if(stroke){stroke=false;strokePoint=-1;if(sculpt!=null&&sculpt.finish())edited.run();}
                else if(!dragged&&SwingUtilities.isLeftMouseButton(e)){if(e.getClickCount()==2)fit();else pick(e.getPoint());}
            }
            public void mouseWheelMoved(MouseWheelEvent e){zoom=Math.max(.15,Math.min(12,zoom*Math.pow(1.12,-e.getPreciseWheelRotation())));interaction.run();repaint();}
        };addMouseListener(m);addMouseMotionListener(m);addMouseWheelListener(m);
    }
    boolean isEditing(){return sculpt!=null;}
    KeflexLenses.View editedView(){return view;}
    void beginSculpt(){
        if(view==null)throw new IllegalStateException("No spatial material");
        sculpt=new AtlasSculpt(view.y());editSlice=Math.max(0,Math.min(side()-1,slice));
        if(shape==AtlasSpatial.Shape.WALK||shape==AtlasSpatial.Shape.CLOUD)bounds(view.y());
        sync();
    }
    void endSculpt(){sculpt=null;stroke=false;strokePoint=-1;sliceRect=null;repaint();}
    void undo(){if(sculpt!=null&&sculpt.undo()){sync();edited.run();}}
    void redo(){if(sculpt!=null&&sculpt.redo()){sync();edited.run();}}
    void clearField(){if(sculpt!=null&&(shape==AtlasSpatial.Shape.TERRAIN||shape==AtlasSpatial.Shape.VOLUME)){sculpt.fill(0);if(sculpt.finish()){sync();edited.run();}}}
    void brushRadius(int n){brushRadius=n;}
    void brushAmount(double n){brushAmount=n;}
    void paintDensity(double n){paintDensity=n;}
    int editSlice(){return editSlice;}
    void editSlice(int n){editSlice=Math.max(0,Math.min(side()-1,n));repaint();}
    private void sync(){view=new KeflexLenses.View(view.kind(),sculpt.snapshot(),view.x().clone(),view.columns(),view.parents().clone(),"Sculpted spatial material");repaint();}
    private void bounds(double[] a){
        double[] lo={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},hi={-Double.MAX_VALUE,-Double.MAX_VALUE,-Double.MAX_VALUE};
        for(int i=0;i<a.length;i++){int k=i%3;lo[k]=Math.min(lo[k],a[i]);hi[k]=Math.max(hi[k],a[i]);}
        fixedExtent=Math.max(1e-9,Math.max((hi[0]-lo[0])/2,Math.max((hi[1]-lo[1])/2,(hi[2]-lo[2])/2)));
        if(fixedExtent<1e-6)fixedExtent=1;
        fixedX=(lo[0]+hi[0])/2;fixedY=(lo[1]+hi[1])/2;fixedZ=(lo[2]+hi[2])/2;
    }
    private void brush(Point p){
        if(shape==AtlasSpatial.Shape.VOLUME){
            Rectangle r=sliceRect;if(r==null||!r.contains(p))return;int n=side(),x=Math.min(n-1,(p.x-r.x)*n/r.width),y=Math.min(n-1,(p.y-r.y)*n/r.height),i=editSlice*n*n+y*n+x;
            if(i==lastCell)return;lastCell=i;selected=i;sculpt.voxel(n,x,y,editSlice,erase?0:paintDensity);sync();
        }else if(shape==AtlasSpatial.Shape.TERRAIN){
            pick(p);if(selected<0||selected==lastCell)return;lastCell=selected;sculpt.terrain(side(),selected,brushRadius,erase?-brushAmount:brushAmount);sync();
        }
    }
    void install(KeflexLenses.View v){view=v;if(v==null||selected>=pointCount())selected=-1;repaint();}
    int pointCount(){return view==null?0:shape==AtlasSpatial.Shape.WALK||shape==AtlasSpatial.Shape.CLOUD?view.y().length/3:view.y().length;}
    int side(){return view==null?1:view.columns();}
    void fit(){yaw=.7;pitch=-.38;zoom=1;panX=panY=0;if(view!=null&&isEditing()&&(shape==AtlasSpatial.Shape.WALK||shape==AtlasSpatial.Shape.CLOUD))bounds(view.y());repaint();}
    private void pick(Point p){
        double best=16*16;Dot chosen=null;
        for(Dot d:hits){double dist=Point2D.distanceSq(d.x,d.y,p.x,p.y);if(dist<=best){best=dist;chosen=d;}}
        selected=chosen==null?-1:chosen.index;repaint();
    }
    private static Color mix(Color a,Color b,double f){f=Math.max(0,Math.min(1,f));return new Color((int)(a.getRed()*(1-f)+b.getRed()*f),(int)(a.getGreen()*(1-f)+b.getGreen()*f),(int)(a.getBlue()*(1-f)+b.getBlue()*f));}
    private static Color alpha(Color c,int a){return new Color(c.getRed(),c.getGreen(),c.getBlue(),Math.max(0,Math.min(255,a)));}
    private Dot screen(double x,double y,double z,int index,double value,double scale,double cx,double cy){
        var p=AtlasSpatial.project(x,y,z,yaw,pitch);return new Dot(cx+p.x()*scale,cy-p.y()*scale,p.depth(),index,value);
    }
    private static Shape polygon(Dot... points){Path2D p=new Path2D.Double();p.moveTo(points[0].x,points[0].y);for(int i=1;i<points.length;i++)p.lineTo(points[i].x,points[i].y);p.closePath();return p;}
    private static Face face(Color c,Dot... p){double z=0;for(Dot q:p)z+=q.depth/p.length;return new Face(z,polygon(p),c);}
    private void axis(Graphics2D g,double scale,double cx,double cy){
        Dot a=screen(0,0,0,-1,0,scale,cx,cy);double[][] axes={{1.2,0,0},{0,1.2,0},{0,0,1.2}};String[] labels={"x","y","z"};
        for(int i=0;i<3;i++){Dot b=screen(axes[i][0],axes[i][1],axes[i][2],-1,0,scale,cx,cy);g.setColor(new Color(116,158,178,78));g.draw(new Line2D.Double(a.x,a.y,b.x,b.y));g.setColor(SOFT);g.drawString(labels[i],(float)b.x+3,(float)b.y);}
    }
    private void drawSlice(Graphics2D g,int w,int h,double[] a){
        int n=side(),size=Math.min(160,Math.min(w-24,h-90));if(size<n||n<1){sliceRect=null;return;}
        int x=w-size-12,y=h-size-35;sliceRect=new Rectangle(x,y,size,size);
        g.setColor(new Color(8,16,28,245));g.fillRoundRect(x-5,y-24,size+10,size+29,10,10);
        g.setColor(GOLD);g.drawString("Slice "+(editSlice+1)+"/"+n,x,y-8);
        for(int row=0;row<n;row++)for(int col=0;col<n;col++){
            int i=editSlice*n*n+row*n+col,xx=x+col*size/n,yy=y+row*size/n,ww=x+(col+1)*size/n-xx,hh=y+(row+1)*size/n-yy;
            g.setColor(mix(new Color(22,34,51),TEAL,a[i]));g.fillRect(xx,yy,Math.max(1,ww-1),Math.max(1,hh-1));
            if(i==selected){g.setColor(GOLD);g.drawRect(xx,yy,Math.max(1,ww-1),Math.max(1,hh-1));}
        }
    }
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();hits.clear();
        try{
            int w=getWidth(),h=getHeight();if(w<2||h<2)return;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0,0,new Color(15,28,43),w,h,new Color(5,12,22)));g.fillRect(0,0,w,h);
            for(int i=0;i<70;i++){g.setColor(new Color(126,184,206,10+i%22));g.fillOval((i*137)%w,(i*73)%h,2,2);}
            g.setFont(AtlasChrome.SMALL);
            if(view==null){g.setColor(SOFT);g.drawString("Waiting for material",14,24);return;}
            double[] a=view.y();double scale=Math.max(1,Math.min(w,h-35))*.34*zoom,cx=w/2.0+panX,cy=(h-24)/2.0+panY;
            axis(g,scale,cx,cy);
            if(shape==AtlasSpatial.Shape.WALK||shape==AtlasSpatial.Shape.CLOUD){
                int n=a.length/3;double[] min={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},max={-Double.MAX_VALUE,-Double.MAX_VALUE,-Double.MAX_VALUE};
                for(int i=0;i<a.length;i++){int k=i%3;min[k]=Math.min(min[k],a[i]);max[k]=Math.max(max[k],a[i]);}
                if(!isEditing())bounds(a);double extent=fixedExtent;pointUnits=extent/scale;
                Dot[] pts=new Dot[n];for(int i=0;i<n;i++)pts[i]=screen((a[3*i]-fixedX)/extent,(a[3*i+1]-fixedY)/extent,(a[3*i+2]-fixedZ)/extent,i,i/(double)Math.max(1,n-1),scale,cx,cy);
                if(shape==AtlasSpatial.Shape.WALK){
                    ArrayList<Integer> segments=new ArrayList<>();for(int i=1;i<n;i++)segments.add(i);
                    segments.sort(Comparator.comparingDouble(i->(pts[i-1].depth+pts[i].depth)/2));
                    for(int i:segments){Dot p=pts[i-1],q=pts[i];Color c=mix(VIOLET,TEAL,q.value);g.setColor(alpha(c,35));g.setStroke(new BasicStroke(7,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(new Line2D.Double(p.x,p.y,q.x,q.y));g.setColor(alpha(c,220));g.setStroke(new BasicStroke(1.7f));g.draw(new Line2D.Double(p.x,p.y,q.x,q.y));}
                }
                for(Dot p:pts)hits.add(p);hits.sort(Comparator.comparingDouble(Dot::depth));
                for(Dot p:hits){Color c=mix(VIOLET,TEAL,p.value);double radius=shape==AtlasSpatial.Shape.CLOUD?3.5:2;
                    g.setColor(alpha(c,35));g.fill(new Ellipse2D.Double(p.x-radius*3,p.y-radius*3,radius*6,radius*6));g.setColor(c);g.fill(new Ellipse2D.Double(p.x-radius,p.y-radius,radius*2,radius*2));}
            }else if(shape==AtlasSpatial.Shape.TERRAIN){
                int n=side();Dot[] p=new Dot[a.length];for(int i=0;i<a.length;i++)p[i]=screen(2*(i%n)/(double)(n-1)-1,1.3*(a[i]-.5),2*(i/n)/(double)(n-1)-1,i,a[i],scale,cx,cy);
                ArrayList<Face> faces=new ArrayList<>();
                for(int z=0;z<n-1;z++)for(int x=0;x<n-1;x++){int i=z*n+x;double v=(a[i]+a[i+1]+a[i+n]+a[i+n+1])/4;faces.add(face(mix(new Color(25,58,90),TEAL,v),p[i],p[i+1],p[i+n+1],p[i+n]));}
                faces.sort(Comparator.comparingDouble(Face::depth));g.setStroke(new BasicStroke(.8f));for(Face f:faces){if(!wire){g.setColor(alpha(f.color,215));g.fill(f.path);}g.setColor(alpha(mix(f.color,INK,.45),140));g.draw(f.path);}
                for(Dot d:p)hits.add(d);hits.sort(Comparator.comparingDouble(Dot::depth));
            }else{
                int n=side();double step=2.0/n,half=step*.42;ArrayList<Face> faces=new ArrayList<>();
                int[][] corners={{-1,-1,-1},{1,-1,-1},{1,1,-1},{-1,1,-1},{-1,-1,1},{1,-1,1},{1,1,1},{-1,1,1}};
                int[][] sides={{0,1,2,3},{4,7,6,5},{0,4,5,1},{3,2,6,7},{0,3,7,4},{1,5,6,2}};
                for(int i=0;i<a.length;i++){int z=i/(n*n);if(a[i]<threshold||slice>=0&&z!=Math.min(slice,n-1))continue;
                    double x=-1+(i%n+.5)*step,y=-1+(i/n%n+.5)*step,zz=-1+(z+.5)*step;
                    Dot d=screen(x,y,zz,i,a[i],scale,cx,cy);hits.add(d);
                    Dot[] p=new Dot[8];for(int k=0;k<8;k++)p[k]=screen(x+half*corners[k][0],y+half*corners[k][1],zz+half*corners[k][2],i,a[i],scale,cx,cy);
                    for(int k=0;k<6;k++){int[] q=sides[k];Color c=mix(VIOLET,TEAL,a[i]);faces.add(face(mix(c,new Color(9,23,36),.12+(k%3)*.19),p[q[0]],p[q[1]],p[q[2]],p[q[3]]));}
                }
                faces.sort(Comparator.comparingDouble(Face::depth));g.setStroke(new BasicStroke(.65f));for(Face f:faces){if(!wire){g.setColor(alpha(f.color,224));g.fill(f.path);}g.setColor(alpha(mix(f.color,INK,.45),130));g.draw(f.path);}
                hits.sort(Comparator.comparingDouble(Dot::depth));
            }
            for(Dot p:hits)if(p.index==selected){g.setColor(GOLD);g.setStroke(new BasicStroke(1.7f));g.draw(new Ellipse2D.Double(p.x-8,p.y-8,16,16));}
            g.setColor(new Color(8,20,30,230));g.fillRoundRect(9,9,Math.min(w-18,210),25,10,10);g.setColor(INK);g.drawString(shape==AtlasSpatial.Shape.VOLUME?hits.size()+" / "+a.length+" visible voxels":pointCount()+" spatial samples",18,26);
            String detail=selected<0?"Drag orbit · wheel zoom":shape==AtlasSpatial.Shape.WALK||shape==AtlasSpatial.Shape.CLOUD?
                String.format(java.util.Locale.ROOT,"#%d  x %.3g  y %.3g  z %.3g",selected,a[selected*3],a[selected*3+1],a[selected*3+2]):
                String.format(java.util.Locale.ROOT,"#%d  value %.4g",selected,a[selected]);
            g.setColor(SOFT);g.drawString(detail,12,h-12);
            if(isEditing()){
                g.setColor(GOLD);g.drawString(shape==AtlasSpatial.Shape.VOLUME?"Paint the slice · Alt-drag orbit":shape==AtlasSpatial.Shape.TERRAIN?"Left raise · Right lower · Alt-drag orbit":"Drag a point · Alt-drag orbit",12,45);
                if(shape==AtlasSpatial.Shape.VOLUME)drawSlice(g,w,h,a);
            }else sliceRect=null;
        }finally{g.dispose();}
    }
}
