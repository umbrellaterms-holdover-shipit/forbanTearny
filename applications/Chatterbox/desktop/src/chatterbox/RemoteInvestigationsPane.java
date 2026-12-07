package chatterbox;

import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.*;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import static chatterbox.Json.*;

final class RemoteInvestigationsPane extends BorderPane {
    private final OxygenClient client;private final Executor io;private final Consumer<String> openNote,openActivity;private final Supplier<List<String>> openNotes;
    private final ComboBox<String> mode=new ComboBox<>(),scope=new ComboBox<>();
    private final TextField folder=new TextField(),model=new TextField(),rounds=new TextField("3");
    private final TextArea objective=new TextArea(),anchors=new TextArea();
    private final ListView<Row> history=new ListView<>();private final ListView<String> reports=new ListView<>();
    private final Label status=new Label(),summary=new Label();
    private final Button start=new Button("Start inquiry"),useTabs=new Button("Use open notes"),refresh=new Button("Refresh"),more=new Button("More"),
        resume=new Button("Resume"),cancel=new Button("Cancel"),inspect=new Button("Activity"),open=new Button("Open report"),promote=new Button("Promote question"),
        retry=new Button("Retry command"),abandon=new Button("Abandon retry");
    private final RemoteCommands commands;private boolean disposed,loading,inspecting,olderPages;private int offset;private long detailTicket;private String desired="";
    record Row(String id,String mode,String state,int completed,int total,boolean resumable){@Override public String toString(){return mode+" · "+state+" · "+completed+"/"+total;}}
    RemoteInvestigationsPane(OxygenClient client,Executor io,Supplier<List<String>> openNotes,Consumer<String> openNote,Consumer<String> openActivity){
        this.client=client;this.io=io;this.openNotes=openNotes;this.openNote=openNote;this.openActivity=openActivity;commands=new RemoteCommands(client,io,status,this::controls);
        getProperties().put("workspace.title","Investigations");
        mode.getItems().setAll("DIRECTED_WANDER","OPEN_TABS","NOTICING","COMPLIMENTS","ARCHITECTURE","DOCUMENTATION");mode.setValue("DIRECTED_WANDER");
        scope.getItems().setAll("OPEN_TABS","VAULT_FOLDER","WHOLE_VAULT");scope.setValue("WHOLE_VAULT");
        folder.setPromptText("Relative vault folder");model.setPromptText("Model ID");rounds.setPrefColumnCount(3);objective.setPromptText("Objective (optional)");objective.setPrefRowCount(3);
        anchors.setPromptText("Exact note paths, one per line");anchors.setPrefRowCount(3);
        var form=new VBox(5,new FlowPane(6,5,new Label("Mode"),mode,new Label("Scope"),scope,folder),objective,new FlowPane(6,5,model,new Label("Rounds"),rounds,useTabs),anchors,start);
        setTop(new VBox(5,form,new FlowPane(6,5,refresh,more,resume,cancel,inspect,open,promote,retry,abandon),summary,status));
        setCenter(new SplitPane(history,reports));
        scope.valueProperty().addListener((o,a,b)->controls());history.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{reports.getItems().clear();if(b!=null)loadDetail(b.id());else{detailTicket++;inspecting=false;}controls();});
        reports.getSelectionModel().selectedItemProperty().addListener((o,a,b)->controls());
        useTabs.setOnAction(e->anchors.setText(String.join("\n",openNotes.get().stream().limit(32).toList())));
        start.setOnAction(e->start());refresh.setOnAction(e->load(true));more.setOnAction(e->load(false));
        resume.setOnAction(e->{var r=selected();if(r!=null&&RemoteCommands.confirm("Resume inquiry? May use provider credits."))commands.submit("/v1/investigation/resume",obj("id",r.id()),v->select(s(v,"activity_id")));});
        cancel.setOnAction(e->{var r=selected();if(r!=null&&RemoteCommands.confirm("Cancel inquiry activity?"))commands.submit("/v1/activity/cancel",obj("id",r.id()),v->load(true));});
        inspect.setOnAction(e->{var r=selected();if(r!=null)openActivity.accept(r.id());});
        open.setOnAction(e->{var path=reports.getSelectionModel().getSelectedItem();if(path!=null)openNote.accept(path);});
        promote.setOnAction(e->{var r=selected();var path=reports.getSelectionModel().getSelectedItem();if(r!=null&&path!=null&&RemoteCommands.confirm("Promote the question from this report into the shared catalog?"))commands.submit("/v1/investigation/promote",obj("id",r.id(),"report",path),v->loadDetail(r.id()));});
        retry.setOnAction(e->commands.retry());abandon.setOnAction(e->commands.abandon());controls();load(true);
        io.execute(()->{try{String value=RemoteChatData.model(client);Platform.runLater(()->{if(!disposed&&model.getText().isBlank())model.setText(value);});}catch(Exception ignored){}});
    }
    private Row selected(){return history.getSelectionModel().getSelectedItem();}
    private void controls(){
        boolean blocked=commands.blocked();var r=selected();folder.setDisable(blocked||!scope.getValue().equals("VAULT_FOLDER"));start.setDisable(blocked);
        for(var node:List.of(mode,scope,model,rounds,objective,anchors,useTabs))node.setDisable(blocked);
        resume.setDisable(blocked||r==null||!r.resumable());cancel.setDisable(blocked||r==null||!Set.of("queued","running").contains(r.state()));inspect.setDisable(r==null);
        open.setDisable(reports.getSelectionModel().getSelectedItem()==null);promote.setDisable(blocked||r==null||open.isDisabled());
        retry.setDisable(commands.busy()||!commands.unresolved());abandon.setDisable(retry.isDisabled());refresh.setDisable(loading);
    }
    private void start(){
        try{
            int n=Integer.parseInt(rounds.getText().strip());var paths=anchors.getText().lines().map(String::strip).filter(s->!s.isEmpty()).distinct().toList();
            if(n<1||n>8||objective.getText().length()>2000||model.getText().isBlank()||paths.size()>32||scope.getValue().equals("OPEN_TABS")&&paths.isEmpty()||
                scope.getValue().equals("VAULT_FOLDER")&&folder.getText().isBlank())throw new IllegalArgumentException();
            var body=obj("mode",mode.getValue(),"scope",scope.getValue(),"folder",scope.getValue().equals("VAULT_FOLDER")?folder.getText().strip():"",
                "objective",objective.getText(),"anchors",paths,"rounds",n,"model",model.getText().strip());
            if(RemoteCommands.confirm("Start independent inquiry with up to "+n+" rounds? May use configured provider credits."))commands.submit("/v1/investigation/start",body,r->select(s(r,"activity_id")));
        }catch(IllegalArgumentException ex){status.setText("Check scope, anchors, model and 1–8 rounds");}
    }
    private void select(String id){desired=id;load(true);}
    private void load(boolean reset){
        if(disposed||loading)return;loading=true;if(reset)olderPages=false;else olderPages=true;controls();more.setDisable(true);
        int at=reset?0:offset;String pick=desired.isBlank()?(selected()==null?"":selected().id()):desired;
        io.execute(()->{try{var page=client.get("/v1/investigations",Map.of("offset",at,"limit",100));var values=new ArrayList<Row>();
            for(Object raw:list(page.get("items"))){var r=map(raw);values.add(new Row(s(r,"id"),s(r,"mode"),s(r,"state"),n(r,"completed",0),n(r,"total",0),b(r,"resumable")));}
            Platform.runLater(()->{if(disposed)return;loading=false;if(reset){if(!history.getItems().equals(values))history.getItems().setAll(values);}else history.getItems().addAll(values);
                offset=n(page,"next_offset",at+values.size());more.setDisable(page.get("next_offset")==null);summary.setText(n(page,"total",0)+" investigations");
                for(var row:history.getItems())if(row.id().equals(pick)){history.getSelectionModel().select(row);desired="";break;}controls();});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){loading=false;summary.setText("Investigation history unavailable");controls();}});}});
    }
    private void loadDetail(String id){
        long ticket=++detailTicket;inspecting=true;
        io.execute(()->{try{var row=client.get("/v1/investigation",Map.of("id",id));var paths=list(row.get("reports")).stream().map(Object::toString).toList();
            Platform.runLater(()->{if(!disposed&&ticket==detailTicket){inspecting=false;if(!reports.getItems().equals(paths))reports.getItems().setAll(paths);controls();}});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed&&ticket==detailTicket){inspecting=false;summary.setText("Report list unavailable");controls();}});}});
    }
    void tick(){if(loading||inspecting||commands.busy())return;if(!olderPages)load(true);else if(selected()!=null)loadDetail(selected().id());}
    boolean mayClose(){return commands.mayClose();}
    void dispose(){disposed=true;commands.dispose();}
}
