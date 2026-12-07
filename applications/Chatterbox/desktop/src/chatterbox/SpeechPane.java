package chatterbox;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.DirectoryChooser;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Local speech configuration. Paths may point outside the project. */
final class SpeechPane extends VBox {
    static final String BUILTIN="Built-in Piper (recommended)";
    final Engine engine; final ComboBox<String> type=new ComboBox<>(),voice=new ComboBox<>(),piperVoice=new ComboBox<>();
    final TextField piperExe=new TextField(),piperModel=new TextField(),sherpaExe=new TextField(),kokoroModel=new TextField(),bundle=new TextField(),speaker=new TextField();
    final Label status=new Label(),selectionStatus=new Label(); final VBox sapi,piper,kokoro;
    final Map<String,Integer> piperIds=new LinkedHashMap<>();
    private final QuestionPreview testPreview=new QuestionPreview();
    private final Label testStatus=new Label();
    private final Button test=new Button("Test selected voice");
    private boolean disposed,testCanceled;private Thread testWorker;
    SpeechPane(Engine e){engine=e;setSpacing(9);getStyleClass().add("home-card");var c=e.config;
        type.getItems().setAll(BUILTIN,"Windows SAPI","Piper","Kokoro (Sherpa-ONNX)");type.setValue(BundledPiper.selected(c)?BUILTIN:switch(Speech.engine(c)){case "piper"->"Piper";case "kokoro"->"Kokoro (Sherpa-ONNX)";default->"Windows SAPI";});
        voice.setEditable(true);voice.setValue(s(c,"sapi_voice"));voice.setPromptText("Default Windows voice");
        Button list=new Button("List installed voices");list.setOnAction(ev->{list.setDisable(true);Thread.startVirtualThread(()->{try{var names=Speech.sapiVoices();Platform.runLater(()->{String old=voice.getEditor().getText();voice.getItems().setAll(names);voice.setValue(old);status.setText(names.size()+" installed voices");list.setDisable(false);});}catch(Exception ex){Platform.runLater(()->{status.setText(ex.getMessage());list.setDisable(false);});}});});
        sapi=new VBox(8,SettingsPane.help("Windows voice","Select an installed Windows SAPI voice, or leave blank for the system default."),new HBox(8,voice,list));
        piperExe.setText(s(c,"piper_exe"));piperModel.setText(s(c,"piper_model","en_US-lessac-medium.onnx"));piperVoice.setEditable(true);piperVoice.setValue(Integer.toString(n(c,"piper_speaker",0)));
        Button speakers=new Button("Load model speakers");speakers.setOnAction(ev->loadPiper());
        piper=new VBox(8,pathRow("Piper executable",piperExe,false),pathRow("Voice ONNX model",piperModel,false),SettingsPane.help("Model speaker (name or numeric ID)","Choose a speaker supported by the selected Piper model. Single-speaker models use ID 0."),new HBox(8,piperVoice,speakers));
        sherpaExe.setText(s(c,"sherpa_exe"));kokoroModel.setText(Speech.model(c,"kokoro").toString());bundle.setText(s(c,"kokoro_bundle"));speaker.setText(Integer.toString(n(c,"speaker_id",0)));
        kokoro=new VBox(8,pathRow("Sherpa offline TTS executable",sherpaExe,false),pathRow("Kokoro ONNX model",kokoroModel,false),pathRow("Kokoro bundle directory",bundle,true),SettingsPane.help("Speaker ID (bundle-specific)","Numeric speaker index from the selected Kokoro model bundle. IDs vary between releases."),speaker,SettingsPane.wrap("For Sherpa Kokoro v1.0: 0 alloy, 3 heart, 9 sarah, 11 adam, 21 emma. Other bundles may use different IDs."));
        type.setOnAction(ev->visibility());status.setWrapText(true);status.setText(Speech.description(c));
        Button find=new Button("Find installed speech engines…");find.setOnAction(ev->discover(SpeechDiscovery.usualRoots()));
        Button searchFolder=new Button("Search a folder…");searchFolder.setOnAction(ev->{DirectoryChooser d=new DirectoryChooser();d.setTitle("Search for installed speech engines and models");var f=d.showDialog(getScene().getWindow());if(f!=null)discover(List.of(f.toPath()));});
        Hyperlink piperHelp=new Hyperlink("Piper installation");piperHelp.setOnAction(ev->openHelp("https://github.com/OHF-Voice/piper1-gpl"));
        Hyperlink kokoroHelp=new Hyperlink("Kokoro / Sherpa installation");kokoroHelp.setOnAction(ev->openHelp("https://k2-fsa.github.io/sherpa/onnx/tts/pretrained_models/kokoro.html"));
        test.setOnAction(ev->testVoice());Button stopTest=new Button("Stop voice test");stopTest.setOnAction(ev->stopTest());testStatus.setWrapText(true);
        selectionStatus.setWrapText(true);
        Button builtIn=new Button("Use built-in voice");builtIn.setOnAction(ev->{type.setValue(BUILTIN);visibility();});
        VBox advancedControls=new VBox(8,SettingsPane.help("Speech engine","Built-in Piper requires no setup in the distributed app. Use these options only for Windows voices or an external Piper/Kokoro installation."),type,sapi,piper,kokoro,new FlowPane(8,6,find,searchFolder),new FlowPane(8,6,piperHelp,kokoroHelp));
        TitledPane advanced=new TitledPane("Advanced: choose a different speech engine",advancedControls);advanced.setExpanded(false);advanced.setAnimated(false);
        getChildren().addAll(new Label("LOCAL SPEECH"),SettingsPane.wrap("Chatterbox uses a local voice. No API key or speech subscription is needed. Missing recordings are generated in the background."),SettingsPane.help(builtIn,"Select the included English Piper voice. Test it or save local speech settings to apply it; no executable or model paths are needed."),selectionStatus,new FlowPane(8,6,test,stopTest),testStatus,advanced,status);visibility();
        if(Files.isRegularFile(Path.of(piperModel.getText()+".json")))loadPiper();
    }
    void testVoice(){
        if(disposed||testWorker!=null)return;
        try{
            var cfg=engine.speechConfig();
            if(b(cfg,"mock")){testStatus.setText("Fixture mode uses silent audio. Test a voice in a normal vault.");return;}
            apply(cfg);
            testPreview.stop();testCanceled=false;test.setDisable(true);testStatus.setText("Rendering a local speech sample…");
            Path output=engine.v.meta.resolve("speech-test").resolve(Speech.fingerprint(cfg)+".wav");
            testWorker=Thread.ofVirtual().unstarted(()->{
                try{
                    Speech.render(cfg,"What could you discover if you followed your curiosity today?",output);
                    Platform.runLater(()->{if(disposed||testWorker==null)return;testWorker=null;test.setDisable(false);if(testCanceled){testStatus.setText("Voice test stopped.");return;}testStatus.setText("Playing the selected voice. Save local speech settings when ready.");testPreview.play(output,ex->Platform.runLater(()->{if(!disposed)testStatus.setText("Playback failed: "+ex.getMessage());}));});
                }catch(Exception ex){Platform.runLater(()->{if(disposed||testWorker==null)return;testWorker=null;test.setDisable(false);testStatus.setText(testCanceled?"Voice test stopped.":"Voice test failed: "+ex.getMessage());});}
            });testWorker.start();
        }catch(Exception ex){testStatus.setText("Voice setup: "+ex.getMessage());}
    }
    void stopTest(){testCanceled=true;testPreview.stop();if(testWorker!=null){testWorker.interrupt();testStatus.setText("Stopping speech test…");}else testStatus.setText("Voice test stopped.");}
    void dispose(){disposed=true;stopTest();}
    void openHelp(String url){try{if(java.awt.Desktop.isDesktopSupported())java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));else status.setText(url);}catch(Exception ex){status.setText(url);}}
    void discover(List<Path> roots){
        var cancel=new java.util.concurrent.atomic.AtomicBoolean();
        Dialog<Void> progress=new Dialog<>();progress.initOwner(getScene().getWindow());progress.setTitle("Find speech installations");
        progress.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        progress.getDialogPane().setContent(new VBox(12,new Label("Looking for compatible installed executables and models…"),new ProgressBar(-1)));
        progress.setOnHidden(ev->cancel.set(true));progress.show();
        Thread.startVirtualThread(()->{try{
            var result=SpeechDiscovery.scan(roots,cancel::get);
            Platform.runLater(()->{
                if(cancel.get()||getScene()==null)return;progress.close();
                if(result.matches().isEmpty()){status.setText("No matching installation found. Search a specific folder or configure paths manually.");return;}
                ChoiceDialog<SpeechDiscovery.Match> choose=new ChoiceDialog<>(result.matches().getFirst(),result.matches());
                choose.initOwner(getScene().getWindow());choose.setTitle("Select installation");choose.setHeaderText((result.limited()?"Partial search results. ":"")+"Review the executable and model paths. Only choose software you installed and trust.");
                choose.showAndWait().ifPresent(match->{
                    if(match.type().equals("Piper")){type.setValue("Piper");piperExe.setText(match.executable().toString());piperModel.setText(match.model().toString());loadPiper();}
                    else{type.setValue("Kokoro (Sherpa-ONNX)");sherpaExe.setText(match.executable().toString());kokoroModel.setText(match.model().toString());bundle.setText(match.bundle().toString());}
                    visibility();status.setText("Paths found. Review the selection and save settings to apply.");
                });
            });
        }catch(Exception ex){Platform.runLater(()->{if(!cancel.get()){progress.close();status.setText(ex.getMessage());}});}});
    }
    void visibility(){selectionStatus.setText(BUILTIN.equals(type.getValue())?(BundledPiper.available()?"Built-in Piper · LJ Speech · ready to test":"Built-in Piper files are missing in this source checkout. See PIPER-BUNDLE.md, or select an installed voice under Advanced."):"Selected voice: "+type.getValue()+" (save to apply)");for(var pair:List.of(Map.entry(sapi,"Windows SAPI"),Map.entry(piper,"Piper"),Map.entry(kokoro,"Kokoro (Sherpa-ONNX)"))){boolean active=pair.getValue().equals(type.getValue());pair.getKey().setVisible(active);pair.getKey().setManaged(active);}}
    VBox pathRow(String title,TextField field,boolean directory){Button browse=new Button("Browse…");browse.setOnAction(ev->{java.io.File f;if(directory){var d=new DirectoryChooser();d.setTitle(title);f=d.showDialog(getScene().getWindow());}else{var d=new FileChooser();d.setTitle(title);f=d.showOpenDialog(getScene().getWindow());}if(f!=null){field.setText(f.getAbsolutePath());if(field==piperModel)loadPiper();}});HBox row=new HBox(8,field,browse);HBox.setHgrow(field,Priority.ALWAYS);String explanation=directory?"Folder containing the complete Kokoro voice bundle, including voices.bin, tokens.txt and espeak-ng-data.":field==piperExe?"Path to a trusted external Piper executable and its accompanying runtime files.":field==sherpaExe?"Path to a trusted Sherpa-ONNX offline TTS executable.":"Path to the matching local ONNX voice model; Piper also requires the adjacent .onnx.json configuration.";return new VBox(4,SettingsPane.help(title,explanation),row);}
    void loadPiper(){try{int old=selectedPiper();piperIds.clear();piperIds.putAll(Speech.piperVoices(Path.of(piperModel.getText())));piperVoice.getItems().setAll(piperIds.keySet());piperVoice.setValue(piperIds.entrySet().stream().filter(x->x.getValue()==old).map(Map.Entry::getKey).findFirst().orElse(piperIds.keySet().iterator().next()));status.setText(piperIds.size()+" model speakers");}catch(Exception ex){status.setText("Piper speakers: "+ex.getMessage());}}
    int selectedPiper(){String val=piperVoice.getEditor().getText().strip();return piperIds.containsKey(val)?piperIds.get(val):nonnegative(val);}
    static int nonnegative(String value){try{int n=Integer.parseInt(value.strip());if(n>=0)return n;}catch(Exception ignored){}throw new IllegalArgumentException("Voice ID must be a nonnegative integer or a listed speaker name.");}
    void apply(Map<String,Object> c)throws java.io.IOException{String selected=type.getValue();String mode=BUILTIN.equals(selected)?BundledPiper.MODE:selected.equals("Piper")?"piper":selected.startsWith("Kokoro")?"kokoro":"sapi";c.put("tts_engine",mode);c.put("sapi_voice",voice.getEditor().getText().strip());c.put("piper_exe",piperExe.getText().strip());c.put("piper_model",piperModel.getText().strip());c.put("sherpa_exe",sherpaExe.getText().strip());c.put("kokoro_model",kokoroModel.getText().strip());c.put("kokoro_bundle",bundle.getText().strip());if(mode.equals("piper"))c.put("piper_speaker",selectedPiper());if(mode.equals("kokoro"))c.put("speaker_id",nonnegative(speaker.getText()));Speech.validate(c);}
}
