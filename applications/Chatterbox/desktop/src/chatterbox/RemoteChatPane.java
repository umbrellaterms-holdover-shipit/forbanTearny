package chatterbox;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import static chatterbox.Json.*;

/** One conversation per tab. Generation is never owned by a tab. */
final class RemoteChatPane extends BorderPane {
    private final OxygenClient client;private final Executor io;private final String id;private final Consumer<String> openNote,openActivity;
    private final ExecutorService reader=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"chat-observer");t.setDaemon(true);return t;});
    private final ListView<RemoteChatData.Message> messages=new ListView<>();
    private final ListView<RemoteChatData.Attachment> attachments=new ListView<>();
    private final TextArea transcript=new TextArea(),prompt=new TextArea(),partial=new TextArea();
    private final TextField model=new TextField();
    private final Label title=new Label("Conversation"),status=new Label(),info=new Label(),focus=new Label();
    private final CheckBox archive=new CheckBox("Archive navigation");
    private final Button send=new Button("Send"),cancel=new Button("Cancel generation"),older=new Button("Older"),latest=new Button("Latest"),
        attach=new Button("Attach passage"),remove=new Button("Remove attachment"),inspect=new Button("Read message"),evidence=new Button("Stored attachments"),
        applyArchive=new Button("Apply archive setting"),clearFocus=new Button("Clear Discuss focus"),openFocus=new Button("Open source"),activity=new Button("Activity"),
        retry=new Button("Retry command"),abandon=new Button("Abandon retry"),correction=new Button("Review proposed correction");
    private final RemoteCommands commands;
    private RemoteChatData.Page page;private Integer offset;private boolean disposed,polling,adding,archiveTouched,installingArchive,awaitingAdmission;
    private long lastPoll,commandEpoch;
    private boolean refreshAfterPoll,reviewing;
    RemoteChatPane(OxygenClient client,Executor io,String id,Consumer<String> openNote,Consumer<String> openActivity){
        this.client=client;this.io=io;this.id=id;this.openNote=openNote;this.openActivity=openActivity;commands=new RemoteCommands(client,io,status,this::controls);
        getProperties().put("workspace.title","Chat "+id.substring(0,8));
        transcript.setEditable(false);transcript.setWrapText(true);partial.setEditable(false);partial.setWrapText(true);partial.setPrefRowCount(3);prompt.setWrapText(true);prompt.setPrefRowCount(4);
        model.setPromptText("Model identifier");model.setPrefColumnCount(22);attachments.setPrefHeight(84);
        var split=new SplitPane(messages,transcript);split.setDividerPositions(.35);setCenter(split);
        setTop(new VBox(5,title,info,new FlowPane(6,5,older,latest,inspect,evidence,activity),new FlowPane(6,5,archive,applyArchive,clearFocus,openFocus,correction),focus));
        var bottom=new VBox(5,new Label("Live response (preview)"),partial,new FlowPane(6,5,new Label("Model"),model,attach,remove),attachments,prompt,
            new FlowPane(6,5,send,cancel,retry,abandon),status);setBottom(bottom);
        messages.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{transcript.setText(b==null?"":b.text());controls();});
        attachments.getSelectionModel().selectedItemProperty().addListener((o,a,b)->controls());
        archive.selectedProperty().addListener((o,a,b)->{if(!installingArchive)archiveTouched=true;controls();});
        prompt.textProperty().addListener((o,a,b)->controls());model.textProperty().addListener((o,a,b)->controls());
        send.setOnAction(e->send());cancel.setOnAction(e->{if(page!=null&&page.active()&&RemoteCommands.confirm("Request cancellation of this generation?"))commands.submit("/v1/activity/cancel",obj("id",page.activity()),r->poll(true));});
        older.setOnAction(e->{if(page!=null){offset=Math.max(0,page.offset()-30);poll(true);}});latest.setOnAction(e->{offset=null;poll(true);});
        attach.setOnAction(e->attach());remove.setOnAction(e->attachments.getItems().remove(attachments.getSelectionModel().getSelectedItem()));
        inspect.setOnAction(e->read(false));evidence.setOnAction(e->read(true));
        applyArchive.setOnAction(e->commands.submit("/v1/chat/context",obj("id",id,"archive_enabled",archive.isSelected()),r->{commandEpoch++;archiveTouched=false;poll(true);}));
        clearFocus.setOnAction(e->commands.submit("/v1/chat/context",obj("id",id,"discussion",null),r->{commandEpoch++;poll(true);}));
        openFocus.setOnAction(e->{if(page!=null&&!page.discussion().isBlank())openNote.accept(page.discussion());});
        correction.setOnAction(e->reviewCorrection());
        activity.setOnAction(e->{if(page!=null&&page.active())openActivity.accept(page.activity());});
        retry.setOnAction(e->commands.retry());abandon.setOnAction(e->{commands.abandon();controls();});controls();
        reader.submit(()->{try{String configured=RemoteChatData.model(client);Platform.runLater(()->{if(!disposed&&model.getText().isBlank())model.setText(configured);});}catch(Exception ignored){}});
        poll(true);
    }
    private void controls(){
        boolean blocked=commands.blocked(),active=page!=null&&page.active(),ready=page!=null&&!active&&!awaitingAdmission&&!blocked;
        prompt.setEditable(!blocked);model.setDisable(blocked);send.setDisable(!ready||prompt.getText().isBlank()||model.getText().isBlank()||archiveTouched||adding);
        cancel.setDisable(blocked||!active);attach.setDisable(blocked||adding||attachments.getItems().size()>=8);remove.setDisable(blocked||adding||attachments.getSelectionModel().getSelectedItem()==null);
        archive.setDisable(!ready);applyArchive.setDisable(!ready||!archiveTouched);clearFocus.setDisable(!ready||page.discussion().isBlank());openFocus.setDisable(page==null||page.discussion().isBlank());activity.setDisable(!active);
        correction.setDisable(!ready||reviewing||!page.discussion().startsWith("Investigations/Activities/"));
        older.setDisable(polling||page==null||page.offset()==0);latest.setDisable(polling||offset==null);
        var msg=messages.getSelectionModel().getSelectedItem();inspect.setDisable(msg==null);evidence.setDisable(msg==null||msg.attachments().isEmpty());
        retry.setDisable(commands.busy()||!commands.unresolved());abandon.setDisable(retry.isDisabled());
    }
    void tick(){if(System.nanoTime()-lastPoll>=2_000_000_000L)poll(false);}
    private void poll(boolean force){
        if(disposed)return;if(polling){if(force)refreshAfterPoll=true;return;}
        polling=true;lastPoll=System.nanoTime();controls();Integer at=offset;long observed=commandEpoch;
        reader.submit(()->{try{var result=RemoteChatData.page(client,id,at);
            Platform.runLater(()->{if(disposed)return;polling=false;if(observed!=commandEpoch||refreshAfterPoll){refreshAfterPoll=false;poll(true);return;}page=result;awaitingAdmission=false;
                title.setText(result.title());info.setText("Messages "+result.offset()+"–"+(result.offset()+result.messages().size())+" of "+result.total()+(result.active()?" · generating":""));
                focus.setText(result.discussion().isBlank()?"No Discuss source":"Discuss: "+result.discussion());
                if(!archiveTouched){installingArchive=true;archive.setSelected(result.archive());installingArchive=false;}
                var old=messages.getSelectionModel().getSelectedItem();String selected=old==null?"":old.id();
                if(!messages.getItems().equals(result.messages())){
                    messages.getItems().setAll(result.messages());
                    for(var msg:result.messages())if(msg.id().equals(selected)){messages.getSelectionModel().select(msg);break;}
                    if(messages.getSelectionModel().getSelectedItem()==null&&!result.messages().isEmpty())messages.getSelectionModel().selectLast();
                }
                if(!partial.getText().equals(result.partial()))partial.setText(result.partial());controls();});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){polling=false;if(refreshAfterPoll){refreshAfterPoll=false;poll(true);return;}info.setText("Conversation unavailable · retrying");controls();}});}});
    }
    private void send(){
        try{
            var body=RemoteChatData.send(id,prompt.getText(),model.getText().strip(),List.copyOf(attachments.getItems()));
            commands.submit("/v1/chat/send",body,row->{commandEpoch++;awaitingAdmission=true;prompt.clear();attachments.getItems().clear();offset=null;poll(true);controls();});
        }catch(IllegalArgumentException ex){status.setText(ex.getMessage());}
    }
    private boolean correctionReady(String report){
        return !disposed&&!commands.blocked()&&!awaitingAdmission&&page!=null&&!page.active()&&page.discussion().equals(report)&&report.startsWith("Investigations/Activities/");
    }
    private void reviewCorrection(){
        if(reviewing||page==null||!correctionReady(page.discussion()))return;
        String report=page.discussion();var input=new TextInputDialog("");
        input.setTitle("Review proposed correction");input.setHeaderText("Exact proposal journal ID from the challenge activity result");
        var chosen=input.showAndWait();if(chosen.isEmpty())return;
        String proposal=chosen.get().strip();if(!RemoteChatData.proposalId(proposal)){status.setText("Invalid proposal journal ID");return;}
        if(!correctionReady(report))return;reviewing=true;controls();
        reader.submit(()->{try{var review=RemoteChatData.correction(client,id,proposal,report);
            Platform.runLater(()->{
                if(disposed)return;
                try{
                    if(!correctionReady(report))return;
                    var area=new TextArea(review.display());area.setEditable(false);area.setWrapText(true);area.setPrefSize(760,540);
                    var dialog=new Dialog<ButtonType>();dialog.setTitle("Exact proposed correction");dialog.getDialogPane().setContent(area);
                    var approve=new ButtonType("Approve exact correction",ButtonBar.ButtonData.OK_DONE);
                    dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                    if(review.state().equals("missing"))dialog.getDialogPane().getButtonTypes().add(approve);
                    if(dialog.showAndWait().orElse(ButtonType.CLOSE)!=approve||!correctionReady(report))return;
                    if(!RemoteCommands.confirm("Apply this exact replacement to "+review.path()+"? Oxygen will revalidate evidence and journal the edit.")||!correctionReady(report))return;
                    commands.submit("/v1/chat/correction/approve",review.approval(),row->{
                        commandEpoch++;status.setText("Historical correction receipt confirmed · "+s(row,"mutation_id")+". Inspect current source separately.");poll(true);
                    });
                }catch(Exception ex){status.setText("Correction review unavailable");}
                finally{reviewing=false;controls();}
            });
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){reviewing=false;status.setText("Correction review unavailable or stale");controls();}});}});
    }
    private void attach(){
        var pathDialog=new TextInputDialog("");pathDialog.setHeaderText("Exact relative Markdown path");var path=pathDialog.showAndWait();if(path.isEmpty()||path.get().isBlank())return;
        var range=new TextInputDialog("0,4000");range.setHeaderText("Start offset, maximum characters (UTF-16; up to 18000)");var chosen=range.showAndWait();if(chosen.isEmpty())return;
        try{
            String[] values=chosen.get().split(",");if(values.length!=2)throw new NumberFormatException();
            int start=Integer.parseInt(values[0].strip()),limit=Integer.parseInt(values[1].strip());
            if(start<0||limit<1||limit>18000)throw new NumberFormatException();adding=true;controls();
            reader.submit(()->{try{var a=RemoteChatData.attachment(client,path.get(),start,limit);
                Platform.runLater(()->{if(disposed)return;adding=false;
                    if(attachments.getItems().stream().mapToInt(RemoteChatData.Attachment::length).sum()+a.length()>32000){status.setText("Attachment total exceeds 32000 characters");controls();return;}
                    var preview=new TextArea(a.preview());preview.setEditable(false);preview.setWrapText(true);preview.setPrefSize(640,350);
                    var dialog=new Dialog<ButtonType>();dialog.setTitle(a.toString());dialog.getDialogPane().setContent(preview);dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
                    if(dialog.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK)attachments.getItems().add(a);controls();});
            }catch(Exception ex){Platform.runLater(()->{if(!disposed){adding=false;status.setText("Attachment unavailable");controls();}});}});
        }catch(NumberFormatException ex){status.setText("Use start,limit with limit 1–18000");}
    }
    private void read(boolean attached){
        var msg=messages.getSelectionModel().getSelectedItem();if(msg==null)return;
        int index=0;
        if(attached){
            var labels=new ArrayList<String>();for(int i=0;i<msg.attachments().size();i++)labels.add(i+": "+s(msg.attachments().get(i),"path"));
            var choose=new ChoiceDialog<>(labels.getFirst(),labels);choose.setHeaderText("Stored evidence attachment");
            var result=choose.showAndWait();if(result.isEmpty())return;index=labels.indexOf(result.get());
        }
        final int attachment=index;
        var query=obj("id",id,"message",msg.id(),"offset",0,"limit",18000);if(attached)query.put("index",attachment);
        reader.submit(()->{try{var row=client.get(attached?"/v1/chat/attachment":"/v1/chat/message",query);
            Platform.runLater(()->{if(disposed)return;var area=new TextArea(s(row,"text"));area.setEditable(false);area.setWrapText(true);area.setPrefSize(680,480);
                var dialog=new Dialog<Void>();dialog.setTitle((attached?s(row,"path"):msg.role())+" · first passage "+n(row,"end",0)+" of "+n(row,"total",0));
                dialog.getDialogPane().setContent(area);dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);dialog.show();});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed)status.setText("Stored passage unavailable");});}});
    }
    boolean mayClose(){return commands.mayClose()&&(prompt.getText().isBlank()&&attachments.getItems().isEmpty()||RemoteCommands.confirm("Discard this unsent chat draft and attachments? Generation on Oxygen continues."));}
    void dispose(){disposed=true;commands.dispose();reader.shutdownNow();}
}
