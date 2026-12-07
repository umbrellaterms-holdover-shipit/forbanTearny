package chatterbox;

import java.awt.MouseInfo;
import java.awt.PointerInfo;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static chatterbox.FieldGeometry.*;

/** One 40 Hz pointer sample and movement clock shared by every open field. */
final class GlobalJoystick implements AutoCloseable {
    record Sample(Vector direction,String status,double dt){}
    private final CopyOnWriteArrayList<Consumer<Sample>> subscribers=new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"chatter-joystick");t.setDaemon(true);return t;});
    private long previous=System.nanoTime();
    GlobalJoystick(){clock.scheduleAtFixedRate(this::tick,0,25,TimeUnit.MILLISECONDS);}
    Runnable subscribe(Consumer<Sample> subscriber){subscribers.add(subscriber);return ()->subscribers.remove(subscriber);}
    private void tick(){
        long now=System.nanoTime();double dt=Math.min(.1,Math.max(0,(now-previous)/1e9));previous=now;
        if(subscribers.isEmpty())return;
        Vector direction=new Vector(0,0);String status="";
        try{
            PointerInfo pointer=MouseInfo.getPointerInfo();
            if(pointer==null)status="Mouse unavailable";
            else{var point=pointer.getLocation();var bounds=pointer.getDevice().getDefaultConfiguration().getBounds();
                direction=joystick(point.x,point.y,bounds.x,bounds.y,bounds.width,bounds.height);}
        }catch(RuntimeException ex){status="Global mouse unavailable";}
        Sample sample=new Sample(direction,status,dt);
        for(var subscriber:subscribers)try{subscriber.accept(sample);}catch(RuntimeException ignored){}
    }
    @Override public void close(){subscribers.clear();clock.shutdownNow();}
}
