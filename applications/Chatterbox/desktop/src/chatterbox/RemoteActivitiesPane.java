package chatterbox;

import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import static chatterbox.Json.*;

final class RemoteActivitiesPane extends BorderPane {
    private final OxygenClient client;private final Executor io;private final Consumer<String> openNote;
    private final ListView<Row> rows=new ListView<>();private final TextArea detail=new TextArea();
    private final Label status=new Label(),summary=new Label();
    private final Button refresh=new Button("Refresh"),more=new Button("More"),wander=new Button("Start Wander"),cancel=new Button("Cancel selected"),resume=new Button("Resume Wander"),
        retry=new Button("Retry command"),abandon=new Button("Abandon retry"),report=new Button("Open report");
    private final RemoteCommands commands;private boolean disposed,loading,inspecting,olderPages;private long listTicket,detailTicket;private int offset;private String reportPath="",desired="";
    record Row(String id,String kind,String state,String updated){@Override public String toString(){return kind+" · "+state+"\n"+id;}}
    RemoteActivitiesPane(OxygenClient client,Executor io,Consumer<String> openNote){
        this.client=client;this.io=io;this.openNote=openNote;commands=new RemoteCommands(client,io,status,this::controls);getProperties().put("workspace.title","Activities");
        detail.setEditable(false);detail.setWrapText(true);var split=new SplitPane(rows,detail);split.setDividerPositions(.36);setCenter(split);
        setTop(new VBox(5,new FlowPane(6,5,refresh,more,wander,cancel,resume,report,retry,abandon),summary,status));
        rows.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{reportPath="";controls();if(b!=null)inspect(b.id());else{detailTicket++;inspecting=false;detail.clear();}});
        refresh.setOnAction(e->load(true));more.setOnAction(e->load(false));
        wander.setOnAction(e->{var dialog=new TextInputDialog("");dialog.setTitle("Start independent Wander");dialog.setHeaderText("Optional starting note path; blank selects a random origin.\nMay use configured model credits.");
            dialog.showAndWait().ifPresent(path->commands.submit("/v1/wander/start",obj("origin",path.strip()),r->select(s(r,"activity_id"))));});
        cancel.setOnAction(e->{var row=rows.getSelectionModel().getSelectedItem();if(row!=null&&RemoteCommands.confirm("Request cancellation of "+row.kind()+"?"))commands.submit("/v1/activity/cancel",obj("id",row.id()),r->load(true));});
        resume.setOnAction(e->{var row=rows.getSelectionModel().getSelectedItem();if(row!=null&&RemoteCommands.confirm("Resume this Wander? May use configured model credits."))commands.submit("/v1/wander/resume",obj("id",row.id()),r->select(s(r,"activity_id")));});
        report.setOnAction(e->{if(!reportPath.isBlank())openNote.accept(reportPath);});retry.setOnAction(e->commands.retry());abandon.setOnAction(e->commands.abandon());controls();load(true);
    }
    private void controls(){
        var row=rows.getSelectionModel().getSelectedItem();boolean blocked=commands.blocked();
        wander.setDisable(blocked);cancel.setDisable(blocked||row==null||!Set.of("queued","running").contains(row.state()));
        resume.setDisable(blocked||row==null||!row.kind().equals("wander")||!Set.of("interrupted","canceled","failed").contains(row.state()));
        retry.setDisable(commands.busy()||!commands.unresolved());abandon.setDisable(retry.isDisabled());report.setDisable(reportPath.isBlank());refresh.setDisable(loading);
    }
    void select(String id){if(id.isBlank())return;desired=id;load(true);inspect(id);}
    private void load(boolean reset){
        if(disposed)return;if(reset)olderPages=false;else olderPages=true;long ticket=++listTicket;loading=true;controls();more.setDisable(true);
        int start=reset?0:offset;String selected=desired.isBlank()?(rows.getSelectionModel().getSelectedItem()==null?"":rows.getSelectionModel().getSelectedItem().id()):desired;
        io.execute(()->{try{var page=client.get("/v1/activities",Map.of("offset",start,"limit",100));var values=new ArrayList<Row>();
            for(Object item:list(page.get("items"))){var r=map(item);values.add(new Row(s(r,"id"),s(r,"kind"),s(r,"state"),s(r,"updated")));}
            Platform.runLater(()->{if(disposed||ticket!=listTicket)return;loading=false;if(reset){if(!rows.getItems().equals(values))rows.getItems().setAll(values);}else{var seen=new HashSet<String>();for(var item:rows.getItems())seen.add(item.id());for(var value:values)if(seen.add(value.id()))rows.getItems().add(value);}
                offset=n(page,"next_offset",start+values.size());more.setDisable(page.get("next_offset")==null);summary.setText(n(page,"total",values.size())+" activities");
                for(var value:rows.getItems())if(value.id().equals(selected)){rows.getSelectionModel().select(value);desired="";break;}controls();});}
        catch(Exception ex){Platform.runLater(()->{if(disposed||ticket!=listTicket)return;loading=false;summary.setText("Activity list unavailable");controls();});}});
    }
    private void inspect(String id){
        long ticket=++detailTicket;inspecting=true;detail.setText("Loading "+id+"…");reportPath="";controls();
        io.execute(()->{try{
            Map<String,Object> row;
            try{row=client.get("/v1/activity/detail",Map.of("id",id,"limit",50));}
            catch(OxygenClient.Failure ex){if(ex.status!=404)throw ex;row=obj("admission",client.get("/v1/activity",Map.of("id",id)));}
            var a=map(row.get("admission"));var d=a.get("detail") instanceof Map<?,?>?map(a.get("detail")):obj();
            var text=new StringBuilder(s(a,"kind")+" · "+s(a,"state")+"\n"+id+"\n");
            for(var entry:d.entrySet())text.append("\n").append(entry.getKey()).append(": ").append(entry.getValue());
            String path=s(d,"report");
            if(row.get("wander") instanceof Map<?,?>){var w=map(row.get("wander"));for(var e:w.entrySet())text.append("\n").append(e.getKey()).append(": ").append(e.getValue());path=s(w,"report",path);}
            if(row.get("accounting") instanceof Map<?,?>){var ac=map(row.get("accounting"));text.append("\n\nInference requests: ").append(ac.get("count")).append("\nKnown reported USD: ").append(ac.get("known_reported_usd")).append("\nUnknown requests: ").append(ac.get("unknown_requests")).append("\nPending requests: ").append(ac.get("pending_requests"));}
            if(row.get("agent_activity") instanceof Map<?,?>){var activity=map(row.get("agent_activity"));text.append("\n\nAgent activity\n").append(stringify(activity));}
            String found=path;String content=text.toString();Platform.runLater(()->{if(disposed||ticket!=detailTicket)return;inspecting=false;detail.setText(content);reportPath=found;controls();});
        }catch(Exception ex){Platform.runLater(()->{if(disposed||ticket!=detailTicket)return;inspecting=false;detail.setText("Activity detail unavailable");controls();});}});
    }
    void refreshVisible(){if(loading||inspecting||commands.busy())return;if(!olderPages)load(true);else{var selected=rows.getSelectionModel().getSelectedItem();if(selected!=null)inspect(selected.id());}}
    boolean mayClose(){return commands.mayClose();}
    void dispose(){disposed=true;commands.dispose();}
}
