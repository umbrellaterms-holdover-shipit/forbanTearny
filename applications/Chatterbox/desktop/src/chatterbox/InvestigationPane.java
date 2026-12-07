package chatterbox;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.*;
import static chatterbox.InvestigationPlan.*;

final class InvestigationPane extends BorderPane {
    private final InvestigationRunner runner;
    private final Engine engine;
    private final Supplier<List<String>> openPaths;
    private final Consumer<String> openNote;
    private final Consumer<Exception> error;
    private final ComboBox<Mode> mode=new ComboBox<>();
    private final ComboBox<Scope> scope=new ComboBox<>();
    private final ComboBox<String> model=new ComboBox<>();
    private final TextField folder=new TextField();
    private final TextArea objective=new TextArea();
    private final Spinner<Integer> rounds=new Spinner<>(1,8,5);
    private final Button start=new Button("Begin investigation"),stop=new Button("Stop"),chooseFolder=new Button("Choose code folder…"),open=new Button("Read report"),publish=new Button("Send candidate to Listen");
    private final Label status=new Label("Choose an operation and its source scope."),scopeInfo=new Label();
    private final Label runMessage=new Label("Select a run to see its status or failure reason.");
    private final Button details=new Button("Run details…"),resume=new Button("Resume inquiry");
    private final ListView<InvestigationRunner.RunInfo> history=new ListView<>();
    private final ListView<String> reports=new ListView<>();
    private final LinkedHashSet<String> extraAnchors=new LinkedHashSet<>();
    private boolean closed,loading;
    InvestigationPane(Engine engine,InvestigationRunner runner,Supplier<List<String>> openPaths,Consumer<String> openNote,Consumer<Exception> error){
        this.engine=engine;this.runner=runner;this.openPaths=openPaths;this.openNote=openNote;this.error=error;
        getStyleClass().add("chat-view");
        mode.getItems().setAll(Mode.values());mode.setValue(Mode.DIRECTED_WANDER);
        scope.getItems().setAll(Scope.values());scope.setValue(Scope.OPEN_TABS);
        model.setEditable(true);String configured=Json.s(engine.config,"model");model.getItems().setAll(engine.models.choices(configured).stream().map(ModelCatalog.Model::id).toList());model.setValue(configured);
        objective.setPromptText("What are we looking for? What would be interesting to notice?");objective.setWrapText(true);objective.setPrefRowCount(3);
        rounds.setEditable(false);rounds.setPrefWidth(80);
        folder.setPromptText("Relative vault folder");folder.setMaxWidth(Double.MAX_VALUE);
        chooseFolder.setOnAction(ev->{var chooser=new DirectoryChooser();chooser.setTitle("Choose a read-only source code folder");var selected=chooser.showDialog(getScene().getWindow());if(selected!=null)folder.setText(selected.getAbsolutePath());});
        scope.valueProperty().addListener((o,a,b)->{folder.clear();updateScope();});
        mode.valueProperty().addListener((o,a,b)->{if(b!=null&&b==Mode.OPEN_TABS)scope.setValue(Scope.OPEN_TABS);updateScope();});
        start.getStyleClass().add("primary-action");start.setOnAction(ev->begin());stop.setOnAction(ev->runner.cancel());
        Button refresh=new Button("Refresh history");refresh.setOnAction(ev->reload());
        Label title=new Label("Directed intelligence");title.getStyleClass().add("view-heading");
        status.setWrapText(true);scopeInfo.setWrapText(true);scopeInfo.getStyleClass().add("view-caption");
        VBox form=new VBox(8,title,new FlowPane(8,5,SettingsPane.help("Operation","Choose the investigation recipe and its intended type of finding."),mode,SettingsPane.help("Scope","Select which sources may be sent to the model. Open-document scope can follow connections beyond the tabs."),scope),new FlowPane(8,5,SettingsPane.help(folder,"The selected relative vault folder or explicit local source-code directory."),chooseFolder),scopeInfo,SettingsPane.help("Objective / audience","Describe what to investigate or the intended reader. Leave blank for the operation’s general objective."),objective,new FlowPane(8,5,SettingsPane.help("Model","Model used for all rounds in this investigation."),model,SettingsPane.help("Rounds","Maximum paid requests. Inquiries choose navigation, memory, publication or completion actions."),rounds),new FlowPane(8,5,start,stop,refresh),status);form.setPadding(new Insets(12));
        history.setPlaceholder(new Label("No investigations yet"));reports.setPlaceholder(new Label("Select an investigation"));
        runMessage.setWrapText(true);runMessage.setMaxWidth(Double.MAX_VALUE);runMessage.getStyleClass().add("view-caption");
        history.getSelectionModel().selectedItemProperty().addListener((o,a,b)->loadReports(b));
        history.setCellFactory(list->new ListCell<>(){@Override protected void updateItem(InvestigationRunner.RunInfo item,boolean empty){super.updateItem(item,empty);setText(empty||item==null?null:item.toString());setTooltip(empty||item==null?null:new Tooltip(item.message()));}});
        details.setOnAction(ev->showDetails());resume.setOnAction(ev->resumeInquiry());
        history.setOnMouseClicked(ev->{if(ev.getClickCount()==2&&ev.getTarget() instanceof javafx.scene.Node node){for(var n=node;n!=null;n=n.getParent())if(n instanceof ListCell<?> cell&&!cell.isEmpty()){showDetails();break;}}});
        history.setOnKeyPressed(ev->{if(ev.getCode()==javafx.scene.input.KeyCode.ENTER){showDetails();ev.consume();}});
        reports.getSelectionModel().selectedItemProperty().addListener((o,a,b)->buttons());
        reports.setOnMouseClicked(ev->{if(ev.getClickCount()==2)readReport();});
        open.setOnAction(ev->readReport());publish.setOnAction(ev->{
            var job=history.getSelectionModel().getSelectedItem();String path=reports.getSelectionModel().getSelectedItem();if(job==null||path==null)return;
            Alert confirm=new Alert(Alert.AlertType.CONFIRMATION,"Add this report's candidate question to the listening catalog, if it passes the local duplicate check?",ButtonType.OK,ButtonType.CANCEL);
            confirm.initOwner(getScene().getWindow());if(confirm.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
            try{runner.publishQuestion(job.id(),path);status.setText("Question added; speech rendering queued");}catch(Exception ex){error.accept(ex);}
        });
        VBox left=new VBox(6,new Label("Investigation history"),history,runMessage,new FlowPane(6,5,details,resume)),right=new VBox(6,new Label("Committed findings"),reports,new FlowPane(6,5,open,publish));VBox.setVgrow(history,Priority.ALWAYS);VBox.setVgrow(reports,Priority.ALWAYS);left.setPadding(new Insets(8));right.setPadding(new Insets(8));
        SplitPane split=new SplitPane(left,right);split.setDividerPositions(.42);
        ScrollPane controls=new ScrollPane(form);controls.setFitToWidth(true);controls.setPrefViewportHeight(330);
        setTop(controls);setCenter(split);
        updateScope();reload();buttons();
    }
    void prepare(Mode chosen,String goal,String anchor){
        if(runner.running())return;
        mode.setValue(chosen);scope.setValue(Scope.OPEN_TABS);objective.setText(goal==null?"":goal);
        extraAnchors.clear();if(anchor!=null&&!anchor.isBlank())extraAnchors.add(anchor);updateScope();
    }
    private List<String> anchors(){var paths=new LinkedHashSet<>(extraAnchors);paths.addAll(openPaths.get());return List.copyOf(paths);}
    private void updateScope(){
        Scope selected=scope.getValue();if(selected==null)return;
        boolean code=selected==Scope.CODE_FOLDER,usesFolder=selected==Scope.VAULT_FOLDER||code;
        folder.setVisible(usesFolder);folder.setManaged(usesFolder);folder.setEditable(!code);folder.setPromptText(code?"Selected local source folder":"Relative vault folder");
        chooseFolder.setVisible(code);chooseFolder.setManaged(code);
        scopeInfo.setText(switch(selected){
            case OPEN_TABS -> "Starts from "+anchors().size()+" open/explicit document paths, then explores linked notes and search matches throughout this vault. Uses saved files, not unsaved edits.";
            case VAULT_FOLDER -> "Only notes inside the specified relative folder. Empty means vault root.";
            case WHOLE_VAULT -> "Investigate the whole active vault, with bounded excerpts and candidate selections.";
            case CODE_FOLDER -> "Read-only source exploration inside a chosen local folder. No commands or code execution. Source excerpts may contain secrets; review the folder before authorizing.";
        });
    }
    private void begin(){
        if(!engine.aiConfigured()||Json.b(engine.config,"mock")){status.setText("Add an OpenRouter API key in Settings to run this investigation. Local exploration remains available.");return;}
        try{
            Scope selected=scope.getValue();String path=folder.getText();
            if(selected==Scope.VAULT_FOLDER)path=scopeFolder(path);
            if(selected==Scope.CODE_FOLDER)path=Path.of(path).toRealPath().toString();
            var plan=new Plan(mode.getValue(),selected,path,objective.getText(),selected==Scope.OPEN_TABS?anchors():List.of(),rounds.getValue(),model.getEditor().getText());
            Alert dialog=new Alert(Alert.AlertType.CONFIRMATION,"Send bounded excerpts from the chosen scope to OpenRouter using "+plan.model()+"? Up to "+plan.rounds()+" model requests; charges depend on actual tokens. Inquiries may finish without a report; published findings are saved in the vault. Source material is read-only.",ButtonType.OK,ButtonType.CANCEL);
            dialog.initOwner(getScene().getWindow());dialog.setHeaderText("Authorize "+plan.mode().label);
            if(dialog.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
            runner.start(plan,info->Platform.runLater(()->{if(!closed)progress(info);}));
            status.setText("Investigation queued");buttons();
        }catch(Exception ex){error.accept(ex);}
    }
    private void resumeInquiry(){
        var selected=history.getSelectionModel().getSelectedItem();if(selected==null||!selected.resumable()||runner.running())return;
        Alert confirm=new Alert(Alert.AlertType.CONFIRMATION,"Resume this saved inquiry using its original source scope, objective and model? Up to "+Math.max(0,selected.total()-selected.completed())+" authorized model requests remain. Already committed actions will not be repeated.",ButtonType.OK,ButtonType.CANCEL);
        confirm.initOwner(getScene().getWindow());if(confirm.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
        try{runner.resume(selected.id(),info->Platform.runLater(()->{if(!closed)progress(info);}));status.setText("Inquiry resumed");buttons();}
        catch(Exception ex){error.accept(ex);}
    }
    private void progress(InvestigationRunner.RunInfo info){
        status.setText(info.message());
        var items=history.getItems();int index=-1;for(int i=0;i<items.size();i++)if(items.get(i).id().equals(info.id())){index=i;break;}
        if(index>=0)items.set(index,info);else items.add(0,info);
        history.getSelectionModel().select(info);loadReports(info);
    }
    void reload(){
        if(closed||loading)return;loading=true;
        Thread.startVirtualThread(()->{try{var list=runner.history();Platform.runLater(()->{
            if(closed)return;loading=false;var selected=history.getSelectionModel().getSelectedItem();history.getItems().setAll(list);
            if(selected!=null)list.stream().filter(x->x.id().equals(selected.id())).findFirst().ifPresent(history.getSelectionModel()::select);
            if(history.getSelectionModel().isEmpty()&&!list.isEmpty())history.getSelectionModel().selectFirst();buttons();
        });}catch(Exception ex){Platform.runLater(()->{if(!closed){loading=false;error.accept(ex);}});}});
    }
    private void loadReports(InvestigationRunner.RunInfo job){
        if(job==null){runMessage.setText("Select a run to see its status or failure reason.");reports.getItems().clear();buttons();return;}
        runMessage.setText(job.state().equals("failed")?"Failure: "+job.message():job.message());
        var selected=reports.getSelectionModel().getSelectedItem();
        try{reports.getItems().setAll(runner.reports(job.id()));if(selected!=null&&reports.getItems().contains(selected))reports.getSelectionModel().select(selected);else if(!reports.getItems().isEmpty())reports.getSelectionModel().selectLast();}
        catch(IOException ex){error.accept(ex);}buttons();
    }
    private void showDetails(){
        var job=history.getSelectionModel().getSelectedItem();if(job==null||closed)return;
        Thread.startVirtualThread(()->{
            String body;
            try{body=runner.details(job.id());}
            catch(Exception ex){body=job.toString()+"\n\n"+job.message()+"\n\nCould not load further saved details: "+engine.diagnostics.redact(Objects.toString(ex.getMessage(),"Unknown error"));}
            final String text=body;
            Platform.runLater(()->{if(closed||getScene()==null)return;
                var area=new TextArea(text);area.setEditable(false);area.setWrapText(true);area.setPrefSize(660,420);
                var dialog=new Dialog<Void>();dialog.initOwner(getScene().getWindow());dialog.setTitle("Investigation details");dialog.setHeaderText(job.toString());dialog.setResizable(true);
                var copy=new Button("Copy details");copy.setOnAction(ev->{var content=new javafx.scene.input.ClipboardContent();content.putString(text);javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);});
                var box=new VBox(8,area,copy);VBox.setVgrow(area,Priority.ALWAYS);dialog.getDialogPane().setContent(box);dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);dialog.show();
            });
        });
    }
    private void readReport(){String path=reports.getSelectionModel().getSelectedItem();if(path!=null)openNote.accept(path);}
    private void buttons(){
        boolean busy=runner.running();start.setDisable(busy);stop.setDisable(!busy);
        mode.setDisable(busy);scope.setDisable(busy);model.setDisable(busy);folder.setDisable(busy);chooseFolder.setDisable(busy);objective.setDisable(busy);rounds.setDisable(busy);
        details.setDisable(history.getSelectionModel().isEmpty());var selected=history.getSelectionModel().getSelectedItem();resume.setDisable(busy||selected==null||!selected.resumable());open.setDisable(reports.getSelectionModel().isEmpty());publish.setDisable(reports.getSelectionModel().isEmpty()||busy);
    }
    void dispose(){closed=true;}
}
