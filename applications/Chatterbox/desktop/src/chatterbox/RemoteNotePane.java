package chatterbox;

import java.io.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.*;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import static chatterbox.Json.*;

/** UI owns drafts, backend owns all committed revisions. */
final class RemoteNotePane extends BorderPane {
    private final OxygenClient client;
    private final Executor io;
    private final Consumer<String> open;
    private final Runnable changed;
    private final String path;
    private final RemoteReadingSettings reading;
    private final Consumer<String> searchSelection;
    private final javafx.animation.PauseTransition selectionDelay=new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
    private final Button preview=new Button("Read formatted");
    private final TextArea editor=new TextArea();
    private final Label status=new Label("Loading…");
    private final Button save=new Button("Save"),reload=new Button("Reload"),retry=new Button("Retry same save"),
        inspect=new Button("Inspect server revision"),next=new Button("Next passage"),links=new Button("Links");
    private final ListView<String> related=new ListView<>();
    private RemoteNote.Document base;
    private OxygenClient.Command pending;
    private String submitted;
    private int pageEnd;
    private boolean busy,disposed,conflict,exactDisplay=true;
    RemoteNotePane(OxygenClient client,Executor io,String path,boolean create,Consumer<String> open,Runnable changed,RemoteReadingSettings reading,Consumer<String> searchSelection){
        this.client=client;this.io=io;this.path=path;this.open=open;this.changed=changed;this.reading=reading;this.searchSelection=searchSelection;
        getProperties().put("workspace.title",path);editor.setWrapText(true);status.setWrapText(true);
        setTop(new VBox(5,new Label(path),new FlowPane(6,5,save,retry,inspect,reload,next,links,preview),status));setCenter(editor);
        related.setPrefHeight(150);related.setOnMouseClicked(e->{if(e.getClickCount()==2){String selected=related.getSelectionModel().getSelectedItem();if(selected!=null)open.accept(selected);}});
        related.setOnKeyPressed(e->{if(e.getCode()==javafx.scene.input.KeyCode.ENTER){String selected=related.getSelectionModel().getSelectedItem();if(selected!=null)open.accept(selected);}});
        editor.textProperty().addListener((o,a,b)->{controls();changed.run();});
        editor.selectedTextProperty().addListener((o,a,b)->{selectionDelay.stop();if(!busy&&!dirty()&&reading.allows(b))selectionDelay.playFromStart();});
        selectionDelay.setOnFinished(e->{String selected=editor.getSelectedText();if(!disposed&&!busy&&!dirty()&&isVisible()&&reading.allows(selected))searchSelection.accept(selected);});
        preview.setOnAction(e->formatted());
        save.setOnAction(e->save());retry.setOnAction(e->send());inspect.setOnAction(e->inspect());
        reload.setOnAction(e->{if(pending!=null)return;if(dirty()&&!confirm("Discard this unsaved draft and reload?"))return;load();});
        next.setOnAction(e->next());links.setOnAction(e->links());
        if(create){base=RemoteNote.create(path);status.setText("New note · not saved");controls();}
        else load();
    }
    String path(){return path;}
    Map<String,Object> discussion(){
        if(busy||base==null||!base.complete()||base.revision().equals("missing")||!exactDisplay||dirty())throw new IllegalStateException("Save or reload the exact note before discussing");
        String selection=editor.getSelectedText();if(selection.length()>8000)throw new IllegalStateException("Select at most 8000 characters");
        return obj("path",path,"revision",base.revision(),"selection",selection,"linked",true);
    }
    boolean dirty(){return pending!=null||base!=null&&base.editable()&&exactDisplay&&(base.revision().equals("missing")||!editor.getText().equals(base.text()));}
    boolean mayClose(){return !busy&&(!dirty()||confirm(pending!=null?"A save outcome is unresolved. Closing discards the retry information and local draft. Close anyway?":"Discard unsaved changes to "+path+"?"));}
    void dispose(){disposed=true;selectionDelay.stop();}
    private static boolean confirm(String message){
        return new Alert(Alert.AlertType.CONFIRMATION,message,ButtonType.OK,ButtonType.CANCEL).showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK;
    }
    private void ui(Runnable task){Platform.runLater(()->{if(!disposed)task.run();});}
    private void controls(){
        editor.setEditable(!busy&&pending==null&&base!=null&&base.editable()&&exactDisplay);
        save.setDisable(busy||pending!=null||conflict||base==null||!base.editable()||!exactDisplay||!dirty());
        retry.setDisable(busy||pending==null);inspect.setDisable(busy||pending==null&&!conflict);
        reload.setDisable(busy||pending!=null);next.setDisable(busy||base==null||base.complete()||pageEnd>=base.total());
        links.setDisable(busy||base==null||base.revision().equals("missing"));preview.setDisable(busy||base==null);
    }
    private void install(RemoteNote.Document document){
        base=document;pageEnd=document.text().length();conflict=false;
        editor.setText(document.text());exactDisplay=editor.getText().equals(document.text());status.setText(document.complete()?(document.editable()?"Revision "+document.revision().substring(0,12):"Managed note · read only"):
            "Large note · read only · characters 0–"+pageEnd+" of "+document.total());
        if(document.complete()&&!exactDisplay)status.setText("Read only: desktop text control cannot preserve this exact source.");
    }
    private void load(){
        busy=true;controls();status.setText("Loading exact revision…");
        io.execute(()->{try{var value=RemoteNote.load(client,path);ui(()->{install(value);busy=false;controls();changed.run();});}
            catch(Exception ex){ui(()->{busy=false;status.setText("Load failed: "+ex.getMessage());controls();});}});
    }
    private void next(){
        if(base==null||base.complete())return;int offset=pageEnd;var expected=base;busy=true;controls();
        io.execute(()->{try{var part=RemoteNote.passage(client,path,offset);
            if(!expected.revision().equals(part.revision())||expected.total()!=part.total())throw new IOException("Note changed; reload");
            ui(()->{editor.setText(part.text());pageEnd=part.end();busy=false;status.setText("Characters "+part.start()+"–"+part.end()+" of "+part.total()+" · read only");controls();});}
            catch(Exception ex){ui(()->{busy=false;status.setText("Passage unavailable: "+ex.getMessage());controls();});}});
    }
    private void save(){
        try{submitted=editor.getText();pending=RemoteNote.save(base,submitted);send();}
        catch(IllegalArgumentException ex){status.setText(ex.getMessage());controls();}
    }
    private void send(){
        var command=pending;var original=base;String value=submitted;if(command==null||busy)return;
        busy=true;controls();status.setText("Saving revision…");
        io.execute(()->{try{
            var receipt=client.send(command);var updated=RemoteNote.acknowledge(original,value,receipt);
            ui(()->{base=updated;pending=null;submitted=null;busy=false;conflict=false;status.setText("Saved · revision "+updated.revision().substring(0,12));controls();changed.run();});
        }catch(OxygenClient.Failure ex){ui(()->{
            busy=false;
            if(ex.status==409&&Set.of("revision_conflict","mutation_conflict","managed_note").contains(ex.code)){
                pending=null;submitted=null;conflict=true;status.setText("Save rejected: "+ex.code+". Draft retained. Inspect server or reload; no overwrite.");
            }else status.setText("Save not confirmed: "+ex.code+". Retry the same request or inspect server revision.");
            controls();changed.run();
        });}catch(Exception ex){ui(()->{busy=false;status.setText("Save outcome unconfirmed. Retry the same request or inspect server revision.");controls();changed.run();});}});
    }
    private void inspect(){
        var original=base;var intended=pending==null?editor.getText():submitted;busy=true;controls();
        io.execute(()->{try{
            var remote=RemoteNote.load(client,path);
            ui(()->{
                busy=false;
                if(remote.complete()&&remote.text().equals(intended)){
                    // Confirm observed current state, not a claim that this request caused it.
                    base=remote;pending=null;submitted=null;conflict=false;status.setText("Server contains the intended text. Current revision confirmed.");
                }else{
                    conflict=true;status.setText("Server differs from draft. Local draft retained; no automatic overwrite.");
                    var area=new TextArea(remote.text());area.setEditable(false);area.setWrapText(true);area.setPrefSize(680,420);
                    var dialog=new Dialog<Void>();dialog.setTitle("Server revision "+remote.revision().substring(0,12));dialog.getDialogPane().setContent(area);dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);dialog.show();
                    if(pending!=null&&confirm("Abandon the unresolved retry? This does not cancel or undo a server operation. Keep the local draft for manual comparison.")){pending=null;submitted=null;}
                }
                controls();changed.run();
            });
        }catch(Exception ex){ui(()->{busy=false;status.setText("Cannot confirm server revision. Draft and retry state retained.");controls();});}});
    }
    private void formatted(){
        String source=editor.getText();preview.setDisable(true);
        io.execute(()->{try{var document=MarkdownNote.parse(source,path);ui(()->{controls();showFormatted(document);});}
            catch(Exception ex){ui(()->{controls();status.setText("Formatted preview unavailable");});}});
    }
    private void showFormatted(MarkdownNote.Document document){
        var blocks=new ListView<MarkdownNote.Block>();blocks.getItems().setAll(document.blocks());
        blocks.setCellFactory(ignored->new ListCell<>(){
            @Override protected void updateItem(MarkdownNote.Block block,boolean empty){
                super.updateItem(block,empty);if(empty||block==null){setGraphic(null);return;}
                var flow=new javafx.scene.text.TextFlow();flow.prefWidthProperty().bind(blocks.widthProperty().subtract(36));
                if(!block.marker().isBlank())flow.getChildren().add(new javafx.scene.text.Text(block.marker()+" "));
                for(var run:block.runs()){
                    var t=new javafx.scene.text.Text(run.text());
                    String style=(run.bold()||block.kind().equals("heading")?"-fx-font-weight:bold;":"")+(run.italic()?"-fx-font-style:italic;":"")+(run.code()?"-fx-font-family:monospace;":"")+
                        (block.kind().equals("heading")?"-fx-font-size:"+Math.max(14,24-block.level()*2)+"px;":"");
                    t.setStyle(style);flow.getChildren().add(t);
                }
                setGraphic(flow);
            }
        });
        blocks.setPrefSize(740,540);var dialog=new Dialog<Void>();dialog.setTitle(document.title()+" · formatted preview");
        dialog.getDialogPane().setContent(blocks);dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);dialog.show();
    }
    private void links(){
        busy=true;controls();io.execute(()->{try{
            var row=client.get("/v1/links",Map.of("path",path,"limit",100));var paths=new LinkedHashSet<String>();
            for(String key:List.of("outgoing","incoming"))for(Object item:list(row.get(key)))if(item instanceof String value)paths.add(value);
            ui(()->{related.getItems().setAll(paths);setBottom(new VBox(5,new Label("Outgoing and incoming links · double-click to open"),related));busy=false;controls();});
        }catch(Exception ex){ui(()->{busy=false;status.setText("Links unavailable: "+ex.getMessage());controls();});}});
    }
}
