package chatterbox;

import javafx.animation.PauseTransition;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Orientation;
import javafx.geometry.Bounds;
import javafx.scene.layout.StackPane;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.util.Duration;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;

/**
 * Workspace topology, tab ownership and focus. Moving a tab never recreates
 * its content. Legacy pages can be hosted here while their view state is
 * gradually extracted into independent instances.
 */
final class WorkspacePane extends BorderPane {
    private final Consumer<String> changed, closed;
    private final Consumer<Exception> failed;
    private final Path stateFile;
    private final PauseTransition persist = new PauseTransition(Duration.millis(300));
    private Group active;
    private Predicate<String> mayClose=page->true;
    private Tab dragged;
    private Group maximized;
    private Node fullLayout;
    private Region placeholder;
    private boolean restoring, disposed;
    private int mutationDepth;
    private final StackPane dropPreview=new StackPane();
    private final Label dropCaption=new Label();
    enum DropZone { LEFT, RIGHT, TOP, BOTTOM, CENTER, HEADER }
    private record DropTarget(Group group,DropZone zone,int index,Bounds bounds){}
    private final ChangeListener<Node> focusChanged=(o,a,b)->{
        for(Node n=b;n!=null;n=n.getParent())if(n instanceof Group g){if(ownerGroup(g))activate(g);break;}
    };

    private final class Group extends TabPane {
        Group() {
            getStyleClass().add("workspace-group");setMinSize(0,0);
            setTabClosingPolicy(TabClosingPolicy.ALL_TABS);
            getSelectionModel().selectedItemProperty().addListener((o,a,b)->{
                if(!restoring) notifyChanged();
            });
            addEventFilter(MouseEvent.MOUSE_PRESSED, ev->activate(this));
            addEventFilter(MouseEvent.DRAG_DETECTED,ev->{
                if(ev.getButton()!=MouseButton.PRIMARY||!(ev.getTarget() instanceof Node picked))return;
                Node header=tabHeader(picked);if(header==null)return;
                for(Tab tab:getTabs()){
                    Node graphic=tab.getGraphic();if(graphic!=null&&tabHeader(graphic)==header){startDrag(tab,graphic,ev);return;}
                }
            });
            addEventFilter(DragEvent.DRAG_OVER,ev->{
                if(dragged==null)return;
                DropTarget target=targetAt(this,ev.getSceneX(),ev.getSceneY());
                if(target!=null){ev.acceptTransferModes(TransferMode.MOVE);showPreview(target);}
                else hidePreview();
                ev.consume();
            });
            addEventFilter(DragEvent.DRAG_EXITED,ev->{
                if(dragged!=null&&!containsScene(this,ev.getSceneX(),ev.getSceneY()))hidePreview();
            });
            addEventFilter(DragEvent.DRAG_DROPPED,ev->{
                if(dragged==null)return;
                Tab tab=dragged;DropTarget target=targetAt(this,ev.getSceneX(),ev.getSceneY());
                hidePreview();
                boolean moved=false;
                try{moved=target!=null&&drop(tab,target);}finally{dragged=null;hidePreview();ev.setDropCompleted(moved);ev.consume();}
            });
        }
    }

    WorkspacePane(Path stateFile, Consumer<String> changed, Consumer<String> closed,
                  Consumer<Exception> failed) {
        this.stateFile=stateFile; this.changed=changed; this.closed=closed; this.failed=failed;
        getStyleClass().add("workspace-pane");setMinSize(0,0);
        active=new Group();setCenter(active);markActive();
        dropPreview.getStyleClass().add("workspace-drop-preview");dropCaption.getStyleClass().add("workspace-drop-caption");
        dropPreview.getChildren().add(dropCaption);dropPreview.setManaged(false);dropPreview.setMouseTransparent(true);dropPreview.setVisible(false);getChildren().add(dropPreview);
        persist.setOnFinished(ev->flush());
        sceneProperty().addListener((o,a,b)->{
            if(a!=null)a.focusOwnerProperty().removeListener(focusChanged);
            if(b!=null&&!disposed)b.focusOwnerProperty().addListener(focusChanged);
        });
    }

