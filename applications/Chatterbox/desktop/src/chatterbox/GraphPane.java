package chatterbox;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.input.MouseButton;
import javafx.scene.input.KeyCode;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.io.IOException;

/** Batched Canvas rendering and persistent document arrangement. */
final class GraphPane extends BorderPane {
    final Vault vault; final Engine engine; final Consumer<String> open; final Canvas canvas=new Canvas();
    final Label status=new Label("Graph not loaded"); final Button focus=new Button("Neighbors"),all=new Button("All notes"),fit=new Button("Fit"),reload=new Button("Refresh"),reset=new Button("Reset");
    DocumentGraph.Data data; DocumentGraph.Layout full,layout; final Set<String> selected=new LinkedHashSet<>(); 
    boolean focused,closed,loading,dragged,dirty=true,space,additive; long generation;
    enum Gesture {NONE,PAN,NODES,BOX}
    Gesture gesture=Gesture.NONE; String pressed="";Set<String> initialSelection=Set.of();
    double zoom=1,ox=0,oy=0,pressX,pressY,prevX,prevY,dragX,dragY; final Map<String,List<CloudWord>> clouds=new HashMap<>();final Map<String,DocumentGraph.Box> boxes=new HashMap<>();final Map<String,String> lengths=new HashMap<>();
    final Map<Double,Font> fontCache=new HashMap<>();
    private Color BG,BODY,ACTIVE,BORDER,SELECT,LINE,DIM,RELATED,TEXT,META,WORD,KEYWORD,BOX_FILL;
    void setTheme(Appearance.Theme t){
        BG=Color.web(t.background());BODY=Color.web(t.surface());ACTIVE=Color.web(t.raised());BORDER=Color.web(t.border());
        SELECT=Color.web(t.accent());LINE=Color.web(t.border(),.6);DIM=Color.web(t.border(),.18);RELATED=Color.web(t.accent(),.9);
        TEXT=Color.web(t.text());META=Color.web(t.muted());WORD=META;KEYWORD=SELECT;BOX_FILL=Color.web(t.accent(),.12);requestDraw();
    }
    static final Font TITLE=Font.font("Segoe UI",FontWeight.BOLD,13),SMALL=Font.font("Segoe UI",10);
    final SpatialAnts ants;
    final ExecutorService commands=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"graph-client");t.setDaemon(true);return t;});
    SpatialAnts.Snapshot snapshot;
    final Button antsPlay=new Button("Play ants"),antQuestion=new Button("Remodel now"),antUndo=new Button("Undo last link edit");
    final CheckBox antAuto=new CheckBox("Automatically remodel (API calls)");
    final Slider antSpeed=slider(100,4000,900),antInterval=slider(5,120,45);
    final TextField antCount=new TextField("11");final Button applyAntCount=new Button("Apply");
    final Label antStatus=new Label("11 ants · paused"),antDecision=new Label("No remodeling decisions yet");
    boolean antsRunning,playing,observing,updatingControls;long lastPoll;
    long dragGeneration;
    UnattendedBudget.Policy automaticPolicy;

    static final Map<String,Color> ANT_STATES=Map.ofEntries(
        Map.entry("reading",Color.web("#86baff")),Map.entry("walk",Color.web("#7cdbcb")),Map.entry("backlink",Color.web("#7cdbcb")),
        Map.entry("nearby",Color.web("#a3c0a1")),Map.entry("forage",Color.web("#a3c0a1")),Map.entry("crossing",Color.web("#bd9af4")),
        Map.entry("evaluating",Color.web("#f7df91")),Map.entry("carry",Color.web("#83d36e")),Map.entry("weave",Color.web("#42dcf5")),
        Map.entry("cut",Color.web("#ef756e")),Map.entry("nest",Color.web("#f4c351")),Map.entry("extract",Color.web("#ff9956")),
        Map.entry("none",Color.web("#859297")),Map.entry("error",Color.web("#ec85bb")));
    static Color antColor(String action){return ANT_STATES.getOrDefault(action,ANT_STATES.get("none"));}
    static FlowPane antLegend(){FlowPane legend=new FlowPane(12,4);String[][] labels={{"reading","Read"},{"walk","Thread"},{"forage","Forage"},{"crossing","Crossing"},{"evaluating","Evaluate"},{"carry","Carry"},{"weave","Weave"},{"cut","Cut"},{"nest","Nest"},{"extract","Extract"},{"none","No action / paused"},{"error","Error"}};for(var entry:labels){var triangle=new javafx.scene.shape.Polygon(0.0,11.0,6.0,0.0,12.0,11.0);triangle.setFill(antColor(entry[0]));Label label=new Label(entry[1],triangle);label.setGraphicTextGap(5);legend.getChildren().add(label);}legend.setStyle("-fx-padding: 0 8 6 8;");return legend;}
    final Button play=new Button("Play forces"); final CheckBox wrap=new CheckBox("Wrap isolated notes");
    final Slider repulsion=slider(0,4,1),hubs=slider(0,12,1),springs=slider(0,4,1),spacing=slider(250,1400,500),damping=slider(.2,.98,.85),padding=slider(.25,8,2);
    String cacheSummary="Oxygen";
    final AnimationTimer frames=new AnimationTimer(){public void handle(long now){
        if(closed)return;
        boolean visible=canvas.getScene()!=null;
        if(visible&&!loading&&data!=null&&!observing&&now-lastPoll>=100_000_000L){lastPoll=now;poll();}
        if(visible&&dirty){dirty=false;draw();}
    }};
    record CloudWord(String text,double x,double y,Font font,boolean strong){}
    GraphPane(Engine engine,Consumer<String> open){this.engine=engine;this.vault=engine.v;this.open=open;ants=engine.spatialAnts;getStyleClass().add("document-graph");setTheme(Appearance.defaultTheme());
        HBox tools=new HBox(8,play,antsPlay,all,focus,fit,reset,reload,status);tools.getStyleClass().add("graph-toolbar");tools.setAlignment(javafx.geometry.Pos.CENTER_LEFT);status.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(status,Priority.ALWAYS);wrap.setSelected(true);play.setDisable(true);reset.setDisable(true);reset.setTooltip(new Tooltip("Pause forces and restore all notes to their original automatic positions. Force settings are preserved."));reset.setOnAction(ev->resetPositions());play.setOnAction(ev->{if(playing)submit(ants::pauseForces);else{var settings=forceSettings();var selection=Set.copyOf(selected);submit(()->ants.startForces(settings,selection));}});
        FlowPane parameters=new FlowPane(14,8,parameter("Repulsion",repulsion,2),parameter("Hub repulsion",hubs,2),parameter("Link attraction",springs,2),parameter("Link spacing",spacing,0),parameter("Damping",damping,2),parameter("Wrap padding",padding,2),SettingsPane.help(wrap,"Keep the graph layout within the configured wrapping boundary."));parameters.setStyle("-fx-padding: 8;");TitledPane options=new TitledPane("Force settings",parameters);options.setExpanded(false);options.setAnimated(false);antsPlay.setDisable(true);antQuestion.setDisable(true);antsPlay.setOnAction(ev->{if(antsRunning)submit(ants::pause);else{double speed=antSpeed.getValue();submit(()->ants.start(speed));}});
        antAuto.setSelected(false);antAuto.setTooltip(new Tooltip("Explicitly authorize automatic model remodeling against a shared monthly allowance."));
        antAuto.setOnAction(ev->configureAutomatic());
        antQuestion.setOnAction(ev->submit(()->ants.request(null)));
        antUndo.setOnAction(ev->submit(()->ants.undo()));antUndo.setDisable(true);
        antDecision.setWrapText(true);antCount.setPrefColumnCount(5);antCount.setTooltip(new Tooltip("Number of ants, 1 to 1,111."));
        antCount.setOnAction(ev->applyColonyCount());applyAntCount.setOnAction(ev->applyColonyCount());
        antSpeed.valueChangingProperty().addListener((o,a,b)->{if(!b&&!updatingControls){double speed=antSpeed.getValue();submit(()->ants.speed(speed));}});
        antSpeed.setOnMouseReleased(ev->{if(!updatingControls){double speed=antSpeed.getValue();submit(()->ants.speed(speed));}});
        antInterval.setOnMouseReleased(ev->{if(automaticPolicy!=null&&antAuto.isSelected())updateAutomaticInterval();});
        for(var slider:List.of(repulsion,hubs,springs,spacing,damping,padding))slider.setOnMouseReleased(ev->updateForces());
        wrap.setOnAction(ev->updateForces());
        FlowPane antControls=new FlowPane(14,8,new VBox(3,SettingsPane.help("Ant count","Number of local walkers, from 1 through 1,111."),new HBox(5,antCount,applyAntCount)),parameter("Ant speed",antSpeed,0),parameter("Decision interval (s)",antInterval,0),SettingsPane.help(antAuto,"Allow model-based remodeling decisions from actual ant samples. This may make paid requests and edit links."),antQuestion,antUndo,antStatus);antControls.setStyle("-fx-padding: 8;");TitledPane antOptions=new TitledPane("Ant colony",new VBox(4,antControls,antDecision,antLegend()));antOptions.setExpanded(false);antOptions.setAnimated(false);setTop(new VBox(tools,options,antOptions));
        StackPane surface=new StackPane(canvas);canvas.widthProperty().bind(surface.widthProperty());canvas.heightProperty().bind(surface.heightProperty());canvas.widthProperty().addListener(o->requestDraw());canvas.heightProperty().addListener(o->requestDraw());setCenter(surface);canvas.setFocusTraversable(true);frames.start();
        focus.setOnAction(ev->{if(data!=null&&selected.size()==1){focused=true;setLayout(DocumentGraph.subset(full,DocumentGraph.neighborhood(data,selected.iterator().next())));fit();summary();}});
        all.setOnAction(ev->{if(data!=null){focused=false;setLayout(full);fit();summary();}});fit.setOnAction(ev->fit());reload.setOnAction(ev->load(selected.size()==1?selected.iterator().next():"",true));focus.setDisable(true);
        canvas.setOnKeyPressed(ev->{if(ev.getCode()==KeyCode.SPACE){space=true;ev.consume();}else if(ev.getCode()==KeyCode.ESCAPE){selected.clear();summary();requestDraw();}else if(ev.getCode()==KeyCode.A&&ev.isShortcutDown()&&layout!=null){for(var b:layout.boxes())selected.add(b.doc().path());summary();requestDraw();ev.consume();}});
        canvas.setOnKeyReleased(ev->{if(ev.getCode()==KeyCode.SPACE){space=false;ev.consume();}});canvas.focusedProperty().addListener((o,a,b)->{if(!b)space=false;});
        canvas.setOnMousePressed(ev->{if(layout==null||loading||snapshot==null)return;dragGeneration=snapshot.generation();canvas.requestFocus();pressX=prevX=ev.getX();pressY=prevY=ev.getY();dragX=dragY=0;dragged=false;initialSelection=Set.copyOf(selected);additive=ev.isShiftDown();pressed="";
            if(ev.getButton()==MouseButton.MIDDLE||ev.getButton()==MouseButton.SECONDARY||space){gesture=Gesture.PAN;return;}if(ev.getButton()!=MouseButton.PRIMARY)return;
            var box=at(pressX,pressY);if(box==null){gesture=Gesture.BOX;if(!additive)selected.clear();}else{gesture=Gesture.NODES;pressed=box.doc().path();if(!selected.contains(pressed)){if(!additive)selected.clear();selected.add(pressed);}}summary();requestDraw();});
        canvas.setOnMouseDragged(ev->{if(gesture==Gesture.NONE)return;double x=ev.getX(),y=ev.getY();if(Math.hypot(x-pressX,y-pressY)>4)dragged=true;if(dragged){switch(gesture){case PAN->{ox+=x-prevX;oy+=y-prevY;}case NODES->{dragX=(x-pressX)/zoom;dragY=(y-pressY)/zoom;}case BOX->{selected.clear();if(additive)selected.addAll(initialSelection);selected.addAll(DocumentGraph.intersect(layout,(pressX-ox)/zoom,(pressY-oy)/zoom,(x-ox)/zoom,(y-oy)/zoom));}default->{}}if(gesture==Gesture.BOX)summary();requestDraw();}prevX=x;prevY=y;});
        canvas.setOnMouseReleased(ev->{if(gesture==Gesture.NODES){if(dragged){var moved=DocumentGraph.translate(layout,selected,dragX,dragY);long expected=dragGeneration;submit(()->ants.arrange(expected,moved));}else if(additive&&initialSelection.contains(pressed)){selected.remove(pressed);}else if(!additive){selected.clear();selected.add(pressed);}}gesture=Gesture.NONE;dragX=dragY=0;summary();requestDraw();});
        canvas.setOnMouseClicked(ev->{if(!dragged&&ev.getButton()==MouseButton.PRIMARY&&ev.getClickCount()==2&&!ev.isShiftDown()){var box=at(ev.getX(),ev.getY());if(box!=null)open.accept(box.doc().path());}});
        canvas.setOnScroll(ev->{if(gesture!=Gesture.NONE)return;double old=zoom;zoom=Math.max(.001,Math.min(3,zoom*Math.exp(ev.getDeltaY()*.0018)));ox=ev.getX()-(ev.getX()-ox)*zoom/old;oy=ev.getY()-(ev.getY()-oy)*zoom/old;requestDraw();ev.consume();});
    }
    @FunctionalInterface interface Command{void run()throws Exception;}
    void submit(Command action){
        if(closed)return;
        commands.submit(()->{
            try{action.run();var next=ants.snapshot();Platform.runLater(()->{if(!closed)install(next);});}
            catch(Exception ex){Platform.runLater(()->{if(!closed)antDecision.setText("Oxygen: "+Objects.toString(ex.getMessage(),"Graph command failed"));});}
        });
    }
    void poll(){
        if(observing||closed||loading)return;
        observing=true;commands.submit(()->{
            try{var next=ants.snapshot();Platform.runLater(()->{observing=false;if(!closed&&!loading)install(next);});}
            catch(Exception ex){Platform.runLater(()->{observing=false;if(!closed)status.setText("Oxygen: "+ex.getMessage());});}
        });
    }
    void configureAutomatic(){
        if(updatingControls)return;
        if(!antAuto.isSelected()){automaticPolicy=null;submit(ants::disableAutomatic);return;}
        TextInputDialog dialog=new TextInputDialog("2,500");
        dialog.setTitle("Authorize automatic remodeling");
        dialog.setHeaderText("Set shared monthly USD and request limits");
        dialog.setContentText("USD, requests:");
        var answer=dialog.showAndWait();
        if(answer.isEmpty()){antAuto.setSelected(false);return;}
        try{
            String[] fields=answer.get().split(",",-1);if(fields.length!=2)throw new IllegalArgumentException();
            automaticPolicy=new UnattendedBudget.Policy(Double.parseDouble(fields[0].strip()),Integer.parseInt(fields[1].strip()));
            updateAutomaticInterval();
        }catch(IllegalArgumentException ex){antAuto.setSelected(false);automaticPolicy=null;antDecision.setText("Enter a valid monthly allowance: USD, requests.");}
    }
    void updateAutomaticInterval(){
        var policy=automaticPolicy;if(policy==null)return;
        int seconds=(int)antInterval.getValue();
        submit(()->ants.configureAutomatic(true,seconds,new Engine.ScheduledRequest(engine.budget,policy)));
    }
    void updateForces(){
        var settings=forceSettings();var selection=Set.copyOf(selected);
        submit(()->ants.configureForces(settings,selection));
    }
    void applyColonyCount(){
        try{int count=AntColony.parseCount(antCount.getText());submit(()->ants.resize(count));}
        catch(IllegalArgumentException ex){antDecision.setText(ex.getMessage());}
    }
    void install(SpatialAnts.Snapshot next){
        // The renderer may drop intermediate snapshots, never edit simulation state.
        if(snapshot!=null&&next.generation()<snapshot.generation())return;
        boolean changed=full==null||next.layout()!=full;
        snapshot=next;antsRunning=next.walking();playing=next.forces();
        if(changed&&gesture==Gesture.NONE){
            var visible=new LinkedHashSet<>(boxes.keySet());
            boolean documentsChanged=data!=next.data();data=next.data();full=next.layout();
            visible.retainAll(data.docs().keySet());if(visible.isEmpty())focused=false;
            if(documentsChanged){clouds.clear();lengths.clear();for(var b:full.boxes())lengths.put(b.doc().path(),String.format(Locale.US,"%,d characters",b.doc().length()));}
            setLayout(focused?DocumentGraph.subset(full,visible):full);summary();
        }
        updatingControls=true;
        try{
            antsPlay.setText(antsRunning?"Pause ants":"Play ants");play.setText(playing?"Pause forces":"Play forces");
            if(!antCount.isFocused())antCount.setText(RouterReply.formatCount(next.count()));
            if(!antSpeed.isValueChanging())antSpeed.setValue(next.speed());
            if(!antInterval.isValueChanging())antInterval.setValue(next.intervalSeconds());
            antAuto.setSelected(next.automatic());if(!next.automatic())automaticPolicy=null;
            boolean empty=next.layout().boxes().isEmpty();
            antAuto.setDisable(!engine.aiConfigured());
            antCount.setDisable(next.busy());applyAntCount.setDisable(next.busy());
            antQuestion.setDisable(!engine.aiConfigured()||next.busy()||!next.sampleReady());
            antUndo.setDisable(next.busy()||empty);
            antsPlay.setDisable(empty);play.setDisable(empty);reset.setDisable(empty||next.busy());reload.setDisable(false);
            antStatus.setText(next.count()+" ants · "+String.format(Locale.US,"%,d",next.visits())+" passages · "+String.format(Locale.US,"%,d",next.encounters())+" encounters · "+(next.busy()?"remodeling":next.walking()?"walking":"paused"));
            antDecision.setText(next.message());
        }finally{updatingControls=false;}
        requestDraw();
    }
    void drawAnts(GraphicsContext g,boolean simple){
        if(full==null||snapshot==null||snapshot.markers().isEmpty()||snapshot.layout()!=full)return;g.setLineWidth(1.1);g.setFont(SMALL);
        boolean trails=snapshot.markers().size()<=128,labels=snapshot.markers().size()<=64&&zoom>=.18;
        for(var a:snapshot.markers()){
            if(focused&&!boxes.containsKey(a.note())&&!boxes.containsKey(a.target()))continue;
            String state=a.action();if(!antsRunning&&!state.equals("evaluating")&&Set.of("reading","walk","backlink","nearby","forage","crossing").contains(state))state="none";
            Color color=antColor(state);var p=a.point();double x=p.x()*zoom+ox,y=p.y()*zoom+oy;if(x<-12||y<-12||x>canvas.getWidth()+12||y>canvas.getHeight()+12)continue;
            if(trails){g.setStroke(color.deriveColor(0,1,1,.25));g.beginPath();boolean first=true;for(var old:a.trail()){double tx=old.x()*zoom+ox,ty=old.y()*zoom+oy;if(first){g.moveTo(tx,ty);first=false;}else g.lineTo(tx,ty);}if(!first){g.lineTo(x,y);g.stroke();}}
            double ux=Math.cos(a.angle()),uy=Math.sin(a.angle()),size=state.equals("evaluating")?7:5;
            double[] xx={x+ux*size,x-ux*size*.75-uy*size*.65,x-ux*size*.75+uy*size*.65};
            double[] yy={y+uy*size,y-uy*size*.75+ux*size*.65,y-uy*size*.75-ux*size*.65};
            g.setFill(color);g.fillPolygon(xx,yy,3);g.setStroke(BG);g.strokePolygon(xx,yy,3);
            if(labels){g.setFill(color);g.fillText(Integer.toString(a.ant()),x+8,y-8);}
        }
    }
    void setLayout(DocumentGraph.Layout next){layout=next;boxes.clear();for(var b:next.boxes())boxes.put(b.doc().path(),b);selected.retainAll(boxes.keySet());requestDraw();}
    static Slider slider(double min,double max,double initial){Slider s=new Slider(min,max,initial);s.setPrefWidth(112);return s;}
    static VBox parameter(String title,Slider slider,int digits){Label value=new Label();Runnable update=()->value.setText(title+" · "+String.format(Locale.US,"%."+digits+"f",slider.getValue()));slider.valueProperty().addListener((o,a,b)->update.run());update.run();String explanation=switch(title){case "Repulsion"->"Strength of separation between graph nodes.";case "Hub repulsion"->"Additional separation around highly connected nodes.";case "Link attraction"->"Strength of attraction between linked nodes.";case "Link spacing"->"Preferred separation of linked nodes.";case "Damping"->"Controls how quickly graph motion loses energy.";case "Wrap padding"->"Padding around the wrapping boundary.";case "Ant speed"->"Speed of local ant walkers.";case "Decision interval (s)"->"Minimum interval between automatic paid remodeling decisions.";default->title;};return new VBox(3,SettingsPane.help(value,explanation),slider);}
    GraphForces.Settings forceSettings(){return new GraphForces.Settings(repulsion.getValue(),hubs.getValue(),springs.getValue(),spacing.getValue(),damping.getValue(),padding.getValue(),wrap.isSelected());}
    void resetPositions(){
        if(snapshot==null||loading||gesture!=Gesture.NONE)return;
        long expected=snapshot.generation();focused=false;selected.clear();submit(()->ants.resetLayout(expected));
    }
    // Hiding or disposing this view does not stop the backend simulation.
    void leave(){}
    void enter(String current){if(data==null&&!loading)load(current);else{poll();requestDraw();}}
    void load(String current){load(current,false);}
    void load(String current,boolean reconcile){
        if(closed||loading)return;
        loading=true;reload.setDisable(true);status.setText("Reading document graph…");long ticket=++generation;
        commands.submit(()->{
            try{
                if(reconcile)vault.reconcileIndex();
                ants.refreshGraph();var next=ants.snapshot();
                Platform.runLater(()->{if(closed||ticket!=generation)return;
                    boolean first=data==null;loading=false;focused=false;install(next);
                    if(first&&data.docs().containsKey(current))selected.add(current);
                    fit();summary();
                });
            }catch(Exception ex){Platform.runLater(()->{if(closed||ticket!=generation)return;loading=false;reload.setDisable(false);status.setText("Graph: "+ex.getMessage());});}
        });
    }
    void fit(){if(layout==null)return;double w=canvas.getWidth(),h=canvas.getHeight();if(w<=24||h<=24)return;double l=Double.POSITIVE_INFINITY,t=l,r=Double.NEGATIVE_INFINITY,b=r;for(var box:layout.boxes()){l=Math.min(l,box.x());t=Math.min(t,box.y());r=Math.max(r,box.x()+box.width());b=Math.max(b,box.y()+box.height());}if(layout.boxes().isEmpty()){l=t=0;r=300;b=250;}zoom=Math.max(.001,Math.min(1.4,Math.min((w-24)/Math.max(1,r-l),(h-24)/Math.max(1,b-t))));ox=(w-(r-l)*zoom)/2-l*zoom;oy=(h-(b-t)*zoom)/2-t*zoom;requestDraw();}
    void summary(){if(layout==null||loading)return;focus.setDisable(selected.size()!=1);status.setText((selected.isEmpty()?"":selected.size()+" selected · ")+layout.boxes().size()+" notes · "+layout.wires().size()+" links · "+cacheSummary+(playing?" · Running":" · Paused")+" · Middle/Space-drag pans");}
    DocumentGraph.Box at(double x,double y){if(layout==null)return null;double a=(x-ox)/zoom,b=(y-oy)/zoom;for(int i=layout.boxes().size()-1;i>=0;i--){var box=layout.boxes().get(i);if(box.contains(a,b))return box;}return null;}
    boolean visible(double l,double t,double r,double b){return r*zoom+ox>=0&&b*zoom+oy>=0&&l*zoom+ox<=canvas.getWidth()&&t*zoom+oy<=canvas.getHeight();}
    void requestDraw(){dirty=true;}
    double dx(String id){return gesture==Gesture.NODES&&selected.contains(id)?dragX:0;}double dy(String id){return gesture==Gesture.NODES&&selected.contains(id)?dragY:0;}
    boolean related(DocumentGraph.Wire w){return selected.contains(w.edge().from())||selected.contains(w.edge().to());}
    // During dragging, preview incident geometry using the existing port fractions; redistribute on release.
    DocumentGraph.Wire preview(DocumentGraph.Wire w){if(gesture!=Gesture.NODES||!dragged||!related(w))return w;var a=boxes.get(w.edge().from());var b=boxes.get(w.edge().to());double ax=dx(a.doc().path()),ay=dy(a.doc().path()),bx=dx(b.doc().path()),by=dy(b.doc().path());boolean right=b.cx()+bx>=a.cx()+ax,top=a.cy()+ay<=b.cy()+by;return new DocumentGraph.Wire(w.edge(),a.x()+ax+(right?a.width():0),w.sy()+ay,w.tx()+bx,b.y()+by+(top?0:b.height()),right,top);}
    void wires(GraphicsContext g,boolean highlighted,boolean simple){g.setStroke(highlighted?RELATED:selected.isEmpty()?LINE:DIM);g.setLineWidth((highlighted?1.5:.7)/zoom);g.beginPath();int segments=0;for(var base:layout.wires()){if(related(base)!=highlighted)continue;var e=preview(base);double bend=Math.max(38,Math.min(170,Math.abs(e.tx()-e.sx())*.36+28)),dx=e.right()?bend:-bend,dy=e.top()?-bend:bend;if(!visible(Math.min(Math.min(e.sx(),e.sx()+dx),e.tx()),Math.min(Math.min(e.sy(),e.ty()+dy),e.ty()),Math.max(Math.max(e.sx(),e.sx()+dx),e.tx()),Math.max(Math.max(e.sy(),e.ty()+dy),e.ty())))continue;g.moveTo(e.sx(),e.sy());if(simple)g.lineTo(e.tx(),e.ty());else g.bezierCurveTo(e.sx()+dx,e.sy(),e.tx(),e.ty()+dy,e.tx(),e.ty());if(++segments%256==0){g.stroke();g.beginPath();}}g.stroke();}
    void draw(){double w=canvas.getWidth(),h=canvas.getHeight();if(w<=0||h<=0)return;GraphicsContext g=canvas.getGraphicsContext2D();g.setTransform(1,0,0,1,0,0);g.setFill(BG);g.fillRect(0,0,w,h);if(layout==null)return;g.setTransform(zoom,0,0,zoom,ox,oy);g.setTextBaseline(VPos.TOP);
        boolean simple=playing||zoom<.28||gesture==Gesture.PAN||gesture==Gesture.NODES;wires(g,false,simple);if(!selected.isEmpty())wires(g,true,simple);
        for(var b:layout.boxes()){String id=b.doc().path();double x=b.x()+dx(id),y=b.y()+dy(id);if(!visible(x,y,x+b.width(),y+b.height()))continue;boolean active=selected.contains(id);g.setFill(active?ACTIVE:BODY);g.fillRect(x,y,b.width(),b.height());g.setStroke(active?SELECT:BORDER);g.setLineWidth((active?1.5:.6)/zoom);g.strokeRect(x,y,b.width(),b.height());if(zoom<.28)continue;g.setFont(TITLE);g.setFill(TEXT);g.fillText(trim(b.doc().title(),33),x+10,y+8,b.width()-20);if(zoom<.42||gesture==Gesture.PAN)continue;g.setFont(SMALL);g.setFill(META);g.fillText(lengths.getOrDefault(id,""),x+10,y+25,b.width()-20);if((gesture==Gesture.NODES||playing)&&!clouds.containsKey(id))continue;
            for(var word:clouds.computeIfAbsent(id,p->cloud(b))){g.setFont(word.font());g.setFill(word.strong()?KEYWORD:WORD);g.fillText(word.text(),x+word.x(),y+word.y());}}
        if(zoom>=.28&&gesture!=Gesture.PAN&&!playing){for(var base:layout.wires()){if(!selected.isEmpty()&&!related(base)&&zoom<.5)continue;var e=preview(base);if(!visible(e.tx()-8,e.ty()-8,e.tx()+8,e.ty()+8))continue;g.setFill(related(base)?SELECT:META);double d=5/Math.max(.45,zoom),sign=e.top()?-1:1;g.fillPolygon(new double[]{e.tx(),e.tx()-d,e.tx()+d},new double[]{e.ty(),e.ty()+sign*d*1.6,e.ty()+sign*d*1.6},3);}}
        g.setTransform(1,0,0,1,0,0);drawAnts(g,simple);if(gesture==Gesture.BOX&&dragged){double x=Math.min(pressX,prevX),y=Math.min(pressY,prevY),bw=Math.abs(prevX-pressX),bh=Math.abs(prevY-pressY);g.setFill(BOX_FILL);g.fillRect(x,y,bw,bh);g.setStroke(SELECT);g.setLineWidth(1);g.strokeRect(x,y,bw,bh);}
    }
    static String trim(String s,int n){return s.length()<=n?s:s.substring(0,n-1)+"…";}
    Font font(double size){double rounded=Math.round(size*2)/2.0;return fontCache.computeIfAbsent(rounded,v->Font.font("Segoe UI",v>=19?FontWeight.BOLD:FontWeight.NORMAL,v));}
    List<CloudWord> cloud(DocumentGraph.Box box){var out=new ArrayList<CloudWord>();var words=box.doc().words();if(words.isEmpty())return out;double x=10,y=42,row=0;int max=words.getFirst().count();for(var word:words){double size=11+15*Math.sqrt(word.count()/(double)max);Text measure=new Text(word.text());Font f=font(size);measure.setFont(f);double width=measure.getLayoutBounds().getWidth();if(width>box.width()-20){size*=(box.width()-20)/width;f=font(size);measure.setFont(f);width=measure.getLayoutBounds().getWidth();}if(x+width>box.width()-10){x=10;y+=row+5;row=0;}double height=size*1.25;if(y+height>box.height()-7)continue;out.add(new CloudWord(word.text(),x,y,f,size>=19));x+=width+8;row=Math.max(row,height);}return List.copyOf(out);}
    void dispose(){if(closed)return;closed=true;frames.stop();generation++;commands.shutdownNow();}
}
