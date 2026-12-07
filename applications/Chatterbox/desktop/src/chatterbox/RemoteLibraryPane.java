package chatterbox;

import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import static chatterbox.Json.*;

/** Shared catalog plus explicit import/browsing. No speculative downloads. */
final class RemoteLibraryPane extends BorderPane {
    private final OxygenClient client;private final Executor io;private final Consumer<String> openNote,openActivity;private final Runnable notesChanged;
    private final ListView<Question> questions=new ListView<>();private final TextArea text=new TextArea();
    private final Label summary=new Label(),status=new Label(),speech=new Label();
    private final Button refresh=new Button("Refresh"),more=new Button("More"),edit=new Button("Save question"),enable=new Button("Enable / disable"),open=new Button("Open source"),render=new Button("Request speech"),
        retry=new Button("Retry command"),abandon=new Button("Abandon retry"),importFile=new Button("Import Markdown"),wiki=new Button("Open Wikipedia"),random=new Button("Random article");
    private final RemoteCommands commands;private boolean loading,disposed,importing,speechLoading;private int offset;private Question selected;
    private long speechTicket;
    record Question(String id,String revision,String question,String note,boolean enabled){@Override public String toString(){return (enabled?"":"[disabled] ")+question;}}
    RemoteLibraryPane(OxygenClient client,Executor io,Consumer<String> openNote,Consumer<String> openActivity,Runnable notesChanged){
        this.client=client;this.io=io;this.openNote=openNote;this.openActivity=openActivity;this.notesChanged=notesChanged;
        commands=new RemoteCommands(client,io,status,this::controls);getProperties().put("workspace.title","Catalog & imports");
        text.setWrapText(true);text.setPrefRowCount(5);status.setWrapText(true);
        setTop(new VBox(5,new FlowPane(6,5,refresh,more,importFile,wiki,random,retry,abandon),summary,status));
        var right=new VBox(6,new Label("Catalog question"),text,new FlowPane(6,5,edit,enable,open,render),speech);VBox.setVgrow(text,Priority.ALWAYS);
        setCenter(new SplitPane(questions,right));
        questions.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{if(b==null){selected=null;text.clear();speech.setText("");speechTicket++;controls();return;}selected=b;text.setText(b.question());speech.setText("Checking speech…");speechTicket++;speechStatus();controls();});
        text.textProperty().addListener((o,a,b)->controls());refresh.setOnAction(e->{if(discardDraft())load(true);});more.setOnAction(e->load(false));
        edit.setOnAction(e->{var q=selected;if(q!=null)commands.submit("/v1/question/edit",obj("id",q.id(),"revision",q.revision(),"question",text.getText()),this::replace);});
        enable.setOnAction(e->{var q=selected;if(q!=null)commands.submit("/v1/question/enable",obj("id",q.id(),"revision",q.revision(),"enabled",!q.enabled()),this::replace);});
        open.setOnAction(e->{if(selected!=null&&!selected.note().isBlank())openNote.accept(selected.note());});
        render.setOnAction(e->{var q=selected;if(q!=null&&RemoteCommands.confirm("Request speech synthesis on Oxygen? Uses its configured speech engine."))commands.submit("/v1/speech/render",obj("id",q.id(),"revision",q.revision()),r->speechStatus());});
        retry.setOnAction(e->commands.retry());abandon.setOnAction(e->commands.abandon());
        importFile.setOnAction(e->importMarkdown());wiki.setOnAction(e->{var dialog=new TextInputDialog("https://en.wikipedia.org/wiki/");dialog.setHeaderText("English Wikipedia article URL · explicit text-only import");dialog.showAndWait().ifPresent(url->browse(obj("url",url.strip())));});
        random.setOnAction(e->browse(obj("random",true)));controls();load(true);
    }
    private boolean dirty(){return selected!=null&&!text.getText().equals(selected.question());}
    private boolean discardDraft(){return !dirty()||RemoteCommands.confirm("Discard unsaved catalog question edit?");}
    private void controls(){
        boolean blocked=commands.blocked()||importing||loading;boolean has=selected!=null;
        edit.setDisable(blocked||!has||!dirty()||text.getText().isBlank()||text.getText().length()>1000);
        enable.setDisable(blocked||!has||dirty());if(has)enable.setText(selected.enabled()?"Disable":"Enable");
        open.setDisable(!has||selected.note().isBlank());render.setDisable(blocked||!has||dirty());
        text.setEditable(has&&!blocked);questions.setDisable(blocked||dirty());refresh.setDisable(blocked||loading);more.setDisable(blocked||loading||!hasMore);
        importFile.setDisable(blocked);wiki.setDisable(blocked);random.setDisable(blocked);
        retry.setDisable(commands.busy()||!commands.unresolved());abandon.setDisable(retry.isDisabled());
    }
    private boolean hasMore;
    private static Question question(Map<String,Object> row){return new Question(s(row,"id"),s(row,"revision"),s(row,"question"),s(row,"note"),b(row,"enabled"));}
    private void replace(Map<String,Object> row){
        var q=question(row);int i=questions.getSelectionModel().getSelectedIndex();
        if(i>=0&&questions.getItems().get(i).id().equals(q.id())){questions.getItems().set(i,q);questions.getSelectionModel().select(i);selected=q;text.setText(q.question());speechStatus();}
        controls();
    }
    private void load(boolean reset){
        if(disposed||loading||commands.blocked())return;loading=true;controls();int start=reset?0:offset;
        String pick=selected==null?"":selected.id();
        io.execute(()->{try{
            var page=client.get("/v1/catalog",Map.of("offset",start,"limit",100));var values=list(page.get("items")).stream().map(Json::map).map(RemoteLibraryPane::question).toList();
            Platform.runLater(()->{if(disposed)return;loading=false;
                if(reset){questions.getItems().setAll(values);for(var q:values)if(q.id().equals(pick)){questions.getSelectionModel().select(q);break;}}
                else{var ids=new HashSet<String>();for(var q:questions.getItems())ids.add(q.id());for(var q:values)if(ids.add(q.id()))questions.getItems().add(q);}
                offset=n(page,"next_offset",start+values.size());hasMore=page.get("next_offset")!=null;summary.setText(n(page,"total",0)+" catalog entries");controls();});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){loading=false;summary.setText("Catalog unavailable");controls();}});}});
    }
    private void speechStatus(){
        var q=selected;if(q==null||speechLoading)return;speechLoading=true;long ticket=++speechTicket;
        io.execute(()->{try{var row=client.get("/v1/speech",Map.of("id",q.id()));Platform.runLater(()->{if(disposed)return;speechLoading=false;if(ticket==speechTicket&&selected!=null&&selected.id().equals(q.id())&&selected.revision().equals(q.revision()))speech.setText("Speech: "+(b(row,"ready")?"cached":b(row,"pending")?"pending":"not rendered")+" · "+s(row,"engine"));else if(selected!=null)speechStatus();});}
        catch(Exception ex){Platform.runLater(()->{if(disposed)return;speechLoading=false;if(ticket==speechTicket&&selected!=null&&selected.id().equals(q.id()))speech.setText("Speech status unavailable");else if(selected!=null)speechStatus();});}});
    }
    void tick(){if(selected!=null&&!commands.busy())speechStatus();}
    private void browse(Map<String,Object> body){
        if(!RemoteCommands.confirm("Import a text-only Wikipedia article? Oxygen will make an external request and add a note if it is not already present."))return;
        commands.submit("/v1/wikipedia/open",body,r->openActivity.accept(s(r,"activity_id")));
    }
    private void importMarkdown(){
        var chooser=new FileChooser();chooser.setTitle("Choose a local Markdown file");chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Markdown","*.md","*.MD"));
        var file=chooser.showOpenDialog(getScene().getWindow());if(file==null)return;
        var dialog=new TextInputDialog("Imported/"+file.getName());dialog.setHeaderText("New relative vault path · existing notes are never replaced");
        var path=dialog.showAndWait();if(path.isEmpty())return;importing=true;controls();
        io.execute(()->{try{var body=RemoteImport.markdown(file.toPath(),path.get());Platform.runLater(()->{
            if(disposed)return;importing=false;controls();
            if(RemoteCommands.confirm("Upload "+file.getName()+" into "+path.get()+"? Only this file's text is sent."))
                commands.submit("PUT","/v1/note",body,row->{notesChanged.run();openNote.accept(s(row,"path"));});});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){importing=false;status.setText("Import unavailable: "+ex.getMessage());controls();}});}});
    }
    boolean mayClose(){return !importing&&commands.mayClose()&&discardDraft();}
    void dispose(){disposed=true;commands.dispose();}
}