    private boolean ownerGroup(Group group){return !disposed&&!restoring&&mutationDepth==0&&groups().contains(group);}
    private void activate(Group group) {
        if(active!=group){active=group;notifyChanged();}
    }
    String selected() {return name(active==null?null:active.getSelectionModel().getSelectedItem());}
    boolean isSelected(String name){return Objects.equals(name,selected());}
    boolean isShowing(String name){
        return groups().stream().anyMatch(g->(maximized==null||g==maximized)&&Objects.equals(name,name(g.getSelectionModel().getSelectedItem())));
    }
    private static String name(Tab tab){return tab==null?null:(String)tab.getUserData();}
    private void markActive(){
        for(Group group:groups())group.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("active-pane"),group==active);
    }
    private void notifyChanged(){
        if(restoring||disposed||mutationDepth>0)return;
        if(active==null||!groups().contains(active))active=groups().stream().findFirst().orElse(null);
        markActive();changed.accept(selected());persist.playFromStart();
    }
    private <T> T mutate(Supplier<T> operation){
        mutationDepth++;
        try{return operation.get();}finally{if(--mutationDepth==0)notifyChanged();}
    }
    static DropZone zone(double x,double y,double width,double height){
        if(width<=0||height<=0)return DropZone.CENTER;
        // Normalize distances so wide panes do not favor horizontal splitting.
        double left=x/width,right=1-left,top=y/height,bottom=1-top;
        double edge=Math.min(Math.min(left,right),Math.min(top,bottom));
        if(edge>.25)return DropZone.CENTER;
        if(edge==left)return DropZone.LEFT;if(edge==right)return DropZone.RIGHT;
        return edge==top?DropZone.TOP:DropZone.BOTTOM;
    }
    private static Node tabHeader(Node node){
        for(Node p=node;p!=null;p=p.getParent()){
            if(p.getStyleClass().contains("tab-close-button")||p instanceof TabPane)return null;
            if(p.getStyleClass().contains("tab"))return p;
        }
        return null;
    }
    private void startDrag(Tab tab,Node handle,MouseEvent event){
        if(dragged!=null)return;
        var board=handle.startDragAndDrop(TransferMode.MOVE);var data=new ClipboardContent();
        data.putString("Chatterbox workspace tab");
        if(board.setContent(data)){dragged=tab;event.consume();}
    }
    private static boolean containsScene(Node node,double x,double y){
        Bounds bounds=node.localToScene(node.getBoundsInLocal());return bounds!=null&&bounds.contains(x,y);
    }
    private DropTarget targetAt(Group group,double sx,double sy){
        if(dragged==null||owner(dragged)==null||!containsScene(group,sx,sy))return null;
        Bounds whole=group.localToScene(group.getBoundsInLocal());
        Node header=group.lookup(".tab-header-area");
        Bounds head=header==null?null:header.localToScene(header.getBoundsInLocal());
        if(head!=null&&head.contains(sx,sy)){
            int index=group.getTabs().size();double line=head.getMinX()+6;
            for(int i=0;i<group.getTabs().size();i++){
                Node graphic=group.getTabs().get(i).getGraphic();
                if(graphic==null||graphic.getScene()==null)continue;
                Node tabHeader=tabHeader(graphic);Node measured=tabHeader==null?graphic:tabHeader;
                Bounds gb=measured.localToScene(measured.getBoundsInLocal());
                if(sx<gb.getMinX()+gb.getWidth()/2){index=i;line=gb.getMinX();break;}
                line=gb.getMaxX();
            }
            line=Math.max(head.getMinX()+2,Math.min(head.getMaxX()-4,line));
            return new DropTarget(group,DropZone.HEADER,index,new javafx.geometry.BoundingBox(line,head.getMinY()+3,3,Math.max(1,head.getHeight()-6)));
        }
        double top=head==null?whole.getMinY():Math.min(whole.getMaxY(),head.getMaxY());
        double x=whole.getMinX(),y=top,w=whole.getWidth(),h=whole.getMaxY()-top;
        DropZone zone=group.getTabs().isEmpty()?DropZone.CENTER:zone(sx-x,sy-y,w,h);
        Group source=owner(dragged);
        if(source==group&&source.getTabs().size()==1&&zone!=DropZone.CENTER)return null;
        if(source==group&&zone==DropZone.CENTER)return null;
        Bounds bounds=switch(zone){
            case LEFT->new javafx.geometry.BoundingBox(x,y,w/2,h);
            case RIGHT->new javafx.geometry.BoundingBox(x+w/2,y,w/2,h);
            case TOP->new javafx.geometry.BoundingBox(x,y,w,h/2);
            case BOTTOM->new javafx.geometry.BoundingBox(x,y+h/2,w,h/2);
            default->new javafx.geometry.BoundingBox(x,y,w,h);
        };
        return new DropTarget(group,zone,group.getTabs().size(),bounds);
    }
    private void showPreview(DropTarget target){
        Bounds b=sceneToLocal(target.bounds());double inset=target.zone()==DropZone.HEADER?0:4;
        dropCaption.setText(switch(target.zone()){
            case LEFT->"Split left";case RIGHT->"Split right";case TOP->"Split above";case BOTTOM->"Split below";case CENTER->"Move tab here";case HEADER->"";
        });
        dropCaption.setVisible(target.zone()!=DropZone.HEADER);
        dropPreview.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("insertion"),target.zone()==DropZone.HEADER);
        dropPreview.resizeRelocate(b.getMinX()+inset,b.getMinY()+inset,Math.max(1,b.getWidth()-2*inset),Math.max(1,b.getHeight()-2*inset));
        dropPreview.setVisible(true);dropPreview.toFront();
    }
    private void hidePreview(){dropPreview.setVisible(false);}
    private boolean drop(Tab tab,DropTarget target){
        return dropTab(tab,target.group(),target.zone(),target.index());
    }
    // Package-visible for the workspace interaction regression fixture.
    boolean dropTab(Tab tab,TabPane target,DropZone zone,int index){
        if(!(target instanceof Group group)||!groups().contains(group))return false;
        Group source=owner(tab);if(source==null)return false;
        if(zone==DropZone.HEADER)return move(tab,group,index);
        if(zone==DropZone.CENTER)return source!=group&&move(tab,group);
        if(source==group&&source.getTabs().size()==1)return false;
        if(group.getTabs().isEmpty())return move(tab,group);
        return mutate(()->{
            Group fresh=split(group,zone==DropZone.LEFT||zone==DropZone.RIGHT?Orientation.HORIZONTAL:Orientation.VERTICAL,
                zone==DropZone.LEFT||zone==DropZone.TOP);
            return move(tab,fresh);
        });
    }
    private Node layoutTree(){return maximized==null?getCenter():fullLayout;}
    private List<Group> groups(){var out=new ArrayList<Group>();collect(layoutTree(),out);return out;}
    private void collect(Node node,List<Group> out){
        if(maximized!=null&&node==placeholder)out.add(maximized);
        else if(node instanceof Group g)out.add(g);
        else if(node instanceof SplitPane s)for(Node child:s.getItems())collect(child,out);
    }
    private Group owner(Tab tab){
        if(tab==null)return null;
        return groups().stream().filter(g->g.getTabs().contains(tab)).findFirst().orElse(null);
    }
    Tab find(String page){
        for(Group g:groups())for(Tab t:g.getTabs())if(Objects.equals(page,name(t)))return t;
        return null;
    }
    Tab selectedTab(){return active==null?null:active.getSelectionModel().getSelectedItem();}
    Node selectedContent(){Tab tab=selectedTab();return tab==null?null:tab.getContent();}
    void setCloseGuard(Predicate<String> guard){mayClose=guard;}
    void select(Tab tab){Group group=owner(tab);if(group!=null){if(maximized!=null&&group!=maximized)restorePane();activate(group);group.getSelectionModel().select(tab);}}
    void open(String page,Node content){open(page,content,null,false);}
    Tab open(String page,Node content,Tab origin,boolean background){
        Tab old=find(page);
        if(old!=null){if(!background)select(old);return old;}
        if(content==null)return null;
        Group group=origin==null?active:owner(origin);
        if(group==null)return null;
        Tab previous=group.getSelectionModel().getSelectedItem();
        Tab tab=makeTab(page,content);group.getTabs().add(tab);
        if(background&&previous!=null)group.getSelectionModel().select(previous);
        else if(!background){activate(group);group.getSelectionModel().select(tab);}
        notifyChanged();return tab;
    }
    /** Replace a non-document tab's view in the same slot, honoring its close guard. */
    Tab replaceTab(Tab origin,String page,Node content){
        Group group=owner(origin);
        if(group==null||content==null||!mayClose.test(name(origin)))return null;
        return mutate(()->{
            int index=group.getTabs().indexOf(origin);
            if(index<0)return null;
            Tab tab=makeTab(page,content);
            group.getTabs().add(index,tab);
            removeClosed(group,origin);
            activate(group);group.getSelectionModel().select(tab);
            return tab;
        });
    }
    void relabel(Node content,String page,String title){
        for(Group group:groups())for(Tab tab:group.getTabs())if(tab.getContent()==content){
            tab.setUserData(page);
            if(tab.getGraphic() instanceof Label label)label.setText(title);
            tab.setTooltip(new Tooltip(title));notifyChanged();return;
        }
    }
    void close(Tab tab){
        Group group=owner(tab);if(group==null)return;
        if(!mayClose.test(name(tab)))return;
        mutate(()->{removeClosed(group,tab);return null;});
    }
    private void removeClosed(Group group,Tab tab){
        group.getTabs().remove(tab);javafx.event.Event.fireEvent(tab,new javafx.event.Event(Tab.CLOSED_EVENT));
    }
    private String title(String page,Node content){
        Object value=content.getProperties().get("workspace.title");
        return value instanceof String t?t:page;
    }
    private Tab makeTab(String page,Node content){
        Tab tab=new Tab();tab.setUserData(page);tab.setContent(content);
        Label title=new Label(title(page,content));title.getStyleClass().add("workspace-tab-title");title.setMaxWidth(190);title.setTextOverrun(OverrunStyle.ELLIPSIS);tab.setGraphic(title);tab.setTooltip(new Tooltip(title.getText()));
        // A custom tab header is the drag handle; the tab and its content
        // remain the same JavaFX objects throughout a move.
        title.setOnDragDetected(ev->{if(ev.getButton()==MouseButton.PRIMARY)startDrag(tab,title,ev);});
        title.setOnDragDone(ev->{dragged=null;hidePreview();ev.consume();});
        MenuItem left=new MenuItem("Move to new pane on left"),right=new MenuItem("Move to new pane on right");
        MenuItem above=new MenuItem("Move to new pane above"),below=new MenuItem("Move to new pane below");
        MenuItem next=new MenuItem("Move to next pane"),maximize=new MenuItem("Maximize / restore pane");
        left.setOnAction(ev->dropTab(tab,owner(tab),DropZone.LEFT,0));right.setOnAction(ev->dropTab(tab,owner(tab),DropZone.RIGHT,0));
        above.setOnAction(ev->dropTab(tab,owner(tab),DropZone.TOP,0));below.setOnAction(ev->dropTab(tab,owner(tab),DropZone.BOTTOM,0));
        next.setOnAction(ev->{Group group=owner(tab);var all=groups();if(group!=null&&all.size()>1)move(tab,all.get((all.indexOf(group)+1)%all.size()));});
        maximize.setOnAction(ev->{Group group=owner(tab);if(group!=null){if(maximized!=null&&group!=maximized)restorePane();activate(group);toggleMaximize();}});
        MenuItem closePane=new MenuItem("Close pane");closePane.setOnAction(ev->{Group group=owner(tab);if(group!=null)closeGroup(group);});
        tab.setContextMenu(new ContextMenu(left,right,above,below,next,new SeparatorMenuItem(),maximize,closePane));
        tab.setOnCloseRequest(ev->{if(!mayClose.test(name(tab)))ev.consume();});
        // Native tab close detaches the tab before firing CLOSED_EVENT. Retain its last owner.
        final Group[] last={null};tab.tabPaneProperty().addListener((o,old,pane)->{if(pane instanceof Group group)last[0]=group;else if(old instanceof Group group)last[0]=group;});
        tab.setOnClosed(ev->mutate(()->{String key=name(tab);tab.setContent(null);closed.accept(key);collapseEmpty(last[0]);return null;}));
        return tab;
    }
    void splitActive(Orientation orientation){if(active!=null&&!active.getTabs().isEmpty())mutate(()->split(active,orientation,false));}
    private Group split(Group group,Orientation orientation,boolean before){
        restorePane();
        Group fresh=new Group();SplitPane split=new SplitPane();split.setOrientation(orientation);split.setMinSize(0,0);split.getStyleClass().add("workspace-split");
        replace(group,split);
        if(before)split.getItems().addAll(fresh,group);else split.getItems().addAll(group,fresh);
        watchDivider(split);split.setDividerPositions(.5);activate(fresh);return fresh;
    }
    private void replace(Node old,Node replacement){
        if(getCenter()==old){setCenter(replacement);return;}
        if(!replaceInside(getCenter(),old,replacement))throw new IllegalStateException("Workspace node is detached");
    }
    private boolean replaceInside(Node node,Node old,Node replacement){
        if(!(node instanceof SplitPane split))return false;
        int i=split.getItems().indexOf(old);
        if(i>=0){double[] positions=split.getDividerPositions();split.getItems().set(i,replacement);watchDivider(split);split.setDividerPositions(positions);return true;}
        for(Node child:List.copyOf(split.getItems()))if(replaceInside(child,old,replacement))return true;
        return false;
    }
    private final Set<SplitPane.Divider> watchedDividers=Collections.newSetFromMap(new WeakHashMap<>());
    private void watchDivider(SplitPane split){
        for(SplitPane.Divider d:split.getDividers())if(watchedDividers.add(d))d.positionProperty().addListener((o,a,b)->{
            if(!restoring&&!disposed&&mutationDepth==0)persist.playFromStart();
        });
    }
    private boolean move(Tab tab,Group target){return target!=null&&move(tab,target,target.getTabs().size());}
    private boolean move(Tab tab,Group target,int index){
        Group source=owner(tab);if(source==null||target==null)return false;
        return mutate(()->{
            restorePane();
            int at=Math.max(0,Math.min(index,target.getTabs().size()));
            if(source==target){
                int old=source.getTabs().indexOf(tab);if(old<at)at--;
                if(old==at){activate(target);target.getSelectionModel().select(tab);return true;}
            }
            source.getTabs().remove(tab);target.getTabs().add(at,tab);
            activate(target);target.getSelectionModel().select(tab);
            if(source!=target)collapseEmpty(source);
            return true;
        });
    }
    void moveToNext(){
        var all=groups();if(all.size()<2||active==null)return;
        Tab tab=active.getSelectionModel().getSelectedItem();
        if(tab!=null)move(tab,all.get((all.indexOf(active)+1)%all.size()));
    }
    void closeActivePane(){if(active!=null)closeGroup(active);}
    private void closeGroup(Group group){
        var tabs=List.copyOf(group.getTabs());
        for(Tab tab:tabs)if(!mayClose.test(name(tab)))return;
        mutate(()->{for(Tab tab:tabs)removeClosed(group,tab);collapseEmpty(group);return null;});
    }
    void closeEmptyPane(){mutate(()->{collapseEmpty(active);return null;});}
    private void collapseEmpty(Group group){
        if(group==null||!group.getTabs().isEmpty()||groups().size()==1||!groups().contains(group))return;
        restorePane();SplitPane parent=findParent(getCenter(),group);if(parent==null)return;
        Node survivor=parent.getItems().get(parent.getItems().get(0)==group?1:0);
        parent.getItems().clear();replace(parent,survivor);
        if(active==group||active==null||!groups().contains(active)){
            var remaining=new ArrayList<Group>();collect(survivor,remaining);
            active=remaining.stream().filter(g->!g.getTabs().isEmpty()).findFirst().orElseGet(()->groups().getFirst());
        }
    }
    private SplitPane findParent(Node node,Node target){
        if(!(node instanceof SplitPane s))return null;
        if(s.getItems().contains(target))return s;
        for(Node child:s.getItems()){SplitPane result=findParent(child,target);if(result!=null)return result;}
        return null;
    }

    void toggleMaximize(){
        if(maximized!=null){restorePane();return;}
        if(active==null||groups().size()<2)return;
        Group group=active;Node original=getCenter();Region empty=new Region();
        replace(group,empty);setCenter(null);fullLayout=original;placeholder=empty;maximized=group;
        setCenter(group);notifyChanged();
    }
    private void restorePane(){
        if(maximized==null)return;
        Group group=maximized;Node original=fullLayout;Region empty=placeholder;
        setCenter(null);maximized=null;fullLayout=null;placeholder=null;
        if(!replaceInside(original,empty,group))throw new IllegalStateException("Missing maximized pane slot");
        setCenter(original);active=group;notifyChanged();
    }
    private Object snapshot(Node node){
        if(maximized!=null&&node==placeholder)node=maximized;
        if(node instanceof Group g)return Json.obj("tabs",g.getTabs().stream().map(WorkspacePane::name).toList(),
                "selected",name(g.getSelectionModel().getSelectedItem()),"active",g==active);
        SplitPane split=(SplitPane)node;
        return Json.obj("orientation",split.getOrientation().name(),
                "divider",split.getDividerPositions().length==0?.5:split.getDividerPositions()[0],
                "children",split.getItems().stream().map(this::snapshot).toList());
    }
    void flush(){
        persist.stop();if(disposed)return;
        try{Json.write(stateFile,Json.obj("version",1,"layout",snapshot(layoutTree())));}
        catch(Exception ex){failed.accept(ex);}
    }
    void dispose(){persist.stop();disposed=true;dragged=null;hidePreview();if(getScene()!=null)getScene().focusOwnerProperty().removeListener(focusChanged);}
    private record Layout(List<String> tabs,String selected,boolean active,Orientation orientation,
                          double divider,List<Layout> children){}
    private Layout decode(Object raw,Predicate<String> known,Set<String> seen,int depth,int[] count){
        if(depth>16||++count[0]>63)throw new IllegalArgumentException("Workspace layout too large");
        var data=Json.map(raw);
        if(data.containsKey("tabs")){
            var names=new ArrayList<String>();
            for(Object item:Json.list(data.get("tabs"))){
                if(item instanceof String n && known.test(n) && seen.add(n))names.add(n);
            }
            return new Layout(names,Json.s(data,"selected"),Json.b(data,"active"),null,.5,List.of());
        }
        var children=Json.list(data.get("children"));if(children.size()!=2)throw new IllegalArgumentException("Invalid split");
        double pos=data.get("divider") instanceof Number n?n.doubleValue():.5;
        if(!Double.isFinite(pos))pos=.5;
        return new Layout(List.of(),"",false,Orientation.valueOf(Json.s(data,"orientation")),
                Math.max(.05,Math.min(.95,pos)),List.of(decode(children.get(0),known,seen,depth+1,count),
                        decode(children.get(1),known,seen,depth+1,count)));
    }
    private Node build(Layout layout,Function<String,Node> factory){
        if(layout.orientation()==null){
            Group group=new Group();
            for(String page:layout.tabs()){
                Node content=factory.apply(page);if(content!=null)group.getTabs().add(makeTab(page,content));
            }
            for(Tab tab:group.getTabs())if(Objects.equals(name(tab),layout.selected()))group.getSelectionModel().select(tab);
            if(layout.active())active=group;
            return group;
        }
        SplitPane split=new SplitPane(build(layout.children().get(0),factory),build(layout.children().get(1),factory));split.setMinSize(0,0);split.getStyleClass().add("workspace-split");
        split.setOrientation(layout.orientation());watchDivider(split);
        split.setDividerPositions(layout.divider());
        return split;
    }
    boolean restore(Set<String> known,Function<String,Node> factory){return restore(known::contains,factory);}
    boolean restore(Predicate<String> known,Function<String,Node> factory){
        if(!Files.isRegularFile(stateFile))return false;
        Layout layout;
        try{var data=Json.read(stateFile);if(Json.n(data,"version",0)!=1)return false;
            layout=decode(data.get("layout"),known,new HashSet<>(),0,new int[]{0});
        }catch(Exception ex){failed.accept(ex);return false;}
        restoring=true;
        try{active=null;setCenter(build(layout,factory));if(active==null)active=groups().getFirst();for(Group group:List.copyOf(groups()))if(group.getTabs().isEmpty())collapseEmpty(group);}
        finally{restoring=false;}
        notifyChanged();return true;
    }
}
