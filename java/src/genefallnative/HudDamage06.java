package genefallnative;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/** State-keyed HUD layers composited into one ordinary ARGB image.
 * Repaint only damaged regions, preserving layer order and alpha composition. */
final class HudDamage06 {
    record Layer(String id,Object key,Rectangle bounds,Consumer<Graphics2D> paint){}
    final int width,height;
    final BufferedImage image;
    final int[] pixels,prior;
    Map<String,Layer> previous=new LinkedHashMap<>();
    boolean initialized;
    HudDamage06(int width,int height){
        this.width=width;this.height=height;
        image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        prior=new int[pixels.length];
    }
    void damage(List<Rectangle> out,Rectangle area){
        var r=area.intersection(new Rectangle(0,0,width,height));
        if(r.isEmpty())return;
        // Merge overlapping regions to avoid drawing/uploading the same pixels twice.
        for(int i=0;i<out.size();){
            if(r.intersects(out.get(i))){r=r.union(out.remove(i));i=0;}
            else i++;
        }
        out.add(r);
    }
    List<Rectangle> update(List<Layer> layers){
        var next=new LinkedHashMap<String,Layer>();
        var dirty=new ArrayList<Rectangle>();
        for(var layer:layers){
            if(next.put(layer.id,layer)!=null)throw new IllegalArgumentException("Duplicate HUD layer: "+layer.id);
            var old=previous.get(layer.id);
            if(old==null||!Objects.equals(old.key,layer.key)||!old.bounds.equals(layer.bounds)){
                if(old!=null)damage(dirty,old.bounds);damage(dirty,layer.bounds);
            }
        }
        for(var old:previous.values())if(!next.containsKey(old.id))damage(dirty,old.bounds);
        // The caller supplies a stable layer order; handle a changed order defensively.
        var commonOld=new ArrayList<>(previous.keySet());commonOld.retainAll(next.keySet());
        var commonNew=new ArrayList<>(next.keySet());commonNew.retainAll(previous.keySet());
        if(!commonOld.equals(commonNew))damage(dirty,new Rectangle(0,0,width,height));
        boolean first=!initialized;
        if(first){dirty.clear();dirty.add(new Rectangle(0,0,width,height));}
        var changed=new ArrayList<Rectangle>();
        for(var r:dirty){
            for(int y=r.y;y<r.y+r.height;y++)System.arraycopy(pixels,y*width+r.x,prior,y*width+r.x,r.width);
            Graphics2D g=image.createGraphics();
            try{
                g.setClip(r);g.setComposite(AlphaComposite.Clear);g.fillRect(r.x,r.y,r.width,r.height);
                g.setComposite(AlphaComposite.SrcOver);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                for(var layer:layers)if(layer.bounds.intersects(r)){
                    Graphics2D part=(Graphics2D)g.create();
                    try{part.clip(layer.bounds);layer.paint.accept(part);}finally{part.dispose();}
                }
            }finally{g.dispose();}
            if(first){changed.add(r);continue;}
            int left=r.x+r.width,right=-1,top=r.y+r.height,bottom=-1;
            for(int y=r.y;y<r.y+r.height;y++)for(int x=r.x;x<r.x+r.width;x++){
                int i=y*width+x;if(pixels[i]==prior[i])continue;
                left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
            }
            if(right>=left)changed.add(new Rectangle(left,top,right-left+1,bottom-top+1));
        }
        previous=next;initialized=true;return changed;
    }
}
