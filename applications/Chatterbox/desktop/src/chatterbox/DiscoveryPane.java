package chatterbox;

import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.canvas.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import static chatterbox.Json.*;

/** Independent, read-only graph exploration view. No force simulation or ant colony. */
final class DiscoveryPane extends BorderPane implements AutoCloseable {
    record Seed(String path,String question){}
    final String id;
    private final Path state;
    private final DiscoveryService service;
    private final Consumer<String> titleChanged,open,visit;
    private final BiConsumer<String,String> discuss;
    private final Consumer<Exception> error;
    private final Canvas canvas=new Canvas();
    private final Label title=new Label(),question=new Label(),status=new Label(),detailTitle=new Label(),counts=new Label();
    private final TextArea excerpt=new TextArea();
    private final ListView<DiscoveryNeighborhood.Node> list=new ListView<>();
    private final Button back=new Button("←"),recenter=new Button("Recenter"),read=new Button("Read note"),chat=new Button("Discuss in Chat");
    private final ComboBox<Integer> depth=new ComboBox<>();
    private final ArrayDeque<String> history=new ArrayDeque<>();
    private final Map<String,Point2D> points=new LinkedHashMap<>();
    private final String originalQuestion,originalPath;
    private String root,selected;
    private DiscoveryNeighborhood.Result result;
    private DiscoveryService.Preview preview;
    private long graphRequest,previewRequest;
    private boolean closed,updating;
    private Appearance.Theme theme=Appearance.defaultTheme();
    void setTheme(Appearance.Theme value){theme=value;draw();}
    private double zoom=1,panX,panY,pressedX,pressedY;
    private boolean dragged;
    static boolean valid(String id){try{return UUID.fromString(id).toString().equals(id);}catch(RuntimeException ex){return false;}}
    static Path state(Vault v,String id){if(!valid(id))throw new IllegalArgumentException("Invalid discovery id");return v.meta.resolve("discovery").resolve(id+".json");}
    DiscoveryPane(Vault vault,DiscoveryService service,String id,Seed seed,Consumer<String> titleChanged,
                  Consumer<String> open,BiConsumer<String,String> discuss,Consumer<String> visit,Consumer<Exception> error)throws IOException{
        getStyleClass().add("discovery-view");this.id=id;this.service=service;this.titleChanged=titleChanged;this.open=open;this.discuss=discuss;this.visit=visit;this.error=error;
        state=state(vault,id);
        Map<String,Object> cfg=seed==null?Json.read(state):Map.of();
        originalPath=seed==null?s(cfg,"original_path"):seed.path();originalQuestion=seed==null?s(cfg,"question"):seed.question();
        root=seed==null?s(cfg,"root",originalPath):originalPath;selected=root;
        depth.getItems().setAll(1,2,3,4);depth.setValue(Math.max(1,Math.min(4,n(cfg,"depth",3))));
        title.setWrapText(true);title.getStyleClass().add("section-title");question.setWrapText(true);question.setText(originalQuestion);question.setVisible(!originalQuestion.isBlank());question.setManaged(question.isVisible());
        status.setWrapText(true);detailTitle.setWrapText(true);detailTitle.getStyleClass().add("section-title");
        excerpt.setEditable(false);excerpt.setWrapText(true);excerpt.setPrefRowCount(5);
        Button refresh=new Button("Refresh"),fit=new Button("Fit");
        back.setOnAction(ev->{if(!history.isEmpty()){root=history.removeLast();selected=root;visit.accept(root);load(false);}});
        recenter.setOnAction(ev->centerOn(selected));refresh.setOnAction(ev->load(true));fit.setOnAction(ev->{zoom=1;panX=panY=0;draw();});
        read.setOnAction(ev->{if(preview!=null&&preview.available())open.accept(selected);});
        chat.setOnAction(ev->{if(preview!=null&&preview.available())discuss.accept(selected,preview.excerpt());else if(!originalQuestion.isBlank())discuss.accept("",originalQuestion);});
        depth.valueProperty().addListener((o,a,b)->{if(b!=null&&!updating)load(false);});
        list.setCellFactory(items->new ListCell<>(){@Override protected void updateItem(DiscoveryNeighborhood.Node node,boolean empty){
            super.updateItem(node,empty);setText(empty||node==null?null:(node.depth()==0?"●  ":node.depth()+" · ")+node.doc().title());
            setTooltip(empty||node==null?null:new Tooltip(node.doc().path()));
        }});
        list.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{if(!updating&&b!=null)select(b.doc().path());});
        list.setOnMouseClicked(ev->{if(ev.getClickCount()==2&&list.getSelectionModel().getSelectedItem()!=null)centerOn(list.getSelectionModel().getSelectedItem().doc().path());});
        list.setPrefHeight(125);
        StackPane graph=new StackPane(canvas);graph.setMinSize(100,120);
        canvas.widthProperty().bind(graph.widthProperty());canvas.heightProperty().bind(graph.heightProperty());
        canvas.widthProperty().addListener(o->draw());canvas.heightProperty().addListener(o->draw());
        canvas.setOnMousePressed(ev->{pressedX=ev.getX();pressedY=ev.getY();dragged=false;});
        canvas.setOnMouseDragged(ev->{double dx=ev.getX()-pressedX,dy=ev.getY()-pressedY;if(Math.hypot(dx,dy)>2)dragged=true;if(dragged){panX+=dx;panY+=dy;pressedX=ev.getX();pressedY=ev.getY();draw();}});
        canvas.setOnMouseClicked(ev->{if(dragged||ev.getButton()!=javafx.scene.input.MouseButton.PRIMARY)return;String path=hit(ev.getX(),ev.getY());if(path!=null){select(path);if(ev.getClickCount()==2)centerOn(path);}});
        canvas.setOnScroll(ev->{double old=zoom;zoom=Math.max(.5,Math.min(4,zoom*Math.exp(ev.getDeltaY()*.0015)));double cx=canvas.getWidth()/2,cy=canvas.getHeight()/2;panX=ev.getX()-cx-(ev.getX()-cx-panX)*zoom/old;panY=ev.getY()-cy-(ev.getY()-cy-panY)*zoom/old;draw();ev.consume();});
        VBox detail=new VBox(6,detailTitle,counts,excerpt,new FlowPane(6,5,read,chat,recenter),new Label("Neighborhood"),list);
        detail.setPadding(new Insets(8));VBox.setVgrow(list,Priority.ALWAYS);
        SplitPane split=new SplitPane(graph,detail);split.setDividerPositions(.63);
        widthProperty().addListener((o,a,b)->{Orientation want=b.doubleValue()<640?Orientation.VERTICAL:Orientation.HORIZONTAL;if(split.getOrientation()!=want){split.setOrientation(want);split.setDividerPositions(.58);}});
        VBox top=new VBox(5,title,question,new FlowPane(8,5,back,new Label("Hops"),depth,refresh,fit),status);
        top.setPadding(new Insets(8));setTop(top);setCenter(split);
        load(false);
    }
    String key(){return "discovery:"+id;}
    private void save(){
        try{Json.write(state,obj("version",1,"root",root,"original_path",originalPath,"question",originalQuestion,"depth",depth.getValue()));}
        catch(IOException ex){error.accept(ex);}
    }
    private void load(boolean force){
        if(closed)return;long token=++graphRequest;previewRequest++;result=null;preview=null;selected=root;
        points.clear();updating=true;try{list.getItems().clear();}finally{updating=false;}
        zoom=1;panX=panY=0;save();back.setDisable(history.isEmpty());
        String label=root.isBlank()?"Standalone question":MarkdownNote.displayName(root);
        title.setText(label);getProperties().put("workspace.title","Discovery · "+label);titleChanged.accept("Discovery · "+label);
        detailTitle.setText(label);excerpt.clear();counts.setText("");read.setDisable(true);recenter.setDisable(true);chat.setDisable(originalQuestion.isBlank());
        if(root.isBlank()){status.setText("No linked discovery note. This question is available for discussion.");draw();return;}
        status.setText("Loading linked neighborhood…");draw();
        service.neighborhood(root,depth.getValue(),force,value->Platform.runLater(()->{
            if(closed||token!=graphRequest)return;
            result=value;updating=true;try{list.getItems().setAll(value.nodes());if(!value.nodes().isEmpty())list.getSelectionModel().selectFirst();}finally{updating=false;}
            status.setText(value.nodes().size()+" notes · "+value.edges().size()+" links"+(value.truncated()?" · bounded view, recenter to explore more":""));
            if(!value.nodes().isEmpty()){
                String name=value.nodes().getFirst().doc().title();title.setText(name);getProperties().put("workspace.title","Discovery · "+name);titleChanged.accept("Discovery · "+name);
            }else status.setText("Source is missing or not indexed in the discovery graph.");
            draw();select(root);
        }),ex->Platform.runLater(()->{if(!closed&&token==graphRequest){status.setText("Discovery: "+ex.getMessage());select(root);}}));
    }
    private void select(String path){
        selected=path;preview=null;long token=++previewRequest;
        updating=true;try{for(var node:list.getItems())if(node.doc().path().equals(path)){list.getSelectionModel().select(node);break;}}finally{updating=false;}
        detailTitle.setText(MarkdownNote.displayName(path));excerpt.setText("Loading excerpt…");counts.setText("");read.setDisable(true);chat.setDisable(true);
        recenter.setDisable(path.equals(root));draw();
        service.preview(path,value->Platform.runLater(()->{
            if(closed||token!=previewRequest)return;preview=value;detailTitle.setText(value.title());excerpt.setText(value.excerpt());
            counts.setText(value.available()?value.incoming()+" incoming · "+value.outgoing()+" outgoing links":"Unavailable");
            read.setDisable(!value.available());chat.setDisable(!value.available()&&originalQuestion.isBlank());
        }),ex->Platform.runLater(()->{if(!closed&&token==previewRequest){excerpt.setText(ex.getMessage());chat.setDisable(originalQuestion.isBlank());}}));
    }
    private void centerOn(String path){
        if(path==null||path.isBlank()||path.equals(root))return;
        history.addLast(root);root=path;visit.accept(path);load(false);
    }
    private String hit(double x,double y){
        String best=null;double distance=15;
        for(var entry:points.entrySet()){double d=entry.getValue().distance(x,y);if(d<distance){best=entry.getKey();distance=d;}}return best;
    }
    private void draw(){
        double w=canvas.getWidth(),h=canvas.getHeight();if(w<1||h<1)return;
        GraphicsContext g=canvas.getGraphicsContext2D();g.setFill(Color.web(theme.background()));g.fillRect(0,0,w,h);points.clear();
        if(result==null||result.nodes().isEmpty())return;
        double cx=w/2+panX,cy=h/2+panY,step=Math.max(12,(Math.min(w,h)/2-28)/Math.max(1,depth.getValue()))*zoom;
        points.put(root,new Point2D(cx,cy));
        for(int level=1;level<=depth.getValue();level++){
            final int ring=level;var nodes=result.nodes().stream().filter(node->node.depth()==ring).toList();
            double r=step*level;g.setStroke(Color.web(theme.border(),.7));g.strokeOval(cx-r,cy-r,r*2,r*2);
            for(int i=0;i<nodes.size();i++){double a=2*Math.PI*i/nodes.size()-Math.PI/2+level*.19;points.put(nodes.get(i).doc().path(),new Point2D(cx+r*Math.cos(a),cy+r*Math.sin(a)));}
        }
        for(var link:result.edges()){
            Point2D a=points.get(link.from()),b=points.get(link.to());if(a==null||b==null)continue;
            boolean connected=link.from().equals(selected)||link.to().equals(selected);g.setStroke(Color.web(connected?theme.accent():theme.border(),connected?.8:.6));g.setLineWidth(connected?1.6:.8);g.strokeLine(a.getX(),a.getY(),b.getX(),b.getY());
            Point2D vector=a.subtract(b);if(vector.magnitude()>18){Point2D dir=vector.normalize(),tip=b.add(dir.multiply(7)),base=tip.add(dir.multiply(5)),perp=new Point2D(-dir.getY(),dir.getX()).multiply(3);g.strokeLine(tip.getX(),tip.getY(),base.getX()+perp.getX(),base.getY()+perp.getY());g.strokeLine(tip.getX(),tip.getY(),base.getX()-perp.getX(),base.getY()-perp.getY());}
        }
        g.setFont(Font.font(11));g.setLineWidth(1);
        for(var node:result.nodes()){
            String path=node.doc().path();Point2D p=points.get(path);if(p==null)continue;
            boolean focused=path.equals(selected),central=path.equals(root);double size=central?9:focused?8:5;
            if(focused){g.setFill(Color.web(theme.accent(),.18));g.fillOval(p.getX()-15,p.getY()-15,30,30);}
            g.setFill(Color.web(focused||central?theme.accent():theme.muted()));g.fillOval(p.getX()-size,p.getY()-size,size*2,size*2);
            if(focused||central||node.depth()==1||zoom>2){
                String label=node.doc().title();if(label.length()>30)label=label.substring(0,29)+"…";
                g.setFill(Color.web(theme.text()));g.fillText(label,p.getX()+size+3,p.getY()-size-2,Math.max(10,Math.min(175,w-p.getX()-size-4)));
            }
        }
    }
    @Override public void close(){closed=true;graphRequest++;previewRequest++;}
}
