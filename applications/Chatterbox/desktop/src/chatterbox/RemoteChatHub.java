package chatterbox;

import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import static chatterbox.Json.*;

final class RemoteChatHub extends BorderPane {
    private final OxygenClient client;private final Executor io;private final Consumer<String> open;
    private final ListView<Row> listView=new ListView<>();private final Label status=new Label(),summary=new Label();
    private final Button create=new Button("New chat"),refresh=new Button("Refresh"),more=new Button("More"),retry=new Button("Retry"),abandon=new Button("Abandon retry");
    private final RemoteCommands commands;private int offset;private boolean disposed,loading;
    record Row(String id,String title){@Override public String toString(){return title;}}
    RemoteChatHub(OxygenClient client,Executor io,Consumer<String> open){
        this.client=client;this.io=io;this.open=open;commands=new RemoteCommands(client,io,status,this::controls);
        getProperties().put("workspace.title","Chats");setTop(new VBox(5,new FlowPane(6,5,create,refresh,more,retry,abandon),summary,status));setCenter(listView);
        create.setOnAction(e->create(null));refresh.setOnAction(e->load(true));more.setOnAction(e->load(false));retry.setOnAction(e->commands.retry());abandon.setOnAction(e->commands.abandon());
        listView.setOnMouseClicked(e->{if(e.getClickCount()==2)openSelected();});
        listView.setOnKeyPressed(e->{if(e.getCode()==javafx.scene.input.KeyCode.ENTER)openSelected();});controls();load(true);
    }
    private void openSelected(){var row=listView.getSelectionModel().getSelectedItem();if(row!=null)open.accept(row.id());}
    void create(Map<String,Object> focus){
        if(commands.blocked()){status.setText("Resolve existing command first");return;}
        commands.submit("/v1/chat/create",focus==null?obj():obj("archive_enabled",true,"discussion",focus),row->{open.accept(s(row,"id"));load(true);});
    }
    private void controls(){create.setDisable(commands.blocked());retry.setDisable(commands.busy()||!commands.unresolved());abandon.setDisable(retry.isDisabled());refresh.setDisable(loading);}
    void load(boolean reset){
        if(loading||disposed)return;loading=true;controls();more.setDisable(true);int start=reset?0:offset;
        io.execute(()->{try{var page=client.get("/v1/chats",Map.of("offset",start,"limit",100));var rows=new ArrayList<Row>();
            for(Object raw:list(page.get("items"))){var row=map(raw);rows.add(new Row(s(row,"id"),s(row,"title","Chat")));}
            Platform.runLater(()->{if(disposed)return;loading=false;if(reset)listView.getItems().setAll(rows);else listView.getItems().addAll(rows);
                offset=n(page,"next_offset",start+rows.size());more.setDisable(page.get("next_offset")==null);summary.setText(n(page,"total",0)+" conversations");controls();});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){loading=false;summary.setText("Chat list unavailable");controls();}});}});
    }
    boolean mayClose(){return commands.mayClose();}
    void dispose(){disposed=true;commands.dispose();}
}
