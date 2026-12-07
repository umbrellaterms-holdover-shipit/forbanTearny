package chatterbox;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.canvas.*;
import javafx.scene.control.*;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import static chatterbox.Json.*;

/** Canvas rendering and camera are client-local; movements and decisions belong to Oxygen. */
final class RemoteGraphPane extends BorderPane {
    private final OxygenClient client;private final Consumer<String> openNote,openActivity;
    private final ExecutorService reader=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"graph-observer");t.setDaemon(true);return t;});
    private final Canvas canvas=new Canvas();private final StackPane surface=new StackPane(canvas);
    private final Label telemetry=new Label("Waiting for graph…"),status=new Label();
    private final Button start=new Button("Walk"),pause=new Button("Pause ants"),resize=new Button("Resize"),speed=new Button("Set speed"),remodel=new Button("Remodel"),
        forces=new Button("Toggle forces"),fit=new Button("Fit"),reset=new Button("Reset layout"),retry=new Button("Retry command"),abandon=new Button("Abandon retry");
    private final TextField count=new TextField("11"),rate=new TextField("900");
    private final RemoteCommands commands;private RemoteGraph.Frame frame;private boolean polling,disposed,fitNext=true;
    private double scale=1,ox,oy,lastX,lastY,downX,downY;private RemoteGraph.Node picked;private RemoteGraph.Frame dragBase;private boolean moveNode;
    RemoteGraphPane(OxygenClient client,Executor commandsIo,Consumer<String> openNote,Consumer<String> openActivity){
        this.client=client;this.openNote=openNote;this.openActivity=openActivity;commands=new RemoteCommands(client,commandsIo,status,this::controls);
        getProperties().put("workspace.title","Graph · Oxygen");
        count.setPrefColumnCount(4);rate.setPrefColumnCount(5);
        var controls=new FlowPane(6,5,start,pause,new Label("Ants"),count,resize,new Label("Speed"),rate,speed,remodel,forces,fit,reset,retry,abandon);
        setTop(new VBox(5,controls,telemetry,status,new Label("Drag background to pan · scroll to zoom · double-click node to open · Shift-drag node to move")));
        setCenter(surface);surface.setMinSize(0,0);surface.widthProperty().addListener((o,a,b)->size());surface.heightProperty().addListener((o,a,b)->size());
        canvas.setOnScroll(e->{double old=scale;scale=Math.max(.000001,Math.min(20,scale*Math.pow(1.0015,e.getDeltaY())));ox=e.getX()-(e.getX()-ox)*scale/old;oy=e.getY()-(e.getY()-oy)*scale/old;draw();e.consume();});
        canvas.setOnMousePressed(e->{if(e.getButton()!=MouseButton.PRIMARY)return;lastX=downX=e.getX();lastY=downY=e.getY();picked=hit(e.getX(),e.getY());dragBase=frame;moveNode=e.isShiftDown()&&picked!=null&&!commands.blocked();});
        canvas.setOnMouseDragged(e->{if(!e.isPrimaryButtonDown())return;if(!moveNode){ox+=e.getX()-lastX;oy+=e.getY()-lastY;draw();}lastX=e.getX();lastY=e.getY();});
        canvas.setOnMouseReleased(e->{if(moveNode&&picked!=null&&dragBase!=null&&Math.hypot(e.getX()-downX,e.getY()-downY)>3){
            var base=dragBase;var node=picked;commands.submit("/v1/graph/arrange",obj("epoch",base.epoch(),"generation",base.generation(),"positions",
                obj(node.path(),obj("x",node.x()+(e.getX()-downX)/scale,"y",node.y()+(e.getY()-downY)/scale))),ignored->{});
        }moveNode=false;picked=null;dragBase=null;});
        canvas.setOnMouseClicked(e->{if(e.getButton()==MouseButton.PRIMARY&&e.getClickCount()==2&&!e.isShiftDown()){var node=hit(e.getX(),e.getY());if(node!=null)openNote.accept(node.path());}});
        start.setOnAction(e->speedCommand("/v1/ants/start"));speed.setOnAction(e->speedCommand("/v1/ants/speed"));
        pause.setOnAction(e->command("/v1/ants/pause",obj()));
        resize.setOnAction(e->{try{int n=Integer.parseInt(count.getText().strip());if(n<1||n>1111)throw new NumberFormatException();command("/v1/ants/resize",obj("count",n));}catch(NumberFormatException ex){status.setText("Enter 1–1111 ants");}});
        remodel.setOnAction(e->{if(RemoteCommands.confirm("Request a model-assisted ant decision? It may use configured provider credits."))commands.submit("/v1/ants/remodel",obj(),r->{String id=s(r,"activity_id");if(!id.isBlank())openActivity.accept(id);});});
        forces.setOnAction(e->{if(frame!=null)command("/v1/graph/forces",obj("enabled",!b(frame.telemetry(),"forces")));});
        reset.setOnAction(e->{if(frame!=null&&RemoteCommands.confirm("Reset shared graph layout?"))command("/v1/graph/reset",obj("epoch",frame.epoch(),"generation",frame.generation()));});
        fit.setOnAction(e->{fitNext=true;draw();});retry.setOnAction(e->commands.retry());abandon.setOnAction(e->commands.abandon());controls();
    }
    private void speedCommand(String route){try{double n=Double.parseDouble(rate.getText().strip());if(!Double.isFinite(n)||n<100||n>4000)throw new NumberFormatException();command(route,obj("speed",n));}catch(NumberFormatException ex){status.setText("Speed must be 100–4000");}}
    private void command(String route,Map<String,Object> row){commands.submit(route,row,ignored->{});}
    private void controls(){
        boolean blocked=commands.blocked();for(var button:List.of(start,pause,resize,speed,remodel,forces,reset))button.setDisable(blocked||frame==null);
        if(frame!=null){remodel.setDisable(blocked||!b(frame.telemetry(),"sample_ready")||b(frame.telemetry(),"busy"));forces.setText(b(frame.telemetry(),"forces")?"Pause forces":"Start forces");}
        retry.setDisable(commands.busy()||!commands.unresolved());abandon.setDisable(retry.isDisabled());
    }
    void tick(){
        if(disposed||polling)return;polling=true;var before=frame;
        reader.submit(()->{try{var next=RemoteGraph.update(client,before);Platform.runLater(()->{if(disposed)return;polling=false;frame=next;
            var t=next.telemetry();telemetry.setText(next.nodes().size()+" notes · "+n(t,"count",0)+" ants · "+t.get("ticks")+" ticks · "+(b(t,"walking")?"walking":"paused")+(b(t,"busy")?" · remodeling":""));controls();if(next!=before)draw();});}
        catch(Exception ex){Platform.runLater(()->{if(disposed)return;polling=false;telemetry.setText("Graph update unavailable · retrying");if(ex instanceof OxygenClient.Failure failure&&failure.code.equals("visual_resnapshot_required")){frame=null;controls();draw();}});}});
    }
    boolean mayClose(){return commands.mayClose();}
    void dispose(){disposed=true;commands.dispose();reader.shutdownNow();}
    private void size(){canvas.setWidth(Math.max(0,surface.getWidth()));canvas.setHeight(Math.max(0,surface.getHeight()));draw();}
    private RemoteGraph.Node hit(double x,double y){
        if(frame==null)return null;double a=(x-ox)/scale,b=(y-oy)/scale;
        for(var node:frame.nodes().values())if(a>=node.x()&&a<=node.x()+node.width()&&b>=node.y()&&b<=node.y()+node.height())return node;return null;
    }
    private void draw(){
        var g=canvas.getGraphicsContext2D();double w=canvas.getWidth(),h=canvas.getHeight();g.setFill(Color.web("#171c24"));g.fillRect(0,0,w,h);if(frame==null||w<1||h<1)return;
        if(fitNext&&!frame.nodes().isEmpty()){
            double minX=Double.POSITIVE_INFINITY,minY=minX,maxX=Double.NEGATIVE_INFINITY,maxY=maxX;
            for(var node:frame.nodes().values()){minX=Math.min(minX,node.x());minY=Math.min(minY,node.y());maxX=Math.max(maxX,node.x()+node.width());maxY=Math.max(maxY,node.y()+node.height());}
            scale=Math.max(.000001,Math.min(2,Math.min(Math.max(1,w-36)/Math.max(1,maxX-minX),Math.max(1,h-36)/Math.max(1,maxY-minY))));
            ox=(w-(maxX-minX)*scale)/2-minX*scale;oy=(h-(maxY-minY)*scale)/2-minY*scale;fitNext=false;
        }
        g.setStroke(Color.web("#49586b"));g.setLineWidth(1);
        for(var e:frame.edges().values())g.strokeLine(ox+scale*e.sx(),oy+scale*e.sy(),ox+scale*e.tx(),oy+scale*e.ty());
        for(var node:frame.nodes().values()){
            double x=ox+scale*node.x(),y=oy+scale*node.y(),nw=scale*node.width(),nh=scale*node.height();
            if(x+nw<0||y+nh<0||x>w||y>h)continue;
            g.setFill(Color.web("#26374a"));g.fillRoundRect(x,y,nw,nh,6,6);g.setStroke(Color.web("#6e8b9e"));g.strokeRoundRect(x,y,nw,nh,6,6);
            if(nw>38&&nh>14){g.setFill(Color.web("#e0ebf2"));g.fillText(node.title(),x+4,y+13,Math.max(1,nw-8));}
        }
        for(var ant:frame.markers()){double x=ox+scale*ant.x(),y=oy+scale*ant.y();g.setFill(Color.web("#ffce75"));g.fillOval(x-2.5,y-2.5,5,5);}
    }
}
