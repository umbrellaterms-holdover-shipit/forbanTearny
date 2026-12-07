package chatterbox;

import javafx.animation.AnimationTimer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.WritableImage;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import org.lwjgl.system.MemoryUtil;
import java.nio.*;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;
import static org.lwjgl.openal.AL10.*;
import static chatterbox.Json.*;
import static chatterbox.FieldGeometry.*;
import chatterbox.FieldGeometry.Vector;

/** Independent field state. Only FieldAudio's thread touches native sources. */
final class SoundField extends Region implements AutoCloseable {
    static final int RATE=Pcm.RATE;
    private final Engine engine;
    private final FieldAudio audio;
    private final String fieldId;
    private final long worldSeed;
    private final Canvas canvas=new Canvas();
    private final OceanMotion ocean=new OceanMotion();
    private Appearance.Ocean palette=Appearance.defaultOcean();
    private double oceanIntensity=.75;
    private boolean animateOcean=true;
    private WritableImage oceanImage;
    private long lastFrame,lastOcean;
    private double lastFrameMs;
    private Color deep,quiet,bright,listener,ink;
    private final EnumSet<KeyCode> keys=EnumSet.noneOf(KeyCode.class);
    private final Random rng=new Random();
    private final AnimationTimer timer;
    private final Runnable unsubscribe;
    private volatile Position position=new Position(0,0);
    private volatile Vector keyboard=new Vector(0,0),stick=new Vector(0,0);
    private volatile boolean joystick=true,proximity,playing,closed,pending;
    private boolean viewVisible;
    private volatile boolean ambient=true;
    private volatile double speed=SPEED,volume=1;
    private volatile FieldFilter filter=FieldFilter.DEFAULT;
    private volatile long epoch;
    private volatile String sessionId="",fieldName="Listen";
    private volatile ExplorationRecords.Session session;
    private final java.util.concurrent.atomic.AtomicReference<Spot> clicked=new java.util.concurrent.atomic.AtomicReference<>();
    private volatile String status="Press Play to begin",inputStatus="";
    private volatile List<VisibleVoice> audibleVoices=List.of();
    // Audio-thread-owned state.
    private final ArrayList<Voice> voices=new ArrayList<>();
    private List<Map<String,Object>> catalog=List.of();
    private final Map<String,Map<String,Object>> readyById=new HashMap<>();
    private FieldFilter appliedFilter;
    private List<Map<String,Object>> lastReady;
    private long previousAudio;
    private float mixScale=1;
    record Speaker(String id,String question,String note){
        static Speaker from(Map<String,Object> row){return new Speaker(s(row,"id"),s(row,"question"),s(row,"note"));}
    }
    record VisibleVoice(Spot spot,boolean active,String question,Speaker speaker,double energy){}
    static final class Voice {
        Spot spot; boolean active,manual; String question="",id="",session="";
        Map<String,Object> assigned;
        float[] envelope=new float[0];
        int source,buffer,samples; long delay,started,retryAt; double audible,near;
    }
    SoundField(Engine e,FieldAudio audio,GlobalJoystick input,String fieldId,long seed,Consumer<Speaker> discover){
        engine=e;this.audio=audio;this.fieldId=fieldId;worldSeed=seed;
        getChildren().add(canvas);setFocusTraversable(true);setAppearance(palette,true,.75);
        setOnKeyPressed(ev->{if(isMovement(ev.getCode())){keys.add(ev.getCode());updateKeys();ev.consume();}});
        setOnKeyReleased(ev->{if(isMovement(ev.getCode())){keys.remove(ev.getCode());updateKeys();ev.consume();}});
        setOnMousePressed(ev->{requestFocus();if(ev.getButton()!=javafx.scene.input.MouseButton.PRIMARY)return;
            Spot hit=FieldGeometry.hit(position,canvas.getWidth(),canvas.getHeight(),ev.getX(),ev.getY(),worldSeed);
            if(hit==null)return;
            if(ev.isShiftDown()){
                if(pending&&!playing)return;clicked.set(hit);startListening();return;
            }
            Speaker speaker=speakerAt(hit);
            if(speaker!=null)discover.accept(speaker);
            else{status="No matching speaker available yet";audio.requestCatalog();}
        });
        focusedProperty().addListener((o,a,b)->{if(!b){keys.clear();updateKeys();}});
        sceneProperty().addListener((o,a,b)->{if(b==null){keys.clear();updateKeys();}});
        timer=new AnimationTimer(){public void handle(long now){if(viewVisible&&getScene()!=null&&isVisible()&&now-lastFrame>=41_000_000L){lastFrame=now;draw();}}};timer.start();
        unsubscribe=input.subscribe(this::move);audio.requestCatalog();
    }
    Speaker speakerAt(Spot spot){
        for(var voice:audibleVoices)if(voice.spot().cell().equals(spot.cell())&&voice.speaker()!=null)return voice.speaker();
        var matching=audio.readyCatalog().stream().filter(filter::matches).toList();
        return matching.isEmpty()?null:Speaker.from(matching.get(questionIndex(spot.cell(),worldSeed,matching.size())));
    }
    void setJoystick(boolean enabled){joystick=enabled;stick=new Vector(0,0);inputStatus="";}
    void setProximity(boolean enabled){proximity=enabled;}
    void setSpeed(double value){speed=clampSpeed(value);}
    void setAmbient(boolean enabled){ambient=enabled;}
    void setVolume(double value){volume=Double.isFinite(value)?Math.max(0,Math.min(1,value)):1;}
    void setFilter(FieldFilter value){filter=Objects.requireNonNull(value);}
    void setFieldName(String name){fieldName=name;}
    String sessionNote(){var current=session;return current==null?"":current.path;}
    void setPosition(Position value){if(Double.isFinite(value.x())&&Double.isFinite(value.y())&&Math.abs(value.x())<1e12&&Math.abs(value.y())<1e12)position=value;}
    Position position(){return position;}
    FieldFilter filter(){return filter;}
    double volume(){return volume;}
    boolean playing(){return playing;}
    boolean stopping(){return pending&&!playing;}
    boolean closed(){return closed;}
    String status(){return status;}
    void setViewVisible(boolean visible){if(viewVisible==visible)return;viewVisible=visible;lastOcean=0;ocean.clear();if(visible)draw();}
    void setAppearance(Appearance.Ocean next,boolean animated,double intensity){
        palette=Objects.requireNonNull(next);animateOcean=animated;oceanIntensity=Math.max(0,Math.min(1,intensity));
        deep=Color.web(next.background());quiet=Color.web(next.speaker());bright=Color.web(next.high());listener=Color.web(next.player());ink=Color.web(next.text());
        oceanImage=null;ocean.clear();lastOcean=0;if(viewVisible)draw();
    }
    String nowHearing(){
        return audibleVoices.stream().filter(v->v.active()&&v.energy()>.015).sorted(Comparator.comparingDouble(VisibleVoice::energy).reversed()).limit(3).map(VisibleVoice::question).distinct().collect(java.util.stream.Collectors.joining("  ·  "));
    }
    String nearbyQuestions(){
        Position p=position;
        return audibleVoices.stream().filter(v->v.speaker()!=null&&distance(v.spot(),p)<=PROXIMITY_RADIUS)
                .sorted(Comparator.comparingDouble(v->distance(v.spot(),p))).map(v->v.speaker().question()).distinct().limit(2)
                .collect(java.util.stream.Collectors.joining("  ·  "));
    }
    double renderMillis(){return lastFrameMs;}
    private void updateKeys(){double dx=(keys.contains(KeyCode.D)?1:0)-(keys.contains(KeyCode.A)?1:0),dy=(keys.contains(KeyCode.S)?1:0)-(keys.contains(KeyCode.W)?1:0);double m=Math.hypot(dx,dy);keyboard=m==0?new Vector(0,0):new Vector(dx/m,dy/m);}
    private void move(GlobalJoystick.Sample sample){
        if(closed)return;
        Vector direction=keyboard;
        if(joystick){
            if(!playing){stick=new Vector(0,0);return;}
            stick=sample.direction();inputStatus=sample.status();
            if(direction.x()==0&&direction.y()==0)direction=stick;
        }
        position=advance(position,direction,speed,sample.dt());
    }
    private boolean isMovement(KeyCode k){return k==KeyCode.W||k==KeyCode.A||k==KeyCode.S||k==KeyCode.D;}
    @Override protected void layoutChildren(){canvas.setWidth(getWidth());canvas.setHeight(getHeight());if(viewVisible)draw();}
    @Override protected double computePrefWidth(double h){return 800;}
    @Override protected double computePrefHeight(double w){return 500;}
    synchronized void toggle(){if(playing)stopListening();else startListening();}
    synchronized void startListening(){
        if(closed||playing||pending)return;
        sessionId=UUID.randomUUID().toString();session=audio.records.begin(fieldId,sessionId,fieldName);
        playing=true;pending=true;long run=++epoch;
        status="Starting audio…";requestFocus();audio.start(this,run);
    }
    synchronized void stopListening(){
        if(!playing&&!pending)return;
        playing=false;clicked.set(null);stick=new Vector(0,0);status="Stopping…";audio.stop(this,epoch);
    }
    boolean wantsAudio(long run){return playing&&!closed&&epoch==run;}
    void audioStarted(long run){
        previousAudio=System.nanoTime();appliedFilter=null;lastReady=null;mixScale=1;
        if(wantsAudio(run))status="Listening · infinite field";
    }
    synchronized void audioStopped(long run,String message){
        if(epoch!=run)return;
        playing=false;pending=false;clicked.set(null);audibleVoices=List.of();status=message;
    }
    void audioFailure(long run,Throwable error){
        audioStopped(run,"OpenAL: "+Objects.toString(error.getMessage(),error.getClass().getSimpleName()));
        if(error instanceof Exception ex)engine.diagnostics.exception("OpenAL field",ex);
        else engine.diagnostics.exception("OpenAL field",new IOException(error));
    }
    private void checkAL(){int err=alGetError();if(err!=AL_NO_ERROR)throw new IllegalStateException("OpenAL error 0x"+Integer.toHexString(err));}
    private Voice allocate(){
        Voice v=new Voice();
        try{
            v.source=alGenSources();checkAL();v.buffer=alGenBuffers();checkAL();
            alSourcef(v.source,AL_REFERENCE_DISTANCE,1f);alSourcef(v.source,AL_MAX_DISTANCE,100f);
            alSourcef(v.source,AL_ROLLOFF_FACTOR,1f);alSourcef(v.source,AL_GAIN,0f);checkAL();return v;
        }catch(RuntimeException ex){if(v.source!=0)alDeleteSources(v.source);if(v.buffer!=0)alDeleteBuffers(v.buffer);throw ex;}
    }
    private void start(Voice v,Map<String,Object> c)throws Exception{
        float[] pcm=Pcm.samples(engine.wav(s(c,"question")));if(pcm.length==0)throw new IOException("Empty WAV");
        ShortBuffer data=MemoryUtil.memAllocShort(pcm.length);
        try{for(float f:pcm)data.put((short)(Math.max(-1,Math.min(1,f))*32767));data.flip();alBufferData(v.buffer,AL_FORMAT_MONO16,data,RATE);checkAL();}finally{MemoryUtil.memFree(data);}
        alSourcef(v.source,AL_GAIN,0f);alSourcei(v.source,AL_BUFFER,v.buffer);alSourcePlay(v.source);checkAL();
        v.envelope=OceanMotion.envelope(pcm,RATE);
        v.samples=pcm.length;v.question=s(c,"question");v.id=s(c,"id");v.session=sessionId;v.audible=v.near=0;v.started=System.nanoTime();v.active=true;
        engine.diagnostics.write("audio_start","field",fieldId,"session",v.session,"question_id",v.id,"sample_count",v.samples,"sample_rate",RATE,"duration_ms",Math.round(v.samples*1000.0/RATE));
    }
    private void finish(Voice v,long now,String reason){
        if(v.source!=0){alSourceStop(v.source);alSourcei(v.source,AL_BUFFER,0);alSourcef(v.source,AL_GAIN,0f);}
        if(v.active){
            engine.diagnostics.write("audio_end","field",fieldId,"session",v.session,"question_id",v.id,"duration_ms",Math.round(v.samples*1000.0/RATE),"elapsed_ms",Math.round((now-v.started)/1_000_000.0),"field_stopped",!playing,"reason",reason);
            audio.record(engine,v.id,v.audible,v.near,fieldId,v.session);
        }
        v.active=false;v.manual=false;v.question="";v.envelope=new float[0];v.delay=now+(long)((1+rng.nextDouble()*8)*1e9);
    }
    private void release(Voice voice,long now){
        try{finish(voice,now,"field_stopped");}
        finally{if(voice.source!=0)alDeleteSources(voice.source);if(voice.buffer!=0)alDeleteBuffers(voice.buffer);}
    }
    int voiceCount(){return voices.size();}
    void shrinkVoices(int target,long now){
        while(voices.size()>target){
            Position p=position;
            Voice victim=voices.stream().filter(voice->!voice.active).max(Comparator.comparingDouble(voice->voice.spot==null?Double.MAX_VALUE:distance(voice.spot,p))).orElse(null);
            if(victim==null)break;
            voices.remove(victim);release(victim,now);
        }
    }
    void releaseVoices(long now){
        for(Voice voice:voices)try{release(voice,now);}catch(RuntimeException ignored){}
        voices.clear();catalog=List.of();readyById.clear();audibleVoices=List.of();
    }
    void audioTick(int target,long now,List<Map<String,Object>> ready){
        if(!playing||closed)return;
        while(voices.size()<target)voices.add(allocate());
        double dt=Math.min(.1,Math.max(0,(now-previousAudio)/1e9));previousAudio=now;Position p=position;
        FieldFilter selectedFilter=filter;
        if(ready!=lastReady||!selectedFilter.equals(appliedFilter)){
            catalog=ready.stream().filter(selectedFilter::matches).toList();
            readyById.clear();for(var c:catalog)readyById.put(s(c,"id"),c);
            appliedFilter=selectedFilter;lastReady=ready;
            status=catalog.isEmpty()?"No matching speech ready":"Listening · "+catalog.size()+" matching questions";
        }
        // Geometry defines encounters, not WAV playback or native voice availability.
        // Respect the current field filter and the actual assignment of an existing speaker.
        if(!catalog.isEmpty()&&playing){
            var current=session;
            for(Spot spot:nearby(p,PROXIMITY_RADIUS,worldSeed)){
                Map<String,Object> assigned=null;
                for(Voice voice:voices)if(voice.spot!=null&&voice.spot.cell().equals(spot.cell())&&voice.assigned!=null){
                    assigned=readyById.get(s(voice.assigned,"id"));break;
                }
                if(assigned==null)assigned=catalog.get(questionIndex(spot.cell(),worldSeed,catalog.size()));
                String targetNote=s(assigned,"note");
                if(playing&&session==current)audio.records.encounter(current,targetNote);
            }
        }
        Set<Cell> occupied=new HashSet<>();
        for(Voice v:voices)if(v.spot!=null){double d=distance(v.spot,p);if(!v.manual&&(d>KEEP_RADIUS||(!v.active&&d>HEAR_RADIUS))){finish(v,now,"left_range");v.spot=null;v.assigned=null;}else occupied.add(v.spot.cell());}
        Spot requested=clicked.getAndSet(null);Voice selected=null;
        if(requested!=null){
            for(Voice v:voices)if(v.spot!=null&&v.spot.cell().equals(requested.cell())){selected=v;break;}
            if(selected==null){selected=voices.stream().filter(v->v.spot==null).findFirst().orElse(null);if(selected==null)selected=voices.stream().filter(v->!v.active).max(Comparator.comparingDouble(v->distance(v.spot,p))).orElse(null);
                if(selected!=null){if(selected.spot!=null)occupied.remove(selected.spot.cell());selected.spot=requested;selected.assigned=null;selected.retryAt=0;occupied.add(requested.cell());}}
            if(selected==null)status="All speakers are busy; click again shortly";
            else if(catalog.isEmpty()){status="No matching speech is ready yet";selected=null;}
            else selected.manual=true;
        }
        Iterator<Voice> free=voices.stream().filter(v->v.spot==null).iterator();
        for(Spot spot:nearby(p,HEAR_RADIUS,worldSeed)){if(occupied.contains(spot.cell()))continue;if(!free.hasNext())break;Voice v=free.next();v.spot=spot;v.assigned=null;v.retryAt=0;v.delay=now+(long)(rng.nextDouble()*3e9);}
        var display=new ArrayList<VisibleVoice>();
        for(Voice v:voices)if(v.spot!=null){
            double d=distance(v.spot,p);alSource3f(v.source,AL_POSITION,(float)(v.spot.x()-p.x()),0,(float)(v.spot.y()-p.y()));alSourcef(v.source,AL_ROLLOFF_FACTOR,v.manual?0f:1f);
            if(v.active&&!readyById.containsKey(v.id)){finish(v,now,"question_unavailable");v.assigned=null;}
            if(v.active){if(alGetSourcei(v.source,AL_SOURCE_STATE)==AL_PLAYING){if(.65*volume*mixScale*(v.manual?1:Pcm.gain(d))>=.05)v.audible+=dt;if(d<=PROXIMITY_RADIUS)v.near+=dt;}else finish(v,now,"completed");}
            if(!v.active&&voices.size()<=target&&!catalog.isEmpty()){
                if(v.assigned!=null)v.assigned=readyById.get(s(v.assigned,"id"));
                if(v.assigned==null)v.assigned=catalog.get(questionIndex(v.spot.cell(),worldSeed,catalog.size()));
                boolean manual=v==selected;
                if(shouldPlay(proximity,ambient,false,manual,d,now,v.delay,manual?0:v.retryAt)){
                    try{start(v,v.assigned);v.manual=manual;alSourcef(v.source,AL_ROLLOFF_FACTOR,manual?0f:1f);}
                    catch(Exception ex){finish(v,now,"error");v.retryAt=now+5_000_000_000L;status="WAV: "+ex.getMessage();engine.diagnostics.exception("field playback",ex);}
                }
            }
            Speaker speaker=null;
            if(v.active&&readyById.containsKey(v.id))speaker=Speaker.from(readyById.get(v.id));
            else if(v.assigned!=null&&readyById.containsKey(s(v.assigned,"id")))speaker=Speaker.from(readyById.get(s(v.assigned,"id")));
            else if(!catalog.isEmpty())speaker=Speaker.from(catalog.get(questionIndex(v.spot.cell(),worldSeed,catalog.size())));
            double energy=v.active?OceanMotion.sample(v.envelope,Math.max(0,(now-v.started)/1e9))*.65*volume*mixScale*(v.manual?1:Pcm.gain(d)):0;
            display.add(new VisibleVoice(v.spot,v.active,v.question,speaker,energy));
        }
        if(voices.isEmpty()&&!catalog.isEmpty())status="Waiting for available audio voices";
        audibleVoices=List.copyOf(display);
    }
    double estimatedPeak(){
        Position p=position;double peak=0;
        for(Voice voice:voices)if(voice.active&&voice.spot!=null)peak+=.65*volume*(voice.manual?1:Pcm.gain(distance(voice.spot,p)));
        return peak;
    }
    void applyMix(float scale){
        mixScale=scale;
        for(Voice voice:voices)if(voice.active)alSourcef(voice.source,AL_GAIN,(float)(.65*volume*scale));
    }
    private void draw(){
        double w=canvas.getWidth(),h=canvas.getHeight();if(w<40||h<40)return;
        long now=System.nanoTime();Position p=position;GraphicsContext g=canvas.getGraphicsContext2D();
        double scale=Math.min(w,h)/36,cx=w/2,cy=h/2;
        g.setFill(deep);g.fillRect(0,0,w,h);
        List<VisibleVoice> voices=audibleVoices;
        if(animateOcean&&oceanIntensity>0){
            int ow=Math.max(16,Math.min(OceanMotion.MAX_WIDTH,(int)Math.round(64*w/Math.max(w,h))));
            int oh=Math.max(16,Math.min(OceanMotion.MAX_HEIGHT,(int)Math.round(64*h/Math.max(w,h))));
            var signals=new ArrayList<OceanMotion.Signal>();
            for(var v:voices)if(v.active()){
                Spot spot=v.spot();signals.add(new OceanMotion.Signal(spot.cell().toString(),spot.x(),spot.y(),Math.min(1,v.energy()*3)));
            }
            if(oceanImage==null||(int)oceanImage.getWidth()!=ow||(int)oceanImage.getHeight()!=oh)oceanImage=new WritableImage(ow,oh);
            double dt=lastOcean==0?1/24.:Math.min(.25,(now-lastOcean)/1e9);lastOcean=now;
            int[] pixels=ocean.render(ow,oh,p.x(),p.y(),w/scale,h/scale,dt,oceanIntensity,palette,signals);
            oceanImage.getPixelWriter().setPixels(0,0,ow,oh,PixelFormat.getIntArgbPreInstance(),pixels,0,ow);
            g.setImageSmoothing(true);g.drawImage(oceanImage,0,0,w,h);
        }
        var active=new HashMap<Cell,VisibleVoice>();for(var v:voices)active.put(v.spot().cell(),v);
        double radius=Math.min(180,Math.hypot(w,h)/2/scale+SPACING);
        for(Spot s:nearby(p,radius,worldSeed)){
            double px=cx+(s.x()-p.x())*scale,py=cy+(s.y()-p.y())*scale;
            if(px<-40||px>w+40||py<-40||py>h+40)continue;
            var v=active.get(s.cell());boolean speaking=v!=null&&v.active();
            if(proximity){
                g.setStroke(new Color(bright.getRed(),bright.getGreen(),bright.getBlue(),distance(s,p)<=PROXIMITY_RADIUS?.55:.16));
                double pr=scale*PROXIMITY_RADIUS;g.strokeOval(px-pr,py-pr,2*pr,2*pr);
            }
            if(speaking){g.setStroke(new Color(bright.getRed(),bright.getGreen(),bright.getBlue(),.5));g.strokeOval(px-10,py-10,20,20);}
            g.setFill(speaking?bright:quiet);g.fillOval(px-5,py-5,10,10);
            if(speaking&&distance(s,p)<5){
                g.setFill(ink);String q=v.question();g.fillText(q.length()>65?q.substring(0,62)+"…":q,px+12,py-12,Math.max(60,w-px-20));
            }
        }
        g.setFill(listener);g.fillOval(cx-7,cy-7,14,14);
        g.setStroke(listener);g.strokeOval(cx-12,cy-12,24,24);
        if(joystick&&playing){Vector v=stick;g.setLineWidth(2);g.strokeLine(cx,cy,cx+v.x()*32,cy+v.y()*32);g.setLineWidth(1);}
        g.setFill(ink);g.fillText(String.format(Locale.ROOT,"%.0f, %.0f",p.x(),p.y())+(joystick?"  ·  Joystick "+(playing?"active":"paused"):"")+(inputStatus.isBlank()?"":"  ·  "+inputStatus),12,h-14,Math.max(1,w-24));
        lastFrameMs=(System.nanoTime()-now)/1e6;
    }
    @Override public synchronized void close(){
        if(closed)return;closed=true;stopListening();unsubscribe.run();timer.stop();
    }
}
