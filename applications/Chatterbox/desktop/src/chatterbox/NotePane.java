package chatterbox;

import javafx.application.Platform;
import javafx.animation.AnimationTimer;
import javafx.geometry.Bounds;
import javafx.scene.control.skin.VirtualFlow;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Path;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.scene.Cursor;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.*;

/** Virtualized native reader with document-relative text selection and inline links. */
final class NotePane extends BorderPane {
    final ListView<MarkdownNote.Block> reader=new ListView<>();
    final Button mode=new Button("Edit"),save=new Button("Save"),insert=new Button("Insert link");
    final Label breadcrumb=new Label();
    final String id;
    final java.util.function.BiConsumer<String,Boolean> follow; final SelectionResults search;
    final Runnable changed;
    final ReadingSelection selection=new ReadingSelection();
    
    private TextArea source;
    private String raw="",title,anchor="";
    private boolean loaded,editing,closed,saving,setting,dragging,moved,pointerDragged,loadFailed;
    private long revision;
    private Vault.Hit pendingHit;
    private long focusRevision;
    private double pressX,pressY,pointerX,pointerY;
    private long lastScrollFrame;
    private final AnimationTimer selectionScroll=new AnimationTimer(){@Override public void handle(long now){scrollSelection(now);}};
    private String pressedLink;
    record Pick(ReadingSelection.Point point,String link){}
    NotePane(String id,Consumer<String> follow,Runnable changed,Runnable saveAction,Consumer<TextArea> insertAction,SelectionResults search){
        this(id,(target,background)->follow.accept(target),changed,saveAction,insertAction,search);
    }
    NotePane(String id,java.util.function.BiConsumer<String,Boolean> follow,Runnable changed,Runnable saveAction,Consumer<TextArea> insertAction,SelectionResults search){
        this.id=id;this.follow=follow;this.changed=changed;this.search=search;title=MarkdownNote.displayName(id);
        getStyleClass().add("note-pane");reader.getStyleClass().add("markdown-reader");reader.setFocusTraversable(true);
        reader.setCellFactory(l->new ReadingCell());
        reader.addEventFilter(MouseEvent.MOUSE_PRESSED,ev->{
            if(ev.getButton()!=MouseButton.PRIMARY||scrollbarTarget(ev.getTarget()))return;
            Bounds viewport=selectionViewport();
            if(viewport==null||!viewport.contains(ev.getSceneX(),ev.getSceneY()))return;
            var p=pick(ev.getSceneX(),ev.getSceneY(),true);
            if(p==null){if(!ev.isShiftDown())clearSelection();return;}
            focusRevision++;search.hide();reader.requestFocus();
            dragging=true;pointerDragged=false;moved=ev.isShiftDown()&&selection.anchor!=null;
            pressX=pointerX=ev.getSceneX();pressY=pointerY=ev.getSceneY();
            pressedLink=ev.isShiftDown()?null:p.link();
            if(moved)selection.extend(p.point());else selection.start(p.point());
            repaintSelection();lastScrollFrame=0;selectionScroll.start();ev.consume();
        });
        reader.addEventFilter(MouseEvent.MOUSE_DRAGGED,ev->{
            if(!dragging)return;
            pointerX=ev.getSceneX();pointerY=ev.getSceneY();
            if(Math.hypot(pointerX-pressX,pointerY-pressY)>3){moved=true;pointerDragged=true;}
            if(moved)extendAtPointer();
            ev.consume();
        });
        reader.addEventFilter(MouseEvent.MOUSE_RELEASED,ev->{
            if(!dragging||ev.getButton()!=MouseButton.PRIMARY)return;
            pointerX=ev.getSceneX();pointerY=ev.getSceneY();
            if(moved)extendAtPointer();
            stopSelectionDrag();repaintSelection();
            var p=pick(pointerX,pointerY,false);
            if(!moved&&pressedLink!=null&&p!=null&&Objects.equals(pressedLink,p.link())){
                String link=pressedLink;clearSelection();follow.accept(link,ev.isControlDown());
            }
            pressedLink=null;
            if(selection.selected())showSelectionResults(ev.getScreenX(),ev.getScreenY());
            ev.consume();
        });
        reader.sceneProperty().addListener((o,old,scene)->{if(scene==null)stopSelectionDrag();});
        reader.focusedProperty().addListener((o,old,focused)->{if(!focused)stopSelectionDrag();});
        reader.addEventFilter(KeyEvent.KEY_PRESSED,ev->{if(ev.getCode()==KeyCode.C&&ev.isShortcutDown()&&selection.selected()){copySelected();ev.consume();}else if(ev.getCode()==KeyCode.ESCAPE){clearSelection();ev.consume();}else if(ev.getCode()==KeyCode.A&&ev.isShortcutDown()&&!reader.getItems().isEmpty()){int last=reader.getItems().size()-1;selection.start(new ReadingSelection.Point(0,0));selection.extend(new ReadingSelection.Point(last,ReadingSelection.visible(reader.getItems().get(last)).length()));repaintSelection();showSelectionResults(Double.NaN,Double.NaN);ev.consume();}});
        breadcrumb.setText(id);breadcrumb.getStyleClass().add("note-breadcrumb");breadcrumb.setMaxWidth(Double.MAX_VALUE);breadcrumb.setTooltip(new Tooltip(id));HBox.setHgrow(breadcrumb,Priority.ALWAYS);
        mode.setOnAction(ev->{if(editing)showReading();else showEditing();});save.setOnAction(ev->saveAction.run());insert.setOnAction(ev->{if(source!=null)insertAction.accept(source);});
        HBox header=new HBox(8,breadcrumb,insert,save,mode);header.setAlignment(Pos.CENTER_LEFT);header.getStyleClass().add("note-header");
        setTop(header);setCenter(message("Opening note…"));controls();
    }
    void showSelectionResults(double fallbackX,double fallbackY){String q=selectedText();if(!search.allowsAutomatic(q)){search.hideFor(this);return;}
        if(selection.selected()){int last=selection.last().block();for(Node n:reader.lookupAll(".list-cell"))if(n instanceof ReadingCell cell&&cell.getIndex()==last&&cell.flow!=null&&cell.highlight!=null){var b=cell.highlight.localToScreen(cell.highlight.getBoundsInLocal());var viewport=reader.localToScreen(reader.getBoundsInLocal());if(b!=null&&viewport!=null&&b.intersects(viewport)){search.request(this,q,id,Math.max(viewport.getMinX(),b.getMinX()),Math.min(viewport.getMaxY(),b.getMaxY())+5);return;}}}
        if(Double.isFinite(fallbackX)&&Double.isFinite(fallbackY))search.request(this,q,id,fallbackX,fallbackY+14);else search.request(this,q,id);
    }
    final class ReadingCell extends ListCell<MarkdownNote.Block>{
        TextFlow flow;Path highlight;int length;
        @Override protected void updateItem(MarkdownNote.Block block,boolean empty){super.updateItem(block,empty);setText(null);setGraphic(null);flow=null;highlight=null;length=0;setContextMenu(null);if(empty||block==null)return;
            if(block.kind().equals("image")&&renderImage(block))return;
            if(block.kind().equals("rule")){VBox column=new VBox(new Separator());setGraphic(wrap(column));return;}
            flow=new TextFlow();flow.getStyleClass().add("md-block");flow.setPadding(Insets.EMPTY);
            String marker=ReadingSelection.marker(block);if(!marker.isEmpty()){Text t=new Text(marker);t.getStyleClass().add("md-marker");flow.getChildren().add(t);length+=marker.length();}
            for(var run:block.runs()){String visible=ReadingSelection.runText(run);Text t=new Text(visible);t.getStyleClass().add("md-text");if(run.bold())t.getStyleClass().add("md-bold");if(run.italic())t.getStyleClass().add("md-italic");if(run.code())t.getStyleClass().add("md-inline-code");if(run.target()!=null){t.getStyleClass().add("md-link-text");t.setCursor(Cursor.HAND);Tooltip.install(t,new Tooltip(run.target().replaceFirst("^wiki:","")));}flow.getChildren().add(t);length+=visible.length();}
            highlight=new Path();highlight.setManaged(false);highlight.setMouseTransparent(true);highlight.getStyleClass().add("md-selection-highlight");highlight.setStroke(null);
            // Keep decoration insets outside the TextFlow coordinate system. Its hitTest and rangeShape now share an unpadded origin.
            highlight.layoutXProperty().bind(flow.layoutXProperty());highlight.layoutYProperty().bind(flow.layoutYProperty());
            StackPane layer=new StackPane(highlight,flow);layer.setAlignment(Pos.TOP_LEFT);layer.setPickOnBounds(false);VBox column=new VBox(layer);column.getStyleClass().add("md-"+block.kind());if(block.kind().equals("heading"))column.getStyleClass().add("md-h"+block.level());setGraphic(wrap(column));
            TextFlow current=flow;current.layoutBoundsProperty().addListener((o,a,b)->{if(flow==current)paintSelection();});Platform.runLater(()->{if(flow==current)paintSelection();});
            MenuItem find=new MenuItem("Search paragraph"),copy=new MenuItem("Copy paragraph");find.setOnAction(ev->{var b=flow.localToScreen(flow.getBoundsInLocal());if(b!=null)search.requestExplicit(NotePane.this,ReadingSelection.visible(block),id,b.getMinX(),b.getMaxY()+5);});copy.setOnAction(ev->clipboard(ReadingSelection.visible(block)));setContextMenu(new ContextMenu(find,copy));
        }
        boolean renderImage(MarkdownNote.Block block){
            if(block.runs().size()!=1)return false;var run=block.runs().getFirst();String target=run.target();
            try{
                if(target==null||target.contains(":")||target.startsWith("/")||target.startsWith("\\"))return false;
                java.nio.file.Path parent=java.nio.file.Path.of(id).getParent();
                java.nio.file.Path relative=(parent==null?java.nio.file.Path.of(target):parent.resolve(WikipediaLinks.decode(target))).normalize();
                java.nio.file.Path file=search.vault.root.resolve(relative).normalize();
                if(!file.startsWith(search.vault.root.resolve("Wikipedia/assets")))return false;
                for(java.nio.file.Path p=file;!p.equals(search.vault.root);p=p.getParent())if(Files.isSymbolicLink(p))return false;
                if(!Files.isRegularFile(file)||Files.size(file)>WikipediaService.MAX_IMAGE_BYTES)return false;
                String ext=JvmWikipediaHost.imageExtension(Files.readAllBytes(file));if(ext.isBlank())return false;
                ImageView image=new ImageView(new Image(file.toUri().toString(),640,640,true,true,true));
                image.setPreserveRatio(true);image.setSmooth(true);image.setAccessibleText(run.text());
                image.fitWidthProperty().bind(javafx.beans.binding.Bindings.max(40,javafx.beans.binding.Bindings.min(640,widthProperty().subtract(70))));
                Label caption=new Label(run.text());caption.setWrapText(true);caption.getStyleClass().add("view-caption");
                VBox column=new VBox(5,image,caption);column.setAlignment(Pos.CENTER);setGraphic(wrap(column));return true;
            }catch(Exception ex){return false;}
        }
        HBox wrap(VBox column){column.setMaxWidth(790);column.prefWidthProperty().bind(javafx.beans.binding.Bindings.max(60,javafx.beans.binding.Bindings.min(790,widthProperty().subtract(54))));HBox wrap=new HBox(column);wrap.setAlignment(Pos.TOP_CENTER);wrap.setPadding(new Insets(0,18,0,18));return wrap;}
        void paintSelection(){if(flow==null||highlight==null)return;var r=selection.range(getIndex(),length);if(r.end()<=r.start()){highlight.getElements().clear();return;}try{highlight.getElements().setAll(flow.rangeShape(r.start(),r.end()));}catch(RuntimeException ex){highlight.getElements().clear();}}
    }
    private static boolean scrollbarTarget(Object target){
        if(!(target instanceof Node node))return false;
        for(Node n=node;n!=null;n=n.getParent()){if(n instanceof ScrollBar)return true;if(n instanceof ListView<?>)return false;}
        return false;
    }
    private VirtualFlow<?> selectionFlow(){
        Node flow=reader.lookup(".virtual-flow");return flow instanceof VirtualFlow<?> virtual?virtual:null;
    }
    private Bounds selectionViewport(){
        var flow=selectionFlow();if(flow==null||flow.getScene()==null)return null;
        Node clip=flow.lookup(".clipped-container");Node viewport=clip==null?flow:clip;
        return viewport.localToScene(viewport.getBoundsInLocal());
    }
    static double edgeSpeed(double y,double top,double bottom){
        double band=Math.min(36,Math.max(0,(bottom-top)/4));
        if(band==0)return 0;
        if(y<top+band)return -Math.min(1150,((top+band-y)/band)*420);
        if(y>bottom-band)return Math.min(1150,((y-(bottom-band))/band)*420);
        return 0;
    }
    private void scrollSelection(long now){
        if(!dragging||closed||editing||reader.getScene()==null||!reader.isVisible()){stopSelectionDrag();return;}
        double seconds=lastScrollFrame==0?0:Math.min(.05,(now-lastScrollFrame)/1e9);lastScrollFrame=now;
        if(!pointerDragged||seconds<=0)return;
        var viewport=selectionViewport();var flow=selectionFlow();if(viewport==null||flow==null)return;
        double speed=edgeSpeed(pointerY,viewport.getMinY(),viewport.getMaxY());
        if(speed!=0){
            double actual=flow.scrollPixels(speed*seconds);
            if(actual!=0)reader.layout();
            extendAtPointer();
        }
    }
    private void stopSelectionDrag(){dragging=false;pointerDragged=false;selectionScroll.stop();lastScrollFrame=0;}
    private void extendAtPointer(){
        var p=pick(pointerX,pointerY,true);
        if(p!=null){selection.extend(p.point());repaintSelection();}
    }
    Pick pick(double x,double y,boolean nearest){
        Bounds viewport=selectionViewport();if(viewport==null)return null;
        if(nearest){x=Math.max(viewport.getMinX()+1,Math.min(viewport.getMaxX()-1,x));y=Math.max(viewport.getMinY()+1,Math.min(viewport.getMaxY()-1,y));}
        else if(!viewport.contains(x,y))return null;
        ReadingCell best=null;double distance=Double.POSITIVE_INFINITY;boolean direct=false;
        for(Node n:reader.lookupAll(".list-cell")){
            if(!(n instanceof ReadingCell cell)||cell.flow==null||cell.isEmpty()||cell.getIndex()<0||!cell.isVisible())continue;
            Bounds b=cell.flow.localToScene(cell.flow.getBoundsInLocal());
            if(b==null||!b.intersects(viewport))continue;
            if(b.contains(x,y)){best=cell;direct=true;break;}
            if(nearest){
                double top=Math.max(b.getMinY(),viewport.getMinY()),bottom=Math.min(b.getMaxY(),viewport.getMaxY());
                double dy=y<top?top-y:y>bottom?y-bottom:0;
                if(dy<distance){best=cell;distance=dy;}
            }
        }
        if(best==null)return null;
        Bounds b=best.flow.localToScene(best.flow.getBoundsInLocal());
        double px=Math.max(b.getMinX(),Math.min(b.getMaxX(),x));
        double py=Math.max(b.getMinY(),Math.min(Math.max(b.getMinY(),b.getMaxY()-.01),y));
        var hit=best.flow.hitTest(best.flow.sceneToLocal(px,py));
        int offset=Math.max(0,Math.min(best.length,hit.getInsertionIndex()));
        return new Pick(new ReadingSelection.Point(best.getIndex(),offset),direct?ReadingSelection.linkAt(best.getItem(),hit.getCharIndex()):null);
    }
    void repaintSelection(){for(Node n:reader.lookupAll(".list-cell"))if(n instanceof ReadingCell cell)cell.paintSelection();if(!dragging)updateSelectionBar();}
    void clearSelection(){stopSelectionDrag();search.hideFor(this);selection.clear();repaintSelection();}
    String selectedText(){return editing&&source!=null?source.getSelectedText():selection.text(reader.getItems());}
    void updateSelectionBar(){if(!search.allowsAutomatic(selectedText()))search.hideFor(this);}
    void clipboard(String value){var c=new ClipboardContent();c.putString(value);Clipboard.getSystemClipboard().setContent(c);}
    void copySelected(){String value=selectedText();if(!value.isEmpty())clipboard(value);}
    private StackPane message(String s){Label l=new Label(s);l.setWrapText(true);l.getStyleClass().add("note-empty");return new StackPane(l);}
    String text(){return raw;} String title(){return title;} boolean loaded(){return loaded;} boolean loadFailed(){return loadFailed;} boolean saving(){return saving;}
    void setSaving(boolean value){saving=value;if(source!=null)source.setEditable(!value);controls();}
    void controls(){mode.setDisable(!loaded||saving);mode.setText(editing?"Read":"Edit");save.setVisible(editing);save.setManaged(editing);save.setDisable(!loaded||saving);insert.setVisible(editing);insert.setManaged(editing);insert.setDisable(saving);}
    void load(String text,MarkdownNote.Document doc){if(closed)return;loadFailed=false;raw=text;loaded=true;title=doc.title();showDocument(doc);controls();changed.run();}
    void failed(String error){if(closed)return;loadFailed=!loaded;setCenter(message("Could not open note: "+error));controls();}
    void setText(String value){raw=value;if(source!=null&&!source.getText().equals(value)){setting=true;try{source.setText(value);}finally{setting=false;}}revision++;if(loaded&&!editing)showReading();changed.run();}
    void showEditing(){if(!loaded||saving||closed)return;clearSelection();editing=true;revision++;if(source==null){source=new TextArea(raw);source.setWrapText(true);source.getStyleClass().addAll("editor","note-source");source.textProperty().addListener((o,a,b)->{if(!setting){raw=b;revision++;changed.run();}});source.selectedTextProperty().addListener((o,a,b)->{search.hideFor(this);});source.addEventHandler(MouseEvent.MOUSE_RELEASED,ev->{if(!source.getSelectedText().isBlank())search.request(this,source.getSelectedText(),id,ev.getScreenX(),ev.getScreenY()+14);});source.addEventHandler(KeyEvent.KEY_RELEASED,ev->{if(!source.getSelectedText().isBlank()&&(ev.isShiftDown()||ev.getCode()==KeyCode.A&&ev.isShortcutDown()))search.request(this,source.getSelectedText(),id);});}setCenter(source);source.requestFocus();updateSelectionBar();controls();}
    void showReading(){if(!loaded||closed)return;editing=false;clearSelection();controls();String snapshot=raw;var paths=search.paths;var titles=search.titles;long token=++revision;setCenter(message("Preparing reading view…"));Thread.startVirtualThread(()->{try{var doc=MarkdownNote.withLinkTitles(MarkdownNote.parse(snapshot,MarkdownNote.displayName(id)),id,paths,titles);Platform.runLater(()->{if(!closed&&!editing&&revision==token){title=doc.title();showDocument(doc);changed.run();}});}catch(RuntimeException ex){Platform.runLater(()->{if(!closed&&!editing&&revision==token)failed(ex.getMessage());});}});}
    private void showDocument(MarkdownNote.Document doc){stopSelectionDrag();selection.clear();reader.setItems(FXCollections.observableList(doc.blocks()));setCenter(reader);updateSelectionBar();scrollToAnchor();focusHit();}
    void goToHit(Vault.Hit hit){pendingHit=hit;if(editing)showReading();else if(loaded)focusHit();}
    private void focusHit(){if(pendingHit==null||!loaded||editing||closed)return;var hit=pendingHit;pendingHit=null;String snapshot=raw;var blocks=List.copyOf(reader.getItems());long token=++focusRevision,version=revision;Thread.startVirtualThread(()->{var target=SearchFocus.locate(snapshot,blocks,hit.offset(),hit.match(),hit.excerpt());Platform.runLater(()->{if(closed||editing||token!=focusRevision||version!=revision||target==null)return;selection.start(new ReadingSelection.Point(target.block(),target.start()));selection.extend(new ReadingSelection.Point(target.block(),target.end()));reader.scrollTo(target.block());repaintSelection();Platform.runLater(()->revealHit(target,token,version));});});}
    private void revealHit(SearchFocus.Target target,long token,long version){
        if(closed||editing||token!=focusRevision||version!=revision||reader.getScene()==null)return;
        reader.applyCss();reader.layout();
        Node flow=reader.lookup(".virtual-flow");
        if(!(flow instanceof javafx.scene.control.skin.VirtualFlow<?> virtual))return;
        var viewport=virtual.localToScene(virtual.getBoundsInLocal());
        for(Node node:reader.lookupAll(".list-cell"))if(node instanceof ReadingCell cell&&cell.getIndex()==target.block()&&cell.highlight!=null){
            cell.paintSelection();if(cell.highlight.getElements().isEmpty())return;
            var mark=cell.highlight.localToScene(cell.highlight.getBoundsInLocal());
            double desired=viewport.getMinY()+viewport.getHeight()*.28;
            double delta=mark.getMinY()-desired;
            if(Math.abs(delta)>8)virtual.scrollPixels(delta);
            return;
        }
    }
    void goTo(String value){if(value==null||value.isBlank())return;anchor=value;if(editing)showReading();else if(loaded)scrollToAnchor();}
    private void scrollToAnchor(){if(anchor.isBlank())return;String slug=MarkdownNote.slug(anchor.replace('_',' '));for(int i=0;i<reader.getItems().size();i++){var b=reader.getItems().get(i);if(b.kind().equals("heading")&&MarkdownNote.slug(b.text()).equals(slug)){reader.scrollTo(i);anchor="";return;}}}
    List<String> visibleWikipediaLinks(){
        if(!loaded||editing||closed||reader.getScene()==null||!reader.isVisible())return List.of();
        var viewport=reader.localToScene(reader.getBoundsInLocal());var indexes=new TreeSet<Integer>();
        for(Node node:reader.lookupAll(".list-cell"))if(node instanceof ReadingCell cell&&!cell.isEmpty()&&cell.isVisible()&&cell.getIndex()>=0&&cell.localToScene(cell.getBoundsInLocal()).intersects(viewport)){
            for(int i=Math.max(0,cell.getIndex()-2);i<=Math.min(reader.getItems().size()-1,cell.getIndex()+2);i++)indexes.add(i);
        }
        var links=new LinkedHashSet<String>();
        for(int i:indexes)for(var run:reader.getItems().get(i).runs())if(run.target()!=null&&WikipediaLinks.article(run.target())!=null){links.add(run.target());if(links.size()>=8)return List.copyOf(links);}
        return List.copyOf(links);
    }
    void dispose(){stopSelectionDrag();search.hideFor(this);closed=true;revision++;focusRevision++;}
}
