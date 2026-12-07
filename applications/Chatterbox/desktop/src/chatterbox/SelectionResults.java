package chatterbox;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.util.Duration;
import java.util.*;
import java.util.function.Consumer;

/** One contextual search popup per workspace; only the latest selection can publish results. */
final class SelectionResults {
    final Vault vault;final Consumer<Vault.Hit> open;final Popup popup=new Popup();final PauseTransition debounce=new PauseTransition(Duration.millis(220));final VBox body=new VBox(7);final Label label=new Label();final ListView<Vault.Hit> list=new ListView<>();
    private SelectionSearchPolicy policy=new SelectionSearchPolicy(true,true,SelectionSearchPolicy.DEFAULT_MAXIMUM);
    Node owner;long serial;String pending="",excluded="";double x,y;boolean running,queued,closed;
    Map<String,String> titles=Map.of(); List<String> paths=List.of();
    SelectionResults(Vault vault,Consumer<Vault.Hit> open){this.vault=vault;this.open=open;body.getStyleClass().add("inline-search-popup");body.setPrefWidth(440);body.setMaxWidth(440);label.setWrapText(true);label.getStyleClass().add("inline-search-label");list.setPrefHeight(232);list.setPlaceholder(new Label("Searching…"));
        list.setCellFactory(l->new ListCell<>(){@Override protected void updateItem(Vault.Hit hit,boolean empty){super.updateItem(hit,empty);setText(null);setGraphic(null);setTooltip(null);if(empty||hit==null)return;Label name=new Label(titles.getOrDefault(hit.path(),MarkdownNote.displayName(hit.path())));name.getStyleClass().add("search-hit-title");Label detail=new Label(hit.excerpt().replaceAll("\\s+"," "));detail.setWrapText(true);detail.setMaxHeight(48);detail.maxWidthProperty().bind(widthProperty().subtract(26));detail.getStyleClass().add("search-hit-excerpt");setGraphic(new VBox(3,name,detail));setTooltip(new Tooltip(hit.path()));}});
        list.setOnMouseClicked(ev->{if(ev.getClickCount()==1&&ev.getTarget() instanceof Node n){for(Node a=n;a!=null;a=a.getParent())if(a instanceof ListCell<?> cell&&!cell.isEmpty()){choose();break;}}});list.setOnKeyPressed(ev->{if(ev.getCode()==javafx.scene.input.KeyCode.ENTER)choose();});body.getChildren().addAll(label,list);popup.getContent().add(body);popup.setAutoFix(true);popup.setAutoHide(true);popup.setConsumeAutoHidingEvents(false);popup.setHideOnEscape(true);popup.setOnAutoHide(ev->invalidate());debounce.setOnFinished(ev->launch());}
    void choose(){var hit=list.getSelectionModel().getSelectedItem();if(hit==null)return;hide();open.accept(hit);}
    void configure(Map<String,Object> config){var next=SelectionSearchPolicy.from(config);if(!next.equals(policy)){policy=next;hide();}}
    boolean allowsAutomatic(String selected){return policy.allows(selected);}
    void request(Node node,String selected,String from,double screenX,double screenY){if(!allowsAutomatic(selected)){hideFor(node);return;}requestExplicit(node,selected,from,screenX,screenY);}
    void requestExplicit(Node node,String selected,String from,double screenX,double screenY){String q=ReadingSelection.query(selected);if(q.isBlank()||closed||node.getScene()==null||node.getScene().getWindow()==null){hideFor(node);return;}serial++;owner=node;pending=q;excluded=from;x=screenX;y=screenY;queued=false;debounce.playFromStart();}
    void request(Node node,String selected,String from){if(!allowsAutomatic(selected)){hideFor(node);return;}Node caret=node.lookup(".caret");Bounds b=caret==null?node.localToScreen(node.getBoundsInLocal()):caret.localToScreen(caret.getBoundsInLocal());if(b==null){hideFor(node);return;}request(node,selected,from,b.getMinX()+4,caret==null?b.getMinY()+30:b.getMaxY()+5);}
    void launch(){if(closed||owner==null||owner.getScene()==null||!owner.getScene().getWindow().isShowing())return;label.setText("Related notes · "+(pending.length()>65?pending.substring(0,62)+"…":pending));list.getItems().clear();list.setPlaceholder(new Label("Searching vault…"));var screens=Screen.getScreensForRectangle(x,y,1,1);var bounds=(screens.isEmpty()?Screen.getPrimary():screens.getFirst()).getVisualBounds();double px=Math.max(bounds.getMinX()+4,Math.min(x,bounds.getMaxX()-448));double below=bounds.getMaxY()-y;double py=y;double room=below;if(below<135){room=y-bounds.getMinY();py=Math.max(bounds.getMinY()+4,y-Math.min(285,room));}list.setPrefHeight(Math.max(85,Math.min(232,room-56)));if(!popup.isShowing()){var css=owner.getScene().getStylesheets();body.getStylesheets().setAll(css);popup.show(owner,px,py);}else{popup.setX(px);popup.setY(py);}if(running){queued=true;return;}long ticket=serial;String q=pending,from=excluded;running=true;queued=false;
        Thread.startVirtualThread(()->{List<Vault.Hit> matches=List.of();String error=null;try{matches=vault.search(q,12,false).stream().filter(hit->!hit.path().equals(from)).limit(6).toList();}catch(Exception ex){error=ex.getMessage();}var result=matches;String failure=error;Platform.runLater(()->{running=false;if(!closed&&ticket==serial&&owner!=null&&popup.isShowing()){list.getItems().setAll(result);list.setPlaceholder(new Label(failure==null?"No related notes found":"Search failed: "+failure));}if(queued&&owner!=null&&!closed)launch();});});}
    void hideFor(Node node){if(owner==node)hide();}
    void invalidate(){serial++;queued=false;owner=null;debounce.stop();}
    void hide(){invalidate();popup.hide();}
    void close(){closed=true;hide();}
}
