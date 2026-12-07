package chatterbox;

import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.control.*;

/** One explicit write at a time per view; ambiguous retries retain the exact command. */
final class RemoteCommands {
    private final OxygenClient client;private final Executor io;private final Label status;private final Runnable changed;
    private OxygenClient.Command pending;private Consumer<Map<String,Object>> callback;private boolean busy,disposed,uncertain;
    RemoteCommands(OxygenClient client,Executor io,Label status,Runnable changed){this.client=client;this.io=io;this.status=status;this.changed=changed;}
    boolean busy(){return busy;}
    boolean unresolved(){return pending!=null;}
    boolean blocked(){return busy||pending!=null;}
    boolean mayClose(){return !busy&&(pending==null||confirm("Discard unresolved command retry information? This does not cancel server work."));}
    static boolean confirm(String text){return new Alert(Alert.AlertType.CONFIRMATION,text,ButtonType.OK,ButtonType.CANCEL).showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK;}
    void dispose(){disposed=true;}
    void submit(String route,Map<String,Object> body,Consumer<Map<String,Object>> result){submit("POST",route,body,result);}
    void submit(String method,String route,Map<String,Object> body,Consumer<Map<String,Object>> result){
        if(blocked())return;
        try{pending=OxygenClient.Command.create(method,route,body);uncertain=false;callback=result;retry();}
        catch(IllegalArgumentException ex){status.setText("Invalid command");}
    }
    void retry(){
        if(busy||pending==null)return;var command=pending;busy=true;status.setText("Sending "+command.route()+"…");changed.run();
        io.execute(()->{
            try{var result=client.send(command);
                if(command.route().equals("/v1/chat/correction/approve"))RemoteChatData.validateCorrectionReceipt(command,result);
                Platform.runLater(()->{if(disposed)return;busy=false;pending=null;status.setText("Accepted by Oxygen");var next=callback;callback=null;changed.run();if(next!=null)next.accept(result);});}
            catch(KnowledgeDispatch.Refused ex){Platform.runLater(()->{if(disposed)return;busy=false;
                if(!uncertain){pending=null;callback=null;status.setText(ex.getMessage());}
                else status.setText("Earlier outcome unconfirmed · "+ex.getMessage());
                changed.run();});}
            catch(OxygenClient.Failure ex){Platform.runLater(()->{if(disposed)return;busy=false;
                // Known rejections are not ambiguous. A prepared receipt or server failure is.
                if(!uncertain&&ex.status>=400&&ex.status<500&&!Set.of("outcome_unknown","invalid_response","vault_identity_changed").contains(ex.code)){pending=null;callback=null;status.setText("Rejected: "+ex.code);}
                else{uncertain=true;status.setText("Unconfirmed: "+ex.code+" · retry same command or inspect state");}
                changed.run();});}
            catch(Exception ex){Platform.runLater(()->{if(disposed)return;busy=false;uncertain=true;status.setText("Outcome unconfirmed · retry same command or inspect state");changed.run();});}
        });
    }
    void abandon(){if(!busy&&pending!=null&&confirm("Abandon retry? Server work may have taken effect. This is not cancellation.")){pending=null;callback=null;status.setText("Retry abandoned; inspect server state");changed.run();}}
}
