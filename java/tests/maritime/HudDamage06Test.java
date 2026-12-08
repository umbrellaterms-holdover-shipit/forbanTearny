package maritime;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class HudDamage06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static HudDamage06.Layer layer(String id,int key,Rectangle r,Color color,AtomicInteger calls){
        return new HudDamage06.Layer(id,key,r,g->{
            calls.incrementAndGet();g.setColor(color);g.fillRoundRect(r.x,r.y,r.width-1,r.height-1,8,8);
        });
    }
    static long bytes(List<Rectangle> rects){long n=0;for(var r:rects)n+=4L*r.width*r.height;return n;}
    static void compare(HudDamage06 cached,List<HudDamage06.Layer> layers){
        var fresh=new HudDamage06(cached.width,cached.height);fresh.update(layers);
        check(Arrays.equals(cached.pixels,fresh.pixels),"partial redraw differs from full composition");
    }
    public static void main(String[] args){
        var hud=new HudDamage06(1280,800);
        var staticCalls=new AtomicInteger();var dynamicCalls=new AtomicInteger();
        var fixed=layer("controls",1,new Rectangle(12,12,360,308),new Color(12,23,30,225),staticCalls);
        var target=layer("target",1,new Rectangle(400,16,480,80),new Color(90,120,180,190),dynamicCalls);
        var message=layer("message",1,new Rectangle(300,110,680,32),new Color(100,60,20,145),dynamicCalls);
        check(bytes(hud.update(List.of(fixed,target,message)))==4096000,"initialize whole texture");
        int calls=staticCalls.get()+dynamicCalls.get();
        check(hud.update(List.of(fixed,target,message)).isEmpty()&&staticCalls.get()+dynamicCalls.get()==calls,"unchanged layers never repaint");
        var next=layer("target",2,target.bounds(),new Color(180,90,120,190),dynamicCalls);
        int before=staticCalls.get();
        long partial=bytes(hud.update(List.of(fixed,next,message)));
        check(partial>0&&partial<=480L*80*4&&staticCalls.get()==before,"target damage does not repaint controls");
        compare(hud,List.of(fixed,next,message));
        hud.update(List.of(fixed,next));compare(hud,List.of(fixed,next));
        var moved=layer("target",3,new Rectangle(200,100,480,80),new Color(180,90,120,190),dynamicCalls);
        hud.update(List.of(fixed,moved));compare(hud,List.of(fixed,moved));
        var menu=layer("menu",1,new Rectangle(0,0,1280,800),new Color(0,0,0,145),dynamicCalls);
        hud.update(List.of(fixed,moved,menu));compare(hud,List.of(fixed,moved,menu));
        hud.update(List.of(fixed,moved));compare(hud,List.of(fixed,moved));
        hud.update(List.of(moved,fixed));compare(hud,List.of(moved,fixed));
        check(hud.update(List.of(moved,fixed)).isEmpty(),"stable reordered layers");
        var samePixels=layer("target",4,moved.bounds(),new Color(180,90,120,190),dynamicCalls);
        check(hud.update(List.of(samePixels,fixed)).isEmpty(),"changed key but identical pixels needs no upload");
        System.out.println("HudDamage06: unchanged, partial, overlap, movement, removal, menu and order checks passed; target update "+partial+" bytes.");
    }
}
