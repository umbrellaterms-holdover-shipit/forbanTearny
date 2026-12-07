package chatterbox;

import javafx.animation.*;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;
import static chatterbox.Json.*;
import static chatterbox.FieldGeometry.*;

/** One movable listening view with independently persisted settings. */
final class ListenPane extends BorderPane implements AutoCloseable {
    final String id;
    final SoundField field;
    private final Engine engine;
    private final Path state;
    private final Consumer<String> titleChanged;
    private final long seed;
    private final TextField name=new TextField(),query=new TextField(),folder=new TextField();
    private final ComboBox<String> scope=new ComboBox<>();
    private final CheckBox joystick=new CheckBox("Joystick"),ambient=new CheckBox("Ambient"),proximity=new CheckBox("Proximity");
    private final Slider speed=new Slider(0,MAX_SPEED,SPEED),volume=new Slider(0,1,1);
    private final Button play=new Button("Play"),choose=new Button("Choose questions…"),sessionNote=new Button("Session note");
    private final Label status=new Label(),filterStatus=new Label(),hearing=new Label(),renderStatus=new Label();
    private final CheckBox oceanEnabled=new CheckBox("Reactive ocean");
    private final Slider intensity=new Slider(0,1,.75);
    private Appearance.Ocean palette;
    private final Timeline pulse;
    private final PauseTransition debounce=new PauseTransition(Duration.millis(350));
    private Set<String> selected=Set.of();
    private final VBox emptyHelp=new VBox(6);
    private boolean disposed;
    private long lastSave=System.nanoTime();
    private String reportedTitle="";
    ListenPane(Engine engine,FieldAudio audio,GlobalJoystick input,String id,Consumer<String> titleChanged,Runnable newField,Consumer<String> openNote,Consumer<SoundField.Speaker> discover){
        this.id=id;this.engine=engine;this.titleChanged=titleChanged;
        state=engine.v.meta.resolve("listen").resolve(id+".json");
        Map<String,Object> cfg=Map.of();
        try{if(Files.isRegularFile(state))cfg=Json.read(state);}catch(IOException|RuntimeException ex){engine.diagnostics.exception("listen settings",ex);}
        seed=cfg.get("seed") instanceof Number number?number.longValue():UUID.fromString(id).getLeastSignificantBits();
        field=new SoundField(engine,audio,input,id,seed,discover);setCenter(field);getStyleClass().add("listen-view");
        palette=Appearance.Ocean.read(cfg.get("palette"),Appearance.defaultOcean());oceanEnabled.setSelected(!Boolean.FALSE.equals(cfg.get("ocean_enabled")));intensity.setValue(number(cfg,"ocean_intensity",.75));
        field.setAppearance(palette,oceanEnabled.isSelected(),intensity.getValue());
        name.setText(s(cfg,"name","Listen"));name.setPromptText("Field name");name.setPrefColumnCount(12);
        joystick.setSelected(!Boolean.FALSE.equals(cfg.get("joystick")));ambient.setSelected(!Boolean.FALSE.equals(cfg.get("ambient")));proximity.setSelected(b(cfg,"proximity"));
        speed.setValue(number(cfg,"speed",SPEED));volume.setValue(number(cfg,"volume",1));
        field.setPosition(new Position(number(cfg,"x",0),number(cfg,"y",0)));
        FieldFilter initial=FieldFilter.read(cfg.get("filter"));selected=initial.ids();
        scope.getItems().setAll(FieldFilter.ALL,FieldFilter.LINKED,FieldFilter.IMPORTED);scope.setValue(initial.scope());
        query.setText(initial.query());query.setPromptText("Question or path contains…");query.setPrefColumnCount(15);
        folder.setText(initial.folder());folder.setPromptText("Source folder (optional)");folder.setPrefColumnCount(12);
        Button reset=new Button("All questions");reset.setOnAction(ev->{selected=Set.of();changed();});
        choose.setOnAction(ev->chooseQuestions());
        play.setOnAction(ev->{field.toggle();updateStatus();});
        sessionNote.setOnAction(ev->{String path=field.sessionNote();if(!path.isBlank())openNote.accept(path);});
        sessionNote.setTooltip(new Tooltip("Open this field’s latest listening-session note"));
        joystick.setTooltip(new Tooltip("All playing fields with Joystick enabled receive the same global mouse signal."));
        ambient.setTooltip(new Tooltip("Spontaneous speech outside proximity rings."));
        proximity.setTooltip(new Tooltip("Speak when you enter the speaker's proximity ring."));
        speed.setPrefWidth(125);volume.setPrefWidth(100);
        Button another=new Button("New field");another.setOnAction(ev->newField.run());
        FlowPane transport=new FlowPane(8,6,play,sessionNote,another,SettingsPane.help(name,"Name this field; its name identifies its tab and listening session notes."),new Label("Volume"),SettingsPane.help(volume,"Independent playback gain for this field, before shared mix headroom adjustment."));
        FlowPane movement=new FlowPane(8,6,SettingsPane.help(joystick,"Use the global mouse joystick for this field while it plays."),SettingsPane.help(ambient,"Allow spontaneous playback from nearby speakers."),SettingsPane.help(proximity,"Trigger questions in proximity mode according to the speaker radius."),new Label("Speed"),SettingsPane.help(speed,"Movement speed in this field."));
        FlowPane filters=new FlowPane(8,6,SettingsPane.help(scope,"Choose the class of globally enabled questions eligible for this field."),SettingsPane.help(query,"Restrict questions by words in question text or source paths."),SettingsPane.help(folder,"Restrict source notes to a relative folder subtree."),SettingsPane.help(choose,"Restrict this field to selected question identities. Filters combine; other fields are unaffected."),reset);
        status.setWrapText(true);filterStatus.setWrapText(true);
        Label help=new Label("Click speaker: discover · Shift-click: play · WASD or joystick: move");help.setWrapText(true);
        Button colors=new Button("Field colors…");colors.setOnAction(ev->AppearancePane.chooseOcean(getScene().getWindow(),palette).ifPresent(value->{palette=value;appearanceChanged();}));
        intensity.setPrefWidth(100);intensity.disableProperty().bind(oceanEnabled.selectedProperty().not());
        FlowPane visual=new FlowPane(8,6,SettingsPane.help(colors,"Customize the six colors of this field without changing other fields."),SettingsPane.help(oceanEnabled,"Animate colored emissions from audible speech. Off keeps the spatial markers but disables the ocean effect."),new Label("Intensity"),SettingsPane.help(intensity,"Scale ocean color activity independently of audio volume."),renderStatus);
        TitledPane options=new TitledPane("Field settings & filters",new VBox(7,movement,filters,filterStatus,visual,help));options.setAnimated(false);options.setExpanded(false);
        hearing.setWrapText(true);hearing.getStyleClass().add("listen-now");status.getStyleClass().add("view-caption");renderStatus.getStyleClass().add("view-caption");
        emptyHelp.getStyleClass().add("home-card");emptyHelp.setVisible(false);emptyHelp.setManaged(false);
        VBox header=new VBox(6,transport,options,status,hearing,emptyHelp);header.setPadding(new Insets(8));setTop(header);
        oceanEnabled.selectedProperty().addListener((o,a,b)->appearanceChanged());intensity.valueProperty().addListener((o,a,b)->appearanceChanged());
        for(var control:List.of(joystick,ambient,proximity))control.selectedProperty().addListener((o,a,b)->changed());
        speed.valueProperty().addListener((o,a,b)->changed());volume.valueProperty().addListener((o,a,b)->changed());
        for(var control:List.of(name,query,folder))control.textProperty().addListener((o,a,b)->changed());
        scope.valueProperty().addListener((o,a,b)->changed());
        debounce.setOnFinished(ev->save());
        apply();reportedTitle=title();updateStatus();
        pulse=new Timeline(new KeyFrame(Duration.millis(400),ev->{updateStatus();if(System.nanoTime()-lastSave>=15_000_000_000L)save();}));
        pulse.setCycleCount(Animation.INDEFINITE);pulse.play();
    }
    void setOnboardingActions(Runnable starter,Runnable speech,Runnable questions){
        Button add=new Button("Starter library…"),setup=new Button("Set up local voice"),browse=new Button("Questions");
        add.setOnAction(ev->starter.run());setup.setOnAction(ev->speech.run());browse.setOnAction(ev->questions.run());
        Label help=new Label("No speech is ready yet. Add questions or configure local speech; you do not need a model account for playback.");help.setWrapText(true);
        emptyHelp.getChildren().setAll(help,new FlowPane(8,5,add,setup,browse));
        updateAvailability(engine.catalog().size(),0);
    }
    void updateAvailability(int questions,int ready){
        boolean show=ready==0&&!emptyHelp.getChildren().isEmpty();
        emptyHelp.setVisible(show);emptyHelp.setManaged(show);
    }
    private static double number(Map<String,Object> cfg,String key,double fallback){
        Object raw=cfg.get(key);return raw instanceof Number n&&Double.isFinite(n.doubleValue())?n.doubleValue():fallback;
    }
    String key(){return "listen:"+id;}
    String title(){return name.getText().strip().isEmpty()?"Listen":name.getText().strip();}
    private void apply(){
        FieldFilter filter=new FieldFilter(Objects.toString(scope.getValue(),FieldFilter.ALL),query.getText(),folder.getText(),selected);
        field.setFieldName(title());field.setFilter(filter);field.setSpeed(speed.getValue());field.setVolume(volume.getValue());
        field.setJoystick(joystick.isSelected());field.setAmbient(ambient.isSelected());field.setProximity(proximity.isSelected());
        filterStatus.setText(selected.isEmpty()?"Using matching questions from the vault catalog":selected.size()+" explicitly selected questions, restricted by the other filters");
        getProperties().put("workspace.title",title());
    }
    private void appearanceChanged(){if(disposed)return;field.setAppearance(palette,oceanEnabled.isSelected(),intensity.getValue());debounce.playFromStart();}
    private void changed(){if(disposed)return;apply();if(!reportedTitle.equals(title())){reportedTitle=title();titleChanged.accept(reportedTitle);}debounce.playFromStart();}
    private void updateStatus(){
        play.setText(field.playing()?"Pause":"Play");play.setDisable(field.stopping());
        status.setText(field.status());String now=field.nowHearing(),nearby=field.nearbyQuestions();
        String context=now.isBlank()?(nearby.isBlank()?"No audible speech right now":"Nearby · "+nearby):"Now hearing · "+now;
        hearing.setText(context.length()>180?context.substring(0,179)+"…":context);hearing.setTooltip(new Tooltip(context));
        renderStatus.setText(String.format(Locale.ROOT,"Canvas CPU %.2f ms (last frame)",field.renderMillis()));
        String path=field.sessionNote();boolean exists=false;
        if(!path.isBlank())try{exists=Files.isRegularFile(engine.v.path(path));}catch(IOException ignored){}
        sessionNote.setDisable(!exists);
    }
    private void chooseQuestions(){
        var rows=engine.catalog().stream().filter(Engine::questionEnabled).toList();
        if(rows.isEmpty()){status.setText("No enabled questions yet");return;}
        // Multi-selection is local to this field; other fields remain unchanged.
        ListView<Map<String,Object>> choices=new ListView<>(FXCollections.observableArrayList(rows));
        choices.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        choices.setCellFactory(list->new ListCell<>(){@Override protected void updateItem(Map<String,Object> row,boolean empty){
            super.updateItem(row,empty);setText(empty||row==null?null:s(row,"question")+(s(row,"note").isBlank()?"":" · "+s(row,"note")));
        }});
        for(int i=0;i<rows.size();i++)if(selected.contains(s(rows.get(i),"id")))choices.getSelectionModel().select(i);
        Dialog<Set<String>> dialog=new Dialog<>();dialog.initOwner(getScene().getWindow());dialog.setTitle("Choose questions for "+title());
        dialog.setHeaderText("Select a subset with Ctrl/Shift. No selection means all matching questions.");
        dialog.getDialogPane().setContent(choices);dialog.getDialogPane().setPrefSize(720,480);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
        dialog.setResultConverter(button->button==ButtonType.OK?new HashSet<>(choices.getSelectionModel().getSelectedItems().stream().map(row->s(row,"id")).toList()):null);
        dialog.showAndWait().ifPresent(ids->{selected=Set.copyOf(ids);changed();});
    }
    void save(){
        lastSave=System.nanoTime();Position p=field.position();
        try{Json.write(state,obj("version",1,"name",title(),"seed",seed,"x",p.x(),"y",p.y(),"speed",speed.getValue(),"volume",volume.getValue(),
                "joystick",joystick.isSelected(),"ambient",ambient.isSelected(),"proximity",proximity.isSelected(),"filter",field.filter().json(),"palette",palette.json(),"ocean_enabled",oceanEnabled.isSelected(),"ocean_intensity",intensity.getValue()));}
        catch(IOException ex){engine.diagnostics.exception("save listen settings",ex);status.setText("Could not save field settings");}
    }
    @Override public void close(){
        if(disposed)return;disposed=true;debounce.stop();pulse.stop();field.close();save();
    }
}
