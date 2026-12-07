package chatterbox;

import java.util.*;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import static chatterbox.Json.*;

/** Explicit unattended authorization and safe machine setting inspection. */
final class RemoteOperationsPane extends BorderPane {
    private final OxygenClient client;private final Executor io;
    private final Label state=new Label(),status=new Label(),budget=new Label();
    private final TextArea settings=new TextArea();
    private final TextField dollars=new TextField(),requests=new TextField(),minutes=new TextField();
    private final Map<String,CheckBox> tasks=new LinkedHashMap<>();
    private final Button arm=new Button("Authorize unattended work"),pause=new Button("Disarm unattended"),pauseAll=new Button("Pause Oxygen"),resume=new Button("Resume Oxygen"),
        refresh=new Button("Refresh"),retry=new Button("Retry command"),abandon=new Button("Abandon retry");
    private final RemoteCommands commands;private boolean disposed,loading,initialized,armed,installing,touched,ready;
    RemoteOperationsPane(OxygenClient client,Executor io){
        this.client=client;this.io=io;commands=new RemoteCommands(client,io,status,this::controls);getProperties().put("workspace.title","Settings & operations");
        settings.setEditable(false);settings.setWrapText(true);settings.setPrefRowCount(12);budget.setWrapText(true);status.setWrapText(true);
        dollars.setPrefColumnCount(6);requests.setPrefColumnCount(6);minutes.setPrefColumnCount(5);
        for(String task:List.of("WANDER","ANTS","CURIOSITY","CLEANUP")){var box=new CheckBox(task);tasks.put(task,box);box.selectedProperty().addListener((o,a,b)->{if(!installing)touched=true;});}
        for(var field:List.of(dollars,requests,minutes))field.textProperty().addListener((o,a,b)->{if(!installing)touched=true;});
        var taskRow=new FlowPane(7,5);taskRow.getChildren().addAll(tasks.values());
        var content=new VBox(8,state,new FlowPane(6,5,pauseAll,resume,refresh),new Label("Effective machine settings (read-only over HTTP)"),settings,
            new Label("Unattended rotation · independent of this client"),budget,
            new FlowPane(6,5,new Label("Monthly USD allowance"),dollars,new Label("Request allowance"),requests,new Label("Minutes"),minutes),taskRow,
            new Label("Authorization is explicit. Unknown charges remain reserved; manual work is not covered by this unattended budget."),
            new FlowPane(6,5,arm,pause,retry,abandon),status);var scroll=new ScrollPane(content);scroll.setFitToWidth(true);setCenter(scroll);
        arm.setOnAction(e->arm());pause.setOnAction(e->commands.submit("/v1/unattended/pause",obj(),r->load()));
        pauseAll.setOnAction(e->{if(RemoteCommands.confirm("Pause Oxygen and request cancellation of active work?"))commands.submit("/v1/runtime/pause",obj(),r->load());});
        resume.setOnAction(e->commands.submit("/v1/runtime/resume",obj(),r->load()));
        refresh.setOnAction(e->load());retry.setOnAction(e->commands.retry());abandon.setOnAction(e->commands.abandon());controls();load();
    }
    private void controls(){
        boolean blocked=commands.blocked()||loading;
        arm.setDisable(blocked||!initialized||armed||!ready);pause.setDisable(blocked||!initialized||!armed);
        pauseAll.setDisable(blocked||!initialized||!ready);resume.setDisable(blocked||!initialized||ready);
        for(var field:List.of(dollars,requests,minutes))field.setDisable(blocked||armed);
        for(var task:tasks.values())task.setDisable(blocked||armed);
        refresh.setDisable(loading);retry.setDisable(commands.busy()||!commands.unresolved());abandon.setDisable(retry.isDisabled());
    }
    private void arm(){
        try{
            double usd=Double.parseDouble(dollars.getText().strip());int calls=Integer.parseInt(requests.getText().strip()),interval=Integer.parseInt(minutes.getText().strip());
            var chosen=tasks.entrySet().stream().filter(e->e.getValue().isSelected()).map(Map.Entry::getKey).toList();
            if(!Double.isFinite(usd)||usd<=0||usd>1000||calls<1||calls>100000||interval<1||interval>1440||chosen.isEmpty())throw new IllegalArgumentException();
            if(RemoteCommands.confirm("Authorize "+String.join(", ",chosen)+" every "+interval+" minutes with monthly allowance $"+usd+" and "+calls+" requests? This continues after disconnect."))
                commands.submit("/v1/unattended/arm",obj("monthly_usd",usd,"monthly_requests",calls,"minutes",interval,"tasks",chosen),r->{touched=false;load();});
        }catch(IllegalArgumentException ex){status.setText("Choose tasks, positive USD ≤1000, 1–100000 requests, 1–1440 minutes");}
    }
    void tick(){if(!commands.blocked())load();}
    private void load(){
        if(disposed||loading||commands.blocked())return;loading=true;controls();
        io.execute(()->{try{
            var runtime=client.get("/v1/status");var config=client.get("/v1/settings");var work=client.get("/v1/unattended");var usage=map(work.get("budget"));
            Platform.runLater(()->{if(disposed)return;loading=false;initialized=true;ready=s(runtime,"state").equals("ready");armed=b(work,"armed");
                state.setText("Runtime: "+s(runtime,"state")+" · "+n(runtime,"activities_running",0)+" running · "+n(runtime,"activities_queued",0)+" queued");
                var lines=new ArrayList<String>();for(var e:map(config.get("settings")).entrySet())lines.add(e.getKey()+" = "+e.getValue());
                lines.add("Effective workers = "+runtime.get("activity_workers"));lines.add("Effective admission capacity = "+runtime.get("activity_capacity"));lines.add("Effective inference concurrency = "+runtime.get("inference_concurrency"));
                lines.add("Model configured = "+config.get("model_configured"));lines.add("Change machine settings in oxygen.json with backend stopped; restart to apply.");
                String output=String.join("\n",lines);if(!settings.getText().equals(output))settings.setText(output);
                budget.setText((armed?"Authorized":"Disarmed")+" · active: "+s(work,"active")+" · next due: "+s(work,"due")+"\n"+s(usage,"month")+" · charged $"+usage.get("charged")+" · reserved $"+usage.get("reserved")+" · requests "+usage.get("requests")+" · uncertain "+usage.get("uncertain"));
                if(!touched||armed){var saved=map(work.get("settings"));installing=true;dollars.setText(String.valueOf(saved.get("monthly_usd")));requests.setText(String.valueOf(saved.get("monthly_requests")));minutes.setText(String.valueOf(saved.get("minutes")));
                    for(var e:tasks.entrySet())e.getValue().setSelected(list(saved.get("tasks")).contains(e.getKey()));installing=false;touched=false;}
                controls();});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){loading=false;state.setText("Runtime state unavailable");initialized=false;controls();}});}});
    }
    boolean mayClose(){return commands.mayClose()&&(!touched||RemoteCommands.confirm("Discard unapplied unattended allowance changes? Current authorization is unchanged."));}
    void dispose(){disposed=true;commands.dispose();}
}
