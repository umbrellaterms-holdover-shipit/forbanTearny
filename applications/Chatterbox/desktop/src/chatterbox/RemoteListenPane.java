package chatterbox;

import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import javafx.animation.*;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import static chatterbox.Json.*;
import static chatterbox.FieldGeometry.*;
import chatterbox.FieldGeometry.Vector;
import chatterbox.FieldGeometry.Cell;

/** Independent local field; the remote runtime only supplies catalog and WAV resources. */
final class RemoteListenPane extends BorderPane {
    private final RemoteListeningAudio audio;private final Path state;private final long seed;private final Consumer<Map<String,Object>> discover;
    private final Canvas canvas=new Canvas();private final AnimationTimer timer;private final Runnable unsubscribe;
    private final TextField name=new TextField("Listen"),query=new TextField(),folder=new TextField(),ids=new TextField();
    private final ComboBox<String> scope=new ComboBox<>();
    private final CheckBox joystick=new CheckBox("Joystick"),ambient=new CheckBox("Ambient"),proximity=new CheckBox("Proximity");
    private final Slider speed=new Slider(0,MAX_SPEED,SPEED),volume=new Slider(0,1,1);
    private final Label status=new Label(),hearing=new Label();private final Button play=new Button("Play");
    private final EnumSet<KeyCode> keys=EnumSet.noneOf(KeyCode.class);
    private volatile GlobalJoystick.Sample sample;private Position position=new Position(0,0);
    private final Map<Cell,Active> voices=new HashMap<>();private final LinkedHashMap<Cell,Long> cooldown=new LinkedHashMap<>();
    private record Active(Spot spot,RemoteListeningAudio.Voice voice){}
    private RemoteListeningData.Catalog lastCatalog;private FieldFilter lastFilter;private List<Map<String,Object>> matching=List.of();
    private boolean playing,disposed,visible;private long lastFrame,lastSave;private final Random rng=new Random();
    RemoteListenPane(RemoteListeningAudio audio,GlobalJoystick input,String id,Path state,Consumer<Map<String,Object>> discover,Consumer<String> renamed){
        this.audio=audio;this.state=state;this.discover=discover;seed=UUID.fromString(id).getLeastSignificantBits();
        Map<String,Object> config=obj();try{if(Files.isRegularFile(state))config=read(state);}catch(Exception ignored){}
        name.setText(s(config,"name","Listen"));joystick.setSelected(!Boolean.FALSE.equals(config.get("joystick")));ambient.setSelected(!Boolean.FALSE.equals(config.get("ambient")));proximity.setSelected(b(config,"proximity"));
        speed.setValue(number(config,"speed",SPEED));volume.setValue(number(config,"volume",1));
        double x=number(config,"x",0),y=number(config,"y",0);if(Math.abs(x)<1e12&&Math.abs(y)<1e12)position=new Position(x,y);
        var filter=FieldFilter.read(config.get("filter"));scope.getItems().setAll(FieldFilter.ALL,FieldFilter.LINKED,FieldFilter.IMPORTED);scope.setValue(filter.scope());query.setText(filter.query());folder.setText(filter.folder());ids.setText(String.join(",",filter.ids()));
        name.setPrefColumnCount(9);query.setPromptText("Search questions");folder.setPromptText("Source folder");ids.setPromptText("Question IDs, comma-separated");ids.setPrefColumnCount(15);
        speed.setPrefWidth(100);volume.setPrefWidth(100);status.setWrapText(true);hearing.setWrapText(true);
        var refresh=new Button("Refresh catalog");refresh.setDisable(audio.cacheOnly());refresh.setOnAction(e->audio.refresh());
        play.setOnAction(e->{if(playing)stop();else if(audio.admitField()){playing=true;play.setText("Stop");canvas.requestFocus();}});
        getProperties().put("workspace.title",name.getText());name.textProperty().addListener((o,a,b)->{String title=b.isBlank()?"Listen":b;getProperties().put("workspace.title",title);renamed.accept(title);});
        setTop(new VBox(5,new FlowPane(6,5,play,refresh,name,joystick,ambient,proximity,new Label("Speed"),speed,new Label("Volume"),volume),
            new FlowPane(6,5,scope,query,folder,ids),status,hearing,new Label("WASD or global mouse joystick · click to discover · "+(audio.cacheOnly()?"Shift-click to play cached voice":"Shift-click to prepare/play one voice"))));
        var holder=new StackPane(canvas);canvas.widthProperty().bind(holder.widthProperty());canvas.heightProperty().bind(holder.heightProperty());setCenter(holder);canvas.setFocusTraversable(true);
        canvas.setOnKeyPressed(e->{if(movement(e.getCode())){keys.add(e.getCode());e.consume();}});canvas.setOnKeyReleased(e->{keys.remove(e.getCode());});
        canvas.focusedProperty().addListener((o,a,b)->{if(!b)keys.clear();});
        canvas.setOnMousePressed(e->{canvas.requestFocus();if(e.getButton()!=javafx.scene.input.MouseButton.PRIMARY)return;
            Spot spot=hit(position,canvas.getWidth(),canvas.getHeight(),e.getX(),e.getY(),seed);if(spot==null)return;
            var row=assigned(spot);if(row==null)return;
            if(e.isShiftDown()){if(!audio.admitField())return;if(!playing){playing=true;play.setText("Stop");}start(spot,row,System.nanoTime(),!audio.cacheOnly());}
            else discover.accept(row);
        });
        unsubscribe=input.subscribe(value->sample=value);
        timer=new AnimationTimer(){public void handle(long now){if(disposed||now-lastFrame<40_000_000L)return;double dt=lastFrame==0?0:Math.min(.1,(now-lastFrame)/1e9);lastFrame=now;tick(now,dt);}};
        timer.start();
    }
    private static double number(Map<String,Object> row,String key,double fallback){return row.get(key) instanceof Number n&&Double.isFinite(n.doubleValue())?n.doubleValue():fallback;}
    private static boolean movement(KeyCode key){return Set.of(KeyCode.W,KeyCode.A,KeyCode.S,KeyCode.D,KeyCode.UP,KeyCode.DOWN,KeyCode.LEFT,KeyCode.RIGHT).contains(key);}
    private FieldFilter filter(){var selected=new HashSet<String>();for(String id:ids.getText().split(","))if(!id.isBlank())selected.add(id.strip());return new FieldFilter(scope.getValue(),query.getText(),folder.getText(),selected);}
    private Map<String,Object> assigned(Spot spot){
        var current=voices.get(spot.cell());if(current!=null)return current.voice().row;
        return matching.isEmpty()?null:matching.get(questionIndex(spot.cell(),seed,matching.size()));
    }
    private void start(Spot spot,Map<String,Object> row,long now){start(spot,row,now,false);}
    private void start(Spot spot,Map<String,Object> row,long now,boolean explicitDownload){
        if(voices.size()>=2||voices.containsKey(spot.cell())||voices.values().stream().anyMatch(v->s(v.voice().row,"id").equals(s(row,"id"))))return;
        var voice=audio.play(row,RemoteListeningData.gain(distance(spot,position),volume.getValue()),RemoteListeningData.pan(spot.x()-position.x()),explicitDownload);
        if(voice!=null){voices.put(spot.cell(),new Active(spot,voice));cooldown.put(spot.cell(),now+12_000_000_000L+rng.nextLong(18_000_000_000L));while(cooldown.size()>256)cooldown.remove(cooldown.keySet().iterator().next());}
    }
    void visible(boolean value){visible=value;}
    private void tick(long now,double dt){
        var snapshot=audio.catalog();var filter=filter();
        if(snapshot!=lastCatalog||!filter.equals(lastFilter)){
            matching=RemoteListeningData.matching(snapshot,filter);lastCatalog=snapshot;lastFilter=filter;
            var valid=new HashMap<String,String>();for(var row:matching)valid.put(s(row,"id"),s(map(row.get("speech")),"cache_key"));
            for(var voice:voices.values())if(!Objects.equals(valid.get(s(voice.voice().row,"id")),s(map(voice.voice().row.get("speech")),"cache_key")))voice.voice().stop();
        }
        if(playing&&!audio.admitField())stop();
        if(playing){
            double x=(keys.contains(KeyCode.D)||keys.contains(KeyCode.RIGHT)?1:0)-(keys.contains(KeyCode.A)||keys.contains(KeyCode.LEFT)?1:0);
            double y=(keys.contains(KeyCode.S)||keys.contains(KeyCode.DOWN)?1:0)-(keys.contains(KeyCode.W)||keys.contains(KeyCode.UP)?1:0);
            double len=Math.hypot(x,y);var input=sample;
            var direction=len>0?new Vector(x/len,y/len):joystick.isSelected()&&input!=null?input.direction():new Vector(0,0);
            var next=advance(position,direction,speed.getValue(),dt);if(Math.abs(next.x())<1e12&&Math.abs(next.y())<1e12)position=next;
        }
        String error="";
        for(var it=voices.entrySet().iterator();it.hasNext();){
            var v=it.next().getValue();if(v.voice().finished){if(!v.voice().failure.isBlank())error=v.voice().failure;it.remove();continue;}
            double d=distance(v.spot(),position);if(!playing||d>KEEP_RADIUS)v.voice().stop();
            v.voice().update(RemoteListeningData.gain(d,volume.getValue()),RemoteListeningData.pan(v.spot().x()-position.x()));
        }
        if(playing&&!matching.isEmpty()&&voices.size()<2){
            for(var spot:nearby(position,HEAR_RADIUS,seed)){
                double d=distance(spot,position);
                long due=cooldown.computeIfAbsent(spot.cell(),c->proximity.isSelected()&&d<=PROXIMITY_RADIUS?now:now+2_000_000_000L+rng.nextLong(12_000_000_000L));
                if(now>=due&&shouldPlay(proximity.isSelected(),ambient.isSelected(),voices.containsKey(spot.cell()),false,d,now,due,0)){
                    start(spot,assigned(spot),now);if(voices.size()>=2)break;
                }
            }
            while(cooldown.size()>256)cooldown.remove(cooldown.keySet().iterator().next());
        }
        status.setText(audio.status()+" · "+matching.size()+" matching cached voices"+(error.isBlank()?"":" · "+error));
        hearing.setText(voices.values().stream().filter(v->!v.voice().finished).map(v->s(v.voice().row,"question")).reduce((a,b)->a+" | "+b).orElse(playing?"Listening…":"Stopped"));
        if(visible)draw();if(now-lastSave>15_000_000_000L){lastSave=now;save();}
    }
    private void draw(){
        double w=canvas.getWidth(),h=canvas.getHeight(),scale=Math.min(w,h)/36;if(scale<=0)return;
        var g=canvas.getGraphicsContext2D();g.setFill(Color.web("#12232f"));g.fillRect(0,0,w,h);
        for(var spot:nearby(position,HEAR_RADIUS,seed)){
            double x=w/2+(spot.x()-position.x())*scale,y=h/2+(spot.y()-position.y())*scale;boolean active=voices.containsKey(spot.cell());
            if(proximity.isSelected()){g.setStroke(Color.web("#34576b"));double r=PROXIMITY_RADIUS*scale;g.strokeOval(x-r,y-r,2*r,2*r);}
            g.setFill(active?Color.web("#ffd78b"):Color.web("#6dabbc"));g.fillOval(x-5,y-5,10,10);
        }
        g.setFill(Color.web("#f0f6f7"));g.fillOval(w/2-4,h/2-4,8,8);
    }
    private void stop(){playing=false;play.setText("Play");keys.clear();for(var v:voices.values())v.voice().stop();}
    private void save(){try{write(state,obj("name",name.getText(),"x",position.x(),"y",position.y(),"joystick",joystick.isSelected(),"ambient",ambient.isSelected(),"proximity",proximity.isSelected(),"speed",speed.getValue(),"volume",volume.getValue(),"filter",filter().json()));}catch(Exception ignored){}}
    void dispose(){if(disposed)return;disposed=true;stop();timer.stop();unsubscribe.run();save();}
}
